package civil_adventure.siege.probe;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 探针注册中心：提供探针注册、查找与调度能力。
 */
public final class ProbeRegistry {

    private static final Map<String, SpatialProbe> PROBES = new ConcurrentHashMap<>();

    static {
        register(new SuppressorProbe());
        register(new PlayerThreatProbe());
        register(new ForceBalanceProbe());
        register(new MacroZoneProbe());
        register(new CivilizationRadarProbe());
        register(new GeoBlockProbe());
    }

    public static void register(SpatialProbe probe) {
        PROBES.put(probe.getType(), probe);
    }

    public static SpatialProbe get(String type) {
        return PROBES.get(type);
    }

    public static boolean has(String type) {
        return PROBES.containsKey(type);
    }
}
