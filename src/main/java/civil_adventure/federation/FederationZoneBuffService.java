package civil_adventure.federation;

import civil.registry.TownCenterLevelRegistry;
import civil.registry.TownCenterLevelRegistry.ZoneBuffOffer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;

import java.util.*;

/**
 * 联邦全域增益辐射服务：
 * 周期性扫描位于联邦领地及辐射范围内的玩家，
 * 将各子城镇扫描合并的所有 Civillis 讲台 Buff 汇聚并全量赋予玩家。
 */
public final class FederationZoneBuffService {

    private FederationZoneBuffService() {}

    public static void onServerTick(MinecraftServer server) {
        long currentTick = server.overworld().getGameTime();
        if (currentTick % 40 != 0) return; // 每 2 秒刷新一次

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.isAlive()) continue;
            if (!(player.level() instanceof ServerLevel sLevel)) continue;

            FederationStorage storage = FederationStorage.get(sLevel);
            BlockPos playerPos = player.blockPosition();

            // 检查玩家是否处在任一已收编城镇/联邦覆盖半径内
            TownHallRecord nearestTown = null;
            double nearestDistSq = Double.MAX_VALUE;

            for (TownHallRecord town : storage.getAllTowns()) {
                if (!town.getDimension().equals(sLevel.dimension())) continue;
                if (!town.isIncorporated()) continue;

                // 计算覆盖半径：若加入联邦，按联邦总影响力半径计算；否则按单城半径
                int radiusChunks = 6;
                if (town.getFederationId() != null) {
                    FederationRecord fed = storage.getFederation(town.getFederationId());
                    if (fed != null) {
                        radiusChunks = Math.max(6, fed.calculateInfluenceRadiusChunks(storage));
                    }
                }
                double radiusBlocks = radiusChunks * 16.0;
                double distSq = town.getPos().distSqr(playerPos);

                if (distSq <= radiusBlocks * radiusBlocks) {
                    if (distSq < nearestDistSq) {
                        nearestDistSq = distSq;
                        nearestTown = town;
                    }
                }
            }

            if (nearestTown != null) {
                Set<String> mergedBuffs = storage.getMergedBuffOffersForTown(nearestTown.getId());
                for (String buffId : mergedBuffs) {
                    Optional<ZoneBuffOffer> opt = TownCenterLevelRegistry.getOffer(buffId);
                    if (opt.isPresent()) {
                        ZoneBuffOffer offer = opt.get();
                        if (offer.effect() != null) {
                            player.addEffect(new MobEffectInstance(
                                    offer.effect(),
                                    100, // 5 秒持续时间，保证 2 秒周期性续期平滑不闪烁
                                    0,
                                    offer.ambient(),
                                    offer.showParticles(),
                                    offer.showIcon()
                            ));
                        }
                    }
                }
            }
        }
    }
}
