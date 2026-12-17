package civil_adventure.terminal;

import civil_adventure.CivilAdventureMod;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * 世界终端战术标注与评价表情图标注册表（16 个 16x16 像素风图标，避免 MC 1.20.1 字体引擎彩色 Emoji 乱码）。
 */
public final class TacticalPinIcons {

    public enum Category {
        EMOTION("评价表情"),
        TACTICAL("战术标记");

        private final String displayName;
        Category(String displayName) { this.displayName = displayName; }
        public String displayName() { return displayName; }
    }

    public record IconDef(
            String id,
            String label,
            Category category,
            int accentRgb,
            ResourceLocation texture
    ) {}

    private static final List<IconDef> ALL = new ArrayList<>();
    private static final Map<String, IconDef> BY_ID = new LinkedHashMap<>();

    static {
        // 情绪 / 评价系（10 个）
        reg("thumbs_up",   "推荐 / 赞",     Category.EMOTION, 0x4FC3F7);
        reg("thumbs_down", "避雷 / 坑",     Category.EMOTION, 0xEF5350);
        reg("angry",       "高危 / 阴间",   Category.EMOTION, 0xFF5252);
        reg("grin",        "爽图 / 肥",     Category.EMOTION, 0xFFD54F);
        reg("thinking",    "存疑 / 待查",   Category.EMOTION, 0xFFB74D);
        reg("pray",        "求支援 / 救命", Category.EMOTION, 0x64B5F6);
        reg("cry",         "坐牢 / 惨死",   Category.EMOTION, 0x4DD0E1);
        reg("shock",       "惊险 / 突发",   Category.EMOTION, 0xFFA726);
        reg("cool",        "轻松拿捏",      Category.EMOTION, 0x26C6DA);
        reg("heart",       "喜欢 / 打卡",   Category.EMOTION, 0xF06292);

        // 战术 / 行动系（6 个）
        reg("skull",       "阵亡 / 极危",   Category.TACTICAL, 0xE0E0E0);
        reg("sword",       "优先攻坚",      Category.TACTICAL, 0x81D4FA);
        reg("shield",      "建议插压制器",  Category.TACTICAL, 0x5CE1E6);
        reg("warning",     "警戒 / 陷阱",   Category.TACTICAL, 0xFFCA28);
        reg("star",        "资源 / 宝藏",   Category.TACTICAL, 0xFFEE58);
        reg("camp",        "安全屋 / 营地", Category.TACTICAL, 0x81C784);
    }

    private static void reg(String id, String label, Category category, int accentRgb) {
        ResourceLocation tex = new ResourceLocation(CivilAdventureMod.MOD_ID, "textures/gui/pins/" + id + ".png");
        IconDef def = new IconDef(id, label, category, accentRgb, tex);
        ALL.add(def);
        BY_ID.put(id, def);
    }

    private TacticalPinIcons() {}

    public static List<IconDef> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static boolean isValid(String id) {
        return id != null && BY_ID.containsKey(id);
    }

    public static IconDef getOrDefault(String id) {
        if (id != null) {
            IconDef def = BY_ID.get(id);
            if (def != null) return def;
        }
        return ALL.get(0);
    }

    /** 快捷反应条默认展示的 8 个高频评价表情 */
    public static List<IconDef> quickReactions() {
        return List.of(
                getOrDefault("thumbs_up"),
                getOrDefault("thumbs_down"),
                getOrDefault("angry"),
                getOrDefault("grin"),
                getOrDefault("thinking"),
                getOrDefault("pray"),
                getOrDefault("cry"),
                getOrDefault("heart")
        );
    }
}
