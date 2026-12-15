package civil_adventure.siege;

import civil_adventure.cluster.MacroCluster;
import civil_adventure.faction.FactionDefinition;
import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维度级敌对虚拟领地节点管理器：
 * 1. 跟踪敌对聚类的警戒张力状态机与攻城反扑；
 * 2. 已关闭自然结构自动建镇：敌对城镇仅由 KubeJS/API、指令或事件显式确立，此处仅同步已确立城镇的聚类覆盖范围；
 * 3. 已彻底移除“冒险区自然扩张自动确立城镇”与“聚类消失自动瓦解城镇”（敌对城镇现在与冒险区完全解耦，由锚点与 API 维护）。
 */
public class HostileTerritoryNodeManager {

    private final Map<Integer, HostileTerritoryNode> nodesByClusterId = new ConcurrentHashMap<>();

    public synchronized void syncClusters(Collection<MacroCluster> clusters) {
        syncClusters(null, clusters);
    }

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

        // 2. 仅同步已确立敌对城镇的聚类区块范围，不再由自然结构自动建镇
        if (level != null) {
            syncPinnedTownChunkCounts(level, activeHostileClusters.values());
        }
    }

    private void syncPinnedTownChunkCounts(ServerLevel level, Collection<MacroCluster> hostileClusters) {
        HostileTownStorage storage = HostileTownStorage.get(level);

        for (MacroCluster cluster : hostileClusters) {
            FactionDefinition dom = cluster.getDominantFaction();
            if (dom == null || dom.isCivilization()) continue;

            // 更新钉在该聚类上的同派系城镇所覆盖的区块范围，并在范围变动时触发 zone_range_changed 事件
            List<HostileTownRecord> pinnedTowns = storage.getTownsInCluster(cluster, dom.id());
            for (HostileTownRecord town : pinnedTowns) {
                if (town.chunkCount() != cluster.getChunkCount()) {
                    int diff = cluster.getChunkCount() - town.chunkCount();
                    HostileTownRecord updated = town.withUpdatedChunkCount(cluster.getChunkCount());
                    storage.putTown(updated);
                    if (Math.abs(diff) >= 2) {
                        TownEventManager.trigger(level, updated, "zone_range_changed", "zone_edge", null, cluster.getChunkCount());
                    }
                }
            }
        }
    }

    public void onThreatDeducted(ServerLevel level, MacroCluster cluster, float deductedScore) {
        if (cluster == null || !cluster.hasDominance() || cluster.getDominantIndex() <= 0) return;

        HostileTerritoryNode node = nodesByClusterId.get(cluster.getId());
        if (node == null) return;

        long currentTick = level.getGameTime();
        if (node.isLockedOut(currentTick)) return;

        boolean allowImmediateTrigger = (currentTick - node.getLastDeductionTick()) >= 40L;
        if (allowImmediateTrigger) {
            boolean triggeredImmediate = SiegeEventManager.triggerEvents(level, cluster, node, "threat_deducted", deductedScore);
            if (triggeredImmediate) {
                node.triggerSiege(currentTick, 2400L);
                return;
            }
        }

        boolean tensionFull = node.onScoreDeducted(deductedScore, currentTick, 2.0f);
        if (tensionFull) {
            boolean triggered = SiegeEventManager.triggerEvents(level, cluster, node, "tension_full", node.getAlertTension());
            node.triggerSiege(currentTick, triggered ? 4800L : 1200L);
        }
    }

    public void tick(ServerLevel level, long currentTick) {
        if (currentTick % 20 != 0) return;

        // 驱动低频锚点防误杀巡检
        HostileTownLifecycleManager.tickAnchorFallbackScan(level, currentTick);

        long gameTime = level.getGameTime();
        boolean isIntervalPulse = (currentTick % 1200 == 0);
        for (HostileTerritoryNode node : nodesByClusterId.values()) {
            node.tickDecay(gameTime);

            if (isIntervalPulse && !node.isLockedOut(gameTime) && level.isLoaded(node.getEpicenter())) {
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
    }
}
