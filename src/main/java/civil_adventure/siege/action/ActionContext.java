package civil_adventure.siege.action;

import civil_adventure.cluster.MacroCluster;
import civil_adventure.siege.HostileTerritoryNode;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 动作执行上下文：携带世界、领地聚类、质心、探针提取的宏变量字典以及动作的 JSON 配置。
 */
public record ActionContext(
        ServerLevel level,
        MacroCluster cluster,
        HostileTerritoryNode node,
        BlockPos epicenter,
        Map<String, String> placeholders,
        JsonObject config
) {
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{([a-zA-Z0-9_.-]+)\\}");

    /**
     * 将输入字符串中的所有 {placeholder} 占位符替换为运行时真实值
     */
    public String resolveString(String input) {
        if (input == null || placeholders == null || !input.contains("{")) {
            return input;
        }
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(input);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            String replacement = placeholders.getOrDefault(key, matcher.group(0));
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public int getInt(String key, int defaultValue) {
        if (config != null && config.has(key)) {
            try {
                return config.get(key).getAsInt();
            } catch (Exception ignored) {}
        }
        return defaultValue;
    }

    public double getDouble(String key, double defaultValue) {
        if (config != null && config.has(key)) {
            try {
                return config.get(key).getAsDouble();
            } catch (Exception ignored) {}
        }
        return defaultValue;
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        if (config != null && config.has(key)) {
            try {
                return config.get(key).getAsBoolean();
            } catch (Exception ignored) {}
        }
        return defaultValue;
    }

    public String getString(String key, String defaultValue) {
        if (config != null && config.has(key)) {
            try {
                return resolveString(config.get(key).getAsString());
            } catch (Exception ignored) {}
        }
        return defaultValue;
    }
}
