package civil_adventure.faction;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;

/**
 * 派系敌对城镇锚点规格定义。
 * 支持方块、方块标签、实体、实体标签与记分板 Tag，供城镇确立扫描与三态防误杀校验使用。
 */
public record TownAnchorSpec(
        Set<Block> blocks,
        List<TagKey<Block>> blockTags,
        Set<EntityType<?>> entityTypes,
        List<TagKey<EntityType<?>>> entityTags,
        Set<String> scoreboardTags,
        int defaultScanRadius
) {
    public static final TownAnchorSpec EMPTY = new TownAnchorSpec(
            Set.of(), List.of(), Set.of(), List.of(), Set.of(), 32
    );

    public boolean isEmpty() {
        return blocks.isEmpty() && blockTags.isEmpty()
                && entityTypes.isEmpty() && entityTags.isEmpty()
                && scoreboardTags.isEmpty();
    }

    public boolean matchesBlock(BlockState state) {
        if (state == null || state.isAir()) return false;
        Block block = state.getBlock();
        if (blocks.contains(block)) return true;
        if (!blockTags.isEmpty()) {
            for (TagKey<Block> tag : blockTags) {
                if (state.is(tag)) return true;
            }
        }
        return false;
    }

    public boolean matchesEntity(LivingEntity entity) {
        if (entity == null || !entity.isAlive()) return false;
        if (entityTypes.contains(entity.getType())) return true;
        if (!entityTags.isEmpty()) {
            for (TagKey<EntityType<?>> tag : entityTags) {
                if (entity.getType().is(tag)) return true;
            }
        }
        if (!scoreboardTags.isEmpty()) {
            for (String tag : scoreboardTags) {
                if (entity.getTags().contains(tag)) return true;
            }
        }
        return false;
    }

    public String describeBlock(BlockState state) {
        if (state == null) return "block";
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return key != null ? key.toString() : "block";
    }
}
