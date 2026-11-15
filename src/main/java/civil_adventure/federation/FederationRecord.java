package civil_adventure.federation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/**
 * 联邦网络记录：
 * 不采用生硬的等级制度，而是完全由其下辖所有子城镇的【文明分】与【声望】驱动影响力与辐射半径；
 * 联邦的增益池完全由各子城镇合并的 Civillis 城镇中心动态汇集供给。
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
        this.name = name != null ? name : "未命名联邦";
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

    /**
     * 依据下辖子城镇汇总联邦总文明分（防垫分膨胀开方算法）
     */
    public double calculateTotalCivilScore(FederationStorage storage) {
        if (memberTownIds.isEmpty()) return 0.0;
        double maxScore = 0.0;
        double subSum = 0.0;

        for (UUID townId : memberTownIds) {
            TownHallRecord town = storage.getTown(townId);
            if (town != null) {
                double sc = town.getCivilScore();
                if (sc > maxScore) {
                    subSum += Math.sqrt(Math.max(0.0, maxScore));
                    maxScore = sc;
                } else {
                    subSum += Math.sqrt(Math.max(0.0, sc));
                }
            }
        }
        return maxScore + subSum;
    }

    /**
     * 依据下辖子城镇汇总联邦总声望值
     */
    public int calculateTotalReputation(FederationStorage storage) {
        int rep = 0;
        for (UUID townId : memberTownIds) {
            TownHallRecord town = storage.getTown(townId);
            if (town != null) {
                rep += town.getReputation();
            }
        }
        return rep;
    }

    /**
     * 计算联邦影响力辐射区块半径 (由文明分与声望共同驱动)
     */
    public int calculateInfluenceRadiusChunks(FederationStorage storage) {
        double score = calculateTotalCivilScore(storage);
        int rep = calculateTotalReputation(storage);
        // 基础 5 区块 + 文明分平方根 + 声望加成
        return 5 + (int) Math.sqrt(Math.max(0.0, score)) + (rep / 50);
    }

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
