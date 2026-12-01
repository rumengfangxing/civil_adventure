package civil_adventure.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dimension-level SavedData persisting living city cores for "one city, one core"
 * enforcement (e.g. in fib_dimensions:frozen_land_dimension).
 */
public class CityWorldCityStorage extends SavedData {

    private static final String DATA_NAME = "civil_adventure_cityworld_cores";

    public static final class CityCoreRecord {
        private final UUID territoryId;
        private BlockPos corePos;
        private int minGx;
        private int maxGx;
        private int minGz;
        private int maxGz;
        private int radiusChunks;
        private boolean hasCenterCandidate;

        public CityCoreRecord(
                UUID territoryId,
                BlockPos corePos,
                int minGx,
                int maxGx,
                int minGz,
                int maxGz,
                int radiusChunks,
                boolean hasCenterCandidate
        ) {
            this.territoryId = territoryId;
            this.corePos = corePos;
            this.minGx = minGx;
            this.maxGx = maxGx;
            this.minGz = minGz;
            this.maxGz = maxGz;
            this.radiusChunks = Math.max(4, radiusChunks);
            this.hasCenterCandidate = hasCenterCandidate;
        }

        public UUID territoryId() { return territoryId; }
        public BlockPos corePos() { return corePos; }
        public int minGx() { return minGx; }
        public int maxGx() { return maxGx; }
        public int minGz() { return minGz; }
        public int maxGz() { return maxGz; }
        public int radiusChunks() { return radiusChunks; }
        public boolean hasCenterCandidate() { return hasCenterCandidate; }

        public void expandWithDistrict(int gx, int gz) {
            if (gx < minGx) minGx = gx;
            if (gx > maxGx) maxGx = gx;
            if (gz < minGz) minGz = gz;
            if (gz > maxGz) maxGz = gz;

            int centerCx = corePos.getX() >> 4;
            int centerCz = corePos.getZ() >> 4;
            int maxDx = Math.max(Math.abs((minGx * 4) - centerCx), Math.abs((maxGx * 4 + 3) - centerCx));
            int maxDz = Math.max(Math.abs((minGz * 4) - centerCz), Math.abs((maxGz * 4 + 3) - centerCz));
            this.radiusChunks = Math.max(4, (int) Math.ceil(Math.sqrt(maxDx * maxDx + maxDz * maxDz)) + 2);
        }

        public void setCorePos(BlockPos pos, boolean centerCandidate) {
            this.corePos = pos;
            this.hasCenterCandidate = centerCandidate;
        }

        public boolean matchesDistrict(int gx, int gz, int mergeDistanceChunks) {
            if (gx >= minGx - 2 && gx <= maxGx + 2 && gz >= minGz - 2 && gz <= maxGz + 2) {
                return true;
            }
            int distCenterCx = gx * 4 + 2;
            int distCenterCz = gz * 4 + 2;
            int coreCx = corePos.getX() >> 4;
            int coreCz = corePos.getZ() >> 4;
            int dx = distCenterCx - coreCx;
            int dz = distCenterCz - coreCz;
            return (dx * dx + dz * dz) <= (mergeDistanceChunks * mergeDistanceChunks);
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("TerritoryId", territoryId);
            tag.putInt("X", corePos.getX());
            tag.putInt("Y", corePos.getY());
            tag.putInt("Z", corePos.getZ());
            tag.putInt("MinGx", minGx);
            tag.putInt("MaxGx", maxGx);
            tag.putInt("MinGz", minGz);
            tag.putInt("MaxGz", maxGz);
            tag.putInt("RadiusChunks", radiusChunks);
            tag.putBoolean("HasCenterCandidate", hasCenterCandidate);
            return tag;
        }

        public static CityCoreRecord load(CompoundTag tag) {
            UUID id = tag.hasUUID("TerritoryId") ? tag.getUUID("TerritoryId") : UUID.randomUUID();
            BlockPos pos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
            return new CityCoreRecord(
                    id,
                    pos,
                    tag.getInt("MinGx"),
                    tag.getInt("MaxGx"),
                    tag.getInt("MinGz"),
                    tag.getInt("MaxGz"),
                    tag.getInt("RadiusChunks"),
                    tag.getBoolean("HasCenterCandidate")
            );
        }
    }

    private final Map<UUID, CityCoreRecord> cores = new ConcurrentHashMap<>();

    public static CityWorldCityStorage get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                CityWorldCityStorage::load,
                CityWorldCityStorage::new,
                DATA_NAME
        );
    }

    public CityWorldCityStorage() {}

    public static CityWorldCityStorage load(CompoundTag tag) {
        CityWorldCityStorage storage = new CityWorldCityStorage();
        if (tag.contains("Cores", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Cores", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CityCoreRecord rec = CityCoreRecord.load(list.getCompound(i));
                storage.cores.put(rec.territoryId(), rec);
            }
        }
        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (CityCoreRecord rec : cores.values()) {
            list.add(rec.save());
        }
        tag.put("Cores", list);
        return tag;
    }

    public Collection<CityCoreRecord> getAllCores() {
        return Collections.unmodifiableCollection(cores.values());
    }

    @Nullable
    public CityCoreRecord findMatchingCore(int gx, int gz, int mergeDistanceChunks) {
        for (CityCoreRecord rec : cores.values()) {
            if (rec.matchesDistrict(gx, gz, mergeDistanceChunks)) {
                return rec;
            }
        }
        return null;
    }

    public void putCore(CityCoreRecord rec) {
        cores.put(rec.territoryId(), rec);
        setDirty();
    }

    public void markModified() {
        setDirty();
    }
}
