package civil_adventure.siege.probe;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * 玩家威胁探针：感知领地或半径内的玩家总数、最近玩家坐标、飞行状态与生命值。
 */
public class PlayerThreatProbe implements SpatialProbe {

    public static final String TYPE = "player_threat_probe";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public ProbeResult execute(String probeId, ProbeContext context) {
        ProbeResult result = new ProbeResult(probeId);
        BlockPos center = context.epicenter();
        double radiusBlocks = context.getDouble("radius_blocks", 64.0);
        double maxDistSq = radiusBlocks * radiusBlocks;

        List<ServerPlayer> players = context.level().players();
        int count = 0;
        ServerPlayer nearest = null;
        double nearestDistSq = Double.MAX_VALUE;
        boolean hasAirborne = false;
        float lowestHealth = Float.MAX_VALUE;

        for (ServerPlayer player : players) {
            if (player.isSpectator() || !player.isAlive()) continue;

            double distSq = player.blockPosition().distSqr(center);
            if (distSq <= maxDistSq) {
                count++;
                if (distSq < nearestDistSq) {
                    nearestDistSq = distSq;
                    nearest = player;
                }
                if (player.isFallFlying() || player.getAbilities().flying) {
                    hasAirborne = true;
                }
                if (player.getHealth() < lowestHealth) {
                    lowestHealth = player.getHealth();
                }
            }
        }

        result.put("player_count", count);
        result.put("has_airborne_player", hasAirborne);
        result.put("lowest_health", count > 0 ? lowestHealth : 20.0f);

        if (nearest != null) {
            result.put("nearest_player", nearest.getGameProfile().getName());
            result.put("nearest_player_x", nearest.getBlockX());
            result.put("nearest_player_y", nearest.getBlockY());
            result.put("nearest_player_z", nearest.getBlockZ());
            result.put("nearest_player_dist", Math.sqrt(nearestDistSq));
        } else {
            result.put("nearest_player", "none");
            result.put("nearest_player_x", center.getX());
            result.put("nearest_player_y", center.getY());
            result.put("nearest_player_z", center.getZ());
            result.put("nearest_player_dist", 99999.0);
        }

        return result;
    }
}
