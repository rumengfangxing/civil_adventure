package civil_adventure.siege.probe;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 探针测量结果容器：存储测量指标，支持动态占位符提取与条件校验。
 */
public final class ProbeResult {

    private final String probeId;
    private final Map<String, Object> data = new HashMap<>();

    public ProbeResult(String probeId) {
        this.probeId = probeId;
    }

    public String getProbeId() {
        return probeId;
    }

    public ProbeResult put(String key, Object value) {
        data.put(key, value);
        return this;
    }

    public Object get(String key) {
        return data.get(key);
    }

    public String getString(String key, String fallback) {
        Object val = data.get(key);
        return val != null ? String.valueOf(val) : fallback;
    }

    public boolean getBoolean(String key, boolean fallback) {
        Object val = data.get(key);
        if (val instanceof Boolean b) return b;
        if (val != null) return Boolean.parseBoolean(String.valueOf(val));
        return fallback;
    }

    public double getDouble(String key, double fallback) {
        Object val = data.get(key);
        if (val instanceof Number n) return n.doubleValue();
        if (val != null) {
            try {
                return Double.parseDouble(String.valueOf(val));
            } catch (Exception ignored) {}
        }
        return fallback;
    }

    public int getInt(String key, int fallback) {
        return (int) getDouble(key, fallback);
    }

    public Map<String, Object> getAll() {
        return Collections.unmodifiableMap(data);
    }

    /**
     * 将本探针的所有结果展开为占位符字典映射，例如 "probeId.has_suppressor" -> "true"
     */
    public void populatePlaceholders(Map<String, String> targetMap) {
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            targetMap.put(probeId + "." + entry.getKey(), String.valueOf(entry.getValue()));
            // 如果只有单一探针时，也方便直接用 field 名匹配
            targetMap.putIfAbsent("probe." + entry.getKey(), String.valueOf(entry.getValue()));
        }
    }
}
