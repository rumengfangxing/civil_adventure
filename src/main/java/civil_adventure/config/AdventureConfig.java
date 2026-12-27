package civil_adventure.config;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

public class AdventureConfig {
    public static final ForgeConfigSpec.IntValue DETECTION_RADIUS;
    public static final ForgeConfigSpec.DoubleValue NORMALIZATION_DIVISOR;
    public static final ForgeConfigSpec.DoubleValue ZONE_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue CIV_OVERRIDE_THRESHOLD;
    public static final ForgeConfigSpec.IntValue SCAN_INTERVAL;
    public static final ForgeConfigSpec.IntValue BUFF_TIMEOUT;
    public static final ForgeConfigSpec.ConfigValue<String> ADVENTURE_FILL_COLOR;
    public static final ForgeConfigSpec.BooleanValue ADVENTURE_HUD_ENABLED;
    public static final ForgeConfigSpec.IntValue XAEROS_ALPHA;
    public static final ForgeConfigSpec.DoubleValue MAP_OVERLAY_OPACITY;
    public static final ForgeConfigSpec.BooleanValue WORLDMAP_SHADER_ENABLED;
    public static final ForgeConfigSpec.IntValue SCOUT_RADIUS_CHUNKS;
    public static final ForgeConfigSpec.ConfigValue<String> DEFAULT_PROFILE_ID;
    public static final ForgeConfigSpec.IntValue RECALC_COOLDOWN;
    public static final ForgeConfigSpec.DoubleValue SUPPRESS_PERCENT;
    public static final ForgeConfigSpec.DoubleValue SUPPRESS_FIXED;
    public static final ForgeConfigSpec.IntValue SUPPRESS_INTERVAL;
    public static final ForgeConfigSpec.IntValue SUPPRESS_RADIUS;
    public static final ForgeConfigSpec.ConfigValue<String> SUPPRESSOR_COST_ITEM;
    public static final ForgeConfigSpec.IntValue SUPPRESSOR_BUFF_COST;
    public static final ForgeConfigSpec.IntValue SUPPRESSOR_SPREAD_COST;
    public static final ForgeConfigSpec.IntValue SUPPRESSOR_TUNING_TICKS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> IGNORED_FACTIONS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> EXCLUDED_DIMENSIONS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DIMENSION_SUPPRESSOR_COST_SCALE;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DIMENSION_SUPPRESSOR_RADIUS_SCALE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("冒险区检测范围 — 仿文礼 detectionRadius");
        builder.push("detection");

        DETECTION_RADIUS = builder
            .comment("冒险区判定半径（区块），3 = 7×7 区块区域")
            .defineInRange("radius_chunks", 3, 1, 16);

        builder.pop();

        builder.comment("分数计算");
        builder.push("scoring");

        NORMALIZATION_DIVISOR = builder
            .comment("归一化除数（仿文礼 normalizationFactor），原始分 ÷ 此值 = 归一化分")
            .defineInRange("normalization_divisor", 5.0, 0.1, 1000.0);

        ZONE_THRESHOLD = builder
            .comment("冒险区触发阈值（归一化分 ≥ 此值即视为冒险区）")
            .defineInRange("zone_threshold", 0.7, 0.01, 1.0);

        CIV_OVERRIDE_THRESHOLD = builder
            .comment("覆盖文礼文明区的阈值（归一化分），0=任何方块存在即覆盖")
            .defineInRange("civ_override_threshold", 0.7, 0.0, 1.0);

        builder.pop();

        builder.comment("Xaeros 小地图冒险区颜色");
        builder.push("xaeros_color");

        ADVENTURE_FILL_COLOR = builder
            .comment("冒险区色 (hex RGB)")
            .define("color", "F08252");

        builder.pop();

        builder.comment("Xaeros 透明度与大地图遮罩（默认柔和半透明，可自由调整）");
        builder.push("xaeros_alpha");

        XAEROS_ALPHA = builder
            .comment("冒险区小地图不透明度 (0-255, 默认 115 半透明)")
            .defineInRange("alpha", 115, 0, 255);

        MAP_OVERLAY_OPACITY = builder
            .comment("战术大地图遮罩不透明度 (0.0-1.0, 默认 0.45 半透明)")
            .defineInRange("map_overlay_opacity", 0.45, 0.0, 1.0);

        builder.pop();

        builder.comment("大地图战术覆层");
        builder.push("map_overlay");

        WORLDMAP_SHADER_ENABLED = builder
            .comment("是否启用 Xaero 大地图战术覆层与敌对城镇图钉")
            .define("enabled", true);

        SCOUT_RADIUS_CHUNKS = builder
            .comment("玩家走过时探明周围战争迷雾的半径（区块），4 = 9x9 区块探明范围")
            .defineInRange("scout_radius_chunks", 4, 1, 16);

        DEFAULT_PROFILE_ID = builder
            .comment("默认覆层主题预设 ID (如 civil_adventure:cyber_warning)")
            .define("default_profile", "civil_adventure:cyber_warning");

        builder.pop();

        builder.comment("界面提示");
        builder.push("hud");

        ADVENTURE_HUD_ENABLED = builder
            .comment("启用敌对城镇确立/攻克 HUD 提示")
            .define("enabled", true);

        builder.pop();

        builder.comment("实体强化扫描");
        builder.push("entity_scan");

        SCAN_INTERVAL = builder
            .comment("实体检测间隔（tick），20 tick = 1 秒")
            .defineInRange("interval_ticks", 100, 20, 12000);

        BUFF_TIMEOUT = builder
            .comment("离开冒险区后属性保留时间（tick），到期回收")
            .defineInRange("buff_timeout_ticks", 200, 20, 12000);

        RECALC_COOLDOWN = builder
            .comment("方块变化批量重算冷却（tick），冷却期内收集变化、到期一次性算完")
            .defineInRange("recalc_cooldown_ticks", 5, 1, 100);

        builder.pop();

        builder.comment("冒险区战术压制器（按效果一次性消耗，时间仅为调谐启动过程）");
        builder.push("suppressor");

        SUPPRESS_PERCENT = builder
            .comment("兼容保留：每次压制削减的百分比")
            .defineInRange("percent", 0.01, 0.0, 1.0);

        SUPPRESS_FIXED = builder
            .comment("兼容保留：每次压制削减的固定分数")
            .defineInRange("fixed", 3.0, 0.0, 1000.0);

        SUPPRESS_INTERVAL = builder
            .comment("压制器侦测与干扰场心跳间隔（tick）")
            .defineInRange("interval_ticks", 60, 10, 12000);

        SUPPRESS_RADIUS = builder
            .comment("压制器侦测与战术干扰半径（区块），6 = 96 格")
            .defineInRange("radius_chunks", 6, 1, 32);

        SUPPRESSOR_COST_ITEM = builder
            .comment("压制器默认消耗品物品 ID（按自选镇压条目与封锁蔓延一次性结算）")
            .define("cost_item", "minecraft:amethyst_shard");

        SUPPRESSOR_BUFF_COST = builder
            .comment("每自选镇压 1 条城镇增幅默认消耗的物品数量")
            .defineInRange("buff_cost_count", 2, 0, 64);

        SUPPRESSOR_SPREAD_COST = builder
            .comment("开启“封锁蔓延”默认消耗的物品数量")
            .defineInRange("spread_block_cost_count", 4, 0, 64);

        SUPPRESSOR_TUNING_TICKS = builder
            .comment("压制器调谐启动过程时长（tick，20 tick = 1 秒；启动完成后持续维持，不再按时间耗材）")
            .defineInRange("tuning_ticks", 200, 10, 2400);

        IGNORED_FACTIONS = builder
            .comment("压制方块忽略的派系白名单")
            .defineListAllowEmpty("ignored_factions", List.of(), o -> o instanceof String);

        builder.pop();

        builder.comment("维度级规则（排除扫描、压制器维度消耗与半径倍率）");
        builder.push("dimensions");

        EXCLUDED_DIMENSIONS = builder
            .comment("完全排除文礼冒险扫描、聚类、实体打标与攻城/城镇事件的维度 ID 列表（如 [\"fib_dimensions:end_threshold\"]）")
            .defineListAllowEmpty("excluded_dimensions", List.of(), o -> o instanceof String);

        DIMENSION_SUPPRESSOR_COST_SCALE = builder
            .comment("按维度缩放压制器耗材倍率，格式 \"dim_id=multiplier\"（范围 0.1~10.0，如 \"fib_dimensions:flesh_wasteland_deep=2.0\"）")
            .defineListAllowEmpty("suppressor_cost_scale", List.of(), o -> o instanceof String);

        DIMENSION_SUPPRESSOR_RADIUS_SCALE = builder
            .comment("按维度缩放压制器干扰半径倍率，格式 \"dim_id=multiplier\"（范围 0.1~4.0，如 \"fib_dimensions:flesh_wasteland_deep=0.6\"）")
            .defineListAllowEmpty("suppressor_radius_scale", List.of(), o -> o instanceof String);

        builder.pop();

        SPEC = builder.build();
    }

    public static final ForgeConfigSpec SPEC;

    public static int parseHexColor(String hex) {
        if (hex == null || hex.isBlank()) return 0xFFF08252;
        try {
            String clean = hex.trim();
            if (clean.startsWith("#")) clean = clean.substring(1);
            if (clean.length() == 6) clean = "FF" + clean;
            return (int) (Long.parseLong(clean, 16) & 0xFFFFFFFFL);
        } catch (NumberFormatException e) {
            return 0xFFF08252;
        }
    }

    public static boolean isDimensionExcluded(ResourceLocation dim) {
        if (dim == null || !SPEC.isLoaded()) return false;
        String target = dim.toString();
        for (String entry : EXCLUDED_DIMENSIONS.get()) {
            if (entry != null && target.equalsIgnoreCase(entry.trim())) {
                return true;
            }
        }
        return false;
    }

    public static double getDimensionSuppressorCostScale(ResourceLocation dim) {
        return parseDimensionScale(dim, DIMENSION_SUPPRESSOR_COST_SCALE, 0.1, 10.0);
    }

    public static double getDimensionSuppressorRadiusScale(ResourceLocation dim) {
        return parseDimensionScale(dim, DIMENSION_SUPPRESSOR_RADIUS_SCALE, 0.1, 4.0);
    }

    private static double parseDimensionScale(ResourceLocation dim,
                                              ForgeConfigSpec.ConfigValue<List<? extends String>> listCfg,
                                              double min, double max) {
        if (dim == null || !SPEC.isLoaded()) return 1.0;
        String target = dim.toString();
        for (String raw : listCfg.get()) {
            if (raw == null) continue;
            int eq = raw.indexOf('=');
            if (eq <= 0 || eq >= raw.length() - 1) continue;
            String key = raw.substring(0, eq).trim();
            if (!target.equalsIgnoreCase(key)) continue;
            try {
                double val = Double.parseDouble(raw.substring(eq + 1).trim());
                if (Double.isFinite(val)) {
                    return Math.max(min, Math.min(max, val));
                }
            } catch (NumberFormatException ignored) {
                return 1.0;
            }
        }
        return 1.0;
    }
}
