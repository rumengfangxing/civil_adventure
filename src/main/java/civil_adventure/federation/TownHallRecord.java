package civil_adventure.federation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.*;

/**
 * 市政方碑 / 聚落城镇记录：存储村庄共存状态、基础设施评估、已收编属性及合并的文明讲台增益
 */
public class TownHallRecord {
    private final UUID id;
    private String name;
    private UUID ownerUuid;
    private String ownerName;
    private ResourceKey<Level> dimension;
    private BlockPos pos;
    private int level = 1;
    private UUID federationId;

    // 村庄依附与共存机制
    private boolean incorporated = false; // 是否已完成共存/赎买并正式收编
    private int villagers = 0;
    private int beds = 0;
    private int workstations = 0;
    private double civilScore = 0.0;
    private double baselineCivilScore = 0.0;
    private int buyoutPrice = 16;
    private int reputation = 0;
    private int linkedTcCount = 0;

    private final List<String> activeBuffs = new ArrayList<>();
    private final Set<UUID> memberUuids = new LinkedHashSet<>();

    public TownHallRecord(UUID id, String name, UUID ownerUuid, String ownerName,
                          ResourceKey<Level> dimension, BlockPos pos, int level, UUID federationId) {
        this.id = id;
        this.name = name != null ? name : "未命名城镇";
        this.ownerUuid = ownerUuid;
        this.ownerName = ownerName != null ? ownerName : "未知领主";
        if (ownerUuid != null) {
            this.memberUuids.add(ownerUuid);
        }
        this.dimension = dimension != null ? dimension : Level.OVERWORLD;
        this.pos = pos != null ? pos : BlockPos.ZERO;
        this.level = Math.max(1, level);
        this.federationId = federationId;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public UUID getOwnerUuid() { return ownerUuid; }
    public String getOwnerName() { return ownerName; }
    public ResourceKey<Level> getDimension() { return dimension; }
    public BlockPos getPos() { return pos; }
    public void setPos(BlockPos pos) { this.pos = pos; }
    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = Math.max(1, level); }
    public UUID getFederationId() { return federationId; }
    public void setFederationId(UUID federationId) { this.federationId = federationId; }

    public boolean isIncorporated() { return incorporated; }
    public void setIncorporated(boolean incorporated) { this.incorporated = incorporated; }
    public int getVillagers() { return villagers; }
    public void setVillagers(int villagers) { this.villagers = villagers; }
    public int getBeds() { return beds; }
    public void setBeds(int beds) { this.beds = beds; }
    public int getWorkstations() { return workstations; }
    public void setWorkstations(int workstations) { this.workstations = workstations; }
    public double getCivilScore() { return civilScore; }
    public void setCivilScore(double civilScore) { this.civilScore = civilScore; }
    public double getBaselineCivilScore() { return baselineCivilScore; }
    public void setBaselineCivilScore(double baselineCivilScore) { this.baselineCivilScore = baselineCivilScore; }
    public int getBuyoutPrice() { return buyoutPrice; }
    public void setBuyoutPrice(int buyoutPrice) { this.buyoutPrice = buyoutPrice; }
    public int getReputation() { return reputation; }
    public void setReputation(int reputation) { this.reputation = reputation; }
    public void addReputation(int delta) { this.reputation += delta; }
    public int getLinkedTcCount() { return linkedTcCount; }
    public void setLinkedTcCount(int linkedTcCount) { this.linkedTcCount = linkedTcCount; }

    public List<String> getActiveBuffs() { return activeBuffs; }

    public Set<UUID> getMemberUuids() {
        return Collections.unmodifiableSet(memberUuids);
    }

    public boolean isMember(UUID uuid) {
        if (uuid == null) return false;
        if (ownerUuid != null && ownerUuid.equals(uuid)) return true;
        return memberUuids.contains(uuid);
    }

    public void addMember(UUID uuid) {
        if (uuid != null) memberUuids.add(uuid);
    }

    public void removeMember(UUID uuid) {
        if (uuid != null) memberUuids.remove(uuid);
    }

    public void addActiveBuff(String buffOfferId) {
        if (buffOfferId != null && !activeBuffs.contains(buffOfferId)) {
            activeBuffs.add(buffOfferId);
        }
    }

    public void setActiveBuffs(Collection<String> buffs) {
        activeBuffs.clear();
        if (buffs != null) {
            for (String b : buffs) {
                if (b != null && !activeBuffs.contains(b)) {
                    activeBuffs.add(b);
                }
            }
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Name", name);
        if (ownerUuid != null) tag.putUUID("OwnerUuid", ownerUuid);
        if (ownerName != null) tag.putString("OwnerName", ownerName);
        tag.putString("Dimension", dimension.location().toString());
        tag.putLong("Pos", pos.asLong());
        tag.putInt("Level", level);
        if (federationId != null) tag.putUUID("FederationId", federationId);

        tag.putBoolean("Incorporated", incorporated);
        tag.putInt("Villagers", villagers);
        tag.putInt("Beds", beds);
        tag.putInt("Workstations", workstations);
        tag.putDouble("CivilScore", civilScore);
        tag.putDouble("BaselineCivilScore", baselineCivilScore);
        tag.putInt("BuyoutPrice", buyoutPrice);
        tag.putInt("Reputation", reputation);
        tag.putInt("LinkedTcCount", linkedTcCount);

        ListTag buffList = new ListTag();
        for (String b : activeBuffs) {
            buffList.add(StringTag.valueOf(b));
        }
        tag.put("ActiveBuffs", buffList);

        ListTag memberList = new ListTag();
        for (UUID uid : memberUuids) {
            CompoundTag mTag = new CompoundTag();
            mTag.putUUID("UUID", uid);
            memberList.add(mTag);
        }
        tag.put("MemberUuids", memberList);

        return tag;
    }

    public static TownHallRecord load(CompoundTag tag) {
        UUID id = tag.getUUID("Id");
        String name = tag.getString("Name");
        UUID ownerUuid = tag.hasUUID("OwnerUuid") ? tag.getUUID("OwnerUuid") : null;
        String ownerName = tag.getString("OwnerName");
        ResourceLocation dimLoc = new ResourceLocation(tag.getString("Dimension"));
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimLoc);
        BlockPos pos = BlockPos.of(tag.getLong("Pos"));
        int level = tag.getInt("Level");
        UUID fedId = tag.hasUUID("FederationId") ? tag.getUUID("FederationId") : null;

        TownHallRecord rec = new TownHallRecord(id, name, ownerUuid, ownerName, dim, pos, level, fedId);
        if (tag.contains("Incorporated")) rec.incorporated = tag.getBoolean("Incorporated");
        if (tag.contains("Villagers")) rec.villagers = tag.getInt("Villagers");
        if (tag.contains("Beds")) rec.beds = tag.getInt("Beds");
        if (tag.contains("Workstations")) rec.workstations = tag.getInt("Workstations");
        if (tag.contains("CivilScore")) rec.civilScore = tag.getDouble("CivilScore");
        if (tag.contains("BaselineCivilScore")) rec.baselineCivilScore = tag.getDouble("BaselineCivilScore");
        if (tag.contains("BuyoutPrice")) rec.buyoutPrice = tag.getInt("BuyoutPrice");
        if (tag.contains("Reputation")) rec.reputation = tag.getInt("Reputation");
        if (tag.contains("LinkedTcCount")) rec.linkedTcCount = tag.getInt("LinkedTcCount");

        if (tag.contains("ActiveBuffs", Tag.TAG_LIST)) {
            ListTag list = tag.getList("ActiveBuffs", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                rec.addActiveBuff(list.getString(i));
            }
        }

        if (tag.contains("MemberUuids", Tag.TAG_LIST)) {
            ListTag list = tag.getList("MemberUuids", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag mTag = list.getCompound(i);
                if (mTag.hasUUID("UUID")) {
                    rec.addMember(mTag.getUUID("UUID"));
                }
            }
        }
        return rec;
    }
}
