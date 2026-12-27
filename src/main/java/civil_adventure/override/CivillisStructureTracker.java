package civil_adventure.override;

import civil_adventure.CivilAdventureMod;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil.registry.ZonePolicyRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 派系冒险区结构追踪与肃清系统。
 * 遵循 2.0-FINAL 架构规范：
 * 1. 允许为每个派系独立分配结构 ID / 标签。
 * 2. 属于某派系的结构自动激活该派系冒险区，并注入基础威胁分（默认 500.0 或数据包自定义）。
 * 3. 追踪结构基础分削减，当被压制清零时，永久标记为【已肃清 (Cleansed)】。
 * 4. 肃清后该结构的冒险区判定永久失效，但绝不影响后续新派系在此滋生。
 */
public final class CivillisStructureTracker {

    /** 结构冒险区默认初始基础分 */
    public static final double DEFAULT_STRUCTURE_BASE_SCORE = 500.0;

    public record ActiveStructure(long rootKey, FactionDefinition faction, double remainingScore, double initialBaseScore, boolean isNatural) {
        public ActiveStructure(long rootKey, FactionDefinition faction, double remainingScore) {
            this(rootKey, faction, remainingScore, faction != null ? faction.structureBaseScore() : DEFAULT_STRUCTURE_BASE_SCORE, false);
        }
        public ActiveStructure(long rootKey, FactionDefinition faction, double remainingScore, double initialBaseScore) {
            this(rootKey, faction, remainingScore, initialBaseScore, false);
        }
    }


    private CivillisStructureTracker() {}

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 域标签 01：自然结构主键（绑定 structureId + startChunkPos，避免同起始区块多结构与负坐标碰撞） */
    public static long naturalRootKey(ResourceLocation structureId, int startCx, int startCz) {
        long h = ChunkCoordPacker.pack(startCx, startCz);
        if (structureId != null) {
            h ^= mix64(((long) structureId.toString().hashCode()) * 0x9E3779B97F4A7C15L);
        }
        return (mix64(h) & 0x3FFFFFFFFFFFFFFFL) | 0x4000000000000000L;
    }

    /** 域标签 10：自定义领地主键（与自然结构/CityWorld 严格隔离） */
    public static long customRootKey(UUID id) {
        long h = mix64(id.getMostSignificantBits()) ^ mix64(id.getLeastSignificantBits() ^ 0xBF58476D1CE4E5B9L);
        return (h & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
    }

    /**
     * 判断结构所属的派系。
     * 遵循派系显式分配原则：仅匹配派系定义中声明的 structureIds 或 structureTags。
     * 绝不盲目回退匹配所有原版无关遗迹，防止地图到处泛滥生成冒险区。
     */
    public static FactionDefinition getFactionForStructure(ServerLevel level, Structure structure) {
        if (structure == null) return null;
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        ResourceLocation structureId = registry.getKey(structure);
        if (structureId == null) return null;

        var holderOpt = registry.getHolder(ResourceKey.create(Registries.STRUCTURE, structureId));
        Holder<Structure> holder = holderOpt.orElse(null);

        // 优先匹配数据包自定义派系 (index >= 2)，再回退默认灾厄派系 DEFAULT_ADVENTURE
        for (FactionDefinition faction : FactionRegistry.getAllFactions()) {
            if (faction.isCivilization() || faction.index() <= 1) continue;
            if (faction.matchesStructure(structureId, holder)) {
                return faction;
            }
        }
        if (FactionRegistry.DEFAULT_ADVENTURE.matchesStructure(structureId, holder)) {
            return FactionRegistry.DEFAULT_ADVENTURE;
        }

        return null;
    }

    /**
     * 严格非阻塞获取指定区块覆盖的所有有效 StructureStart。
     * 绝不调用 StructureManager.startsForStructure()，避免其内部通过
     * ServerChunkCache.getChunkBlocking() 同步加载未加载的相邻结构起始区块，
     * 从而杜绝在区块加载回调或实体寻路迭代期间重入 PersistentEntitySectionManager 崩溃。
     */
    private static List<StructureStart> getLoadedStructureStartsNonBlocking(ServerLevel level, int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            return Collections.emptyList();
        }

        Map<Structure, LongSet> references = chunk.getAllReferences();
        if (references == null || references.isEmpty()) {
            return Collections.emptyList();
        }

        List<StructureStart> starts = null;
        for (Map.Entry<Structure, LongSet> entry : references.entrySet()) {
            Structure structure = entry.getKey();
            LongSet refChunks = entry.getValue();
            if (structure == null || refChunks == null || refChunks.isEmpty()) continue;

            LongIterator it = refChunks.iterator();
            while (it.hasNext()) {
                long refPacked = it.nextLong();
                int refCx = ChunkPos.getX(refPacked);
                int refCz = ChunkPos.getZ(refPacked);

                LevelChunk refChunk = (refCx == cx && refCz == cz)
                        ? chunk
                        : level.getChunkSource().getChunkNow(refCx, refCz);
                if (refChunk == null) continue;

                StructureStart start = refChunk.getStartForStructure(structure);
                if (start != null && start.isValid()) {
                    if (starts == null) starts = new ArrayList<>();
                    starts.add(start);
                }
            }
        }
        return starts != null ? starts : Collections.emptyList();
    }

    /**
     * 查询指定区块位置存在的所有尚未肃清的派系冒险结构。
     */
    public static List<ActiveStructure> getActiveStructures(ServerLevel level, int cx, int cz) {
        List<ActiveStructure> result = new ArrayList<>();
        List<StructureStart> starts = getLoadedStructureStartsNonBlocking(level, cx, cz);
        if (starts != null && !starts.isEmpty()) {
            for (StructureStart start : starts) {
                if (start == null || !start.isValid()) continue;

                BoundingBox box = start.getBoundingBox();
                if (cx < (box.minX() >> 4) || cx > (box.maxX() >> 4) ||
                    cz < (box.minZ() >> 4) || cz > (box.maxZ() >> 4)) {
                    continue;
                }

                FactionDefinition faction = getFactionForStructure(level, start.getStructure());
                if (faction == null) continue;

                ResourceLocation structureId = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(start.getStructure());
                long legacyKey = ChunkCoordPacker.pack(start.getChunkPos().x, start.getChunkPos().z);
                long rootKey = naturalRootKey(structureId, start.getChunkPos().x, start.getChunkPos().z);

                // 检查是否已被持久化肃清（兼容旧存档 legacyKey）
                CleansedStructureStorage cleansedStorage = CleansedStructureStorage.get(level);
                if (cleansedStorage.isCleansed(rootKey) || cleansedStorage.isCleansed(legacyKey)) {
                    continue;
                }
                double defaultBase = faction.getStructureBaseScore(structureId);
                double remaining = getRemainingScore(level, rootKey, defaultBase);
                if (remaining > 0.0) {
                    // 计算结构所覆盖的区块总数，分摊基础分；同时为未肃清的活跃结构设置单区块保底分，防止超大占地结构被稀释后低于 ZONE_THRESHOLD 而被文礼误判为文明区
                    int minXChunk = box.minX() >> 4;
                    int maxXChunk = box.maxX() >> 4;
                    int minZChunk = box.minZ() >> 4;
                    int maxZChunk = box.maxZ() >> 4;
                    int chunkCount = Math.max(1, (maxXChunk - minXChunk + 1) * (maxZChunk - minZChunk + 1));
                    double minActivePerChunk = Math.min(remaining, Math.max(4.0, faction.minDominanceScore()));
                    double perChunkScore = Math.max(remaining / chunkCount, minActivePerChunk);
                    result.add(new ActiveStructure(rootKey, faction, perChunkScore, defaultBase, true));
                }
            }
        }

        // 叠加结构脱离式自定义城镇与据点 (CustomTerritoryStorage)
        try {
            List<civil_adventure.siege.CustomTerritoryRecord> customTowns = civil_adventure.siege.CustomTerritoryStorage.get(level).getCoveringChunk(cx, cz);
            for (civil_adventure.siege.CustomTerritoryRecord rec : customTowns) {
                FactionDefinition fac = FactionRegistry.getById(rec.factionId());
                if (fac == null && rec.isHostile()) {
                    fac = FactionRegistry.DEFAULT_ADVENTURE;
                }
                if (fac == null) continue;

                // 使用域标签 10 的 62 位哈希构造唯一 rootKey，与自然结构/负坐标严格隔离
                long customRootKey = customRootKey(rec.id());
                if (CleansedStructureStorage.get(level).isCleansed(customRootKey)) {
                    continue;
                }

                double remaining = getRemainingScore(level, customRootKey, rec.baseScore());
                if (remaining > 0.0) {
                    int r = rec.radiusChunks();
                    int totalChunks = countCircularChunks(r);
                    result.add(new ActiveStructure(customRootKey, fac, remaining / totalChunks, rec.baseScore()));
                }
            }
        } catch (Exception ignored) {}

        // 叠加 CityWorld 4x4 区块街区虚拟结构
        ActiveStructure cwStruct = civil_adventure.compat.CityWorldDistrictBridge.getActiveDistrictStructure(level, cx, cz);
        if (cwStruct != null) {
            result.add(cwStruct);
        }

        return result;
    }

    private static int countCircularChunks(int r) {
        if (r <= 0) return 1;
        int count = 0;
        int r2 = r * r;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz <= r2) count++;
            }
        }
        return Math.max(1, count);
    }

    public static List<ActiveStructure> getActiveStructures(ServerLevel level, BlockPos pos) {
        return getActiveStructures(level, pos.getX() >> 4, pos.getZ() >> 4);
    }

    /**
     * 获取指定结构锚点的当前剩余基础分。
     */
    public static double getRemainingScore(ServerLevel level, long rootKey, double defaultBaseScore) {
        CleansedStructureStorage storage = CleansedStructureStorage.get(level);
        if (storage.isCleansed(rootKey)) return 0.0;
        Double saved = storage.getRemainingScore(rootKey);
        if (saved != null) {
            return saved;
        }
        return defaultBaseScore > 0.0 ? defaultBaseScore : DEFAULT_STRUCTURE_BASE_SCORE;
    }

    public static double getRemainingScore(ServerLevel level, long rootKey) {
        return getRemainingScore(level, rootKey, DEFAULT_STRUCTURE_BASE_SCORE);
    }

    /**
     * 削减结构基础分。若削减至 0，则触发肃清结算！
     * 返回实际扣除量。
     */
    public static double reduceStructureScore(ServerLevel level, long rootKey, double amount, double defaultBaseScore) {
        if (amount <= 0.0) return 0.0;
        CleansedStructureStorage storage = CleansedStructureStorage.get(level);
        if (storage.isCleansed(rootKey)) return 0.0;

        double current = getRemainingScore(level, rootKey, defaultBaseScore);
        double actualReduction = Math.min(current, amount);
        double next = current - actualReduction;

        if (next <= 0.001) {
            // 彻底肃清！
            storage.markCleansed(rootKey);
            CivilAdventureMod.LOGGER.info("[civil_adventure] 维度 {} 坐标 {} 处的冒险区结构已被彻底肃清！",
                    level.dimension().location(), rootKey);
            try {
                civil.civilization.ZonePolicyService zps = civil.CivilServices.getZonePolicyService();
                if (zps != null) {
                    zps.clear();
                }
            } catch (Throwable ignored) {}
        } else {
            storage.setRemainingScore(rootKey, next);
        }

        return actualReduction;
    }

    public static double reduceStructureScore(ServerLevel level, long rootKey, double amount) {
        return reduceStructureScore(level, rootKey, amount, DEFAULT_STRUCTURE_BASE_SCORE);
    }

    /**
     * 查询指定区块位置是否存在尚未肃清的冒险结构。
     * 若存在，返回第一个结构的唯一锚点 key；否则返回 0L。
     */
    public static long getActiveStructureKey(ServerLevel level, int cx, int cz) {
        List<ActiveStructure> list = getActiveStructures(level, cx, cz);
        return list.isEmpty() ? 0L : list.get(0).rootKey();
    }

    public static long getActiveStructureKey(ServerLevel level, BlockPos pos) {
        return getActiveStructureKey(level, pos.getX() >> 4, pos.getZ() >> 4);
    }

    /**
     * 检查某位置是否被任意派系冒险区结构覆盖且未肃清。
     */
    public static boolean hasActiveAdventureStructure(ServerLevel level, BlockPos pos) {
        return !getActiveStructures(level, pos.getX() >> 4, pos.getZ() >> 4).isEmpty();
    }

    /**
     * 查询指定方块位置是否存在已经被彻底肃清的派系冒险结构。
     */
    public static boolean isStructureCleansed(ServerLevel level, BlockPos pos) {
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        List<StructureStart> starts = getLoadedStructureStartsNonBlocking(level, cx, cz);
        if (starts == null || starts.isEmpty()) return false;

        CleansedStructureStorage storage = CleansedStructureStorage.get(level);
        for (StructureStart start : starts) {
            if (start == null || !start.isValid()) continue;
            BoundingBox box = start.getBoundingBox();
            if (pos.getX() < box.minX() || pos.getX() > box.maxX() ||
                pos.getZ() < box.minZ() || pos.getZ() > box.maxZ()) {
                continue;
            }
            FactionDefinition faction = getFactionForStructure(level, start.getStructure());
            if (faction == null) continue;

            ResourceLocation structureId = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(start.getStructure());
            long legacyKey = ChunkCoordPacker.pack(start.getChunkPos().x, start.getChunkPos().z);
            long rootKey = naturalRootKey(structureId, start.getChunkPos().x, start.getChunkPos().z);
            if (storage.isCleansed(rootKey) || storage.isCleansed(legacyKey)) {
                return true;
            }
        }
        return false;
    }

    public static void clearInMemory() {
        civil_adventure.compat.CityWorldDistrictBridge.clearInMemory();
    }
}
