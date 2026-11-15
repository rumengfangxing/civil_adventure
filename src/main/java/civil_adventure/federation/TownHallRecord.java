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
 * 市政方碑 / 城镇记录：存储城镇元数据、等级、归属所有者及已激活增益池
 */
public class TownHallRecord {
    private final UUID id;
    private String name;
    private UUID ownerUuid;
    private String ownerName;
    private ResourceKey<Level> dimension;
    private BlockPos pos;
    private int level;
    private UUID federationId;
    private final List<String> activeBuffs = new ArrayList<>();

    public TownHallRecord(UUID id, String name, UUID ownerUuid, String ownerName,
                          ResourceKey<Level> dimension, BlockPos pos, int level, UUID federationId) {
        this.id = id;
        this.name = name != null ? name : "未命名城镇";
        this.ownerUuid = ownerUuid;
        this.ownerName = ownerName != null ? ownerName : "未知领主";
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
    public List<String> getActiveBuffs() { return activeBuffs; }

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

        ListTag buffList = new ListTag();
        for (String b : activeBuffs) {
            buffList.add(StringTag.valueOf(b));
        }
        tag.put("ActiveBuffs", buffList);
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
        if (tag.contains("ActiveBuffs", Tag.TAG_LIST)) {
            ListTag list = tag.getList("ActiveBuffs", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                rec.addActiveBuff(list.getString(i));
            }
        }
        return rec;
    }
}
