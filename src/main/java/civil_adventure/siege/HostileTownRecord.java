package civil_adventure.siege;

import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.faction.TownScoreTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 持久化敌对城镇记录（Hostile Town — 钉在地图上的独立点实体）。
 * 与可变冒险区（面）解耦存在：
 * - 通过三大途径确立：模组 API 放置结构 / 数据包自然结构 / 指令与 API 直接生成
 * - 由多锚点（TownAnchor）维持，锚点归零时坍塌（或由 API 接管 anchorlessManaged）
 * - 携带独立分数、阶位、宏观发展方向（directionId）与自定义 NBT 数据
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
        long establishedTick,
        String directionId,
        List<TownAnchor> anchors,
        boolean anchorlessManaged,
        CompoundTag customData
) {
    public enum OriginType {
        API_STRUCTURE("模组结构", "api_structure"),
        NATURAL_STRUCTURE("自然结构", "natural_structure"),
        DIRECT_COMMAND_API("指令/API", "direct_api");

        private final String displayName;
        private final String templateKey;

        OriginType(String displayName, String templateKey) {
            this.displayName = displayName;
            this.templateKey = templateKey;
        }

        public String displayName() {
            return displayName;
        }

        public String templateKey() {
            return templateKey;
        }

        public static OriginType fromName(String name) {
            if (name == null || name.isEmpty()) return DIRECT_COMMAND_API;
            if ("CUSTOM".equalsIgnoreCase(name) || "ORGANIC_GROWTH".equalsIgnoreCase(name)) {
                return DIRECT_COMMAND_API;
            }
            try {
                return OriginType.valueOf(name);
            } catch (IllegalArgumentException e) {
                return DIRECT_COMMAND_API;
            }
        }
    }

    public HostileTownRecord {
        anchors = anchors != null ? List.copyOf(anchors) : List.of();
        directionId = directionId != null ? directionId : "";
        customData = customData != null ? customData.copy() : new CompoundTag();
    }

    public static int computeTier(float score) {
        return computeTier(score, FactionDefinition.DEFAULT_TIER_THRESHOLDS);
    }

    public static int computeTier(float score, float[] thresholds) {
        if (thresholds == null || thresholds.length == 0) {
            if (score >= 2000.0f) return 3;
            if (score >= 500.0f) return 2;
            return 1;
        }
        int t = 1;
        for (int i = 1; i < thresholds.length; i++) {
            if (score >= thresholds[i]) {
                t = i + 1;
            }
        }
        return t;
    }

    public int resolveTier() {
        FactionDefinition fac = FactionRegistry.getById(factionId);
        return fac != null ? fac.computeTownTier(currentScore) : computeTier(currentScore);
    }

    public HostileTownRecord withScore(float newScore) {
        float clamped = Math.max(0.0f, newScore);
        FactionDefinition fac = FactionRegistry.getById(factionId);
        int nextTier = fac != null ? fac.computeTownTier(clamped) : computeTier(clamped);
        return new HostileTownRecord(
                id, name, factionId, epicenter, origin,
                nextTier, Math.max(peakScore, clamped), clamped,
                chunkCount, establishedTick, directionId, anchors, anchorlessManaged, customData
        );
    }

    public HostileTownRecord withScoreOp(String op, float operand) {
        float next = TownScoreTrigger.applyOp(currentScore, op, operand);
        return withScore(next);
    }

    public HostileTownRecord withUpdatedChunkCount(int newChunkCount) {
        return new HostileTownRecord(
                id, name, factionId, epicenter, origin,
                tier, peakScore, currentScore,
                Math.max(1, newChunkCount), establishedTick, directionId, anchors, anchorlessManaged, customData
        );
    }

    public HostileTownRecord withAnchors(List<TownAnchor> nextAnchors) {
        return new HostileTownRecord(
                id, name, factionId, epicenter, origin,
                tier, peakScore, currentScore,
                chunkCount, establishedTick, directionId, nextAnchors, anchorlessManaged, customData
        );
    }

    public HostileTownRecord withAddedAnchor(TownAnchor anchor) {
        List<TownAnchor> list = new ArrayList<>(anchors);
        list.add(anchor);
        return new HostileTownRecord(
                id, name, factionId, epicenter, origin,
                tier, peakScore, currentScore,
                chunkCount, establishedTick, directionId, list, false, customData
        );
    }

    public HostileTownRecord withDirection(String newDirectionId) {
        return new HostileTownRecord(
                id, name, factionId, epicenter, origin,
                tier, peakScore, currentScore,
                chunkCount, establishedTick, newDirectionId, anchors, anchorlessManaged, customData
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
        tag.putString("DirectionId", directionId);
        tag.putBoolean("AnchorlessManaged", anchorlessManaged);
        if (!customData.isEmpty()) {
            tag.put("CustomData", customData.copy());
        }
        ListTag anchorList = new ListTag();
        for (TownAnchor a : anchors) {
            anchorList.add(a.save());
        }
        tag.put("Anchors", anchorList);
        return tag;
    }

    public static HostileTownRecord load(CompoundTag tag) {
        UUID id = tag.hasUUID("Id") ? tag.getUUID("Id") : UUID.randomUUID();
        String name = tag.getString("Name");
        ResourceLocation parsedFac = ResourceLocation.tryParse(tag.getString("Faction"));
        ResourceLocation faction = parsedFac != null ? parsedFac : new ResourceLocation("civil_adventure", "adventure");
        BlockPos pos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        OriginType origin = OriginType.fromName(tag.getString("Origin"));
        float current = tag.getFloat("CurrentScore");
        float peak = Math.max(current, tag.getFloat("PeakScore"));
        int tier = tag.contains("Tier") ? tag.getInt("Tier") : computeTier(current);
        int chunks = Math.max(1, tag.getInt("ChunkCount"));
        long estTick = tag.getLong("EstablishedTick");
        String dirId = tag.getString("DirectionId");
        boolean anchorless = tag.contains("AnchorlessManaged") ? tag.getBoolean("AnchorlessManaged") : true;
        CompoundTag custom = tag.contains("CustomData", Tag.TAG_COMPOUND) ? tag.getCompound("CustomData") : new CompoundTag();

        List<TownAnchor> anchors = new ArrayList<>();
        if (tag.contains("Anchors", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Anchors", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                anchors.add(TownAnchor.load(list.getCompound(i)));
            }
            if (!anchors.isEmpty()) {
                anchorless = tag.getBoolean("AnchorlessManaged");
            }
        }
        return new HostileTownRecord(id, name, faction, pos, origin, tier, peak, current, chunks, estTick, dirId, anchors, anchorless, custom);
    }
}
