package civil_adventure.siege.action;

import civil_adventure.siege.event.SiegeActionEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * KubeJS 联动动作：向 Forge 事件总线抛出事件，供自定义脚本全权接管。
 */
public class KubeJSEventAction implements SiegeAction {

    public static final String TYPE = "kubejs_event";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String eventName = ctx.getString("event_name", "default_siege");
        MinecraftForge.EVENT_BUS.post(new SiegeActionEvent(
                ctx.level(),
                eventName,
                ctx.cluster(),
                ctx.node(),
                ctx.epicenter(),
                ctx.placeholders()
        ));
    }
}
