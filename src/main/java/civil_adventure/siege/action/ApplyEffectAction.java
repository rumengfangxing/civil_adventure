package civil_adventure.siege.action;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.phys.AABB;

/**
 * 战术状态光环动作：向领地内或半径内的玩家或友军施加药水效果。
 */
public class ApplyEffectAction implements SiegeAction {

    public static final String TYPE = "apply_effect";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String effectIdStr = ctx.getString("effect", null);
        if (effectIdStr == null || effectIdStr.isBlank()) return;

        MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(new ResourceLocation(effectIdStr));
        if (effect == null) return;

        int duration = ctx.getInt("duration", 200);
        int amplifier = ctx.getInt("amplifier", 0);
        double radius = ctx.getDouble("radius", 48.0);
        String target = ctx.getString("target", "players");

        MobEffectInstance inst = new MobEffectInstance(effect, duration, amplifier, false, true);

        if ("players".equalsIgnoreCase(target)) {
            for (ServerPlayer player : ctx.level().players()) {
                if (player.isCreative() || player.isSpectator()) continue;
                if (player.blockPosition().distSqr(ctx.epicenter()) <= radius * radius) {
                    player.addEffect(new MobEffectInstance(inst));
                }
            }
        } else {
            AABB box = new AABB(ctx.epicenter()).inflate(radius);
            for (net.minecraft.world.entity.LivingEntity living : ctx.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box)) {
                if (!(living instanceof net.minecraft.world.entity.player.Player)) {
                    living.addEffect(new MobEffectInstance(inst));
                }
            }
        }
    }
}
