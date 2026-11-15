package civil_adventure.federation;

import civil_adventure.siege.CustomTerritoryRecord;
import civil_adventure.siege.CustomTerritoryStorage;
import civil.registry.TownCenterLevelRegistry;
import civil.registry.TownCenterLevelRegistry.ZoneBuffOffer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.ChunkPos;

import java.util.*;

/**
 * 联邦与城镇地缘增益调度服务：
 * 每秒扫描文明领地内的玩家，将所属城镇（及所在联邦所有子城镇汇聚的全部增益）
 * 动态授予玩家。完全兼容 Civillis 的 civil_town_center_levels 数据包。
 */
public class FederationBuffService {

    private static int tickCounter = 0;

    public static void onServerTick(MinecraftServer server) {
        if (++tickCounter % 20 != 0) return; // 每 20 ticks (1 秒) 调度一次

        ServerLevel overworld = server.overworld();
        FederationStorage fedStorage = FederationStorage.get(overworld);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!(player.level() instanceof ServerLevel level)) continue;

            BlockPos pPos = player.blockPosition();
            ChunkPos pChunk = new ChunkPos(pPos);

            // 查询覆盖当前区块的自定义文明据点
            List<CustomTerritoryRecord> coveredTowns = CustomTerritoryStorage.get(level).getCoveringChunk(pChunk.x, pChunk.z);
            if (coveredTowns.isEmpty()) continue;

            // 统计该玩家可享受的所有生效增益 offer IDs 及其堆叠计数
            Map<String, Integer> buffCounts = new HashMap<>();

            for (CustomTerritoryRecord townRec : coveredTowns) {
                // 仅限文明派系据点
                if (!townRec.factionId().toString().equals("civil:civilization")) continue;

                TownHallRecord town = fedStorage.getTown(townRec.id());
                if (town == null) continue;

                // 若加入了联邦，则拉取全联邦子城镇的汇聚增益；否则仅拉取本城增益
                if (town.getFederationId() != null) {
                    FederationRecord fed = fedStorage.getFederation(town.getFederationId());
                    if (fed != null) {
                        for (UUID subTownId : fed.getMemberTownIds()) {
                            TownHallRecord subTown = fedStorage.getTown(subTownId);
                            if (subTown != null) {
                                for (String buffId : subTown.getActiveBuffs()) {
                                    buffCounts.merge(buffId, 1, Integer::sum);
                                }
                            }
                        }
                    }
                } else {
                    for (String buffId : town.getActiveBuffs()) {
                        buffCounts.merge(buffId, 1, Integer::sum);
                    }
                }
            }

            if (buffCounts.isEmpty()) continue;

            // 应用增益效果到玩家身上
            for (Map.Entry<String, Integer> entry : buffCounts.entrySet()) {
                String buffOfferId = entry.getKey();
                int stackCount = entry.getValue();

                Optional<ZoneBuffOffer> offerOpt = TownCenterLevelRegistry.getOffer(buffOfferId);
                if (offerOpt.isEmpty()) continue;

                ZoneBuffOffer offer = offerOpt.get();
                MobEffect effect = offer.effect();
                if (effect == null) continue;

                // 多城镇同类增益叠加：基础为 0 (Level I)，每多一个城镇选择同一增益增加 1 阶，上限为 Level IV (amplifier 3)
                int amplifier = Math.min(3, (offer.increment() - 1) + (stackCount - 1));

                // 持续 120 ticks (6 秒)，平滑刷新
                player.addEffect(new MobEffectInstance(
                        effect,
                        120,
                        amplifier,
                        offer.ambient(),
                        offer.showParticles(),
                        offer.showIcon()
                ));
            }
        }
    }
}
