package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * 旅客交互与贸易数据包 (C2S)：
 * 客户端向服务端发起提交物资或兑换货品指令。
 */
public class TravelerTradePayload {

    public enum Action {
        SUBMIT_ITEM,
        BUY_TRADE,
        BUY_ALL_TRADE,
        SWITCH_TAB
    }

    public final int travelerEntityId;
    public final Action action;
    public final int tradeIndex;

    public TravelerTradePayload(int travelerEntityId, Action action, int tradeIndex) {
        this.travelerEntityId = travelerEntityId;
        this.action = action;
        this.tradeIndex = tradeIndex;
    }

    public static TravelerTradePayload submitItem(int entityId) {
        return new TravelerTradePayload(entityId, Action.SUBMIT_ITEM, 0);
    }

    public static TravelerTradePayload buyTrade(int entityId, int tradeIndex, boolean buyAll) {
        return new TravelerTradePayload(entityId, buyAll ? Action.BUY_ALL_TRADE : Action.BUY_TRADE, tradeIndex);
    }

    public static TravelerTradePayload switchTab(int entityId, int tabOrdinal) {
        return new TravelerTradePayload(entityId, Action.SWITCH_TAB, tabOrdinal);
    }

    public static void write(TravelerTradePayload pkt, FriendlyByteBuf buf) {
        buf.writeInt(pkt.travelerEntityId);
        buf.writeEnum(pkt.action);
        buf.writeInt(pkt.tradeIndex);
    }

    public static TravelerTradePayload read(FriendlyByteBuf buf) {
        int id = buf.readInt();
        Action act = buf.readEnum(Action.class);
        int idx = buf.readInt();
        return new TravelerTradePayload(id, act, idx);
    }
}
