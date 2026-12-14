package civil_adventure.siege.action;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Optional;

/**
 * 突击生物召唤动作：支持多种位置模式（近压制器、质心、外围包围）、智能贴地与自动拉仇恨。
 * 修复 C-03 & C-04：
 * 1. 增加 level.isLoaded 检查，防止在未加载区块生成实体卡死服务端；
 * 2. 支持 "perimeter" 外围环形突击；
 * 3. 增强 "near_suppressor" / "at_coords" 坐标占位符解析与回退。
 */
public class SpawnMobsAction implements SiegeAction {

    public static final String TYPE = "spawn_mobs";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        if (!ctx.config().has("entities")) return;

        ServerLevel level = ctx.level();
        JsonArray entityList = ctx.config().getAsJsonArray("entities");

        String loc = ctx.getString("location", "epicenter");
        BlockPos center = resolveSpawnCenter(ctx, loc);
        if (!level.isLoaded(center)) return;

        int radius = ctx.getInt("radius", 8);
        boolean autoAggro = ctx.getBoolean("auto_aggro", true);

        for (JsonElement element : entityList) {
            if (!element.isJsonObject()) continue;
            JsonObject obj = element.getAsJsonObject();
            String entityIdStr = obj.has("entity") ? ctx.resolveString(obj.get("entity").getAsString()) : "";
            int count = parseCount(obj.has("count") ? ctx.resolveString(obj.get("count").getAsString()) : "1", level);

            Optional<EntityType<?>> typeOpt = BuiltInRegistries.ENTITY_TYPE.getOptional(new ResourceLocation(entityIdStr));
            if (typeOpt.isEmpty()) continue;
            EntityType<?> type = typeOpt.get();

            for (int i = 0; i < count; i++) {
                int ox, oz;
                if ("perimeter".equalsIgnoreCase(loc)) {
                    double angle = level.random.nextDouble() * Math.PI * 2.0;
                    double ringDist = Math.max(16.0, ctx.radiusBlocks() * 0.75) + (level.random.nextDouble() - 0.5) * radius;
                    ox = center.getX() + (int) Math.round(Math.cos(angle) * ringDist);
                    oz = center.getZ() + (int) Math.round(Math.sin(angle) * ringDist);
                } else {
                    ox = center.getX() + (level.random.nextInt(radius * 2 + 1) - radius);
                    oz = center.getZ() + (level.random.nextInt(radius * 2 + 1) - radius);
                }

                if (!level.isLoaded(new BlockPos(ox, center.getY(), oz))) continue;

                int oy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ox, oz);
                BlockPos spawnPos = new BlockPos(ox, oy, oz);
                if (!level.isLoaded(spawnPos)) continue;

                Entity entity = type.create(level);
                if (entity != null) {
                    entity.moveTo(ox + 0.5, oy, oz + 0.5, level.random.nextFloat() * 360.0f, 0.0f);
                    entity.addTag("civil_adventure:siege_mob");

                    if (autoAggro && entity instanceof Mob mob) {
                        ServerPlayer nearest = (ServerPlayer) level.getNearestPlayer(mob, 64.0);
                        if (nearest != null && !nearest.isCreative() && !nearest.isSpectator()) {
                            mob.setTarget(nearest);
                        }
                    }
                    level.addFreshEntity(entity);
                }
            }
        }
    }

    private BlockPos resolveSpawnCenter(ActionContext ctx, String loc) {
        if ("near_suppressor".equalsIgnoreCase(loc) || "at_coords".equalsIgnoreCase(loc) || "custom".equalsIgnoreCase(loc)) {
            double fallbackX = findPlaceholderCoord(ctx, "nearest_suppressor_x", ctx.epicenter().getX());
            double fallbackY = findPlaceholderCoord(ctx, "nearest_suppressor_y", ctx.epicenter().getY());
            double fallbackZ = findPlaceholderCoord(ctx, "nearest_suppressor_z", ctx.epicenter().getZ());

            double x = ctx.getDouble("x", fallbackX);
            double y = ctx.getDouble("y", fallbackY);
            double z = ctx.getDouble("z", fallbackZ);
            return new BlockPos((int) Math.round(x), (int) Math.round(y), (int) Math.round(z));
        }
        return ctx.epicenter();
    }

    private double findPlaceholderCoord(ActionContext ctx, String suffix, double fallback) {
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

    private int parseCount(String countStr, ServerLevel level) {
        try {
            if (countStr.contains("..")) {
                String[] parts = countStr.split("\\.\\.");
                int min = Integer.parseInt(parts[0].trim());
                int max = Integer.parseInt(parts[1].trim());
                return min + level.random.nextInt(Math.max(1, max - min + 1));
            }
            return Integer.parseInt(countStr.trim());
        } catch (Exception e) {
            return 1;
        }
    }
}
