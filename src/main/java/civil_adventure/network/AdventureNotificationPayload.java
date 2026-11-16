package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端→客户端：地缘易帜、霸权确立或冒险区事件的优雅顶部 HUD 广播通知
 */
public record AdventureNotificationPayload(
        String title,
        String subtitle,
        int colorRgb,
        int durationTicks
) {
    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(title != null ? title : "");
        buf.writeUtf(subtitle != null ? subtitle : "");
        buf.writeInt(colorRgb);
        buf.writeInt(durationTicks);
    }

    public static AdventureNotificationPayload read(FriendlyByteBuf buf) {
        return new AdventureNotificationPayload(
                buf.readUtf(),
                buf.readUtf(),
                buf.readInt(),
                buf.readInt()
        );
    }
}
