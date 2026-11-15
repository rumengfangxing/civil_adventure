package civil_adventure.siege.action;

import civil_adventure.CivilAdventureMod;
import civil_adventure.override.CivillisStructureTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.Optional;

/**
 * 原生高性能小结构放置动作：
 * 完全替代并优于 /place 指令：直接走 NBT 模板引擎，配合智能地势吸附、前沿推进与地缘威胁分直接注入。
 * 修复 C-04 & W-01：
 * 1. 使用 template.getBoundingBox 获取旋转后的精确包围盒并校验全部覆盖区块已加载；
 * 2. 植被清理按旋转后的真实包围盒执行，避免偏向固定象限导致的树木穿模。
 */
public class PlaceStructureAction implements SiegeAction {

    public static final String TYPE = "place_structure";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public void execute(ActionContext ctx) {
        String templateIdStr = ctx.getString("template", null);
        if (templateIdStr == null || templateIdStr.isBlank()) return;

        ServerLevel level = ctx.level();
        StructureTemplateManager templateManager = level.getStructureManager();
        ResourceLocation templateLoc = new ResourceLocation(templateIdStr);

        Optional<StructureTemplate> templateOpt = templateManager.get(templateLoc);
        if (templateOpt.isEmpty()) {
            CivilAdventureMod.LOGGER.warn("[civil_adventure][SiegeAction] 未能找到小结构模板: {}", templateLoc);
            return;
        }

        StructureTemplate template = templateOpt.get();
        Vec3i size = template.getSize();
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;

        // 1. 调用智能定位算法
        BlockPos basePos = ctx.epicenter();
        BlockPos finalPos = StructurePositioner.resolvePosition(ctx, basePos, size.getX(), size.getZ());
        if (finalPos == null) return;

        // 2. 配置放置参数与旋转
        StructurePlaceSettings settings = new StructurePlaceSettings();
        String rotStr = ctx.getString("settings.rotation", "none");
        Rotation rotation = switch (rotStr.toLowerCase()) {
            case "random" -> Rotation.getRandom(level.random);
            case "clockwise_90" -> Rotation.CLOCKWISE_90;
            case "clockwise_180" -> Rotation.CLOCKWISE_180;
            case "counterclockwise_90" -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
        settings.setRotation(rotation);

        float integrity = (float) ctx.getDouble("settings.integrity", 1.0);
        if (integrity < 1.0f) {
            settings.addProcessor(new net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor(Math.max(0.1f, Math.min(1.0f, integrity))));
        }

        boolean includeEntities = ctx.getBoolean("settings.include_entities", true);
        settings.setIgnoreEntities(!includeEntities);

        // 3. 计算旋转后的精确包围盒，并校验覆盖的所有区块是否均已加载 (C-04)
        BoundingBox rotatedBox = template.getBoundingBox(settings, finalPos);
        if (!StructurePositioner.isAreaLoaded(level, rotatedBox.minX(), rotatedBox.minZ(), rotatedBox.maxX(), rotatedBox.maxZ())) {
            CivilAdventureMod.LOGGER.debug("[civil_adventure][SiegeAction] 目标区域未完全加载，跳过结构放置: {}", templateLoc);
            return;
        }

        // 4. 按真实旋转包围盒清理地表杂草与树叶 (W-01)
        boolean clearVegetation = ctx.getBoolean("settings.clear_vegetation", true);
        if (clearVegetation) {
            clearVegetationBox(level, rotatedBox);
        }

        // 5. 真正放置结构
        boolean placed = template.placeInWorld(level, finalPos, finalPos, settings, level.random, 2);

        // 6. 将该结构注册至地缘威胁分系统（通过结构脱离式 CustomTerritoryStorage 自动接入）
        if (placed) {
            double threatScore = ctx.getDouble("track_threat_score", 0.0);
            if (threatScore > 0.0) {
                ResourceLocation factionId = (ctx.cluster() != null && ctx.cluster().hasDominance())
                        ? ctx.cluster().getDominantFaction().id()
                        : new ResourceLocation("civil_adventure", "adventure");
                int rChunks = Math.max(1, (Math.max(size.getX(), size.getZ()) + 15) / 16);
                civil_adventure.siege.CustomTerritoryRecord rec = new civil_adventure.siege.CustomTerritoryRecord(
                        java.util.UUID.randomUUID(),
                        "Placed_" + templateLoc.getPath() + "_" + finalPos.getX() + "_" + finalPos.getZ(),
                        factionId,
                        finalPos,
                        rChunks,
                        (float) threatScore,
                        true,
                        new net.minecraft.nbt.CompoundTag()
                );
                civil_adventure.siege.CustomTerritoryStorage.get(level).addTerritory(rec);
                CivilAdventureMod.LOGGER.debug("[civil_adventure][SiegeAction] 成功生成并接入前沿小结构: {} 于 {} (基础分: {})",
                        templateLoc, finalPos, threatScore);
            }
        }
    }

    private void clearVegetationBox(ServerLevel level, BoundingBox box) {
        BlockPos.MutableBlockPos mpos = new BlockPos.MutableBlockPos();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int y = box.minY(); y <= Math.min(box.maxY(), box.minY() + 4); y++) {
                    mpos.set(x, y, z);
                    BlockState s = level.getBlockState(mpos);
                    if (s.is(net.minecraft.tags.BlockTags.FLOWERS) ||
                        s.is(net.minecraft.tags.BlockTags.LEAVES) ||
                        s.is(Blocks.GRASS) ||
                        s.is(Blocks.TALL_GRASS) ||
                        s.is(Blocks.FERN) ||
                        s.is(Blocks.LARGE_FERN) ||
                        s.is(Blocks.DEAD_BUSH)) {
                        level.setBlock(mpos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
    }
}
