package civil_adventure.compat;

import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.override.CleansedStructureStorage;
import civil_adventure.override.CivillisStructureTracker;
import civil_adventure.score.AdventureScoreService;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 4x4 chunk district bridge for CityWorld virtual adventure structures.
 *
 * Threading model (two-stage lazy merge):
 * - Stage 1 (onChunkLoaded): safe on Worker-Main or server thread. Uses non-blocking
 *   peekPlatMap / planPlatMapAsync and never calls rebuildClusters() or SavedData.
 * - Stage 2 (tickPendingProbes): runs strictly on Server thread via ServerTickEvent /
 *   tickCooldown, draining pending async platmap probes and marking dirty chunks so
 *   AdventureScoreService's existing RECALC_COOLDOWN debounce rebuilds clusters.
 *
 * [精简重构] 已将强绑定整合包的活城文明核心逻辑剥离归档，
 * 本类仅聚焦 CityWorld 4x4 敌对/废墟冒险街区探测，并通过桶锁原子化修复 CW-01 卸载竞态。
 */
public final class CityWorldDistrictBridge {

    private static final int MAX_PROBES_PER_TICK = 32;
    private static final int MAX_PROBE_RETRIES = 200;
    private static final int DISTRICT_CHUNKS = 16;

    private record PendingProbe(int cx, int cz, int retries) {}

    private static final class DistrictState {
        volatile ResourceLocation virtualStructureId;
        volatile int priority;
        final Set<Long> loadedChunks = ConcurrentHashMap.newKeySet();
    }

    private static final ConcurrentHashMap<ResourceLocation, ConcurrentHashMap<Long, DistrictState>> DISTRICTS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ResourceLocation, Queue<PendingProbe>> PENDING_PROBES =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ResourceLocation, Set<Long>> PENDING_PROBE_KEYS =
            new ConcurrentHashMap<>();

    private CityWorldDistrictBridge() {}

    public static long districtRootKey(int gx, int gz) {
        long z = ChunkCoordPacker.pack(gx, gz) ^ 0x4357444953545249L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return (z & 0x3FFFFFFFFFFFFFFFL) | 0xC000000000000000L; // 域标签 11：CityWorld 街区
    }

    public static void clearDimension(ResourceLocation dim) {
        if (dim == null) return;
        DISTRICTS.remove(dim);
        PENDING_PROBES.remove(dim);
        PENDING_PROBE_KEYS.remove(dim);
    }

    public static void clearInMemory() {
        DISTRICTS.clear();
        PENDING_PROBES.clear();
        PENDING_PROBE_KEYS.clear();
    }

    /**
     * Stage 1: Non-blocking probe on ChunkEvent.Load (may run on Worker-Main or Server thread).
     * Never calls rebuildClusters() or SavedData.
     */
    public static void onChunkLoaded(ServerLevel level, int cx, int cz, AdventureScoreService scoreService) {
        if (!CityWorldCompat.isCityWorldLevel(level)) {
            return;
        }
        ResourceLocation dim = level.dimension().location();
        int gx = Math.floorDiv(cx, 4);
        int gz = Math.floorDiv(cz, 4);
        long districtKey = ChunkCoordPacker.pack(gx, gz);
        long chunkKey = ChunkCoordPacker.pack(cx, cz);

        ConcurrentHashMap<Long, DistrictState> dimDistricts =
                DISTRICTS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
        DistrictState state = dimDistricts.compute(districtKey, (k, existing) -> {
            DistrictState st = (existing != null) ? existing : new DistrictState();
            st.loadedChunks.add(chunkKey);
            return st;
        });

        CityWorldCompat.ChunkLotSample sample = CityWorldCompat.probeChunkNonBlocking(level, cx, cz);
        if (sample == null) {
            return;
        }
        if (!sample.planned()) {
            enqueuePendingProbe(dim, cx, cz, 0);
            return;
        }
        if (sample.built() && sample.virtualStructureId() != null) {
            applySampleToDistrict(dim, cx, cz, state, sample, scoreService);
        }
    }

    /**
     * [修复 CW-01] 使用 computeIfPresent 桶锁原子移除已卸载区块并在空载时回收，
     * 消除 Worker-Main 加载线程与主线程卸载回调之间的 check-then-act 竞态。
     */
    public static void onChunkUnloaded(ServerLevel level, int cx, int cz) {
        if (!CityWorldCompat.isLoaded()) {
            return;
        }
        ResourceLocation dim = level.dimension().location();
        ConcurrentHashMap<Long, DistrictState> dimDistricts = DISTRICTS.get(dim);
        if (dimDistricts == null || dimDistricts.isEmpty()) {
            return;
        }

        int gx = Math.floorDiv(cx, 4);
        int gz = Math.floorDiv(cz, 4);
        long districtKey = ChunkCoordPacker.pack(gx, gz);
        long chunkKey = ChunkCoordPacker.pack(cx, cz);

        dimDistricts.computeIfPresent(districtKey, (k, st) -> {
            st.loadedChunks.remove(chunkKey);
            return st.loadedChunks.isEmpty() ? null : st;
        });
    }

    /**
     * Stage 2: Server-thread drain of async platmap probes.
     */
    public static void tickPendingProbes(ServerLevel level, AdventureScoreService scoreService) {
        if (!CityWorldCompat.isCityWorldLevel(level)) {
            return;
        }
        ResourceLocation dim = level.dimension().location();

        Queue<PendingProbe> queue = PENDING_PROBES.get(dim);
        Set<Long> queuedKeys = PENDING_PROBE_KEYS.get(dim);
        if (queue == null || queue.isEmpty()) {
            return;
        }

        int processed = 0;
        while (processed < MAX_PROBES_PER_TICK) {
            PendingProbe probe = queue.poll();
            if (probe == null) {
                break;
            }
            processed++;
            long chunkKey = ChunkCoordPacker.pack(probe.cx(), probe.cz());

            // Skip chunks that were unloaded before async planning finished
            if (level.getChunkSource().getChunkNow(probe.cx(), probe.cz()) == null) {
                if (queuedKeys != null) {
                    queuedKeys.remove(chunkKey);
                }
                continue;
            }

            CityWorldCompat.ChunkLotSample sample = CityWorldCompat.probeChunkNonBlocking(level, probe.cx(), probe.cz());
            if (sample == null) {
                if (queuedKeys != null) {
                    queuedKeys.remove(chunkKey);
                }
                continue;
            }
            if (!sample.planned()) {
                if (probe.retries() < MAX_PROBE_RETRIES) {
                    queue.add(new PendingProbe(probe.cx(), probe.cz(), probe.retries() + 1));
                } else if (queuedKeys != null) {
                    queuedKeys.remove(chunkKey);
                }
                continue;
            }

            if (queuedKeys != null) {
                queuedKeys.remove(chunkKey);
            }

            if (sample.built() && sample.virtualStructureId() != null) {
                int gx = Math.floorDiv(probe.cx(), 4);
                int gz = Math.floorDiv(probe.cz(), 4);
                long districtKey = ChunkCoordPacker.pack(gx, gz);
                ConcurrentHashMap<Long, DistrictState> dimDistricts =
                        DISTRICTS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
                DistrictState state = dimDistricts.compute(districtKey, (k, existing) -> {
                    DistrictState st = (existing != null) ? existing : new DistrictState();
                    st.loadedChunks.add(chunkKey);
                    return st;
                });
                applySampleToDistrict(dim, probe.cx(), probe.cz(), state, sample, scoreService);
            }
        }
    }

    /**
     * Returns the active virtual structure for (cx, cz) from its 4x4 district, or null if none/cleansed.
     */
    @Nullable
    public static CivillisStructureTracker.ActiveStructure getActiveDistrictStructure(ServerLevel level, int cx, int cz) {
        if (!CityWorldCompat.isLoaded()) {
            return null;
        }
        ResourceLocation dim = level.dimension().location();
        Map<Long, DistrictState> dimDistricts = DISTRICTS.get(dim);
        if (dimDistricts == null || dimDistricts.isEmpty()) {
            return null;
        }

        int gx = Math.floorDiv(cx, 4);
        int gz = Math.floorDiv(cz, 4);
        DistrictState state = dimDistricts.get(ChunkCoordPacker.pack(gx, gz));
        if (state == null || state.virtualStructureId == null) {
            return null;
        }

        long rootKey = districtRootKey(gx, gz);
        if (CleansedStructureStorage.get(level).isCleansed(rootKey)) {
            return null;
        }

        FactionDefinition faction = resolveFactionForVirtualStructure(state.virtualStructureId);
        if (faction == null) {
            return null;
        }

        double defaultBase = faction.getStructureBaseScore(state.virtualStructureId);
        double remaining = CivillisStructureTracker.getRemainingScore(level, rootKey, defaultBase);
        if (remaining <= 0.0) {
            return null;
        }

        double minActivePerChunk = Math.min(remaining, Math.max(4.0, faction.minDominanceScore()));
        double perChunkScore = Math.max(remaining / DISTRICT_CHUNKS, minActivePerChunk);
        return new CivillisStructureTracker.ActiveStructure(rootKey, faction, perChunkScore, defaultBase);
    }

    @Nullable
    private static FactionDefinition resolveFactionForVirtualStructure(ResourceLocation virtualId) {
        for (FactionDefinition faction : FactionRegistry.getAllFactions()) {
            if (faction.isCivilization()) {
                continue;
            }
            if (faction.matchesStructure(virtualId, null)) {
                return faction;
            }
        }
        if (CityWorldCompat.VIRTUAL_LIVING_CITY.equals(virtualId)) {
            return FactionRegistry.DEFAULT_CIVILIZATION;
        }
        return FactionRegistry.DEFAULT_ADVENTURE;
    }

    private static void enqueuePendingProbe(ResourceLocation dim, int cx, int cz, int retries) {
        long chunkKey = ChunkCoordPacker.pack(cx, cz);
        Set<Long> keys = PENDING_PROBE_KEYS.computeIfAbsent(dim, k -> ConcurrentHashMap.newKeySet());
        if (keys.add(chunkKey)) {
            PENDING_PROBES.computeIfAbsent(dim, k -> new ConcurrentLinkedQueue<>())
                    .add(new PendingProbe(cx, cz, retries));
        }
    }

    private static void applySampleToDistrict(
            ResourceLocation dim,
            int cx,
            int cz,
            DistrictState state,
            CityWorldCompat.ChunkLotSample sample,
            AdventureScoreService scoreService
    ) {
        ResourceLocation virtualId = sample.virtualStructureId();
        int newPriority = getPriority(virtualId);
        boolean updated = false;

        synchronized (state) {
            if (state.virtualStructureId == null || newPriority > state.priority) {
                state.virtualStructureId = virtualId;
                state.priority = newPriority;
                updated = true;
            }
        }

        if (updated) {
            for (long loadedKey : state.loadedChunks) {
                scoreService.markDirty(dim, ChunkCoordPacker.unpackCx(loadedKey), ChunkCoordPacker.unpackCz(loadedKey));
            }
        } else {
            scoreService.markDirty(dim, cx, cz);
        }
    }

    private static int getPriority(ResourceLocation virtualId) {
        if (CityWorldCompat.VIRTUAL_DEAD_BUNKER.equals(virtualId)) return 3;
        if (CityWorldCompat.VIRTUAL_DEAD_INDUSTRIAL.equals(virtualId)) return 2;
        return 1;
    }
}
