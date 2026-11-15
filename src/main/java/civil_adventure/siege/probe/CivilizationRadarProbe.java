package civil_adventure.siege.probe;

import civil_adventure.CivilAdventureMod;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.score.AdventureScoreService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * 人类文明区压迫探针：探测周边文礼文明区的距离、文明分总和以及文明侵蚀度。
 */
public class CivilizationRadarProbe implements SpatialProbe {

    public static final String TYPE = "civilization_radar_probe";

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
        int radiusChunks = context.getInt("radius_chunks", 8);

        AdventureScoreService scoreService = CivilAdventureMod.getScoreService();
        if (scoreService == null) {
            result.put("distance_to_civil", 9999.0);
            result.put("nearby_civil_score", 0.0);
            result.put("is_encroaching", false);
            return result;
        }

        ResourceLocation dim = context.level().dimension().location();
        double minDistance = Double.MAX_VALUE;
        double totalCivilScore = 0.0;
        int civilChunks = 0;

        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                int cx = centerCx + dx;
                int cz = centerCz + dz;
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > radiusChunks) continue;

                long key = ChunkCoordPacker.pack(cx, cz);
                float[] raw = scoreService.getRawScores(dim, key);
                if (raw != null && raw.length > 0 && raw[0] >= 0.5f) {
                    civilChunks++;
                    totalCivilScore += raw[0];
                    if (dist < minDistance) {
                        minDistance = dist;
                    }
                }
            }
        }

        boolean hasCivil = civilChunks > 0;
        result.put("has_civilization_nearby", hasCivil);
        result.put("distance_to_civil", hasCivil ? minDistance : 9999.0);
        result.put("nearby_civil_score", totalCivilScore);
        result.put("is_encroaching", hasCivil && minDistance <= 3.0);

        return result;
    }
}
