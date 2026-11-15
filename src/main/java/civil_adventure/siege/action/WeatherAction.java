package civil_adventure.siege.action;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * 天候异变与召雷动作：切换雷暴天气或在指定前线降下落雷。
 */
public class WeatherAction implements SiegeAction {

    public static final String TYPE = "weather";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        ServerLevel level = ctx.level();
        String weather = ctx.getString("weather", "thunder");
        int durationTicks = ctx.getInt("duration_ticks", 2400);

        if ("thunder".equalsIgnoreCase(weather)) {
            level.setWeatherParameters(0, durationTicks, true, true);
        } else if ("rain".equalsIgnoreCase(weather)) {
            level.setWeatherParameters(0, durationTicks, true, false);
        }

        boolean strikeLightning = ctx.getBoolean("lightning", false);
        if (strikeLightning) {
            double x = ctx.getDouble("x", ctx.epicenter().getX());
            double z = ctx.getDouble("z", ctx.epicenter().getZ());
            BlockPos targetPos = new BlockPos((int) Math.round(x), 64, (int) Math.round(z));
            if (level.isLoaded(targetPos)) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, targetPos.getX(), targetPos.getZ());
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
                if (bolt != null) {
                    bolt.moveTo(x, y, z);
                    level.addFreshEntity(bolt);
                }
            }
        }
    }
}
