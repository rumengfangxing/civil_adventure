package civil_adventure.federation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/**
 * 联邦记录：管理多个市政方碑 / 城镇的同盟网络与跨城镇增益池
 */
public class FederationRecord {
    private final UUID id;
    private String name;
    private UUID leaderUuid;
    private String leaderName;
    private final Set<UUID> memberTownIds = new LinkedHashSet<>();
    private long createdTime;

    public FederationRecord(UUID id, String name, UUID leaderUuid, String leaderName) {
        this.id = id;
        this.name = name;
        this.leaderUuid = leaderUuid;
        this.leaderName = leaderName;
        this.createdTime = System.currentTimeMillis();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public UUID getLeaderUuid() { return leaderUuid; }
    public String getLeaderName() { return leaderName; }
    public void setLeader(UUID leaderUuid, String leaderName) {
        this.leaderUuid = leaderUuid;
        this.leaderName = leaderName;
    }
    public Set<UUID> getMemberTownIds() { return memberTownIds; }
    public void addMember(UUID townId) { memberTownIds.add(townId); }
    public void removeMember(UUID townId) { memberTownIds.remove(townId); }
    public long getCreatedTime() { return createdTime; }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Name", name != null ? name : "未命名联邦");
        if (leaderUuid != null) tag.putUUID("LeaderUuid", leaderUuid);
        if (leaderName != null) tag.putString("LeaderName", leaderName);
        tag.putLong("CreatedTime", createdTime);

        ListTag list = new ListTag();
        for (UUID townId : memberTownIds) {
            CompoundTag t = new CompoundTag();
            t.putUUID("TownId", townId);
            list.add(t);
        }
        tag.put("MemberTowns", list);
        return tag;
    }

    public static FederationRecord load(CompoundTag tag) {
        UUID id = tag.getUUID("Id");
        String name = tag.getString("Name");
        UUID leaderUuid = tag.hasUUID("LeaderUuid") ? tag.getUUID("LeaderUuid") : null;
        String leaderName = tag.getString("LeaderName");

        FederationRecord rec = new FederationRecord(id, name, leaderUuid, leaderName);
        if (tag.contains("CreatedTime")) {
            rec.createdTime = tag.getLong("CreatedTime");
        }
        if (tag.contains("MemberTowns", Tag.TAG_LIST)) {
            ListTag list = tag.getList("MemberTowns", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                if (t.hasUUID("TownId")) {
                    rec.addMember(t.getUUID("TownId"));
                }
            }
        }
        return rec;
    }
}
