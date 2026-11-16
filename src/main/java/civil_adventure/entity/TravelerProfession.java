package civil_adventure.entity;

import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.*;

/**
 * 旅客职业预设与兑换货品池：
 * 包含学者、行商、名厨与军械商，提供专属特需物品与兑换货单。
 */
public class TravelerProfession {

    public record TradeOffer(ItemStack result, int costPoints, int initialStock) {}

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

        // 1. 皇家学者 / 宫廷博学士
        ItemStack bookMending = new ItemStack(Items.ENCHANTED_BOOK);
        net.minecraft.world.item.EnchantedBookItem.addEnchantment(bookMending, new EnchantmentInstance(Enchantments.MENDING, 1));

        ItemStack bookEfficiency = new ItemStack(Items.ENCHANTED_BOOK);
        net.minecraft.world.item.EnchantedBookItem.addEnchantment(bookEfficiency, new EnchantmentInstance(Enchantments.BLOCK_EFFICIENCY, 5));

        REGISTRY.put("scholar", new TravelerProfession(
                "scholar",
                "§9帝国博学士",
                List.of("艾里克", "索菲亚", "卡尔森", "埃琳娜"),
                new ItemStack(Items.BOOK),
                List.of(
                        new TradeOffer(bookMending, 180, 1),
                        new TradeOffer(bookEfficiency, 120, 1),
                        new TradeOffer(new ItemStack(Items.EXPERIENCE_BOTTLE, 16), 50, 4),
                        new TradeOffer(new ItemStack(Items.GOLDEN_APPLE, 2), 70, 2)
                )
        ));

        // 2. 远疆骆驼商队 / 行商
        REGISTRY.put("trader", new TravelerProfession(
                "trader",
                "§6远疆商队行商",
                List.of("哈桑", "扎伊德", "法蒂玛", "阿米尔"),
                new ItemStack(Items.COMPASS),
                List.of(
                        new TradeOffer(new ItemStack(Items.DIAMOND, 4), 100, 2),
                        new TradeOffer(new ItemStack(Items.IRON_BLOCK, 4), 60, 3),
                        new TradeOffer(new ItemStack(Items.SADDLE), 40, 1),
                        new TradeOffer(new ItemStack(Items.NAME_TAG, 2), 30, 2)
                )
        ));

        // 3. 云游名厨 / 老饕
        REGISTRY.put("gourmet", new TravelerProfession(
                "gourmet",
                "§e云游美食名宿",
                List.of("奥古斯特", "皮埃尔", "玛德琳", "路易"),
                new ItemStack(Items.HONEY_BOTTLE),
                List.of(
                        new TradeOffer(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), 250, 1),
                        new TradeOffer(new ItemStack(Items.GOLDEN_CARROT, 16), 60, 3),
                        new TradeOffer(new ItemStack(Items.GLISTERING_MELON_SLICE, 8), 40, 2),
                        new TradeOffer(new ItemStack(Items.CAKE, 2), 30, 2)
                )
        ));

        // 4. 黑铁军火商
        REGISTRY.put("arms_merchant", new TravelerProfession(
                "arms_merchant",
                "§c黑铁军械行商",
                List.of("沃尔特", "格罗姆", "鲍里斯", "雷恩"),
                new ItemStack(Items.IRON_PICKAXE),
                List.of(
                        new TradeOffer(new ItemStack(Items.NETHERITE_SCRAP, 2), 220, 1),
                        new TradeOffer(new ItemStack(Items.DIAMOND_CHESTPLATE), 180, 1),
                        new TradeOffer(new ItemStack(Items.CROSSBOW), 50, 2),
                        new TradeOffer(new ItemStack(Items.TNT, 8), 60, 2)
                )
        ));
    }

    public static TravelerProfession getRandom(RandomSource random) {
        init();
        List<TravelerProfession> list = new ArrayList<>(REGISTRY.values());
        return list.get(random.nextInt(list.size()));
    }

    public static TravelerProfession get(String id) {
        init();
        return REGISTRY.getOrDefault(id, REGISTRY.get("trader"));
    }
}
