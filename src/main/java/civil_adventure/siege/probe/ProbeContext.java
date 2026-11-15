package civil_adventure.siege.probe;

import civil_adventure.cluster.MacroCluster;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 探针执行上下文：包含当前世界、领地聚类、质心以及 JSON 中的探针配置参数。
 */
public record ProbeContext(
        ServerLevel level,
        MacroCluster cluster,
        BlockPos epicenter,
        JsonObject config
) {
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
                return config.get(key).getAsString();
            } catch (Exception ignored) {}
        }
        return defaultValue;
    }
}
