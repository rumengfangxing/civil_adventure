package civil_adventure.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 市政方碑与联邦面板同步数据包 (S2C)：
 * 下发当前查看的城镇信息、联邦状态以及全联邦子城镇列表。
 */
public class TownHallSyncPayload {

    public record SubTownEntry(UUID id, String name, int level, BlockPos pos, int buffCount, boolean isCurrent) {
        public static void write(FriendlyByteBuf buf, SubTownEntry entry) {
            buf.writeUUID(entry.id);
            buf.writeUtf(entry.name);
            buf.writeInt(entry.level);
            buf.writeBlockPos(entry.pos);
            buf.writeInt(entry.buffCount);
            buf.writeBoolean(entry.isCurrent);
        }

        public static SubTownEntry read(FriendlyByteBuf buf) {
            return new SubTownEntry(
                    buf.readUUID(),
                    buf.readUtf(),
                    buf.readInt(),
                    buf.readBlockPos(),
                    buf.readInt(),
                    buf.readBoolean()
            );
        }
    }

    public final UUID viewingTownId;
    public final String townName;
    public final int level;
    public final String ownerName;
    public final BlockPos pos;
    public final boolean isRemote;
    public final List<String> activeBuffs;

    public final boolean inFederation;
    public final UUID federationId;
    public final String federationName;
    public final String leaderName;
    public final boolean isLeader;
    public final List<SubTownEntry> subTowns;

    public TownHallSyncPayload(UUID viewingTownId, String townName, int level, String ownerName,
                               BlockPos pos, boolean isRemote, List<String> activeBuffs,
                               boolean inFederation, UUID federationId, String federationName,
                               String leaderName, boolean isLeader, List<SubTownEntry> subTowns) {
        this.viewingTownId = viewingTownId;
        this.townName = townName;
        this.level = level;
        this.ownerName = ownerName;
        this.pos = pos;
        this.isRemote = isRemote;
        this.activeBuffs = activeBuffs != null ? activeBuffs : List.of();
        this.inFederation = inFederation;
        this.federationId = federationId;
        this.federationName = federationName;
        this.leaderName = leaderName;
        this.isLeader = isLeader;
        this.subTowns = subTowns != null ? subTowns : List.of();
    }

    public static void write(TownHallSyncPayload pkt, FriendlyByteBuf buf) {
        buf.writeUUID(pkt.viewingTownId);
        buf.writeUtf(pkt.townName);
        buf.writeInt(pkt.level);
        buf.writeUtf(pkt.ownerName);
        buf.writeBlockPos(pkt.pos);
        buf.writeBoolean(pkt.isRemote);

        buf.writeInt(pkt.activeBuffs.size());
        for (String b : pkt.activeBuffs) {
            buf.writeUtf(b);
        }

        buf.writeBoolean(pkt.inFederation);
        if (pkt.inFederation) {
            buf.writeUUID(pkt.federationId);
            buf.writeUtf(pkt.federationName != null ? pkt.federationName : "");
            buf.writeUtf(pkt.leaderName != null ? pkt.leaderName : "");
            buf.writeBoolean(pkt.isLeader);

            buf.writeInt(pkt.subTowns.size());
            for (SubTownEntry st : pkt.subTowns) {
                SubTownEntry.write(buf, st);
            }
        }
    }

    public static TownHallSyncPayload read(FriendlyByteBuf buf) {
        UUID vId = buf.readUUID();
        String tName = buf.readUtf();
        int lvl = buf.readInt();
        String oName = buf.readUtf();
        BlockPos pos = buf.readBlockPos();
        boolean isRemote = buf.readBoolean();

        int bSize = buf.readInt();
        List<String> buffs = new ArrayList<>(bSize);
        for (int i = 0; i < bSize; i++) {
            buffs.add(buf.readUtf());
        }

        boolean inFed = buf.readBoolean();
        UUID fedId = null;
        String fName = "";
        String lName = "";
        boolean isLead = false;
        List<SubTownEntry> subs = new ArrayList<>();

        if (inFed) {
            fedId = buf.readUUID();
            fName = buf.readUtf();
            lName = buf.readUtf();
            isLead = buf.readBoolean();

            int sSize = buf.readInt();
            for (int i = 0; i < sSize; i++) {
                subs.add(SubTownEntry.read(buf));
            }
        }

        return new TownHallSyncPayload(vId, tName, lvl, oName, pos, isRemote, buffs,
                inFed, fedId, fName, lName, isLead, subs);
    }
}
