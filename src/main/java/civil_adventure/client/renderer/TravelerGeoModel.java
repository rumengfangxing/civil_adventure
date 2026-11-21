package civil_adventure.client.renderer;

import civil_adventure.entity.TravelerEntity;
import civil_adventure.entity.TravelerProfession;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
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

        // 1. 头部视角追踪：仅在未播放交互/待机头部动作时直接赋值（绝不累加 prevFrame 避免鬼畜旋转）
        CoreGeoBone head = getAnimationProcessor().getBone("head");
        EntityModelData entityData = animationState.getData(DataTickets.ENTITY_MODEL_DATA);
        if (head != null && entityData != null) {
            boolean animControllingHead = false;
            AnimatableManager<?> mgr = animatable.getAnimatableInstanceCache().getManagerForId(animatable.getId());
            if (mgr != null) {
                AnimationController<?> actionCtrl = mgr.getAnimationControllers().get("action_controller");
                AnimationController<?> fidgetCtrl = mgr.getAnimationControllers().get("idle_fidget_controller");
                if ((actionCtrl != null && actionCtrl.getAnimationState() != AnimationController.State.STOPPED)
                        || (fidgetCtrl != null && fidgetCtrl.getCurrentRawAnimation() != null
                            && fidgetCtrl.getAnimationState() != AnimationController.State.STOPPED)) {
                    animControllingHead = true;
                }
            }
            if (!animControllingHead) {
                float pitch = Mth.clamp(entityData.headPitch(), -40.0F, 40.0F);
                float yaw = Mth.clamp(entityData.netHeadYaw(), -60.0F, 60.0F);
                head.setRotX(pitch * Mth.DEG_TO_RAD);
                head.setRotY(yaw * Mth.DEG_TO_RAD);
            }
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
