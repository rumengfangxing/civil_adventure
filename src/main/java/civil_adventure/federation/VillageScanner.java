package civil_adventure.federation;

import civil.CivilServices;
import civil.civilization.TownCenterTracker;
import civil.civilization.TownCenterTracker.TownCenterEntry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 村庄与聚落基础设施扫描器：
 * 扫描村庄人口、床位、工作站与文明分，动态估价赎买金，
 * 并自动发现与合并周边已激活的 Civillis 讲台城镇中心。
 */
public class VillageScanner {

    public record LinkedTcInfo(BlockPos pos, int level, List<String> activeBuffs) {}

    public record VillageReport(
            int villagerCount,
            int bedCount,
            int workstationCount,
            boolean hasBell,
            double civilScore,
            int buyoutPrice,
            List<LinkedTcInfo> linkedTownCenters
    ) {
        public boolean isRecognizedSettlement() {
            return villagerCount > 0 || bedCount > 0 || hasBell;
        }

        public boolean canAffordCivilAnnexation(double baselineScore) {
            return villagerCount >= 3 && !linkedTownCenters.isEmpty() && civilScore >= (baselineScore + 15.0);
        }
    }

    public static VillageReport scan(ServerLevel level, BlockPos center, int radiusBlocks) {
        // 1. 扫描村民
        AABB box = new AABB(center).inflate(radiusBlocks, 32, radiusBlocks);
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class, box);
        int villagerCount = villagers.size();

        // 2. 扫描 POI (床、工作台、钟)
        PoiManager poiManager = level.getPoiManager();
        int bedCount = 0;
        int workstationCount = 0;
        boolean hasBell = false;

        var pois = poiManager.getInRange(type -> true, center, radiusBlocks, PoiManager.Occupancy.ANY).toList();
        for (var record : pois) {
            Holder<PoiType> type = record.getPoiType();
            if (type.is(PoiTypes.HOME)) {
                bedCount++;
            } else if (type.is(PoiTypes.MEETING)) {
                hasBell = true;
            } else {
                workstationCount++;
            }
        }

        // 3. 查询当前文明分
        double civilScore = 0.0;
        try {
            var civService = CivilServices.getCivilizationService();
            if (civService != null) {
                civilScore = civService.getScoreAt(level, center) * 100.0;
            }
        } catch (Exception ignored) {}

        // 基础设施贡献保底文明分
        double infraScore = (villagerCount * 1.5) + (bedCount * 0.8) + (workstationCount * 0.5) + (hasBell ? 5.0 : 0.0);
        civilScore = Math.max(civilScore, infraScore);

        // 4. 扫描周边 Civillis 讲台城镇中心 (扫描 96 格半径内)
        List<LinkedTcInfo> linkedTcs = new ArrayList<>();
        try {
            TownCenterTracker tracker = CivilServices.getTownCenterTracker();
            if (tracker != null && tracker.isInitialized()) {
                String dim = level.dimension().location().toString();
                double scanDistSq = 96.0 * 96.0;
                for (TownCenterEntry entry : tracker.allEntriesInDim(dim)) {
                    BlockPos tcPos = new BlockPos(entry.x(), entry.y(), entry.z());
                    if (tcPos.distSqr(center) <= scanDistSq) {
                        List<String> buffs = new ArrayList<>();
                        for (TownCenterTracker.AppliedEffect fx : entry.appliedEffects()) {
                            buffs.add(fx.zoneBuffOfferId());
                        }
                        linkedTcs.add(new LinkedTcInfo(tcPos, entry.level(), buffs));
                    }
                }
            }
        } catch (Exception ignored) {}

        // 5. 动态计算赎买金：工位与床位平抑上限 (最多计 12 防止模组建筑溢价)，空村荒废享 5 折折旧
        int effectiveBeds = Math.min(bedCount, 12);
        int effectiveWorkstations = Math.min(workstationCount, 12);
        int rawPrice = 16 + (villagerCount * 3) + effectiveBeds + effectiveWorkstations + (int)(civilScore / 25.0);
        int buyoutPrice = (villagerCount == 0) ? Math.max(12, rawPrice / 2) : Math.max(16, rawPrice);

        return new VillageReport(villagerCount, bedCount, workstationCount, hasBell, civilScore, buyoutPrice, linkedTcs);
    }
}
