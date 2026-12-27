package civil_adventure.faction;

import civil_adventure.CivilAdventureMod;
import civil_adventure.data.EntityConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 派系注册表。
 * 支持出厂两大基线：
 * - 0: civil:civilization (人类文明秩序)
 * - 1: civil_adventure:adventure (默认灾厄冒险)
 * 外部派系通过 data/<ns>/adventure_factions/*.json 动态注册，完整解析锚点、双层增幅、发展方向与城镇通知模板。
 */
public final class FactionRegistry {

    private static final String DATA_PATH = "adventure_factions";

    public static final FactionDefinition DEFAULT_CIVILIZATION = new FactionDefinition(
            FactionDefinition.CIVILIZATION_ID,
            (byte) 0,
            "civil_adventure.faction.civilization.name",
            0x1976D2,
            1.0,
            "civil_adventure:is_civilized",
            "civil_adventure:not_civilized",
            Set.of(),
            Set.of(),
            Map.of(),
            List.of(),
            Set.of(),
            Set.of(),
            0.0,
            List.of(),
            List.of(),
            "§b【该地区已易主】",
            "§b秩序重塑：该区域已重归【文明派系】掌控之中",
            "minecraft:ui.toast.challenge_complete"
    );

    public static final FactionDefinition DEFAULT_ADVENTURE = new FactionDefinition(
            FactionDefinition.ADVENTURE_ID,
            (byte) 1,
            "civil_adventure.faction.adventure.name",
            0xF08252,
            3.5,
            "civil_adventure:is_adventure",
            "civil_adventure:not_adventure",
            Set.of(),
            Set.of(),
            Map.of(),
            List.of(),
            Set.of(
                new ResourceLocation("minecraft", "pillager_outpost"),
                new ResourceLocation("minecraft", "mansion")
            ),
            Set.of(),
            500.0,
            List.of(),
            List.of(),
            "§c【该地区已易主】",
            "§6战旗更替：该区域已落入【灾厄派系】控制之下",
            "minecraft:event.raid.horn"
    );

    private static volatile List<FactionDefinition> INDEX_TO_FACTION = List.of();
    private static final Map<ResourceLocation, FactionDefinition> ID_TO_FACTION = new ConcurrentHashMap<>();
    private static volatile boolean anyCustomBlocksRegistered = false;
    private static volatile Set<String> ALL_MANAGED_TAGS = Set.of();

    public static Set<String> getAllManagedTags() {
        return ALL_MANAGED_TAGS;
    }

    private static void rebuildManagedTagsCache(Collection<FactionDefinition> factions) {
        Set<String> tags = new HashSet<>();
        for (FactionDefinition f : factions) {
            if (f.isTag() != null && !f.isTag().isEmpty()) tags.add(f.isTag());
            if (f.notTag() != null && !f.notTag().isEmpty()) tags.add(f.notTag());
            for (EntityBuffRule rule : f.entityBuffRules()) {
                for (String gt : rule.grantTags()) {
                    if (gt != null && !gt.isEmpty()) tags.add(gt);
                }
            }
            for (TownDirectionDef dir : f.townDirections()) {
                for (TownBuffEntry buff : dir.buffs()) {
                    for (String gt : buff.grantTags()) {
                        if (gt != null && !gt.isEmpty()) tags.add(gt);
                    }
                }
            }
        }
        ALL_MANAGED_TAGS = Collections.unmodifiableSet(tags);
    }

    static {
        registerDefaultFactions();
    }

    private FactionRegistry() {}

    private static synchronized void registerDefaultFactions() {
        ID_TO_FACTION.clear();
        ID_TO_FACTION.put(DEFAULT_CIVILIZATION.id(), DEFAULT_CIVILIZATION);
        ID_TO_FACTION.put(DEFAULT_ADVENTURE.id(), DEFAULT_ADVENTURE);
        INDEX_TO_FACTION = List.of(DEFAULT_CIVILIZATION, DEFAULT_ADVENTURE);
        anyCustomBlocksRegistered = false;
        rebuildManagedTagsCache(INDEX_TO_FACTION);
    }

    public static synchronized void reload(ResourceManager manager) {
        registerDefaultFactions();
        List<FactionDefinition> nextList = new ArrayList<>(INDEX_TO_FACTION);
        CivilAdventureMod.LOGGER.info("[civil_adventure][Step 1/FactionLoad] ========== 开始加载生态对抗派系配置 ==========");

        if (manager == null) {
            CivilAdventureMod.LOGGER.warn("[civil_adventure][Step 1/FactionLoad] ResourceManager 为空，跳过数据包派系读取");
            return;
        }

        Map<ResourceLocation, Resource> resources = manager.listResources(DATA_PATH,
                id -> id.getPath().endsWith(".json"));

        List<Map.Entry<ResourceLocation, Resource>> sortedResources = new ArrayList<>(resources.entrySet());
        sortedResources.sort(Map.Entry.comparingByKey());

        byte nextIndex = 2;

        for (Map.Entry<ResourceLocation, Resource> entry : sortedResources) {
            ResourceLocation fileId = entry.getKey();
            try (InputStream is = entry.getValue().open();
                 InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {

                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();

                String path = fileId.getPath();
                String factionName = path.substring(path.lastIndexOf('/') + 1).replace(".json", "");
                ResourceLocation factionId = new ResourceLocation(fileId.getNamespace(), factionName);

                if (factionId.equals(FactionDefinition.CIVILIZATION_ID) || factionId.equals(FactionDefinition.ADVENTURE_ID)) {
                    continue;
                }

                if (nextIndex >= 127) {
                    CivilAdventureMod.LOGGER.error("[civil_adventure][Step 1/FactionLoad] 已达最大派系数量上限 (127)，跳过加载 {}", factionId);
                    break;
                }

                String translationKey = root.has("name") ? root.get("name").getAsString() : "faction." + factionId.getNamespace() + "." + factionId.getPath();
                int color = 0xAA2222;
                if (root.has("color")) {
                    color = parseColorHex(root.get("color").getAsString(), 0xAA2222);
                }

                double minScore = root.has("min_dominance_score") ? root.get("min_dominance_score").getAsDouble() : 5.0;

                // 是 / 非 Tags
                String isTag = root.has("is_tag") ? root.get("is_tag").getAsString() : "civil_adventure:is_" + factionId.getPath();
                String notTag = root.has("not_tag") ? root.get("not_tag").getAsString() : "civil_adventure:not_" + factionId.getPath();
                if (root.has("tags") && root.get("tags").isJsonObject()) {
                    JsonObject tagsObj = root.getAsJsonObject("tags");
                    if (tagsObj.has("is_tag")) isTag = tagsObj.get("is_tag").getAsString();
                    if (tagsObj.has("not_tag")) notTag = tagsObj.get("not_tag").getAsString();
                }

                // 实体白名单
                Set<TagKey<EntityType<?>>> entityTags = new HashSet<>();
                Set<EntityType<?>> entityTypes = new HashSet<>();
                if (root.has("entity_whitelist") && root.get("entity_whitelist").isJsonObject()) {
                    JsonObject ew = root.getAsJsonObject("entity_whitelist");
                    if (ew.has("tags") && ew.get("tags").isJsonArray()) {
                        for (JsonElement te : ew.getAsJsonArray("tags")) {
                            String tagStr = te.getAsString();
                            if (tagStr.startsWith("#")) tagStr = tagStr.substring(1);
                            entityTags.add(TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(tagStr)));
                        }
                    }
                    if (ew.has("entities") && ew.get("entities").isJsonArray()) {
                        for (JsonElement ee : ew.getAsJsonArray("entities")) {
                            ResourceLocation eid = new ResourceLocation(ee.getAsString());
                            if (BuiltInRegistries.ENTITY_TYPE.containsKey(eid)) {
                                entityTypes.add(BuiltInRegistries.ENTITY_TYPE.get(eid));
                            }
                        }
                    }
                }

                // 独立危险方块列表与权重
                Map<Block, Double> blockWeights = new IdentityHashMap<>();
                List<TagKey<Block>> blockTags = new ArrayList<>();
                if (root.has("blocks")) {
                    if (root.get("blocks").isJsonArray()) {
                        for (JsonElement be : root.getAsJsonArray("blocks")) {
                            JsonObject bo = be.getAsJsonObject();
                            String bSpec = bo.get("block").getAsString();
                            double w = bo.has("weight") ? bo.get("weight").getAsDouble() : 1.0;
                            parseBlockSpec(bSpec, w, blockWeights, blockTags);
                        }
                    } else if (root.get("blocks").isJsonObject()) {
                        for (Map.Entry<String, JsonElement> be : root.getAsJsonObject("blocks").entrySet()) {
                            String bSpec = be.getKey();
                            double w = be.getValue().getAsDouble();
                            parseBlockSpec(bSpec, w, blockWeights, blockTags);
                        }
                    }
                }

                // 第一层通用优势增益
                List<EntityConfig.AttrMod> attrs = new ArrayList<>();
                List<EntityConfig.EffectDef> effects = new ArrayList<>();
                if (root.has("dominant_buffs") && root.get("dominant_buffs").isJsonObject()) {
                    JsonObject buffs = root.getAsJsonObject("dominant_buffs");
                    parseAttributes(buffs, attrs);
                    parseEffects(buffs, effects);
                }

                // 第一层精细实体增幅规则（支持 id / #entity_tag / scoreboard_tag -> attributes / effects / grant_tags）
                List<EntityBuffRule> entityBuffRules = parseEntityBuffRules(root);

                // 关联冒险区结构 (Structures) 与初始基础分
                Set<ResourceLocation> structureIds = new HashSet<>();
                Set<TagKey<Structure>> structureTags = new HashSet<>();
                if (root.has("structures") && root.get("structures").isJsonArray()) {
                    for (JsonElement se : root.getAsJsonArray("structures")) {
                        String s = se.getAsString().trim();
                        if (s.startsWith("#")) {
                            structureTags.add(TagKey.create(Registries.STRUCTURE, new ResourceLocation(s.substring(1))));
                        } else {
                            structureIds.add(new ResourceLocation(s));
                        }
                    }
                }
                Map<ResourceLocation, Double> structureScores = new HashMap<>();
                if (root.has("structure_scores") && root.get("structure_scores").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> se : root.getAsJsonObject("structure_scores").entrySet()) {
                        String s = se.getKey().trim();
                        if (!s.isEmpty() && !s.startsWith("#")) {
                            double val = se.getValue().getAsDouble();
                            if (val > 0.0) {
                                ResourceLocation sid = new ResourceLocation(s);
                                structureScores.put(sid, val);
                                structureIds.add(sid);
                            }
                        }
                    }
                }
                double structureBaseScore = root.has("structure_base_score")
                        ? root.get("structure_base_score").getAsDouble()
                        : 500.0;

                String domTitle = null;
                String domSlogan = null;
                String domSound = null;
                if (root.has("dominance_broadcast") && root.get("dominance_broadcast").isJsonObject()) {
                    JsonObject bcast = root.getAsJsonObject("dominance_broadcast");
                    if (bcast.has("title")) domTitle = bcast.get("title").getAsString();
                    if (bcast.has("slogan")) domSlogan = bcast.get("slogan").getAsString();
                    if (bcast.has("sound")) domSound = bcast.get("sound").getAsString();
                }

                // 敌对城镇锚点规格
                TownAnchorSpec anchorSpec = parseAnchorSpec(root);

                // 敌对城镇发展方向、阶位阈值、死亡分数触发器与按途径通知模板
                List<TownDirectionDef> townDirections = parseTownDirections(root);
                float[] tierThresholds = parseTierThresholds(root);
                List<TownScoreTrigger> scoreTriggers = parseScoreTriggers(root);
                Map<String, TownNotificationTemplate> townNotifications = parseTownNotifications(root);

                FactionDefinition def = new FactionDefinition(
                        factionId,
                        nextIndex++,
                        translationKey,
                        color,
                        minScore,
                        isTag,
                        notTag,
                        entityTags,
                        entityTypes,
                        blockWeights,
                        blockTags,
                        structureIds,
                        structureTags,
                        structureScores,
                        structureBaseScore,
                        attrs,
                        effects,
                        domTitle,
                        domSlogan,
                        domSound,
                        anchorSpec,
                        entityBuffRules,
                        townDirections,
                        tierThresholds,
                        scoreTriggers,
                        townNotifications
                );

                nextList.add(def);
                ID_TO_FACTION.put(factionId, def);
                if (def.hasAnyBlocks()) {
                    anyCustomBlocksRegistered = true;
                }

                CivilAdventureMod.LOGGER.info(
                        "[civil_adventure][Step 1/FactionLoad] 注册派系 [Index {}] {} | 方向: {} | 锚点方块/实体: {}/{} | 精细规则: {}",
                        def.index(), def.id(), townDirections.size(),
                        anchorSpec.blocks().size() + anchorSpec.blockTags().size(),
                        anchorSpec.entityTypes().size() + anchorSpec.entityTags().size() + anchorSpec.scoreboardTags().size(),
                        entityBuffRules.size()
                );

            } catch (Exception e) {
                CivilAdventureMod.LOGGER.error("[civil_adventure][Step 1/FactionLoad] 加载数据包派系失败 {}: {}", fileId, e.getMessage(), e);
            }
        }

        INDEX_TO_FACTION = List.copyOf(nextList);
        rebuildManagedTagsCache(INDEX_TO_FACTION);
        CivilAdventureMod.LOGGER.info("[civil_adventure][Step 1/FactionLoad] 派系加载完成，共注册 {} 个生态对抗派系 (自定义方块快筛活跃: {})",
                INDEX_TO_FACTION.size(), anyCustomBlocksRegistered);
    }

    private static int parseColorHex(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            String cleaned = hex.startsWith("#") ? hex.substring(1) : hex;
            return (int) (Long.parseLong(cleaned, 16) & 0xFFFFFF);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static void parseAttributes(JsonObject obj, List<EntityConfig.AttrMod> out) {
        if (!obj.has("attributes") || !obj.get("attributes").isJsonArray()) return;
        for (JsonElement ae : obj.getAsJsonArray("attributes")) {
            if (!ae.isJsonObject()) continue;
            JsonObject ao = ae.getAsJsonObject();
            if (!ao.has("attribute")) continue;
            String attrId = ao.get("attribute").getAsString();
            double modifier = ao.has("amount")
                    ? ao.get("amount").getAsDouble()
                    : (ao.has("modifier") ? ao.get("modifier").getAsDouble() : 0.0);
            int op = ao.has("operation") ? ao.get("operation").getAsInt() : 0;
            AttributeModifier.Operation oper = switch (op) {
                case 1 -> AttributeModifier.Operation.MULTIPLY_BASE;
                case 2 -> AttributeModifier.Operation.MULTIPLY_TOTAL;
                default -> AttributeModifier.Operation.ADDITION;
            };
            out.add(new EntityConfig.AttrMod(attrId, modifier, oper));
        }
    }

    private static void parseEffects(JsonObject obj, List<EntityConfig.EffectDef> out) {
        if (!obj.has("effects") || !obj.get("effects").isJsonArray()) return;
        for (JsonElement ee : obj.getAsJsonArray("effects")) {
            if (!ee.isJsonObject()) continue;
            JsonObject eo = ee.getAsJsonObject();
            if (!eo.has("effect")) continue;
            String effId = eo.get("effect").getAsString();
            int duration = eo.has("duration") ? eo.get("duration").getAsInt() : 120;
            int amplifier = eo.has("amplifier") ? eo.get("amplifier").getAsInt() : 0;
            out.add(new EntityConfig.EffectDef(effId, duration, amplifier));
        }
    }

    private static List<String> parseStringList(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) return List.of();
        List<String> list = new ArrayList<>();
        for (JsonElement el : obj.getAsJsonArray(key)) {
            if (el.isJsonPrimitive()) {
                String s = el.getAsString().trim();
                if (!s.isEmpty()) list.add(s);
            }
        }
        return list;
    }

    private static List<EntityBuffRule> parseEntityBuffRules(JsonObject root) {
        if (!root.has("entity_buff_rules") || !root.get("entity_buff_rules").isJsonArray()) {
            return List.of();
        }
        List<EntityBuffRule> rules = new ArrayList<>();
        int idx = 0;
        for (JsonElement el : root.getAsJsonArray("entity_buff_rules")) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String ruleId = obj.has("id") ? obj.get("id").getAsString() : ("rule_" + (++idx));
            EntityBuffRule.MatchType matchType = EntityBuffRule.MatchType.WILDCARD;
            ResourceLocation entityId = null;
            TagKey<EntityType<?>> entityTag = null;
            String scoreboardTag = null;

            if (obj.has("entity")) {
                String raw = obj.get("entity").getAsString().trim();
                if (raw.startsWith("#")) {
                    matchType = EntityBuffRule.MatchType.ENTITY_TAG;
                    entityTag = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(raw.substring(1)));
                } else if (!raw.isEmpty() && !"*".equals(raw)) {
                    matchType = EntityBuffRule.MatchType.ENTITY_ID;
                    entityId = new ResourceLocation(raw);
                }
            } else if (obj.has("entity_tag")) {
                String raw = obj.get("entity_tag").getAsString().trim();
                if (raw.startsWith("#")) raw = raw.substring(1);
                matchType = EntityBuffRule.MatchType.ENTITY_TAG;
                entityTag = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(raw));
            } else if (obj.has("scoreboard_tag") || obj.has("tag")) {
                matchType = EntityBuffRule.MatchType.SCOREBOARD_TAG;
                scoreboardTag = obj.has("scoreboard_tag") ? obj.get("scoreboard_tag").getAsString().trim() : obj.get("tag").getAsString().trim();
            }

            List<EntityConfig.AttrMod> attrs = new ArrayList<>();
            List<EntityConfig.EffectDef> effects = new ArrayList<>();
            parseAttributes(obj, attrs);
            parseEffects(obj, effects);
            List<String> grantTags = parseStringList(obj, "grant_tags");

            rules.add(new EntityBuffRule(ruleId, matchType, entityId, entityTag, scoreboardTag, attrs, effects, grantTags));
        }
        return rules;
    }

    private static TownAnchorSpec parseAnchorSpec(JsonObject root) {
        if (!root.has("anchors") || !root.get("anchors").isJsonObject()) {
            return TownAnchorSpec.EMPTY;
        }
        JsonObject ao = root.getAsJsonObject("anchors");
        Set<Block> blocks = new HashSet<>();
        List<TagKey<Block>> blockTags = new ArrayList<>();
        if (ao.has("blocks") && ao.get("blocks").isJsonArray()) {
            for (JsonElement el : ao.getAsJsonArray("blocks")) {
                String s = el.getAsString().trim();
                if (s.startsWith("#")) {
                    blockTags.add(TagKey.create(Registries.BLOCK, new ResourceLocation(s.substring(1))));
                } else {
                    ResourceLocation bid = new ResourceLocation(s);
                    if (BuiltInRegistries.BLOCK.containsKey(bid)) {
                        blocks.add(BuiltInRegistries.BLOCK.get(bid));
                    }
                }
            }
        }

        Set<EntityType<?>> entityTypes = new HashSet<>();
        List<TagKey<EntityType<?>>> entityTags = new ArrayList<>();
        if (ao.has("entities") && ao.get("entities").isJsonArray()) {
            for (JsonElement el : ao.getAsJsonArray("entities")) {
                String s = el.getAsString().trim();
                if (s.startsWith("#")) {
                    entityTags.add(TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(s.substring(1))));
                } else {
                    ResourceLocation eid = new ResourceLocation(s);
                    if (BuiltInRegistries.ENTITY_TYPE.containsKey(eid)) {
                        entityTypes.add(BuiltInRegistries.ENTITY_TYPE.get(eid));
                    }
                }
            }
        }

        Set<String> scoreboardTags = new HashSet<>(parseStringList(ao, "scoreboard_tags"));
        int scanRadius = ao.has("scan_radius") ? Math.max(8, Math.min(96, ao.get("scan_radius").getAsInt())) : 32;

        return new TownAnchorSpec(
                Set.copyOf(blocks), List.copyOf(blockTags),
                Set.copyOf(entityTypes), List.copyOf(entityTags),
                Set.copyOf(scoreboardTags), scanRadius
        );
    }

    private static List<TownDirectionDef> parseTownDirections(JsonObject root) {
        if (!root.has("town_directions") || !root.get("town_directions").isJsonArray()) {
            return List.of();
        }
        List<TownDirectionDef> dirs = new ArrayList<>();
        for (JsonElement el : root.getAsJsonArray("town_directions")) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String id = obj.has("id") ? obj.get("id").getAsString().trim() : "";
            if (id.isEmpty()) continue;
            String displayName = obj.has("name") ? obj.get("name").getAsString() : id;
            double weight = obj.has("weight") ? obj.get("weight").getAsDouble() : 1.0;

            List<TownBuffEntry> buffs = new ArrayList<>();
            if (obj.has("buffs") && obj.get("buffs").isJsonArray()) {
                for (JsonElement be : obj.getAsJsonArray("buffs")) {
                    if (!be.isJsonObject()) continue;
                    JsonObject bo = be.getAsJsonObject();
                    String buffId = bo.has("id") ? bo.get("id").getAsString().trim() : (id + "_buff_" + buffs.size());
                    String buffName = bo.has("name") ? bo.get("name").getAsString() : buffId;
                    int minTier = bo.has("min_tier") ? Math.max(1, bo.get("min_tier").getAsInt()) : 1;
                    String target = bo.has("target") ? bo.get("target").getAsString() : "whitelisted";
                    List<EntityConfig.AttrMod> attrs = new ArrayList<>();
                    List<EntityConfig.EffectDef> effects = new ArrayList<>();
                    parseAttributes(bo, attrs);
                    parseEffects(bo, effects);
                    List<String> grantTags = parseStringList(bo, "grant_tags");
                    String costItem = bo.has("cost_item") ? bo.get("cost_item").getAsString() : "";
                    int costCount = bo.has("cost_count") ? Math.max(0, bo.get("cost_count").getAsInt()) : 0;

                    buffs.add(new TownBuffEntry(buffId, buffName, minTier, target, attrs, effects, grantTags, costItem, costCount));
                }
            }

            List<String> eventIds = parseStringList(obj, "events");
            dirs.add(new TownDirectionDef(id, displayName, weight, List.copyOf(buffs), List.copyOf(eventIds)));
        }
        return dirs;
    }

    private static float[] parseTierThresholds(JsonObject root) {
        if (!root.has("town_tiers") || !root.get("town_tiers").isJsonArray()) {
            return FactionDefinition.DEFAULT_TIER_THRESHOLDS;
        }
        JsonArray arr = root.getAsJsonArray("town_tiers");
        if (arr.isEmpty()) return FactionDefinition.DEFAULT_TIER_THRESHOLDS;
        float[] thresholds = new float[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            thresholds[i] = arr.get(i).getAsFloat();
        }
        Arrays.sort(thresholds);
        return thresholds;
    }

    private static List<TownScoreTrigger> parseScoreTriggers(JsonObject root) {
        if (!root.has("town_score_triggers") || !root.get("town_score_triggers").isJsonArray()) {
            return List.of();
        }
        List<TownScoreTrigger> list = new ArrayList<>();
        for (JsonElement el : root.getAsJsonArray("town_score_triggers")) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String matchType = "id";
            String matchValue = "";
            if (obj.has("scoreboard_tag") || obj.has("tag")) {
                matchType = "scoreboard_tag";
                matchValue = obj.has("scoreboard_tag") ? obj.get("scoreboard_tag").getAsString() : obj.get("tag").getAsString();
            } else if (obj.has("entity_tag")) {
                matchType = "entity_tag";
                matchValue = obj.get("entity_tag").getAsString();
            } else if (obj.has("entity")) {
                String raw = obj.get("entity").getAsString();
                if (raw.startsWith("#")) {
                    matchType = "entity_tag";
                    matchValue = raw;
                } else {
                    matchType = "id";
                    matchValue = raw;
                }
            }
            if (matchValue.isEmpty()) continue;
            String op = obj.has("op") ? obj.get("op").getAsString() : "+";
            float value = obj.has("value") ? obj.get("value").getAsFloat() : 10.0f;
            double radius = obj.has("radius") ? obj.get("radius").getAsDouble() : 128.0;
            list.add(new TownScoreTrigger(matchType, matchValue, op, value, radius));
        }
        return list;
    }

    private static Map<String, TownNotificationTemplate> parseTownNotifications(JsonObject root) {
        if (!root.has("town_notifications") || !root.get("town_notifications").isJsonObject()) {
            return Map.of();
        }
        Map<String, TownNotificationTemplate> map = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("town_notifications").entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject obj = e.getValue().getAsJsonObject();
            String title = obj.has("title") ? obj.get("title").getAsString() : "";
            String subtitle = obj.has("subtitle") ? obj.get("subtitle").getAsString() : "";
            int color = obj.has("color") ? parseColorHex(obj.get("color").getAsString(), -1) : -1;
            String sound = obj.has("sound") ? obj.get("sound").getAsString() : "";
            int duration = obj.has("duration_ticks") ? obj.get("duration_ticks").getAsInt() : 100;
            map.put(e.getKey().toLowerCase(), new TownNotificationTemplate(title, subtitle, color, sound, duration));
        }
        return map;
    }

    private static void parseBlockSpec(String bSpec, double w, Map<Block, Double> blockWeights, List<TagKey<Block>> blockTags) {
        if (bSpec == null || bSpec.isEmpty()) return;
        if (bSpec.startsWith("#")) {
            String tagStr = bSpec.substring(1);
            blockTags.add(TagKey.create(Registries.BLOCK, new ResourceLocation(tagStr)));
        } else {
            ResourceLocation bid = new ResourceLocation(bSpec);
            if (BuiltInRegistries.BLOCK.containsKey(bid)) {
                blockWeights.put(BuiltInRegistries.BLOCK.get(bid), w);
            }
        }
    }

    public static FactionDefinition getByIndex(byte index) {
        if (index >= 0 && index < INDEX_TO_FACTION.size()) {
            return INDEX_TO_FACTION.get(index);
        }
        return null;
    }

    public static FactionDefinition getById(ResourceLocation id) {
        return ID_TO_FACTION.get(id);
    }

    public static int getFactionCount() {
        return INDEX_TO_FACTION.size();
    }

    public static List<FactionDefinition> getAllFactions() {
        return Collections.unmodifiableList(INDEX_TO_FACTION);
    }

    public static boolean hasCustomBlocks() {
        return anyCustomBlocksRegistered;
    }

    public static boolean isAnyFactionBlock(Block block) {
        for (FactionDefinition faction : INDEX_TO_FACTION) {
            if (faction.hasBlockWeight(block)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAnyFactionBlock(BlockState state) {
        return state != null && isAnyFactionBlock(state.getBlock());
    }
}
