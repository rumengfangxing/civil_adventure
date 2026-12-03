package civil_adventure;

import civil_adventure.block.AdventureSuppressorBlock;
import civil_adventure.block.AdventureSuppressorBlockEntity;
import civil_adventure.cluster.MacroCluster;
import civil_adventure.config.AdventureConfig;
import civil_adventure.data.AdventureEntityLoader;
import civil_adventure.data.AdventureFuelLoader;
import civil_adventure.entity.EntityFactionTagManager;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.network.AdventureTransitionPayload;
import civil_adventure.score.AdventureBlockLoader;
import civil_adventure.score.AdventureScoreService;
import civil_adventure.override.CleansedStructureStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
        () -> "1.0", s -> true, s -> true);

    // ── 方块注册 ────────────────────────────────────────
    public static final DeferredRegister<Block> BLOCKS =
        DeferredRegister.create(ForgeRegistries.BLOCKS, MOD_ID);
    public static final DeferredRegister<Item> ITEMS =
        DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, MOD_ID);
    public static final DeferredRegister<net.minecraft.world.inventory.MenuType<?>> MENUS =
        DeferredRegister.create(ForgeRegistries.MENU_TYPES, MOD_ID);
    public static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPES =
        DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD_ID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
        DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final RegistryObject<net.minecraft.world.entity.EntityType<civil_adventure.entity.TravelerEntity>> TRAVELER_ENTITY =
        ENTITY_TYPES.register("traveler", () ->
            net.minecraft.world.entity.EntityType.Builder.<civil_adventure.entity.TravelerEntity>of(
                civil_adventure.entity.TravelerEntity::new, net.minecraft.world.entity.MobCategory.MISC)
                .sized(0.6F, 1.8F)
                .clientTrackingRange(10)
                .build("traveler"));

    public static final RegistryObject<Item> TRAVELER_TOKEN = ITEMS.register(
        "traveler_token",
        () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));

    public static final RegistryObject<net.minecraft.world.inventory.MenuType<civil_adventure.menu.TravelerMenu>> TRAVELER_MENU =
        MENUS.register("traveler_menu", () ->
            net.minecraftforge.common.extensions.IForgeMenuType.create(civil_adventure.menu.TravelerMenu::new));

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

    public static final RegistryObject<civil_adventure.block.TownHallMonolithBlock> TOWN_HALL_BLOCK = BLOCKS.register(
        "town_hall_monolith",
        () -> new civil_adventure.block.TownHallMonolithBlock(BlockBehaviour.Properties.of()
            .strength(4.0F, 1200.0F)
            .lightLevel(s -> 10)
            .requiresCorrectToolForDrops()));

    public static final RegistryObject<Item> TOWN_HALL_ITEM = ITEMS.register(
        "town_hall_monolith",
        () -> new net.minecraft.world.item.BlockItem(TOWN_HALL_BLOCK.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<civil_adventure.block.TownHallMonolithBlockEntity>> TOWN_HALL_BLOCK_ENTITY =
        BLOCK_ENTITIES.register("town_hall_monolith",
            () -> BlockEntityType.Builder.of(
                civil_adventure.block.TownHallMonolithBlockEntity::new, TOWN_HALL_BLOCK.get()).build(null));

    public static final RegistryObject<net.minecraft.world.inventory.MenuType<civil_adventure.menu.TownHallMenu>> TOWN_HALL_MENU =
        MENUS.register("town_hall",
            () -> net.minecraftforge.common.extensions.IForgeMenuType.create(civil_adventure.menu.TownHallMenu::new));

    public static final RegistryObject<CreativeModeTab> CIVIL_ADVENTURE_TAB =
        CREATIVE_MODE_TABS.register("civil_adventure_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.civil_adventure"))
            .icon(() -> new ItemStack(SUPPRESSOR_ITEM.get()))
            .displayItems((parameters, output) -> {
                output.accept(SUPPRESSOR_ITEM.get());
                output.accept(TOWN_HALL_ITEM.get());
                output.accept(TRAVELER_TOKEN.get());
            })
            .build());

    private static volatile AdventureScoreService scoreService;
    private static volatile EntityFactionTagManager entityTagManager;

    // 玩家宏观领地状态追踪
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
        MENUS.register(modBus);
        ENTITY_TYPES.register(modBus);
        CREATIVE_MODE_TABS.register(modBus);
        modBus.addListener(this::onCreativeTab);
        modBus.addListener(this::onEntityAttributeCreation);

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

        CHANNEL.registerMessage(id++, civil_adventure.network.AdventureClusterSyncPayload.class,
            civil_adventure.network.AdventureClusterSyncPayload::write,
            civil_adventure.network.AdventureClusterSyncPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleClusterSync(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, civil_adventure.network.TownHallSyncPayload.class,
            civil_adventure.network.TownHallSyncPayload::write,
            civil_adventure.network.TownHallSyncPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleTownHallSync(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, civil_adventure.network.TownHallActionPayload.class,
            civil_adventure.network.TownHallActionPayload::write,
            civil_adventure.network.TownHallActionPayload::read,
            (pkt, ctx) -> {
                ctx.get().enqueueWork(() -> {
                    net.minecraft.server.level.ServerPlayer player = ctx.get().getSender();
                    if (player != null && player.containerMenu instanceof civil_adventure.menu.TownHallMenu menu) {
                        menu.handleAction(player, pkt);
                    }
                });
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, civil_adventure.network.TravelerSyncPayload.class,
            civil_adventure.network.TravelerSyncPayload::write,
            civil_adventure.network.TravelerSyncPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleTravelerSync(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, civil_adventure.network.TravelerTradePayload.class,
            civil_adventure.network.TravelerTradePayload::write,
            civil_adventure.network.TravelerTradePayload::read,
            (pkt, ctx) -> {
                ctx.get().enqueueWork(() -> {
                    net.minecraft.server.level.ServerPlayer player = ctx.get().getSender();
                    if (player != null && player.containerMenu instanceof civil_adventure.menu.TravelerMenu menu && menu.stillValid(player)) {
                        if (pkt.action == civil_adventure.network.TravelerTradePayload.Action.SUBMIT_ITEM) {
                            menu.handleSubmit(player);
                        } else if (pkt.action == civil_adventure.network.TravelerTradePayload.Action.BUY_TRADE) {
                            menu.handleBuy(player, pkt.tradeIndex, false);
                        } else if (pkt.action == civil_adventure.network.TravelerTradePayload.Action.BUY_ALL_TRADE) {
                            menu.handleBuy(player, pkt.tradeIndex, true);
                        } else if (pkt.action == civil_adventure.network.TravelerTradePayload.Action.SWITCH_TAB) {
                            menu.setTab(pkt.tradeIndex == 0 ? civil_adventure.menu.TravelerMenu.Tab.SUPPLY : civil_adventure.menu.TravelerMenu.Tab.SHOP);
                        }
                    }
                });
                ctx.get().setPacketHandled(true);
            });

        CHANNEL.registerMessage(id++, civil_adventure.network.AdventureNotificationPayload.class,
            civil_adventure.network.AdventureNotificationPayload::write,
            civil_adventure.network.AdventureNotificationPayload::read,
            (pkt, ctx) -> {
                net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                    net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> civil_adventure.client.ClientPayloadHandler.handleAdventureNotification(pkt, ctx.get())
                );
                ctx.get().setPacketHandled(true);
            });

        MinecraftForge.EVENT_BUS.addListener(this::onAddReloadListeners);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onLivingDeath);
        MinecraftForge.EVENT_BUS.addListener(this::onChunkUnload);
        MinecraftForge.EVENT_BUS.addListener(this::onChunkLoad);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLogin);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLogout);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerChangeDimension);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(civil_adventure.faction.event.DominanceBroadcastHandler::onDominanceChange);
    }

    private void onRegisterCommands(net.minecraftforge.event.RegisterCommandsEvent event) {
        civil_adventure.command.CivilAdventureCommand.register(event.getDispatcher());
    }

    private void onEntityAttributeCreation(net.minecraftforge.event.entity.EntityAttributeCreationEvent event) {
        event.put(TRAVELER_ENTITY.get(), civil_adventure.entity.TravelerEntity.createAttributes().build());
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
        LOGGER.info("[civil_adventure][Step 2/WorldInit] 2.0 宏观生态对抗与威胁场引擎初始化完成");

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
        civil_adventure.entity.TravelerSpawner.clear();
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (scoreService == null) return;

        // 驱动远方旅客生成与来访调度
        civil_adventure.entity.TravelerSpawner.tick(event.getServer());

        long currentTick = event.getServer().getTickCount();

        for (ServerLevel level : event.getServer().getAllLevels()) {
            // 1. 冷却到期批量重算脏区块与宏观连通域聚类
            scoreService.tickCooldown(level, currentTick);

            // 2. 驱动生物【是 / 非】Tag 租约与防抖延迟剥离
            if (entityTagManager != null) {
                entityTagManager.tick(level);
            }

            // 3. 玩家跨领地 HUD 标签推送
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

                        LOGGER.debug("[civil_adventure][Step 5/ZoneDominance] 玩家 {} 跨越地缘边界进入 [{}] 领地 (坐标: {}, {}, {} | 聚类ID: #{} | 威胁总分: {})",
                                player.getName().getString(),
                                dom != null ? dom.id() : "荒野/无统治",
                                player.getBlockX(), player.getBlockY(), player.getBlockZ(),
                                cluster != null ? cluster.getId() : 0,
                                cluster != null ? String.format("%.1f", cluster.getDominantTotalScore()) : "0.0");

                        CHANNEL.send(
                            PacketDistributor.PLAYER.with(() -> player),
                            new AdventureTransitionPayload(enteringNonCiv, epoch, label));
                        lastTransitionTick.put(puid, currentTick);
                    }
                }
                prevPlayerFaction.put(puid, currentFactionIdx);
            }
        }

        // 4. 驱动联邦与市政方碑跨城镇地缘增益调度
        civil_adventure.federation.FederationBuffService.onServerTick(event.getServer());
    }

    private void onLivingDeath(LivingDeathEvent event) {
        UUID uuid = event.getEntity().getUUID();
        if (entityTagManager != null) entityTagManager.onEntityRemoved(uuid);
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
        var chunk = event.getChunk();
        var pos = chunk.getPos();
        scoreService.onChunkLoaded(level, chunk, pos.x, pos.z);
    }

    private void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (scoreService == null) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ServerLevel level = player.serverLevel();
        BlockPos pos = player.blockPosition();
        int centerCx = pos.getX() >> 4;
        int centerCz = pos.getZ() >> 4;
        int radius = 10;
        int scannedCount = 0;

        LOGGER.info("[civil_adventure][Step 2/WorldInit] 玩家 {} 进入维度 {}，开始预热扫描周围区块 (半径: {})...",
                player.getName().getString(), level.dimension().location(), radius);

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int cx = centerCx + dx;
                int cz = centerCz + dz;
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null) {
                    scoreService.onChunkLoaded(level, chunk, cx, cz);
                    scannedCount++;
                }
            }
        }

        scoreService.rebuildClustersImmediately(level);
        scoreService.syncToPlayer(player);
        LOGGER.info("[civil_adventure][Step 2/WorldInit] 玩家初始区域预热完成，共预热扫描 {} 个已加载区块", scannedCount);
    }

    private void onPlayerChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (scoreService == null) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            prevPlayerFaction.remove(player.getUUID());
            scoreService.rebuildClustersImmediately(player.serverLevel());
            scoreService.syncToPlayer(player);
        }
    }

    private void onCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(SUPPRESSOR_ITEM.get());
            event.accept(TOWN_HALL_ITEM.get());
        }
    }

    private void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        prevPlayerFaction.remove(uuid);
        lastTransitionTick.remove(uuid);
    }

    public static AdventureScoreService getScoreService() { return scoreService; }
    public static EntityFactionTagManager getEntityTagManager() { return entityTagManager; }
}
