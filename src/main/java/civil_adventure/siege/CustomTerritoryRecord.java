package civil_adventure.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * 结构脱离式自定义城镇与据点记录。
 * 允许整合包作者、KubeJS 脚本或指令在世界任意位置（平原、地底、下界）自主创建敌对巢穴或中立聚落。
 */
public record CustomTerritoryRecord(
        UUID id,
        String name,
        ResourceLocation factionId,
        BlockPos center,
        int radiusChunks,
        float baseScore,
        boolean isHostile,
        CompoundTag extraData
) {
    public CustomTerritoryRecord(UUID id, String name, ResourceLocation factionId, BlockPos center, int radiusChunks, float baseScore) {
        this(id, name, factionId, center, radiusChunks, baseScore, false, new CompoundTag());
    }
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Name", name);
        tag.putString("Faction", factionId.toString());
        tag.putInt("X", center.getX());
        tag.putInt("Y", center.getY());
        tag.putInt("Z", center.getZ());
        tag.putInt("RadiusChunks", radiusChunks);
        tag.putFloat("BaseScore", baseScore);
        tag.putBoolean("IsHostile", isHostile);
        if (extraData != null) {
            tag.put("Extra", extraData.copy());
        }
        return tag;
    }

    public static CustomTerritoryRecord load(CompoundTag tag) {
        UUID id = tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID();
        String name = tag.getString("Name");
        ResourceLocation faction = new ResourceLocation(tag.getString("Faction"));
        BlockPos pos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        int radius = tag.getInt("RadiusChunks");
        float score = tag.getFloat("BaseScore");
        boolean hostile = tag.getBoolean("IsHostile");
        CompoundTag extra = tag.contains("Extra") ? tag.getCompound("Extra") : new CompoundTag();

        return new CustomTerritoryRecord(id, name, faction, pos, radius, score, hostile, extra);
    }
}
