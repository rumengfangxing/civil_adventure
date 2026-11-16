package civil_adventure.siege.action;

import civil_adventure.CivilAdventureMod;
import civil_adventure.network.AdventureNotificationPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * 屏幕事件警报动作：向领地内玩家展示顶部轻量级 HUD 横幅（替代遮挡视线的全屏大标题）。
 */
public class TitleAction implements SiegeAction {

    public static final String TYPE = "title";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String titleStr = ctx.getString("title", "");
        String subStr = ctx.getString("subtitle", "");

        int fadeIn = ctx.getInt("fadeIn", 10);
        int stay = ctx.getInt("stay", 60);
        int fadeOut = ctx.getInt("fadeOut", 20);
        int totalTicks = Math.max(40, fadeIn + stay + fadeOut);

        // 清理旧格式符号
        String cleanTitle = titleStr.replaceAll("§[0-9a-fk-or]", "");
        String cleanSub = subStr.replaceAll("§[0-9a-fk-or]", "");

        // 默认红色警告
        int colorRgb = 0xE53935;

        AdventureNotificationPayload payload = new AdventureNotificationPayload(cleanTitle, cleanSub, colorRgb, totalTicks);

        for (ServerPlayer player : ctx.level().players()) {
            if (ctx.cluster() == null || ctx.cluster().containsBlock(player.blockPosition())) {
                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
            }
        }
    }
}
