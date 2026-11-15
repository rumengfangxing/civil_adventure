package civil_adventure.siege.action;

import civil_adventure.cluster.MacroCluster;
import civil_adventure.siege.HostileTerritoryNode;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 动作执行上下文：携带世界、领地聚类、质心、探针提取的宏变量字典以及动作的 JSON 配置。
 * 修复 C-03：
 * 1. 支持点号分隔的嵌套 JSON 路径读取（如 "positioning.mode"、"settings.rotation"）；
 * 2. 在 getDouble / getInt 中支持先通过 resolveString 解析 "{xxx}" 动态宏字符串再转数值。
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

    /**
     * 支持直接键名（如 "mode"）或点号嵌套路径（如 "positioning.mode"）查找 JsonElement
     */
    private JsonElement resolveElement(String keyPath) {
        if (config == null || keyPath == null || keyPath.isEmpty()) return null;
        if (config.has(keyPath)) {
            return config.get(keyPath);
        }
        if (keyPath.contains(".")) {
            String[] parts = keyPath.split("\\.");
            JsonElement current = config;
            for (String part : parts) {
                if (current instanceof JsonObject obj && obj.has(part)) {
                    current = obj.get(part);
                } else {
                    return null;
                }
            }
            return current;
        }
        return null;
    }

    public String getString(String key, String defaultValue) {
        JsonElement el = resolveElement(key);
        if (el != null && el.isJsonPrimitive()) {
            return resolveString(el.getAsString());
        }
        return defaultValue;
    }

    public double getDouble(String key, double defaultValue) {
        JsonElement el = resolveElement(key);
        if (el != null && el.isJsonPrimitive()) {
            JsonPrimitive prim = el.getAsJsonPrimitive();
            if (prim.isNumber()) {
                return prim.getAsDouble();
            }
            if (prim.isString()) {
                String resolved = resolveString(prim.getAsString()).trim();
                try {
                    return Double.parseDouble(resolved);
                } catch (NumberFormatException ignored) {}
            }
        }
        return defaultValue;
    }

    public int getInt(String key, int defaultValue) {
        JsonElement el = resolveElement(key);
        if (el != null && el.isJsonPrimitive()) {
            JsonPrimitive prim = el.getAsJsonPrimitive();
            if (prim.isNumber()) {
                return prim.getAsInt();
            }
            if (prim.isString()) {
                String resolved = resolveString(prim.getAsString()).trim();
                try {
                    return (int) Math.round(Double.parseDouble(resolved));
                } catch (NumberFormatException ignored) {}
            }
        }
        return defaultValue;
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        JsonElement el = resolveElement(key);
        if (el != null && el.isJsonPrimitive()) {
            JsonPrimitive prim = el.getAsJsonPrimitive();
            if (prim.isBoolean()) return prim.getAsBoolean();
            if (prim.isString()) return Boolean.parseBoolean(resolveString(prim.getAsString()).trim());
        }
        return defaultValue;
    }

    public ResourceLocation factionId() {
        if (cluster != null && cluster.hasDominance()) {
            return cluster.getDominantFaction().id();
        }
        return new ResourceLocation("civil_adventure", "unknown");
    }

    public int radiusBlocks() {
        if (cluster != null) {
            return Math.max(16, (int) Math.sqrt(cluster.getChunkCount()) * 16);
        }
        return 32;
    }
}
