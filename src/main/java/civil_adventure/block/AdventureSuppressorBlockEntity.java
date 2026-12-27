package civil_adventure.block;

import civil_adventure.CivilAdventureMod;
import civil_adventure.config.AdventureConfig;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil_adventure.faction.TownBuffEntry;
import civil_adventure.faction.TownDirectionDef;
import civil_adventure.network.SuppressorOpenScreenPayload;
import civil_adventure.siege.HostileTownRecord;
import civil_adventure.siege.HostileTownStorage;
import civil_adventure.siege.TownEventManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;

import java.util.*;

/**
 * 战术干扰塔式冒险区压制核心方块实体（GeckoLib 动画）：
 * - 侦测周边敌对城镇、锚点余量与激活的城镇增幅条目；
 * - 由玩家在 UI 中自选镇压条目 + 封锁蔓延开关，按效果一次性扣除消耗品（时间仅作调谐启动过程，启动后持久维持）；
 * - 启动/切换目标时向受影响敌对城镇发射 suppressor_active 干扰反制事件触发器。
 *
 * 状态机：
 * - 0 (IDLE)   → idle 动画
 * - 1 (TUNING) → start 过渡后进入 overload（调谐启动中）
 * - 2 (ACTIVE) → running（稳定干扰维持中）
 */
public class AdventureSuppressorBlockEntity extends BlockEntity implements GeoBlockEntity {

    public static final int MODE_IDLE = 0;
    public static final int MODE_TUNING = 1;
    public static final int MODE_ACTIVE = 2;

    private final AnimatableInstanceCache cache =
        new software.bernie.geckolib.core.animatable.instance.InstancedAnimatableInstanceCache(this);

    private int mode = MODE_IDLE;
    private int tuningTicksRemaining = 0;
    private int tuningTotalTicks = 100;
    private final Set<String> selectedBuffIds = new LinkedHashSet<>();
    private boolean blockSpread = false;

    private AnimTarget animTarget = null;
    private enum AnimTarget { IDLE, OVERLOAD, RUNNING }

    public AdventureSuppressorBlockEntity(BlockPos pos, BlockState state) {
        super(CivilAdventureMod.SUPPRESSOR_BLOCK_ENTITY.get(), pos, state);
    }

    public int getRadiusBlocks() {
        int base = AdventureConfig.SUPPRESS_RADIUS.get() * 16;
        double scale = (level != null)
                ? AdventureConfig.getDimensionSuppressorRadiusScale(level.dimension().location())
                : 1.0;
        return Math.max(16, (int) Math.round(base * scale));
    }

    private static int scaleCost(int baseCount, double scale) {
        if (baseCount <= 0) return 0;
        return Math.max(1, (int) Math.ceil(baseCount * scale));
    }

    public int getMode() { return mode; }
    public boolean isActive() { return mode == MODE_ACTIVE; }
    public boolean isTuning() { return mode == MODE_TUNING; }
    public boolean isZoneFullySuppressed() { return mode == MODE_ACTIVE; }
    public boolean isBlockSpread() { return blockSpread; }
    public Set<String> getSelectedBuffIds() { return Collections.unmodifiableSet(selectedBuffIds); }

    public void serverTick() {
        if (!(level instanceof ServerLevel serverLevel)) return;

        if (mode == MODE_IDLE) {
            return;
        }

        if (mode == MODE_TUNING) {
            if (--tuningTicksRemaining <= 0) {
                tuningTicksRemaining = 0;
                mode = MODE_ACTIVE;
                syncJammerRegistry(serverLevel);
                setBlockEnabled(serverLevel, true);
                syncToClients(serverLevel);
                emitInterferenceEvents(serverLevel);
            }
            return;
        }

        // MODE_ACTIVE：按配置周期确保干扰场持续在线
        int syncPeriod = Math.max(10, AdventureConfig.SUPPRESS_INTERVAL.get());
        if (serverLevel.getGameTime() % syncPeriod == 0) {
            syncJammerRegistry(serverLevel);
        }
    }

    /**
     * 玩家在界面中确认配置：校验并一次性扣除对应消耗品，进入调谐启动过程。
     */
    public void applyPlayerConfiguration(ServerPlayer player, List<String> newSelectedBuffs, boolean newBlockSpread, boolean activate) {
        if (!(level instanceof ServerLevel serverLevel)) return;

        if (!activate) {
            shutdownJammer();
            player.displayClientMessage(Component.literal("§e[压制核心] 已停止干扰场运行"), true);
            return;
        }

        Set<String> validBuffIds = collectNearbyBuffIds(serverLevel);
        Set<String> cleaned = new LinkedHashSet<>();
        if (newSelectedBuffs != null) {
            for (String s : newSelectedBuffs) {
                if (s != null && !s.isBlank()) {
                    String trimmed = s.trim();
                    if (validBuffIds.contains(trimmed)) {
                        cleaned.add(trimmed);
                    }
                }
            }
        }

        if (cleaned.isEmpty() && !newBlockSpread) {
            player.displayClientMessage(Component.literal("§c[压制核心] 请至少勾选 1 项附近探测到的有效城镇增益或开启封锁蔓延"), true);
            return;
        }

        Item defaultItem = resolveItem(AdventureConfig.SUPPRESSOR_COST_ITEM.get());
        if (defaultItem == null) {
            player.displayClientMessage(Component.literal("§c[压制核心] 配置文件中的默认消耗品 ID 无效，已中止启动"), true);
            return;
        }

        // 计算按效果结算的消耗品清单
        Map<Item, Integer> costMap = computeCostItems(serverLevel, cleaned, newBlockSpread);
        if (!player.getAbilities().instabuild) {
            for (Map.Entry<Item, Integer> e : costMap.entrySet()) {
                int need = e.getValue();
                if (need <= 0) continue;
                int have = countItemInInventory(player, e.getKey());
                if (have < need) {
                    String itemName = e.getKey().getDescription().getString();
                    player.displayClientMessage(Component.literal(
                            "§c[压制核心] 消耗品不足：需要 " + itemName + " x" + need + "（当前持有 " + have + "）"), true);
                    return;
                }
            }
            // 扣除消耗品
            for (Map.Entry<Item, Integer> e : costMap.entrySet()) {
                consumeItemFromInventory(player, e.getKey(), e.getValue());
            }
        }

        selectedBuffIds.clear();
        selectedBuffIds.addAll(cleaned);
        this.blockSpread = newBlockSpread;
        this.tuningTotalTicks = Math.max(20, AdventureConfig.SUPPRESSOR_TUNING_TICKS.get());
        this.tuningTicksRemaining = this.tuningTotalTicks;
        this.mode = MODE_TUNING;
        syncJammerRegistry(serverLevel); // 调谐期间先解除旧激活条目，待调谐完毕后生效

        setBlockEnabled(serverLevel, true);
        syncToClients(serverLevel);

        player.displayClientMessage(Component.literal(
                String.format("§b[压制核心] 正在调谐干扰频段（%.1f 秒后锁定 %d 项增益%s）",
                        tuningTotalTicks / 20.0, selectedBuffIds.size(), blockSpread ? " + 封锁蔓延" : "")), true);
    }

    public void shutdownJammer() {
        this.mode = MODE_IDLE;
        this.tuningTicksRemaining = 0;
        if (level instanceof ServerLevel serverLevel) {
            SuppressorRegistry.unregister(serverLevel, worldPosition);
            setBlockEnabled(serverLevel, false);
            syncToClients(serverLevel);
        }
    }

    public void releaseSuppression() {
        this.mode = MODE_IDLE;
        this.tuningTicksRemaining = 0;
        if (level instanceof ServerLevel serverLevel) {
            SuppressorRegistry.unregister(serverLevel, worldPosition);
        }
    }

    private Set<String> collectNearbyBuffIds(ServerLevel serverLevel) {
        Set<String> ids = new HashSet<>();
        for (HostileTownRecord town : HostileTownStorage.get(serverLevel).getTownsNear(worldPosition, getRadiusBlocks())) {
            FactionDefinition fac = FactionRegistry.getById(town.factionId());
            if (fac == null) continue;
            TownDirectionDef dir = fac.getTownDirection(town.directionId());
            if (dir == null) continue;
            for (TownBuffEntry b : dir.getBuffsForTier(town.tier())) {
                ids.add(b.id());
            }
        }
        return ids;
    }

    private void syncJammerRegistry(ServerLevel serverLevel) {
        if (mode == MODE_ACTIVE) {
            SuppressorRegistry.register(serverLevel, worldPosition, getRadiusBlocks(), selectedBuffIds, blockSpread);
        } else {
            SuppressorRegistry.unregister(serverLevel, worldPosition);
        }
    }

    private void emitInterferenceEvents(ServerLevel serverLevel) {
        List<HostileTownRecord> nearby = HostileTownStorage.get(serverLevel).getTownsNear(worldPosition, getRadiusBlocks());
        for (HostileTownRecord town : nearby) {
            TownEventManager.trigger(serverLevel, town, "suppressor_active", "suppressor_pos", worldPosition, selectedBuffIds.size() + (blockSpread ? 1 : 0));
        }
    }

    /**
     * 扫描周边敌对城镇与激活增幅，向玩家发送打开战术 UI 数据包。
     */
    public void openScreenFor(ServerPlayer player) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        int radius = getRadiusBlocks();
        double costScale = AdventureConfig.getDimensionSuppressorCostScale(serverLevel.dimension().location());
        String defaultCostItem = AdventureConfig.SUPPRESSOR_COST_ITEM.get();
        int defaultBuffCost = AdventureConfig.SUPPRESSOR_BUFF_COST.get();
        int spreadCost = scaleCost(AdventureConfig.SUPPRESSOR_SPREAD_COST.get(), costScale);

        List<HostileTownRecord> nearby = HostileTownStorage.get(serverLevel).getTownsNear(worldPosition, radius);
        List<SuppressorOpenScreenPayload.DetectedTownInfo> townInfos = new ArrayList<>();

        for (HostileTownRecord town : nearby) {
            FactionDefinition fac = FactionRegistry.getById(town.factionId());
            String facName = fac != null ? fac.getDisplayName() : town.factionId().getPath();
            int color = fac != null ? fac.colorRgb() : 0xE53935;
            TownDirectionDef dir = fac != null ? fac.getTownDirection(town.directionId()) : null;
            String dirName = dir != null ? dir.displayName() : (town.directionId().isEmpty() ? "未特化" : town.directionId());
            int dist = (int) Math.round(Math.sqrt(town.epicenter().distSqr(worldPosition)));

            List<SuppressorOpenScreenPayload.DetectedBuffInfo> buffInfos = new ArrayList<>();
            if (dir != null) {
                for (TownBuffEntry entry : dir.getBuffsForTier(town.tier())) {
                    String cItem = (entry.costItem() != null && !entry.costItem().isEmpty()) ? entry.costItem() : defaultCostItem;
                    int rawCount = entry.costCount() > 0 ? entry.costCount() : defaultBuffCost;
                    int cCount = scaleCost(rawCount, costScale);
                    buffInfos.add(new SuppressorOpenScreenPayload.DetectedBuffInfo(
                            entry.id(), entry.displayName(), entry.minTier(), cItem, cCount
                    ));
                }
            }

            townInfos.add(new SuppressorOpenScreenPayload.DetectedTownInfo(
                    town.name(), facName, color, town.tier(), dirName,
                    town.anchors().size(), town.anchorlessManaged(), dist, buffInfos
            ));
        }

        int prog = (mode == MODE_TUNING) ? Math.max(0, tuningTotalTicks - tuningTicksRemaining) : (mode == MODE_ACTIVE ? tuningTotalTicks : 0);
        SuppressorOpenScreenPayload pkt = new SuppressorOpenScreenPayload(
                worldPosition, mode, prog, tuningTotalTicks, radius, blockSpread,
                defaultCostItem, spreadCost, new ArrayList<>(selectedBuffIds), townInfos
        );
        CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), pkt);
    }

    /**
     * 潜行右键快捷实时战术播报。
     */
    public void sendQuickReport(ServerPlayer player) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        List<HostileTownRecord> nearby = HostileTownStorage.get(serverLevel).getTownsNear(worldPosition, getRadiusBlocks());
        String stateStr = switch (mode) {
            case MODE_TUNING -> "§e调谐启动中 (" + (tuningTicksRemaining / 20) + "s)";
            case MODE_ACTIVE -> "§a稳定干扰中 (镇压 " + selectedBuffIds.size() + " 项" + (blockSpread ? " + 封锁蔓延" : "") + ")";
            default -> "§7待机";
        };
        player.sendSystemMessage(Component.literal("§b[压制核心侦测播报] §f状态: " + stateStr + " §7| 半径: " + getRadiusBlocks() + "m"));
        if (nearby.isEmpty()) {
            player.sendSystemMessage(Component.literal("§7  - 扫描半径内未侦测到活跃敌对城镇。"));
            return;
        }
        for (HostileTownRecord town : nearby) {
            int dist = (int) Math.round(Math.sqrt(town.epicenter().distSqr(worldPosition)));
            String anchorText = town.anchorlessManaged() ? "API托管" : ("剩余锚点 " + town.anchors().size());
            player.sendSystemMessage(Component.literal(String.format(
                    "§c  - %s §7[Tier %d | 方向: %s | %s | 距离 %dm]",
                    town.name(), town.tier(), town.directionId().isEmpty() ? "默认" : town.directionId(), anchorText, dist
            )));
        }
    }

    private Map<Item, Integer> computeCostItems(ServerLevel serverLevel, Set<String> chosenBuffIds, boolean spread) {
        Map<Item, Integer> costs = new LinkedHashMap<>();
        double costScale = AdventureConfig.getDimensionSuppressorCostScale(serverLevel.dimension().location());
        Item defaultItem = resolveItem(AdventureConfig.SUPPRESSOR_COST_ITEM.get());
        int defaultBuffCost = AdventureConfig.SUPPRESSOR_BUFF_COST.get();
        int spreadCost = scaleCost(AdventureConfig.SUPPRESSOR_SPREAD_COST.get(), costScale);

        // 从周边城镇收集 buff 自定义消耗映射
        Map<String, TownBuffEntry> buffLookup = new HashMap<>();
        for (HostileTownRecord town : HostileTownStorage.get(serverLevel).getTownsNear(worldPosition, getRadiusBlocks())) {
            FactionDefinition fac = FactionRegistry.getById(town.factionId());
            if (fac == null) continue;
            TownDirectionDef dir = fac.getTownDirection(town.directionId());
            if (dir == null) continue;
            for (TownBuffEntry b : dir.getBuffsForTier(town.tier())) {
                buffLookup.putIfAbsent(b.id(), b);
            }
        }

        for (String id : chosenBuffIds) {
            TownBuffEntry entry = buffLookup.get(id);
            Item item = (entry != null && entry.costItem() != null && !entry.costItem().isEmpty())
                    ? resolveItem(entry.costItem()) : defaultItem;
            int rawCnt = (entry != null && entry.costCount() > 0) ? entry.costCount() : defaultBuffCost;
            int cnt = scaleCost(rawCnt, costScale);
            if (item != null && cnt > 0) {
                costs.merge(item, cnt, Integer::sum);
            }
        }
        if (spread && defaultItem != null && spreadCost > 0) {
            costs.merge(defaultItem, spreadCost, Integer::sum);
        }
        return costs;
    }

    private static Item resolveItem(String itemId) {
        if (itemId == null || itemId.isBlank()) return null;
        ResourceLocation loc = ResourceLocation.tryParse(itemId.trim());
        if (loc == null || !BuiltInRegistries.ITEM.containsKey(loc)) return null;
        return BuiltInRegistries.ITEM.get(loc);
    }

    private static int countItemInInventory(ServerPlayer player, Item item) {
        int total = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(item)) total += st.getCount();
        }
        return total;
    }

    private static void consumeItemFromInventory(ServerPlayer player, Item item, int count) {
        int remaining = count;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(item)) {
                int take = Math.min(remaining, st.getCount());
                st.shrink(take);
                remaining -= take;
            }
        }
    }

    private void setBlockEnabled(ServerLevel serverLevel, boolean enabled) {
        BlockState state = serverLevel.getBlockState(worldPosition);
        if (state.getBlock() instanceof AdventureSuppressorBlock
                && state.hasProperty(AdventureSuppressorBlock.ENABLED)
                && state.getValue(AdventureSuppressorBlock.ENABLED) != enabled) {
            serverLevel.setBlockAndUpdate(worldPosition, state.setValue(AdventureSuppressorBlock.ENABLED, enabled));
        }
    }

    private void syncToClients(ServerLevel serverLevel) {
        setChanged();
        serverLevel.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        PacketDistributor.TRACKING_CHUNK
                .with(() -> serverLevel.getChunkAt(worldPosition))
                .send(net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this));
    }

    // ── GeckoLib 动画 ──────────────────────────────────

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "controller", 6, this::animPredicate));
    }

    private PlayState animPredicate(AnimationState<AdventureSuppressorBlockEntity> state) {
        AnimationController<AdventureSuppressorBlockEntity> controller = state.getController();
        AnimTarget target = switch (mode) {
            case MODE_TUNING -> AnimTarget.OVERLOAD;
            case MODE_ACTIVE -> AnimTarget.RUNNING;
            default -> AnimTarget.IDLE;
        };

        if (target == animTarget) {
            if (controller.getAnimationState() != AnimationController.State.STOPPED) return PlayState.CONTINUE;
            controller.setAnimation(loopAnimation(target));
            return PlayState.CONTINUE;
        }

        AnimTarget from = animTarget;
        animTarget = target;

        if (from == null) {
            controller.setAnimation(loopAnimation(target));
        } else if (from == AnimTarget.IDLE) {
            controller.setAnimation(RawAnimation.begin().thenPlay("start").thenLoop(animationName(target)));
        } else if (target == AnimTarget.IDLE) {
            controller.setAnimation(RawAnimation.begin().thenPlay("close").thenLoop("idle"));
        } else {
            controller.setAnimation(loopAnimation(target));
        }
        return PlayState.CONTINUE;
    }

    private static RawAnimation loopAnimation(AnimTarget target) {
        return RawAnimation.begin().thenLoop(animationName(target));
    }

    private static String animationName(AnimTarget target) {
        return target == AnimTarget.IDLE ? "idle"
            : (target == AnimTarget.RUNNING ? "running" : "overload");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("Mode", mode);
        tag.putInt("TuningRemaining", tuningTicksRemaining);
        tag.putInt("TuningTotal", tuningTotalTicks);
        tag.putBoolean("BlockSpread", blockSpread);
        ListTag list = new ListTag();
        for (String id : selectedBuffIds) {
            list.add(StringTag.valueOf(id));
        }
        tag.put("SelectedBuffs", list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        mode = tag.getInt("Mode");
        tuningTicksRemaining = Math.max(0, tag.getInt("TuningRemaining"));
        tuningTotalTicks = Math.max(20, tag.contains("TuningTotal") ? tag.getInt("TuningTotal") : 100);
        blockSpread = tag.getBoolean("BlockSpread");
        selectedBuffIds.clear();
        if (tag.contains("SelectedBuffs", Tag.TAG_LIST)) {
            ListTag list = tag.getList("SelectedBuffs", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                selectedBuffIds.add(list.getString(i));
            }
        }
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = super.getUpdateTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel && mode == MODE_ACTIVE) {
            syncJammerRegistry(serverLevel);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel serverLevel) {
            SuppressorRegistry.unregister(serverLevel, worldPosition);
        }
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level instanceof ServerLevel serverLevel) {
            SuppressorRegistry.unregister(serverLevel, worldPosition);
        }
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket pkt) {
        if (pkt.getTag() != null) {
            load(pkt.getTag());
        }
    }
}
