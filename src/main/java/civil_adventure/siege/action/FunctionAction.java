package civil_adventure.siege.action;

import civil_adventure.CivilAdventureMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerFunctionManager;
import net.minecraft.world.phys.Vec3;

/**
 * 原生数据包函数执行动作（type: "function"）。
 * 在触发源坐标处静默调用指定的 Minecraft function（如 "civil_adventure:town/illager_horn"）。
 */
public class FunctionAction implements SiegeAction {

    public static final String TYPE = "function";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String fnIdStr = ctx.getString("function", "");
        if (fnIdStr == null || fnIdStr.isBlank()) return;

        MinecraftServer server = ctx.level().getServer();
        ServerFunctionManager fm = server.getFunctions();
        ResourceLocation fnLoc = new ResourceLocation(fnIdStr.trim());
        fm.get(fnLoc).ifPresentOrElse(fn -> {
            CommandSourceStack stack = server.createCommandSourceStack()
                    .withLevel(ctx.level())
                    .withPosition(Vec3.atCenterOf(ctx.epicenter()))
                    .withPermission(2)
                    .withSuppressedOutput();
            fm.execute(fn, stack);
        }, () -> CivilAdventureMod.LOGGER.warn("[civil_adventure][TownEvent] 未找到数据包函数: {}", fnLoc));
    }
}
