package civil_adventure.faction;

import civil_adventure.data.EntityConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.*;

/**
 * 派系完整规格定义。
 * 遵循 2.0-FINAL 架构规范：
 * - 紧凑 byte 索引
 * - 独立危险方块列表与权重
 * - 关联冒险区结构 (Structures)、按结构独立初始分 (structure_scores) 与默认兜底分
 * - 是 / 非 (is / not) Tags
 * - 实体白名单 (tags + entity types)
 * - 优势增益属性与药水效果
 * - 地缘易帜优势态标语与广播效果 (dominance broadcast)
 */
public final class FactionDefinition {

    public static final ResourceLocation CIVILIZATION_ID = new ResourceLocation("civil", "civilization");
    public static final ResourceLocation ADVENTURE_ID = new ResourceLocation("civil_adventure", "adventure");

    private final ResourceLocation id;
    private final byte index;
    private final String nameTranslationKey;
    private final int colorRgb;
    private final double minDominanceScore;
    private final String isTag;
    private final String notTag;
    private final Set<TagKey<EntityType<?>>> entityWhitelistTags;
    private final Set<EntityType<?>> entityWhitelistTypes;
    private final Map<Block, Double> blockWeights;
    private final List<TagKey<Block>> blockTags;
    private final Set<ResourceLocation> structureIds;
    private final Set<TagKey<Structure>> structureTags;
    private final Map<ResourceLocation, Double> structureScores;
    private final double structureBaseScore;
    private final List<EntityConfig.AttrMod> attributeModifiers;
    private final List<EntityConfig.EffectDef> potionEffects;

    private final String dominanceTitle;
    private final String dominanceSlogan;
    private final String dominanceSound;

    public FactionDefinition(
            ResourceLocation id,
            byte index,
            String nameTranslationKey,
            int colorRgb,
            double minDominanceScore,
            String isTag,
            String notTag,
            Set<TagKey<EntityType<?>>> entityWhitelistTags,
            Set<EntityType<?>> entityWhitelistTypes,
            Map<Block, Double> blockWeights,
            List<TagKey<Block>> blockTags,
            Set<ResourceLocation> structureIds,
            Set<TagKey<Structure>> structureTags,
            double structureBaseScore,
            List<EntityConfig.AttrMod> attributeModifiers,
            List<EntityConfig.EffectDef> potionEffects
    ) {
        this(id, index, nameTranslationKey, colorRgb, minDominanceScore, isTag, notTag,
                entityWhitelistTags, entityWhitelistTypes, blockWeights, blockTags,
                structureIds, structureTags, Map.of(), structureBaseScore, attributeModifiers, potionEffects,
                null, null, null);
    }

    public FactionDefinition(
            ResourceLocation id,
            byte index,
            String nameTranslationKey,
            int colorRgb,
            double minDominanceScore,
            String isTag,
            String notTag,
            Set<TagKey<EntityType<?>>> entityWhitelistTags,
            Set<EntityType<?>> entityWhitelistTypes,
            Map<Block, Double> blockWeights,
            List<TagKey<Block>> blockTags,
            Set<ResourceLocation> structureIds,
            Set<TagKey<Structure>> structureTags,
            double structureBaseScore,
            List<EntityConfig.AttrMod> attributeModifiers,
            List<EntityConfig.EffectDef> potionEffects,
            String dominanceTitle,
            String dominanceSlogan,
            String dominanceSound
    ) {
        this(id, index, nameTranslationKey, colorRgb, minDominanceScore, isTag, notTag,
                entityWhitelistTags, entityWhitelistTypes, blockWeights, blockTags,
                structureIds, structureTags, Map.of(), structureBaseScore, attributeModifiers, potionEffects,
                dominanceTitle, dominanceSlogan, dominanceSound);
    }

    public FactionDefinition(
            ResourceLocation id,
            byte index,
            String nameTranslationKey,
            int colorRgb,
            double minDominanceScore,
            String isTag,
            String notTag,
            Set<TagKey<EntityType<?>>> entityWhitelistTags,
            Set<EntityType<?>> entityWhitelistTypes,
            Map<Block, Double> blockWeights,
            List<TagKey<Block>> blockTags,
            Set<ResourceLocation> structureIds,
            Set<TagKey<Structure>> structureTags,
            Map<ResourceLocation, Double> structureScores,
            double structureBaseScore,
            List<EntityConfig.AttrMod> attributeModifiers,
            List<EntityConfig.EffectDef> potionEffects,
            String dominanceTitle,
            String dominanceSlogan,
            String dominanceSound
    ) {
        this.id = id;
        this.index = index;
        this.nameTranslationKey = nameTranslationKey;
        this.colorRgb = colorRgb;
        this.minDominanceScore = minDominanceScore;
        this.isTag = isTag;
        this.notTag = notTag;
        this.entityWhitelistTags = entityWhitelistTags != null ? Set.copyOf(entityWhitelistTags) : Set.of();
        this.entityWhitelistTypes = entityWhitelistTypes != null ? Set.copyOf(entityWhitelistTypes) : Set.of();
        this.blockWeights = blockWeights != null ? new IdentityHashMap<>(blockWeights) : Map.of();
        this.blockTags = blockTags != null ? List.copyOf(blockTags) : List.of();
        this.structureIds = structureIds != null ? Set.copyOf(structureIds) : Set.of();
        this.structureTags = structureTags != null ? Set.copyOf(structureTags) : Set.of();
        this.structureScores = structureScores != null ? Map.copyOf(structureScores) : Map.of();
        this.structureBaseScore = structureBaseScore > 0.0 ? structureBaseScore : 500.0;
        this.attributeModifiers = attributeModifiers != null ? List.copyOf(attributeModifiers) : List.of();
        this.potionEffects = potionEffects != null ? List.copyOf(potionEffects) : List.of();
        this.dominanceTitle = dominanceTitle;
        this.dominanceSlogan = dominanceSlogan;
        this.dominanceSound = dominanceSound;
    }

    public ResourceLocation id() { return id; }
    public byte index() { return index; }
    public String nameTranslationKey() { return nameTranslationKey; }
    public int colorRgb() { return colorRgb; }
    public double minDominanceScore() { return minDominanceScore; }
    public String isTag() { return isTag; }
    public String notTag() { return notTag; }
    public List<EntityConfig.AttrMod> attributeModifiers() { return attributeModifiers; }
    public List<EntityConfig.EffectDef> potionEffects() { return potionEffects; }
    public Set<ResourceLocation> structureIds() { return structureIds; }
    public Set<TagKey<Structure>> structureTags() { return structureTags; }
    public Map<ResourceLocation, Double> structureScores() { return structureScores; }
    public double structureBaseScore() { return structureBaseScore; }

    /**
     * 获取指定结构的初始基础分：优先读取数据包 structure_scores 中的专属配置，未配置时回退到派系默认 structureBaseScore。
     */
    public double getStructureBaseScore(ResourceLocation structureId) {
        if (structureId != null) {
            Double custom = structureScores.get(structureId);
            if (custom != null && custom > 0.0) {
                return custom;
            }
        }
        return structureBaseScore;
    }

    public boolean hasCustomTitle() {
        return dominanceTitle != null && !dominanceTitle.isEmpty();
    }

    public String dominanceTitle() {
        if (dominanceTitle != null && !dominanceTitle.isEmpty()) return dominanceTitle;
        if (isCivilization()) return "§b【该地区已易主】";
        if (isAdventure()) return "§c【该地区已易主】";
        if (id.getPath().contains("fungal") || id.getPath().contains("spore")) return "§5【该地区已易主】";
        return "§e【该地区已易主】";
    }

    public String dominanceSlogan() {
        if (dominanceSlogan != null && !dominanceSlogan.isEmpty()) return dominanceSlogan;
        if (isCivilization()) return "§b秩序重塑：该区域已重归【文明派系】掌控之中";
        if (isAdventure()) return "§6战旗更替：该区域已落入【灾厄派系】控制之下";
        if (id.getPath().contains("fungal") || id.getPath().contains("spore")) return "§d异化扩散：该区域已落入【感染派系】控制之下";
        return "§e势力更迭：该区域已落入【" + getDisplayName() + "】控制之下";
    }

    public String dominanceSound() {
        if (dominanceSound != null && !dominanceSound.isEmpty()) return dominanceSound;
        if (isCivilization()) return "minecraft:ui.toast.challenge_complete";
        if (isAdventure()) return "minecraft:event.raid.horn";
        if (id.getPath().contains("fungal") || id.getPath().contains("spore")) return "minecraft:entity.warden.emerge";
        return "minecraft:event.raid.horn";
    }

    public String getDisplayName() {
        if (isCivilization()) return "文明派系";
        if (isAdventure()) return "灾厄派系";
        if (id.getPath().contains("fungal") || id.getPath().contains("spore")) return "感染派系";
        return id.getPath();
    }

    public boolean hasStructures() {
        return !structureIds.isEmpty() || !structureTags.isEmpty();
    }

    public boolean matchesStructure(ResourceLocation id, Holder<Structure> holder) {
        if (id != null && structureIds.contains(id)) return true;
        if (holder != null && !structureTags.isEmpty()) {
            for (TagKey<Structure> tag : structureTags) {
                if (holder.is(tag)) return true;
            }
        }
        return false;
    }

    public boolean isCivilization() {
        return id.equals(CIVILIZATION_ID);
    }

    public boolean isAdventure() {
        return id.equals(ADVENTURE_ID);
    }

    /** 检查实体是否属于本派系的白名单生物 */
    public boolean isWhitelistedEntity(LivingEntity entity) {
        if (entity == null) return false;
        EntityType<?> type = entity.getType();
        if (entityWhitelistTypes.contains(type)) return true;
        for (TagKey<EntityType<?>> tag : entityWhitelistTags) {
            if (type.is(tag)) return true;
        }

        // 文明派系默认 fallback: 玩家、村民、铁傀儡、以及非怪物
        if (isCivilization()) {
            if (entity instanceof net.minecraft.world.entity.player.Player ||
                entity instanceof net.minecraft.world.entity.npc.Villager ||
                entity instanceof net.minecraft.world.entity.animal.IronGolem) {
                return true;
            }
            return !(entity instanceof net.minecraft.world.entity.monster.Monster);
        }

        // 默认灾厄派系 fallback: 仅限灾厄村民(掠夺者/卫道士/唤魔者/幻术师)、劫掠兽、恼鬼、女巫
        if (isAdventure()) {
            return entity instanceof net.minecraft.world.entity.monster.AbstractIllager ||
                   entity instanceof net.minecraft.world.entity.monster.Ravager ||
                   entity instanceof net.minecraft.world.entity.monster.Vex ||
                   entity instanceof net.minecraft.world.entity.monster.Witch;
        }

        return false;
    }

    /** 是否有任意危险方块或标签 */
    public boolean hasAnyBlocks() {
        return !blockWeights.isEmpty() || !blockTags.isEmpty();
    }

    /** 检查方块是否属于本派系的危险方块 */
    public boolean hasBlockWeight(Block block) {
        if (block == null) return false;
        if (blockWeights.containsKey(block)) return true;
        for (TagKey<Block> tag : blockTags) {
            if (BuiltInRegistries.BLOCK.getHolder(BuiltInRegistries.BLOCK.getResourceKey(block).orElse(null))
                    .map(h -> h.is(tag)).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    /** 获取方块对应的分值权重，若不属于本派系返回 0.0 */
    public double getBlockWeight(Block block) {
        if (block == null) return 0.0;
        Double w = blockWeights.get(block);
        if (w != null) return w;
        for (TagKey<Block> tag : blockTags) {
            if (BuiltInRegistries.BLOCK.getHolder(BuiltInRegistries.BLOCK.getResourceKey(block).orElse(null))
                    .map(h -> h.is(tag)).orElse(false)) {
                return 1.0;
            }
        }
        return 0.0;
    }
}
