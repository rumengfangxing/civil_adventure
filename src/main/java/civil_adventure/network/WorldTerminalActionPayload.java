package civil_adventure.network;

import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 客户端→服务端：世界终端操作请求（按版本号拉取 / 录入本地侦察情报 / 管理员清空重置维度情报）。
 */
public record WorldTerminalActionPayload(
        BlockPos terminalPos,
        int action, // 0 = REQUEST_PULL, 1 = UPLOAD_LOCAL, 2 = CLEAR_DIM
        long clientRevision,
        List<WorldTerminalStorage.RecordedChunkIntel> uploadChunks,
        List<WorldTerminalStorage.RecordedTownIntel> uploadTowns
) {
    public static final int ACTION_PULL = 0;
    public static final int ACTION_UPLOAD = 1;
    public static final int ACTION_CLEAR = 2;

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(terminalPos != null ? terminalPos : BlockPos.ZERO);
        buf.writeVarInt(action);
        buf.writeVarLong(clientRevision);
        buf.writeVarInt(uploadChunks.size());
        for (WorldTerminalStorage.RecordedChunkIntel c : uploadChunks) {
            buf.writeLong(c.chunkKey());
            buf.writeUtf(c.factionId() != null ? c.factionId() : "");
            buf.writeUtf(c.factionName() != null ? c.factionName() : "");
            buf.writeInt(c.colorRgb());
            buf.writeVarLong(c.recordedDay());
            buf.writeUtf(c.recorder() != null ? c.recorder() : "");
        }
        buf.writeVarInt(uploadTowns.size());
        for (WorldTerminalStorage.RecordedTownIntel t : uploadTowns) {
            buf.writeUUID(t.townId());
            buf.writeUtf(t.name() != null ? t.name() : "");
            buf.writeUtf(t.factionId() != null ? t.factionId() : "");
            buf.writeUtf(t.factionName() != null ? t.factionName() : "");
            buf.writeInt(t.colorRgb());
            buf.writeInt(t.x());
            buf.writeInt(t.y());
            buf.writeInt(t.z());
            buf.writeVarInt(t.tier());
            buf.writeUtf(t.directionName() != null ? t.directionName() : "");
            buf.writeVarInt(t.anchorCount());
            buf.writeBoolean(t.anchorless());
            buf.writeVarLong(t.recordedDay());
            buf.writeUtf(t.recorder() != null ? t.recorder() : "");
        }
    }

    public static WorldTerminalActionPayload read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int action = buf.readVarInt();
        long rev = buf.readVarLong();
        int cCount = buf.readVarInt();
        if (cCount < 0 || cCount > 512) {
            throw new IllegalArgumentException("Invalid WorldTerminal chunk count: " + cCount);
        }
        List<WorldTerminalStorage.RecordedChunkIntel> chunks = new ArrayList<>(cCount);
        for (int i = 0; i < cCount; i++) {
            chunks.add(new WorldTerminalStorage.RecordedChunkIntel(
                    buf.readLong(), buf.readUtf(), buf.readUtf(), buf.readInt(), buf.readVarLong(), buf.readUtf()
            ));
        }
        int tCount = buf.readVarInt();
        if (tCount < 0 || tCount > 256) {
            throw new IllegalArgumentException("Invalid WorldTerminal town count: " + tCount);
        }
        List<WorldTerminalStorage.RecordedTownIntel> towns = new ArrayList<>(tCount);
        for (int i = 0; i < tCount; i++) {
            UUID id = buf.readUUID();
            towns.add(new WorldTerminalStorage.RecordedTownIntel(
                    id, buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt(), buf.readVarInt(),
                    buf.readUtf(), buf.readVarInt(), buf.readBoolean(), buf.readVarLong(), buf.readUtf()
            ));
        }
        return new WorldTerminalActionPayload(pos, action, rev, chunks, towns);
    }
}
