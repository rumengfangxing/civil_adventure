package civil_adventure.command;

import civil_adventure.CivilAdventureMod;
import civil_adventure.api.AdventureAPI;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.network.AdventureNotificationPayload;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.*;
import civil_adventure.terminal.WorldTerminalStorage;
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
import net.minecraft.server.level.ServerPlayer;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;

/**
 * 模组主指令与调试工具箱：
 * - /civil_adventure town spawn / create / delete / list / score / anchor / event
 * - /civil_adventure intel status / clear
 * - /civil_adventure debug cluster / siege / dump / hud
 */
public class CivilAdventureCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("civil_adventure")
                .requires(s -> s.hasPermission(2))
                // ── 敌对城镇与自定义据点指令 ──
                .then(Commands.literal("town")
                    // 直接确立独立点钉敌对城镇（不依赖结构定位，可自定义分数与宏观方向）
                    .then(Commands.literal("spawn")
                        .then(Commands.argument("faction", ResourceLocationArgument.id())
                            .suggests((ctx, builder) -> SharedSuggestionProvider.suggestResource(
                                FactionRegistry.getAllFactions().stream().map(FactionDefinition::id), builder
                            ))
                            .then(Commands.argument("name", StringArgumentType.string())
                                .executes(ctx -> spawnHostileTown(ctx.getSource(),
                                        ResourceLocationArgument.getId(ctx, "faction"),
                                        StringArgumentType.getString(ctx, "name"),
                                        BlockPos.containing(ctx.getSource().getPosition()),
                                        500.0f, ""))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes(ctx -> spawnHostileTown(ctx.getSource(),
                                            ResourceLocationArgument.getId(ctx, "faction"),
                                            StringArgumentType.getString(ctx, "name"),
                                            BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                            500.0f, ""))
                                    .then(Commands.argument("score", FloatArgumentType.floatArg(0.0f, 100000.0f))
                                        .executes(ctx -> spawnHostileTown(ctx.getSource(),
                                                ResourceLocationArgument.getId(ctx, "faction"),
                                                StringArgumentType.getString(ctx, "name"),
                                                BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                FloatArgumentType.getFloat(ctx, "score"), ""))
                                        .then(Commands.argument("direction", StringArgumentType.word())
                                            .executes(ctx -> spawnHostileTown(ctx.getSource(),
                                                    ResourceLocationArgument.getId(ctx, "faction"),
                                                    StringArgumentType.getString(ctx, "name"),
                                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                    FloatArgumentType.getFloat(ctx, "score"),
                                                    StringArgumentType.getString(ctx, "direction")))))))))
                    // 城镇分数四则运算：add / sub / mul / div / set
                    .then(Commands.literal("score")
                        .then(Commands.argument("name", StringArgumentType.string())
                            .then(Commands.argument("op", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                    new String[]{"add", "sub", "mul", "div", "set"}, builder))
                                .then(Commands.argument("value", FloatArgumentType.floatArg())
                                    .executes(ctx -> modifyTownScore(ctx.getSource(),
                                            StringArgumentType.getString(ctx, "name"),
                                            StringArgumentType.getString(ctx, "op"),
                                            FloatArgumentType.getFloat(ctx, "value")))))))
                    // 为敌对城镇绑定方块锚点
                    .then(Commands.literal("anchor")
                        .then(Commands.literal("add")
                            .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes(ctx -> addTownAnchor(ctx.getSource(),
                                            StringArgumentType.getString(ctx, "name"),
                                            BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))))
                    // 手动触发敌对城镇自定义事件
                    .then(Commands.literal("event")
                        .then(Commands.argument("name", StringArgumentType.string())
                            .then(Commands.argument("trigger", StringArgumentType.word())
                                .executes(ctx -> triggerTownEvent(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "name"),
                                        StringArgumentType.getString(ctx, "trigger"))))))
                    // 兼容保留：创建自定义据点区域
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
                    .then(Commands.literal("delete")
                        .then(Commands.argument("name", StringArgumentType.string())
                            .executes(ctx -> deleteTown(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                    .then(Commands.literal("list")
                        .executes(ctx -> listTowns(ctx.getSource())))
                )
                // ── 世界终端情报库管理 ──
                .then(Commands.literal("intel")
                    .then(Commands.literal("status")
                        .executes(ctx -> intelStatus(ctx.getSource())))
                    .then(Commands.literal("clear")
                        .executes(ctx -> intelClear(ctx.getSource())))
                )
                // ── 冒险区与攻城调试指令集 ──
                .then(Commands.literal("debug")
                    .then(Commands.literal("cluster")
                        .executes(ctx -> debugCluster(ctx.getSource())))
                    .then(Commands.literal("siege")
                        .then(Commands.literal("trigger")
                            .executes(ctx -> debugSiegeTrigger(ctx.getSource())))
                        .then(Commands.literal("tension")
                            .then(Commands.argument("value", FloatArgumentType.floatArg(0.0f, 100.0f))
                                .executes(ctx -> debugSiegeTension(ctx.getSource(), FloatArgumentType.getFloat(ctx, "value"))))))
                    .then(Commands.literal("dump")
                        .executes(ctx -> debugDump(ctx.getSource())))
                    .then(Commands.literal("hud")
                        .executes(ctx -> debugHud(ctx.getSource(), "敌对城镇已确立", "灾厄前哨 · Tier 2", 0xD96B43))
                        .then(Commands.argument("title", StringArgumentType.string())
                            .executes(ctx -> debugHud(ctx.getSource(), StringArgumentType.getString(ctx, "title"), "", 0xFFAA00))
                            .then(Commands.argument("subtitle", StringArgumentType.string())
                                .executes(ctx -> debugHud(ctx.getSource(), StringArgumentType.getString(ctx, "title"), StringArgumentType.getString(ctx, "subtitle"), 0xFFAA00)))))
                )
        );
    }

    private static int spawnHostileTown(CommandSourceStack source, ResourceLocation factionId, String name,
                                        BlockPos pos, float score, String direction) {
        ServerLevel level = source.getLevel();
        FactionDefinition fac = FactionRegistry.getById(factionId);
        if (fac == null) {
            source.sendFailure(Component.literal("§c未找到已注册派系: " + factionId));
            return 0;
        }
        HostileTownRecord rec = AdventureAPI.createHostileTown(level, pos, factionId, name, score, direction, true);
        source.sendSuccess(() -> Component.literal(String.format(
                "§a[敌对城镇已确立] §f%s §7[%s | Tier %d | 方向: %s | 锚点: %d%s | 坐标 (%d, %d, %d)]",
                rec.name(), rec.factionId(), rec.tier(),
                rec.directionId().isEmpty() ? "默认" : rec.directionId(),
                rec.anchors().size(), rec.anchorlessManaged() ? "(API托管)" : "",
                pos.getX(), pos.getY(), pos.getZ())), true);
        return 1;
    }

    private static int modifyTownScore(CommandSourceStack source, String name, String op, float value) {
        ServerLevel level = source.getLevel();
        HostileTownRecord town = HostileTownStorage.get(level).findByName(name);
        if (town == null) {
            source.sendFailure(Component.literal("§c未找到名为 '" + name + "' 的活跃敌对城镇"));
            return 0;
        }
        HostileTownRecord updated = AdventureAPI.modifyTownScore(level, town.id(), op, value);
        if (updated == null) {
            source.sendFailure(Component.literal("§c城镇分数更新失败"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(String.format(
                "§a[城镇分数更新] §f%s §7分数: %.1f -> §e%.1f §7(Tier %d)",
                updated.name(), town.currentScore(), updated.currentScore(), updated.tier())), true);
        return 1;
    }

    private static int addTownAnchor(CommandSourceStack source, String name, BlockPos pos) {
        ServerLevel level = source.getLevel();
        HostileTownRecord town = HostileTownStorage.get(level).findByName(name);
        if (town == null) {
            source.sendFailure(Component.literal("§c未找到名为 '" + name + "' 的活跃敌对城镇"));
            return 0;
        }
        HostileTownRecord updated = AdventureAPI.addTownAnchor(level, town.id(), TownAnchor.block(pos, "cmd_anchor"));
        if (updated == null) {
            source.sendFailure(Component.literal("§c锚点绑定失败"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(String.format(
                "§a[锚点已绑定] §f%s §7新增方块锚点 (%d, %d, %d)，当前总锚点数: §e%d",
                updated.name(), pos.getX(), pos.getY(), pos.getZ(), updated.anchors().size())), true);
        return 1;
    }

    private static int triggerTownEvent(CommandSourceStack source, String name, String trigger) {
        ServerLevel level = source.getLevel();
        HostileTownRecord town = HostileTownStorage.get(level).findByName(name);
        if (town == null) {
            source.sendFailure(Component.literal("§c未找到名为 '" + name + "' 的活跃敌对城镇"));
            return 0;
        }
        boolean ok = AdventureAPI.triggerTownEvent(level, town.id(), trigger, "town_center", town.epicenter(), town.currentScore());
        source.sendSuccess(() -> Component.literal(ok
                ? "§a[城镇事件] 已向「" + town.name() + "」触发事件: " + trigger
                : "§e[城镇事件] 已广播事件钩子 " + trigger + "（数据包未匹配到对应动作或处于冷却）"), true);
        return 1;
    }

    private static int intelStatus(CommandSourceStack source) {
        WorldTerminalStorage st = WorldTerminalStorage.get(source.getLevel());
        source.sendSuccess(() -> Component.literal(String.format(
                "§b[世界终端情报库] §f维度: %s | 版本: Rev #%d | 区块情报: %d | 城镇情报: %d",
                source.getLevel().dimension().location(), st.getRevision(), st.getChunkCount(), st.getTownCount())), false);
        return 1;
    }

    private static int intelClear(CommandSourceStack source) {
        WorldTerminalStorage st = WorldTerminalStorage.get(source.getLevel());
        st.clearAll();
        source.sendSuccess(() -> Component.literal("§e[世界终端] 已清空当前维度的持久化情报库（Rev #" + st.getRevision() + "）"), true);
        return 1;
    }

    private static int createTown(CommandSourceStack source, ResourceLocation factionId, String name, BlockPos pos, int radius, float score) {
        ServerLevel level = source.getLevel();
        FactionDefinition fac = FactionRegistry.getById(factionId);
        if (fac == null) {
            source.sendFailure(Component.literal("§c未找到已注册派系: " + factionId));
            return 0;
        }
        CustomTerritoryRecord rec = AdventureAPI.createTown(level, pos, factionId, name, radius, score);
        source.sendSuccess(() -> Component.literal(String.format("§a[成功创建自定义领地] §f%s §7(派系: %s | 坐标: %d, %d, %d | 半径: %d 区块 | 基础分: %.1f)",
                rec.name(), rec.factionId(), pos.getX(), pos.getY(), pos.getZ(), radius, score)), true);
        return 1;
    }

    private static int deleteTown(CommandSourceStack source, String name) {
        ServerLevel level = source.getLevel();
        HostileTownStorage storage = HostileTownStorage.get(level);
        HostileTownRecord ht = storage.findByName(name);
        boolean removedHostile = false;
        if (ht != null) {
            storage.removeTown(ht.id());
            var svc = CivilAdventureMod.getScoreService();
            if (svc != null) svc.syncToPlayers(level);
            removedHostile = true;
        }
        boolean removedCustom = AdventureAPI.removeTown(level, name);
        if (removedHostile || removedCustom) {
            source.sendSuccess(() -> Component.literal("§a[成功移除敌对城镇/据点] " + name), true);
            return 1;
        }
        source.sendFailure(Component.literal("§c未找到名为 '" + name + "' 的敌对城镇或自定义据点"));
        return 0;
    }

    private static int listTowns(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Collection<HostileTownRecord> hostileTowns = AdventureAPI.getHostileTowns(level);
        Collection<CustomTerritoryRecord> customList = AdventureAPI.getAllTowns(level);
        int conquered = HostileTownStorage.get(level).getConqueredCount();

        if (hostileTowns.isEmpty() && customList.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§e当前维度尚无活跃敌对城镇或自定义据点（已攻克历史数: " + conquered + "）。"), false);
            return 0;
        }

        if (!hostileTowns.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§c=== 已确立的敌对城镇 (" + hostileTowns.size() + " | 累计已攻克: " + conquered + ") ==="), false);
            for (HostileTownRecord town : hostileTowns) {
                String anchorInfo = town.anchorlessManaged() ? "API托管" : ("锚点:" + town.anchors().size());
                source.sendSuccess(() -> Component.literal(String.format(
                        "§c- §f%s §7[%s | %s | Tier %d | 方向:%s | %s] (%d, %d, %d) | 分值: %.1f",
                        town.name(), town.factionId(), town.origin().displayName(), town.tier(),
                        town.directionId().isEmpty() ? "默认" : town.directionId(), anchorInfo,
                        town.epicenter().getX(), town.epicenter().getY(), town.epicenter().getZ(),
                        town.currentScore())), false);
            }
        }

        if (!customList.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§6=== 手动自定义据点 (" + customList.size() + ") ==="), false);
            for (CustomTerritoryRecord rec : customList) {
                source.sendSuccess(() -> Component.literal(String.format("§e- §f%s §7[%s] 位于 (%d, %d, %d) | 半径: %d 区块 | 基础分: %.1f",
                        rec.name(), rec.factionId(), rec.center().getX(), rec.center().getY(), rec.center().getZ(),
                        rec.radiusChunks(), rec.baseScore())), false);
            }
        }
        return hostileTowns.size() + customList.size();
    }

    private static int debugCluster(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) {
            source.sendFailure(Component.literal("§c分数服务未初始化。"));
            return 0;
        }

        MacroCluster cluster = svc.getClusterAt(level, pos);
        if (cluster == null) {
            source.sendSuccess(() -> Component.literal("§7[调试] 当前位置位于 §e荒野/无统治区§7。"), false);
            return 1;
        }

        source.sendSuccess(() -> Component.literal("§6=== 宏观聚类探针诊断 (Cluster #" + cluster.getId() + ") ==="), false);
        source.sendSuccess(() -> Component.literal(String.format("§f主质心: §e(%d, %d, %d) §7| 统治派系: §b%s §7| 统治威胁总分: §c%.1f",
                cluster.getEpicenter().getX(), cluster.getEpicenter().getY(), cluster.getEpicenter().getZ(),
                cluster.hasDominance() ? cluster.getDominantFaction().id() : "无",
                cluster.getDominantTotalScore())), false);

        if (cluster.hasDominance()) {
            var pinned = HostileTownStorage.get(level).getTownsInCluster(cluster, cluster.getDominantFaction().id());
            source.sendSuccess(() -> Component.literal("§f钉在此冒险区上的同派系敌对城镇: §c" + pinned.size() + " 座"), false);
            for (HostileTownRecord t : pinned) {
                source.sendSuccess(() -> Component.literal(String.format("  §c- %s §7(T%d | %s | 锚点 %d)",
                        t.name(), t.tier(), t.directionId(), t.anchors().size())), false);
            }
        }
        return 1;
    }

    private static int debugSiegeTrigger(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return 0;

        MacroCluster cluster = svc.getClusterAt(level, pos);
        if (cluster == null || !cluster.hasDominance()) {
            source.sendFailure(Component.literal("§c当前位置不在具有统治态的敌对聚类领地内！"));
            return 0;
        }

        HostileTerritoryNodeManager nodeMgr = svc.getNodeManager(level.dimension().location());
        HostileTerritoryNode node = nodeMgr != null ? nodeMgr.getNode(cluster.getId()) : null;
        if (node != null) node.resetLockout();

        boolean ok = SiegeEventManager.triggerEvents(level, cluster, node, "tension_full", 100.0f);
        if (ok) {
            source.sendSuccess(() -> Component.literal("§a[调试] 成功触发攻城事件！"), true);
            return 1;
        }
        source.sendFailure(Component.literal("§c攻城事件未触发。"));
        return 0;
    }

    private static int debugSiegeTension(CommandSourceStack source, float value) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        AdventureScoreService svc = CivilAdventureMod.getScoreService();
        if (svc == null) return 0;

        MacroCluster cluster = svc.getClusterAt(level, pos);
        if (cluster == null) {
            source.sendFailure(Component.literal("§c当前位置不在任何聚类领地内。"));
            return 0;
        }
        HostileTerritoryNodeManager nodeMgr = svc.getNodeManager(level.dimension().location());
        HostileTerritoryNode node = nodeMgr != null ? nodeMgr.getNode(cluster.getId()) : null;
        if (node == null) {
            source.sendFailure(Component.literal("§c未找到该聚类的敌对核心节点。"));
            return 0;
        }
        node.setAlertTension(value);
        source.sendSuccess(() -> Component.literal(String.format("§a[调试] 警戒张力已设为 §e%.1f%%", value)), true);
        return 1;
    }

    private static int debugDump(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        try {
            File dumpFile = new File("logs/civil_adventure_debug_report.md");
            if (dumpFile.getParentFile() != null) dumpFile.getParentFile().mkdirs();

            StringBuilder sb = new StringBuilder();
            sb.append("# Civil Adventure 运行状态诊断快照\n\n");
            sb.append("- **生成时间**: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append("\n");
            sb.append("- **当前维度**: `").append(level.dimension().location()).append("`\n\n");

            sb.append("## 1. 活跃敌对城镇\n");
            for (HostileTownRecord t : AdventureAPI.getHostileTowns(level)) {
                sb.append(String.format("- **%s** (`%s`) | Tier %d | 方向: `%s` | 锚点: %d | 分值: `%.1f` | `(%d, %d, %d)`\n",
                        t.name(), t.factionId(), t.tier(), t.directionId(), t.anchors().size(), t.currentScore(),
                        t.epicenter().getX(), t.epicenter().getY(), t.epicenter().getZ()));
            }
            Files.writeString(dumpFile.toPath(), sb.toString(), StandardCharsets.UTF_8);
            source.sendSuccess(() -> Component.literal("§a[调试] 诊断快照已生成: §f" + dumpFile.getAbsolutePath()), true);
            return 1;
        } catch (Exception e) {
            source.sendFailure(Component.literal("§c导出诊断快照失败: " + e.getMessage()));
            return 0;
        }
    }

    private static int debugHud(CommandSourceStack source, String title, String subtitle, int colorRgb) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("仅玩家可执行此调试指令"));
            return 0;
        }
        CivilAdventureMod.CHANNEL.send(
            net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
            new AdventureNotificationPayload(title, subtitle, colorRgb, 95, "minecraft:event.raid.horn")
        );
        source.sendSuccess(() -> Component.literal("§a[调试] 已推送 HUD 横幅通知。"), false);
        return 1;
    }
}
