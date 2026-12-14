package civil_adventure.faction;

import civil_adventure.data.EntityConfig;

import java.util.List;

/**
 * 敌对城镇第二层增幅条目（带唯一 ID 与展示名，可供压制器侦测并由玩家自选镇压）。
 */
public record TownBuffEntry(
        String id,
        String displayName,
        int minTier,
        String targetFilter,
        List<EntityConfig.AttrMod> attributes,
        List<EntityConfig.EffectDef> effects,
        List<String> grantTags,
        String costItem,
        int costCount
) {
    /**
     * 判断该条目是否作用于指定白名单身份的生物。
     * targetFilter 支持 "whitelisted"（默认）、"non_whitelisted"、"all"。
     */
    public boolean appliesTo(boolean isWhitelisted) {
        if (targetFilter == null || targetFilter.isEmpty() || "whitelisted".equalsIgnoreCase(targetFilter)) {
            return isWhitelisted;
        }
        if ("non_whitelisted".equalsIgnoreCase(targetFilter)) {
            return !isWhitelisted;
        }
        return "all".equalsIgnoreCase(targetFilter);
    }
}
