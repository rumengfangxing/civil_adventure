package civil_adventure.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端→客户端：打开压制器战术界面，携带周边侦测到的敌对城镇、锚点余量、可镇压增幅条目与消耗品单价。
 */
public record SuppressorOpenScreenPayload(
        BlockPos blockPos,
        int mode, // 0 = IDLE, 1 = TUNING, 2 = ACTIVE
        int tuningProgress,
        int tuningTotal,
        int radiusBlocks,
        boolean blockSpread,
        String defaultCostItem,
        int spreadBlockCost,
        List<String> selectedBuffIds,
        List<DetectedTownInfo> towns
) {
    public record DetectedBuffInfo(String id, String displayName, int minTier, String costItem, int costCount) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(id != null ? id : "");
            buf.writeUtf(displayName != null ? displayName : "");
            buf.writeVarInt(minTier);
            buf.writeUtf(costItem != null ? costItem : "");
            buf.writeVarInt(costCount);
        }

        public static DetectedBuffInfo read(FriendlyByteBuf buf) {
            return new DetectedBuffInfo(buf.readUtf(), buf.readUtf(), buf.readVarInt(), buf.readUtf(), buf.readVarInt());
        }
    }

    public record DetectedTownInfo(
            String name,
            String factionName,
            int colorRgb,
            int tier,
            String directionName,
            int anchorCount,
            boolean anchorless,
            int distBlocks,
            List<DetectedBuffInfo> activeBuffs
    ) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(name != null ? name : "");
            buf.writeUtf(factionName != null ? factionName : "");
            buf.writeInt(colorRgb);
            buf.writeVarInt(tier);
            buf.writeUtf(directionName != null ? directionName : "");
            buf.writeVarInt(anchorCount);
            buf.writeBoolean(anchorless);
            buf.writeVarInt(distBlocks);
            buf.writeVarInt(activeBuffs.size());
            for (DetectedBuffInfo b : activeBuffs) {
                b.write(buf);
            }
        }

        public static DetectedTownInfo read(FriendlyByteBuf buf) {
            String name = buf.readUtf();
            String facName = buf.readUtf();
            int color = buf.readInt();
            int tier = buf.readVarInt();
            String dirName = buf.readUtf();
            int anchors = buf.readVarInt();
            boolean anchorless = buf.readBoolean();
            int dist = buf.readVarInt();
            int bCount = buf.readVarInt();
            List<DetectedBuffInfo> buffs = new ArrayList<>(bCount);
            for (int i = 0; i < bCount; i++) {
                buffs.add(DetectedBuffInfo.read(buf));
            }
            return new DetectedTownInfo(name, facName, color, tier, dirName, anchors, anchorless, dist, buffs);
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(blockPos);
        buf.writeVarInt(mode);
        buf.writeVarInt(tuningProgress);
        buf.writeVarInt(tuningTotal);
        buf.writeVarInt(radiusBlocks);
        buf.writeBoolean(blockSpread);
        buf.writeUtf(defaultCostItem != null ? defaultCostItem : "");
        buf.writeVarInt(spreadBlockCost);
        buf.writeVarInt(selectedBuffIds.size());
        for (String id : selectedBuffIds) {
            buf.writeUtf(id);
        }
        buf.writeVarInt(towns.size());
        for (DetectedTownInfo t : towns) {
            t.write(buf);
        }
    }

    public static SuppressorOpenScreenPayload read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int mode = buf.readVarInt();
        int prog = buf.readVarInt();
        int total = buf.readVarInt();
        int radius = buf.readVarInt();
        boolean blockSpread = buf.readBoolean();
        String costItem = buf.readUtf();
        int spreadCost = buf.readVarInt();
        int sCount = buf.readVarInt();
        List<String> selected = new ArrayList<>(sCount);
        for (int i = 0; i < sCount; i++) {
            selected.add(buf.readUtf());
        }
        int tCount = buf.readVarInt();
        List<DetectedTownInfo> towns = new ArrayList<>(tCount);
        for (int i = 0; i < tCount; i++) {
            towns.add(DetectedTownInfo.read(buf));
        }
        return new SuppressorOpenScreenPayload(pos, mode, prog, total, radius, blockSpread, costItem, spreadCost, selected, towns);
    }
}
