package civil_adventure.command;

import civil_adventure.CivilAdventureMod;
import civil_adventure.api.AdventureAPI;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.entity.TravelerEntity;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.federation.FederationRecord;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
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
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 模组主指令与调试工具箱：
 * 1. 城镇与据点创建/删除/列表；
 * 2. 深度调试指令集 (/civil_adventure debug ...)，支持聚类检测、攻城触发、声望调整、旅客测试与全量诊断导出 (Dump)。
 */
public class CivilAdventureCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("civil_adventure")
                .requires(s -> s.hasPermission(2))
                // ── 城镇据点常规指令 ──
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
                    .then(Commands.literal("member")
                        .then(Commands.literal("add")
                            .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx -> addTownMember(ctx.getSource(), net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("remove")
                            .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx -> removeTownMember(ctx.getSource(), net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("list")
                            .executes(ctx -> listTownMembers(ctx.getSource())))
                    )
                )
                // ── 深度调试指令集 ──
                .then(Commands.literal("debug")
                    // 1. 聚类与地缘探针
                    .then(Commands.literal("cluster")
                        .executes(ctx -> debugCluster(ctx.getSource())))
                    // 2. 攻城反扑与警戒张力控制
                    .then(Commands.literal("siege")
                        .then(Commands.literal("trigger")
                            .executes(ctx -> debugSiegeTrigger(ctx.getSource())))
                        .then(Commands.literal("tension")
                            .then(Commands.argument("value", FloatArgumentType.floatArg(0.0f, 100.0f))
                                .executes(ctx -> debugSiegeTension(ctx.getSource(), FloatArgumentType.getFloat(ctx, "value"))))))
                    // 3. 本地城镇/村庄状态诊断
                    .then(Commands.literal("town")
                        .executes(ctx -> debugTown(ctx.getSource())))
                    // 4. 联邦网络状态诊断
                    .then(Commands.literal("federation")
                        .executes(ctx -> debugFederation(ctx.getSource())))
                    // 5. 声望控制 (飞轮加速测试)
                    .then(Commands.literal("reputation")
                        .then(Commands.literal("set")
                            .then(Commands.argument("amount", IntegerArgumentType.integer())
                                .executes(ctx -> debugSetReputation(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "amount")))))
                        .then(Commands.literal("add")
                            .then(Commands.argument("amount", IntegerArgumentType.integer())
                                .executes(ctx -> debugAddReputation(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "amount"))))))
                    // 6. 文明分调整
                    .then(Commands.literal("civil_score")
                        .then(Commands.literal("set")
                            .then(Commands.argument("amount", FloatArgumentType.floatArg(0.0f))
                                .executes(ctx -> debugSetCivilScore(ctx.getSource(), FloatArgumentType.getFloat(ctx, "amount"))))))
                    // 7. 远方旅客调试与触发
                    .then(Commands.literal("traveler")
                        .then(Commands.literal("spawn")
                            .executes(ctx -> debugSpawnTraveler(ctx.getSource(), null))
                            .then(Commands.argument("profession", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("scholar", "trader", "gourmet", "arms_merchant"), b))
                                .executes(ctx -> debugSpawnTraveler(ctx.getSource(), StringArgumentType.getString(ctx, "profession")))))
                        .then(Commands.literal("triple")
                            .executes(ctx -> debugTravelerTriple(ctx.getSource())))
                        .then(Commands.literal("kill")
                            .executes(ctx -> debugTravelerKill(ctx.getSource())))
                        .then(Commands.literal("clear")
                            .executes(ctx -> debugTravelerClear(ctx.getSource())))
                        .then(Commands.literal("points")
                            .then(Commands.argument("amount", IntegerArgumentType.integer())
                                .executes(ctx -> debugTravelerPoints(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "amount"))))))
                    // 8. 诊断快照全量导出 (Dump to file for Review Package)
                    .then(Commands.literal("dump")
                        .executes(ctx -> debugDump(ctx.getSource())))
                    // 9. 顶部 HUD 横幅预览测试
                    .then(Commands.literal("hud")
                        .executes(ctx -> debugHud(ctx.getSource(), "地缘更迭 · 感染派系", "异化扩散：该区域已落入【感染派系】控制之下", 0xD055FF))
                        .then(Commands.argument("title", StringArgumentType.string())
                            .executes(ctx -> debugHud(ctx.getSource(), StringArgumentType.getString(ctx, "title"), "", 0xFFAA00))
                            .then(Commands.argument("subtitle", StringArgumentType.string())
                                .executes(ctx -> debugHud(ctx.getSource(), StringArgumentType.getString(ctx, "title"), StringArgumentType.getString(ctx, "subtitle"), 0xFFAA00)))))
                )
        );
    }

    // ── 基础城镇指令实现 ──────────────────────────────────────────────────────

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
            node.resetLockout(); // 解除防抖锁以便测试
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

    private static int debugTown(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        FederationStorage storage = FederationStorage.get(level);

        TownHallRecord nearest = null;
        double nearestDistSq = Double.MAX_VALUE;

        for (TownHallRecord town : storage.getAllTowns()) {
            if (!town.getDimension().equals(level.dimension())) continue;
            double dSq = town.getPos().distSqr(pos);
            if (dSq < nearestDistSq) {
                nearestDistSq = dSq;
                nearest = town;
            }
        }

        if (nearest == null || Math.sqrt(nearestDistSq) > 128.0) {
            source.sendSuccess(() -> Component.literal("§7[调试] 周边 128 格内未检测到市政方碑。"), false);
            return 1;
        }

        TownHallRecord t = nearest;
        double dist = Math.sqrt(nearestDistSq);
        source.sendSuccess(() -> Component.literal("§6=== 临近市政方碑状态诊断 【" + t.getName() + "】 ==="), false);
        source.sendSuccess(() -> Component.literal(String.format("§f坐标: §e(%d, %d, %d) §7(距您 %.1f 格) | 领主: §b%s",
                t.getPos().getX(), t.getPos().getY(), t.getPos().getZ(), dist, t.getOwnerName())), false);
        source.sendSuccess(() -> Component.literal(String.format("§f收编状态: %s §7| 派生阶位: §aLv.%d §7| 所属联邦: %s",
                t.isIncorporated() ? "§a已完成收编自治" : "§e村庄共存期",
                t.getLevel(),
                t.getFederationId() != null ? "§b已加入" : "§7未加入")), false);
        source.sendSuccess(() -> Component.literal(String.format("§f基础设施: §a%d 村民 §7/ §e%d 床位 §7/ §b%d 工位 §7| 赎买金: §6%d 绿宝石",
                t.getVillagers(), t.getBeds(), t.getWorkstations(), t.getBuyoutPrice())), false);
        source.sendSuccess(() -> Component.literal(String.format("§f属地文明分: §d%.1f §7(基线: §f%.1f§7) | 市政声望: §e+%d",
                t.getCivilScore(), t.getBaselineCivilScore(), t.getReputation())), false);
        source.sendSuccess(() -> Component.literal(String.format("§f已合并 Civillis 讲台: §6%d 座 §7| 激活增益池: §b%s",
                t.getLinkedTcCount(), t.getActiveBuffs())), false);
        return 1;
    }

    private static int debugFederation(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        FederationStorage storage = FederationStorage.get(level);
        Collection<FederationRecord> feds = storage.getAllFederations();

        if (feds.isEmpty()) {
            source.sendSuccess(() -> Component.literal("§7[调试] 当前世界尚未创建任何自由联邦网络。"), false);
            return 1;
        }

        source.sendSuccess(() -> Component.literal("§6=== 当前世界自由联邦网络列表 (" + feds.size() + ") ==="), false);
        for (FederationRecord fed : feds) {
            double civilScore = fed.calculateTotalCivilScore(storage);
            int rep = fed.calculateTotalReputation(storage);
            int radiusChunks = fed.calculateInfluenceRadiusChunks(storage);

            source.sendSuccess(() -> Component.literal(String.format("§e🌐 联邦 【%s】 §7(盟主: §b%s§7)", fed.getName(), fed.getLeaderName())), false);
            source.sendSuccess(() -> Component.literal(String.format("  §f总文明分: §d%.1f §7(防垫分算法) | 🎖️ 总声望: §e+%d | 📡 辐射半径: §a+%d 区块",
                    civilScore, rep, radiusChunks)), false);
            source.sendSuccess(() -> Component.literal("  §f下辖子城镇: §7" + fed.getMemberTownIds().size() + " 座"), false);
        }
        return feds.size();
    }

    private static int debugSetReputation(CommandSourceStack source, int amount) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);
        if (town == null) {
            source.sendFailure(Component.literal("§c周边未找到市政方碑！"));
            return 0;
        }

        town.setReputation(amount);
        FederationStorage.get(level).setDirty();
        source.sendSuccess(() -> Component.literal(String.format("§a[调试] 已将城镇 【%s】 的声望直接设定为 §e+%d", town.getName(), amount)), true);
        return 1;
    }

    private static int debugAddReputation(CommandSourceStack source, int delta) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);
        if (town == null) {
            source.sendFailure(Component.literal("§c周边未找到市政方碑！"));
            return 0;
        }

        town.addReputation(delta);
        FederationStorage.get(level).setDirty();
        source.sendSuccess(() -> Component.literal(String.format("§a[调试] 已向城镇 【%s】 注入声望 %s%d (当前: %d)",
                town.getName(), delta >= 0 ? "+" : "", delta, town.getReputation())), true);
        return 1;
    }

    private static int debugSetCivilScore(CommandSourceStack source, float amount) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);
        if (town == null) {
            source.sendFailure(Component.literal("§c周边未找到市政方碑！"));
            return 0;
        }

        town.setCivilScore(amount);
        FederationStorage.get(level).setDirty();
        source.sendSuccess(() -> Component.literal(String.format("§a[调试] 已将城镇 【%s】 的文明繁荣分设定为 §d%.1f", town.getName(), amount)), true);
        return 1;
    }

    private static int debugSpawnTraveler(CommandSourceStack source, String professionId) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);

        TravelerEntity traveler = new TravelerEntity(CivilAdventureMod.TRAVELER_ENTITY.get(), level);
        if (town != null) {
            traveler.initTown(town);
        } else {
            // 没有城镇时以玩家所在位置为临时驻地
            TownHallRecord mockTown = new TownHallRecord(UUID.randomUUID(), "旅行驻地", source.getEntity() != null ? source.getEntity().getUUID() : UUID.randomUUID(),
                    "开拓者", level.dimension(), pos, 1, null);
            traveler.initTown(mockTown);
        }

        if (professionId != null && !professionId.isBlank()) {
            // 指定职业
            var prof = civil_adventure.entity.TravelerProfession.get(professionId);
            if (prof != null) {
                traveler.setCustomName(Component.literal(prof.title + " · 调试者"));
            }
        }

        traveler.moveTo(source.getPosition().x, source.getPosition().y, source.getPosition().z, level.random.nextFloat() * 360F, 0F);
        level.addFreshEntity(traveler);

        source.sendSuccess(() -> Component.literal("§a[调试] 成功在当前位置召唤远方旅客 【" + traveler.getDisplayName().getString() + "】！"), true);
        return 1;
    }

    private static int debugTravelerTriple(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        TravelerEntity traveler = findNearestTraveler(level, BlockPos.containing(source.getPosition()));
        if (traveler == null) {
            source.sendFailure(Component.literal("§c周边 24 格内未找到远方旅客！"));
            return 0;
        }

        // 将三大需求充盈至 100%
        traveler.addCurrentWealth(traveler.getWealthQuota());
        traveler.addCurrentFood(traveler.getFoodQuota());
        traveler.addCurrentSpecial(traveler.getSpecialQuota());
        traveler.setCompletedTriple(true);

        // 盛大礼花与欢呼仪式
        level.sendParticles(ParticleTypes.FIREWORK, traveler.getX(), traveler.getY() + 1.5, traveler.getZ(), 40, 0.8, 0.8, 0.8, 0.15);
        level.playSound(null, traveler.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 2.0F, 1.0F);

        // 给予执行玩家信物
        if (source.getEntity() instanceof Player player) {
            ItemStack token = new ItemStack(CivilAdventureMod.TRAVELER_TOKEN.get());
            if (!player.getInventory().add(token)) player.drop(token, false);
        }

        // 为临近城镇加声望
        TownHallRecord town = findNearestTown(level, traveler.blockPosition());
        if (town != null) {
            town.addReputation(100);
            FederationStorage.get(level).setDirty();
        }

        source.sendSuccess(() -> Component.literal("§6[调试] ★ 已充盈旅客需求并触发盛大贸易大满贯！城镇声望 +100，并颁发欢呼信物！"), true);
        return 1;
    }

    private static int debugTravelerPoints(CommandSourceStack source, int amount) {
        ServerLevel level = source.getLevel();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§c仅玩家可执行此指令。"));
            return 0;
        }

        TravelerEntity traveler = findNearestTraveler(level, player.blockPosition());
        if (traveler == null) {
            source.sendFailure(Component.literal("§c周边 24 格内未找到远方旅客！"));
            return 0;
        }

        traveler.addPlayerPoints(player.getUUID(), amount);
        source.sendSuccess(() -> Component.literal(String.format("§a[调试] 已为当前玩家增加 %d 旅客交易积分 (当前总积分: %d)",
                amount, traveler.getPlayerPoints(player.getUUID()))), true);
        return 1;
    }

    private static int debugTravelerKill(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        TravelerEntity traveler = findNearestTraveler(level, BlockPos.containing(source.getPosition()));
        if (traveler == null) {
            source.sendFailure(Component.literal("§c周边 24 格内未找到远方旅客！"));
            return 0;
        }

        traveler.die(level.damageSources().generic());
        traveler.discard();
        source.sendSuccess(() -> Component.literal("§c[调试] 已击杀旅客实体，触发安保高压线惩罚！"), true);
        return 1;
    }

    private static int debugTravelerClear(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        AABB box = new AABB(BlockPos.containing(source.getPosition())).inflate(64);
        List<TravelerEntity> list = level.getEntitiesOfClass(TravelerEntity.class, box);
        for (TravelerEntity tr : list) {
            tr.discard();
        }
        source.sendSuccess(() -> Component.literal("§a[调试] 已清理周边 " + list.size() + " 名旅客实体。"), true);
        return list.size();
    }

    // ── 全量诊断快照导出 (Dump) ──────────────────────────────────────────────

    private static int debugDump(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        try {
            File dumpFile = new File("logs/civil_adventure_debug_report.md");
            if (dumpFile.getParentFile() != null) dumpFile.getParentFile().mkdirs();

            StringBuilder sb = new StringBuilder();
            sb.append("# Civil Adventure 运行状态全量诊断快照 (Debug Dump Report)\n\n");
            sb.append("- **生成时间**: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())).append("\n");
            sb.append("- **游戏 Tick**: ").append(level.getGameTime()).append("\n");
            sb.append("- **当前维度**: `").append(level.dimension().location()).append("`\n\n");

            // 1. 派系列表
            sb.append("## 1. 注册派系生态\n");
            for (FactionDefinition f : FactionRegistry.getAllFactions()) {
                sb.append(String.format("- **%s** (%s) | 颜色: `#%06X` | 文明阵营: %s\n",
                        f.id(), f.nameTranslationKey(), f.colorRgb(), f.isCivilization()));
            }

            // 2. 宏观聚类与敌对核心
            sb.append("\n## 2. 宏观聚类与地缘态势\n");
            AdventureScoreService svc = CivilAdventureMod.getScoreService();
            if (svc != null) {
                var cMgr = svc.getClusterManager(level.dimension().location());
                if (cMgr != null) {
                    var clusters = cMgr.getAllClusters();
                    sb.append("当前维度聚类总数: **").append(clusters.size()).append("**\n\n");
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

            // 3. 市政方碑与村庄
            sb.append("\n## 3. 市政方碑与聚落治理 (TownHall)\n");
            FederationStorage storage = FederationStorage.get(level);
            var towns = storage.getAllTowns();
            sb.append("全域市政方碑总数: **").append(towns.size()).append("**\n\n");
            for (TownHallRecord t : towns) {
                sb.append(String.format("### 城镇 【%s】 (UUID: `%s`)\n", t.getName(), t.getId()));
                sb.append(String.format("- 坐标: `(%d, %d, %d)` | 维度: `%s` | 领主: `%s`\n",
                        t.getPos().getX(), t.getPos().getY(), t.getPos().getZ(), t.getDimension().location(), t.getOwnerName()));
                sb.append(String.format("- 状态: **%s** | 派生阶位: `Lv.%d` | 声望: `+%d`\n",
                        t.isIncorporated() ? "已收编自治体" : "村庄共存期", t.getLevel(), t.getReputation()));
                sb.append(String.format("- 基础设施评估: `%d 村民, %d 床位, %d 工位` | 属地文明分: `%.1f` (基线: `%.1f`) | 赎买金: `%d 绿宝石`\n",
                        t.getVillagers(), t.getBeds(), t.getWorkstations(), t.getCivilScore(), t.getBaselineCivilScore(), t.getBuyoutPrice()));
                sb.append(String.format("- 合并 Civillis 讲台: `%d 座` | 激活增益池: `%s`\n",
                        t.getLinkedTcCount(), t.getActiveBuffs()));
            }

            // 4. 自由联邦网络
            sb.append("\n## 4. 自由联邦网络 (Federation)\n");
            var feds = storage.getAllFederations();
            sb.append("活跃联邦总数: **").append(feds.size()).append("**\n\n");
            for (FederationRecord fed : feds) {
                sb.append(String.format("### 自由联邦 【%s】 (UUID: `%s`)\n", fed.getName(), fed.getId()));
                sb.append(String.format("- 盟主领袖: `%s` | 成员城镇数: `%d`\n", fed.getLeaderName(), fed.getMemberTownIds().size()));
                sb.append(String.format("- 联邦总文明分: `%.1f` (防垫分算法) | 联邦总声望: `+%d`\n",
                        fed.calculateTotalCivilScore(storage), fed.calculateTotalReputation(storage)));
                sb.append(String.format("- 辐射影响力半径: `+%d 区块` (仅在辐射圈内豁免讲台间距)\n",
                        fed.calculateInfluenceRadiusChunks(storage)));
            }

            // 5. 存活旅客实体
            sb.append("\n## 5. 远方旅客生态 (Travelers)\n");
            AABB globalBox = new AABB(-30000000, -64, -30000000, 30000000, 320, 30000000);
            List<TravelerEntity> travelers = level.getEntitiesOfClass(TravelerEntity.class, globalBox);
            sb.append("当前世界存活旅客总数: **").append(travelers.size()).append("**\n\n");
            for (TravelerEntity tr : travelers) {
                sb.append(String.format("- **【%s】** (`%s`) 位于 `(%d, %d, %d)`\n",
                        tr.getDisplayName().getString(), tr.getProfessionId(), tr.getBlockX(), tr.getBlockY(), tr.getBlockZ()));
                sb.append(String.format("  - 💰 财富满足度: `%d/%d` (%.1f%%) | 当前倍率: `%s`\n",
                        tr.getCurrentWealth(), tr.getWealthQuota(), (double)tr.getCurrentWealth()/tr.getWealthQuota()*100,
                        TravelerEntity.getMultiplierBadge(TravelerEntity.getMultiplier(tr.getCurrentWealth(), tr.getWealthQuota()))));
                sb.append(String.format("  - 🍖 食物满足度: `%d/%d` (%.1f%%) | 当前倍率: `%s`\n",
                        tr.getCurrentFood(), tr.getFoodQuota(), (double)tr.getCurrentFood()/tr.getFoodQuota()*100,
                        TravelerEntity.getMultiplierBadge(TravelerEntity.getMultiplier(tr.getCurrentFood(), tr.getFoodQuota()))));
                sb.append(String.format("  - 🔮 特需满足度: `%d/%d` (%.1f%%) | 当前倍率: `%s`\n",
                        tr.getCurrentSpecial(), tr.getSpecialQuota(), (double)tr.getCurrentSpecial()/tr.getSpecialQuota()*100,
                        TravelerEntity.getMultiplierBadge(TravelerEntity.getMultiplier(tr.getCurrentSpecial(), tr.getSpecialQuota()))));
                sb.append(String.format("  - 盛大贸易大满贯: `%s` | 剩余逗留: `%d ticks`\n",
                        tr.isCompletedTriple() ? "✔ 已达成" : "未达成", tr.getRemainingTicks()));
            }

            Files.writeString(dumpFile.toPath(), sb.toString(), StandardCharsets.UTF_8);

            source.sendSuccess(() -> Component.literal("§a[调试] 成功生成全量诊断快照！"), true);
            source.sendSuccess(() -> Component.literal("§e文件已落盘至: §f" + dumpFile.getAbsolutePath()), false);
            source.sendSuccess(() -> Component.literal(String.format("§7(汇总: %d 个聚类, %d 座城镇, %d 个联邦, %d 名旅客)",
                    svc != null && svc.getClusterManager(level.dimension().location()) != null ? svc.getClusterManager(level.dimension().location()).getAllClusters().size() : 0,
                    towns.size(), feds.size(), travelers.size())), false);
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

    private static int addTownMember(CommandSourceStack source, ServerPlayer targetPlayer) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);
        if (town == null) {
            source.sendFailure(Component.literal("§c周边 64 格内未找到市政方碑！"));
            return 0;
        }

        town.addMember(targetPlayer.getUUID());
        FederationStorage.get(level).setDirty();
        source.sendSuccess(() -> Component.literal(String.format("§a[城镇] 成功将玩家 【%s】 登记为城镇 【%s】 的正式成员！",
                targetPlayer.getName().getString(), town.getName())), true);
        targetPlayer.sendSystemMessage(Component.literal(String.format("§a[城镇] 您已被接纳为城镇 【%s】 的正式成员，现可共享城镇商队贸易！", town.getName())));
        return 1;
    }

    private static int removeTownMember(CommandSourceStack source, ServerPlayer targetPlayer) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);
        if (town == null) {
            source.sendFailure(Component.literal("§c周边 64 格内未找到市政方碑！"));
            return 0;
        }

        if (town.getOwnerUuid() != null && town.getOwnerUuid().equals(targetPlayer.getUUID())) {
            source.sendFailure(Component.literal("§c无法移除城镇所有者/镇长！"));
            return 0;
        }

        town.removeMember(targetPlayer.getUUID());
        FederationStorage.get(level).setDirty();
        source.sendSuccess(() -> Component.literal(String.format("§e[城镇] 已将玩家 【%s】 从城镇 【%s】 成员名单中注销。",
                targetPlayer.getName().getString(), town.getName())), true);
        return 1;
    }

    private static int listTownMembers(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        BlockPos pos = BlockPos.containing(source.getPosition());
        TownHallRecord town = findNearestTown(level, pos);
        if (town == null) {
            source.sendFailure(Component.literal("§c周边 64 格内未找到市政方碑！"));
            return 0;
        }

        source.sendSuccess(() -> Component.literal("§6=== 城镇 【" + town.getName() + "】 成员列表 ==="), false);
        source.sendSuccess(() -> Component.literal("§e镇长领主: §b" + town.getOwnerName() + " §7(" + town.getOwnerUuid() + ")"), false);
        source.sendSuccess(() -> Component.literal("§f登记成员 (" + town.getMemberUuids().size() + " 人):"), false);
        for (UUID u : town.getMemberUuids()) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(u);
            String name = (p != null) ? p.getName().getString() : u.toString();
            source.sendSuccess(() -> Component.literal("  §7· §f" + name), false);
        }
        return 1;
    }

    // ── 辅助检索工具方法 ──────────────────────────────────────────────────────

    private static TownHallRecord findNearestTown(ServerLevel level, BlockPos pos) {
        FederationStorage storage = FederationStorage.get(level);
        TownHallRecord nearest = null;
        double nearestDistSq = Double.MAX_VALUE;

        for (TownHallRecord town : storage.getAllTowns()) {
            if (!town.getDimension().equals(level.dimension())) continue;
            double dSq = town.getPos().distSqr(pos);
            if (dSq < nearestDistSq) {
                nearestDistSq = dSq;
                nearest = town;
            }
        }
        return nearest;
    }

    private static TravelerEntity findNearestTraveler(ServerLevel level, BlockPos pos) {
        AABB box = new AABB(pos).inflate(24);
        List<TravelerEntity> list = level.getEntitiesOfClass(TravelerEntity.class, box);
        if (list.isEmpty()) return null;
        list.sort(Comparator.comparingDouble(e -> e.distanceToSqr(pos.getX(), pos.getY(), pos.getZ())));
        return list.get(0);
    }
}
