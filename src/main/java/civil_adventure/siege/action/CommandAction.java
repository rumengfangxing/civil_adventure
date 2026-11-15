package civil_adventure.siege.action;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 原生指令动作：万能指令执行器，支持探针与领地宏变量自动替换。
 */
public class CommandAction implements SiegeAction {

    public static final String TYPE = "execute_command";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        if (!ctx.config().has("commands")) return;

        ServerLevel level = ctx.level();
        CommandSourceStack source = level.getServer().createCommandSourceStack()
                .withLevel(level)
                .withPosition(Vec3.atCenterOf(ctx.epicenter()))
                .withPermission(2)
                .withSuppressedOutput();

        JsonArray cmdArray = ctx.config().getAsJsonArray("commands");
        for (JsonElement element : cmdArray) {
            String rawCmd = element.getAsString();
            String resolvedCmd = ctx.resolveString(rawCmd);
            if (resolvedCmd.startsWith("/")) {
                resolvedCmd = resolvedCmd.substring(1);
            }
            level.getServer().getCommands().performPrefixedCommand(source, resolvedCmd);
        }
    }
}
