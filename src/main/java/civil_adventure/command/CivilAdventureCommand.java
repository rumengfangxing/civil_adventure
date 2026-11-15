package civil_adventure.command;

import civil_adventure.api.AdventureAPI;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.siege.CustomTerritoryRecord;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.Collection;

/**
 * 模组主指令集：提供脱离结构束缚的城镇/据点创建、查询与删除。
 * 指令格式：/civil_adventure town <create|delete|list>
 */
public class CivilAdventureCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("civil_adventure")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("town")
                    // 创建城镇/据点
                    .then(Commands.literal("create")
                        .then(Commands.argument("faction", ResourceLocationArgument.id())
                            .suggests((ctx, builder) -> SharedSuggestionProvider.suggestResource(
                                FactionRegistry.getAllFactions().stream().map(FactionDefinition::id), builder
                            ))
                            .then(Commands.argument("name", StringArgumentType.string())
                                .executes(ctx -> createTown(ctx.getSource(),
                                        ResourceLocationArgument.getId(ctx, "faction"),
                                        StringArgumentType.getString(ctx, "name"),
                                        BlockPos.containing(ctx.getSource().getPosition()),
                                        4, 500.0f))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes(ctx -> createTown(ctx.getSource(),
                                            ResourceLocationArgument.getId(ctx, "faction"),
                                            StringArgumentType.getString(ctx, "name"),
                                            BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                            4, 500.0f))
                                    .then(Commands.argument("radius_chunks", IntegerArgumentType.integer(1, 16))
                                        .executes(ctx -> createTown(ctx.getSource(),
                                                ResourceLocationArgument.getId(ctx, "faction"),
                                                StringArgumentType.getString(ctx, "name"),
                                                BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                IntegerArgumentType.getInteger(ctx, "radius_chunks"),
                                                500.0f))
                                        .then(Commands.argument("base_score", FloatArgumentType.floatArg(1.0f, 10000.0f))
                                            .executes(ctx -> createTown(ctx.getSource(),
                                                    ResourceLocationArgument.getId(ctx, "faction"),
                                                    StringArgumentType.getString(ctx, "name"),
                                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                    IntegerArgumentType.getInteger(ctx, "radius_chunks"),
                                                    FloatArgumentType.getFloat(ctx, "base_score")))))))))
                    // 删除城镇
                    .then(Commands.literal("delete")
                        .then(Commands.argument("name", StringArgumentType.string())
                            .executes(ctx -> deleteTown(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                    // 列表展示
                    .then(Commands.literal("list")
                        .executes(ctx -> listTowns(ctx.getSource())))
                )
        );
    }

    private static int createTown(CommandSourceStack source, ResourceLocation factionId, String name, BlockPos pos, int radius, float score) {
        ServerLevel level = source.getLevel();

        FactionDefinition fac = FactionRegistry.getById(factionId);
        if (fac == null) {
            source.sendFailure(Component.literal("§c未找到已注册派系: " + factionId + "，按 TAB 键可查看可用派系列表！"));
            return 0;
        }

        CustomTerritoryRecord rec = AdventureAPI.createTown(level, pos, factionId, name, radius, score);
        source.sendSuccess(() -> Component.literal(String.format("§a[成功创建城镇/据点] §f%s §7(派系: %s | 坐标: %d, %d, %d | 半径: %d 区块 | 基础分: %.1f)",
                rec.name(), rec.factionId(), pos.getX(), pos.getY(), pos.getZ(), radius, score)), true);
        return 1;
    }

    private static int deleteTown(CommandSourceStack source, String name) {
        ServerLevel level = source.getLevel();
        boolean removed = AdventureAPI.removeTown(level, name);
        if (removed) {
            source.sendSuccess(() -> Component.literal("§a[成功移除城镇/据点] " + name), true);
            return 1;
        } else {
            source.sendFailure(Component.literal("§c未找到名为 '" + name + "' 的自定义城镇/据点"));
            return 0;
        }
    }

    private static int listTowns(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Collection<CustomTerritoryRecord> list = AdventureAPI.getAllTowns(level);
        if (list.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§e当前世界没有手动创建的结构脱离式城镇/据点。"), false);
            return 0;
        }

        source.sendSuccess(() -> Component.literal("§6=== 当前世界自定义城镇/据点列表 (" + list.size() + ") ==="), false);
        for (CustomTerritoryRecord rec : list) {
            source.sendSuccess(() -> Component.literal(String.format("§e- §f%s §7[%s] 位于 (%d, %d, %d) | 半径: %d 区块 | 基础分: %.1f",
                    rec.name(), rec.factionId(), rec.center().getX(), rec.center().getY(), rec.center().getZ(),
                    rec.radiusChunks(), rec.baseScore())), false);
        }
        return list.size();
    }
}
