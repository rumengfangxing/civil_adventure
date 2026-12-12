package civil_adventure.siege;

import civil_adventure.CivilAdventureMod;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.network.AdventureNotificationPayload;
import civil_adventure.override.CivillisStructureTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维度级敌对虚拟领地节点与敌对城镇生命周期管理器：
 * 1. 跟踪当前维度内所有敌对聚类的警戒张力状态机、攻城反扑与防抖锁死计时；
 * 2. 统一管理【自然高危结构】、【生态扩散演化】与【手动自定义】三类敌对城镇的持久化确立、动态阶位演进与攻克坍塌广播。
 */
public class HostileTerritoryNodeManager {

    /** 生态扩散自然长成敌对城镇的门槛：区块数 >= 6、统治总分 >= 150、连续稳定 3 次聚类刷新 */
    private static final int ORGANIC_TOWN_MIN_CHUNKS = 6;
    private static final float ORGANIC_TOWN_MIN_SCORE = 150.0f;
    private static final int ORGANIC_TOWN_STABILITY_SYNCS = 3;

    /** 自然结构/自定义据点确立敌对城镇的门槛：统治总分 >= 120 */
    private static final float STRUCTURE_TOWN_MIN_SCORE = 120.0f;

    private final Map<Integer, HostileTerritoryNode> nodesByClusterId = new ConcurrentHashMap<>();
    /** 未确立城镇的生态扩散聚类的稳定计数（按质心粗粒度区块坐标索引） */
    private final Map<Long, Integer> organicGrowthStability = new ConcurrentHashMap<>();

    /**
     * 兼容旧版签名（不含 level 时仅同步内存节点）
     */
    public synchronized void syncClusters(Collection<MacroCluster> clusters) {
        syncClusters(null, clusters);
    }

    /**
     * 同步当前聚类列表，自动增删/迁移虚拟据点节点，并驱动持久化敌对城镇的确立、更新与攻克结算。
     */
    public synchronized void syncClusters(ServerLevel level, Collection<MacroCluster> clusters) {
        Map<Integer, MacroCluster> activeHostileClusters = new HashMap<>();
        for (MacroCluster c : clusters) {
            if (c.hasDominance() && c.getDominantIndex() > 0 && c.getDominantTotalScore() >= 50.0f) {
                activeHostileClusters.put(c.getId(), c);
            }
        }

        // 1. 迁移/重建内存虚拟核心节点
        List<HostileTerritoryNode> previousNodes = new ArrayList<>(nodesByClusterId.values());
        Set<HostileTerritoryNode> migratedOldNodes = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Integer, HostileTerritoryNode> nextMap = new ConcurrentHashMap<>();

        for (MacroCluster c : activeHostileClusters.values()) {
            HostileTerritoryNode existing = nodesByClusterId.get(c.getId());
            if (existing != null && existing.getFactionIndex() == c.getDominantIndex() && !migratedOldNodes.contains(existing)) {
                existing.updateState(c.getEpicenter(), c.getDominantIndex(), c.getDominantTotalScore());
                migratedOldNodes.add(existing);
                nextMap.put(c.getId(), existing);
                continue;
            }

            HostileTerritoryNode bestMatch = null;
            double bestDistSqr = 64.0 * 64.0;
            for (HostileTerritoryNode oldNode : previousNodes) {
                if (migratedOldNodes.contains(oldNode)) continue;
                if (oldNode.getFactionIndex() != c.getDominantIndex()) continue;

                boolean containsOldEpicenter = c.containsBlock(oldNode.getEpicenter());
                double distSqr = oldNode.getEpicenter().distSqr(c.getEpicenter());
                if (containsOldEpicenter || distSqr <= bestDistSqr) {
                    if (bestMatch == null || distSqr < bestDistSqr) {
                        bestMatch = oldNode;
                        bestDistSqr = distSqr;
                    }
                }
            }

            if (bestMatch != null) {
                bestMatch.updateClusterId(c.getId());
                bestMatch.updateState(c.getEpicenter(), c.getDominantIndex(), c.getDominantTotalScore());
                migratedOldNodes.add(bestMatch);
                nextMap.put(c.getId(), bestMatch);
            } else {
                nextMap.put(c.getId(), new HostileTerritoryNode(c.getId(), c.getEpicenter(), c.getDominantIndex(), c.getDominantTotalScore()));
            }
        }

        nodesByClusterId.clear();
        nodesByClusterId.putAll(nextMap);

        // 2. 驱动持久化敌对城镇（HostileTownStorage）确立与攻克结算
        if (level != null) {
            reconcilePersistentHostileTowns(level, activeHostileClusters.values());
        }
    }

    private void reconcilePersistentHostileTowns(ServerLevel level, Collection<MacroCluster> hostileClusters) {
        HostileTownStorage townStorage = HostileTownStorage.get(level);
        Set<UUID> matchedTownIds = new HashSet<>();
        Set<Long> activeOrganicKeys = new HashSet<>();

        for (MacroCluster cluster : hostileClusters) {
            FactionDefinition dom = cluster.getDominantFaction();
            if (dom == null || dom.isCivilization()) continue;

            // 先尝试匹配已确立的同派系敌对城镇（聚类覆盖其质心，或质心距离 <= 96 格）
            HostileTownRecord matched = null;
            double bestDistSqr = 96.0 * 96.0;
            for (HostileTownRecord town : townStorage.getActiveTowns()) {
                if (matchedTownIds.contains(town.id())) continue;
                if (!town.factionId().equals(dom.id())) continue;
                boolean covers = cluster.containsBlock(town.epicenter());
                double d2 = town.epicenter().distSqr(cluster.getEpicenter());
                if (covers || d2 <= bestDistSqr) {
                    if (matched == null || d2 < bestDistSqr) {
                        matched = town;
                        bestDistSqr = d2;
                    }
                }
            }

            if (matched != null) {
                matchedTownIds.add(matched.id());
                HostileTownRecord updated = matched.withUpdatedState(
                        cluster.getEpicenter(),
                        cluster.getDominantTotalScore(),
                        cluster.getChunkCount()
                );
                townStorage.putTown(updated);
                continue;
            }

            // 未匹配已有城镇：评估是否满足确立条件
            HostileTownRecord.OriginType origin = detectTownOrigin(level, cluster, dom);
            if (origin == HostileTownRecord.OriginType.NATURAL_STRUCTURE || origin == HostileTownRecord.OriginType.CUSTOM) {
                if (cluster.getDominantTotalScore() >= STRUCTURE_TOWN_MIN_SCORE) {
                    HostileTownRecord created = establishTown(level, townStorage, cluster, dom, origin);
                    matchedTownIds.add(created.id());
                }
            } else if (cluster.getChunkCount() >= ORGANIC_TOWN_MIN_CHUNKS
                    && cluster.getDominantTotalScore() >= ORGANIC_TOWN_MIN_SCORE) {
                long stabKey = ChunkCoordPacker.pack(
                        cluster.getEpicenter().getX() >> 6,
                        cluster.getEpicenter().getZ() >> 6
                );
                activeOrganicKeys.add(stabKey);
                int count = organicGrowthStability.merge(stabKey, 1, Integer::sum);
                if (count >= ORGANIC_TOWN_STABILITY_SYNCS) {
                    organicGrowthStability.remove(stabKey);
                    HostileTownRecord created = establishTown(level, townStorage, cluster, dom, HostileTownRecord.OriginType.ORGANIC_GROWTH);
                    matchedTownIds.add(created.id());
                }
            }
        }

        // 清理不再达标的生态扩散稳定计数
        organicGrowthStability.keySet().retainAll(activeOrganicKeys);

        // 检查已加载区块中失去敌对聚类支撑的敌对城镇 -> 攻克坍塌！
        List<HostileTownRecord> conquered = new ArrayList<>();
        for (HostileTownRecord town : townStorage.getActiveTowns()) {
            if (matchedTownIds.contains(town.id())) continue;
            if (!level.isLoaded(town.epicenter())) continue;
            conquered.add(town);
        }

        for (HostileTownRecord town : conquered) {
            HostileTownRecord removed = townStorage.markConquered(town.id());
            if (removed != null) {
                FactionDefinition fac = FactionRegistry.getById(removed.factionId());
                String facName = fac != null ? fac.getDisplayName() : removed.factionId().getPath();
                CivilAdventureMod.LOGGER.info("[civil_adventure][HostileTown] 敌对城镇已被攻克: {} [{} | {}] 位于 ({}, {}, {})",
                        removed.name(), facName, removed.origin().displayName(),
                        removed.epicenter().getX(), removed.epicenter().getY(), removed.epicenter().getZ());
                notifyNearbyPlayers(
                        level,
                        removed.epicenter(),
                        160.0,
                        "§a【敌对城镇已攻克】",
                        "§f已彻底肃清 §e" + facName + "§f 城镇「" + removed.name() + "」",
                        0x55FF88,
                        "minecraft:ui.toast.challenge_complete"
                );
            }
        }
    }

    private HostileTownRecord.OriginType detectTownOrigin(ServerLevel level, MacroCluster cluster, FactionDefinition dom) {
        // 先检查是否关联自定义据点
        for (CustomTerritoryRecord custom : CustomTerritoryStorage.get(level).getAll()) {
            if (custom.factionId().equals(dom.id()) && cluster.containsBlock(custom.center())) {
                return HostileTownRecord.OriginType.CUSTOM;
            }
        }
        // 再检查聚类内是否包含未肃清的该派系自然结构
        for (long key : cluster.getChunkKeys()) {
            int cx = ChunkCoordPacker.unpackCx(key);
            int cz = ChunkCoordPacker.unpackCz(key);
            for (CivillisStructureTracker.ActiveStructure as : CivillisStructureTracker.getActiveStructures(level, cx, cz)) {
                if (as.faction().index() == dom.index() && as.remainingScore() > 0.0) {
                    return HostileTownRecord.OriginType.NATURAL_STRUCTURE;
                }
            }
        }
        return HostileTownRecord.OriginType.ORGANIC_GROWTH;
    }

    private HostileTownRecord establishTown(ServerLevel level, HostileTownStorage storage,
                                            MacroCluster cluster, FactionDefinition dom,
                                            HostileTownRecord.OriginType origin) {
        int seq = storage.nextTownNumber();
        String name = dom.getDisplayName() + "据点 #" + seq;
        if (origin == HostileTownRecord.OriginType.CUSTOM) {
            for (CustomTerritoryRecord custom : CustomTerritoryStorage.get(level).getAll()) {
                if (custom.factionId().equals(dom.id()) && cluster.containsBlock(custom.center())) {
                    name = custom.name();
                    break;
                }
            }
        }

        HostileTownRecord record = new HostileTownRecord(
                UUID.randomUUID(),
                name,
                dom.id(),
                cluster.getEpicenter(),
                origin,
                HostileTownRecord.computeTier(cluster.getDominantTotalScore()),
                cluster.getDominantTotalScore(),
                cluster.getDominantTotalScore(),
                cluster.getChunkCount(),
                level.getGameTime()
        );
        storage.putTown(record);

        CivilAdventureMod.LOGGER.info("[civil_adventure][HostileTown] 新敌对城镇确立: {} [{} | {} | Tier {}] 位于 ({}, {}, {}) | 区块: {} | 威胁分: {}",
                record.name(), dom.id(), origin.displayName(), record.tier(),
                record.epicenter().getX(), record.epicenter().getY(), record.epicenter().getZ(),
                record.chunkCount(), String.format("%.1f", record.currentScore()));

        notifyNearbyPlayers(
                level,
                record.epicenter(),
                128.0,
                "§c【敌对城镇已确立】",
                "§f" + record.name() + " §7(" + origin.displayName() + " · Tier " + record.tier() + ")",
                dom.colorRgb(),
                dom.dominanceSound()
        );
        return record;
    }

    private void notifyNearbyPlayers(ServerLevel level, BlockPos center, double radius,
                                     String title, String subtitle, int colorRgb, String sound) {
        double r2 = radius * radius;
        AdventureNotificationPayload pkt = new AdventureNotificationPayload(title, subtitle, colorRgb, sound);
        for (ServerPlayer player : level.players()) {
            if (player.blockPosition().distSqr(center) <= r2) {
                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), pkt);
            }
        }
    }

    /**
     * 当某领地受到压制扣分或方块破坏时触发
     */
    public void onThreatDeducted(ServerLevel level, MacroCluster cluster, float deductedScore) {
        if (cluster == null || !cluster.hasDominance() || cluster.getDominantIndex() <= 0) return;

        HostileTerritoryNode node = nodesByClusterId.get(cluster.getId());
        if (node == null) return;

        long currentTick = level.getGameTime();
        if (node.isLockedOut(currentTick)) return;

        // 防高频刷事件：若距离上次压制扣分不足 40 ticks，仅累加张力，不高频触发 threat_deducted 即时动作
        boolean allowImmediateTrigger = (currentTick - node.getLastDeductionTick()) >= 40L;

        // 1. 尝试触发基于单次扣分的即时事件 (threat_deducted)
        if (allowImmediateTrigger) {
            boolean triggeredImmediate = SiegeEventManager.triggerEvents(level, cluster, node, "threat_deducted", deductedScore);
            if (triggeredImmediate) {
                node.triggerSiege(currentTick, 2400L);
                return;
            }
        }

        // 2. 累加警戒张力值并判定防抖锁
        boolean tensionFull = node.onScoreDeducted(deductedScore, currentTick, 2.0f);
        if (tensionFull) {
            boolean triggered = SiegeEventManager.triggerEvents(level, cluster, node, "tension_full", node.getAlertTension());
            node.triggerSiege(currentTick, triggered ? 4800L : 1200L);
        }
    }

    /**
     * 周期性 Tick：驱动衰减与心跳事件脉冲
     */
    public void tick(ServerLevel level, long currentTick) {
        if (currentTick % 20 != 0) return;

        boolean isIntervalPulse = (currentTick % 1200 == 0);

        for (HostileTerritoryNode node : nodesByClusterId.values()) {
            node.tickDecay(currentTick);

            // 未加载区块的休眠领地不执行 interval_pulse 探针与建筑扩张，防止同步加载区块造成性能尖峰
            if (isIntervalPulse && !node.isLockedOut(currentTick) && level.isLoaded(node.getEpicenter())) {
                MacroCluster cluster = civil_adventure.CivilAdventureMod.getScoreService() != null
                        ? civil_adventure.CivilAdventureMod.getScoreService().getClusterManager(level.dimension().location()).getClusterAt(node.getEpicenter())
                        : null;

                if (cluster != null && cluster.hasDominance()) {
                    SiegeEventManager.triggerEvents(level, cluster, node, "interval_pulse", node.getAlertTension());
                }
            }
        }
    }

    public HostileTerritoryNode getNode(int clusterId) {
        return nodesByClusterId.get(clusterId);
    }

    public Collection<HostileTerritoryNode> getAllNodes() {
        return Collections.unmodifiableCollection(nodesByClusterId.values());
    }

    public void clear() {
        nodesByClusterId.clear();
        organicGrowthStability.clear();
    }
}
