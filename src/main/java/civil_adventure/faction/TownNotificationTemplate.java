package civil_adventure.faction;

/**
 * 敌对城镇确立/坍塌的通知模板（按不同确立途径独立配置）。
 * 支持占位符：{town}, {faction}, {tier}, {direction}, {origin}, {x}, {y}, {z}
 */
public record TownNotificationTemplate(
        String title,
        String subtitle,
        int colorRgb,
        String sound,
        int durationTicks
) {
    public String formatTitle(String town, String faction, int tier, String direction, String origin, int x, int y, int z) {
        return replace(title, town, faction, tier, direction, origin, x, y, z);
    }

    public String formatSubtitle(String town, String faction, int tier, String direction, String origin, int x, int y, int z) {
        return replace(subtitle, town, faction, tier, direction, origin, x, y, z);
    }

    private static String replace(String raw, String town, String faction, int tier, String direction, String origin, int x, int y, int z) {
        if (raw == null) return "";
        String safeTown = town != null ? town : "";
        return raw.replace("{town_name}", safeTown)
                .replace("{town}", safeTown)
                .replace("{faction}", faction != null ? faction : "")
                .replace("{tier}", String.valueOf(tier))
                .replace("{direction}", direction != null ? direction : "")
                .replace("{origin}", origin != null ? origin : "")
                .replace("{x}", String.valueOf(x))
                .replace("{y}", String.valueOf(y))
                .replace("{z}", String.valueOf(z));
    }
}
