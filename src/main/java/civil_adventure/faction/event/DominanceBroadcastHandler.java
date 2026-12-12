package civil_adventure.faction.event;

import civil_adventure.CivilAdventureMod;
import civil_adventure.config.AdventureConfig;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.network.AdventureNotificationPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 地缘易帜广播处理器：
 * 监听 FactionDominanceChangeEvent，仅在战区发生实际势力更替时向附近玩家推送轻量级顶部 HUD 横幅。
 * [修复 DOM-01] 按维度隔离区块防抖缓存，补齐关服/退服清理与时间回退保护，避免单人切档后 HUD 长时间失效。
 */
public class DominanceBroadcastHandler {

    // 按维度分桶的区块防抖缓存
    private static final Map<ResourceLocation, Map<Long, Long>> RECENT_BROADCASTS = new ConcurrentHashMap<>();
    // 按玩家防抖缓存（避免多区块同时加载/易主时重复推送 HUD）
    private static final Map<UUID, Long> PLAYER_HUD_COOLDOWN = new ConcurrentHashMap<>();

    private static final long CHUNK_COOLDOWN_TICKS = 100L;  // 5 秒
    private static final long PLAYER_COOLDOWN_TICKS = 200L; // 10 秒
    private static final int LOGIN_GRACE_TICKS = 100;       // 进服前 5 秒静默，避免刚进游戏加载区块弹窗

    public static void clearAll() {
        RECENT_BROADCASTS.clear();
        PLAYER_HUD_COOLDOWN.clear();
    }

    public static void onPlayerLogout(UUID playerId) {
        if (playerId != null) {
            PLAYER_HUD_COOLDOWN.remove(playerId);
        }
    }

    public static void onDominanceChange(FactionDominanceChangeEvent event) {
        if (!AdventureConfig.ADVENTURE_HUD_ENABLED.get()) return;

        ServerLevel level = event.getServerLevel();
        if (level == null || level.isClientSide()) return;

        byte oldIdx = event.getOldFactionIndex();
        byte newIdx = event.getNewFactionIndex();
        if (oldIdx == newIdx) return;

        ResourceLocation dim = level.dimension().location();
        ChunkPos chunkPos = event.getChunkPos();
        long chunkKey = chunkPos.toLong();
        long currentTick = level.getGameTime();

        Map<Long, Long> dimMap = RECENT_BROADCASTS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
        if (dimMap.size() > 200) {
            dimMap.entrySet().removeIf(e -> currentTick < e.getValue() || (currentTick - e.getValue()) > 600L);
        }

        Long lastTick = dimMap.get(chunkKey);
        if (lastTick != null && currentTick >= lastTick && (currentTick - lastTick) < CHUNK_COOLDOWN_TICKS) {
            return;
        }
        dimMap.put(chunkKey, currentTick);

        BlockPos center = chunkPos.getMiddleBlockPosition(64);
        FactionDefinition newFac = event.getNewFaction();

        String hudTitle;
        String hudSubtitle;
        int hudColorRgb;

        if (newIdx == -1) {
            hudTitle = Component.translatable("civil_adventure.hud.dominance.collapsed.title").getString();
            hudSubtitle = Component.translatable("civil_adventure.hud.dominance.collapsed.subtitle").getString();
            hudColorRgb = 0x9E9E9E;
        } else if (oldIdx == -1) {
            String newName = newFac != null ? newFac.getDisplayName() : Component.translatable("civil_adventure.map.unknown_danger").getString();
            hudTitle = Component.translatable("civil_adventure.hud.dominance.established.title", newName).getString();
            hudSubtitle = (newFac != null && newFac.dominanceSlogan() != null && !newFac.dominanceSlogan().isEmpty())
                    ? stripFormatting(newFac.dominanceSlogan())
                    : Component.translatable("civil_adventure.hud.dominance.established.subtitle", newName).getString();
            hudColorRgb = (newFac != null) ? newFac.colorRgb() : 0xFFAA00;
        } else {
            String newName = newFac != null ? newFac.getDisplayName() : Component.translatable("civil_adventure.map.unknown_danger").getString();
            hudTitle = Component.translatable("civil_adventure.hud.dominance.shifted.title", newName).getString();
            hudSubtitle = (newFac != null && newFac.dominanceSlogan() != null && !newFac.dominanceSlogan().isEmpty())
                    ? stripFormatting(newFac.dominanceSlogan())
                    : Component.translatable("civil_adventure.hud.dominance.shifted.subtitle", newName).getString();
            hudColorRgb = (newFac != null) ? newFac.colorRgb() : 0xE53935;
        }

        double broadcastRangeSqr = 512.0 * 512.0;
        AdventureNotificationPayload payload = new AdventureNotificationPayload(hudTitle, hudSubtitle, hudColorRgb, 95);

        for (ServerPlayer player : level.players()) {
            // 进服前 5 秒静默，避免刚进游戏加载区块时刷出提示
            if (player.tickCount < LOGIN_GRACE_TICKS) continue;
            if (player.blockPosition().distSqr(center) > broadcastRangeSqr) continue;

            Long lastPlayerHud = PLAYER_HUD_COOLDOWN.get(player.getUUID());
            if (lastPlayerHud != null && currentTick >= lastPlayerHud && (currentTick - lastPlayerHud) < PLAYER_COOLDOWN_TICKS) {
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
