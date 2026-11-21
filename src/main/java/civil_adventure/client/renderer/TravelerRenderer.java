package civil_adventure.client.renderer;

import civil_adventure.entity.TravelerEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/**
 * 远方旅客 GeckoLib 4 渲染器：
 * 自动加载 8 职业专属贴图与 *_glowmask.png 自发光图层（灯笼/药水瓶等）。
 */
public class TravelerRenderer extends GeoEntityRenderer<TravelerEntity> {

    public TravelerRenderer(EntityRendererProvider.Context context) {
        super(context, new TravelerGeoModel());
        this.shadowRadius = 0.5F;
        this.addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
