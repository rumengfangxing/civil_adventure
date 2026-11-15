package civil_adventure.siege.action;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Random;

/**
 * 结构智能空间定位算法器：
 * 提供前沿推进 (forward_expansion)、地表智能吸附 (surface_snap)、环形防卫圈 (radial_ring) 与平整地基快筛。
 * 修复 C-04：全流程引入 isAreaLoaded 检查，杜绝跨越未加载区块引发的世界生成卡顿与死锁。
 */
public final class StructurePositioner {

    private static final Random RANDOM = new Random();

    /**
     * 智能计算结构最佳落点坐标
     */
    public static BlockPos resolvePosition(ActionContext ctx, BlockPos basePos, int width, int depth) {
        ServerLevel level = ctx.level();
        if (!level.isLoaded(basePos)) {
            return null;
        }

        String mode = ctx.getString("positioning.mode", "surface_snap");

        return switch (mode) {
            case "forward_expansion" -> resolveForwardExpansion(ctx, basePos, width, depth);
            case "radial_ring" -> resolveRadialRing(ctx, basePos, width, depth);
            case "near_probe" -> resolveNearProbe(ctx, basePos, width, depth);
            default -> resolveSurfaceSnap(ctx, basePos, width, depth);
        };
    }

    /**
     * 检查目标矩形范围内的所有区块是否均处于已加载状态
     */
    public static boolean isAreaLoaded(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        int minCX = minX >> 4;
        int maxCX = maxX >> 4;
        int minCZ = minZ >> 4;
        int maxCZ = maxZ >> 4;
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 模式 1：智能地表吸附 (surface_snap)
     * 调用原生 Heightmap.Types.MOTION_BLOCKING_NO_LEAVES，穿透树叶与高空，精确落于实体地表。
     */
    public static BlockPos resolveSurfaceSnap(ActionContext ctx, BlockPos pos, int width, int depth) {
        ServerLevel level = ctx.level();
        int x = pos.getX();
        int z = pos.getZ();
        if (!isAreaLoaded(level, x - width / 2, z - depth / 2, x + width / 2, z + depth / 2)) {
            return null;
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new BlockPos(x, y, z);
    }

    /**
     * 模式 2：前沿推进定位 (forward_expansion)
     * 从据点质心朝向目标（如玩家压制核心或最近敌人）的方向向前推进 distance 格。
     */
    public static BlockPos resolveForwardExpansion(ActionContext ctx, BlockPos epicenter, int width, int depth) {
        ServerLevel level = ctx.level();
        double fallbackX = findPlaceholderCoord(ctx, "nearest_suppressor_x", epicenter.getX());
        double fallbackZ = findPlaceholderCoord(ctx, "nearest_suppressor_z", epicenter.getZ());

        double targetX = ctx.getDouble("positioning.target_x", fallbackX);
        double targetZ = ctx.getDouble("positioning.target_z", fallbackZ);
        double distance = ctx.getDouble("positioning.distance", 20.0);

        double dx = targetX - epicenter.getX();
        double dz = targetZ - epicenter.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);

        double dirX = (len > 0.001) ? (dx / len) : (RANDOM.nextDouble() * 2 - 1);
        double dirZ = (len > 0.001) ? (dz / len) : (RANDOM.nextDouble() * 2 - 1);

        int bestX = epicenter.getX() + (int) (dirX * distance);
        int bestZ = epicenter.getZ() + (int) (dirZ * distance);

        return findFlatGroundNear(level, bestX, bestZ, width, depth, 16);
    }

    /**
     * 模式 3：环形防卫圈定位 (radial_ring)
     * 以质心为圆心在半径 R 的圆周上散布（用于布设据点环形卫戍塔或拒马防御线）。
     */
    public static BlockPos resolveRadialRing(ActionContext ctx, BlockPos center, int width, int depth) {
        ServerLevel level = ctx.level();
        double radius = ctx.getDouble("positioning.radius", 32.0);
        double angleRad = RANDOM.nextDouble() * 2.0 * Math.PI;

        int targetX = center.getX() + (int) (Math.cos(angleRad) * radius);
        int targetZ = center.getZ() + (int) (Math.sin(angleRad) * radius);

        return findFlatGroundNear(level, targetX, targetZ, width, depth, 12);
    }

    /**
     * 模式 4：目标贴靠定位 (near_probe)
     * 在指定目标点外围一定偏移距离内寻找地表平整落点。
     */
    public static BlockPos resolveNearProbe(ActionContext ctx, BlockPos target, int width, int depth) {
        ServerLevel level = ctx.level();
        double offsetMin = ctx.getDouble("positioning.offset_min", 8.0);
        double offsetMax = ctx.getDouble("positioning.offset_max", 16.0);
        double dist = offsetMin + RANDOM.nextDouble() * (offsetMax - offsetMin);
        double angle = RANDOM.nextDouble() * 2.0 * Math.PI;

        int targetX = target.getX() + (int) (Math.cos(angle) * dist);
        int targetZ = target.getZ() + (int) (Math.sin(angle) * dist);

        return findFlatGroundNear(level, targetX, targetZ, width, depth, 10);
    }

    private static double findPlaceholderCoord(ActionContext ctx, String suffix, double fallback) {
        if (ctx.placeholders() != null) {
            for (var entry : ctx.placeholders().entrySet()) {
                if (entry.getKey().endsWith(suffix)) {
                    try {
                        return Double.parseDouble(entry.getValue());
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return fallback;
    }

    /**
     * 智能寻找平整地基：在中心点附近搜索高差 <= 2 的平整区域
     */
    private static BlockPos findFlatGroundNear(ServerLevel level, int centerX, int centerZ, int width, int depth, int searchRange) {
        BlockPos bestPos = null;
        int minVariance = Integer.MAX_VALUE;

        int halfW = Math.max(1, width / 2);
        int halfD = Math.max(1, depth / 2);

        // 尝试 8 次局部采样
        for (int i = 0; i < 8; i++) {
            int testX = centerX + (i == 0 ? 0 : RANDOM.nextInt(searchRange * 2 + 1) - searchRange);
            int testZ = centerZ + (i == 0 ? 0 : RANDOM.nextInt(searchRange * 2 + 1) - searchRange);

            if (!isAreaLoaded(level, testX - halfW, testZ - halfD, testX + halfW, testZ + halfD)) {
                continue;
            }

            int yCenter = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, testX, testZ);
            int yMin = yCenter;
            int yMax = yCenter;

            // 采样 4 个角的高度差
            int y1 = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, testX - halfW, testZ - halfD);
            int y2 = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, testX + halfW, testZ - halfD);
            int y3 = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, testX - halfW, testZ + halfD);
            int y4 = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, testX + halfW, testZ + halfD);

            yMin = Math.min(yMin, Math.min(Math.min(y1, y2), Math.min(y3, y4)));
            yMax = Math.max(yMax, Math.max(Math.max(y1, y2), Math.max(y3, y4)));

            int variance = yMax - yMin;
            if (variance <= 2) {
                return new BlockPos(testX, yCenter, testZ);
            }

            if (variance < minVariance) {
                minVariance = variance;
                bestPos = new BlockPos(testX, yCenter, testZ);
            }
        }

        if (bestPos != null) {
            return bestPos;
        }

        if (isAreaLoaded(level, centerX - halfW, centerZ - halfD, centerX + halfW, centerZ + halfD)) {
            return new BlockPos(centerX, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, centerX, centerZ), centerZ);
        }

        return null;
    }
}
