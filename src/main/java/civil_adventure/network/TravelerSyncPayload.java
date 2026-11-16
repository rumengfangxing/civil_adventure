package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 旅客贸易状态同步数据包 (S2C)：
 * 下发当前玩家在面对该旅客时的积分存折、货品清单（含物品、费用、库存）与大满贯状态。
 */
public class TravelerSyncPayload {

    public record SyncedTrade(ItemStack result, int cost, int stock) {
        public static void write(FriendlyByteBuf buf, SyncedTrade trade) {
            buf.writeItem(trade.result);
            buf.writeInt(trade.cost);
            buf.writeInt(trade.stock);
        }

        public static SyncedTrade read(FriendlyByteBuf buf) {
            ItemStack item = buf.readItem();
            int cost = buf.readInt();
            int stock = buf.readInt();
            return new SyncedTrade(item, cost, stock);
        }
    }

    public final int travelerEntityId;
    public final int playerPoints;
    public final List<SyncedTrade> trades;
    public final boolean completedTriple;

    public TravelerSyncPayload(int travelerEntityId, int playerPoints, List<SyncedTrade> trades, boolean completedTriple) {
        this.travelerEntityId = travelerEntityId;
        this.playerPoints = playerPoints;
        this.trades = trades != null ? trades : List.of();
        this.completedTriple = completedTriple;
    }

    public static void write(TravelerSyncPayload pkt, FriendlyByteBuf buf) {
        buf.writeInt(pkt.travelerEntityId);
        buf.writeInt(pkt.playerPoints);
        buf.writeBoolean(pkt.completedTriple);
        buf.writeInt(pkt.trades.size());
        for (SyncedTrade tr : pkt.trades) {
            SyncedTrade.write(buf, tr);
        }
    }

    public static TravelerSyncPayload read(FriendlyByteBuf buf) {
        int id = buf.readInt();
        int pts = buf.readInt();
        boolean triple = buf.readBoolean();
        int size = buf.readInt();
        List<SyncedTrade> trades = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            trades.add(SyncedTrade.read(buf));
        }
        return new TravelerSyncPayload(id, pts, trades, triple);
    }
}
