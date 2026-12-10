package civil_adventure.siege;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维度级自定义脱离结构敌对城镇/据点存储器（基于 SavedData 持久化落盘）。
 */
public class CustomTerritoryStorage extends SavedData {

    private static final String DATA_NAME = "civil_adventure_custom_territories";
    private final Map<UUID, CustomTerritoryRecord> territoriesById = new ConcurrentHashMap<>();
    private final Map<String, UUID> territoriesByName = new ConcurrentHashMap<>();

    public static CustomTerritoryStorage get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                CustomTerritoryStorage::load,
                CustomTerritoryStorage::new,
                DATA_NAME
        );
    }

    public CustomTerritoryStorage() {}

    public static CustomTerritoryStorage load(CompoundTag tag) {
        CustomTerritoryStorage storage = new CustomTerritoryStorage();
        if (tag.contains("Territories", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Territories", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CustomTerritoryRecord rec = CustomTerritoryRecord.load(list.getCompound(i));
                storage.territoriesById.put(rec.id(), rec);
                storage.territoriesByName.put(rec.name().toLowerCase(Locale.ROOT), rec.id());
            }
        }
        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (CustomTerritoryRecord rec : territoriesById.values()) {
            list.add(rec.save());
        }
        tag.put("Territories", list);
        return tag;
    }

    public synchronized void addTerritory(CustomTerritoryRecord record) {
        // [修复 CW-02] 若同一 UUID 发生改名，先清理旧名称索引，避免幽灵键残留
        CustomTerritoryRecord prevSameId = territoriesById.get(record.id());
        if (prevSameId != null) {
            String prevKey = prevSameId.name().toLowerCase(Locale.ROOT);
            territoriesByName.remove(prevKey, record.id());
        }

        String key = record.name().toLowerCase(Locale.ROOT);
        UUID oldId = territoriesByName.put(key, record.id());
        if (oldId != null && !oldId.equals(record.id())) {
            territoriesById.remove(oldId);
        }
        territoriesById.put(record.id(), record);
        setDirty();
    }

    public synchronized boolean removeTerritoryByName(String name) {
        UUID id = territoriesByName.remove(name.toLowerCase(Locale.ROOT));
        if (id != null) {
            territoriesById.remove(id);
            setDirty();
            return true;
        }
        return false;
    }

    public CustomTerritoryRecord getByName(String name) {
        UUID id = territoriesByName.get(name.toLowerCase(Locale.ROOT));
        return (id != null) ? territoriesById.get(id) : null;
    }

    public Collection<CustomTerritoryRecord> getAll() {
        return Collections.unmodifiableCollection(territoriesById.values());
    }

    /**
     * 查询覆盖指定区块的所有自定义领地
     */
    public List<CustomTerritoryRecord> getCoveringChunk(int cx, int cz) {
        List<CustomTerritoryRecord> list = new ArrayList<>();
        for (CustomTerritoryRecord rec : territoriesById.values()) {
            int centerCx = rec.center().getX() >> 4;
            int centerCz = rec.center().getZ() >> 4;
            int dx = cx - centerCx;
            int dz = cz - centerCz;
            int r = rec.radiusChunks();
            if (dx * dx + dz * dz <= r * r) {
                list.add(rec);
            }
        }
        return list;
    }
}
