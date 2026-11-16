package civil_adventure.faction.event;

import civil_adventure.CivilAdventureMod;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.network.AdventureNotificationPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 地缘易帜广播与优势态标语过渡处理器：
 * 监听 FactionDominanceChangeEvent，在战区权力易手、新霸权确立或据点瓦解时，
 * 为附近的玩家触发顶部轻量级精致 HUD 横幅（参照 Civillis 风格）、环境音效与聊天栏通告。
 * 不再使用遮挡准星的全屏大标题，保持视野通透与极简高级感。
 */
public class DominanceBroadcastHandler {

    // 防抖缓存：按 chunk key 记录上次广播 tick，避免高频临界波动导致标题刷屏
    private static final Map<Long, Long> RECENT_BROADCASTS = new ConcurrentHashMap<>();

    public static void onDominanceChange(FactionDominanceChangeEvent event) {
        ServerLevel level = event.getServerLevel();
        if (level == null || level.isClientSide()) return;

        byte oldIdx = event.getOldFactionIndex();
        byte newIdx = event.getNewFactionIndex();
        if (oldIdx == newIdx) return;

        ChunkPos chunkPos = event.getChunkPos();
        long chunkKey = chunkPos.toLong();
        long currentTick = level.getGameTime();

        // 定期清理防抖缓存
        if (RECENT_BROADCASTS.size() > 200) {
            RECENT_BROADCASTS.entrySet().removeIf(e -> currentTick - e.getValue() > 600L);
        }

        Long lastTick = RECENT_BROADCASTS.get(chunkKey);
        if (lastTick != null && (currentTick - lastTick) < 100L) {
            return; // 5 秒防抖冷却
        }
        RECENT_BROADCASTS.put(chunkKey, currentTick);

        BlockPos center = chunkPos.getMiddleBlockPosition(64);
        FactionDefinition oldFac = event.getOldFaction();
        FactionDefinition newFac = event.getNewFaction();

        String hudTitle;
        String hudSubtitle;
        int hudColorRgb;
        String soundId;
        String chatMsg;

        if (newIdx == -1) {
            // 瓦解归于荒野
            hudTitle = "势力瓦解 · 重归荒野";
            hudSubtitle = "该区域的所有势力已被彻底肃清";
            hudColorRgb = 0x9E9E9E;
            soundId = "minecraft:block.beacon.deactivate";
            String oldName = oldFac != null ? oldFac.getDisplayName() : "敌对势力";
            chatMsg = "§7[地缘动态] 势力瓦解：位于 (" + center.getX() + ", " + center.getZ() + ") 的【" + oldName + "】已被彻底清除，区域重归荒野。";
        } else if (oldIdx == -1) {
            // 荒野首次确立势力统治
            String newName = newFac != null ? newFac.getDisplayName() : "新生势力";
            hudTitle = "势力确立 · " + newName;
            hudSubtitle = (newFac != null) ? stripFormatting(newFac.dominanceSlogan()) : ("【" + newName + "】已在此区域确立优势统治");
            hudColorRgb = (newFac != null) ? newFac.colorRgb() : 0xFFAA00;
            soundId = (newFac != null) ? newFac.dominanceSound() : "minecraft:event.raid.horn";
            chatMsg = "§6[地缘动态] 势力崛起：【" + newName + "】已在周边区域确立了优势控制。";
        } else {
            // 战区易主 (Conquest)
            String oldName = oldFac != null ? oldFac.getDisplayName() : "旧势力";
            String newName = newFac != null ? newFac.getDisplayName() : "接管势力";
            hudTitle = "地缘更迭 · " + newName;
            hudSubtitle = (newFac != null) ? stripFormatting(newFac.dominanceSlogan()) : ("势力更迭：该区域已落入【" + newName + "】控制之下");
            hudColorRgb = (newFac != null) ? newFac.colorRgb() : 0xE53935;
            soundId = (newFac != null) ? newFac.dominanceSound() : "minecraft:event.raid.horn";
            chatMsg = "§c[地缘动态] 该地区已易主：【" + oldName + "】失守，现已由【" + newName + "】接管并处于优势控制态。";
        }

        // 向战区附近（512 格半径内）的全部玩家广播
        double broadcastRangeSqr = 512.0 * 512.0;
        Component chatComp = Component.literal(chatMsg);
        Component sloganChatComp = Component.literal("  §7↳ " + hudSubtitle);

        AdventureNotificationPayload payload = new AdventureNotificationPayload(hudTitle, hudSubtitle, hudColorRgb, 95);

        for (ServerPlayer player : level.players()) {
            if (player.blockPosition().distSqr(center) <= broadcastRangeSqr) {
                // 1. 发送顶部轻量级 HUD 通知（替代遮挡视线的全屏大标题）
                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);

                // 2. 发送环境氛围音效
                try {
                    SoundEvent soundEvent = BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation(soundId));
                    if (soundEvent != null) {
                        player.playNotifySound(soundEvent, SoundSource.AMBIENT, 1.4f, 0.95f);
                    }
                } catch (Exception ignored) {}

                // 3. 聊天栏发送地缘动态通报与优势态标语
                player.sendSystemMessage(chatComp);
                player.sendSystemMessage(sloganChatComp);
            }
        }
    }

    private static String stripFormatting(String input) {
        if (input == null) return "";
        return input.replaceAll("§[0-9a-fk-or]", "");
    }
}
