package civil_adventure.faction.event;

import civil_adventure.CivilAdventureMod;
import civil_adventure.config.AdventureConfig;
import civil_adventure.network.AdventureNotificationPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 领地与敌对城镇 HUD 通知处理器：
 * 遵循新规范：
 * 1. 普通冒险区的形成/更迭不再弹窗刷屏（仅保留 FactionDominanceChangeEvent 供内部与 KubeJS 监听）。
 * 2. 仅敌对城镇的确立与攻克坍塌向附近玩家推送 HUD 横幅通知与音效。
 */
public class DominanceBroadcastHandler {

    private static final Map<UUID, Long> PLAYER_HUD_COOLDOWN = new ConcurrentHashMap<>();
    private static final long PLAYER_COOLDOWN_TICKS = 60L; // 3 秒防连发
    private static final int LOGIN_GRACE_TICKS = 60;       // 进服前 3 秒静默

    public static void clearAll() {
        PLAYER_HUD_COOLDOWN.clear();
    }

    public static void onPlayerLogout(UUID playerId) {
        if (playerId != null) {
            PLAYER_HUD_COOLDOWN.remove(playerId);
        }
    }

    /**
     * 冒险区统治变更不再弹出 HUD 通知（降噪规范）。
     */
    public static void onDominanceChange(FactionDominanceChangeEvent event) {
        // 按核心架构规范：冒险区形成/变化不再弹提示，仅敌对城镇确立/坍塌弹提示。
    }

    /**
     * 向指定坐标半径内的玩家发送敌对城镇确立/坍塌 HUD 通知。
     */
    public static void sendTownNotification(ServerLevel level, BlockPos center, double radius,
                                            String title, String subtitle, int colorRgb,
                                            String sound, int durationTicks) {
        if (level == null || level.isClientSide() || !AdventureConfig.ADVENTURE_HUD_ENABLED.get()) return;
        double r2 = radius * radius;
        long currentTick = level.getGameTime();
        AdventureNotificationPayload payload = new AdventureNotificationPayload(
                stripFormatting(title),
                stripFormatting(subtitle),
                colorRgb,
                durationTicks > 0 ? durationTicks : 100,
                sound != null ? sound : ""
        );

        for (ServerPlayer player : level.players()) {
            if (player.tickCount < LOGIN_GRACE_TICKS) continue;
            if (center != null && player.blockPosition().distSqr(center) > r2) continue;

            Long lastHud = PLAYER_HUD_COOLDOWN.get(player.getUUID());
            if (lastHud != null && currentTick >= lastHud && (currentTick - lastHud) < PLAYER_COOLDOWN_TICKS) {
                continue;
            }
            PLAYER_HUD_COOLDOWN.put(player.getUUID(), currentTick);
            CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
        }
    }

    private static String stripFormatting(String input) {
        if (input == null) return "";
        return input.replaceAll("§[0-9a-fk-or]", "");
    }
}
