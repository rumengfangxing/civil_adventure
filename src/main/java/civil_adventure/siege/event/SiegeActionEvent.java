package civil_adventure.siege.event;

import civil_adventure.cluster.MacroCluster;
import civil_adventure.siege.HostileTerritoryNode;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

import java.util.Map;

/**
 * 攻城与领地演进动作事件：供 KubeJS 捕获并编写高阶脚本。
 */
public class SiegeActionEvent extends Event {

    private final ServerLevel level;
    private final String eventName;
    private final MacroCluster cluster;
    private final HostileTerritoryNode node;
    private final BlockPos epicenter;
    private final Map<String, String> placeholders;

    public SiegeActionEvent(ServerLevel level, String eventName, MacroCluster cluster,
                             HostileTerritoryNode node, BlockPos epicenter,
                             Map<String, String> placeholders) {
        this.level = level;
        this.eventName = eventName;
        this.cluster = cluster;
        this.node = node;
        this.epicenter = epicenter;
        this.placeholders = placeholders;
    }

    public ServerLevel getLevel() { return level; }
    public String getEventName() { return eventName; }
    public MacroCluster getCluster() { return cluster; }
    public HostileTerritoryNode getNode() { return node; }
    public BlockPos getEpicenter() { return epicenter; }
    public Map<String, String> getPlaceholders() { return placeholders; }
    public String getPlaceholder(String key) { return placeholders.get(key); }
}
