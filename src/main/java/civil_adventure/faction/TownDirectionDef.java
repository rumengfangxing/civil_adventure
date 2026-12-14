package civil_adventure.faction;

import java.util.ArrayList;
import java.util.List;

/**
 * 敌对城镇宏观发展方向（Archetype）。
 * 城镇确立时随机抽取或由指令/API 指定一个宏观方向，升级时优先深化该方向，
 * 同时决定该城镇激活的增幅条目池与专属城镇事件集合。
 */
public record TownDirectionDef(
        String id,
        String displayName,
        double weight,
        List<TownBuffEntry> buffs,
        List<String> eventIds
) {
    /**
     * 获取当前阶位下本方向已激活的所有城镇增幅条目。
     */
    public List<TownBuffEntry> getBuffsForTier(int tier) {
        if (buffs == null || buffs.isEmpty()) return List.of();
        List<TownBuffEntry> result = new ArrayList<>();
        for (TownBuffEntry entry : buffs) {
            if (tier >= entry.minTier()) {
                result.add(entry);
            }
        }
        return result;
    }
}
