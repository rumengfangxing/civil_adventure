package civil_adventure.siege;

import civil_adventure.cluster.MacroCluster;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 维度级敌对城镇持久化存储（SavedData）。
 * 记录已确立的活跃敌对城镇与历史已攻克数量，支持按聚类多钉查询、按名称/半径查询。
 */
public class HostileTownStorage extends SavedData {

    private static final String DATA_NAME = "civil_adventure_hostile_towns";
    private final Map<UUID, HostileTownRecord> activeTowns = new ConcurrentHashMap<>();
    private final AtomicInteger nextSequence = new AtomicInteger(1);
    private int conqueredCount = 0;

    public static HostileTownStorage get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                HostileTownStorage::load,
                HostileTownStorage::new,
                DATA_NAME
        );
    }

    public HostileTownStorage() {}

    public static HostileTownStorage load(CompoundTag tag) {
        HostileTownStorage storage = new HostileTownStorage();
        storage.nextSequence.set(Math.max(1, tag.getInt("NextSequence")));
        storage.conqueredCount = Math.max(0, tag.getInt("ConqueredCount"));
        if (tag.contains("Towns", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Towns", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                HostileTownRecord rec = HostileTownRecord.load(list.getCompound(i));
                storage.activeTowns.put(rec.id(), rec);
            }
        }
        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("NextSequence", nextSequence.get());
        tag.putInt("ConqueredCount", conqueredCount);
        ListTag list = new ListTag();
        for (HostileTownRecord rec : activeTowns.values()) {
            list.add(rec.save());
        }
        tag.put("Towns", list);
        return tag;
    }

    public int nextTownNumber() {
        int n = nextSequence.getAndIncrement();
        setDirty();
        return n;
    }

    public synchronized void putTown(HostileTownRecord record) {
        activeTowns.put(record.id(), record);
        setDirty();
    }

    public synchronized HostileTownRecord removeTown(UUID id) {
        HostileTownRecord removed = activeTowns.remove(id);
        if (removed != null) {
            setDirty();
        }
        return removed;
    }

    public synchronized HostileTownRecord markConquered(UUID id) {
        HostileTownRecord removed = activeTowns.remove(id);
        if (removed != null) {
            conqueredCount++;
            setDirty();
        }
        return removed;
    }

    public HostileTownRecord getById(UUID id) {
        return activeTowns.get(id);
    }

    public HostileTownRecord findByName(String name) {
        if (name == null || name.isEmpty()) return null;
        for (HostileTownRecord rec : activeTowns.values()) {
            if (rec.name().equalsIgnoreCase(name)) return rec;
        }
        return null;
    }

    public Collection<HostileTownRecord> getActiveTowns() {
        return Collections.unmodifiableCollection(activeTowns.values());
    }

    public int getConqueredCount() {
        return conqueredCount;
    }

    /**
     * 获取钉在指定宏观冒险区聚类上的所有同派系敌对城镇（支持连片冒险区多钉同时生效）。
     */
    public List<HostileTownRecord> getTownsInCluster(MacroCluster cluster, ResourceLocation factionId) {
        if (cluster == null || factionId == null || activeTowns.isEmpty()) return List.of();
        List<HostileTownRecord> result = new ArrayList<>();
        for (HostileTownRecord rec : activeTowns.values()) {
            if (!rec.factionId().equals(factionId)) continue;
            if (cluster.containsBlock(rec.epicenter())) {
                result.add(rec);
            }
        }
        return result;
    }

    /**
     * 获取指定坐标半径范围内的所有活跃敌对城镇（供压制器侦测与死亡计分使用）。
     */
    public List<HostileTownRecord> getTownsNear(BlockPos pos, double radiusBlocks) {
        if (pos == null || activeTowns.isEmpty()) return List.of();
        double r2 = radiusBlocks * radiusBlocks;
        List<HostileTownRecord> result = new ArrayList<>();
        for (HostileTownRecord rec : activeTowns.values()) {
            if (rec.epicenter().distSqr(pos) <= r2) {
                result.add(rec);
            }
        }
        result.sort(Comparator.comparingDouble(r -> r.epicenter().distSqr(pos)));
        return result;
    }

    /**
     * 查找最接近指定坐标且同派系的活跃敌对城镇。
     */
    public HostileTownRecord findNearest(ResourceLocation factionId, BlockPos pos, double maxDistBlocks) {
        HostileTownRecord best = null;
        double bestDistSqr = maxDistBlocks * maxDistBlocks;
        for (HostileTownRecord rec : activeTowns.values()) {
            if (factionId != null && !rec.factionId().equals(factionId)) continue;
            double d2 = rec.epicenter().distSqr(pos);
            if (d2 <= bestDistSqr) {
                bestDistSqr = d2;
                best = rec;
            }
        }
        return best;
    }
}
