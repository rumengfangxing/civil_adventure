package civil_adventure.siege;

import civil_adventure.CivilAdventureMod;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.config.AdventureConfig;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.faction.TownDirectionDef;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.action.ActionContext;
import civil_adventure.siege.action.ActionRegistry;
import civil_adventure.siege.action.SiegeAction;
import civil_adventure.siege.event.TownEventTriggerEvent;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 可自定义敌对城镇事件引擎：
 * - 触发器：管辖冒险区变动 (zone_score_changed / zone_range_changed / zone_entity_state)、
 *   城镇状态变动 (anchor_damaged / anchor_destroyed / suppressor_active / town_established / town_tier_up)、
 *   指令/API (command / api / 自定义字符串)
 * - 触发源：默认城镇点位 (town_center)，可扩展 anchor_pos / suppressor_pos / nearest_player / zone_edge 及自定义坐标
 * - 动作内容：复用 ActionRegistry（command / function / kubejs_event / spawn_mobs / place_structure 等），
 *   并广播可取消的 TownEventTriggerEvent 供跨模组与 KubeJS 自由联动。
 */
public final class TownEventManager {

    private static final Map<String, Long> TOWN_EVENT_COOLDOWNS = new ConcurrentHashMap<>();

    private TownEventManager() {}

    public static void clearCooldowns() {
        TOWN_EVENT_COOLDOWNS.clear();
    }

    /**
     * 触发指定敌对城镇的事件评估与执行。
     */
    public static boolean trigger(ServerLevel level, HostileTownRecord town, String triggerType,
                                  String sourceType, BlockPos explicitSourcePos, float triggerValue) {
        if (level == null || town == null || triggerType == null || triggerType.isEmpty()) return false;
        ResourceLocation dim = level.dimension().location();
        if (AdventureConfig.isDimensionExcluded(dim)) return false;

        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        MacroCluster cluster = (svc != null) ? svc.getClusterAt(level, town.epicenter()) : null;
        if (cluster != null && (!cluster.hasDominance() || !cluster.getDominantFaction().id().equals(town.factionId()))) {
            cluster = null; // 派系校验不通过，不绑定异派系聚类
        }

        BlockPos resolvedSource = resolveSourcePos(level, town, cluster, sourceType, explicitSourcePos);
        FactionDefinition fac = FactionRegistry.getById(town.factionId());
        TownDirectionDef dirDef = (fac != null) ? fac.getTownDirection(town.directionId()) : null;

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("town_id", town.id().toString());
        placeholders.put("town_name", town.name());
        placeholders.put("faction", town.factionId().toString());
        placeholders.put("direction", town.directionId());
        placeholders.put("direction_name", dirDef != null ? dirDef.displayName() : town.directionId());
        placeholders.put("tier", String.valueOf(town.tier()));
        placeholders.put("score", String.format("%.1f", town.currentScore()));
        placeholders.put("anchors", String.valueOf(town.anchors().size()));
        placeholders.put("trigger", triggerType);
        placeholders.put("trigger_value", String.format("%.1f", triggerValue));
        placeholders.put("epicenter_x", String.valueOf(resolvedSource.getX()));
        placeholders.put("epicenter_y", String.valueOf(resolvedSource.getY()));
        placeholders.put("epicenter_z", String.valueOf(resolvedSource.getZ()));
        placeholders.put("town_x", String.valueOf(town.epicenter().getX()));
        placeholders.put("town_y", String.valueOf(town.epicenter().getY()));
        placeholders.put("town_z", String.valueOf(town.epicenter().getZ()));

        // 1. 发布 Forge 自定义事件，允许外部模组 / KubeJS 拦截或执行联动逻辑
        TownEventTriggerEvent forgeEvent = new TownEventTriggerEvent(
                level, town, cluster, triggerType,
                sourceType != null ? sourceType : "town_center",
                resolvedSource, triggerValue, placeholders
        );
        if (MinecraftForge.EVENT_BUS.post(forgeEvent)) {
            return true;
        }

        // 2. 匹配数据包中的城镇事件（复用 SiegeEventManager 加载的 adventure_siege_events）
        Collection<SiegeEventDefinition> allEvents = SiegeEventManager.getLoadedEvents();
        if (allEvents.isEmpty()) return false;

        Set<String> allowedDirEvents = (dirDef != null && !dirDef.eventIds().isEmpty())
                ? new HashSet<>(dirDef.eventIds())
                : null;

        long now = level.getGameTime();
        boolean anyExecuted = false;

        for (SiegeEventDefinition def : allEvents) {
            if (def.getFactionId() != null && !def.getFactionId().equals(town.factionId())) {
                continue;
            }
            if (!def.matchesDimension(dim)) {
                continue;
            }
            // 若该事件在 JSON 里限定了 direction，则校验城镇方向
            if (def.getRoot().has("direction")) {
                String reqDir = def.getRoot().get("direction").getAsString();
                if (!reqDir.isEmpty() && !reqDir.equalsIgnoreCase(town.directionId())) {
                    continue;
                }
            } else if (allowedDirEvents != null
                    && (!def.getRoot().has("town_direction_scoped") || def.getRoot().get("town_direction_scoped").getAsBoolean())) {
                if (!allowedDirEvents.contains(def.getId().toString()) && !allowedDirEvents.contains(def.getId().getPath())) {
                    continue;
                }
            }

            if (!matchesTownTrigger(def, triggerType, triggerValue)) {
                continue;
            }

            String cdKey = town.id() + ":" + def.getId();
            Long cdEnd = TOWN_EVENT_COOLDOWNS.get(cdKey);
            if (cdEnd != null && now < cdEnd) {
                continue;
            }

            // 触发源允许在事件 JSON 中覆写 source_type，使用独立占位符拷贝避免污染后续事件
            BlockPos actionOrigin = resolvedSource;
            Map<String, String> eventPlaceholders = new HashMap<>(placeholders);
            if (def.getRoot().has("source_type")) {
                actionOrigin = resolveSourcePos(level, town, cluster, def.getRoot().get("source_type").getAsString(), explicitSourcePos);
                eventPlaceholders.put("epicenter_x", String.valueOf(actionOrigin.getX()));
                eventPlaceholders.put("epicenter_y", String.valueOf(actionOrigin.getY()));
                eventPlaceholders.put("epicenter_z", String.valueOf(actionOrigin.getZ()));
            }

            if (!checkTownConditions(level, town, actionOrigin, def)) {
                continue;
            }

            for (JsonObject actionCfg : def.getActions()) {
                String actionType = actionCfg.has("type") ? actionCfg.get("type").getAsString() : "";
                SiegeAction action = ActionRegistry.get(actionType);
                if (action != null) {
                    ActionContext aCtx = new ActionContext(level, cluster, null, actionOrigin, eventPlaceholders, actionCfg);
                    try {
                        action.execute(aCtx);
                    } catch (Exception e) {
                        CivilAdventureMod.LOGGER.error("[civil_adventure][TownEvent] 执行城镇事件动作失败 {}: {}", actionType, e.getMessage(), e);
                    }
                }
            }

            long cdTicks = extractCooldown(def);
            if (cdTicks > 0) {
                TOWN_EVENT_COOLDOWNS.put(cdKey, now + cdTicks);
            }
            anyExecuted = true;
        }

        return anyExecuted;
    }

    private static BlockPos resolveSourcePos(ServerLevel level, HostileTownRecord town, MacroCluster cluster,
                                             String sourceType, BlockPos explicitSourcePos) {
        if (sourceType == null || sourceType.isEmpty() || "town_center".equalsIgnoreCase(sourceType)) {
            return town.epicenter();
        }
        if (("anchor_pos".equalsIgnoreCase(sourceType) || "suppressor_pos".equalsIgnoreCase(sourceType)
                || "explicit".equalsIgnoreCase(sourceType)) && explicitSourcePos != null) {
            return explicitSourcePos;
        }
        if ("nearest_player".equalsIgnoreCase(sourceType)) {
            ServerPlayer nearest = null;
            double bestD2 = Double.MAX_VALUE;
            for (ServerPlayer p : level.players()) {
                if (p.isSpectator()) continue;
                double d2 = p.blockPosition().distSqr(town.epicenter());
                if (d2 < bestD2) {
                    bestD2 = d2;
                    nearest = p;
                }
            }
            if (nearest != null) return nearest.blockPosition();
        }
        if ("zone_edge".equalsIgnoreCase(sourceType) && cluster != null && !cluster.getChunkKeys().isEmpty()) {
            long bestKey = 0L;
            double maxD2 = -1.0;
            for (long k : cluster.getChunkKeys()) {
                int wx = (ChunkCoordPacker.unpackCx(k) << 4) + 8;
                int wz = (ChunkCoordPacker.unpackCz(k) << 4) + 8;
                double d2 = town.epicenter().distSqr(new BlockPos(wx, town.epicenter().getY(), wz));
                if (d2 > maxD2) {
                    maxD2 = d2;
                    bestKey = k;
                }
            }
            if (maxD2 >= 0) {
                int wx = (ChunkCoordPacker.unpackCx(bestKey) << 4) + 8;
                int wz = (ChunkCoordPacker.unpackCz(bestKey) << 4) + 8;
                int wy = level.isLoaded(new BlockPos(wx, 64, wz))
                        ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz)
                        : town.epicenter().getY();
                return new BlockPos(wx, wy, wz);
            }
        }
        return explicitSourcePos != null ? explicitSourcePos : town.epicenter();
    }

    private static boolean matchesTownTrigger(SiegeEventDefinition def, String triggerType, float triggerValue) {
        for (JsonObject trg : def.getTriggers()) {
            String type = trg.has("type") ? trg.get("type").getAsString() : "";
            if (type.equalsIgnoreCase(triggerType)) {
                if (trg.has("min_value") && triggerValue < trg.get("min_value").getAsFloat()) {
                    continue;
                }
                return true;
            }
        }
        return false;
    }

    private static boolean checkTownConditions(ServerLevel level, HostileTownRecord town, BlockPos sourcePos, SiegeEventDefinition def) {
        for (JsonObject cond : def.getConditions()) {
            String type = cond.has("type") ? cond.get("type").getAsString() : "";
            if ("tier_req".equalsIgnoreCase(type)) {
                int minTier = cond.has("min_tier") ? cond.get("min_tier").getAsInt() : 1;
                int maxTier = cond.has("max_tier") ? cond.get("max_tier").getAsInt() : 99;
                if (town.tier() < minTier || town.tier() > maxTier) return false;
            } else if ("chance".equalsIgnoreCase(type)) {
                double chance = cond.has("chance") ? cond.get("chance").getAsDouble() : 1.0;
                if (level.random.nextDouble() > chance) return false;
            } else if ("player_present".equalsIgnoreCase(type)) {
                double radius = cond.has("radius") ? cond.get("radius").getAsDouble() : 96.0;
                double r2 = radius * radius;
                boolean found = false;
                for (ServerPlayer p : level.players()) {
                    if (!p.isSpectator() && !p.isCreative() && p.blockPosition().distSqr(sourcePos) <= r2) {
                        found = true;
                        break;
                    }
                }
                if (!found) return false;
            }
        }
        return true;
    }

    private static long extractCooldown(SiegeEventDefinition def) {
        for (JsonObject cond : def.getConditions()) {
            String type = cond.has("type") ? cond.get("type").getAsString() : "";
            if ("cooldown".equalsIgnoreCase(type)) {
                return cond.has("cooldown_ticks") ? cond.get("cooldown_ticks").getAsLong() : 1200L;
            }
        }
        return 600L;
    }
}
