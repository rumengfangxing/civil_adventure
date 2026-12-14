package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端→客户端：同步维度宏观冒险区显性统治区块分布、派系信息以及已确立的敌对城镇图钉列表。
 */
public record AdventureClusterSyncPayload(
        ResourceLocation dimension,
        List<FactionInfo> factions,
        Map<Long, Byte> chunkDominance,
        List<TownPinInfo> townPins
) {
    public AdventureClusterSyncPayload(ResourceLocation dimension, List<FactionInfo> factions, Map<Long, Byte> chunkDominance) {
        this(dimension, factions, chunkDominance, List.of());
    }

    public record FactionInfo(byte index, String nameKey, int colorRgb, boolean isCivilization) {
        public void write(FriendlyByteBuf buf) {
            buf.writeByte(index);
            buf.writeUtf(nameKey != null ? nameKey : "");
            buf.writeInt(colorRgb);
            buf.writeBoolean(isCivilization);
        }

        public static FactionInfo read(FriendlyByteBuf buf) {
            return new FactionInfo(buf.readByte(), buf.readUtf(), buf.readInt(), buf.readBoolean());
        }
    }

    public record TownPinInfo(
            UUID id,
            String name,
            String factionId,
            String factionName,
            int colorRgb,
            int x,
            int y,
            int z,
            int tier,
            String directionName,
            int anchorCount,
            boolean anchorless
    ) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUUID(id);
            buf.writeUtf(name != null ? name : "");
            buf.writeUtf(factionId != null ? factionId : "");
            buf.writeUtf(factionName != null ? factionName : "");
            buf.writeInt(colorRgb);
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeVarInt(tier);
            buf.writeUtf(directionName != null ? directionName : "");
            buf.writeVarInt(anchorCount);
            buf.writeBoolean(anchorless);
        }

        public static TownPinInfo read(FriendlyByteBuf buf) {
            return new TownPinInfo(
                    buf.readUUID(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readUtf(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readVarInt(),
                    buf.readUtf(),
                    buf.readVarInt(),
                    buf.readBoolean()
            );
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeVarInt(factions.size());
        for (FactionInfo f : factions) {
            f.write(buf);
        }
        buf.writeVarInt(chunkDominance.size());
        for (Map.Entry<Long, Byte> entry : chunkDominance.entrySet()) {
            buf.writeLong(entry.getKey());
            buf.writeByte(entry.getValue());
        }
        buf.writeVarInt(townPins.size());
        for (TownPinInfo pin : townPins) {
            pin.write(buf);
        }
    }

    public static AdventureClusterSyncPayload read(FriendlyByteBuf buf) {
        ResourceLocation dim = buf.readResourceLocation();
        int fCount = buf.readVarInt();
        List<FactionInfo> factions = new ArrayList<>(fCount);
        for (int i = 0; i < fCount; i++) {
            factions.add(FactionInfo.read(buf));
        }
        int cCount = buf.readVarInt();
        Map<Long, Byte> dominance = new HashMap<>(cCount);
        for (int i = 0; i < cCount; i++) {
            dominance.put(buf.readLong(), buf.readByte());
        }
        int pCount = buf.readVarInt();
        List<TownPinInfo> pins = new ArrayList<>(pCount);
        for (int i = 0; i < pCount; i++) {
            pins.add(TownPinInfo.read(buf));
        }
        return new AdventureClusterSyncPayload(dim, factions, dominance, pins);
    }
}
