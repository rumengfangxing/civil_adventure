package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * 旅客贸易状态同步数据包 (S2C)：
 * 下发当前玩家在面对该旅客时的积分存折与各货品的剩余库存。
 */
public class TravelerSyncPayload {

    public final int travelerEntityId;
    public final int playerPoints;
    public final List<Integer> tradeStocks;
    public final boolean completedTriple;

    public TravelerSyncPayload(int travelerEntityId, int playerPoints, List<Integer> tradeStocks, boolean completedTriple) {
        this.travelerEntityId = travelerEntityId;
        this.playerPoints = playerPoints;
        this.tradeStocks = tradeStocks != null ? tradeStocks : List.of();
        this.completedTriple = completedTriple;
    }

    public static void write(TravelerSyncPayload pkt, FriendlyByteBuf buf) {
        buf.writeInt(pkt.travelerEntityId);
        buf.writeInt(pkt.playerPoints);
        buf.writeBoolean(pkt.completedTriple);
        buf.writeInt(pkt.tradeStocks.size());
        for (int s : pkt.tradeStocks) {
            buf.writeInt(s);
        }
    }

    public static TravelerSyncPayload read(FriendlyByteBuf buf) {
        int id = buf.readInt();
        int pts = buf.readInt();
        boolean triple = buf.readBoolean();
        int size = buf.readInt();
        List<Integer> stocks = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            stocks.add(buf.readInt());
        }
        return new TravelerSyncPayload(id, pts, stocks, triple);
    }
}
