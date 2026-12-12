package civil_adventure.client;

import civil_adventure.CivilAdventureMod;
import civil_adventure.client.profile.OverlayProfileRegistry;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端注册：压制核心方块实体渲染器、覆层预设与顶部 HUD 注册。
 */
@Mod.EventBusSubscriber(modid = CivilAdventureMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ClientSetup {

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(OverlayProfileRegistry::init);
    }

    @SubscribeEvent
    public static void registerOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("adventure_dominance_hud", (gui, guiGraphics, partialTick, width, height) -> {
            civil_adventure.client.gui.DominanceHudOverlay.render(guiGraphics, width, height);
        });
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
            CivilAdventureMod.SUPPRESSOR_BLOCK_ENTITY.get(),
            ctx -> new AdventureSuppressorBlockRenderer());
    }
}
