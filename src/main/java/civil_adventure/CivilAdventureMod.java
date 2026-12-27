package civil_adventure;

import civil_adventure.block.AdventureSuppressorBlock;
import civil_adventure.block.AdventureSuppressorBlockEntity;
import civil_adventure.block.SuppressorRegistry;
import civil_adventure.block.WorldTerminalBlock;
import civil_adventure.block.WorldTerminalBlockEntity;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.config.AdventureConfig;
import civil_adventure.data.AdventureEntityLoader;
import civil_adventure.data.AdventureFuelLoader;
import civil_adventure.entity.EntityFactionTagManager;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.faction.event.DominanceBroadcastHandler;
import civil_adventure.network.*;
import civil_adventure.override.CleansedStructureStorage;
import civil_adventure.score.AdventureBlockLoader;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.siege.HostileTownLifecycleManager;
import civil_adventure.siege.TownEventManager;
import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Mod(CivilAdventureMod.MOD_ID)
@EventBusSubscriber(modid = CivilAdventureMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public class CivilAdventureMod {
    public static final String MOD_ID = "civil_adventure";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        new ResourceLocation(MOD_ID, "main"),
        () -> "2.0", s -> true, s -> true);

    public static final DeferredRegister<Block> BLOCKS =
        DeferredRegister.create(ForgeRegistries.BLOCKS, MOD_ID);
    public static final DeferredRegister<Item> ITEMS =
        DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
        DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final RegistryObject<AdventureSuppressorBlock> SUPPRESSOR_BLOCK = BLOCKS.register(
        "adventure_suppressor",
        () -> new AdventureSuppressorBlock(BlockBehaviour.Properties.of()
            .strength(3.0F)
            .requiresCorrectToolForDrops()));

    public static final RegistryObject<Item> SUPPRESSOR_ITEM = ITEMS.register(
        "adventure_suppressor",
        () -> new civil_adventure.block.SuppressorBlockItem(SUPPRESSOR_BLOCK.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<AdventureSuppressorBlockEntity>> SUPPRESSOR_BLOCK_ENTITY =
        BLOCK_ENTITIES.register("adventure_suppressor",
            () -> BlockEntityType.Builder.of(
                AdventureSuppressorBlockEntity::new, SUPPRESSOR_BLOCK.get()).build(null));

    public static final RegistryObject<WorldTerminalBlock> WORLD_TERMINAL_BLOCK = BLOCKS.register(
        "world_terminal",
        () -> new WorldTerminalBlock(BlockBehaviour.Properties.of()
            .strength(3.5F)
            .requiresCorrectToolForDrops()));

    public static final RegistryObject<Item> WORLD_TERMINAL_ITEM = ITEMS.register(
        "world_terminal",
        () -> new BlockItem(WORLD_TERMINAL_BLOCK.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<WorldTerminalBlockEntity>> WORLD_TERMINAL_BLOCK_ENTITY =
        BLOCK_ENTITIES.register("world_terminal",
            () -> BlockEntityType.Builder.of(
                WorldTerminalBlockEntity::new, WORLD_TERMINAL_BLOCK.get()).build(null));

    public static final RegistryObject<CreativeModeTab> CIVIL_ADVENTURE_TAB =
        CREATIVE_MODE_TABS.register("civil_adventure_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.civil_adventure"))
            .icon(() -> new ItemStack(SUPPRESSOR_ITEM.get()))
            .displayItems((parameters, output) -> {
                output.accept(SUPPRESSOR_ITEM.get());
                output.accept(WORLD_TERMINAL_ITEM.get());
            })
            .build());

    private static volatile AdventureScoreService scoreService;
    private static volatile EntityFactionTagManager entityTagManager;

    private final Map<UUID, Byte> prevPlayerFaction = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastTransitionTick = new ConcurrentHashMap<>();
    private static final int TRANSITION_COOLDOWN = 20;
    private long epoch = 0;

    public CivilAdventureMod() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, AdventureConfig.SPEC);
        software.bernie.geckolib.GeckoLib.initialize();

        IEventBus modBus = net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        CREATIVE_MODE_TABS.register(modBus);
        modBus.addListener(this::onCreativeTab);

        int id = 0;
        CHANNEL.registerMessage(id++, AdventureTransitionPayload.class,
            AdventureTransitionPayload::write, AdventureTransitionPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleTransition(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, AdventureClusterSyncPayload.class,
            AdventureClusterSyncPayload::write, AdventureClusterSyncPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleClusterSync(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, AdventureNotificationPayload.class,
            AdventureNotificationPayload::write, AdventureNotificationPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleAdventureNotification(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, SuppressorOpenScreenPayload.class,
            SuppressorOpenScreenPayload::write, SuppressorOpenScreenPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleSuppressorOpen(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, SuppressorConfigurePayload.class,
            SuppressorConfigurePayload::write, SuppressorConfigurePayload::read,
            (pkt, ctx) -> {
                ctx.get().enqueueWork(() -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender != null && sender.level() instanceof ServerLevel serverLevel) {
                        if (sender.blockPosition().distSqr(pkt.blockPos()) <= 100.0) {
                            BlockEntity be = serverLevel.getBlockEntity(pkt.blockPos());
                            if (be instanceof AdventureSuppressorBlockEntity suppressor) {
                                suppressor.applyPlayerConfiguration(sender, pkt.selectedBuffIds(), pkt.blockSpread(), pkt.activate());
                            }
                        }
                    }
                });
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, WorldTerminalSyncPayload.class,
            WorldTerminalSyncPayload::write, WorldTerminalSyncPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleWorldTerminalSync(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, WorldTerminalActionPayload.class,
            WorldTerminalActionPayload::write, WorldTerminalActionPayload::read,
            (pkt, ctx) -> {
                ctx.get().enqueueWork(() -> {
                    ServerPlayer sender = ctx.get().getSender();
                    if (sender == null || !(sender.level() instanceof ServerLevel serverLevel)) return;
                    if (sender.blockPosition().distSqr(pkt.terminalPos()) > 100.0) return;
                    if (!(serverLevel.getBlockEntity(pkt.terminalPos()) instanceof civil_adventure.block.WorldTerminalBlockEntity)) return;
                    WorldTerminalStorage storage = WorldTerminalStorage.get(serverLevel);
                    ResourceLocation dim = serverLevel.dimension().location();

                    if (pkt.action() == WorldTerminalActionPayload.ACTION_UPLOAD_SCOUTED) {
                        int count = storage.uploadScoutedChunks(serverLevel, sender, pkt.scoutedChunkKeys());
                        sender.displayClientMessage(Component.literal(
                                count > 0
                                        ? ("§a[世界终端] 服务端核验并更新 " + count + " 条权威情报（Rev #" + storage.getRevision() + "）")
                                        : ("§7[世界终端] 侦察范围内无新增或变动情报（Rev #" + storage.getRevision() + "）")
                        ), true);
                        for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), pkt.clientRevision(), false)) {
                            CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                        }
                    } else if (pkt.action() == WorldTerminalActionPayload.ACTION_PULL) {
                        boolean changed = storage.getRevision() != pkt.clientRevision();
                        for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), pkt.clientRevision(), false)) {
                            CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                        }
                        sender.displayClientMessage(Component.literal(
                                changed
                                        ? ("§b[世界终端] 已增量同步最新共享情报（Rev #" + storage.getRevision() + "）")
                                        : ("§7[世界终端] 当前已是最新情报版本（Rev #" + storage.getRevision() + "）")
                        ), true);
                    } else if (pkt.action() == WorldTerminalActionPayload.ACTION_CLEAR && sender.hasPermissions(2)) {
                        storage.clearAll();
                        for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), 0L, false)) {
                            CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                        }
                        sender.displayClientMessage(Component.literal("§e[世界终端] 已清空本维度持久化情报库"), true);
                    } else if (pkt.action() == WorldTerminalActionPayload.ACTION_ADD_OR_EDIT_PIN) {
                        var pin = storage.addOrEditPin(serverLevel, sender, pkt.targetId(),
                                pkt.targetX(), pkt.targetY(), pkt.targetZ(), pkt.iconId(), pkt.text());
                        if (pin != null) {
                            for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), pkt.clientRevision(), false)) {
                                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                            }
                            sender.displayClientMessage(Component.literal("§a[世界终端] 战术标注已保存"), true);
                        } else {
                            sender.displayClientMessage(Component.literal("§c[世界终端] 标注保存失败（已达单人上限或无权编辑）"), true);
                        }
                    } else if (pkt.action() == WorldTerminalActionPayload.ACTION_DELETE_PIN) {
                        if (storage.deletePin(sender, pkt.targetId())) {
                            for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), pkt.clientRevision(), false)) {
                                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                            }
                            sender.displayClientMessage(Component.literal("§e[世界终端] 已删除战术标注"), true);
                        }
                    } else if (pkt.action() == WorldTerminalActionPayload.ACTION_TOGGLE_REACTION) {
                        if (storage.toggleReaction(sender, pkt.targetId(), pkt.iconId())) {
                            for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), pkt.clientRevision(), false)) {
                                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                            }
                        }
                    } else if (pkt.action() == WorldTerminalActionPayload.ACTION_DISMISS_STALE_TOWN) {
                        if (storage.dismissStaleTown(serverLevel, pkt.targetId())) {
                            for (var sp : storage.buildSyncPayloads(serverLevel, sender, pkt.terminalPos(), pkt.clientRevision(), false)) {
                                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), sp);
                            }
                            sender.displayClientMessage(Component.literal("§a[世界终端] 已核销已坍塌的陈旧据点记录"), true);
                        } else {
                            sender.displayClientMessage(Component.literal("§c[世界终端] 该据点在服务端仍处于活跃状态，无法核销"), true);
                        }
                    }
                });
                ctx.get().setPacketHandled(true);
            });

        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onLivingDeath);
        MinecraftForge.EVENT_BUS.addListener(this::onBlockBreak);
        MinecraftForge.EVENT_BUS.addListener(this::onChunkUnload);
        MinecraftForge.EVENT_BUS.addListener(this::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(this::onChunkLoad);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLogin);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLogout);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerChangeDimension);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(DominanceBroadcastHandler::onDominanceChange);
    }

    private void onRegisterCommands(net.minecraftforge.event.RegisterCommandsEvent event) {
        civil_adventure.command.CivilAdventureCommand.register(event.getDispatcher());
    }

    private void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new civil_adventure.siege.SiegeEventManager());
        event.addListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resourceManager, ProfilerFiller profilerFiller) {
                return null;
            }

            @Override
            protected void apply(Void unused, ResourceManager resourceManager, ProfilerFiller profilerFiller) {
                FactionRegistry.reload(resourceManager);
                AdventureBlockLoader.reload(resourceManager);
                AdventureEntityLoader.reload(resourceManager);
                AdventureFuelLoader.reload(resourceManager);

                net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
                if (server != null && scoreService != null) {
                    scoreService.onReload(server.getAllLevels());
                }
            }
        });
    }

    private void onServerStarted(ServerStartedEvent event) {
        var server = event.getServer();
        scoreService = new AdventureScoreService();
        entityTagManager = new EntityFactionTagManager();

        FactionRegistry.reload(server.getResourceManager());
        AdventureBlockLoader.reload(server.getResourceManager());
        AdventureEntityLoader.reload(server.getResourceManager());
        AdventureFuelLoader.reload(server.getResourceManager());

        prevPlayerFaction.clear();
        lastTransitionTick.clear();
        DominanceBroadcastHandler.clearAll();
        SuppressorRegistry.clearAll();
        TownEventManager.clearCooldowns();
        HostileTownLifecycleManager.clearRuntimeState();
        LOGGER.info("[civil_adventure][Step 2/WorldInit] 敌对城镇、双层增幅、战术压制器与世界终端引擎初始化完成");

        for (ServerLevel level : server.getAllLevels()) {
            int cleansedCount = CleansedStructureStorage.get(level).getCleansedCount();
            LOGGER.info("[civil_adventure][Step 2/WorldInit] 维度 {} 威胁场就绪 (已载入 {} 个已肃清结构)",
                    level.dimension().location(), cleansedCount);
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        if (scoreService != null) { scoreService.shutdown(); scoreService = null; }
        if (entityTagManager != null) { entityTagManager.clear(); entityTagManager = null; }
        prevPlayerFaction.clear();
        lastTransitionTick.clear();
        DominanceBroadcastHandler.clearAll();
        SuppressorRegistry.clearAll();
        TownEventManager.clearCooldowns();
        HostileTownLifecycleManager.clearRuntimeState();
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (scoreService == null) return;

        long currentTick = event.getServer().getTickCount();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            if (AdventureConfig.isDimensionExcluded(level.dimension().location())) continue;
            scoreService.tickCooldown(level, currentTick);

            if (entityTagManager != null) {
                entityTagManager.tick(level);
            }

            for (ServerPlayer player : level.players()) {
                if (!player.isAlive()) continue;

                MacroCluster cluster = scoreService.getClusterAt(level, player.blockPosition());
                byte currentFactionIdx = (cluster != null && cluster.hasDominance()) ? cluster.getDominantIndex() : (byte) -1;
                UUID puid = player.getUUID();
                Byte prev = prevPlayerFaction.get(puid);

                if (prev != null && prev != currentFactionIdx) {
                    Long lastTick = lastTransitionTick.get(puid);
                    if (lastTick == null || currentTick - lastTick >= TRANSITION_COOLDOWN) {
                        epoch++;
                        boolean enteringNonCiv = currentFactionIdx > 0;
                        FactionDefinition dom = (cluster != null) ? cluster.getDominantFaction() : null;
                        String label = (dom != null) ? dom.nameTranslationKey() : "";

                        CHANNEL.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new AdventureTransitionPayload(enteringNonCiv, epoch, label));
                        lastTransitionTick.put(puid, currentTick);
                    }
                }
                prevPlayerFaction.put(puid, currentFactionIdx);
            }
        }
    }

    private void onLivingDeath(LivingDeathEvent event) {
        UUID uuid = event.getEntity().getUUID();
        if (entityTagManager != null) entityTagManager.onEntityRemoved(uuid);
        if (event.getEntity().level() instanceof ServerLevel serverLevel
                && !AdventureConfig.isDimensionExcluded(serverLevel.dimension().location())) {
            HostileTownLifecycleManager.onLivingDeath(serverLevel, event.getEntity());
        }
    }

    private void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel serverLevel
                && !AdventureConfig.isDimensionExcluded(serverLevel.dimension().location())) {
            HostileTownLifecycleManager.onBlockBroken(serverLevel, event.getPos());
        }
    }

    private void onLevelUnload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            civil_adventure.block.SuppressorRegistry.clearDimension(serverLevel);
            if (scoreService != null) {
                scoreService.onLevelUnload(serverLevel);
            }
        }
    }

    private void onChunkUnload(ChunkEvent.Unload event) {
        if (scoreService == null) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var pos = event.getChunk().getPos();
        scoreService.onChunkUnload(level, pos.x, pos.z);
    }

    private void onChunkLoad(ChunkEvent.Load event) {
        if (scoreService == null) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (AdventureConfig.isDimensionExcluded(level.dimension().location())) return;
        var pos = event.getChunk().getPos();
        scoreService.enqueueChunkLoad(level, pos.x, pos.z);
    }

    private void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (scoreService == null) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        if (AdventureConfig.isDimensionExcluded(level.dimension().location())) {
            scoreService.syncToPlayer(player);
            return;
        }
        BlockPos pos = player.blockPosition();
        int centerCx = pos.getX() >> 4;
        int centerCz = pos.getZ() >> 4;
        int radius = 10;

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int cx = centerCx + dx;
                int cz = centerCz + dz;
                if (level.getChunkSource().getChunkNow(cx, cz) != null) {
                    scoreService.enqueueChunkLoad(level, cx, cz);
                }
            }
        }

        scoreService.rebuildClustersImmediately(level);
        if (entityTagManager != null) {
            entityTagManager.reconcileOnLogin(player, level);
        }
        scoreService.syncToPlayer(player);
    }

    private void onPlayerChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (scoreService == null) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            prevPlayerFaction.remove(player.getUUID());
            ServerLevel level = player.serverLevel();
            if (AdventureConfig.isDimensionExcluded(level.dimension().location())) {
                scoreService.syncToPlayer(player);
                return;
            }
            scoreService.rebuildClustersImmediately(level);
            if (entityTagManager != null) {
                entityTagManager.reconcileOnLogin(player, player.serverLevel());
            }
            scoreService.syncToPlayer(player);
        }
    }

    private void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(SUPPRESSOR_ITEM.get());
            event.accept(WORLD_TERMINAL_ITEM.get());
        }
    }

    private void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        if (entityTagManager != null) {
            entityTagManager.onEntityRemoved(uuid);
        }
        prevPlayerFaction.remove(uuid);
        lastTransitionTick.remove(uuid);
        DominanceBroadcastHandler.onPlayerLogout(uuid);
    }

    public static AdventureScoreService getScoreService() { return scoreService; }
    public static EntityFactionTagManager getEntityTagManager() { return entityTagManager; }
}
