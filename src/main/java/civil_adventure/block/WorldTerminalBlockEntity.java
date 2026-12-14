package civil_adventure.block;

import civil_adventure.CivilAdventureMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 世界终端方块实体（轻量级，无每 tick 轮询开销）。
 */
public class WorldTerminalBlockEntity extends BlockEntity {

    public WorldTerminalBlockEntity(BlockPos pos, BlockState state) {
        super(CivilAdventureMod.WORLD_TERMINAL_BLOCK_ENTITY.get(), pos, state);
    }
}
