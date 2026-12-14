package civil_adventure.block;

import civil_adventure.CivilAdventureMod;
import civil_adventure.network.WorldTerminalSyncPayload;
import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;

/**
 * 世界终端方块：
 * 多玩家可连入同一个维度持久化情报库，按需录入本地侦察情报、拉取共享全局战报，并与 Xaero 世界地图深度联动。
 */
public class WorldTerminalBlock extends Block implements EntityBlock {

    public WorldTerminalBlock(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;

        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            WorldTerminalStorage storage = WorldTerminalStorage.get(serverLevel);
            WorldTerminalSyncPayload pkt = new WorldTerminalSyncPayload(
                    serverLevel.dimension().location(),
                    storage.getRevision(),
                    true,
                    true,
                    new ArrayList<>(storage.getChunks()),
                    new ArrayList<>(storage.getTowns())
            );
            CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> serverPlayer), pkt);
        }
        return InteractionResult.SUCCESS;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WorldTerminalBlockEntity(pos, state);
    }
}
