package civil_adventure.siege.event;

import civil_adventure.cluster.MacroCluster;
import civil_adventure.siege.HostileTownRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

import java.util.Map;

/**
 * 敌对城镇自定义事件触发总入口（Forge EventBus，可取消）。
 * 供外部模组与 KubeJS 直接响应城镇事件（如 anchor_destroyed / suppressor_active / zone_score_changed / town_tier_up / command / api）。
 */
@Cancelable
public class TownEventTriggerEvent extends Event {

    private final ServerLevel level;
    private final HostileTownRecord town;
    private final MacroCluster cluster;
    private final String triggerType;
    private final String sourceType;
    private final BlockPos sourcePos;
    private final float triggerValue;
    private final Map<String, String> placeholders;

    public TownEventTriggerEvent(ServerLevel level, HostileTownRecord town, MacroCluster cluster,
                                 String triggerType, String sourceType, BlockPos sourcePos,
                                 float triggerValue, Map<String, String> placeholders) {
        this.level = level;
        this.town = town;
        this.cluster = cluster;
        this.triggerType = triggerType;
        this.sourceType = sourceType;
        this.sourcePos = sourcePos;
        this.triggerValue = triggerValue;
        this.placeholders = placeholders;
    }

    public ServerLevel getLevel() { return level; }
    public HostileTownRecord getTown() { return town; }
    public MacroCluster getCluster() { return cluster; }
    public String getTriggerType() { return triggerType; }
    public String getSourceType() { return sourceType; }
    public BlockPos getSourcePos() { return sourcePos; }
    public float getTriggerValue() { return triggerValue; }
    public Map<String, String> getPlaceholders() { return placeholders; }
}
