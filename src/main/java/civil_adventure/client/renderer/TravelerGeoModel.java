package civil_adventure.client.renderer;

import civil_adventure.entity.TravelerEntity;
import civil_adventure.entity.TravelerProfession;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.model.data.EntityModelData;

/**
 * 远方旅客 GeckoLib 4 骨骼模型：
 * 支持 8 职业专属头饰 (hat_*)、背部行囊挂件 (pack_*) 动态显隐，
 * 手持账本 (prop_ledger) 交易显隐，以及头部视角追踪。
 */
public class TravelerGeoModel extends GeoModel<TravelerEntity> {

    private static final ResourceLocation MODEL =
            new ResourceLocation("civil_adventure", "geo/entity/traveler.geo.json");
    private static final ResourceLocation ANIMATIONS =
            new ResourceLocation("civil_adventure", "animations/entity/traveler.animation.json");

    @Override
    public ResourceLocation getModelResource(TravelerEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(TravelerEntity animatable) {
        String prof = TravelerProfession.normalizeId(animatable.getProfessionId());
        return new ResourceLocation("civil_adventure", "textures/entity/traveler/traveler_" + prof + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(TravelerEntity animatable) {
        return ANIMATIONS;
    }

    @Override
    public void setCustomAnimations(TravelerEntity animatable, long instanceId, AnimationState<TravelerEntity> animationState) {
        super.setCustomAnimations(animatable, instanceId, animationState);

        // 1. 头部视角追踪（叠加而非覆盖动画关键帧中的点头/摇头动作）
        CoreGeoBone head = getAnimationProcessor().getBone("head");
        EntityModelData entityData = animationState.getData(DataTickets.ENTITY_MODEL_DATA);
        if (head != null && entityData != null) {
            head.setRotX(head.getRotX() + entityData.headPitch() * Mth.DEG_TO_RAD);
            head.setRotY(head.getRotY() + entityData.netHeadYaw() * Mth.DEG_TO_RAD);
        }

        // 2. 8 职业专属头饰与背部挂件显隐
        String currentProf = TravelerProfession.normalizeId(animatable.getProfessionId());
        for (String id : TravelerProfession.ALL_IDS) {
            boolean match = id.equals(currentProf);
            CoreGeoBone hat = getAnimationProcessor().getBone("hat_" + id);
            if (hat != null) {
                hat.setHidden(!match);
            }
            CoreGeoBone pack = getAnimationProcessor().getBone("pack_" + id);
            if (pack != null) {
                pack.setHidden(!match);
            }
        }

        // 3. 手持账本：在交易期间或闲置翻看账本小动作时显示
        CoreGeoBone ledger = getAnimationProcessor().getBone("prop_ledger");
        if (ledger != null) {
            ledger.setHidden(!animatable.isShowingLedger());
        }
    }
}
