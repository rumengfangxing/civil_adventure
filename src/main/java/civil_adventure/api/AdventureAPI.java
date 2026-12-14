package civil_adventure.api;

import civil_adventure.CivilAdventureMod;
import civil_adventure.block.SuppressorRegistry;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 公开外部开发者与 KubeJS 脚本交互 API。
 * 1. 严格保障旧版方法向后兼容。
 * 2. 暴露宏观连通域聚类、敌对城镇直接创建、多锚点管理、分数四则运算、城镇自定义事件与压制器干扰查询。
 */
public final class AdventureAPI {

    private AdventureAPI() {}

    // ===================================================================
    //  2.0 宏观领地与多派系接口
    // ===================================================================

    public static MacroCluster getClusterAt(ServerLevel level, BlockPos pos) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        return (svc != null) ? svc.getClusterAt(level, pos) : null;
    }

    public static Collection<MacroCluster> getAllClusters(ServerLevel level) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        return (svc != null) ? svc.getClusterManager(level.dimension().location()).getAllClusters() : List.of();
    }

    public static FactionDefinition getDominantFaction(ServerLevel level, BlockPos pos) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        return (svc != null) ? svc.getDominantFactionAt(level, pos) : null;
    }

    public static String getDominantFactionId(ServerLevel level, BlockPos pos) {
        FactionDefinition f = getDominantFaction(level, pos);
        return (f != null) ? f.id().toString() : "";
    }

    public static boolean isFactionDominant(ServerLevel level, BlockPos pos, String factionIdStr) {
        FactionDefinition f = getDominantFaction(level, pos);
        return f != null && f.id().toString().equals(factionIdStr);
    }

    public static boolean hasFactionTag(LivingEntity entity, String tag) {
        return entity != null && entity.getTags().contains(tag);
    }

    // ===================================================================
    //  新一代敌对城镇、多锚点、分数运算、事件与压制器接口
    // ===================================================================

    /**
     * 通过指令/API 途径直接确立一个独立点钉敌对城镇（不要求结构定位，支持自定义分数、宏观方向与锚点扫描）。
     */
    public static HostileTownRecord createHostileTown(ServerLevel level, BlockPos pos, ResourceLocation factionId,
                                                      String name, float initialScore, String directionId,
                                                      boolean autoScanAnchors) {
        return HostileTownLifecycleManager.establishDirect(
                level, factionId, name, pos, initialScore, directionId, List.of(), autoScanAnchors
        );
    }

    /**
     * 通过模组放置结构途径确立敌对城镇（使用 api_structure 通知模板）。
     */
    public static HostileTownRecord createHostileTownFromStructure(ServerLevel level, BlockPos pos, ResourceLocation factionId,
                                                                   String name, float initialScore, String directionId) {
        return HostileTownLifecycleManager.establishFromApiStructure(
                level, factionId, name, pos, initialScore, directionId, true
        );
    }

    /** 为指定敌对城镇注册一个方块/实体/API 锚点 */
    public static HostileTownRecord addTownAnchor(ServerLevel level, UUID townId, TownAnchor anchor) {
        return HostileTownLifecycleManager.addAnchor(level, townId, anchor);
    }

    /** 移除指定敌对城镇的一个 API 锚点（归零时自动坍塌） */
    public static boolean removeApiAnchor(ServerLevel level, UUID townId, String apiKey) {
        return HostileTownLifecycleManager.removeApiAnchor(level, townId, apiKey);
    }

    /** 对敌对城镇分数执行四则运算（op: "+", "-", "*", "/", "="） */
    public static HostileTownRecord modifyTownScore(ServerLevel level, UUID townId, String op, float operand) {
        return HostileTownLifecycleManager.modifyTownScore(level, townId, op, operand);
    }

    /** 手动触发指定敌对城镇的自定义事件 */
    public static boolean triggerTownEvent(ServerLevel level, UUID townId, String triggerType,
                                           String sourceType, BlockPos sourcePos, float value) {
        HostileTownRecord town = HostileTownStorage.get(level).getById(townId);
        if (town == null) return false;
        return TownEventManager.trigger(level, town, triggerType, sourceType, sourcePos, value);
    }

    /** 查询指定坐标是否处于任意活跃压制器的蔓延封锁场内 */
    public static boolean isSpreadBlocked(ServerLevel level, BlockPos pos) {
        return SuppressorRegistry.isSpreadBlockedAt(level, pos);
    }

    /** 查询指定坐标处的某条城镇增幅是否正被压制器镇压 */
    public static boolean isBuffJammed(ServerLevel level, BlockPos pos, String buffId) {
        return SuppressorRegistry.isBuffJammedAt(level, pos, buffId);
    }

    // ===================================================================
    //  城镇中心与结构脱离式领地创建 API（向后兼容保留）
    // ===================================================================

    public static CustomTerritoryRecord createTown(ServerLevel level, BlockPos pos, ResourceLocation factionId,
                                                   String name, int radiusChunks, float baseScore) {
        FactionDefinition faction = civil_adventure.faction.FactionRegistry.getById(factionId);
        boolean isHostile = faction != null && !faction.isCivilization();
        CustomTerritoryRecord record = new CustomTerritoryRecord(
                UUID.randomUUID(), name, factionId, pos, radiusChunks, baseScore, isHostile, new net.minecraft.nbt.CompoundTag()
        );
        CustomTerritoryStorage.get(level).addTerritory(record);

        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc != null) {
            svc.rebuildClustersImmediately(level);
        }
        return record;
    }

    public static boolean removeTown(ServerLevel level, String name) {
        boolean removed = CustomTerritoryStorage.get(level).removeTerritoryByName(name);
        if (removed) {
            AdventureScoreService svc = CivilAdventureMod.getScoreService();
            if (svc != null) {
                svc.rebuildClustersImmediately(level);
            }
        }
        return removed;
    }

    public static Collection<CustomTerritoryRecord> getAllTowns(ServerLevel level) {
        return CustomTerritoryStorage.get(level).getAll();
    }

    public static Collection<HostileTownRecord> getHostileTowns(ServerLevel level) {
        return HostileTownStorage.get(level).getActiveTowns();
    }

    public static HostileTownRecord getHostileTownAt(ServerLevel level, BlockPos pos) {
        return HostileTownStorage.get(level).findNearest(null, pos, 96.0);
    }

    // ===================================================================
    //  向后兼容接口 (Backward Compatibility)
    // ===================================================================

    public static double getScoreAt(ServerLevel level, BlockPos pos) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return 0.0;
        return svc.getNormalizedScoreAt(level, pos);
    }

    public static Set<UUID> getBuffedEntityUUIDs() {
        var tagManager = CivilAdventureMod.getEntityTagManager();
        if (tagManager == null) return Set.of();
        return tagManager.getBuffedEntityUUIDs();
    }

    public static int getZoneSize(ServerLevel level, BlockPos pos) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return 0;
        int radius = civil_adventure.config.AdventureConfig.DETECTION_RADIUS.get();
        return svc.getZoneSize(level, pos, radius);
    }

    public static double getRawScoreAt(ServerLevel level, BlockPos pos) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return 0.0;
        return svc.getRawScoreAt(level, pos);
    }

    public static BlockPos getZoneCenter(ServerLevel level, BlockPos pos) {
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return pos;
        return svc.getZoneCenter(level, pos);
    }
}
