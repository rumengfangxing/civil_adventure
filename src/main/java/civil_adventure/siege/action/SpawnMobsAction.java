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

        BlockPos center = resolveSpawnCenter(ctx);
        int radius = ctx.getInt("radius", 8);
        boolean autoAggro = ctx.getBoolean("auto_aggro", true);

        for (JsonElement element : entityList) {
            if (!element.isJsonObject()) continue;
            JsonObject obj = element.getAsJsonObject();
            String entityIdStr = obj.has("entity") ? obj.get("entity").getAsString() : "";
            int count = parseCount(obj.has("count") ? obj.get("count").getAsString() : "1", level);

            Optional<EntityType<?>> typeOpt = BuiltInRegistries.ENTITY_TYPE.getOptional(new ResourceLocation(entityIdStr));
            if (typeOpt.isEmpty()) continue;
            EntityType<?> type = typeOpt.get();

            for (int i = 0; i < count; i++) {
                int ox = center.getX() + (level.random.nextInt(radius * 2 + 1) - radius);
                int oz = center.getZ() + (level.random.nextInt(radius * 2 + 1) - radius);
                int oy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ox, oz);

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

    private BlockPos resolveSpawnCenter(ActionContext ctx) {
        String loc = ctx.getString("location", "epicenter");
        if ("near_suppressor".equalsIgnoreCase(loc) || "at_coords".equalsIgnoreCase(loc)) {
            double x = ctx.getDouble("x", ctx.epicenter().getX());
            double y = ctx.getDouble("y", ctx.epicenter().getY());
            double z = ctx.getDouble("z", ctx.epicenter().getZ());
            return new BlockPos((int) x, (int) y, (int) z);
        }
        return ctx.epicenter();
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
