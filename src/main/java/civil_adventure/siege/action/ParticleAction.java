package civil_adventure.siege.action;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * 视觉粒子动作：在指定位置生成球形、环形或光柱形态的粒子特效。
 */
public class ParticleAction implements SiegeAction {

    public static final String TYPE = "particle";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String particleIdStr = ctx.getString("particle", null);
        if (particleIdStr == null || particleIdStr.isBlank()) return;

        ParticleType<?> pType = BuiltInRegistries.PARTICLE_TYPE.get(new ResourceLocation(particleIdStr));
        if (!(pType instanceof ParticleOptions particleOptions)) return;

        ServerLevel level = ctx.level();
        double x = ctx.getDouble("x", ctx.epicenter().getX());
        double y = ctx.getDouble("y", ctx.epicenter().getY());
        double z = ctx.getDouble("z", ctx.epicenter().getZ());
        int count = ctx.getInt("count", 20);
        double speed = ctx.getDouble("speed", 0.1);

        String shape = ctx.getString("shape", "sphere");
        double radius = ctx.getDouble("radius", 4.0);

        if ("ring".equalsIgnoreCase(shape)) {
            for (int i = 0; i < count; i++) {
                double angle = (2.0 * Math.PI * i) / count;
                double px = x + Math.cos(angle) * radius;
                double pz = z + Math.sin(angle) * radius;
                level.sendParticles(particleOptions, px, y + 0.2, pz, 1, 0, 0, 0, speed);
            }
        } else {
            level.sendParticles(particleOptions, x, y, z, count, radius, radius, radius, speed);
        }
    }
}
