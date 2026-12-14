package civil_adventure.faction;

import civil_adventure.data.EntityConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;

/**
 * 冒险区第一层增幅规则（支持按实体 ID、实体标签 #ns:tag 或记分板 Tag 匹配）。
 * 可同时施加属性加成、药水效果与临时记分板 Tag（离开领地后自动剥离）。
 */
public record EntityBuffRule(
        String id,
        MatchType matchType,
        ResourceLocation entityId,
        TagKey<EntityType<?>> entityTag,
        String scoreboardTag,
        List<EntityConfig.AttrMod> attributes,
        List<EntityConfig.EffectDef> effects,
        List<String> grantTags
) {
    public enum MatchType {
        ENTITY_ID,
        ENTITY_TAG,
        SCOREBOARD_TAG,
        WILDCARD
    }

    public boolean matches(LivingEntity entity) {
        if (entity == null) return false;
        return switch (matchType) {
            case WILDCARD -> true;
            case ENTITY_ID -> {
                if (entityId == null) yield false;
                ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
                yield entityId.equals(key);
            }
            case ENTITY_TAG -> entityTag != null && entity.getType().is(entityTag);
            case SCOREBOARD_TAG -> scoreboardTag != null && !scoreboardTag.isEmpty()
                    && entity.getTags().contains(scoreboardTag);
        };
    }
}
