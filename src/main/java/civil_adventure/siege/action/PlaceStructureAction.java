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
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.Optional;

/**
 * 原生高性能小结构放置动作：
 * 完全替代并优于 /place 指令：直接走 NBT 模板引擎，配合智能地势吸附、前沿推进与地缘威胁分直接注入。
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

        // 1. 调用智能定位算法
        BlockPos basePos = ctx.epicenter();
        BlockPos finalPos = StructurePositioner.resolvePosition(ctx, basePos, size.getX(), size.getZ());

        // 2. 配置放置参数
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

        // 3. 可选：平整清理地表杂草与树叶
        boolean clearVegetation = ctx.getBoolean("settings.clear_vegetation", true);
        if (clearVegetation) {
            clearVegetationBox(level, finalPos, size.getX(), size.getY(), size.getZ());
        }

        // 4. 真正放置结构
        boolean placed = template.placeInWorld(level, finalPos, finalPos, settings, level.random, 2);

        // 5. 将该结构注册至地缘威胁分系统（通过结构脱离式 CustomTerritoryStorage 自动接入）
        if (placed) {
            double threatScore = ctx.getDouble("track_threat_score", 0.0);
            if (threatScore > 0.0) {
                ResourceLocation factionId = (ctx.cluster() != null && ctx.cluster().hasDominance())
                        ? ctx.cluster().getDominantFaction().id()
                        : new ResourceLocation("civil_adventure", "adventure");
                int rChunks = Math.max(1, (Math.max(size.getX(), size.getZ()) + 15) / 16);
                civil_adventure.siege.CustomTerritoryRecord rec = new civil_adventure.siege.CustomTerritoryRecord(
                        java.util.UUID.randomUUID(),
                        "Placed_" + templateLoc.getPath(),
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

    private void clearVegetationBox(ServerLevel level, BlockPos min, int sizeX, int sizeY, int sizeZ) {
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int y = 0; y < Math.min(sizeY, 4); y++) {
                    BlockPos p = min.offset(x, y, z);
                    BlockState s = level.getBlockState(p);
                    if (s.is(net.minecraft.tags.BlockTags.FLOWERS) ||
                        s.is(net.minecraft.tags.BlockTags.LEAVES) ||
                        s.is(Blocks.GRASS) ||
                        s.is(Blocks.TALL_GRASS) ||
                        s.is(Blocks.FERN) ||
                        s.is(Blocks.LARGE_FERN) ||
                        s.is(Blocks.DEAD_BUSH)) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
    }
}
