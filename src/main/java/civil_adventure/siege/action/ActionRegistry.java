package civil_adventure.siege.action;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 动作注册中心：管理所有可用的动作积木碎片（含原生 function 调用）。
 */
public final class ActionRegistry {

    private static final Map<String, SiegeAction> ACTIONS = new ConcurrentHashMap<>();

    static {
        register(new SoundAction());
        register(new ParticleAction());
        register(new TitleAction());
        register(new SpawnMobsAction());
        register(new ApplyEffectAction());
        register(new WeatherAction());
        register(new CommandAction());
        register(new FunctionAction());
        register(new PlaceStructureAction());
        register(new KubeJSEventAction());
    }

    public static void register(SiegeAction action) {
        ACTIONS.put(action.getType(), action);
    }

    public static SiegeAction get(String type) {
        return ACTIONS.get(type);
    }

    public static boolean has(String type) {
        return ACTIONS.containsKey(type);
    }
}
