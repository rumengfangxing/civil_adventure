package civil_adventure.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 市政方碑与联邦面板同步数据包 (S2C)：
 * 下发当前查看的城镇信息（含村庄依附状态、基础设施评估、已收编属性、合并讲台增益）、
 * 联邦影响力与全联邦子城镇列表。
 */
public class TownHallSyncPayload {

    public record SubTownEntry(
            UUID id,
            String name,
            int level,
            BlockPos pos,
            int buffCount,
            boolean isCurrent,
            double civilScore,
            int reputation,
            boolean incorporated,
            int villagers,
            int beds
    ) {
        public static void write(FriendlyByteBuf buf, SubTownEntry entry) {
            buf.writeUUID(entry.id);
            buf.writeUtf(entry.name);
            buf.writeInt(entry.level);
            buf.writeBlockPos(entry.pos);
            buf.writeInt(entry.buffCount);
            buf.writeBoolean(entry.isCurrent);
            buf.writeDouble(entry.civilScore);
            buf.writeInt(entry.reputation);
            buf.writeBoolean(entry.incorporated);
            buf.writeInt(entry.villagers);
            buf.writeInt(entry.beds);
        }

        public static SubTownEntry read(FriendlyByteBuf buf) {
            return new SubTownEntry(
                    buf.readUUID(),
                    buf.readUtf(),
                    buf.readInt(),
                    buf.readBlockPos(),
                    buf.readInt(),
                    buf.readBoolean(),
                    buf.readDouble(),
                    buf.readInt(),
                    buf.readBoolean(),
                    buf.readInt(),
                    buf.readInt()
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

    // 村庄依附与共存属性
    public final boolean incorporated;
    public final int villagers;
    public final int beds;
    public final int workstations;
    public final double civilScore;
    public final double baselineCivilScore;
    public final int buyoutPrice;
    public final int reputation;
    public final int linkedTcCount;

    // 联邦属性
    public final boolean inFederation;
    public final UUID federationId;
    public final String federationName;
    public final String leaderName;
    public final boolean isLeader;
    public final double totalCivilScore;
    public final int totalReputation;
    public final int influenceRadiusChunks;
    public final List<SubTownEntry> subTowns;

    public TownHallSyncPayload(
            UUID viewingTownId, String townName, int level, String ownerName,
            BlockPos pos, boolean isRemote, List<String> activeBuffs,
            boolean incorporated, int villagers, int beds, int workstations,
            double civilScore, double baselineCivilScore, int buyoutPrice, int reputation, int linkedTcCount,
            boolean inFederation, UUID federationId, String federationName,
            String leaderName, boolean isLeader, double totalCivilScore,
            int totalReputation, int influenceRadiusChunks, List<SubTownEntry> subTowns
    ) {
        this.viewingTownId = viewingTownId;
        this.townName = townName;
        this.level = level;
        this.ownerName = ownerName;
        this.pos = pos;
        this.isRemote = isRemote;
        this.activeBuffs = activeBuffs != null ? activeBuffs : List.of();
        this.incorporated = incorporated;
        this.villagers = villagers;
        this.beds = beds;
        this.workstations = workstations;
        this.civilScore = civilScore;
        this.baselineCivilScore = baselineCivilScore;
        this.buyoutPrice = buyoutPrice;
        this.reputation = reputation;
        this.linkedTcCount = linkedTcCount;
        this.inFederation = inFederation;
        this.federationId = federationId;
        this.federationName = federationName;
        this.leaderName = leaderName;
        this.isLeader = isLeader;
        this.totalCivilScore = totalCivilScore;
        this.totalReputation = totalReputation;
        this.influenceRadiusChunks = influenceRadiusChunks;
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

        buf.writeBoolean(pkt.incorporated);
        buf.writeInt(pkt.villagers);
        buf.writeInt(pkt.beds);
        buf.writeInt(pkt.workstations);
        buf.writeDouble(pkt.civilScore);
        buf.writeDouble(pkt.baselineCivilScore);
        buf.writeInt(pkt.buyoutPrice);
        buf.writeInt(pkt.reputation);
        buf.writeInt(pkt.linkedTcCount);

        buf.writeBoolean(pkt.inFederation);
        if (pkt.inFederation) {
            buf.writeUUID(pkt.federationId);
            buf.writeUtf(pkt.federationName != null ? pkt.federationName : "");
            buf.writeUtf(pkt.leaderName != null ? pkt.leaderName : "");
            buf.writeBoolean(pkt.isLeader);
            buf.writeDouble(pkt.totalCivilScore);
            buf.writeInt(pkt.totalReputation);
            buf.writeInt(pkt.influenceRadiusChunks);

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

        boolean incorporated = buf.readBoolean();
        int villagers = buf.readInt();
        int beds = buf.readInt();
        int workstations = buf.readInt();
        double civilScore = buf.readDouble();
        double baselineCivilScore = buf.readDouble();
        int buyoutPrice = buf.readInt();
        int reputation = buf.readInt();
        int linkedTcCount = buf.readInt();

        boolean inFed = buf.readBoolean();
        UUID fedId = null;
        String fName = "";
        String lName = "";
        boolean isLead = false;
        double totalCivilScore = 0.0;
        int totalReputation = 0;
        int influenceRadiusChunks = 0;
        List<SubTownEntry> subs = new ArrayList<>();

        if (inFed) {
            fedId = buf.readUUID();
            fName = buf.readUtf();
            lName = buf.readUtf();
            isLead = buf.readBoolean();
            totalCivilScore = buf.readDouble();
            totalReputation = buf.readInt();
            influenceRadiusChunks = buf.readInt();

            int sSize = buf.readInt();
            for (int i = 0; i < sSize; i++) {
                subs.add(SubTownEntry.read(buf));
            }
        }

        return new TownHallSyncPayload(
                vId, tName, lvl, oName, pos, isRemote, buffs,
                incorporated, villagers, beds, workstations, civilScore, baselineCivilScore, buyoutPrice, reputation, linkedTcCount,
                inFed, fedId, fName, lName, isLead, totalCivilScore, totalReputation, influenceRadiusChunks, subs
        );
    }
}
