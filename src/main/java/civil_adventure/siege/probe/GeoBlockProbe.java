package civil_adventure.siege.probe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 地形与方块生态探针：测量地表高度、地表光照等级与指定生态方块出现频次。
 */
public class GeoBlockProbe implements SpatialProbe {

    public static final String TYPE = "geo_block_probe";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public ProbeResult execute(String probeId, ProbeContext context) {
        ProbeResult result = new ProbeResult(probeId);
        BlockPos center = context.epicenter();
        if (!context.level().isLoaded(center)) {
            result.put("surface_y", center.getY());
            result.put("light_level", 0);
            result.put("matched_blocks", 0);
            return result;
        }

        int surfaceY = context.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ());
        BlockPos surfacePos = new BlockPos(center.getX(), surfaceY, center.getZ());
        int light = context.level().getMaxLocalRawBrightness(surfacePos.above());

        result.put("surface_y", surfaceY);
        result.put("light_level", light);

        String targetBlock = context.getString("block", null);
        int sampleRadius = Math.min(32, context.getInt("sample_radius", 8));
        int matchCount = 0;

        if (targetBlock != null) {
            ResourceLocation targetId = new ResourceLocation(targetBlock);
            var expectedBlock = BuiltInRegistries.BLOCK.get(targetId);

            int startX = center.getX() - sampleRadius;
            int endX = center.getX() + sampleRadius;
            int startZ = center.getZ() - sampleRadius;
            int endZ = center.getZ() + sampleRadius;

            // 采样地表方块
            for (int x = startX; x <= endX; x += 2) {
                for (int z = startZ; z <= endZ; z += 2) {
                    if (!context.level().isLoaded(new BlockPos(x, center.getY(), z))) continue;
                    int y = context.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockPos p = new BlockPos(x, y - 1, z);
                    if (context.level().getBlockState(p).is(expectedBlock)) {
                        matchCount++;
                    }
                }
            }
        }

        result.put("matched_blocks", matchCount);
        return result;
    }
}
