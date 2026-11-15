package civil_adventure.federation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 服务器/世界级联邦与市政方碑持久化存储器（基于 SavedData 落盘）。
 */
public class FederationStorage extends SavedData {

    private static final String DATA_NAME = "civil_adventure_federations";

    private final Map<UUID, FederationRecord> federationsById = new ConcurrentHashMap<>();
    private final Map<UUID, TownHallRecord> townsById = new ConcurrentHashMap<>();
    private final Map<String, UUID> townPosIndex = new ConcurrentHashMap<>();

    public static FederationStorage get(ServerLevel level) {
        ServerLevel overworld = level.getServer().overworld();
        return overworld.getDataStorage().computeIfAbsent(
                FederationStorage::load,
                FederationStorage::new,
                DATA_NAME
        );
    }

    public FederationStorage() {}

    public static FederationStorage load(CompoundTag tag) {
        FederationStorage storage = new FederationStorage();

        if (tag.contains("Towns", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Towns", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                TownHallRecord town = TownHallRecord.load(list.getCompound(i));
                storage.townsById.put(town.getId(), town);
                storage.townPosIndex.put(posKey(town.getDimension(), town.getPos()), town.getId());
            }
        }

        if (tag.contains("Federations", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Federations", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                FederationRecord fed = FederationRecord.load(list.getCompound(i));
                storage.federationsById.put(fed.getId(), fed);
            }
        }

        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag townList = new ListTag();
        for (TownHallRecord town : townsById.values()) {
            townList.add(town.save());
        }
        tag.put("Towns", townList);

        ListTag fedList = new ListTag();
        for (FederationRecord fed : federationsById.values()) {
            fedList.add(fed.save());
        }
        tag.put("Federations", fedList);

        return tag;
    }

    // ── 城镇操作 ─────────────────────────────────────────────────────────────

    public synchronized void registerOrUpdateTown(TownHallRecord town) {
        townsById.put(town.getId(), town);
        townPosIndex.put(posKey(town.getDimension(), town.getPos()), town.getId());
        setDirty();
    }

    public synchronized void removeTown(UUID townId) {
        TownHallRecord town = townsById.remove(townId);
        if (town != null) {
            townPosIndex.remove(posKey(town.getDimension(), town.getPos()));
            if (town.getFederationId() != null) {
                leaveFederation(townId);
            }
            setDirty();
        }
    }

    public TownHallRecord getTown(UUID townId) {
        return townsById.get(townId);
    }

    public TownHallRecord getTownAt(ResourceKey<Level> dim, BlockPos pos) {
        UUID id = townPosIndex.get(posKey(dim, pos));
        return id != null ? townsById.get(id) : null;
    }

    public Collection<TownHallRecord> getAllTowns() {
        return Collections.unmodifiableCollection(townsById.values());
    }

    // ── 联邦操作 ─────────────────────────────────────────────────────────────

    public synchronized FederationRecord createFederation(String name, UUID leaderUuid, String leaderName, UUID initialTownId) {
        UUID fedId = UUID.randomUUID();
        FederationRecord fed = new FederationRecord(fedId, name, leaderUuid, leaderName);
        if (initialTownId != null) {
            fed.addMember(initialTownId);
            TownHallRecord town = townsById.get(initialTownId);
            if (town != null) {
                town.setFederationId(fedId);
            }
        }
        federationsById.put(fedId, fed);
        setDirty();
        return fed;
    }

    public synchronized boolean joinFederation(UUID fedId, UUID townId) {
        FederationRecord fed = federationsById.get(fedId);
        TownHallRecord town = townsById.get(townId);
        if (fed == null || town == null) return false;

        // 如果旧城镇已加入其它联邦，先退出
        if (town.getFederationId() != null && !town.getFederationId().equals(fedId)) {
            leaveFederation(townId);
        }

        fed.addMember(townId);
        town.setFederationId(fedId);
        setDirty();
        return true;
    }

    public synchronized boolean leaveFederation(UUID townId) {
        TownHallRecord town = townsById.get(townId);
        if (town == null || town.getFederationId() == null) return false;

        UUID fedId = town.getFederationId();
        FederationRecord fed = federationsById.get(fedId);
        town.setFederationId(null);

        if (fed != null) {
            fed.removeMember(townId);
            // 如果联邦内没有任何城镇了，自动解散该联邦
            if (fed.getMemberTownIds().isEmpty()) {
                federationsById.remove(fedId);
            }
        }
        setDirty();
        return true;
    }

    public synchronized boolean disbandFederation(UUID fedId) {
        FederationRecord fed = federationsById.remove(fedId);
        if (fed == null) return false;

        for (UUID townId : fed.getMemberTownIds()) {
            TownHallRecord town = townsById.get(townId);
            if (town != null) {
                town.setFederationId(null);
            }
        }
        setDirty();
        return true;
    }

    public FederationRecord getFederation(UUID fedId) {
        return fedId != null ? federationsById.get(fedId) : null;
    }

    public FederationRecord getFederationForTown(UUID townId) {
        TownHallRecord town = townsById.get(townId);
        if (town == null || town.getFederationId() == null) return null;
        return federationsById.get(town.getFederationId());
    }

    public Collection<FederationRecord> getAllFederations() {
        return Collections.unmodifiableCollection(federationsById.values());
    }

    /**
     * 判断指定维度与坐标是否处于某一联邦领地或其影响力辐射范围内。
     * 用于仅在联邦处豁免城镇中心间距限制。
     */
    public boolean isAtFederation(String dimStr, int x, int z) {
        if (dimStr == null) return false;
        for (TownHallRecord town : townsById.values()) {
            if (!town.isIncorporated()) continue;
            if (town.getFederationId() == null) continue;
            if (!town.getDimension().location().toString().equals(dimStr)) continue;

            FederationRecord fed = federationsById.get(town.getFederationId());
            if (fed == null) continue;

            // 联邦影响力辐射范围 (至少 11 区块，以确保覆盖 Civillis 的 11 区块间距冲突区)
            int radiusChunks = Math.max(11, fed.calculateInfluenceRadiusChunks(this));
            double radiusBlocks = radiusChunks * 16.0;

            double dx = x - town.getPos().getX();
            double dz = z - town.getPos().getZ();
            if (dx * dx + dz * dz <= radiusBlocks * radiusBlocks) {
                return true;
            }
        }
        return false;
    }

    /**
     * 获取指定城镇生效的所有增益 ID（若加入联邦，则自动汇总联邦内全部子城镇的增益）
     */
    public Set<String> getMergedBuffOffersForTown(UUID townId) {
        TownHallRecord town = townsById.get(townId);
        if (town == null) return Set.of();

        if (town.getFederationId() == null) {
            return new LinkedHashSet<>(town.getActiveBuffs());
        }

        FederationRecord fed = federationsById.get(town.getFederationId());
        if (fed == null) {
            return new LinkedHashSet<>(town.getActiveBuffs());
        }

        Set<String> merged = new LinkedHashSet<>();
        for (UUID subTownId : fed.getMemberTownIds()) {
            TownHallRecord subTown = townsById.get(subTownId);
            if (subTown != null) {
                merged.addAll(subTown.getActiveBuffs());
            }
        }
        return merged;
    }

    private static String posKey(ResourceKey<Level> dim, BlockPos pos) {
        return dim.location().toString() + "@" + pos.asLong();
    }
}
