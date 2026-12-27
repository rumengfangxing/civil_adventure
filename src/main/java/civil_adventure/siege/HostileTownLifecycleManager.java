package civil_adventure.siege;

import civil_adventure.CivilAdventureMod;
import civil_adventure.faction.*;
import civil_adventure.faction.event.DominanceBroadcastHandler;
import civil_adventure.siege.event.HostileTownEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;

import java.util.*;

/**
 * 敌对城镇核心生命周期与多锚点三态防误杀管理器：
 * 1. 三大确立途径（绝不因冒险区自然扩张自动确立）：
 *    - API_STRUCTURE: 模组 API 放置结构
 *    - NATURAL_STRUCTURE: 数据包驱动自然结构
 *    - DIRECT_COMMAND_API: 指令或 API 直接指定数值/方向/锚点创建
 * 2. 多锚点三态防误杀维持：
 *    - 未加载区块：彻底冻结，永不误杀
 *    - 方块破坏 / 实体死亡：即时精准扣减并触发 anchor_destroyed 城镇事件
 *    - 已加载区块：低频（每 100 ticks = 5s）兜底巡检，锚点归零时城镇坍塌
 * 3. 生物死亡分数四则运算触发与阶位演进。
 */
public final class HostileTownLifecycleManager {

    private static final int MISSING_ENTITY_STRIKE_LIMIT = 3;
    private static final java.util.concurrent.ConcurrentHashMap<UUID, Integer> MISSING_ENTITY_STRIKES =
            new java.util.concurrent.ConcurrentHashMap<>();

    private HostileTownLifecycleManager() {}

    public static void clearRuntimeState() {
        MISSING_ENTITY_STRIKES.clear();
    }

    private static boolean areNeighborhoodEntitiesLoaded(ServerLevel level, BlockPos refPos) {
        int baseCx = refPos.getX() >> 4;
        int baseCz = refPos.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(baseCx + dx, baseCz + dz))) {
                    return false;
                }
            }
        }
        return true;
    }

    // ===================================================================
    //  三大确立途径
    // ===================================================================

    public static HostileTownRecord establishFromApiStructure(ServerLevel level, ResourceLocation factionId,
                                                              String name, BlockPos epicenter, float initialScore,
                                                              String directionId, boolean autoScanAnchors) {
        return establishTownInternal(level, factionId, name, epicenter,
                HostileTownRecord.OriginType.API_STRUCTURE, initialScore, directionId, List.of(), autoScanAnchors, new CompoundTag());
    }

    public static HostileTownRecord establishFromNaturalStructure(ServerLevel level, ResourceLocation factionId,
                                                                  String name, BlockPos epicenter, float initialScore) {
        HostileTownStorage storage = HostileTownStorage.get(level);
        // 防止同一自然结构位置重复确立
        HostileTownRecord existing = storage.findNearest(factionId, epicenter, 80.0);
        if (existing != null) {
            return existing;
        }
        return establishTownInternal(level, factionId, name, epicenter,
                HostileTownRecord.OriginType.NATURAL_STRUCTURE, initialScore, "", List.of(), true, new CompoundTag());
    }

    public static HostileTownRecord establishDirect(ServerLevel level, ResourceLocation factionId,
                                                    String name, BlockPos epicenter, float initialScore,
                                                    String directionId, List<TownAnchor> explicitAnchors,
                                                    boolean autoScanAnchors) {
        return establishTownInternal(level, factionId, name, epicenter,
                HostileTownRecord.OriginType.DIRECT_COMMAND_API, initialScore, directionId,
                explicitAnchors != null ? explicitAnchors : List.of(), autoScanAnchors, new CompoundTag());
    }

    private static HostileTownRecord establishTownInternal(ServerLevel level, ResourceLocation factionId,
                                                           String requestedName, BlockPos epicenter,
                                                           HostileTownRecord.OriginType origin,
                                                           float initialScore, String requestedDirection,
                                                           List<TownAnchor> explicitAnchors,
                                                           boolean autoScanAnchors, CompoundTag customData) {
        FactionDefinition fac = FactionRegistry.getById(factionId);
        HostileTownStorage storage = HostileTownStorage.get(level);

        String facName = fac != null ? fac.getDisplayName() : factionId.getPath();
        String townName = (requestedName != null && !requestedName.isBlank())
                ? requestedName
                : (facName + "据点 #" + storage.nextTownNumber());

        // 决定宏观发展方向：显式指定优先，否则按权重随机抽取
        String dirId = requestedDirection != null ? requestedDirection : "";
        String dirName = dirId;
        if (fac != null) {
            TownDirectionDef chosen = !dirId.isEmpty()
                    ? fac.getTownDirection(dirId)
                    : fac.rollTownDirection(level.random);
            if (chosen != null) {
                dirId = chosen.id();
                dirName = chosen.displayName();
            }
        }

        // 采集锚点列表
        List<TownAnchor> anchors = new ArrayList<>(explicitAnchors);
        if (autoScanAnchors && fac != null && !fac.anchorSpec().isEmpty() && level.isLoaded(epicenter)) {
            scanNearbyAnchors(level, epicenter, fac.anchorSpec(), anchors);
        }
        boolean anchorless = anchors.isEmpty();

        float score = Math.max(0.0f, initialScore);
        int tier = fac != null ? fac.computeTownTier(score) : HostileTownRecord.computeTier(score);

        HostileTownRecord record = new HostileTownRecord(
                UUID.randomUUID(),
                townName,
                factionId,
                epicenter.immutable(),
                origin,
                tier,
                score,
                score,
                1,
                level.getGameTime(),
                dirId,
                anchors,
                anchorless,
                customData
        );
        storage.putTown(record);

        CivilAdventureMod.LOGGER.info(
                "[civil_adventure][HostileTown] 敌对城镇确立: {} [{} | {} | Tier {} | 方向: {} | 锚点: {}{}] @ ({}, {}, {})",
                record.name(), factionId, origin.displayName(), record.tier(),
                dirId.isEmpty() ? "默认" : dirId,
                anchors.size(), anchorless ? "(API托管)" : "",
                epicenter.getX(), epicenter.getY(), epicenter.getZ()
        );

        // 按确立途径解析通知模板（支持派系 JSON 定制 + Forge 事件回调覆写）
        String title = defaultEstablishTitle(origin);
        String subtitle = defaultEstablishSubtitle(record, facName, dirName);
        int colorRgb = fac != null ? fac.colorRgb() : 0xE53935;
        String sound = fac != null ? fac.dominanceSound() : "minecraft:event.raid.horn";
        int duration = 110;

        if (fac != null) {
            TownNotificationTemplate tpl = fac.getTownNotification(origin.templateKey());
            if (tpl != null) {
                if (tpl.title() != null && !tpl.title().isEmpty()) {
                    title = tpl.formatTitle(record.name(), facName, record.tier(), dirName, origin.displayName(),
                            epicenter.getX(), epicenter.getY(), epicenter.getZ());
                }
                if (tpl.subtitle() != null && !tpl.subtitle().isEmpty()) {
                    subtitle = tpl.formatSubtitle(record.name(), facName, record.tier(), dirName, origin.displayName(),
                            epicenter.getX(), epicenter.getY(), epicenter.getZ());
                }
                if (tpl.colorRgb() >= 0) colorRgb = tpl.colorRgb();
                if (tpl.sound() != null && !tpl.sound().isEmpty()) sound = tpl.sound();
                if (tpl.durationTicks() > 0) duration = tpl.durationTicks();
            }
        }

        HostileTownEvent.Established event = new HostileTownEvent.Established(level, record, title, subtitle, colorRgb, sound);
        MinecraftForge.EVENT_BUS.post(event);

        if (!event.isNotificationSuppressed()) {
            DominanceBroadcastHandler.sendTownNotification(
                    level, epicenter, 192.0,
                    event.getNotificationTitle(),
                    event.getNotificationSubtitle(),
                    event.getNotificationColorRgb(),
                    event.getNotificationSound(),
                    duration
            );
        }

        // 触发 town_established 城镇事件
        TownEventManager.trigger(level, record, "town_established", "town_center", epicenter, score);

        // 立即同步客户端地图图钉
        var svc = CivilAdventureMod.getScoreService();
        if (svc != null) {
            svc.syncToPlayers(level);
        }
        return record;
    }

    private static String defaultEstablishTitle(HostileTownRecord.OriginType origin) {
        return switch (origin) {
            case API_STRUCTURE -> "敌对前哨已降临";
            case NATURAL_STRUCTURE -> "发现敌对城镇";
            case DIRECT_COMMAND_API -> "敌对城镇已确立";
        };
    }

    private static String defaultEstablishSubtitle(HostileTownRecord rec, String facName, String dirName) {
        String dirPart = (dirName != null && !dirName.isEmpty()) ? (" · " + dirName) : "";
        return rec.name() + " (" + facName + " · Tier " + rec.tier() + dirPart + ")";
    }

    /**
     * 扫描中心点周围已加载区块内的派系方块/实体锚点。
     */
    private static void scanNearbyAnchors(ServerLevel level, BlockPos center, TownAnchorSpec spec, List<TownAnchor> out) {
        int r = spec.defaultScanRadius();
        int maxAnchors = 16;

        // 1. 扫描方块锚点
        if (!spec.blocks().isEmpty() || !spec.blockTags().isEmpty()) {
            int minY = Math.max(level.getMinBuildHeight(), center.getY() - 24);
            int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + 32);
            BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
            outer:
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > r * r) continue;
                    int x = center.getX() + dx;
                    int z = center.getZ() + dz;
                    if (!level.isLoaded(mpos.set(x, center.getY(), z))) continue;
                    for (int y = minY; y <= maxY; y++) {
                        mpos.set(x, y, z);
                        BlockState state = level.getBlockState(mpos);
                        if (spec.matchesBlock(state)) {
                            out.add(TownAnchor.block(mpos.immutable(), spec.describeBlock(state)));
                            if (out.size() >= maxAnchors) break outer;
                        }
                    }
                }
            }
        }

        // 2. 扫描实体锚点
        if (out.size() < maxAnchors && (!spec.entityTypes().isEmpty() || !spec.entityTags().isEmpty() || !spec.scoreboardTags().isEmpty())) {
            AABB box = new AABB(center).inflate(r);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (spec.matchesEntity(e)) {
                    out.add(TownAnchor.entity(e.getUUID(), e.blockPosition(), e.getType().toShortString()));
                    if (out.size() >= maxAnchors) break;
                }
            }
        }
    }

    // ===================================================================
    //  多锚点管理与三态防误杀巡检
    // ===================================================================

    public static HostileTownRecord addAnchor(ServerLevel level, UUID townId, TownAnchor anchor) {
        HostileTownStorage storage = HostileTownStorage.get(level);
        HostileTownRecord town = storage.getById(townId);
        if (town == null || anchor == null) return null;
        HostileTownRecord updated = town.withAddedAnchor(anchor);
        storage.putTown(updated);
        var svc = CivilAdventureMod.getScoreService();
        if (svc != null) svc.syncToPlayers(level);
        return updated;
    }

    public static boolean removeApiAnchor(ServerLevel level, UUID townId, String apiKey) {
        HostileTownStorage storage = HostileTownStorage.get(level);
        HostileTownRecord town = storage.getById(townId);
        if (town == null || apiKey == null) return false;
        List<TownAnchor> remaining = new ArrayList<>();
        TownAnchor removed = null;
        for (TownAnchor a : town.anchors()) {
            if (a.type() == TownAnchor.AnchorType.API && apiKey.equals(a.apiKey()) && removed == null) {
                removed = a;
            } else {
                remaining.add(a);
            }
        }
        if (removed == null) return false;
        handleAnchorLoss(level, storage, town, removed, removed.blockPos() != null ? removed.blockPos() : town.epicenter(), remaining);
        return true;
    }

    /**
     * 状态 B1：方块被破坏时即时精准检查是否命中某城镇方块锚点。
     */
    public static void onBlockBroken(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return;
        HostileTownStorage storage = HostileTownStorage.get(level);
        for (HostileTownRecord town : List.copyOf(storage.getActiveTowns())) {
            if (town.anchors().isEmpty()) continue;
            List<TownAnchor> remaining = null;
            TownAnchor hit = null;
            for (TownAnchor a : town.anchors()) {
                if (a.type() == TownAnchor.AnchorType.BLOCK && pos.equals(a.blockPos())) {
                    hit = a;
                    remaining = new ArrayList<>(town.anchors());
                    remaining.remove(a);
                    break;
                }
            }
            if (hit != null) {
                handleAnchorLoss(level, storage, town, hit, pos, remaining);
            }
        }
    }

    /**
     * 状态 B2：实体死亡时即时检查：
     * 1. 是否为某城镇实体锚点；
     * 2. 是否命中附近敌对城镇的分数死亡触发器 (town_score_triggers)。
     */
    public static void onLivingDeath(ServerLevel level, LivingEntity entity) {
        if (level == null || entity == null) return;
        HostileTownStorage storage = HostileTownStorage.get(level);
        UUID deadId = entity.getUUID();
        BlockPos deathPos = entity.blockPosition();

        for (HostileTownRecord town : List.copyOf(storage.getActiveTowns())) {
            // 1. 检查实体锚点
            if (!town.anchors().isEmpty()) {
                TownAnchor hit = null;
                for (TownAnchor a : town.anchors()) {
                    if (a.type() == TownAnchor.AnchorType.ENTITY && deadId.equals(a.entityUuid())) {
                        hit = a;
                        break;
                    }
                }
                if (hit != null) {
                    MISSING_ENTITY_STRIKES.remove(deadId);
                    List<TownAnchor> remaining = new ArrayList<>(town.anchors());
                    remaining.remove(hit);
                    handleAnchorLoss(level, storage, town, hit, deathPos, remaining);
                    if (remaining.isEmpty() && !town.anchorlessManaged()) {
                        continue;
                    }
                    town = storage.getById(town.id());
                    if (town == null) continue;
                }
            }

            // 2. 检查城镇死亡分数触发器
            FactionDefinition fac = FactionRegistry.getById(town.factionId());
            if (fac != null && !fac.townScoreTriggers().isEmpty()) {
                for (TownScoreTrigger trg : fac.townScoreTriggers()) {
                    double r2 = trg.radiusBlocks() * trg.radiusBlocks();
                    if (town.epicenter().distSqr(deathPos) <= r2 && trg.matches(entity)) {
                        modifyTownScore(level, town.id(), trg.operator(), trg.operand());
                        break;
                    }
                }
            }
        }
    }

    /**
     * 状态 A & C：低频巡检（每 100 ticks = 5 秒）校验已加载区块中的锚点存活状态；未加载区块彻底冻结不误杀。
     */
    public static void tickAnchorFallbackScan(ServerLevel level, long currentTick) {
        if (currentTick % 100 != 0) return;
        HostileTownStorage storage = HostileTownStorage.get(level);
        if (storage.getActiveTowns().isEmpty()) return;

        for (HostileTownRecord town : List.copyOf(storage.getActiveTowns())) {
            if (town.anchorlessManaged() || town.anchors().isEmpty()) continue;

            FactionDefinition fac = FactionRegistry.getById(town.factionId());
            TownAnchorSpec spec = fac != null ? fac.anchorSpec() : TownAnchorSpec.EMPTY;
            List<TownAnchor> remaining = new ArrayList<>(town.anchors().size());
            List<TownAnchor> lost = null;

            boolean anchorPosUpdated = false;
            for (TownAnchor a : town.anchors()) {
                boolean alive = true;
                TownAnchor nextAnchor = a;
                if (a.type() == TownAnchor.AnchorType.BLOCK && a.blockPos() != null) {
                    // 状态 A：未加载区块直接冻结保留
                    if (level.isLoaded(a.blockPos())) {
                        BlockState st = level.getBlockState(a.blockPos());
                        boolean isManual = "cmd_anchor".equals(a.label()) || "api".equals(a.label());
                        if (st.isAir() || (!isManual && !spec.isEmpty() && !spec.matchesBlock(st))) {
                            alive = false;
                        }
                    }
                } else if (a.type() == TownAnchor.AnchorType.ENTITY && a.entityUuid() != null) {
                    BlockPos refPos = a.blockPos() != null ? a.blockPos() : town.epicenter();
                    Entity e = level.getEntity(a.entityUuid());
                    if (e != null) {
                        MISSING_ENTITY_STRIKES.remove(a.entityUuid());
                        if (!e.isAlive()) {
                            alive = false;
                        } else if (e.blockPosition().distSqr(refPos) > 64.0) {
                            nextAnchor = TownAnchor.entity(e.getUUID(), e.blockPosition(), a.label());
                            anchorPosUpdated = true;
                        }
                    } else if (areNeighborhoodEntitiesLoaded(level, refPos)) {
                        // 仅当 3x3 邻域实体全部已加载且连续多次巡检仍找不到该实体时，才判定丢失，防止跨区块漫游误杀
                        int strikes = MISSING_ENTITY_STRIKES.merge(a.entityUuid(), 1, Integer::sum);
                        if (strikes >= MISSING_ENTITY_STRIKE_LIMIT) {
                            MISSING_ENTITY_STRIKES.remove(a.entityUuid());
                            alive = false;
                        }
                    } else {
                        MISSING_ENTITY_STRIKES.remove(a.entityUuid());
                    }
                }
                if (alive) {
                    remaining.add(nextAnchor);
                } else {
                    if (lost == null) lost = new ArrayList<>();
                    lost.add(a);
                }
            }

            if (lost != null && !lost.isEmpty()) {
                HostileTownRecord currentTown = town;
                List<TownAnchor> working = new ArrayList<>(town.anchors());
                for (TownAnchor lostAnchor : lost) {
                    working.remove(lostAnchor);
                    BlockPos lossPos = lostAnchor.blockPos() != null ? lostAnchor.blockPos() : currentTown.epicenter();
                    handleAnchorLoss(level, storage, currentTown, lostAnchor, lossPos, new ArrayList<>(working));
                    currentTown = storage.getById(currentTown.id());
                    if (currentTown == null) break;
                }
            } else if (anchorPosUpdated) {
                storage.putTown(town.withAnchors(remaining));
            }
        }
    }

    private static void handleAnchorLoss(ServerLevel level, HostileTownStorage storage, HostileTownRecord town,
                                         TownAnchor lostAnchor, BlockPos lossPos, List<TownAnchor> remaining) {
        HostileTownRecord updated = town.withAnchors(remaining);
        MinecraftForge.EVENT_BUS.post(new HostileTownEvent.AnchorDestroyed(level, updated, lostAnchor, lossPos, remaining.size()));
        TownEventManager.trigger(level, updated, "anchor_destroyed", "anchor_pos", lossPos, remaining.size());

        if (remaining.isEmpty() && !updated.anchorlessManaged()) {
            collapseTown(level, storage, updated);
        } else {
            storage.putTown(updated);
            var svc = CivilAdventureMod.getScoreService();
            if (svc != null) svc.syncToPlayers(level);
        }
    }

    public static void collapseTown(ServerLevel level, HostileTownStorage storage, HostileTownRecord town) {
        HostileTownRecord removed = storage.markConquered(town.id());
        if (removed == null) return;

        FactionDefinition fac = FactionRegistry.getById(removed.factionId());
        String facName = fac != null ? fac.getDisplayName() : removed.factionId().getPath();
        CivilAdventureMod.LOGGER.info("[civil_adventure][HostileTown] 敌对城镇锚点归零已坍塌: {} [{}] @ ({}, {}, {})",
                removed.name(), facName, removed.epicenter().getX(), removed.epicenter().getY(), removed.epicenter().getZ());

        MinecraftForge.EVENT_BUS.post(new HostileTownEvent.Collapsed(level, removed));

        String title = "敌对城镇已攻克";
        String subtitle = "已彻底瓦解 " + facName + " 城镇「" + removed.name() + "」";
        int color = 0x55FF88;
        String sound = "minecraft:ui.toast.challenge_complete";
        int duration = 110;

        TownDirectionDef dirDef = fac != null ? fac.getTownDirection(removed.directionId()) : null;
        String dirName = dirDef != null ? dirDef.displayName() : (removed.directionId().isEmpty() ? "默认" : removed.directionId());
        if (fac != null) {
            TownNotificationTemplate tpl = fac.getTownNotification("collapsed");
            if (tpl != null) {
                if (tpl.title() != null && !tpl.title().isEmpty()) {
                    title = tpl.formatTitle(removed.name(), facName, removed.tier(), dirName,
                            removed.origin().displayName(), removed.epicenter().getX(), removed.epicenter().getY(), removed.epicenter().getZ());
                }
                if (tpl.subtitle() != null && !tpl.subtitle().isEmpty()) {
                    subtitle = tpl.formatSubtitle(removed.name(), facName, removed.tier(), dirName,
                            removed.origin().displayName(), removed.epicenter().getX(), removed.epicenter().getY(), removed.epicenter().getZ());
                }
                if (tpl.colorRgb() >= 0) color = tpl.colorRgb();
                if (tpl.sound() != null && !tpl.sound().isEmpty()) sound = tpl.sound();
                if (tpl.durationTicks() > 0) duration = tpl.durationTicks();
            }
        }

        DominanceBroadcastHandler.sendTownNotification(level, removed.epicenter(), 224.0, title, subtitle, color, sound, duration);

        var svc = CivilAdventureMod.getScoreService();
        if (svc != null) svc.syncToPlayers(level);
    }

    // ===================================================================
    //  城镇分数四则运算与阶位演进
    // ===================================================================

    public static HostileTownRecord modifyTownScore(ServerLevel level, UUID townId, String op, float operand) {
        HostileTownStorage storage = HostileTownStorage.get(level);
        HostileTownRecord town = storage.getById(townId);
        if (town == null) return null;

        float oldScore = town.currentScore();
        int oldTier = town.tier();
        HostileTownRecord updated = town.withScoreOp(op, operand);
        storage.putTown(updated);

        MinecraftForge.EVENT_BUS.post(new HostileTownEvent.ScoreChanged(
                level, updated, oldScore, updated.currentScore(), oldTier, updated.tier()
        ));

        if (updated.tier() > oldTier) {
            TownEventManager.trigger(level, updated, "town_tier_up", "town_center", updated.epicenter(), updated.tier());
        }
        var svc = CivilAdventureMod.getScoreService();
        if (svc != null) svc.syncToPlayers(level);
        return updated;
    }
}
