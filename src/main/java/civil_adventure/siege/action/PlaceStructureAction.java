package civil_adventure.siege.action;

import civil_adventure.CivilAdventureMod;
import civil_adventure.block.SuppressorRegistry;
import civil_adventure.siege.HostileTownLifecycleManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.Optional;

/**
 * 原生高性能小结构放置动作：
 * - 放置前检查 SuppressorRegistry.isSpreadBlockedAt，若处于压制器蔓延封锁场内则直接阻断扩张；
 * - 支持 establish_town: true，通过 HostileTownLifecycleManager.establishFromApiStructure 确立模组结构敌对城镇。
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

        BlockPos basePos = ctx.epicenter();
        BlockPos finalPos = StructurePositioner.resolvePosition(ctx, basePos, size.getX(), size.getZ());
        if (finalPos == null) return;

        // 压制器蔓延封锁场拦截
        if (SuppressorRegistry.isSpreadBlockedAt(level, finalPos)) {
            CivilAdventureMod.LOGGER.debug("[civil_adventure][Suppressor] 蔓延封锁场拦截了结构放置: {} @ {}", templateLoc, finalPos);
            return;
        }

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

        BoundingBox rotatedBox = template.getBoundingBox(settings, finalPos);
        if (!StructurePositioner.isAreaLoaded(level, rotatedBox.minX(), rotatedBox.minZ(), rotatedBox.maxX(), rotatedBox.maxZ())) {
            CivilAdventureMod.LOGGER.debug("[civil_adventure][SiegeAction] 目标区域未完全加载，跳过结构放置: {}", templateLoc);
            return;
        }

        boolean clearVegetation = ctx.getBoolean("settings.clear_vegetation", true);
        if (clearVegetation) {
            clearVegetationBox(level, rotatedBox);
        }

        boolean placed = template.placeInWorld(level, finalPos, finalPos, settings, level.random, 2);

        if (placed) {
            String facStr = ctx.getString("faction", null);
            if ((facStr == null || facStr.isBlank()) && ctx.placeholders() != null) {
                facStr = ctx.placeholders().get("faction");
            }
            ResourceLocation parsedFac = (facStr != null && !facStr.isBlank()) ? ResourceLocation.tryParse(facStr) : null;
            ResourceLocation factionId = parsedFac != null ? parsedFac
                    : ((ctx.cluster() != null && ctx.cluster().hasDominance())
                            ? ctx.cluster().getDominantFaction().id()
                            : new ResourceLocation("civil_adventure", "adventure"));

            double threatScore = ctx.getDouble("track_threat_score", 0.0);
            if (threatScore > 0.0) {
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
                if (civil_adventure.CivilAdventureMod.getScoreService() != null) {
                    civil_adventure.CivilAdventureMod.getScoreService().rebuildClustersImmediately(level);
                }
            }

            // 若配置了 establish_town: true，则按【模组 API 放置结构】途径确立敌对城镇
            if (ctx.getBoolean("establish_town", false)) {
                String townName = ctx.getString("town_name", null);
                String dirId = ctx.getString("town_direction", "");
                float townScore = (float) ctx.getDouble("town_score", threatScore > 0.0 ? threatScore : 400.0);
                HostileTownLifecycleManager.establishFromApiStructure(
                        level, factionId, townName, finalPos, townScore, dirId, true
                );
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
