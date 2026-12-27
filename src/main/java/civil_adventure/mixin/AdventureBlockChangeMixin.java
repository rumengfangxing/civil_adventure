package civil_adventure.mixin;

import civil_adventure.CivilAdventureMod;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.override.CivillisStructureTracker;
import civil_adventure.score.AdventureBlockLoader;
import civil_adventure.score.AdventureScoreService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 拦截 Level.setBlock 捕获方块变化：
 * 1. 当冒险区方块被放置/破坏时，标记脏区块触发防抖分数重算；
 * 2. 当玩家拆除敌对派系危险方块时，同步按权重等比例削减所在区块未肃清结构的剩余分，
 *    使玩家无需压制核心也能通过“拆毁感染/敌对建筑方块”直观攻克结构据点；
 * 3. 当玩家在已有聚类内建造普通建筑（提高文礼文明分）时，同样触发区块重算，支持文明反推冒险区。
 */
@Mixin(Level.class)
public class AdventureBlockChangeMixin {

    @Unique
    private record PosStateSnapshot(BlockPos pos, BlockState state) {}

    @Unique
    private static final ThreadLocal<ArrayDeque<PosStateSnapshot>> civilAdventure$oldStateStack =
        ThreadLocal.withInitial(() -> new ArrayDeque<>(8));

    @Inject(
        method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("HEAD")
    )
    private void civilAdventure$captureOldState(BlockPos pos, BlockState state, int flags, int recursionLeft,
                                                CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerLevel level) {
            ArrayDeque<PosStateSnapshot> stack = civilAdventure$oldStateStack.get();
            if (stack.size() > 64) {
                stack.clear(); // [修复 M-04] 异常逃逸自愈保护
            }
            stack.push(new PosStateSnapshot(pos.immutable(), level.getBlockState(pos)));
        }
    }

    @Inject(
        method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("RETURN")
    )
    private void civilAdventure$onBlockSet(BlockPos pos, BlockState newState, int flags, int recursionLeft,
                                           CallbackInfoReturnable<Boolean> cir) {
        // 1. 先拦截非 ServerLevel，彻底杜绝 ClientLevel 线程触发 ThreadLocal 初始化
        if (!((Object) this instanceof ServerLevel level)) return;

        // 2. 弹出匹配的坐标快照，保留空 ArrayDeque 实例在 ThreadLocal 中复用，严禁每次 remove()
        ArrayDeque<PosStateSnapshot> stack = civilAdventure$oldStateStack.get();
        PosStateSnapshot matched = null;
        while (!stack.isEmpty()) {
            PosStateSnapshot top = stack.pop();
            if (top.pos().equals(pos)) {
                matched = top;
                break;
            }
        }

        if (!cir.getReturnValue() || matched == null) return;

        BlockState oldState = matched.state();
        if (oldState.is(newState.getBlock())) return;

        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return;

        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        ResourceLocation dim = level.dimension().location();
        if (civil_adventure.config.AdventureConfig.isDimensionExcluded(dim)) return;

        boolean oldIsAdventure = (oldState != null && (
            FactionRegistry.isAnyFactionBlock(oldState) ||
            AdventureBlockLoader.hasWeight(oldState.getBlock())
        ));
        boolean newIsAdventure = (newState != null && (
            FactionRegistry.isAnyFactionBlock(newState) ||
            AdventureBlockLoader.hasWeight(newState.getBlock())
        ));

        if (!oldIsAdventure && !newIsAdventure) {
            // 若方块变化发生在已有宏观聚类内，仍触发防抖重算以便文礼文明分及时反推冒险区
            if (svc.getClusterAt(level, cx, cz) != null) {
                svc.markDirty(dim, cx, cz);
            }
            return;
        }

        // 破坏敌对派系方块时，同步削减该区块活跃结构的剩余基础分，支持拆毁核心/建筑攻克敌对城镇
        if (oldIsAdventure && !newIsAdventure) {
            Block brokenBlock = oldState.getBlock();
            List<CivillisStructureTracker.ActiveStructure> activeStructs =
                    CivillisStructureTracker.getActiveStructures(level, cx, cz);
            if (!activeStructs.isEmpty()) {
                double totalDeducted = 0.0;
                Set<Long> processedRoots = new HashSet<>();
                for (CivillisStructureTracker.ActiveStructure as : activeStructs) {
                    if (as.faction().isCivilization()) continue;
                    double weight = as.faction().getBlockWeight(brokenBlock);
                    if (weight <= 0.0 && as.faction().isAdventure()) {
                        weight = AdventureBlockLoader.getWeight(brokenBlock);
                    }
                    if (weight <= 0.0) continue;
                    if (!processedRoots.add(as.rootKey())) continue;

                    double structDamage = Math.max(1.0, weight * 2.5);
                    totalDeducted += CivillisStructureTracker.reduceStructureScore(
                            level, as.rootKey(), structDamage, as.initialBaseScore());
                }
                if (totalDeducted > 0.0) {
                    MacroCluster cluster = svc.getClusterAt(level, cx, cz);
                    if (cluster != null && cluster.hasDominance() && cluster.getDominantIndex() > 0) {
                        svc.getNodeManager(dim).onThreatDeducted(level, cluster, (float) totalDeducted);
                    }
                }
            }
        }

        svc.markDirty(dim, cx, cz);
    }
}
