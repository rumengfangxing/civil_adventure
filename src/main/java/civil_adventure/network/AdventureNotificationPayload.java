package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 服务端→客户端：敌对城镇确立/坍塌的顶部 HUD 广播通知（支持可选音效）。
 */
public record AdventureNotificationPayload(
        String title,
        String subtitle,
        int colorRgb,
        int durationTicks,
        String sound
) {
    public AdventureNotificationPayload(String title, String subtitle, int colorRgb, int durationTicks) {
        this(title, subtitle, colorRgb, durationTicks, "");
    }

    public AdventureNotificationPayload(String title, String subtitle, int colorRgb, String sound) {
        this(title, subtitle, colorRgb, 100, sound != null ? sound : "");
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeUtf(title != null ? title : "");
        buf.writeUtf(subtitle != null ? subtitle : "");
        buf.writeInt(colorRgb);
        buf.writeInt(durationTicks);
        buf.writeUtf(sound != null ? sound : "");
    }

    public static AdventureNotificationPayload read(FriendlyByteBuf buf) {
        return new AdventureNotificationPayload(
                buf.readUtf(),
                buf.readUtf(),
                buf.readInt(),
                buf.readInt(),
                buf.readUtf()
        );
    }
}
