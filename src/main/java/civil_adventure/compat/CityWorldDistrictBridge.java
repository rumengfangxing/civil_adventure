package civil_adventure.compat;

import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.override.CleansedStructureStorage;
import civil_adventure.override.CivillisStructureTracker;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.CustomTerritoryRecord;
import civil_adventure.siege.CustomTerritoryStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 4x4 chunk district bridge for CityWorld virtual structures and
 * "one city, one core" living city support in fib_dimensions:frozen_land_dimension.
 *
 * Threading model (two-stage lazy merge):
 * - Stage 1 (onChunkLoaded): safe on Worker-Main or server thread. Uses non-blocking
 *   peekPlatMap / planPlatMapAsync and never calls rebuildClusters() or SavedData.
 * - Stage 2 (tickPendingProbes): runs strictly on Server thread via ServerTickEvent /
 *   tickCooldown, draining pending async platmap probes and marking dirty chunks so
 *   AdventureScoreService's existing RECALC_COOLDOWN debounce rebuilds clusters.
 */
public final class CityWorldDistrictBridge {

    public static final ResourceLocation FROZEN_LAND_DIM = new ResourceLocation("fib_dimensions", "frozen_land_dimension");
    private static final int LIVING_CITY_MERGE_DISTANCE_CHUNKS = 24;
    private static final int MAX_PROBES_PER_TICK = 32;
    private static final int MAX_PROBE_RETRIES = 200;
    private static final int DISTRICT_CHUNKS = 16;

    private record PendingProbe(int cx, int cz, int retries) {}

    private static final class DistrictState {
        volatile ResourceLocation virtualStructureId;
        volatile int priority;
        volatile BlockPos centerCandidatePos;
        volatile int streetLevel = 64;
        final Set<Long> loadedChunks = ConcurrentHashMap.newKeySet();
    }

    private static final ConcurrentHashMap<ResourceLocation, ConcurrentHashMap<Long, DistrictState>> DISTRICTS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ResourceLocation, Queue<PendingProbe>> PENDING_PROBES =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ResourceLocation, Set<Long>> PENDING_PROBE_KEYS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ResourceLocation, Queue<Long>> PENDING_LIVING_DISTRICTS =
            new ConcurrentHashMap<>();

    private CityWorldDistrictBridge() {}

    public static long districtRootKey(int gx, int gz) {
        return (((long) (gx ^ 0x43570000)) << 32) | ((gz ^ 0x43570000) & 0xFFFFFFFFL);
    }

    public static void clearInMemory() {
        DISTRICTS.clear();
        PENDING_PROBES.clear();
        PENDING_PROBE_KEYS.clear();
        PENDING_LIVING_DISTRICTS.clear();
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

        DistrictState state = DISTRICTS
                .computeIfAbsent(dim, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(districtKey, k -> new DistrictState());
        state.loadedChunks.add(chunkKey);

        CityWorldCompat.ChunkLotSample sample = CityWorldCompat.probeChunkNonBlocking(level, cx, cz);
        if (sample == null) {
            return;
        }
        if (!sample.planned()) {
            enqueuePendingProbe(dim, cx, cz, 0);
            return;
        }
        if (sample.built() && sample.virtualStructureId() != null) {
            applySampleToDistrict(dim, gx, gz, cx, cz, state, sample, scoreService);
        }
    }

    /**
     * Stage 2: Server-thread drain of async platmap probes and living-city core registration.
     */
    public static void tickPendingProbes(ServerLevel level, AdventureScoreService scoreService) {
        if (!CityWorldCompat.isCityWorldLevel(level)) {
            return;
        }
        ResourceLocation dim = level.dimension().location();

        Queue<PendingProbe> queue = PENDING_PROBES.get(dim);
        Set<Long> queuedKeys = PENDING_PROBE_KEYS.get(dim);
        if (queue != null && !queue.isEmpty()) {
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
                    DistrictState state = DISTRICTS
                            .computeIfAbsent(dim, k -> new ConcurrentHashMap<>())
                            .computeIfAbsent(districtKey, k -> new DistrictState());
                    state.loadedChunks.add(chunkKey);
                    applySampleToDistrict(dim, gx, gz, probe.cx(), probe.cz(), state, sample, scoreService);
                }
            }
        }

        if (isFrozenLand(level)) {
            drainLivingCityCores(level, scoreService);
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

        double defaultBase = faction.structureBaseScore();
        double remaining = CivillisStructureTracker.getRemainingScore(level, rootKey, defaultBase);
        if (remaining <= 0.0) {
            return null;
        }

        double minActivePerChunk = Math.min(remaining, Math.max(4.0, faction.minDominanceScore()));
        double perChunkScore = Math.max(remaining / DISTRICT_CHUNKS, minActivePerChunk);
        return new CivillisStructureTracker.ActiveStructure(rootKey, faction, perChunkScore);
    }

    /**
     * Checks whether a living city core already exists near pos in fib_dimensions:frozen_land_dimension.
     */
    public static boolean hasLivingCityCoreNear(ServerLevel level, BlockPos pos) {
        if (!isFrozenLand(level)) {
            return false;
        }
        int gx = Math.floorDiv(pos.getX() >> 4, 4);
        int gz = Math.floorDiv(pos.getZ() >> 4, 4);
        return CityWorldCityStorage.get(level).findMatchingCore(gx, gz, LIVING_CITY_MERGE_DISTANCE_CHUNKS) != null;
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
            int gx,
            int gz,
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
            state.streetLevel = sample.streetLevel();
            if (state.virtualStructureId == null || newPriority > state.priority) {
                state.virtualStructureId = virtualId;
                state.priority = newPriority;
                updated = true;
            }
            if (sample.centerCandidate() && state.centerCandidatePos == null) {
                state.centerCandidatePos = new BlockPos((cx << 4) + 8, sample.streetLevel() + 1, (cz << 4) + 8);
            }
        }

        if (updated) {
            for (long loadedKey : state.loadedChunks) {
                scoreService.markDirty(dim, ChunkCoordPacker.unpackCx(loadedKey), ChunkCoordPacker.unpackCz(loadedKey));
            }
        } else {
            scoreService.markDirty(dim, cx, cz);
        }

        if (FROZEN_LAND_DIM.equals(dim) && CityWorldCompat.VIRTUAL_LIVING_CITY.equals(virtualId)) {
            PENDING_LIVING_DISTRICTS.computeIfAbsent(dim, k -> new ConcurrentLinkedQueue<>())
                    .add(ChunkCoordPacker.pack(gx, gz));
        }
    }

    private static int getPriority(ResourceLocation virtualId) {
        if (CityWorldCompat.VIRTUAL_DEAD_BUNKER.equals(virtualId)) return 3;
        if (CityWorldCompat.VIRTUAL_DEAD_INDUSTRIAL.equals(virtualId)) return 2;
        return 1;
    }

    private static boolean isFrozenLand(ServerLevel level) {
        return FROZEN_LAND_DIM.equals(level.dimension().location());
    }

    private static void drainLivingCityCores(ServerLevel level, AdventureScoreService scoreService) {
        ResourceLocation dim = level.dimension().location();
        Queue<Long> queue = PENDING_LIVING_DISTRICTS.get(dim);
        if (queue == null || queue.isEmpty()) {
            return;
        }

        Map<Long, DistrictState> dimDistricts = DISTRICTS.get(dim);
        if (dimDistricts == null) {
            return;
        }

        CityWorldCityStorage cityStorage = CityWorldCityStorage.get(level);
        CustomTerritoryStorage territoryStorage = CustomTerritoryStorage.get(level);

        Long districtKey;
        while ((districtKey = queue.poll()) != null) {
            int gx = ChunkCoordPacker.unpackCx(districtKey);
            int gz = ChunkCoordPacker.unpackCz(districtKey);
            DistrictState state = dimDistricts.get(districtKey);
            if (state == null || !CityWorldCompat.VIRTUAL_LIVING_CITY.equals(state.virtualStructureId)) {
                continue;
            }

            BlockPos candidate = state.centerCandidatePos;
            BlockPos fallbackCenter = new BlockPos((gx * 4 + 2) << 4, state.streetLevel + 1, (gz * 4 + 2) << 4);

            CityWorldCityStorage.CityCoreRecord existing = cityStorage.findMatchingCore(gx, gz, LIVING_CITY_MERGE_DISTANCE_CHUNKS);
            if (existing != null) {
                existing.expandWithDistrict(gx, gz);
                if (!existing.hasCenterCandidate() && candidate != null) {
                    existing.setCorePos(candidate, true);
                }
                cityStorage.markModified();
                upsertLivingCityTerritory(territoryStorage, existing);
            } else {
                BlockPos corePos = candidate != null ? candidate : fallbackCenter;
                UUID id = UUID.nameUUIDFromBytes(("cityworld_living_core:" + dim + ":" + gx + ":" + gz).getBytes());
                CityWorldCityStorage.CityCoreRecord created = new CityWorldCityStorage.CityCoreRecord(
                        id, corePos, gx, gx, gz, gz, 4, candidate != null
                );
                cityStorage.putCore(created);
                upsertLivingCityTerritory(territoryStorage, created);
                scoreService.markDirty(dim, corePos.getX() >> 4, corePos.getZ() >> 4);
            }
        }
    }

    private static void upsertLivingCityTerritory(
            CustomTerritoryStorage territoryStorage,
            CityWorldCityStorage.CityCoreRecord core
    ) {
        CompoundTag extra = new CompoundTag();
        extra.putBoolean("CityWorldLivingCityCore", true);
        String name = "Frozen City (" + core.corePos().getX() + ", " + core.corePos().getZ() + ")";
        CustomTerritoryRecord rec = new CustomTerritoryRecord(
                core.territoryId(),
                name,
                FactionDefinition.CIVILIZATION_ID,
                core.corePos(),
                core.radiusChunks(),
                1000.0f,
                false,
                extra
        );
        territoryStorage.addTerritory(rec);
    }
}
