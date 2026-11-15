package civil_adventure.siege.probe;

import civil_adventure.CivilAdventureMod;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.cluster.MacroClusterManager;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.score.AdventureScoreService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;

/**
 * 宏观领地与派系接壤探针：探测周边其他宏观聚类领地、所属派系与接壤距离。
 */
public class MacroZoneProbe implements SpatialProbe {

    public static final String TYPE = "macro_zone_probe";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public ProbeResult execute(String probeId, ProbeContext context) {
        ProbeResult result = new ProbeResult(probeId);
        BlockPos center = context.epicenter();
        int centerCx = center.getX() >> 4;
        int centerCz = center.getZ() >> 4;
        int maxDistChunks = context.getInt("radius_chunks", 12);

        AdventureScoreService scoreService = CivilAdventureMod.getScoreService();
        if (scoreService == null) {
            result.put("has_neighbor_zone", false);
            result.put("neighbor_zone_count", 0);
            return result;
        }

        ResourceLocation dim = context.level().dimension().location();
        MacroClusterManager mcm = scoreService.getClusterManager(dim);
        Collection<MacroCluster> allClusters = mcm.getAllClusters();

        MacroCluster myCluster = context.cluster();
        int myClusterId = (myCluster != null) ? myCluster.getId() : -1;
        byte myDominantIdx = (myCluster != null) ? myCluster.getDominantIndex() : -1;

        int neighborCount = 0;
        MacroCluster nearestNeighbor = null;
        double nearestDistChunks = Double.MAX_VALUE;

        for (MacroCluster c : allClusters) {
            if (c.getId() == myClusterId || !c.hasDominance()) continue;

            BlockPos ep = c.getEpicenter();
            int nCx = ep.getX() >> 4;
            int nCz = ep.getZ() >> 4;
            double dist = Math.sqrt((centerCx - nCx) * (centerCx - nCx) + (centerCz - nCz) * (centerCz - nCz));

            if (dist <= maxDistChunks) {
                neighborCount++;
                if (dist < nearestDistChunks) {
                    nearestDistChunks = dist;
                    nearestNeighbor = c;
                }
            }
        }

        result.put("has_neighbor_zone", neighborCount > 0);
        result.put("neighbor_zone_count", neighborCount);

        if (nearestNeighbor != null) {
            FactionDefinition nFac = nearestNeighbor.getDominantFaction();
            result.put("nearest_zone_faction", (nFac != null) ? nFac.id().toString() : "unknown");
            result.put("nearest_zone_dist_chunks", nearestDistChunks);
            result.put("nearest_zone_score", nearestNeighbor.getDominantTotalScore());
            result.put("is_hostile_neighbor", nearestNeighbor.getDominantIndex() != myDominantIdx);

            BlockPos ep = nearestNeighbor.getEpicenter();
            result.put("nearest_zone_epicenter_x", ep.getX());
            result.put("nearest_zone_epicenter_y", ep.getY());
            result.put("nearest_zone_epicenter_z", ep.getZ());
        } else {
            result.put("nearest_zone_faction", "none");
            result.put("nearest_zone_dist_chunks", 9999.0);
            result.put("nearest_zone_score", 0.0);
            result.put("is_hostile_neighbor", false);
            result.put("nearest_zone_epicenter_x", center.getX());
            result.put("nearest_zone_epicenter_y", center.getY());
            result.put("nearest_zone_epicenter_z", center.getZ());
        }

        return result;
    }
}
