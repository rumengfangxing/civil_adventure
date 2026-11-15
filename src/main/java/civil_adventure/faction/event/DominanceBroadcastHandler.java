package civil_adventure.faction.event;

import civil_adventure.faction.FactionDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 地缘易帜广播与优势态标语过渡处理器：
 * 监听 FactionDominanceChangeEvent，在战区权力易手、新霸权确立或据点瓦解时，
 * 为附近的玩家播放气势磅礴的全屏标题、优势态标语副标题、环境音效与聊天栏通告。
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

        String title;
        String slogan;
        String soundId;
        String chatMsg;

        if (newIdx == -1) {
            // 瓦解归于荒野
            title = "§7【该地区已重归荒野】";
            slogan = "§8该区域的所有势力均已被肃清瓦解";
            soundId = "minecraft:block.beacon.deactivate";
            String oldName = oldFac != null ? oldFac.getDisplayName() : "敌对势力";
            chatMsg = "§7[地缘动态] 势力瓦解：位于 (" + center.getX() + ", " + center.getZ() + ") 的【" + oldName + "】已被彻底清除，区域重归荒野。";
        } else if (oldIdx == -1) {
            // 荒野首次确立势力统治
            String newName = newFac != null ? newFac.getDisplayName() : "新生势力";
            title = "§6【该地区已确立势力统治】";
            slogan = (newFac != null) ? newFac.dominanceSlogan() : ("§e【" + newName + "】已在此区域确立统治");
            soundId = (newFac != null) ? newFac.dominanceSound() : "minecraft:event.raid.horn";
            chatMsg = "§6[地缘动态] 势力崛起：【" + newName + "】已在周边区域确立了优势控制。";
        } else {
            // 战区易主 (Conquest)
            String oldName = oldFac != null ? oldFac.getDisplayName() : "旧势力";
            String newName = newFac != null ? newFac.getDisplayName() : "接管势力";

            title = (newFac != null) ? newFac.dominanceTitle() : "§c【该地区已易主】";
            slogan = (newFac != null) ? newFac.dominanceSlogan() : ("§e势力更迭：该区域已落入【" + newName + "】控制之下");
            soundId = (newFac != null) ? newFac.dominanceSound() : "minecraft:event.raid.horn";
            chatMsg = "§c[地缘动态] 该地区已易主：【" + oldName + "】失守，现已由【" + newName + "】接管并处于优势控制态。";
        }

        // 向战区附近（512 格半径内）的全部玩家广播
        double broadcastRangeSqr = 512.0 * 512.0;
        Component titleComp = Component.literal(title);
        Component sloganComp = Component.literal(slogan);
        Component chatComp = Component.literal(chatMsg);
        Component sloganChatComp = Component.literal("  §7↳ " + slogan);

        for (ServerPlayer player : level.players()) {
            if (player.blockPosition().distSqr(center) <= broadcastRangeSqr) {
                // 1. 发送全屏大标题与副标题（淡入 15 ticks，停留 70 ticks，淡出 20 ticks）
                player.connection.send(new ClientboundSetTitlesAnimationPacket(15, 70, 20));
                player.connection.send(new ClientboundSetTitleTextPacket(titleComp));
                player.connection.send(new ClientboundSetSubtitleTextPacket(sloganComp));

                // 2. 发送震撼音效
                try {
                    SoundEvent soundEvent = BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation(soundId));
                    if (soundEvent != null) {
                        player.playNotifySound(soundEvent, SoundSource.AMBIENT, 1.6f, 0.9f);
                    }
                } catch (Exception ignored) {}

                // 3. 聊天栏发送地缘动态通报与优势态标语
                player.sendSystemMessage(chatComp);
                player.sendSystemMessage(sloganChatComp);
            }
        }
    }
}
