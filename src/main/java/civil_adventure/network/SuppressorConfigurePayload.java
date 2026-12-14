package civil_adventure.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端→服务端：玩家在压制器界面确认自选镇压条目、封锁蔓延开关以及启动/关闭指令。
 */
public record SuppressorConfigurePayload(
        BlockPos blockPos,
        List<String> selectedBuffIds,
        boolean blockSpread,
        boolean activate
) {
    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(blockPos);
        buf.writeVarInt(selectedBuffIds.size());
        for (String id : selectedBuffIds) {
            buf.writeUtf(id != null ? id : "");
        }
        buf.writeBoolean(blockSpread);
        buf.writeBoolean(activate);
    }

    public static SuppressorConfigurePayload read(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        int count = buf.readVarInt();
        if (count < 0 || count > 64) {
            throw new IllegalArgumentException("Invalid suppressor buff count: " + count);
        }
        List<String> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(buf.readUtf());
        }
        boolean blockSpread = buf.readBoolean();
        boolean activate = buf.readBoolean();
        return new SuppressorConfigurePayload(pos, list, blockSpread, activate);
    }
}
