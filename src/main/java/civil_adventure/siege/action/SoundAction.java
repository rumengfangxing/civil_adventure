package civil_adventure.siege.action;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * 音效播放动作：支持在质心、压制器坐标或所有领地内玩家耳旁播放指定音效。
 */
public class SoundAction implements SiegeAction {

    public static final String TYPE = "sound";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String soundIdStr = ctx.getString("sound", null);
        if (soundIdStr == null || soundIdStr.isBlank()) return;

        SoundEvent sound = BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation(soundIdStr));
        if (sound == null) return;

        float volume = (float) ctx.getDouble("volume", 1.0);
        float pitch = (float) ctx.getDouble("pitch", 1.0);
        String target = ctx.getString("target", "all_players");

        switch (target.toLowerCase()) {
            case "all_players" -> {
                for (ServerPlayer player : ctx.level().players()) {
                    if (ctx.cluster() == null || ctx.cluster().containsBlock(player.blockPosition())) {
                        player.playNotifySound(sound, SoundSource.HOSTILE, volume, pitch);
                    }
                }
            }
            case "suppressor" -> {
                double sx = ctx.getDouble("target_x", ctx.epicenter().getX());
                double sy = ctx.getDouble("target_y", ctx.epicenter().getY());
                double sz = ctx.getDouble("target_z", ctx.epicenter().getZ());
                ctx.level().playSound(null, sx, sy, sz, sound, SoundSource.HOSTILE, volume, pitch);
            }
            default -> {
                BlockPos ep = ctx.epicenter();
                ctx.level().playSound(null, ep.getX(), ep.getY(), ep.getZ(), sound, SoundSource.HOSTILE, volume, pitch);
            }
        }
    }
}
