package civil_adventure.entity;

import civil_adventure.CivilAdventureMod;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 远方旅客生成调度器：
 * 周期性扫描已完成收编自立的市政与联邦，根据声望等级动态调度旅客来访频次与上限。
 */
public final class TravelerSpawner {

    private static final Map<UUID, Long> LAST_SPAWN_TICK = new HashMap<>();

    private TravelerSpawner() {}

    public static void clear() {
        LAST_SPAWN_TICK.clear();
    }

    public static void tick(MinecraftServer server) {
        long currentTick = server.overworld().getGameTime();
        if (currentTick % 600 != 0) return; // 每 30 秒执行一次调度检测

        for (ServerLevel level : server.getAllLevels()) {
            FederationStorage storage = FederationStorage.get(level);

            for (TownHallRecord town : storage.getAllTowns()) {
                if (!town.isIncorporated()) continue;
                if (!town.getDimension().equals(level.dimension())) continue;

                BlockPos townPos = town.getPos();
                if (!level.isLoaded(townPos)) continue;

                // 检查当前城镇境内的旅客存量
                AABB scanBox = new AABB(townPos).inflate(48, 16, 48);
                List<TravelerEntity> nearby = level.getEntitiesOfClass(TravelerEntity.class, scanBox);

                int maxTravelers = 1;
                if (town.getReputation() >= 300) {
                    maxTravelers = 3;
                } else if (town.getReputation() >= 100) {
                    maxTravelers = 2;
                }

                if (nearby.size() >= maxTravelers) continue;

                // 声望飞轮：声望越高，来访周期越短 (从 20 分钟缩减至 5 分钟)
                long cooldown = Math.max(6000L, 24000L - (town.getReputation() * 25L));
                long last = LAST_SPAWN_TICK.getOrDefault(town.getId(), 0L);
                if (currentTick - last < cooldown) continue;

                // 寻找安全的生成地面
                BlockPos spawnPos = findSafeSpawnPos(level, townPos);
                if (spawnPos != null) {
                    TravelerEntity traveler = new TravelerEntity(CivilAdventureMod.TRAVELER_ENTITY.get(), level);
                    traveler.initTown(town);
                    traveler.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, level.random.nextFloat() * 360F, 0F);

                    if (level.addFreshEntity(traveler)) {
                        LAST_SPAWN_TICK.put(town.getId(), currentTick);

                        // 向周边 48 格范围内的领地玩家通报
                        Component msg = Component.literal("§e[市政总署] 来自远方的旅客 【" + traveler.getDisplayName().getString() + "】 抵达了本城镇！");
                        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, scanBox)) {
                            player.sendSystemMessage(msg);
                        }
                    }
                }
            }
        }
    }

    private static BlockPos findSafeSpawnPos(ServerLevel level, BlockPos center) {
        Random rand = new Random();
        for (int i = 0; i < 10; i++) {
            int dx = rand.nextInt(17) - 8;
            int dz = rand.nextInt(17) - 8;
            if (dx * dx + dz * dz < 16) continue; // 距离方碑至少 4 格

            BlockPos target = center.offset(dx, 0, dz);
            BlockPos surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target);

            if (level.getBlockState(surface.below()).isSolid() && level.getBlockState(surface).isAir()) {
                return surface;
            }
        }
        return null;
    }
}
