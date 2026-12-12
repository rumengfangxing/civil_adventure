package civil_adventure.command;

import civil_adventure.CivilAdventureMod;
import civil_adventure.api.AdventureAPI;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.network.AdventureNotificationPayload;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.CustomTerritoryRecord;
import civil_adventure.siege.HostileTerritoryNode;
import civil_adventure.siege.HostileTerritoryNodeManager;
import civil_adventure.siege.SiegeEventManager;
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
 * 模组主指令与调试工具箱（精简重构版）：
 * 1. 敌对城镇/据点创建、删除、列表；
 * 2. 冒险区聚类探针、攻城警戒张力与触发测试、全量诊断导出 (Dump) 与 HUD 横幅预览。
 */
public class CivilAdventureCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("civil_adventure")
                .requires(s -> s.hasPermission(2))
                // ── 敌对城镇/自定义据点常规指令 ──
                .then(Commands.literal("town")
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
                        .executes(ctx -> debugHud(ctx.getSource(), "地缘更迭 · 感染派系", "异化扩散：该区域已落入【感染派系】控制之下", 0xD055FF))
                        .then(Commands.argument("title", StringArgumentType.string())
                            .executes(ctx -> debugHud(ctx.getSource(), StringArgumentType.getString(ctx, "title"), "", 0xFFAA00))
                            .then(Commands.argument("subtitle", StringArgumentType.string())
                                .executes(ctx -> debugHud(ctx.getSource(), StringArgumentType.getString(ctx, "title"), StringArgumentType.getString(ctx, "subtitle"), 0xFFAA00)))))
                )
        );
    }

    // ── 敌对城镇/据点指令实现 ────────────────────────────────────────────────

    private static int createTown(CommandSourceStack source, ResourceLocation factionId, String name, BlockPos pos, int radius, float score) {
        ServerLevel level = source.getLevel();
        FactionDefinition fac = FactionRegistry.getById(factionId);
        if (fac == null) {
            source.sendFailure(Component.literal("§c未找到已注册派系: " + factionId + "，按 TAB 键可查看可用派系列表！"));
            return 0;
        }

        CustomTerritoryRecord rec = AdventureAPI.createTown(level, pos, factionId, name, radius, score);
        source.sendSuccess(() -> Component.literal(String.format("§a[成功创建敌对城镇/据点] §f%s §7(派系: %s | 坐标: %d, %d, %d | 半径: %d 区块 | 基础分: %.1f)",
                rec.name(), rec.factionId(), pos.getX(), pos.getY(), pos.getZ(), radius, score)), true);
        return 1;
    }

    private static int deleteTown(CommandSourceStack source, String name) {
        ServerLevel level = source.getLevel();
        boolean removed = AdventureAPI.removeTown(level, name);
        if (removed) {
            source.sendSuccess(() -> Component.literal("§a[成功移除敌对城镇/据点] " + name), true);
            return 1;
        } else {
            source.sendFailure(Component.literal("§c未找到名为 '" + name + "' 的自定义城镇/据点"));
            return 0;
        }
    }

    private static int listTowns(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        Collection<civil_adventure.siege.HostileTownRecord> hostileTowns = AdventureAPI.getHostileTowns(level);
        Collection<CustomTerritoryRecord> customList = AdventureAPI.getAllTowns(level);
        int conquered = civil_adventure.siege.HostileTownStorage.get(level).getConqueredCount();

        if (hostileTowns.isEmpty() && customList.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§e当前维度尚无活跃敌对城镇或自定义据点（已攻克历史数: " + conquered + "）。"), false);
            return 0;
        }

        if (!hostileTowns.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§c=== 已确立的敌对城镇 (" + hostileTowns.size() + " | 累计已攻克: " + conquered + ") ==="), false);
            for (civil_adventure.siege.HostileTownRecord town : hostileTowns) {
                source.sendSuccess(() -> Component.literal(String.format("§c- §f%s §7[%s | %s | Tier %d] 位于 (%d, %d, %d) | 区块: %d | 分值: %.1f (峰值 %.1f)",
                        town.name(), town.factionId(), town.origin().displayName(), town.tier(),
                        town.epicenter().getX(), town.epicenter().getY(), town.epicenter().getZ(),
                        town.chunkCount(), town.currentScore(), town.peakScore())), false);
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

    // ── 调试指令实现 ──────────────────────────────────────────────────────────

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
            source.sendSuccess(() -> Component.literal("§7[调试] 当前位置位于 §e荒野/无统治区§7（未被任何宏观聚类领地覆盖）。"), false);
            return 1;
        }

        source.sendSuccess(() -> Component.literal("§6=== 宏观聚类探针诊断 (Cluster #" + cluster.getId() + ") ==="), false);
        source.sendSuccess(() -> Component.literal(String.format("§f主质心: §e(%d, %d, %d) §7| 统治派系: §b%s §7| 统治威胁总分: §c%.1f",
                cluster.getEpicenter().getX(), cluster.getEpicenter().getY(), cluster.getEpicenter().getZ(),
                cluster.hasDominance() ? cluster.getDominantFaction().id() : "无",
                cluster.getDominantTotalScore())), false);

        HostileTerritoryNodeManager nodeMgr = svc.getNodeManager(level.dimension().location());
        if (nodeMgr != null) {
            HostileTerritoryNode node = nodeMgr.getNode(cluster.getId());
            if (node != null) {
                long remLock = node.getRemainingLockoutTicks(level.getGameTime());
                String lockStr = remLock > 0 ? "§c已锁死 (余 " + remLock + " ticks)" : "§a就绪";
                source.sendSuccess(() -> Component.literal(String.format("§f敌对核心: §aTier %d §7| 警戒张力: §e%.1f%% §7| 攻城防抖锁: %s",
                        node.getTier(), node.getAlertTension(), lockStr)), false);
            }
        }
        civil_adventure.siege.HostileTownRecord town = AdventureAPI.getHostileTownAt(level, cluster.getEpicenter());
        if (town != null) {
            source.sendSuccess(() -> Component.literal(String.format("§f敌对城镇: §c%s §7(%s | Tier %d | 区块 %d | 峰值 %.1f)",
                    town.name(), town.origin().displayName(), town.tier(), town.chunkCount(), town.peakScore())), false);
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
            source.sendFailure(Component.literal("§c当前位置不在具有统治态的敌对聚类领地内，无法触发攻城！"));
            return 0;
        }

        HostileTerritoryNodeManager nodeMgr = svc.getNodeManager(level.dimension().location());
        HostileTerritoryNode node = nodeMgr != null ? nodeMgr.getNode(cluster.getId()) : null;
        if (node != null) {
            node.resetLockout();
        }

        boolean ok = SiegeEventManager.triggerEvents(level, cluster, node, "tension_full", 100.0f);
        if (ok) {
            source.sendSuccess(() -> Component.literal("§a[调试] 成功强制向聚类 [#" + cluster.getId() + "] 触发攻城突击反扑事件！"), true);
            return 1;
        } else {
            source.sendFailure(Component.literal("§c攻城事件未触发（可能数据包未配置匹配该派系的事件或条件不满足）。"));
            return 0;
        }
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
        if (nodeMgr == null) return 0;

        HostileTerritoryNode node = nodeMgr.getNode(cluster.getId());
        if (node == null) {
            source.sendFailure(Component.literal("§c未找到该聚类的敌对核心节点。"));
            return 0;
        }

        node.setAlertTension(value);
        source.sendSuccess(() -> Component.literal(String.format("§a[调试] 已将聚类 [#" + cluster.getId() + "] 的警戒张力值设定为 §e%.1f%%", value)), true);
        return 1;
    }

    private static int debugDump(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        try {
            File dumpFile = new File("logs/civil_adventure_debug_report.md");
            if (dumpFile.getParentFile() != null) dumpFile.getParentFile().mkdirs();

            StringBuilder sb = new StringBuilder();
            sb.append("# Civil Adventure 运行状态诊断快照 (Slim Core Debug Dump)\n\n");
            sb.append("- **生成时间**: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append("\n");
            sb.append("- **游戏 Tick**: ").append(level.getGameTime()).append("\n");
            sb.append("- **当前维度**: `").append(level.dimension().location()).append("`\n\n");

            sb.append("## 1. 注册派系生态\n");
            for (FactionDefinition f : FactionRegistry.getAllFactions()) {
                sb.append(String.format("- **%s** (%s) | 颜色: `#%06X` | 文明阵营: %s\n",
                        f.id(), f.nameTranslationKey(), f.colorRgb(), f.isCivilization()));
            }

            sb.append("\n## 2. 宏观聚类与敌对核心\n");
            int clusterCount = 0;
            AdventureScoreService svc = CivilAdventureMod.getScoreService();
            if (svc != null) {
                var cMgr = svc.getClusterManager(level.dimension().location());
                if (cMgr != null) {
                    var clusters = cMgr.getAllClusters();
                    clusterCount = clusters.size();
                    sb.append("当前维度聚类总数: **").append(clusterCount).append("**\n\n");
                    var nodeMgr = svc.getNodeManager(level.dimension().location());

                    for (MacroCluster c : clusters) {
                        sb.append(String.format("### 聚类 #%d\n", c.getId()));
                        sb.append(String.format("- 主质心: `(%d, %d, %d)`\n", c.getEpicenter().getX(), c.getEpicenter().getY(), c.getEpicenter().getZ()));
                        sb.append(String.format("- 统治派系: **%s** | 统治威胁分: `%.1f`\n",
                                c.hasDominance() ? c.getDominantFaction().id() : "荒野/无统治", c.getDominantTotalScore()));

                        if (nodeMgr != null) {
                            HostileTerritoryNode node = nodeMgr.getNode(c.getId());
                            if (node != null) {
                                sb.append(String.format("- 敌对虚拟核心: **Tier %d** | 警戒张力: `%.1f%%` | 攻城防抖: `%d ticks`\n",
                                        node.getTier(), node.getAlertTension(), node.getRemainingLockoutTicks(level.getGameTime())));
                            }
                        }
                    }
                }
            }

            sb.append("\n## 3. 自定义敌对城镇与据点\n");
            Collection<CustomTerritoryRecord> customTowns = AdventureAPI.getAllTowns(level);
            sb.append("自定义据点总数: **").append(customTowns.size()).append("**\n\n");
            for (CustomTerritoryRecord rec : customTowns) {
                sb.append(String.format("- **%s** (`%s`) 位于 `(%d, %d, %d)` | 半径: `%d` 区块 | 基础分: `%.1f`\n",
                        rec.name(), rec.factionId(), rec.center().getX(), rec.center().getY(), rec.center().getZ(),
                        rec.radiusChunks(), rec.baseScore()));
            }

            Files.writeString(dumpFile.toPath(), sb.toString(), StandardCharsets.UTF_8);

            final int finalClusterCount = clusterCount;
            source.sendSuccess(() -> Component.literal("§a[调试] 成功生成诊断快照！"), true);
            source.sendSuccess(() -> Component.literal("§e文件已落盘至: §f" + dumpFile.getAbsolutePath()), false);
            source.sendSuccess(() -> Component.literal(String.format("§7(汇总: %d 个聚类, %d 个自定义据点)",
                    finalClusterCount, customTowns.size())), false);
            return 1;
        } catch (Exception e) {
            CivilAdventureMod.LOGGER.error("[civil_adventure][DebugDump] 导出诊断快照失败", e);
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
            new AdventureNotificationPayload(title, subtitle, colorRgb, 95)
        );
        source.sendSuccess(() -> Component.literal("§a[调试] 已向客户端推送顶部 HUD 横幅通知。"), false);
        return 1;
    }
}
