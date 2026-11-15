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
 * 为附近的玩家播放气势磅礴的全屏标题、优势态标语副标题、战鼓/号角音效与聊天栏通告。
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
            title = "§7【地缘瓦解 · 重归荒野】";
            slogan = "§8“王旗倾颓，曾经的要塞已化作残垣与荒烟。”";
            soundId = "minecraft:block.beacon.deactivate";
            String oldName = oldFac != null ? oldFac.getDisplayName() : "敌对势力";
            chatMsg = "§7[地缘风云] 位于 (" + center.getX() + ", " + center.getZ() + ") 的【" + oldName + "】势力已被彻底肃清，战区重归无主荒野。";
        } else if (oldIdx == -1) {
            // 荒野首次崛起
            String newName = newFac != null ? newFac.getDisplayName() : "新生势力";
            if (newFac != null && newFac.isCivilization()) {
                title = "§b【文明奠基 · 开辟聚落】";
                slogan = "§f“第一簇篝火在此点燃，文明的开拓者在此确立秩序。”";
                soundId = "minecraft:ui.toast.challenge_complete";
            } else if (newFac != null && newFac.isAdventure()) {
                title = "§4【势力崛起 · 铁血要塞】";
                slogan = "§6“掠夺者的哨塔在此扎根，荒野的宁静已被彻底撕裂！”";
                soundId = "minecraft:event.raid.horn";
            } else if (newFac != null && (newFac.id().getPath().contains("fungal") || newFac.id().getPath().contains("spore"))) {
                title = "§5【恶性增殖 · 孢子滋生】";
                slogan = "§d“深暗之中菌丝疯长，生化母巢在此生根发芽……”";
                soundId = "minecraft:entity.warden.emerge";
            } else {
                title = (newFac != null) ? newFac.dominanceTitle() : "§6【地缘易帜 · 势力崛起】";
                slogan = (newFac != null) ? newFac.dominanceSlogan() : "§e新的霸权已在这片大地确立统治。";
                soundId = (newFac != null) ? newFac.dominanceSound() : "minecraft:event.raid.horn";
            }
            chatMsg = "§6[地缘风云] 霸权崛起！【" + newName + "】已在周边区域确立了新的统治！";
        } else {
            // 真正的政权易手 / 阵营夺舍 (Conquest)
            String oldName = oldFac != null ? oldFac.getDisplayName() : "旧势力";
            String newName = newFac != null ? newFac.getDisplayName() : "接管势力";

            if (newFac != null && newFac.isAdventure()) {
                title = "§4【战区易主 · 铁血征服】";
                slogan = "§6“掠夺者的战角撕裂长空……旧日防线沦为劫掠要塞！”";
                soundId = "minecraft:event.raid.horn";
            } else if (newFac != null && (newFac.id().getPath().contains("fungal") || newFac.id().getPath().contains("spore"))) {
                title = "§5【战区易主 · 猩红同化】";
                slogan = "§d“母巢孢子已渗透全境……残存生灵在菌丝脉动中彻底沦陷！”";
                soundId = "minecraft:entity.warden.emerge";
            } else if (newFac != null && newFac.isCivilization()) {
                title = "§b【战区易主 · 文明光复】";
                slogan = "§f“烽燧重燃！人类与开拓者的意志重新夺回这片土地！”";
                soundId = "minecraft:ui.toast.challenge_complete";
            } else {
                title = (newFac != null) ? newFac.dominanceTitle() : "§4【地缘易帜 · 政权更迭】";
                slogan = (newFac != null) ? newFac.dominanceSlogan() : "§c权力更迭！旧秩序已随前线崩溃而消亡！";
                soundId = (newFac != null) ? newFac.dominanceSound() : "minecraft:event.raid.horn";
            }
            chatMsg = "§c[地缘风云] §e战区易主！【" + oldName + "】防线溃散退出统治，【" + newName + "】趁势接管并确立了绝对优势态！";
        }

        // 向战区附近（512 格半径内）的全部玩家广播
        double broadcastRangeSqr = 512.0 * 512.0;
        Component titleComp = Component.literal(title);
        Component sloganComp = Component.literal(slogan);
        Component chatComp = Component.literal(chatMsg);
        Component sloganChatComp = Component.literal("  §8↳ §o" + slogan);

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

                // 3. 聊天栏发送艺术化更替通告与优势态标语
                player.sendSystemMessage(chatComp);
                player.sendSystemMessage(sloganChatComp);
            }
        }
    }
}
