package civil_adventure.siege.probe;

import civil_adventure.CivilAdventureMod;
import civil_adventure.score.AdventureScoreService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

/**
 * 压制前哨设施探针：嗅探领地或周边运转中的冒险区压制核心。
 */
public class SuppressorProbe implements SpatialProbe {

    public static final String TYPE = "suppressor_probe";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public ProbeResult execute(String probeId, ProbeContext context) {
        ProbeResult result = new ProbeResult(probeId);
        BlockPos center = context.epicenter();
        int radiusChunks = context.getInt("radius_chunks", 4);
        double maxDistSq = (radiusChunks * 16.0) * (radiusChunks * 16.0);

        AdventureScoreService scoreService = CivilAdventureMod.getScoreService();
        if (scoreService == null) {
            result.put("has_suppressor", false);
            result.put("suppressor_count", 0);
            return result;
        }

        ResourceLocation dim = context.level().dimension().location();
        Map<BlockPos, Float> activeSuppressors = scoreService.getActiveSuppressorBubbles(dim);

        int count = 0;
        BlockPos nearest = null;
        double nearestDistSq = Double.MAX_VALUE;

        if (activeSuppressors != null && !activeSuppressors.isEmpty()) {
            for (BlockPos pos : activeSuppressors.keySet()) {
                double distSq = pos.distSqr(center);
                if (distSq <= maxDistSq) {
                    count++;
                    if (distSq < nearestDistSq) {
                        nearestDistSq = distSq;
                        nearest = pos;
                    }
                }
            }
        }

        result.put("has_suppressor", count > 0);
        result.put("suppressor_count", count);

        if (nearest != null) {
            result.put("nearest_suppressor_x", nearest.getX());
            result.put("nearest_suppressor_y", nearest.getY());
            result.put("nearest_suppressor_z", nearest.getZ());
            result.put("nearest_suppressor_dist", Math.sqrt(nearestDistSq));
        } else {
            result.put("nearest_suppressor_x", center.getX());
            result.put("nearest_suppressor_y", center.getY());
            result.put("nearest_suppressor_z", center.getZ());
            result.put("nearest_suppressor_dist", 99999.0);
        }

        return result;
    }
}
