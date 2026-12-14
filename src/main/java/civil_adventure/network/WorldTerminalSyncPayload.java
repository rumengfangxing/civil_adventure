package civil_adventure.network;

import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 服务端→客户端：世界终端按版本号同步包（无变化时仅返回版本号与 hasData=false，省去全量传输开销）。
 */
public record WorldTerminalSyncPayload(
        ResourceLocation dimension,
        long revision,
        boolean openScreen,
        boolean hasData,
        List<WorldTerminalStorage.RecordedChunkIntel> chunks,
        List<WorldTerminalStorage.RecordedTownIntel> towns
) {
    public void write(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeVarLong(revision);
        buf.writeBoolean(openScreen);
        buf.writeBoolean(hasData);
        if (!hasData) return;

        buf.writeVarInt(chunks.size());
        for (WorldTerminalStorage.RecordedChunkIntel c : chunks) {
            buf.writeLong(c.chunkKey());
            buf.writeUtf(c.factionId() != null ? c.factionId() : "");
            buf.writeUtf(c.factionName() != null ? c.factionName() : "");
            buf.writeInt(c.colorRgb());
            buf.writeVarLong(c.recordedDay());
            buf.writeUtf(c.recorder() != null ? c.recorder() : "");
        }

        buf.writeVarInt(towns.size());
        for (WorldTerminalStorage.RecordedTownIntel t : towns) {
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

    public static WorldTerminalSyncPayload read(FriendlyByteBuf buf) {
        ResourceLocation dim = buf.readResourceLocation();
        long rev = buf.readVarLong();
        boolean open = buf.readBoolean();
        boolean hasData = buf.readBoolean();
        if (!hasData) {
            return new WorldTerminalSyncPayload(dim, rev, open, false, List.of(), List.of());
        }

        int cCount = buf.readVarInt();
        List<WorldTerminalStorage.RecordedChunkIntel> chunks = new ArrayList<>(cCount);
        for (int i = 0; i < cCount; i++) {
            chunks.add(new WorldTerminalStorage.RecordedChunkIntel(
                    buf.readLong(), buf.readUtf(), buf.readUtf(), buf.readInt(), buf.readVarLong(), buf.readUtf()
            ));
        }

        int tCount = buf.readVarInt();
        List<WorldTerminalStorage.RecordedTownIntel> towns = new ArrayList<>(tCount);
        for (int i = 0; i < tCount; i++) {
            UUID id = buf.readUUID();
            towns.add(new WorldTerminalStorage.RecordedTownIntel(
                    id, buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt(), buf.readVarInt(),
                    buf.readUtf(), buf.readVarInt(), buf.readBoolean(), buf.readVarLong(), buf.readUtf()
            ));
        }
        return new WorldTerminalSyncPayload(dim, rev, open, true, chunks, towns);
    }
}
