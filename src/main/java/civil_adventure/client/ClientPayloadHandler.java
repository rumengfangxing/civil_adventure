package civil_adventure.client;

import civil_adventure.config.AdventureConfig;
import civil_adventure.network.AdventureTransitionPayload;
import civil.civilization.ZoneTransitionHud;
import civil.civilization.ZoneTransitionPayload;

/**
 * 客户端处理器：收到生态领地切换、聚类同步与易帜 HUD 通知。
 */
public class ClientPayloadHandler {

    public static void handleTransition(AdventureTransitionPayload payload, net.minecraftforge.network.NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> {
            if (!AdventureConfig.ADVENTURE_HUD_ENABLED.get()) return;

            int stateId = payload.entering() ? 2 : 1; // CAUTION / WILDERNESS
            String rawLabel = payload.label();
            String displayLabel = rawLabel;
            if (rawLabel != null && !rawLabel.isEmpty()) {
                if (net.minecraft.client.resources.language.I18n.exists(rawLabel)) {
                    displayLabel = net.minecraft.client.resources.language.I18n.get(rawLabel);
                }
            }
            var civilPayload = new ZoneTransitionPayload(payload.epoch(), stateId, displayLabel);
            ZoneTransitionHud.onPayload(civilPayload);
        });
        ctx.setPacketHandled(true);
    }

    public static void handle(AdventureTransitionPayload payload, net.minecraftforge.network.NetworkEvent.Context ctx) {
        handleTransition(payload, ctx);
    }

    public static void handleClusterSync(civil_adventure.network.AdventureClusterSyncPayload payload, net.minecraftforge.network.NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> ClientClusterCache.applySync(payload));
        ctx.setPacketHandled(true);
    }

    public static void handleAdventureNotification(civil_adventure.network.AdventureNotificationPayload payload, net.minecraftforge.network.NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> civil_adventure.client.gui.DominanceHudOverlay.show(
            payload.title(),
            payload.subtitle(),
            payload.colorRgb(),
            payload.durationTicks()
        ));
        ctx.setPacketHandled(true);
    }
}
