package civil_adventure.entity;

import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.*;

/**
 * 旅客职业预设与兑换货品池：
 * 包含 8 种通用生存职业，提供专属特需物品、兑换货单与旧存档 ID 自动归一化映射。
 */
public class TravelerProfession {

    public record TradeOffer(ItemStack result, int costPoints, int initialStock) {}

    public static final List<String> ALL_IDS = List.of(
            "merchant", "scholar", "chef", "armorer",
            "explorer", "alchemist", "artisan", "collector"
    );

    public final String id;
    public final String title;
    public final List<String> randomNames;
    public final ItemStack defaultSpecialItem;
    public final List<TradeOffer> defaultTrades;

    public TravelerProfession(String id, String title, List<String> randomNames, ItemStack defaultSpecialItem, List<TradeOffer> defaultTrades) {
        this.id = id;
        this.title = title;
        this.randomNames = randomNames;
        this.defaultSpecialItem = defaultSpecialItem;
        this.defaultTrades = defaultTrades;
    }

    public static final Map<String, TravelerProfession> REGISTRY = new LinkedHashMap<>();

    public static synchronized void init() {
        if (!REGISTRY.isEmpty()) return;

        // 1. 行商 (原 trader)
        REGISTRY.put("merchant", new TravelerProfession(
                "merchant",
                "§6行商",
                List.of("哈桑", "扎伊德", "法蒂玛", "阿米尔"),
                new ItemStack(Items.COMPASS),
                List.of(
                        new TradeOffer(new ItemStack(Items.DIAMOND, 4), 100, 2),
                        new TradeOffer(new ItemStack(Items.IRON_BLOCK, 4), 60, 3),
                        new TradeOffer(new ItemStack(Items.SADDLE), 40, 1),
                        new TradeOffer(new ItemStack(Items.NAME_TAG, 2), 30, 2)
                )
        ));

        // 2. 学者
        ItemStack bookMending = new ItemStack(Items.ENCHANTED_BOOK);
        net.minecraft.world.item.EnchantedBookItem.addEnchantment(bookMending, new EnchantmentInstance(Enchantments.MENDING, 1));

        ItemStack bookEfficiency = new ItemStack(Items.ENCHANTED_BOOK);
        net.minecraft.world.item.EnchantedBookItem.addEnchantment(bookEfficiency, new EnchantmentInstance(Enchantments.BLOCK_EFFICIENCY, 5));

        REGISTRY.put("scholar", new TravelerProfession(
                "scholar",
                "§9学者",
                List.of("艾里克", "索菲亚", "卡尔森", "埃琳娜"),
                new ItemStack(Items.BOOK),
                List.of(
                        new TradeOffer(bookMending, 180, 1),
                        new TradeOffer(bookEfficiency, 120, 1),
                        new TradeOffer(new ItemStack(Items.EXPERIENCE_BOTTLE, 16), 50, 4),
                        new TradeOffer(new ItemStack(Items.GOLDEN_APPLE, 2), 70, 2)
                )
        ));

        // 3. 厨师 (原 gourmet)
        REGISTRY.put("chef", new TravelerProfession(
                "chef",
                "§e厨师",
                List.of("奥古斯特", "皮埃尔", "玛德琳", "路易"),
                new ItemStack(Items.HONEY_BOTTLE),
                List.of(
                        new TradeOffer(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), 250, 1),
                        new TradeOffer(new ItemStack(Items.GOLDEN_CARROT, 16), 60, 3),
                        new TradeOffer(new ItemStack(Items.GLISTERING_MELON_SLICE, 8), 40, 2),
                        new TradeOffer(new ItemStack(Items.CAKE, 2), 30, 2)
                )
        ));

        // 4. 军械商 (原 arms_merchant)
        REGISTRY.put("armorer", new TravelerProfession(
                "armorer",
                "§c军械商",
                List.of("沃尔特", "格罗姆", "鲍里斯", "雷恩"),
                new ItemStack(Items.IRON_PICKAXE),
                List.of(
                        new TradeOffer(new ItemStack(Items.NETHERITE_SCRAP, 2), 220, 1),
                        new TradeOffer(new ItemStack(Items.DIAMOND_CHESTPLATE), 180, 1),
                        new TradeOffer(new ItemStack(Items.CROSSBOW), 50, 2),
                        new TradeOffer(new ItemStack(Items.TNT, 8), 60, 2)
                )
        ));

        // 5. 探险家
        REGISTRY.put("explorer", new TravelerProfession(
                "explorer",
                "§2探险家",
                List.of("莱奥", "薇拉", "诺亚", "伊芙"),
                new ItemStack(Items.SPYGLASS),
                List.of(
                        new TradeOffer(new ItemStack(Items.SHULKER_SHELL, 2), 200, 1),
                        new TradeOffer(new ItemStack(Items.TOTEM_OF_UNDYING), 240, 1),
                        new TradeOffer(new ItemStack(Items.AMETHYST_BLOCK, 8), 45, 3),
                        new TradeOffer(new ItemStack(Items.FIREWORK_ROCKET, 32), 35, 3)
                )
        ));

        // 6. 炼金师
        REGISTRY.put("alchemist", new TravelerProfession(
                "alchemist",
                "§d炼金师",
                List.of("赛拉斯", "莉莉丝", "莫林", "艾达"),
                new ItemStack(Items.BLAZE_POWDER),
                List.of(
                        new TradeOffer(new ItemStack(Items.DRAGON_BREATH, 2), 160, 2),
                        new TradeOffer(new ItemStack(Items.GHAST_TEAR, 4), 90, 2),
                        new TradeOffer(new ItemStack(Items.BLAZE_ROD, 8), 65, 3),
                        new TradeOffer(new ItemStack(Items.NETHER_WART, 16), 40, 3)
                )
        ));

        // 7. 工匠
        REGISTRY.put("artisan", new TravelerProfession(
                "artisan",
                "§6工匠",
                List.of("托马斯", "布鲁诺", "海伦", "奥托"),
                new ItemStack(Items.COPPER_INGOT),
                List.of(
                        new TradeOffer(new ItemStack(Items.SLIME_BLOCK, 4), 80, 2),
                        new TradeOffer(new ItemStack(Items.OBSERVER, 4), 70, 2),
                        new TradeOffer(new ItemStack(Items.REDSTONE_BLOCK, 6), 55, 3),
                        new TradeOffer(new ItemStack(Items.QUARTZ_BLOCK, 16), 45, 3)
                )
        ));

        // 8. 收藏家
        REGISTRY.put("collector", new TravelerProfession(
                "collector",
                "§b收藏家",
                List.of("维克托", "克莱尔", "朱利安", "塞琳娜"),
                new ItemStack(Items.AMETHYST_SHARD),
                List.of(
                        new TradeOffer(new ItemStack(Items.HEART_OF_THE_SEA), 220, 1),
                        new TradeOffer(new ItemStack(Items.CONDUIT), 180, 1),
                        new TradeOffer(new ItemStack(Items.MUSIC_DISC_PIGSTEP), 90, 1),
                        new TradeOffer(new ItemStack(Items.SEA_LANTERN, 8), 50, 3)
                )
        ));
    }

    /**
     * 旧存档职业 ID 自动迁移与归一化
     */
    public static String normalizeId(String rawId) {
        if (rawId == null || rawId.isBlank()) return "merchant";
        return switch (rawId) {
            case "trader" -> "merchant";
            case "gourmet" -> "chef";
            case "arms_merchant", "arms" -> "armorer";
            default -> REGISTRY.containsKey(rawId) || ALL_IDS.contains(rawId) ? rawId : "merchant";
        };
    }

    public static TravelerProfession getRandom(RandomSource random) {
        init();
        List<TravelerProfession> list = new ArrayList<>(REGISTRY.values());
        return list.get(random.nextInt(list.size()));
    }

    public static TravelerProfession get(String id) {
        init();
        String norm = normalizeId(id);
        return REGISTRY.getOrDefault(norm, REGISTRY.get("merchant"));
    }
}
