package civil_adventure.network;

import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * 服务端→客户端：世界终端同步包
 * - 头部内嵌字符串字典表，将单条区块体积从 ~80B 压至 ~14B；
 * - 支持全量 (fullSync=true) 与真增量 (fullSync=false + removed tombstones)；
 * - 实时附带压制器遥测与战术标注/表情回应状态。
 */
public record WorldTerminalSyncPayload(
        ResourceLocation dimension,
        BlockPos terminalPos,
        long revision,
        boolean openScreen,
        boolean hasData,
        boolean fullSync,
        List<WorldTerminalStorage.RecordedChunkIntel> chunks,
        List<Long> removedChunks,
        List<WorldTerminalStorage.RecordedTownIntel> towns,
        List<UUID> removedTowns,
        List<WorldTerminalStorage.TacticalPinView> pins,
        List<UUID> removedPins,
        List<WorldTerminalStorage.SuppressorTelemetry> suppressors
) {
    private static int intern(List<String> dict, Map<String, Integer> index, String s) {
        String val = s != null ? s : "";
        return index.computeIfAbsent(val, k -> {
            int i = dict.size();
            dict.add(k);
            return i;
        });
    }

    private static String resolve(List<String> dict, int idx) {
        return (idx >= 0 && idx < dict.size()) ? dict.get(idx) : "";
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeBlockPos(terminalPos != null ? terminalPos : BlockPos.ZERO);
        buf.writeVarLong(revision);
        buf.writeBoolean(openScreen);
        buf.writeBoolean(hasData);
        buf.writeBoolean(fullSync);

        // 实时压制器遥测始终下发（体积极小）
        buf.writeVarInt(suppressors.size());
        for (WorldTerminalStorage.SuppressorTelemetry s : suppressors) {
            buf.writeInt(s.x());
            buf.writeInt(s.y());
            buf.writeInt(s.z());
            buf.writeVarInt(s.radiusBlocks());
            buf.writeVarInt(s.jammedBuffCount());
            buf.writeBoolean(s.blockSpread());
        }

        if (!hasData) return;

        // 构建字符串字典表（压缩重复的派系 ID / 名称 / 录入者名）
        List<String> dict = new ArrayList<>();
        Map<String, Integer> dictIdx = new HashMap<>();
        for (WorldTerminalStorage.RecordedChunkIntel c : chunks) {
            intern(dict, dictIdx, c.factionId());
            intern(dict, dictIdx, c.factionName());
            intern(dict, dictIdx, c.recorder());
        }
        for (WorldTerminalStorage.RecordedTownIntel t : towns) {
            intern(dict, dictIdx, t.factionId());
            intern(dict, dictIdx, t.factionName());
            intern(dict, dictIdx, t.recorder());
            intern(dict, dictIdx, t.directionName());
        }
        for (WorldTerminalStorage.TacticalPinView p : pins) {
            intern(dict, dictIdx, p.authorName());
            intern(dict, dictIdx, p.iconId());
        }

        buf.writeVarInt(dict.size());
        for (String s : dict) {
            buf.writeUtf(s);
        }

        // 1. 区块层
        buf.writeVarInt(chunks.size());
        for (WorldTerminalStorage.RecordedChunkIntel c : chunks) {
            buf.writeLong(c.chunkKey());
            buf.writeVarInt(intern(dict, dictIdx, c.factionId()));
            buf.writeVarInt(intern(dict, dictIdx, c.factionName()));
            buf.writeInt(c.colorRgb());
            buf.writeVarLong(c.recordedDay());
            buf.writeVarInt(intern(dict, dictIdx, c.recorder()));
        }
        buf.writeVarInt(removedChunks.size());
        for (Long k : removedChunks) {
            buf.writeLong(k);
        }

        // 2. 敌对据点层
        buf.writeVarInt(towns.size());
        for (WorldTerminalStorage.RecordedTownIntel t : towns) {
            buf.writeUUID(t.townId());
            buf.writeUtf(t.name() != null ? t.name() : "");
            buf.writeVarInt(intern(dict, dictIdx, t.factionId()));
            buf.writeVarInt(intern(dict, dictIdx, t.factionName()));
            buf.writeInt(t.colorRgb());
            buf.writeInt(t.x());
            buf.writeInt(t.y());
            buf.writeInt(t.z());
            buf.writeVarInt(t.tier());
            buf.writeVarInt(intern(dict, dictIdx, t.directionName()));
            buf.writeVarInt(t.anchorCount());
            buf.writeBoolean(t.anchorless());
            buf.writeVarLong(t.recordedDay());
            buf.writeVarInt(intern(dict, dictIdx, t.recorder()));
        }
        buf.writeVarInt(removedTowns.size());
        for (UUID id : removedTowns) {
            buf.writeUUID(id);
        }

        // 3. 战术标注与表情回应层
        buf.writeVarInt(pins.size());
        for (WorldTerminalStorage.TacticalPinView p : pins) {
            buf.writeUUID(p.pinId());
            buf.writeInt(p.x());
            buf.writeInt(p.y());
            buf.writeInt(p.z());
            buf.writeVarInt(intern(dict, dictIdx, p.iconId()));
            buf.writeUtf(p.text() != null ? p.text() : "");
            buf.writeUUID(p.authorUuid());
            buf.writeVarInt(intern(dict, dictIdx, p.authorName()));
            buf.writeVarLong(p.createdDay());
            buf.writeVarInt(p.reactions().size());
            for (WorldTerminalStorage.ReactionSummary r : p.reactions()) {
                buf.writeUtf(r.iconId());
                buf.writeVarInt(r.count());
                buf.writeBoolean(r.reactedByMe());
            }
        }
        buf.writeVarInt(removedPins.size());
        for (UUID id : removedPins) {
            buf.writeUUID(id);
        }
    }

    public static WorldTerminalSyncPayload read(FriendlyByteBuf buf) {
        ResourceLocation dim = buf.readResourceLocation();
        BlockPos tPos = buf.readBlockPos();
        long rev = buf.readVarLong();
        boolean open = buf.readBoolean();
        boolean hasData = buf.readBoolean();
        boolean fullSync = buf.readBoolean();

        int sCount = buf.readVarInt();
        List<WorldTerminalStorage.SuppressorTelemetry> suppressors = new ArrayList<>(Math.max(0, sCount));
        for (int i = 0; i < sCount; i++) {
            suppressors.add(new WorldTerminalStorage.SuppressorTelemetry(
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean()
            ));
        }

        if (!hasData) {
            return new WorldTerminalSyncPayload(
                    dim, tPos, rev, open, false, fullSync,
                    List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), suppressors
            );
        }

        int dCount = buf.readVarInt();
        List<String> dict = new ArrayList<>(Math.max(0, dCount));
        for (int i = 0; i < dCount; i++) {
            dict.add(buf.readUtf());
        }

        int cCount = buf.readVarInt();
        List<WorldTerminalStorage.RecordedChunkIntel> chunks = new ArrayList<>(Math.max(0, cCount));
        for (int i = 0; i < cCount; i++) {
            chunks.add(new WorldTerminalStorage.RecordedChunkIntel(
                    buf.readLong(),
                    resolve(dict, buf.readVarInt()),
                    resolve(dict, buf.readVarInt()),
                    buf.readInt(),
                    buf.readVarLong(),
                    resolve(dict, buf.readVarInt())
            ));
        }
        int rcCount = buf.readVarInt();
        List<Long> removedChunks = new ArrayList<>(Math.max(0, rcCount));
        for (int i = 0; i < rcCount; i++) {
            removedChunks.add(buf.readLong());
        }

        int tCount = buf.readVarInt();
        List<WorldTerminalStorage.RecordedTownIntel> towns = new ArrayList<>(Math.max(0, tCount));
        for (int i = 0; i < tCount; i++) {
            towns.add(new WorldTerminalStorage.RecordedTownIntel(
                    buf.readUUID(),
                    buf.readUtf(),
                    resolve(dict, buf.readVarInt()),
                    resolve(dict, buf.readVarInt()),
                    buf.readInt(),
                    buf.readInt(), buf.readInt(), buf.readInt(),
                    buf.readVarInt(),
                    resolve(dict, buf.readVarInt()),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarLong(),
                    resolve(dict, buf.readVarInt())
            ));
        }
        int rtCount = buf.readVarInt();
        List<UUID> removedTowns = new ArrayList<>(Math.max(0, rtCount));
        for (int i = 0; i < rtCount; i++) {
            removedTowns.add(buf.readUUID());
        }

        int pCount = buf.readVarInt();
        List<WorldTerminalStorage.TacticalPinView> pins = new ArrayList<>(Math.max(0, pCount));
        for (int i = 0; i < pCount; i++) {
            UUID pid = buf.readUUID();
            int px = buf.readInt(), py = buf.readInt(), pz = buf.readInt();
            String iconId = resolve(dict, buf.readVarInt());
            String text = buf.readUtf();
            UUID authorUuid = buf.readUUID();
            String authorName = resolve(dict, buf.readVarInt());
            long day = buf.readVarLong();
            int rCount = buf.readVarInt();
            List<WorldTerminalStorage.ReactionSummary> reacts = new ArrayList<>(Math.max(0, rCount));
            for (int j = 0; j < rCount; j++) {
                reacts.add(new WorldTerminalStorage.ReactionSummary(
                        buf.readUtf(), buf.readVarInt(), buf.readBoolean()
                ));
            }
            pins.add(new WorldTerminalStorage.TacticalPinView(
                    pid, px, py, pz, iconId, text, authorUuid, authorName, day, reacts
            ));
        }
        int rpCount = buf.readVarInt();
        List<UUID> removedPins = new ArrayList<>(Math.max(0, rpCount));
        for (int i = 0; i < rpCount; i++) {
            removedPins.add(buf.readUUID());
        }

        return new WorldTerminalSyncPayload(
                dim, tPos, rev, open, true, fullSync,
                chunks, removedChunks, towns, removedTowns, pins, removedPins, suppressors
        );
    }
}
