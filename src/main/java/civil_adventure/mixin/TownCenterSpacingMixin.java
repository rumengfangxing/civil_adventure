package civil_adventure.mixin;

import civil.civilization.TownCenterTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 城镇中心范围与间距豁免 Mixin：
 * 移除 Civillis 原生强制的 11 区块间距卡死限制，
 * 允许多城镇中心密集共存、同村并立与联邦网络互联。
 */
@Mixin(value = TownCenterTracker.class, remap = false)
public class TownCenterSpacingMixin {

    @Inject(method = "passesSpacing", at = @At("HEAD"), cancellable = true)
    private void civil_adventure$exemptSpacing(String dim, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        // 允许密集建镇，直接豁免 11 区块强制间距限制
        cir.setReturnValue(true);
    }
}
