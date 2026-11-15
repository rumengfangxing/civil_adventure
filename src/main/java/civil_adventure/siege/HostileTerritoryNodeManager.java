package civil_adventure.siege;

import civil_adventure.cluster.MacroCluster;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维度级敌对虚拟领地节点管理器：
 * 跟踪当前维度内所有敌对聚类的警戒张力状态机、攻城反扑与防抖锁死计时。
 */
public class HostileTerritoryNodeManager {

    private final Map<Integer, HostileTerritoryNode> nodesByClusterId = new ConcurrentHashMap<>();

    /**
     * 同步当前聚类列表，自动增删或更新虚拟据点节点
     */
    public synchronized void syncClusters(Collection<MacroCluster> clusters) {
        Map<Integer, MacroCluster> activeHostileClusters = new HashMap<>();
        for (MacroCluster c : clusters) {
            if (c.hasDominance() && c.getDominantIndex() > 0) { // 非文明敌对领地
                activeHostileClusters.put(c.getId(), c);
            }
        }

        // 移除已瓦解的聚类节点
        nodesByClusterId.keySet().removeIf(id -> !activeHostileClusters.containsKey(id));

        // 更新或创建节点
        for (MacroCluster c : activeHostileClusters.values()) {
            HostileTerritoryNode node = nodesByClusterId.computeIfAbsent(c.getId(),
                    id -> new HostileTerritoryNode(id, c.getEpicenter(), c.getDominantIndex(), c.getDominantTotalScore()));
            node.updateState(c.getEpicenter(), c.getDominantIndex(), c.getDominantTotalScore());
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

        // 1. 尝试触发基于单次扣分的即时事件 (threat_deducted)
        SiegeEventManager.triggerEvents(level, cluster, node, "threat_deducted", deductedScore);

        // 2. 累加警戒张力值并判定防抖锁
        boolean tensionFull = node.onScoreDeducted(deductedScore, currentTick, 2.0f);
        if (tensionFull) {
            boolean triggered = SiegeEventManager.triggerEvents(level, cluster, node, "tension_full", node.getAlertTension());
            if (triggered) {
                // 攻城反扑成功触发，进入 4 分钟 (4800 ticks) 防抖冷却锁
                node.triggerSiege(currentTick, 4800L);
            }
        }
    }

    /**
     * 周期性 Tick：驱动心跳事件脉冲
     */
    public void tick(ServerLevel level, long currentTick) {
        if (currentTick % 1200 != 0) return; // 每 60 秒检查一次

        for (HostileTerritoryNode node : nodesByClusterId.values()) {
            MacroCluster cluster = civil_adventure.CivilAdventureMod.getScoreService() != null
                    ? civil_adventure.CivilAdventureMod.getScoreService().getClusterManager(level.dimension().location()).getClusterAt(node.getEpicenter())
                    : null;

            if (cluster != null && cluster.hasDominance()) {
                SiegeEventManager.triggerEvents(level, cluster, node, "interval_pulse", node.getAlertTension());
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
