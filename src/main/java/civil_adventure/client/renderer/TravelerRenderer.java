package civil_adventure.client.renderer;

import civil_adventure.entity.TravelerEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;

/**
 * 远方旅客渲染器：
 * 采用标准 PlayerModel 人形骨骼模型与原生高保真随机皮肤池。
 */
public class TravelerRenderer extends HumanoidMobRenderer<TravelerEntity, PlayerModel<TravelerEntity>> {

    public TravelerRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(TravelerEntity entity) {
        return DefaultPlayerSkin.getDefaultSkin(entity.getUUID());
    }
}
