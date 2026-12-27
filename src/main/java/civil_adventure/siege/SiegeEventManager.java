package civil_adventure.siege;

import civil_adventure.CivilAdventureMod;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.config.AdventureConfig;
import civil_adventure.siege.action.ActionContext;
import civil_adventure.siege.action.ActionRegistry;
import civil_adventure.siege.action.SiegeAction;
import civil_adventure.siege.probe.ProbeContext;
import civil_adventure.siege.probe.ProbeRegistry;
import civil_adventure.siege.probe.ProbeResult;
import civil_adventure.siege.probe.SpatialProbe;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 攻城事件总管与加载器：
 * 负责从数据包载入 data/<ns>/adventure_siege_events/*.json，并在领地触发时执行完整的
 * 探针测量 -> 占位符展开 -> 条件过滤器校验 -> 动作流水线拼装执行。
 * 修复 M-01：使用 HostileTerritoryNode 实例级冷却隔离，支持 interval_ticks 动态周期匹配。
 */
public class SiegeEventManager extends SimpleJsonResourceReloadListener {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<ResourceLocation, SiegeEventDefinition> EVENTS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Long> EVENT_COOLDOWNS = new ConcurrentHashMap<>();

    public static Collection<SiegeEventDefinition> getLoadedEvents() {
        return Collections.unmodifiableCollection(EVENTS.values());
    }

    public SiegeEventManager() {
        super(GSON, "adventure_siege_events");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager resourceManager, ProfilerFiller profiler) {
        EVENTS.clear();
        EVENT_COOLDOWNS.clear();

        for (Map.Entry<ResourceLocation, JsonElement> entry : map.entrySet()) {
            if (entry.getValue().isJsonObject()) {
                ResourceLocation id = entry.getKey();
                JsonObject root = entry.getValue().getAsJsonObject();
                EVENTS.put(id, new SiegeEventDefinition(id, root));
            }
        }
        CivilAdventureMod.LOGGER.info("[civil_adventure][SiegeEngine] 已载入 {} 个数据包攻城与领地演进事件", EVENTS.size());
    }

    /**
     * 领地触发评估：遍历已注册事件并执行
     * @param level 当前服务端世界
     * @param cluster 宏观聚类领地
     * @param node 敌对虚拟领地节点
     * @param triggerType 触发器类型（"tension_full", "threat_deducted", "interval_pulse", "tier_upgrade"）
     * @param triggerValue 触发附加参数（例如扣除的分值，或当前张力）
     * @return 是否成功触发了至少一个攻城事件
     */
    public static boolean triggerEvents(ServerLevel level, MacroCluster cluster, HostileTerritoryNode node,
                                        String triggerType, float triggerValue) {
        if (EVENTS.isEmpty() || level == null || cluster == null || !cluster.hasDominance()) return false;
        ResourceLocation dim = level.dimension().location();
        if (AdventureConfig.isDimensionExcluded(dim)) return false;

        ResourceLocation currentFaction = cluster.getDominantFaction().id();
        BlockPos epicenter = (node != null) ? node.getEpicenter() : cluster.getEpicenter();
        long currentTick = level.getGameTime();
        boolean anyExecuted = false;

        for (SiegeEventDefinition def : EVENTS.values()) {
            // 1. 派系与维度过滤
            if (def.getFactionId() != null && !def.getFactionId().equals(currentFaction)) {
                continue;
            }
            if (!def.matchesDimension(dim)) {
                continue;
            }

            // 2. 独立冷却校验（优先使用节点级冷却，彻底解决跨领地与跨存档冷却污染 M-01）
            if (node != null) {
                if (node.isEventOnCooldown(def.getId(), currentTick)) {
                    continue;
                }
            } else {
                Long cdEnd = EVENT_COOLDOWNS.get(def.getId());
                if (cdEnd != null && currentTick < cdEnd) {
                    continue;
                }
            }

            // 3. 触发器匹配 (支持 interval_ticks 动态周期 M-04)
            if (!matchTrigger(def, triggerType, triggerValue, currentTick)) {
                continue;
            }

            // 4. 运行探针并注入宏变量
            Map<String, ProbeResult> probeResults = new HashMap<>();
            Map<String, String> placeholders = new HashMap<>();

            // 注入内置领地基础变量
            placeholders.put("epicenter_x", String.valueOf(epicenter.getX()));
            placeholders.put("epicenter_y", String.valueOf(epicenter.getY()));
            placeholders.put("epicenter_z", String.valueOf(epicenter.getZ()));
            placeholders.put("cluster_id", String.valueOf(cluster.getId()));
            placeholders.put("score", String.format("%.1f", cluster.getDominantTotalScore()));
            placeholders.put("faction", currentFaction.toString());
            placeholders.put("tier", String.valueOf(node != null ? node.getTier() : 1));

            // 执行定义的探针
            for (JsonObject probeCfg : def.getProbes()) {
                String probeId = probeCfg.has("id") ? probeCfg.get("id").getAsString() : "probe";
                String probeType = probeCfg.has("type") ? probeCfg.get("type").getAsString() : "";
                SpatialProbe probe = ProbeRegistry.get(probeType);
                if (probe != null) {
                    ProbeContext pCtx = new ProbeContext(level, cluster, epicenter, probeCfg);
                    ProbeResult res = probe.execute(probeId, pCtx);
                    probeResults.put(probeId, res);
                    res.populatePlaceholders(placeholders);
                }
            }

            // 5. 校验前置条件
            if (!checkConditions(level, cluster, node, def, probeResults, currentTick)) {
                continue;
            }

            // 6. 执行动作流水线
            for (JsonObject actionCfg : def.getActions()) {
                String actionType = actionCfg.has("type") ? actionCfg.get("type").getAsString() : "";
                SiegeAction action = ActionRegistry.get(actionType);
                if (action != null) {
                    ActionContext aCtx = new ActionContext(level, cluster, node, epicenter, placeholders, actionCfg);
                    try {
                        action.execute(aCtx);
                    } catch (Exception e) {
                        CivilAdventureMod.LOGGER.error("[civil_adventure][SiegeAction] 执行动作异常: " + actionType, e);
                    }
                }
            }

            // 7. 设置独立冷却
            long cdDuration = getCooldownTicks(def);
            if (cdDuration > 0) {
                if (node != null) {
                    node.setEventCooldown(def.getId(), currentTick + cdDuration);
                } else {
                    EVENT_COOLDOWNS.put(def.getId(), currentTick + cdDuration);
                }
            }

            anyExecuted = true;
        }

        return anyExecuted;
    }

    private static boolean matchTrigger(SiegeEventDefinition def, String triggerType, float triggerValue, long currentTick) {
        for (JsonObject trg : def.getTriggers()) {
            String type = trg.has("type") ? trg.get("type").getAsString() : "";
            if (type.equalsIgnoreCase(triggerType)) {
                if ("tension_full".equalsIgnoreCase(type)) {
                    float minTension = trg.has("min_tension") ? trg.get("min_tension").getAsFloat() : 100.0f;
                    if (triggerValue >= minTension) return true;
                } else if ("threat_deducted".equalsIgnoreCase(type)) {
                    float minDrop = trg.has("min_drop") ? trg.get("min_drop").getAsFloat() : 1.0f;
                    if (triggerValue >= minDrop) return true;
                } else if ("interval_pulse".equalsIgnoreCase(type)) {
                    // 支持 interval_ticks 动态周期 (默认 1200 ticks)
                    if (trg.has("interval_ticks")) {
                        long intervalTicks = Math.max(1200L, trg.get("interval_ticks").getAsLong());
                        if ((currentTick % intervalTicks) >= 1200L) {
                            return false;
                        }
                    }
                    return true;
                } else {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean checkConditions(ServerLevel level, MacroCluster cluster, HostileTerritoryNode node,
                                           SiegeEventDefinition def, Map<String, ProbeResult> probeResults,
                                           long currentTick) {
        int tier = (node != null) ? node.getTier() : 1;

        for (JsonObject cond : def.getConditions()) {
            String type = cond.has("type") ? cond.get("type").getAsString() : "";

            if ("tier_req".equalsIgnoreCase(type)) {
                int minTier = cond.has("min_tier") ? cond.get("min_tier").getAsInt() : 1;
                int maxTier = cond.has("max_tier") ? cond.get("max_tier").getAsInt() : 3;
                if (tier < minTier || tier > maxTier) return false;
            } else if ("chance".equalsIgnoreCase(type)) {
                double chance = cond.has("chance") ? cond.get("chance").getAsDouble() : 1.0;
                if (level.random.nextDouble() > chance) return false;
            } else if ("player_present".equalsIgnoreCase(type)) {
                double radius = cond.has("radius") ? cond.get("radius").getAsDouble() : 64.0;
                BlockPos center = (node != null) ? node.getEpicenter() : cluster.getEpicenter();
                boolean found = false;
                for (ServerPlayer player : level.players()) {
                    if (!player.isSpectator() && !player.isCreative() &&
                            player.blockPosition().distSqr(center) <= radius * radius) {
                        found = true;
                        break;
                    }
                }
                if (!found) return false;
            } else if ("probe_check".equalsIgnoreCase(type)) {
                String probeId = cond.has("probe") ? cond.get("probe").getAsString() : "";
                String field = cond.has("field") ? cond.get("field").getAsString() : "";
                ProbeResult res = probeResults.get(probeId);
                if (res == null) return false;

                if (cond.has("equals")) {
                    String expected = cond.get("equals").getAsString();
                    if (!expected.equalsIgnoreCase(res.getString(field, ""))) return false;
                }
                if (cond.has("less_than")) {
                    double max = cond.get("less_than").getAsDouble();
                    if (res.getDouble(field, Double.MAX_VALUE) >= max) return false;
                }
                if (cond.has("greater_than")) {
                    double min = cond.get("greater_than").getAsDouble();
                    if (res.getDouble(field, Double.MIN_VALUE) <= min) return false;
                }
            }
        }
        return true;
    }

    private static long getCooldownTicks(SiegeEventDefinition def) {
        for (JsonObject cond : def.getConditions()) {
            if ("cooldown".equalsIgnoreCase(cond.has("type") ? cond.get("type").getAsString() : "")) {
                return cond.has("cooldown_ticks") ? cond.get("cooldown_ticks").getAsLong() : 6000L;
            }
        }
        return 3600L; // 默认 3 分钟冷却
    }
}
