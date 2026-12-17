package civil_adventure.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 客户端→服务端：世界终端操作请求
 * - ACTION_PULL (0): 按版本号增量拉取
 * - ACTION_UPLOAD_SCOUTED (1): 提交玩家探索过的区块坐标列表，由服务端权威采样
 * - ACTION_CLEAR (2): 管理员清空本维度情报库
 * - ACTION_ADD_OR_EDIT_PIN (3): 新增或编辑战术标注（图标 + 自定义文本）
 * - ACTION_DELETE_PIN (4): 删除战术标注（本人或 OP）
 * - ACTION_TOGGLE_REACTION (5): 切换对某条标注的评价表情反应
 * - ACTION_DISMISS_STALE_TOWN (6): 核销已坍塌的陈旧据点记录
 */
public record WorldTerminalActionPayload(
        BlockPos terminalPos,
        int action,
        long clientRevision,
        List<Long> scoutedChunkKeys,
        @Nullable UUID targetId,
        int targetX,
        int targetY,
        int targetZ,
        String iconId,
        String text
) {
    public static final int ACTION_PULL = 0;
    public static final int ACTION_UPLOAD_SCOUTED = 1;
    public static final int ACTION_CLEAR = 2;
    public static final int ACTION_ADD_OR_EDIT_PIN = 3;
    public static final int ACTION_DELETE_PIN = 4;
    public static final int ACTION_TOGGLE_REACTION = 5;
    public static final int ACTION_DISMISS_STALE_TOWN = 6;

    public static WorldTerminalActionPayload pull(BlockPos terminalPos, long clientRev) {
        return new WorldTerminalActionPayload(terminalPos, ACTION_PULL, clientRev, List.of(), null, 0, 0, 0, "", "");
    }

    public static WorldTerminalActionPayload uploadScouted(BlockPos terminalPos, long clientRev, List<Long> chunkKeys) {
        return new WorldTerminalActionPayload(terminalPos, ACTION_UPLOAD_SCOUTED, clientRev, chunkKeys, null, 0, 0, 0, "", "");
    }

    public static WorldTerminalActionPayload addOrEditPin(BlockPos terminalPos, long clientRev,
                                                          @Nullable UUID editPinId, int x, int y, int z,
                                                          String iconId, String text) {
        return new WorldTerminalActionPayload(terminalPos, ACTION_ADD_OR_EDIT_PIN, clientRev, List.of(),
                editPinId, x, y, z, iconId != null ? iconId : "", text != null ? text : "");
    }

    public static WorldTerminalActionPayload deletePin(BlockPos terminalPos, long clientRev, UUID pinId) {
        return new WorldTerminalActionPayload(terminalPos, ACTION_DELETE_PIN, clientRev, List.of(), pinId, 0, 0, 0, "", "");
    }

    public static WorldTerminalActionPayload toggleReaction(BlockPos terminalPos, long clientRev, UUID pinId, String iconId) {
        return new WorldTerminalActionPayload(terminalPos, ACTION_TOGGLE_REACTION, clientRev, List.of(),
                pinId, 0, 0, 0, iconId != null ? iconId : "", "");
    }

    public static WorldTerminalActionPayload dismissStaleTown(BlockPos terminalPos, long clientRev, UUID townId) {
        return new WorldTerminalActionPayload(terminalPos, ACTION_DISMISS_STALE_TOWN, clientRev, List.of(), townId, 0, 0, 0, "", "");
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(terminalPos != null ? terminalPos : BlockPos.ZERO);
        buf.writeVarInt(action);
        buf.writeVarLong(clientRevision);

        buf.writeVarInt(scoutedChunkKeys.size());
        for (Long k : scoutedChunkKeys) {
            buf.writeLong(k);
        }

        buf.writeBoolean(targetId != null);
        if (targetId != null) {
            buf.writeUUID(targetId);
        }
        buf.writeInt(targetX);
        buf.writeInt(targetY);
        buf.writeInt(targetZ);
        buf.writeUtf(iconId != null ? iconId : "", 32);
        buf.writeUtf(text != null ? text : "", 64);
    }

    public static WorldTerminalActionPayload read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int action = buf.readVarInt();
        long rev = buf.readVarLong();

        int cCount = buf.readVarInt();
        if (cCount < 0 || cCount > 2048) {
            throw new IllegalArgumentException("Invalid scouted chunk count: " + cCount);
        }
        List<Long> keys = new ArrayList<>(cCount);
        for (int i = 0; i < cCount; i++) {
            keys.add(buf.readLong());
        }

        UUID targetId = buf.readBoolean() ? buf.readUUID() : null;
        int tx = buf.readInt();
        int ty = buf.readInt();
        int tz = buf.readInt();
        String iconId = buf.readUtf(32);
        String text = buf.readUtf(64);
        return new WorldTerminalActionPayload(pos, action, rev, keys, targetId, tx, ty, tz, iconId, text);
    }
}
