package civil_adventure.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * 敌对城镇锚点实例（支持多锚点并存）。
 * - BLOCK: 绑定到世界中的具体方块坐标
 * - ENTITY: 绑定到特定实体 UUID
 * - API: 由外部模组或 KubeJS 注册的抽象锚点（通过 apiKey 标识与移除）
 */
public record TownAnchor(
        UUID anchorId,
        AnchorType type,
        BlockPos blockPos,
        UUID entityUuid,
        String apiKey,
        String label
) {
    public enum AnchorType {
        BLOCK,
        ENTITY,
        API;

        public static AnchorType fromName(String name) {
            if (name == null) return BLOCK;
            try {
                return AnchorType.valueOf(name);
            } catch (IllegalArgumentException e) {
                return BLOCK;
            }
        }
    }

    public static TownAnchor block(BlockPos pos, String label) {
        return new TownAnchor(UUID.randomUUID(), AnchorType.BLOCK, pos.immutable(), null, "", label != null ? label : "block_anchor");
    }

    public static TownAnchor entity(UUID entityUuid, BlockPos lastPos, String label) {
        return new TownAnchor(UUID.randomUUID(), AnchorType.ENTITY, lastPos != null ? lastPos.immutable() : null, entityUuid, "", label != null ? label : "entity_anchor");
    }

    public static TownAnchor api(String apiKey, BlockPos pos, String label) {
        return new TownAnchor(UUID.randomUUID(), AnchorType.API, pos != null ? pos.immutable() : null, null, apiKey != null ? apiKey : "", label != null ? label : "api_anchor");
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("AnchorId", anchorId);
        tag.putString("Type", type.name());
        if (blockPos != null) {
            tag.putBoolean("HasPos", true);
            tag.putInt("X", blockPos.getX());
            tag.putInt("Y", blockPos.getY());
            tag.putInt("Z", blockPos.getZ());
        }
        if (entityUuid != null) {
            tag.putUUID("EntityUuid", entityUuid);
        }
        if (apiKey != null && !apiKey.isEmpty()) {
            tag.putString("ApiKey", apiKey);
        }
        tag.putString("Label", label != null ? label : "");
        return tag;
    }

    public static TownAnchor load(CompoundTag tag) {
        UUID id = tag.hasUUID("AnchorId") ? tag.getUUID("AnchorId") : UUID.randomUUID();
        AnchorType type = AnchorType.fromName(tag.getString("Type"));
        BlockPos pos = tag.getBoolean("HasPos")
                ? new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"))
                : null;
        UUID eUuid = tag.hasUUID("EntityUuid") ? tag.getUUID("EntityUuid") : null;
        String apiKey = tag.getString("ApiKey");
        String label = tag.getString("Label");
        return new TownAnchor(id, type, pos, eUuid, apiKey, label);
    }
}
