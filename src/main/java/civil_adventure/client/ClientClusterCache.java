package civil_adventure.client;

import civil_adventure.CivilAdventureMod;
import civil_adventure.client.profile.OverlayProfile;
import civil_adventure.client.profile.OverlayProfileRegistry;
import civil_adventure.config.AdventureConfig;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.network.AdventureClusterSyncPayload;
import civil_adventure.network.WorldTerminalSyncPayload;
import civil_adventure.terminal.WorldTerminalStorage;
import civil.compat.bandsync.ChunkBandClientCache;
import civil.compat.xaeros.highlight.CivilXaeroChunkBandHighlightSupport;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端宏观冒险区缓存、敌对城镇图钉缓存与世界终端共享情报层。
 * - 默认采用柔和半透明遮罩（受 MAP_OVERLAY_OPACITY 控制），保留地形可读性；
 * - 区分实时同步的敌对城镇图钉（DIMENSION_TOWN_PINS）与世界终端拉取的持久化共享情报（TERMINAL_CHUNKS / TERMINAL_TOWNS）。
 */
@Mod.EventBusSubscriber(modid = CivilAdventureMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientClusterCache {

    public static final class ZoneCluster {
        public final int minCx, maxCx, minCz, maxCz;
        public final int width, height;
        public final Set<Long> chunkKeys;
        private final AdventureClusterSyncPayload.FactionInfo dominantFaction;
        private final double estimatedScore;

        public ZoneCluster(int minCx, int maxCx, int minCz, int maxCz, Set<Long> chunkKeys,
                           AdventureClusterSyncPayload.FactionInfo dominantFaction) {
            this(minCx, maxCx, minCz, maxCz, chunkKeys, dominantFaction, 300.0);
        }

        public ZoneCluster(int minCx, int maxCx, int minCz, int maxCz, Set<Long> chunkKeys,
                           AdventureClusterSyncPayload.FactionInfo dominantFaction, double estimatedScore) {
            this.minCx = minCx;
            this.maxCx = maxCx;
            this.minCz = minCz;
            this.maxCz = maxCz;
            this.width = maxCx - minCx + 1;
            this.height = maxCz - minCz + 1;
            this.chunkKeys = chunkKeys != null ? Set.copyOf(chunkKeys) : Collections.emptySet();
            this.dominantFaction = dominantFaction;
            this.estimatedScore = estimatedScore;
        }

        public AdventureClusterSyncPayload.FactionInfo getDominantFaction() { return dominantFaction; }
        public double getEstimatedScore() { return estimatedScore; }

        public double getCenterWorldX() {
            if (chunkKeys.isEmpty()) return (minCx * 16.0 + maxCx * 16.0 + 16.0) / 2.0;
            double sum = 0;
            for (long k : chunkKeys) sum += ChunkCoordPacker.unpackCx(k) * 16.0 + 8.0;
            return sum / chunkKeys.size();
        }

        public double getCenterWorldZ() {
            if (chunkKeys.isEmpty()) return (minCz * 16.0 + maxCz * 16.0 + 16.0) / 2.0;
            double sum = 0;
            for (long k : chunkKeys) sum += ChunkCoordPacker.unpackCz(k) * 16.0 + 8.0;
            return sum / chunkKeys.size();
        }
    }

    private static final Map<Byte, AdventureClusterSyncPayload.FactionInfo> FACTIONS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ConcurrentHashMap<Long, Byte>> DIMENSION_DOMINANCE = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ConcurrentHashMap<Long, AdventureClusterSyncPayload.FactionInfo>> KNOWN_FACTION_MEMORY = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, List<AdventureClusterSyncPayload.TownPinInfo>> DIMENSION_TOWN_PINS = new ConcurrentHashMap<>();

    // 世界终端共享情报缓存（按维度与版本号隔离，支持真增量与墓碑清理）
    private static final Map<ResourceLocation, Long> TERMINAL_REVISION = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ConcurrentHashMap<Long, WorldTerminalStorage.RecordedChunkIntel>> TERMINAL_CHUNKS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ConcurrentHashMap<UUID, WorldTerminalStorage.RecordedTownIntel>> TERMINAL_TOWNS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ConcurrentHashMap<UUID, WorldTerminalStorage.TacticalPinView>> TERMINAL_PINS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, List<WorldTerminalStorage.SuppressorTelemetry>> TERMINAL_SUPPRESSORS = new ConcurrentHashMap<>();

    private static final Map<ResourceLocation, Set<Long>> SCOUTED_CHUNKS_BY_DIM = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Integer> DIMENSION_SYNC_REVISION = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ConcurrentHashMap<Long, Integer>> REGION_SCOUT_REVISION = new ConcurrentHashMap<>();

    private static final Map<ResourceLocation, List<ZoneCluster>> CACHED_UNSCOUTED_CLUSTERS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Integer> LAST_RAW_BAND_HASH = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> DIRTY_DIMENSIONS = ConcurrentHashMap.newKeySet();

    private static ResourceLocation lastScoutDim = null;
    private static int lastScoutChunkX = Integer.MIN_VALUE;
    private static int lastScoutChunkZ = Integer.MIN_VALUE;

    private static final int[][] BRIDGING_OFFSETS;
    static {
        List<int[]> offsets = new ArrayList<>();
        offsets.add(new int[]{1, 0}); offsets.add(new int[]{-1, 0});
        offsets.add(new int[]{0, 1}); offsets.add(new int[]{0, -1});
        offsets.add(new int[]{1, 1}); offsets.add(new int[]{1, -1});
        offsets.add(new int[]{-1, 1}); offsets.add(new int[]{-1, -1});
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) == 2) {
                    offsets.add(new int[]{dx, dz});
                }
            }
        }
        BRIDGING_OFFSETS = offsets.toArray(new int[0][]);
    }

    private ClientClusterCache() {}

    @SubscribeEvent
    public static void onClientLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        clear();
    }

    @SubscribeEvent
    public static void onClientLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        civil_adventure.client.gui.DominanceHudOverlay.clear();
        WorldTerminalSession.closeSession();
    }

    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null && mc.level != null) {
            ResourceLocation dim = mc.level.dimension().location();
            updatePlayerScouting(dim, mc.player.getX(), mc.player.getZ());
        }
    }

    public static void applySync(AdventureClusterSyncPayload payload) {
        if (payload == null) return;

        ResourceLocation dim = payload.dimension();
        for (AdventureClusterSyncPayload.FactionInfo fi : payload.factions()) {
            FACTIONS.put(fi.index(), fi);
        }

        ConcurrentHashMap<Long, Byte> chunkMap = new ConcurrentHashMap<>(payload.chunkDominance());
        DIMENSION_DOMINANCE.put(dim, chunkMap);
        DIMENSION_TOWN_PINS.put(dim, payload.townPins() != null ? List.copyOf(payload.townPins()) : List.of());

        var memory = KNOWN_FACTION_MEMORY.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
        memory.keySet().retainAll(chunkMap.keySet());
        chunkMap.forEach((k, fIdx) -> {
            AdventureClusterSyncPayload.FactionInfo fi = FACTIONS.get(fIdx);
            if (fi != null) {
                if (fi.isCivilization()) memory.remove(k);
                else memory.put(k, fi);
            }
        });

        DIMENSION_SYNC_REVISION.merge(dim, 1, Integer::sum);
        DIRTY_DIMENSIONS.add(dim);
    }

    public static void applyTerminalSync(WorldTerminalSyncPayload payload) {
        if (payload == null) return;
        ResourceLocation dim = payload.dimension();
        TERMINAL_REVISION.put(dim, payload.revision());
        TERMINAL_SUPPRESSORS.put(dim, payload.suppressors() != null ? List.copyOf(payload.suppressors()) : List.of());

        if (payload.hasData()) {
            ConcurrentHashMap<Long, WorldTerminalStorage.RecordedChunkIntel> chunkMap =
                    payload.fullSync() ? new ConcurrentHashMap<>() : TERMINAL_CHUNKS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
            if (!payload.fullSync() && payload.removedChunks() != null) {
                for (Long rk : payload.removedChunks()) chunkMap.remove(rk);
            }
            for (WorldTerminalStorage.RecordedChunkIntel c : payload.chunks()) {
                chunkMap.put(c.chunkKey(), c);
            }
            TERMINAL_CHUNKS.put(dim, chunkMap);

            ConcurrentHashMap<UUID, WorldTerminalStorage.RecordedTownIntel> townMap =
                    payload.fullSync() ? new ConcurrentHashMap<>() : TERMINAL_TOWNS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
            if (!payload.fullSync() && payload.removedTowns() != null) {
                for (UUID rt : payload.removedTowns()) townMap.remove(rt);
            }
            for (WorldTerminalStorage.RecordedTownIntel t : payload.towns()) {
                townMap.put(t.townId(), t);
            }
            TERMINAL_TOWNS.put(dim, townMap);

            ConcurrentHashMap<UUID, WorldTerminalStorage.TacticalPinView> pinMap =
                    payload.fullSync() ? new ConcurrentHashMap<>() : TERMINAL_PINS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
            if (!payload.fullSync() && payload.removedPins() != null) {
                for (UUID rp : payload.removedPins()) pinMap.remove(rp);
            }
            for (WorldTerminalStorage.TacticalPinView p : payload.pins()) {
                pinMap.put(p.pinId(), p);
            }
            TERMINAL_PINS.put(dim, pinMap);

            DIMENSION_SYNC_REVISION.merge(dim, 1, Integer::sum);
            DIRTY_DIMENSIONS.add(dim);
        }
    }

    public static long getTerminalRevision(ResourceLocation dim) {
        return dim != null ? TERMINAL_REVISION.getOrDefault(dim, 0L) : 0L;
    }

    public static int getTerminalChunkCount(ResourceLocation dim) {
        var map = dim != null ? TERMINAL_CHUNKS.get(dim) : null;
        return map != null ? map.size() : 0;
    }

    public static List<WorldTerminalStorage.RecordedTownIntel> getTerminalTowns(ResourceLocation dim) {
        if (dim == null) return List.of();
        var map = TERMINAL_TOWNS.get(dim);
        return map != null ? List.copyOf(map.values()) : List.of();
    }

    public static List<WorldTerminalStorage.TacticalPinView> getTerminalPins(ResourceLocation dim) {
        if (dim == null) return List.of();
        var map = TERMINAL_PINS.get(dim);
        return map != null ? List.copyOf(map.values()) : List.of();
    }

    public static WorldTerminalStorage.TacticalPinView getTerminalPin(ResourceLocation dim, UUID pinId) {
        if (dim == null || pinId == null) return null;
        var map = TERMINAL_PINS.get(dim);
        return map != null ? map.get(pinId) : null;
    }

    public static List<WorldTerminalStorage.SuppressorTelemetry> getTerminalSuppressors(ResourceLocation dim) {
        if (dim == null) return List.of();
        return TERMINAL_SUPPRESSORS.getOrDefault(dim, List.of());
    }

    /**
     * 导出玩家本地探索过的区块坐标列表，仅提交坐标供服务端权威核验（绝不信任客户端派系/状态）。
     */
    public static List<Long> exportScoutedChunkKeys(ResourceLocation dim) {
        if (dim == null) return List.of();
        LinkedHashSet<Long> keys = new LinkedHashSet<>();
        Set<Long> scouted = SCOUTED_CHUNKS_BY_DIM.get(dim);
        if (scouted != null) {
            keys.addAll(scouted);
        }
        var memory = KNOWN_FACTION_MEMORY.get(dim);
        if (memory != null) {
            keys.addAll(memory.keySet());
        }
        return new ArrayList<>(keys);
    }

    public static List<AdventureClusterSyncPayload.TownPinInfo> getTownPins(ResourceLocation dim) {
        if (dim == null) return List.of();
        return DIMENSION_TOWN_PINS.getOrDefault(dim, List.of());
    }

    /**
     * 导出客户端本地已知的危险区块，供玩家在世界终端一键录入服务端持久化情报库。
     */
    public static List<WorldTerminalStorage.RecordedChunkIntel> exportLocalChunksForTerminal(
            ResourceLocation dim, long currentDay, String recorder) {
        if (dim == null) return List.of();
        List<WorldTerminalStorage.RecordedChunkIntel> out = new ArrayList<>();
        var memory = KNOWN_FACTION_MEMORY.get(dim);
        if (memory != null) {
            for (Map.Entry<Long, AdventureClusterSyncPayload.FactionInfo> e : memory.entrySet()) {
                AdventureClusterSyncPayload.FactionInfo fi = e.getValue();
                if (fi != null && !fi.isCivilization()) {
                    String fName = Component.translatable(fi.nameKey()).getString();
                    out.add(new WorldTerminalStorage.RecordedChunkIntel(
                            e.getKey(), fi.nameKey(), fName, fi.colorRgb(), currentDay, recorder
                    ));
                    if (out.size() >= 4096) break;
                }
            }
        }
        return out;
    }

    /**
     * 导出客户端本地已知的敌对城镇，供玩家在世界终端一键录入服务端持久化情报库。
     */
    public static List<WorldTerminalStorage.RecordedTownIntel> exportLocalTownsForTerminal(
            ResourceLocation dim, long currentDay, String recorder) {
        if (dim == null) return List.of();
        List<WorldTerminalStorage.RecordedTownIntel> out = new ArrayList<>();
        for (AdventureClusterSyncPayload.TownPinInfo pin : getTownPins(dim)) {
            out.add(new WorldTerminalStorage.RecordedTownIntel(
                    pin.id(), pin.name(), pin.factionId(), pin.factionName(), pin.colorRgb(),
                    pin.x(), pin.y(), pin.z(), pin.tier(), pin.directionName(),
                    pin.anchorCount(), pin.anchorless(), currentDay, recorder
            ));
        }
        return out;
    }

    public static AdventureClusterSyncPayload.FactionInfo getDominantFaction(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return null;
        long key = ChunkCoordPacker.pack(cx, cz);
        var map = DIMENSION_DOMINANCE.get(dim);
        if (map != null) {
            Byte fIdx = map.get(key);
            if (fIdx != null) {
                AdventureClusterSyncPayload.FactionInfo live = FACTIONS.get(fIdx);
                if (live != null) return live;
            }
        }
        var memory = KNOWN_FACTION_MEMORY.get(dim);
        if (memory != null) {
            AdventureClusterSyncPayload.FactionInfo mem = memory.get(key);
            if (mem != null) return mem;
        }
        return null;
    }

    public static WorldTerminalStorage.RecordedChunkIntel getTerminalChunkIntel(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return null;
        var map = TERMINAL_CHUNKS.get(dim);
        return map != null ? map.get(ChunkCoordPacker.pack(cx, cz)) : null;
    }

    public static boolean updatePlayerScouting(ResourceLocation dim, double playerX, double playerZ) {
        if (dim == null) return false;
        int pcx = ((int) Math.floor(playerX)) >> 4;
        int pcz = ((int) Math.floor(playerZ)) >> 4;

        if (dim.equals(lastScoutDim) && pcx == lastScoutChunkX && pcz == lastScoutChunkZ) {
            return false;
        }
        lastScoutDim = dim;
        lastScoutChunkX = pcx;
        lastScoutChunkZ = pcz;

        int r = AdventureConfig.SCOUT_RADIUS_CHUNKS.get();
        Set<Long> scouted = SCOUTED_CHUNKS_BY_DIM.computeIfAbsent(dim, k -> ConcurrentHashMap.newKeySet());
        var revMap = REGION_SCOUT_REVISION.computeIfAbsent(dim, k -> new ConcurrentHashMap<>());
        Set<Long> touchedRegions = new HashSet<>();
        boolean changed = false;

        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int cx = pcx + dx;
                int cz = pcz + dz;
                long key = ChunkCoordPacker.pack(cx, cz);
                if (scouted.add(key)) {
                    changed = true;
                    for (int nrx = (cx - 1) >> 5; nrx <= (cx + 1) >> 5; nrx++) {
                        for (int nrz = (cz - 1) >> 5; nrz <= (cz + 1) >> 5; nrz++) {
                            touchedRegions.add((((long) nrx) << 32) | (nrz & 0xFFFFFFFFL));
                        }
                    }
                }
            }
        }

        if (changed) {
            for (long rKey : touchedRegions) {
                revMap.merge(rKey, 1, Integer::sum);
            }
            DIRTY_DIMENSIONS.add(dim);
        }
        return changed;
    }

    public static boolean isChunkScouted(ResourceLocation dim, long key) {
        if (dim == null) return false;
        Set<Long> scouted = SCOUTED_CHUNKS_BY_DIM.get(dim);
        return scouted != null && scouted.contains(key);
    }

    public static int getRegionHighlightHash(ResourceLocation dim, int rx, int rz) {
        if (dim == null) return 0;
        int scoutRev = 0;
        var revMap = REGION_SCOUT_REVISION.get(dim);
        if (revMap != null) {
            long rKey = (((long) rx) << 32) | (rz & 0xFFFFFFFFL);
            scoutRev = revMap.getOrDefault(rKey, 0);
        }
        if (scoutRev == 0 && !regionHasAnyHighlights(dim, rx, rz)) {
            return 0;
        }
        int syncRev = DIMENSION_SYNC_REVISION.getOrDefault(dim, 0);
        return scoutRev * 31 + syncRev;
    }

    public static boolean isCivilizationChunk(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return false;
        try {
            byte band = ChunkBandClientCache.getBand(dim.toString(), cx, cz);
            if (band >= 0 && band <= 4) return true;
        } catch (Throwable ignored) {}

        AdventureClusterSyncPayload.FactionInfo dom = getDominantFaction(dim, cx, cz);
        return dom != null && dom.isCivilization();
    }

    public static boolean isUnidentifiedZone(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return false;
        if (isCivilizationChunk(dim, cx, cz)) return false;
        try {
            byte band = ChunkBandClientCache.getBand(dim.toString(), cx, cz);
            return band == 6;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isUnscoutedDanger(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return false;
        if (isCivilizationChunk(dim, cx, cz)) return false;

        long key = ChunkCoordPacker.pack(cx, cz);
        if (isChunkScouted(dim, key)) return false;

        AdventureClusterSyncPayload.FactionInfo dom = getDominantFaction(dim, cx, cz);
        if (dom != null && !dom.isCivilization()) return true;

        return isUnidentifiedZone(dim, cx, cz);
    }

    public static boolean isChunkHighlit(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return false;
        if (isCivilizationChunk(dim, cx, cz)) return false;
        if (isUnscoutedDanger(dim, cx, cz)) return true;
        AdventureClusterSyncPayload.FactionInfo dom = getDominantFaction(dim, cx, cz);
        if (dom != null && !dom.isCivilization()) return true;
        return getTerminalChunkIntel(dim, cx, cz) != null;
    }

    public static boolean regionHasAnyHighlights(ResourceLocation dim, int rx, int rz) {
        if (dim == null) return false;
        int startCx = rx << 5;
        int startCz = rz << 5;

        var domMap = DIMENSION_DOMINANCE.get(dim);
        var memMap = KNOWN_FACTION_MEMORY.get(dim);
        var termMap = TERMINAL_CHUNKS.get(dim);
        Long2ByteMap rawBandMap = null;
        try {
            rawBandMap = ChunkBandClientCache.getRawDimensionMap(dim.toString());
        } catch (Throwable ignored) {}

        for (int dz = 0; dz < 32; dz++) {
            for (int dx = 0; dx < 32; dx++) {
                int cx = startCx + dx;
                int cz = startCz + dz;
                long key = ChunkCoordPacker.pack(cx, cz);

                byte band = (rawBandMap != null) ? rawBandMap.getOrDefault(key, (byte) -1) : -1;
                if (band >= 0 && band <= 4) continue;

                Byte fIdx = (domMap != null) ? domMap.get(key) : null;
                AdventureClusterSyncPayload.FactionInfo dom = (fIdx != null) ? FACTIONS.get(fIdx) : (memMap != null ? memMap.get(key) : null);
                if (dom != null && dom.isCivilization()) continue;

                if (dom != null || band == 6 || (termMap != null && termMap.containsKey(key))) {
                    return true;
                }
            }
        }
        return false;
    }

    public static List<ZoneCluster> getUnscoutedDangerClusters(ResourceLocation dim) {
        if (dim == null) return Collections.emptyList();

        Long2ByteMap rawMap = null;
        try {
            rawMap = ChunkBandClientCache.getRawDimensionMap(dim.toString());
        } catch (Throwable ignored) {}

        int currentRawHash = (rawMap != null) ? rawMap.size() : 0;
        Integer lastHash = LAST_RAW_BAND_HASH.get(dim);

        if (!DIRTY_DIMENSIONS.contains(dim)
                && lastHash != null && lastHash == currentRawHash
                && CACHED_UNSCOUTED_CLUSTERS.containsKey(dim)) {
            return CACHED_UNSCOUTED_CLUSTERS.get(dim);
        }

        LAST_RAW_BAND_HASH.put(dim, currentRawHash);
        DIRTY_DIMENSIONS.remove(dim);

        Set<Long> candidateKeys = new HashSet<>();
        if (rawMap != null) {
            try {
                for (Long2ByteMap.Entry entry : rawMap.long2ByteEntrySet()) {
                    if (entry.getByteValue() == 6) {
                        long key = entry.getLongKey();
                        int cx = ChunkCoordPacker.unpackCx(key);
                        int cz = ChunkCoordPacker.unpackCz(key);
                        if (isUnscoutedDanger(dim, cx, cz)) candidateKeys.add(key);
                    }
                }
            } catch (RuntimeException ignored) {}
        }

        var domMap = DIMENSION_DOMINANCE.get(dim);
        if (domMap != null) {
            for (Map.Entry<Long, Byte> entry : domMap.entrySet()) {
                AdventureClusterSyncPayload.FactionInfo fi = FACTIONS.get(entry.getValue());
                if (fi != null && !fi.isCivilization()) {
                    long key = entry.getKey();
                    if (isUnscoutedDanger(dim, ChunkCoordPacker.unpackCx(key), ChunkCoordPacker.unpackCz(key))) {
                        candidateKeys.add(key);
                    }
                }
            }
        }

        var memMap = KNOWN_FACTION_MEMORY.get(dim);
        if (memMap != null) {
            for (Map.Entry<Long, AdventureClusterSyncPayload.FactionInfo> entry : memMap.entrySet()) {
                AdventureClusterSyncPayload.FactionInfo fi = entry.getValue();
                if (fi != null && !fi.isCivilization()) {
                    long key = entry.getKey();
                    if (isUnscoutedDanger(dim, ChunkCoordPacker.unpackCx(key), ChunkCoordPacker.unpackCz(key))) {
                        candidateKeys.add(key);
                    }
                }
            }
        }

        if (candidateKeys.isEmpty()) {
            List<ZoneCluster> empty = Collections.emptyList();
            CACHED_UNSCOUTED_CLUSTERS.put(dim, empty);
            return empty;
        }

        List<ZoneCluster> clusters = new ArrayList<>();
        Set<Long> visited = new HashSet<>();

        for (long startKey : candidateKeys) {
            if (visited.contains(startKey)) continue;

            Deque<Long> queue = new ArrayDeque<>();
            Set<Long> clusterKeys = new HashSet<>();
            queue.add(startKey);
            visited.add(startKey);
            clusterKeys.add(startKey);

            int startCx = ChunkCoordPacker.unpackCx(startKey);
            int startCz = ChunkCoordPacker.unpackCz(startKey);
            int minX = startCx, maxX = startCx, minZ = startCz, maxZ = startCz;
            Map<Byte, Integer> factionCounts = new HashMap<>();

            while (!queue.isEmpty()) {
                long cur = queue.poll();
                int curX = ChunkCoordPacker.unpackCx(cur);
                int curZ = ChunkCoordPacker.unpackCz(cur);
                minX = Math.min(minX, curX); maxX = Math.max(maxX, curX);
                minZ = Math.min(minZ, curZ); maxZ = Math.max(maxZ, curZ);

                AdventureClusterSyncPayload.FactionInfo curFi = getDominantFaction(dim, curX, curZ);
                if (curFi != null && !curFi.isCivilization()) {
                    factionCounts.merge(curFi.index(), 1, Integer::sum);
                }

                for (int[] d : BRIDGING_OFFSETS) {
                    long nKey = ChunkCoordPacker.pack(curX + d[0], curZ + d[1]);
                    if (!visited.contains(nKey) && candidateKeys.contains(nKey)) {
                        visited.add(nKey);
                        clusterKeys.add(nKey);
                        queue.add(nKey);
                    }
                }
            }

            AdventureClusterSyncPayload.FactionInfo bestFaction = null;
            int maxCount = -1;
            for (Map.Entry<Byte, Integer> e : factionCounts.entrySet()) {
                if (e.getValue() > maxCount) {
                    maxCount = e.getValue();
                    bestFaction = FACTIONS.get(e.getKey());
                }
            }
            clusters.add(new ZoneCluster(minX, maxX, minZ, maxZ, clusterKeys, bestFaction));
        }

        List<ZoneCluster> immutable = Collections.unmodifiableList(clusters);
        CACHED_UNSCOUTED_CLUSTERS.put(dim, immutable);
        return immutable;
    }

    public static int[] getMinimapColors(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return null;
        if (isCivilizationChunk(dim, cx, cz)) return null;

        double opacity = AdventureConfig.MAP_OVERLAY_OPACITY.get();
        if (opacity <= 0.001) return null;

        // 1. 未勘探冒险区：改用可配置柔和半透明暗幕（默认 0.45 保留地表地形轮廓）+ 清晰外边框
        if (isUnscoutedDanger(dim, cx, cz)) {
            AdventureClusterSyncPayload.FactionInfo dom = getDominantFaction(dim, cx, cz);
            String faction = (dom != null) ? dom.nameKey() : null;
            OverlayProfile profile = OverlayProfileRegistry.findProfile(dim, faction, 100.0);
            if (profile != null && !profile.showOnMinimap) return null;

            int bgRgb = profile != null ? (profile.backgroundColor & 0x00FFFFFF) : 0x100C12;
            int borderRgb = (dom != null && (dom.colorRgb() & 0xFFFFFF) != 0)
                    ? (dom.colorRgb() & 0xFFFFFF)
                    : (profile != null ? (profile.borderColor & 0x00FFFFFF) : 0xE64A35);

            int fillAlpha = Math.max(24, Math.min(255, (int) (opacity * 210)));
            int borderAlpha = Math.max(80, Math.min(255, (int) (opacity * 255 + 60)));

            int cBg = CivilXaeroChunkBandHighlightSupport.argbToXaeroHighlight((fillAlpha << 24) | bgRgb);
            int cBorder = CivilXaeroChunkBandHighlightSupport.argbToXaeroHighlight((borderAlpha << 24) | borderRgb);

            boolean northOuter = !isUnscoutedDanger(dim, cx, cz - 1);
            boolean eastOuter = !isUnscoutedDanger(dim, cx + 1, cz);
            boolean southOuter = !isUnscoutedDanger(dim, cx, cz + 1);
            boolean westOuter = !isUnscoutedDanger(dim, cx - 1, cz);

            return new int[]{
                    cBg,
                    northOuter ? cBorder : cBg,
                    eastOuter ? cBorder : cBg,
                    southOuter ? cBorder : cBg,
                    westOuter ? cBorder : cBg
            };
        }

        // 2. 已勘明派系冒险区：柔和派系半透明色块 + 清晰轮廓边框
        AdventureClusterSyncPayload.FactionInfo dom = getDominantFaction(dim, cx, cz);
        if (dom != null && !dom.isCivilization()) {
            int rgb = dom.colorRgb() & 0x00FFFFFF;
            int fillAlpha = Math.max(20, Math.min(220, (int) (opacity * 155)));
            int borderAlpha = Math.max(70, Math.min(255, (int) (opacity * 240 + 40)));

            int cBg = CivilXaeroChunkBandHighlightSupport.argbToXaeroHighlight((fillAlpha << 24) | rgb);
            int cBorder = CivilXaeroChunkBandHighlightSupport.argbToXaeroHighlight((borderAlpha << 24) | rgb);

            boolean northOuter = !sameFaction(dim, cx, cz - 1, dom);
            boolean eastOuter = !sameFaction(dim, cx + 1, cz, dom);
            boolean southOuter = !sameFaction(dim, cx, cz + 1, dom);
            boolean westOuter = !sameFaction(dim, cx - 1, cz, dom);

            return new int[]{
                    cBg,
                    northOuter ? cBorder : cBg,
                    eastOuter ? cBorder : cBg,
                    southOuter ? cBorder : cBg,
                    westOuter ? cBorder : cBg
            };
        }

        // 3. 世界终端共享情报层（柔和淡色区分于本地实时侦察）
        WorldTerminalStorage.RecordedChunkIntel intel = getTerminalChunkIntel(dim, cx, cz);
        if (intel != null) {
            int rgb = intel.colorRgb() & 0x00FFFFFF;
            int fillAlpha = Math.max(16, Math.min(140, (int) (opacity * 105)));
            int borderAlpha = Math.max(50, Math.min(200, (int) (opacity * 175 + 20)));
            int cBg = CivilXaeroChunkBandHighlightSupport.argbToXaeroHighlight((fillAlpha << 24) | rgb);
            int cBorder = CivilXaeroChunkBandHighlightSupport.argbToXaeroHighlight((borderAlpha << 24) | rgb);
            return new int[]{cBg, cBorder, cBorder, cBorder, cBorder};
        }

        return null;
    }

    private static boolean sameFaction(ResourceLocation dim, int cx, int cz,
                                       AdventureClusterSyncPayload.FactionInfo target) {
        if (isUnscoutedDanger(dim, cx, cz)) return false;
        AdventureClusterSyncPayload.FactionInfo neighbor = getDominantFaction(dim, cx, cz);
        return neighbor != null && neighbor.index() == target.index();
    }

    public static int[] getWorldMapColors(ResourceLocation dim, int cx, int cz) {
        return getMinimapColors(dim, cx, cz);
    }

    public static Component getTooltip(ResourceLocation dim, int cx, int cz) {
        if (dim == null) return null;
        if (isUnscoutedDanger(dim, cx, cz)) return null;

        AdventureClusterSyncPayload.FactionInfo dom = getDominantFaction(dim, cx, cz);
        if (dom != null && !dom.isCivilization()) {
            return Component.translatable(dom.nameKey())
                    .withStyle(Style.EMPTY.withColor(dom.colorRgb()).withBold(true));
        }

        WorldTerminalStorage.RecordedChunkIntel intel = getTerminalChunkIntel(dim, cx, cz);
        if (intel != null) {
            return Component.literal("[终端情报] " + intel.factionName() + " (第" + intel.recordedDay() + "天)")
                    .withStyle(Style.EMPTY.withColor(intel.colorRgb()));
        }
        return null;
    }

    public static void clear() {
        FACTIONS.clear();
        DIMENSION_DOMINANCE.clear();
        KNOWN_FACTION_MEMORY.clear();
        DIMENSION_TOWN_PINS.clear();
        TERMINAL_REVISION.clear();
        TERMINAL_CHUNKS.clear();
        TERMINAL_TOWNS.clear();
        TERMINAL_PINS.clear();
        TERMINAL_SUPPRESSORS.clear();
        SCOUTED_CHUNKS_BY_DIM.clear();
        REGION_SCOUT_REVISION.clear();
        DIMENSION_SYNC_REVISION.clear();
        CACHED_UNSCOUTED_CLUSTERS.clear();
        LAST_RAW_BAND_HASH.clear();
        DIRTY_DIMENSIONS.clear();
        lastScoutDim = null;
        lastScoutChunkX = Integer.MIN_VALUE;
        lastScoutChunkZ = Integer.MIN_VALUE;
    }
}
