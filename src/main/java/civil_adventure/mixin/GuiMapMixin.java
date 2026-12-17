package civil_adventure.mixin;

import civil_adventure.client.AdaptiveMapOverlayRenderer;
import civil_adventure.client.WorldTerminalSession;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 挂载至 Xaero 大地图 GuiMap 视口：
 * 1. 当世界终端会话发出镜头定位请求时，平滑移动 cameraX / cameraZ 至目标据点、标注或压制器；
 * 2. 在 renderPreDropdown 阶段绘制冒险区角标、敌对城镇图钉、压制器覆盖圈与像素风战术标注。
 */
@Pseudo
@Mixin(targets = "xaero.map.gui.GuiMap", remap = false)
public class GuiMapMixin {

    @Shadow
    private double cameraX;

    @Shadow
    private double cameraZ;

    @Shadow
    private double scale;

    @Inject(method = "renderPreDropdown", at = @At("HEAD"), require = 0)
    private void adventure$onRenderPreDropdown(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (WorldTerminalSession.isActive() && WorldTerminalSession.hasCameraTarget()) {
            double tx = WorldTerminalSession.getTargetCameraX();
            double tz = WorldTerminalSession.getTargetCameraZ();
            double dx = tx - this.cameraX;
            double dz = tz - this.cameraZ;
            if (dx * dx + dz * dz <= 4.0) {
                this.cameraX = tx;
                this.cameraZ = tz;
                WorldTerminalSession.clearCameraTarget();
            } else {
                this.cameraX += dx * 0.25;
                this.cameraZ += dz * 0.25;
            }
        }

        if (guiGraphics != null) {
            AdaptiveMapOverlayRenderer.renderWorldMapOverlays(
                guiGraphics,
                this.cameraX,
                this.cameraZ,
                this.scale,
                guiGraphics.guiWidth(),
                guiGraphics.guiHeight(),
                mouseX,
                mouseY,
                partialTicks
            );
        }
    }
}
