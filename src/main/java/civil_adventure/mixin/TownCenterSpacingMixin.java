package civil_adventure.mixin;

import civil_adventure.federation.FederationStorage;
import civil.civilization.TownCenterTracker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 城镇中心范围与间距豁免 Mixin：
 * 仅在已确立的自由联邦领地或其辐射范围内豁免 11 区块间距限制，
 * 允许联邦下辖多城镇中心密集共存、同聚落并立与联邦网络互联；
 * 荒野及非联邦区域仍保留 Civillis 原生间距限制，防止无序扩张。
 */
@Mixin(value = TownCenterTracker.class, remap = false)
public class TownCenterSpacingMixin {

    @Inject(method = "passesSpacing", at = @At("HEAD"), cancellable = true)
    private void civil_adventure$exemptSpacing(String dim, int x, int y, int z, CallbackInfoReturnable<Boolean> cir) {
        try {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                ServerLevel overworld = server.overworld();
                FederationStorage storage = FederationStorage.get(overworld);
                if (storage != null && storage.isAtFederation(dim, x, z)) {
                    // 仅在联邦领地与辐射圈内豁免间距限制
                    cir.setReturnValue(true);
                }
            }
        } catch (Exception ignored) {}
    }
}
