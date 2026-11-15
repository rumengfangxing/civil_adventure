package civil_adventure.siege.action;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerPlayer;

/**
 * 屏幕大标题警报动作：向领地内玩家展示带颜色的警告大标题与副标题。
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

        Component title = Component.literal(titleStr);
        Component subtitle = Component.literal(subStr);

        for (ServerPlayer player : ctx.level().players()) {
            if (ctx.cluster() == null || ctx.cluster().containsBlock(player.blockPosition())) {
                player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
                if (!titleStr.isEmpty()) {
                    player.connection.send(new ClientboundSetTitleTextPacket(title));
                }
                if (!subStr.isEmpty()) {
                    player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
                }
            }
        }
    }
}
