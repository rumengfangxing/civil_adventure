package civil_adventure.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/**
 * 市政方碑与联邦操作数据包 (C2S)：
 * 客户端向服务端发起城镇升级、改名、联邦创立与跳转接管指令。
 */
public class TownHallActionPayload {

    public enum ActionType {
        UPGRADE,
        RENAME,
        CREATE_FEDERATION,
        JOIN_FEDERATION,
        LEAVE_FEDERATION,
        SWITCH_VIEW
    }

    public final ActionType action;
    public final UUID targetTownId;
    public final String stringArg;
    public final UUID uuidArg;

    public TownHallActionPayload(ActionType action, UUID targetTownId, String stringArg, UUID uuidArg) {
        this.action = action;
        this.targetTownId = targetTownId;
        this.stringArg = stringArg != null ? stringArg : "";
        this.uuidArg = uuidArg;
    }

    public static TownHallActionPayload upgrade(UUID townId, String buffOfferId) {
        return new TownHallActionPayload(ActionType.UPGRADE, townId, buffOfferId, null);
    }

    public static TownHallActionPayload rename(UUID townId, String newName) {
        return new TownHallActionPayload(ActionType.RENAME, townId, newName, null);
    }

    public static TownHallActionPayload createFederation(UUID townId, String fedName) {
        return new TownHallActionPayload(ActionType.CREATE_FEDERATION, townId, fedName, null);
    }

    public static TownHallActionPayload joinFederation(UUID townId, UUID fedId) {
        return new TownHallActionPayload(ActionType.JOIN_FEDERATION, townId, null, fedId);
    }

    public static TownHallActionPayload leaveFederation(UUID townId) {
        return new TownHallActionPayload(ActionType.LEAVE_FEDERATION, townId, null, null);
    }

    public static TownHallActionPayload switchView(UUID targetTownId) {
        return new TownHallActionPayload(ActionType.SWITCH_VIEW, targetTownId, null, null);
    }

    public static void write(TownHallActionPayload pkt, FriendlyByteBuf buf) {
        buf.writeEnum(pkt.action);
        buf.writeUUID(pkt.targetTownId);
        buf.writeUtf(pkt.stringArg);
        buf.writeBoolean(pkt.uuidArg != null);
        if (pkt.uuidArg != null) {
            buf.writeUUID(pkt.uuidArg);
        }
    }

    public static TownHallActionPayload read(FriendlyByteBuf buf) {
        ActionType act = buf.readEnum(ActionType.class);
        UUID tId = buf.readUUID();
        String str = buf.readUtf();
        UUID uArg = buf.readBoolean() ? buf.readUUID() : null;
        return new TownHallActionPayload(act, tId, str, uArg);
    }
}
