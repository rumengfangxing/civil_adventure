package civil_adventure.siege;

import civil_adventure.cluster.MacroCluster;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维度级敌对虚拟领地节点管理器：
 * 跟踪当前维度内所有敌对聚类的警戒张力状态机、攻城反扑与防抖锁死计时。
 * 修复 C-02：在 syncClusters 时通过空间重叠与中心点邻近度匹配迁移旧节点，防止 rebuildClusters 重构重置张力与防抖锁。
 */
public class HostileTerritoryNodeManager {

    private final Map<Integer, HostileTerritoryNode> nodesByClusterId = new ConcurrentHashMap<>();

    /**
     * 同步当前聚类列表，自动增删或迁移更新虚拟据点节点
     */
    public synchronized void syncClusters(Collection<MacroCluster> clusters) {
        Map<Integer, MacroCluster> activeHostileClusters = new HashMap<>();
        for (MacroCluster c : clusters) {
            if (c.hasDominance() && c.getDominantIndex() > 0 && c.getDominantTotalScore() >= 50.0f) {
                activeHostileClusters.put(c.getId(), c);
            }
        }

        // 保存现有的全部节点池，用于跨 clusterId 空间匹配平滑迁移
        List<HostileTerritoryNode> previousNodes = new ArrayList<>(nodesByClusterId.values());
        Set<HostileTerritoryNode> migratedOldNodes = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Integer, HostileTerritoryNode> nextMap = new ConcurrentHashMap<>();

        for (MacroCluster c : activeHostileClusters.values()) {
            // 1. 若 ID 直接命中且阵营一致，直接复用
            HostileTerritoryNode existing = nodesByClusterId.get(c.getId());
            if (existing != null && existing.getFactionIndex() == c.getDominantIndex() && !migratedOldNodes.contains(existing)) {
                existing.updateState(c.getEpicenter(), c.getDominantIndex(), c.getDominantTotalScore());
                migratedOldNodes.add(existing);
                nextMap.put(c.getId(), existing);
                continue;
            }

            // 2. 按同阵营 + 空间包含或中心点邻近度（<= 64 格）寻找重构前的旧节点并平滑迁移状态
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
    }
}
