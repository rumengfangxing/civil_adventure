package civil_adventure.faction;

import civil_adventure.data.EntityConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.*;

/**
 * 派系完整规格定义。
 * 涵盖：
 * - 紧凑 byte 索引与危险方块权重
 * - 关联自然结构与独立初始分 (structure_scores)
 * - 敌对城镇锚点规格 (TownAnchorSpec)
 * - 第一层冒险区增幅（通用 dominant_buffs + 精细 entity_buff_rules）
 * - 第二层敌对城镇宏观发展方向 (townDirections)、阶位分数区间 (townTierThresholds) 与死亡分数触发器 (townScoreTriggers)
 * - 按确立途径区分的城镇通知模板 (townNotifications)
 */
public final class FactionDefinition {

    public static final ResourceLocation CIVILIZATION_ID = new ResourceLocation("civil", "civilization");
    public static final ResourceLocation ADVENTURE_ID = new ResourceLocation("civil_adventure", "adventure");
    public static final float[] DEFAULT_TIER_THRESHOLDS = new float[]{0.0f, 500.0f, 1500.0f, 3000.0f};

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

    // ── 新一代敌对城镇与双层增幅体系字段 ──
    private final TownAnchorSpec anchorSpec;
    private final List<EntityBuffRule> entityBuffRules;
    private final List<TownDirectionDef> townDirections;
    private final float[] townTierThresholds;
    private final List<TownScoreTrigger> townScoreTriggers;
    private final Map<String, TownNotificationTemplate> townNotifications;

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
                null, null, null,
                TownAnchorSpec.EMPTY, List.of(), List.of(), DEFAULT_TIER_THRESHOLDS, List.of(), Map.of());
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
                dominanceTitle, dominanceSlogan, dominanceSound,
                TownAnchorSpec.EMPTY, List.of(), List.of(), DEFAULT_TIER_THRESHOLDS, List.of(), Map.of());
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
        this(id, index, nameTranslationKey, colorRgb, minDominanceScore, isTag, notTag,
                entityWhitelistTags, entityWhitelistTypes, blockWeights, blockTags,
                structureIds, structureTags, structureScores, structureBaseScore, attributeModifiers, potionEffects,
                dominanceTitle, dominanceSlogan, dominanceSound,
                TownAnchorSpec.EMPTY, List.of(), List.of(), DEFAULT_TIER_THRESHOLDS, List.of(), Map.of());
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
            String dominanceSound,
            TownAnchorSpec anchorSpec,
            List<EntityBuffRule> entityBuffRules,
            List<TownDirectionDef> townDirections,
            float[] townTierThresholds,
            List<TownScoreTrigger> townScoreTriggers,
            Map<String, TownNotificationTemplate> townNotifications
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
        this.anchorSpec = anchorSpec != null ? anchorSpec : TownAnchorSpec.EMPTY;
        this.entityBuffRules = entityBuffRules != null ? List.copyOf(entityBuffRules) : List.of();
        this.townDirections = townDirections != null ? List.copyOf(townDirections) : List.of();
        this.townTierThresholds = (townTierThresholds != null && townTierThresholds.length > 0)
                ? Arrays.copyOf(townTierThresholds, townTierThresholds.length)
                : DEFAULT_TIER_THRESHOLDS;
        this.townScoreTriggers = townScoreTriggers != null ? List.copyOf(townScoreTriggers) : List.of();
        this.townNotifications = townNotifications != null ? Map.copyOf(townNotifications) : Map.of();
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

    public TownAnchorSpec anchorSpec() { return anchorSpec; }
    public List<EntityBuffRule> entityBuffRules() { return entityBuffRules; }
    public List<TownDirectionDef> townDirections() { return townDirections; }
    public float[] townTierThresholds() { return townTierThresholds; }
    public List<TownScoreTrigger> townScoreTriggers() { return townScoreTriggers; }
    public Map<String, TownNotificationTemplate> townNotifications() { return townNotifications; }

    /**
     * 按配置区间计算城镇阶位（1 起步）。
     */
    public int computeTownTier(float score) {
        int tier = 1;
        for (int i = 1; i < townTierThresholds.length; i++) {
            if (score >= townTierThresholds[i]) {
                tier = i + 1;
            }
        }
        return tier;
    }

    /**
     * 按 ID 查找宏观发展方向定义。
     */
    public TownDirectionDef getTownDirection(String directionId) {
        if (directionId == null || directionId.isEmpty()) return null;
        for (TownDirectionDef dir : townDirections) {
            if (dir.id().equalsIgnoreCase(directionId)) {
                return dir;
            }
        }
        return null;
    }

    /**
     * 按权重随机抽取一个宏观发展方向。
     */
    public TownDirectionDef rollTownDirection(RandomSource random) {
        if (townDirections.isEmpty()) return null;
        if (townDirections.size() == 1) return townDirections.get(0);
        double totalWeight = 0.0;
        for (TownDirectionDef dir : townDirections) {
            totalWeight += Math.max(0.01, dir.weight());
        }
        double roll = random.nextDouble() * totalWeight;
        double acc = 0.0;
        for (TownDirectionDef dir : townDirections) {
            acc += Math.max(0.01, dir.weight());
            if (roll <= acc) return dir;
        }
        return townDirections.get(townDirections.size() - 1);
    }

    /**
     * 获取指定确立途径的城镇通知模板（未配置时返回 null，由调用方回退默认模板）。
     */
    public TownNotificationTemplate getTownNotification(String originKey) {
        if (originKey == null) return null;
        return townNotifications.get(originKey.toLowerCase());
    }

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
        if (id.getPath().contains("illager")) return "灾厄派系";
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

        if (isCivilization()) {
            if (entity instanceof net.minecraft.world.entity.player.Player ||
                entity instanceof net.minecraft.world.entity.npc.Villager ||
                entity instanceof net.minecraft.world.entity.animal.IronGolem) {
                return true;
            }
            return !(entity instanceof net.minecraft.world.entity.monster.Monster);
        }

        if (isAdventure()) {
            return entity instanceof net.minecraft.world.entity.monster.AbstractIllager ||
                   entity instanceof net.minecraft.world.entity.monster.Ravager ||
                   entity instanceof net.minecraft.world.entity.monster.Vex ||
                   entity instanceof net.minecraft.world.entity.monster.Witch;
        }

        return false;
    }

    public boolean hasAnyBlocks() {
        return !blockWeights.isEmpty() || !blockTags.isEmpty();
    }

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
