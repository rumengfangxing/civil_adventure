package civil_adventure.terminal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 世界终端维度级持久化情报存储（SavedData）：
 * 遵循“不录入不改变”原则：
 * - 仅在玩家主动连接终端并录入本地情报时更新对应条目，附带录入天数 (recordedDay) 与录入者 (recorder)；
 * - 维护单调递增版本号 revision，供多玩家按需增量拉取（零后台 tick 网络开销）。
 */
public class WorldTerminalStorage extends SavedData {

    private static final String DATA_NAME = "civil_adventure_world_terminal";

    public record RecordedChunkIntel(
            long chunkKey,
            String factionId,
            String factionName,
            int colorRgb,
            long recordedDay,
            String recorder
    ) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("K", chunkKey);
            t.putString("F", factionId != null ? factionId : "");
            t.putString("N", factionName != null ? factionName : "");
            t.putInt("C", colorRgb);
            t.putLong("D", recordedDay);
            t.putString("R", recorder != null ? recorder : "");
            return t;
        }

        public static RecordedChunkIntel load(CompoundTag t) {
            return new RecordedChunkIntel(
                    t.getLong("K"),
                    t.getString("F"),
                    t.getString("N"),
                    t.getInt("C"),
                    t.getLong("D"),
                    t.getString("R")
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
            long recordedDay,
            String recorder
    ) {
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
            t.putLong("Day", recordedDay);
            t.putString("Recorder", recorder != null ? recorder : "");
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
                    t.getLong("Day"),
                    t.getString("Recorder")
            );
        }
    }

    private long revision = 1L;
    private final Map<Long, RecordedChunkIntel> chunks = new ConcurrentHashMap<>();
    private final Map<UUID, RecordedTownIntel> towns = new ConcurrentHashMap<>();

    public static WorldTerminalStorage get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                WorldTerminalStorage::load,
                WorldTerminalStorage::new,
                DATA_NAME
        );
    }

    public WorldTerminalStorage() {}

    public static WorldTerminalStorage load(CompoundTag tag) {
        WorldTerminalStorage st = new WorldTerminalStorage();
        st.revision = Math.max(1L, tag.getLong("Revision"));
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
        return tag;
    }

    public long getRevision() { return revision; }
    public Collection<RecordedChunkIntel> getChunks() { return Collections.unmodifiableCollection(chunks.values()); }
    public Collection<RecordedTownIntel> getTowns() { return Collections.unmodifiableCollection(towns.values()); }
    public int getChunkCount() { return chunks.size(); }
    public int getTownCount() { return towns.size(); }

    /**
     * 玩家主动录入本地情报（不录入不改变）：仅覆写本次上传的区块与城镇，并递增版本号。
     */
    public synchronized int uploadIntel(String recorder, long currentDay,
                                        List<RecordedChunkIntel> uploadedChunks,
                                        List<RecordedTownIntel> uploadedTowns) {
        int changed = 0;
        if (uploadedChunks != null) {
            for (RecordedChunkIntel c : uploadedChunks) {
                RecordedChunkIntel prev = chunks.get(c.chunkKey());
                if (prev != null
                        && Objects.equals(prev.factionId(), c.factionId())
                        && Objects.equals(prev.factionName(), c.factionName())
                        && prev.colorRgb() == c.colorRgb()) {
                    continue;
                }
                chunks.put(c.chunkKey(), new RecordedChunkIntel(
                        c.chunkKey(), c.factionId(), c.factionName(), c.colorRgb(), currentDay, recorder
                ));
                changed++;
            }
        }
        if (uploadedTowns != null) {
            for (RecordedTownIntel t : uploadedTowns) {
                RecordedTownIntel prev = towns.get(t.townId());
                if (prev != null
                        && Objects.equals(prev.name(), t.name())
                        && Objects.equals(prev.factionId(), t.factionId())
                        && prev.x() == t.x() && prev.y() == t.y() && prev.z() == t.z()
                        && prev.tier() == t.tier()
                        && Objects.equals(prev.directionName(), t.directionName())
                        && prev.anchorCount() == t.anchorCount()
                        && prev.anchorless() == t.anchorless()) {
                    continue;
                }
                towns.put(t.townId(), new RecordedTownIntel(
                        t.townId(), t.name(), t.factionId(), t.factionName(), t.colorRgb(),
                        t.x(), t.y(), t.z(), t.tier(), t.directionName(), t.anchorCount(), t.anchorless(),
                        currentDay, recorder
                ));
                changed++;
            }
        }
        if (changed > 0) {
            revision++;
            setDirty();
        }
        return changed;
    }

    public synchronized void clearAll() {
        chunks.clear();
        towns.clear();
        revision++;
        setDirty();
    }
}
