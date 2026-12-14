package civil_adventure.block;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 维度级活跃压制器战术干扰场注册表：
 * - 跟踪所有正在运行中的压制器（含玩家自选镇压的增幅条目 ID 集合、是否封锁蔓延、作用半径）
 * - 为 EntityFactionTagManager（实时切断被镇压的城镇增益）与结构/蔓延封锁提供 O(N) 高速查询。
 */
public final class SuppressorRegistry {

    public record ActiveJammer(
            BlockPos pos,
            int radiusBlocks,
            Set<String> jammedBuffIds,
            boolean blockSpread
    ) {
        public boolean covers(BlockPos target) {
            if (target == null) return false;
            double dx = pos.getX() - target.getX();
            double dz = pos.getZ() - target.getZ();
            return (dx * dx + dz * dz) <= (double) radiusBlocks * radiusBlocks;
        }
    }

    private static final Map<ResourceLocation, Map<BlockPos, ActiveJammer>> ACTIVE = new ConcurrentHashMap<>();

    private SuppressorRegistry() {}

    public static void register(ServerLevel level, BlockPos pos, int radiusBlocks,
                                Set<String> jammedBuffIds, boolean blockSpread) {
        if (level == null || pos == null) return;
        ResourceLocation dim = level.dimension().location();
        Set<String> copy = jammedBuffIds != null ? Set.copyOf(jammedBuffIds) : Set.of();
        ACTIVE.computeIfAbsent(dim, k -> new ConcurrentHashMap<>())
                .put(pos.immutable(), new ActiveJammer(pos.immutable(), Math.max(16, radiusBlocks), copy, blockSpread));
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return;
        Map<BlockPos, ActiveJammer> map = ACTIVE.get(level.dimension().location());
        if (map != null) {
            map.remove(pos);
            if (map.isEmpty()) {
                ACTIVE.remove(level.dimension().location());
            }
        }
    }

    public static void clearDimension(ServerLevel level) {
        if (level == null) return;
        ACTIVE.remove(level.dimension().location());
    }

    public static void clearAll() {
        ACTIVE.clear();
    }

    /**
     * 获取覆盖指定坐标的所有活跃压制器所镇压的城镇增幅 ID 并集。
     */
    public static Set<String> getJammedBuffIdsAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return Set.of();
        Map<BlockPos, ActiveJammer> map = ACTIVE.get(level.dimension().location());
        if (map == null || map.isEmpty()) return Set.of();

        Set<String> jammed = null;
        for (ActiveJammer jammer : map.values()) {
            if (!jammer.jammedBuffIds().isEmpty() && jammer.covers(pos)) {
                if (jammed == null) jammed = new HashSet<>();
                jammed.addAll(jammer.jammedBuffIds());
            }
        }
        return jammed != null ? jammed : Set.of();
    }

    public static boolean isBuffJammedAt(ServerLevel level, BlockPos pos, String buffId) {
        if (buffId == null || buffId.isEmpty()) return false;
        return getJammedBuffIdsAt(level, pos).contains(buffId);
    }

    /**
     * 查询指定坐标是否正处于任意开启了“封锁蔓延”的压制器覆盖范围内。
     */
    public static boolean isSpreadBlockedAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        Map<BlockPos, ActiveJammer> map = ACTIVE.get(level.dimension().location());
        if (map == null || map.isEmpty()) return false;
        for (ActiveJammer jammer : map.values()) {
            if (jammer.blockSpread() && jammer.covers(pos)) {
                return true;
            }
        }
        return false;
    }

    public static Collection<ActiveJammer> getAllInDimension(ServerLevel level) {
        if (level == null) return List.of();
        Map<BlockPos, ActiveJammer> map = ACTIVE.get(level.dimension().location());
        return map != null ? Collections.unmodifiableCollection(map.values()) : List.of();
    }
}
