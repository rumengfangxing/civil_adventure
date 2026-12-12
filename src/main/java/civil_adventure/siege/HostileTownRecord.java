package civil_adventure.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * 持久化敌对城镇记录（Hostile Town）。
 * 统一承载由【自然高危结构】、【生态扩散演化】或【手动自定义】确立的敌对城镇生命周期。
 */
public record HostileTownRecord(
        UUID id,
        String name,
        ResourceLocation factionId,
        BlockPos epicenter,
        OriginType origin,
        int tier,
        float peakScore,
        float currentScore,
        int chunkCount,
        long establishedTick
) {
    public enum OriginType {
        NATURAL_STRUCTURE("自然结构"),
        ORGANIC_GROWTH("生态演化"),
        CUSTOM("自定义据点");

        private final String displayName;

        OriginType(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static OriginType fromName(String name) {
            if (name == null || name.isEmpty()) return ORGANIC_GROWTH;
            try {
                return OriginType.valueOf(name);
            } catch (IllegalArgumentException e) {
                return ORGANIC_GROWTH;
            }
        }
    }

    public static int computeTier(float score) {
        if (score >= 2000.0f) return 3;
        if (score >= 500.0f) return 2;
        return 1;
    }

    public HostileTownRecord withUpdatedState(BlockPos newEpicenter, float newScore, int newChunkCount) {
        float nextPeak = Math.max(this.peakScore, newScore);
        return new HostileTownRecord(
                this.id,
                this.name,
                this.factionId,
                newEpicenter,
                this.origin,
                computeTier(newScore),
                nextPeak,
                newScore,
                newChunkCount,
                this.establishedTick
        );
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Name", name);
        tag.putString("Faction", factionId.toString());
        tag.putInt("X", epicenter.getX());
        tag.putInt("Y", epicenter.getY());
        tag.putInt("Z", epicenter.getZ());
        tag.putString("Origin", origin.name());
        tag.putInt("Tier", tier);
        tag.putFloat("PeakScore", peakScore);
        tag.putFloat("CurrentScore", currentScore);
        tag.putInt("ChunkCount", chunkCount);
        tag.putLong("EstablishedTick", establishedTick);
        return tag;
    }

    public static HostileTownRecord load(CompoundTag tag) {
        UUID id = tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID();
        String name = tag.getString("Name");
        ResourceLocation faction = new ResourceLocation(tag.getString("Faction"));
        BlockPos pos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        OriginType origin = OriginType.fromName(tag.getString("Origin"));
        float current = tag.getFloat("CurrentScore");
        float peak = Math.max(current, tag.getFloat("PeakScore"));
        int tier = tag.contains("Tier") ? tag.getInt("Tier") : computeTier(current);
        int chunks = Math.max(1, tag.getInt("ChunkCount"));
        long estTick = tag.getLong("EstablishedTick");
        return new HostileTownRecord(id, name, faction, pos, origin, tier, peak, current, chunks, estTick);
    }
}
