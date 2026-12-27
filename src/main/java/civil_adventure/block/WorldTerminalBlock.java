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

/**
 * 世界终端方块：
 * 右键打开终端即同步最新持久化情报与压制器实时遥测，并在客户端直接进入 Xaero 战术大地图模式。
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
            for (WorldTerminalSyncPayload pkt : storage.buildSyncPayloads(serverLevel, serverPlayer, pos, 0L, true)) {
                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> serverPlayer), pkt);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WorldTerminalBlockEntity(pos, state);
    }
}
