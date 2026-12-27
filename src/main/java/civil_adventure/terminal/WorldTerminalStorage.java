package civil_adventure.terminal;

import civil_adventure.CivilAdventureMod;
import civil_adventure.block.SuppressorRegistry;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.faction.TownDirectionDef;
import civil_adventure.network.WorldTerminalSyncPayload;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.HostileTownRecord;
import civil_adventure.siege.HostileTownStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 世界终端维度级持久化情报存储（SavedData）：
 * 1. 服务端权威采样：客户端仅提交探索过的区块坐标，由服务端实时核验 AdventureScoreService / HostileTownStorage 后写入；
 * 2. 单调时间戳 observedTick 防回滚，且支持已肃清区块/据点的自动核销（Tombstone）；
 * 3. 分层管理领地区块、敌对据点、战术标注（含自定义文本与多玩家表情回应）与压制器实时遥测；
 * 4. 维护单调递增版本号 revision 与条目级 updatedRevision，支持按需增量下发（零后台 tick 开销）。
 */
public class WorldTerminalStorage extends SavedData {

    private static final String DATA_NAME = "civil_adventure_world_terminal";
    public static final int MAX_PINS_PER_PLAYER = 32;
    public static final int MAX_PIN_TEXT_LENGTH = 48;
    private static final int MAX_TOMBSTONES = 4096;
    private static final int MAX_CHUNKS_PER_PACKET = 8192;

    public record RecordedChunkIntel(
            long chunkKey,
            String factionId,
            String factionName,
            int colorRgb,
            long observedTick,
            long recordedDay,
            String recorder,
            long updatedRevision
    ) {
        public RecordedChunkIntel(long chunkKey, String factionId, String factionName,
                                  int colorRgb, long recordedDay, String recorder) {
            this(chunkKey, factionId, factionName, colorRgb, 0L, recordedDay, recorder, 1L);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("K", chunkKey);
            t.putString("F", factionId != null ? factionId : "");
            t.putString("N", factionName != null ? factionName : "");
            t.putInt("C", colorRgb);
            t.putLong("T", observedTick);
            t.putLong("D", recordedDay);
            t.putString("R", recorder != null ? recorder : "");
            t.putLong("V", updatedRevision);
            return t;
        }

        public static RecordedChunkIntel load(CompoundTag t) {
            return new RecordedChunkIntel(
                    t.getLong("K"),
                    t.getString("F"),
                    t.getString("N"),
                    t.getInt("C"),
                    t.getLong("T"),
                    t.getLong("D"),
                    t.getString("R"),
                    Math.max(1L, t.getLong("V"))
            );
        }
    }

    public record RecordedTownIntel(
            UUID townId,
            String name,
            String factionId,
            String factionName,
            int colorRgb,
            int x,
            int y,
            int z,
            int tier,
            String directionName,
            int anchorCount,
            boolean anchorless,
            long observedTick,
            long recordedDay,
            String recorder,
            long updatedRevision
    ) {
        public RecordedTownIntel(UUID townId, String name, String factionId, String factionName,
                                 int colorRgb, int x, int y, int z, int tier, String directionName,
                                 int anchorCount, boolean anchorless, long recordedDay, String recorder) {
            this(townId, name, factionId, factionName, colorRgb, x, y, z, tier, directionName,
                    anchorCount, anchorless, 0L, recordedDay, recorder, 1L);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", townId);
            t.putString("Name", name != null ? name : "");
            t.putString("FacId", factionId != null ? factionId : "");
            t.putString("FacName", factionName != null ? factionName : "");
            t.putInt("Color", colorRgb);
            t.putInt("X", x);
            t.putInt("Y", y);
            t.putInt("Z", z);
            t.putInt("Tier", tier);
            t.putString("Dir", directionName != null ? directionName : "");
            t.putInt("Anchors", anchorCount);
            t.putBoolean("Anchorless", anchorless);
            t.putLong("Tick", observedTick);
            t.putLong("Day", recordedDay);
            t.putString("Recorder", recorder != null ? recorder : "");
            t.putLong("Rev", updatedRevision);
            return t;
        }

        public static RecordedTownIntel load(CompoundTag t) {
            UUID id = t.hasUUID("Id") ? t.getUUID("Id") : UUID.randomUUID();
            return new RecordedTownIntel(
                    id,
                    t.getString("Name"),
                    t.getString("FacId"),
                    t.getString("FacName"),
                    t.getInt("Color"),
                    t.getInt("X"),
                    t.getInt("Y"),
                    t.getInt("Z"),
                    Math.max(1, t.getInt("Tier")),
                    t.getString("Dir"),
                    t.getInt("Anchors"),
                    t.getBoolean("Anchorless"),
                    t.getLong("Tick"),
                    t.getLong("Day"),
                    t.getString("Recorder"),
                    Math.max(1L, t.getLong("Rev"))
            );
        }
    }

    public record ReactionSummary(String iconId, int count, boolean reactedByMe) {}

    public record TacticalPinView(
            UUID pinId,
            int x,
            int y,
            int z,
            String iconId,
            String text,
            UUID authorUuid,
            String authorName,
            long createdDay,
            List<ReactionSummary> reactions
    ) {
        public int totalReactions() {
            int sum = 0;
            for (ReactionSummary r : reactions) sum += r.count();
            return sum;
        }
    }

    public record SuppressorTelemetry(
            int x,
            int y,
            int z,
            int radiusBlocks,
            int jammedBuffCount,
            boolean blockSpread
    ) {}

    public static final class TacticalPin {
        public final UUID pinId;
        public final int x;
        public final int y;
        public final int z;
        public String iconId;
        public String text;
        public final UUID authorUuid;
        public final String authorName;
        public final long createdDay;
        public long updatedRevision;
        public final Map<String, Set<UUID>> reactions = new LinkedHashMap<>();

        public TacticalPin(UUID pinId, int x, int y, int z, String iconId, String text,
                           UUID authorUuid, String authorName, long createdDay, long updatedRevision) {
            this.pinId = pinId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.iconId = TacticalPinIcons.getOrDefault(iconId).id();
            this.text = sanitizeText(text);
            this.authorUuid = authorUuid;
            this.authorName = authorName != null ? authorName : "Player";
            this.createdDay = createdDay;
            this.updatedRevision = updatedRevision;
        }

        public TacticalPinView toView(UUID viewerUuid) {
            List<ReactionSummary> list = new ArrayList<>();
            for (Map.Entry<String, Set<UUID>> e : reactions.entrySet()) {
                if (e.getValue() != null && !e.getValue().isEmpty()) {
                    list.add(new ReactionSummary(
                            e.getKey(),
                            e.getValue().size(),
                            viewerUuid != null && e.getValue().contains(viewerUuid)
                    ));
                }
            }
            return new TacticalPinView(pinId, x, y, z, iconId, text, authorUuid, authorName, createdDay, list);
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", pinId);
            t.putInt("X", x);
            t.putInt("Y", y);
            t.putInt("Z", z);
            t.putString("Icon", iconId);
            t.putString("Text", text);
            t.putUUID("Author", authorUuid);
            t.putString("AuthorName", authorName);
            t.putLong("Day", createdDay);
            t.putLong("Rev", updatedRevision);
            CompoundTag rTag = new CompoundTag();
            for (Map.Entry<String, Set<UUID>> e : reactions.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                ListTag uList = new ListTag();
                for (UUID u : e.getValue()) {
                    uList.add(StringTag.valueOf(u.toString()));
                }
                rTag.put(e.getKey(), uList);
            }
            t.put("Reactions", rTag);
            return t;
        }

        public static TacticalPin load(CompoundTag t) {
            UUID id = t.hasUUID("Id") ? t.getUUID("Id") : UUID.randomUUID();
            UUID author = t.hasUUID("Author") ? t.getUUID("Author") : new UUID(0L, 0L);
            TacticalPin pin = new TacticalPin(
                    id, t.getInt("X"), t.getInt("Y"), t.getInt("Z"),
                    t.getString("Icon"), t.getString("Text"),
                    author, t.getString("AuthorName"),
                    t.getLong("Day"), Math.max(1L, t.getLong("Rev"))
            );
            if (t.contains("Reactions", Tag.TAG_COMPOUND)) {
                CompoundTag rTag = t.getCompound("Reactions");
                for (String key : rTag.getAllKeys()) {
                    if (!TacticalPinIcons.isValid(key)) continue;
                    ListTag uList = rTag.getList(key, Tag.TAG_STRING);
                    Set<UUID> set = new LinkedHashSet<>();
                    for (int i = 0; i < uList.size(); i++) {
                        try {
                            set.add(UUID.fromString(uList.getString(i)));
                        } catch (IllegalArgumentException ignored) {}
                    }
                    if (!set.isEmpty()) {
                        pin.reactions.put(key, set);
                    }
                }
            }
            return pin;
        }
    }

    private long revision = 1L;
    private long minIncrementalRevision = 1L;
    private final Map<Long, RecordedChunkIntel> chunks = new ConcurrentHashMap<>();
    private final Map<UUID, RecordedTownIntel> towns = new ConcurrentHashMap<>();
    private final Map<UUID, TacticalPin> pins = new ConcurrentHashMap<>();

    // 增量同步墓碑表（记录删除发生时的版本号）
    private final Map<Long, Long> removedChunks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> removedTowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> removedPins = new ConcurrentHashMap<>();

    public static WorldTerminalStorage get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                WorldTerminalStorage::load,
                WorldTerminalStorage::new,
                DATA_NAME
        );
    }

    public WorldTerminalStorage() {}

    public static String sanitizeText(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (cleaned.length() > MAX_PIN_TEXT_LENGTH) {
            cleaned = cleaned.substring(0, MAX_PIN_TEXT_LENGTH);
        }
        return cleaned;
    }

    public static WorldTerminalStorage load(CompoundTag tag) {
        WorldTerminalStorage st = new WorldTerminalStorage();
        st.revision = Math.max(1L, tag.getLong("Revision"));
        st.minIncrementalRevision = st.revision; // 重启后首拉走全量，避免墓碑未持久化导致丢删
        if (tag.contains("Chunks", Tag.TAG_LIST)) {
            ListTag cl = tag.getList("Chunks", Tag.TAG_COMPOUND);
            for (int i = 0; i < cl.size(); i++) {
                RecordedChunkIntel rec = RecordedChunkIntel.load(cl.getCompound(i));
                st.chunks.put(rec.chunkKey(), rec);
            }
        }
        if (tag.contains("Towns", Tag.TAG_LIST)) {
            ListTag tl = tag.getList("Towns", Tag.TAG_COMPOUND);
            for (int i = 0; i < tl.size(); i++) {
                RecordedTownIntel rec = RecordedTownIntel.load(tl.getCompound(i));
                st.towns.put(rec.townId(), rec);
            }
        }
        if (tag.contains("Pins", Tag.TAG_LIST)) {
            ListTag pl = tag.getList("Pins", Tag.TAG_COMPOUND);
            for (int i = 0; i < pl.size(); i++) {
                TacticalPin pin = TacticalPin.load(pl.getCompound(i));
                st.pins.put(pin.pinId, pin);
            }
        }
        return st;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putLong("Revision", revision);
        ListTag cl = new ListTag();
        for (RecordedChunkIntel c : chunks.values()) {
            cl.add(c.save());
        }
        tag.put("Chunks", cl);
        ListTag tl = new ListTag();
        for (RecordedTownIntel t : towns.values()) {
            tl.add(t.save());
        }
        tag.put("Towns", tl);
        ListTag pl = new ListTag();
        for (TacticalPin p : pins.values()) {
            pl.add(p.save());
        }
        tag.put("Pins", pl);
        return tag;
    }

    public long getRevision() { return revision; }
    public Collection<RecordedChunkIntel> getChunks() { return Collections.unmodifiableCollection(chunks.values()); }
    public Collection<RecordedTownIntel> getTowns() { return Collections.unmodifiableCollection(towns.values()); }
    public Collection<TacticalPin> getPins() { return Collections.unmodifiableCollection(pins.values()); }
    public int getChunkCount() { return chunks.size(); }
    public int getTownCount() { return towns.size(); }
    public int getPinCount() { return pins.size(); }

    /**
     * 服务端权威采样上传：
     * 客户端仅提交自己探索过的区块坐标列表，服务端实时核验 AdventureScoreService 与 HostileTownStorage，
     * 严格按 observedTick 单调递增更新，并自动核销已肃清的旧区块与已坍塌据点。
     */
    public synchronized int uploadScoutedChunks(ServerLevel level, ServerPlayer player, Collection<Long> scoutedChunkKeys) {
        if (level == null || player == null || scoutedChunkKeys == null || scoutedChunkKeys.isEmpty()) {
            return 0;
        }
        AdventureScoreService scoreService = CivilAdventureMod.getScoreService();
        HostileTownStorage townStorage = HostileTownStorage.get(level);
        long nowTick = level.getGameTime();
        long currentDay = level.getDayTime() / 24000L;
        String recorder = player.getName().getString();
        long nextRev = revision + 1L;

        int changed = 0;
        Set<Long> uniqueChunks = new HashSet<>(scoutedChunkKeys);

        // 1. 权威核验每个已探索区块的当前领地归属
        if (scoreService != null) {
            for (long chunkKey : uniqueChunks) {
                int cx = ChunkCoordPacker.unpackCx(chunkKey);
                int cz = ChunkCoordPacker.unpackCz(chunkKey);
                BlockPos center = new BlockPos((cx << 4) + 8, 64, (cz << 4) + 8);
                MacroCluster cluster = scoreService.getClusterAt(level, center);
                FactionDefinition dom = (cluster != null && cluster.hasDominance()) ? cluster.getDominantFaction() : null;

                RecordedChunkIntel prev = chunks.get(chunkKey);
                if (prev != null && nowTick < prev.observedTick()) {
                    continue;
                }

                if (dom != null && !dom.isCivilization()) {
                    String facId = dom.id().toString();
                    String facName = dom.getDisplayName();
                    int color = dom.colorRgb();
                    if (prev == null
                            || !Objects.equals(prev.factionId(), facId)
                            || !Objects.equals(prev.factionName(), facName)
                            || prev.colorRgb() != color) {
                        chunks.put(chunkKey, new RecordedChunkIntel(
                                chunkKey, facId, facName, color, nowTick, currentDay, recorder, nextRev
                        ));
                        removedChunks.remove(chunkKey);
                        changed++;
                    }
                } else if (prev != null && level.getChunkSource().getChunkNow(cx, cz) != null) {
                    // 仅当该区块当前已加载且服务端实测无敌对统治时，才核销陈旧色块；未加载区块绝不误删
                    chunks.remove(chunkKey);
                    removedChunks.put(chunkKey, nextRev);
                    changed++;
                }
            }
        }

        // 2. 权威核验覆盖这些侦察区块（含周围 4 区块视野内）的敌对据点
        Set<UUID> liveTownIds = new HashSet<>();
        for (HostileTownRecord town : townStorage.getActiveTowns()) {
            liveTownIds.add(town.id());
            int tcx = town.epicenter().getX() >> 4;
            int tcz = town.epicenter().getZ() >> 4;
            if (!isNearAnyScoutedChunk(tcx, tcz, uniqueChunks, 4)) continue;

            RecordedTownIntel prev = towns.get(town.id());
            if (prev != null && nowTick < prev.observedTick()) continue;

            FactionDefinition fac = FactionRegistry.getById(town.factionId());
            String facName = fac != null ? fac.getDisplayName() : town.factionId().getPath();
            int color = fac != null ? fac.colorRgb() : 0xE53935;
            String dirName = town.directionId();
            if (fac != null && !dirName.isEmpty()) {
                TownDirectionDef dir = fac.getTownDirection(dirName);
                if (dir != null) dirName = dir.displayName();
            }

            if (prev == null
                    || !Objects.equals(prev.name(), town.name())
                    || !Objects.equals(prev.factionId(), town.factionId().toString())
                    || prev.x() != town.epicenter().getX()
                    || prev.y() != town.epicenter().getY()
                    || prev.z() != town.epicenter().getZ()
                    || prev.tier() != town.tier()
                    || !Objects.equals(prev.directionName(), dirName)
                    || prev.anchorCount() != town.anchors().size()
                    || prev.anchorless() != town.anchorlessManaged()) {
                towns.put(town.id(), new RecordedTownIntel(
                        town.id(), town.name(), town.factionId().toString(), facName, color,
                        town.epicenter().getX(), town.epicenter().getY(), town.epicenter().getZ(),
                        town.tier(), dirName, town.anchors().size(), town.anchorlessManaged(),
                        nowTick, currentDay, recorder, nextRev
                ));
                removedTowns.remove(town.id());
                changed++;
            }
        }

        // 核销侦察范围内已经坍塌的历史据点
        Iterator<Map.Entry<UUID, RecordedTownIntel>> tIt = towns.entrySet().iterator();
        while (tIt.hasNext()) {
            Map.Entry<UUID, RecordedTownIntel> entry = tIt.next();
            RecordedTownIntel rec = entry.getValue();
            if (liveTownIds.contains(rec.townId())) continue;
            if (isNearAnyScoutedChunk(rec.x() >> 4, rec.z() >> 4, uniqueChunks, 4)) {
                tIt.remove();
                removedTowns.put(rec.townId(), nextRev);
                changed++;
            }
        }

        if (changed > 0) {
            revision = nextRev;
            pruneTombstonesIfNeeded();
            setDirty();
        }
        return changed;
    }

    private static boolean isNearAnyScoutedChunk(int tcx, int tcz, Set<Long> scouted, int radiusChunks) {
        for (int dx = -radiusChunks; dx <= radiusChunks; dx++) {
            for (int dz = -radiusChunks; dz <= radiusChunks; dz++) {
                if (scouted.contains(ChunkCoordPacker.pack(tcx + dx, tcz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    public synchronized boolean dismissStaleTown(ServerLevel level, UUID townId) {
        if (townId == null || !towns.containsKey(townId)) return false;
        // 仅允许核销在服务端已经不再活跃的陈旧据点，活跃据点不能被手删
        if (HostileTownStorage.get(level).getById(townId) != null) {
            return false;
        }
        long nextRev = revision + 1L;
        towns.remove(townId);
        removedTowns.put(townId, nextRev);
        revision = nextRev;
        pruneTombstonesIfNeeded();
        setDirty();
        return true;
    }

    public synchronized TacticalPin addOrEditPin(ServerLevel level, ServerPlayer player,
                                                 UUID pinId, int x, int y, int z,
                                                 String iconId, String text) {
        if (player == null) return null;
        String validIcon = TacticalPinIcons.getOrDefault(iconId).id();
        String cleanedText = sanitizeText(text);
        long nextRev = revision + 1L;

        if (pinId != null && pins.containsKey(pinId)) {
            TacticalPin existing = pins.get(pinId);
            if (!existing.authorUuid.equals(player.getUUID()) && !player.hasPermissions(2)) {
                return null;
            }
            existing.iconId = validIcon;
            existing.text = cleanedText;
            existing.updatedRevision = nextRev;
            revision = nextRev;
            setDirty();
            return existing;
        }

        // 单人上限护栏
        long owned = pins.values().stream().filter(p -> p.authorUuid.equals(player.getUUID())).count();
        if (owned >= MAX_PINS_PER_PLAYER && !player.hasPermissions(2)) {
            return null;
        }

        UUID newId = UUID.randomUUID();
        long day = level.getDayTime() / 24000L;
        TacticalPin pin = new TacticalPin(
                newId, x, y, z, validIcon, cleanedText,
                player.getUUID(), player.getName().getString(), day, nextRev
        );
        pins.put(newId, pin);
        removedPins.remove(newId);
        revision = nextRev;
        setDirty();
        return pin;
    }

    public synchronized boolean deletePin(ServerPlayer player, UUID pinId) {
        if (player == null || pinId == null) return false;
        TacticalPin existing = pins.get(pinId);
        if (existing == null) return false;
        if (!existing.authorUuid.equals(player.getUUID()) && !player.hasPermissions(2)) {
            return false;
        }
        long nextRev = revision + 1L;
        pins.remove(pinId);
        removedPins.put(pinId, nextRev);
        revision = nextRev;
        pruneTombstonesIfNeeded();
        setDirty();
        return true;
    }

    public synchronized boolean toggleReaction(ServerPlayer player, UUID pinId, String iconId) {
        if (player == null || pinId == null || !TacticalPinIcons.isValid(iconId)) return false;
        TacticalPin pin = pins.get(pinId);
        if (pin == null) return false;

        Set<UUID> voters = pin.reactions.computeIfAbsent(iconId, k -> new LinkedHashSet<>());
        if (!voters.add(player.getUUID())) {
            voters.remove(player.getUUID());
            if (voters.isEmpty()) {
                pin.reactions.remove(iconId);
            }
        }
        long nextRev = revision + 1L;
        pin.updatedRevision = nextRev;
        revision = nextRev;
        setDirty();
        return true;
    }

    public synchronized void clearAll() {
        chunks.clear();
        towns.clear();
        pins.clear();
        removedChunks.clear();
        removedTowns.clear();
        removedPins.clear();
        revision++;
        minIncrementalRevision = revision;
        setDirty();
    }

    private void pruneTombstonesIfNeeded() {
        if (removedChunks.size() + removedTowns.size() + removedPins.size() > MAX_TOMBSTONES) {
            removedChunks.clear();
            removedTowns.clear();
            removedPins.clear();
            minIncrementalRevision = revision;
        }
    }

    /**
     * 构建下发给指定玩家的同步包：
     * - 版本号未变且不要求强制全量：返回仅 ~30 字节的空更新包（但仍携带实时压制器遥测）；
     * - 支持增量：仅发 updatedRevision > clientRevision 的条目与墓碑；
     * - 首次连接或墓碑过期：发字典压缩后的全量快照。
     */
    public synchronized WorldTerminalSyncPayload buildSyncPayload(
            ServerLevel level, ServerPlayer viewer, BlockPos terminalPos,
            long clientRevision, boolean openScreen) {
        List<WorldTerminalSyncPayload> pages = buildSyncPayloads(level, viewer, terminalPos, clientRevision, openScreen);
        return pages.get(0);
    }

    /**
     * 分页构建下发给指定玩家的同步包列表（每包上限 8192 区块，防止大存档全量同步超出 1MB 协议上限）。
     * 首页 fullSync=true 重置本地缓存，后续页 fullSync=false 追加合并，末页携带 openScreen 标记。
     */
    public synchronized List<WorldTerminalSyncPayload> buildSyncPayloads(
            ServerLevel level, ServerPlayer viewer, BlockPos terminalPos,
            long clientRevision, boolean openScreen) {
        ResourceLocation dim = level.dimension().location();
        UUID viewerUuid = viewer != null ? viewer.getUUID() : null;

        List<SuppressorTelemetry> suppressors = new ArrayList<>();
        for (SuppressorRegistry.ActiveJammer j : SuppressorRegistry.getAllInDimension(level)) {
            suppressors.add(new SuppressorTelemetry(
                    j.pos().getX(), j.pos().getY(), j.pos().getZ(),
                    j.radiusBlocks(), j.jammedBuffIds().size(), j.blockSpread()
            ));
        }

        if (!openScreen && clientRevision == revision && clientRevision >= minIncrementalRevision) {
            return List.of(new WorldTerminalSyncPayload(
                    dim, terminalPos, revision, false, false, false,
                    List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), suppressors
            ));
        }

        boolean fullSync = (clientRevision <= 0L || clientRevision < minIncrementalRevision || clientRevision > revision);
        if (fullSync) {
            List<RecordedChunkIntel> allChunks = new ArrayList<>(chunks.values());
            List<RecordedTownIntel> allTowns = new ArrayList<>(towns.values());
            List<TacticalPinView> pinViews = new ArrayList<>(pins.size());
            for (TacticalPin p : pins.values()) pinViews.add(p.toView(viewerUuid));

            if (allChunks.size() <= MAX_CHUNKS_PER_PACKET) {
                return List.of(new WorldTerminalSyncPayload(
                        dim, terminalPos, revision, openScreen, true, true,
                        allChunks, List.of(), allTowns, List.of(), pinViews, List.of(), suppressors
                ));
            }

            List<WorldTerminalSyncPayload> pages = new ArrayList<>();
            int total = allChunks.size();
            for (int start = 0; start < total; start += MAX_CHUNKS_PER_PACKET) {
                int end = Math.min(total, start + MAX_CHUNKS_PER_PACKET);
                boolean first = (start == 0);
                boolean last = (end >= total);
                pages.add(new WorldTerminalSyncPayload(
                        dim, terminalPos, revision,
                        last && openScreen, true, first,
                        new ArrayList<>(allChunks.subList(start, end)), List.of(),
                        first ? allTowns : List.of(), List.of(),
                        first ? pinViews : List.of(), List.of(),
                        suppressors
                ));
            }
            return pages;
        }

        // 真正增量下发
        List<RecordedChunkIntel> deltaChunks = new ArrayList<>();
        for (RecordedChunkIntel c : chunks.values()) {
            if (c.updatedRevision() > clientRevision) deltaChunks.add(c);
        }
        List<Long> delChunks = new ArrayList<>();
        for (Map.Entry<Long, Long> e : removedChunks.entrySet()) {
            if (e.getValue() > clientRevision) delChunks.add(e.getKey());
        }

        List<RecordedTownIntel> deltaTowns = new ArrayList<>();
        for (RecordedTownIntel t : towns.values()) {
            if (t.updatedRevision() > clientRevision) deltaTowns.add(t);
        }
        List<UUID> delTowns = new ArrayList<>();
        for (Map.Entry<UUID, Long> e : removedTowns.entrySet()) {
            if (e.getValue() > clientRevision) delTowns.add(e.getKey());
        }

        List<TacticalPinView> deltaPins = new ArrayList<>();
        for (TacticalPin p : pins.values()) {
            if (p.updatedRevision > clientRevision) deltaPins.add(p.toView(viewerUuid));
        }
        List<UUID> delPins = new ArrayList<>();
        for (Map.Entry<UUID, Long> e : removedPins.entrySet()) {
            if (e.getValue() > clientRevision) delPins.add(e.getKey());
        }

        if (deltaChunks.size() <= MAX_CHUNKS_PER_PACKET) {
            return List.of(new WorldTerminalSyncPayload(
                    dim, terminalPos, revision, openScreen, true, false,
                    deltaChunks, delChunks, deltaTowns, delTowns, deltaPins, delPins, suppressors
            ));
        }
        List<WorldTerminalSyncPayload> pages = new ArrayList<>();
        int total = deltaChunks.size();
        for (int start = 0; start < total; start += MAX_CHUNKS_PER_PACKET) {
            int end = Math.min(total, start + MAX_CHUNKS_PER_PACKET);
            boolean first = (start == 0);
            boolean last = (end >= total);
            pages.add(new WorldTerminalSyncPayload(
                    dim, terminalPos, revision,
                    last && openScreen, true, false,
                    new ArrayList<>(deltaChunks.subList(start, end)), first ? delChunks : List.of(),
                    first ? deltaTowns : List.of(), first ? delTowns : List.of(),
                    first ? deltaPins : List.of(), first ? delPins : List.of(),
                    suppressors
            ));
        }
        return pages;
    }
}
