package civil_adventure.client;

import civil_adventure.client.gui.DominanceHudOverlay;
import civil_adventure.client.gui.SuppressorScreen;
import civil_adventure.client.gui.WorldTerminalScreen;
import civil_adventure.config.AdventureConfig;
import civil_adventure.network.AdventureClusterSyncPayload;
import civil_adventure.network.AdventureNotificationPayload;
import civil_adventure.network.AdventureTransitionPayload;
import civil_adventure.network.SuppressorOpenScreenPayload;
import civil_adventure.network.WorldTerminalSyncPayload;
import civil.civilization.ZoneTransitionHud;
import civil.civilization.ZoneTransitionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端网络包统一处理器：
 * 处理领地切换、聚类与城镇图钉同步、敌对城镇通知音效、压制器战术界面与世界终端增量同步。
 */
public class ClientPayloadHandler {

    public static void handleTransition(AdventureTransitionPayload payload, NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> {
            if (!AdventureConfig.ADVENTURE_HUD_ENABLED.get()) return;

            int stateId = payload.entering() ? 2 : 1;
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

    public static void handle(AdventureTransitionPayload payload, NetworkEvent.Context ctx) {
        handleTransition(payload, ctx);
    }

    public static void handleClusterSync(AdventureClusterSyncPayload payload, NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> ClientClusterCache.applySync(payload));
        ctx.setPacketHandled(true);
    }

    public static void handleAdventureNotification(AdventureNotificationPayload payload, NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> {
            DominanceHudOverlay.show(
                    payload.title(),
                    payload.subtitle(),
                    payload.colorRgb(),
                    payload.durationTicks()
            );
            if (payload.sound() != null && !payload.sound().isEmpty()) {
                ResourceLocation soundLoc = ResourceLocation.tryParse(payload.sound());
                if (soundLoc != null) {
                    SoundEvent se = BuiltInRegistries.SOUND_EVENT.getOptional(soundLoc)
                            .orElseGet(() -> SoundEvent.createVariableRangeEvent(soundLoc));
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(se, 1.0F, 0.85F));
                }
            }
        });
        ctx.setPacketHandled(true);
    }

    public static void handleSuppressorOpen(SuppressorOpenScreenPayload payload, NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> Minecraft.getInstance().setScreen(new SuppressorScreen(payload)));
        ctx.setPacketHandled(true);
    }

    public static void handleWorldTerminalSync(WorldTerminalSyncPayload payload, NetworkEvent.Context ctx) {
        ctx.enqueueWork(() -> {
            ClientClusterCache.applyTerminalSync(payload);
            if (payload.openScreen()) {
                WorldTerminalSession.openTerminalMap(payload.dimension(), payload.terminalPos());
            } else if (Minecraft.getInstance().screen instanceof WorldTerminalScreen screen) {
                screen.refreshAfterSync();
            }
        });
        ctx.setPacketHandled(true);
    }
}
