package civil_adventure.menu;

import civil_adventure.CivilAdventureMod;
import civil_adventure.entity.TravelerEntity;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
import civil_adventure.network.TravelerSyncPayload;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * 远方旅客弹性供需贸易菜单：
 * 双窗双页签分流架构（供货 / 商店），支持托盘顺序模拟预估、阶梯衰减结算、防穿透与批量兑换。
 */
public class TravelerMenu extends AbstractContainerMenu {

    public enum Tab {
        SUPPLY,
        SHOP
    }

    private final TravelerEntity traveler;
    private final Container inputContainer = new SimpleContainer(5);
    private Tab currentTab = Tab.SUPPLY;

    // 客户端渲染用缓存状态
    private int clientPoints = 0;
    private final List<TravelerSyncPayload.SyncedTrade> clientTrades = new ArrayList<>();
    private boolean clientCompletedTriple = false;

    // 客户端构造器
    public TravelerMenu(int containerId, Inventory playerInv, FriendlyByteBuf extraData) {
        this(containerId, playerInv, (TravelerEntity) playerInv.player.level().getEntity(extraData.readInt()));
    }

    // 服务端构造器
    public TravelerMenu(int containerId, Inventory playerInv, TravelerEntity traveler) {
        super(CivilAdventureMod.TRAVELER_MENU.get(), containerId);
        this.traveler = traveler;

        if (traveler != null && !playerInv.player.level().isClientSide()) {
            traveler.addTradingPlayer(playerInv.player);
        }

        // Slots 0~4: 物资提交托盘 (5个横向槽位，仅在供货页签激活)
        for (int i = 0; i < 5; ++i) {
            this.addSlot(new Slot(this.inputContainer, i, 94 + i * 20, 116) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return true;
                }

                @Override
                public boolean isActive() {
                    return TravelerMenu.this.currentTab == Tab.SUPPLY;
                }
            });
        }

        // 玩家主背包槽位 (5~31)，位于下方独立面板
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 9; ++c) {
                this.addSlot(new Slot(playerInv, c + r * 9 + 9, 30 + c * 18, 160 + r * 18));
            }
        }

        // 玩家快捷栏槽位 (32~40)
        for (int c = 0; c < 9; ++c) {
            this.addSlot(new Slot(playerInv, c, 30 + c * 18, 218));
        }

        // 初始化下发一次完整同步包
        if (playerInv.player instanceof ServerPlayer sPlayer) {
            sPlayer.getServer().execute(this::sendSyncToClient);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (traveler == null || !traveler.isAlive() || player.distanceToSqr(traveler) > 64.0) {
            return false;
        }
        if (!player.level().isClientSide()) {
            return TravelerEntity.canPlayerInteractWithTraveler(traveler, player);
        }
        return true;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (traveler != null) {
            traveler.removeTradingPlayer(player);
        }
        this.clearContainer(player, this.inputContainer);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack itemstack = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack slotStack = slot.getItem();
            itemstack = slotStack.copy();

            if (index < 5) {
                // 从提交托盘移入背包或快捷栏 (槽位 5~40)
                if (!this.moveItemStackTo(slotStack, 5, 41, true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                // 从背包/快捷栏优先移入提交托盘（仅在当前为供货页签时允许，防商店页隐形穿透）
                if (this.currentTab != Tab.SUPPLY || !this.moveItemStackTo(slotStack, 0, 5, false)) {
                    // 托盘隐藏或已满时，在背包与快捷栏之间互转
                    if (index < 32) {
                        if (!this.moveItemStackTo(slotStack, 32, 41, false)) {
                            return ItemStack.EMPTY;
                        }
                    } else {
                        if (!this.moveItemStackTo(slotStack, 5, 32, false)) {
                            return ItemStack.EMPTY;
                        }
                    }
                }
            }

            if (slotStack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }
        return itemstack;
    }

    public TravelerEntity getTraveler() {
        return traveler;
    }

    public Container getInputContainer() {
        return inputContainer;
    }

    public Tab getCurrentTab() {
        return currentTab;
    }

    public void setTab(Tab tab) {
        this.currentTab = tab;
    }

    public int getClientPoints() {
        return clientPoints;
    }

    public List<TravelerSyncPayload.SyncedTrade> getClientTrades() {
        return clientTrades;
    }

    public boolean isClientCompletedTriple() {
        return clientCompletedTriple;
    }

    public void updateClientState(TravelerSyncPayload pkt) {
        this.clientPoints = pkt.playerPoints;
        this.clientTrades.clear();
        this.clientTrades.addAll(pkt.trades);
        this.clientCompletedTriple = pkt.completedTriple;
    }

    public void broadcastSyncToViewers() {
        if (traveler == null) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        List<TravelerSyncPayload.SyncedTrade> syncedTrades = new ArrayList<>();
        for (TravelerEntity.ActiveTrade tr : traveler.getActiveTrades()) {
            syncedTrades.add(new TravelerSyncPayload.SyncedTrade(tr.result().copy(), tr.cost(), tr.stock()));
        }

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.containerMenu instanceof TravelerMenu menu && menu.getTraveler() == this.traveler) {
                int pts = traveler.getSharedPoints();
                TravelerSyncPayload payload = new TravelerSyncPayload(
                        traveler.getId(), pts, syncedTrades, traveler.isCompletedTriple()
                );
                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), payload);
            }
        }
    }

    public void sendSyncToClient() {
        broadcastSyncToViewers();
    }

    // ── 供货顺序模拟预估纯计算模型（客户端与服务端绝对一致） ────────────────

    public record SimulationResult(
            int totalPoints,
            int basePoints,
            int deltaWealth,
            int deltaFood,
            int deltaSpecial,
            int totalConsumed,
            int[] slotConsumed,
            boolean[] slotValid,
            boolean[] slotDepreciated,
            boolean[] slotRejected
    ) {
        public boolean hasAnyValid() {
            for (boolean v : slotValid) if (v) return true;
            return false;
        }
    }

    public static SimulationResult simulateSupply(Container tray, TravelerEntity traveler, Player player) {
        int[] slotConsumed = new int[5];
        boolean[] slotValid = new boolean[5];
        boolean[] slotDepreciated = new boolean[5];
        boolean[] slotRejected = new boolean[5];

        if (traveler == null) {
            return new SimulationResult(0, 0, 0, 0, 0, 0, slotConsumed, slotValid, slotDepreciated, slotRejected);
        }

        ItemStack specialReq = traveler.getSpecialItem();
        int simWealth = traveler.getCurrentWealth();
        int simFood = traveler.getCurrentFood();
        int simSpecial = traveler.getCurrentSpecial();
        int wealthQuota = traveler.getWealthQuota();
        int foodQuota = traveler.getFoodQuota();
        int specialQuota = traveler.getSpecialQuota();

        int totalPoints = 0;
        int basePoints = 0;
        int deltaWealth = 0;
        int deltaFood = 0;
        int deltaSpecial = 0;
        int totalConsumed = 0;

        for (int slotIdx = 0; slotIdx < 5; slotIdx++) {
            ItemStack stack = tray.getItem(slotIdx);
            if (stack.isEmpty()) continue;

            boolean isSpecial = !specialReq.isEmpty() && ItemStack.isSameItemSameTags(stack, specialReq);
            boolean isFood = stack.isEdible();
            int wealthUnit = getWealthUnitValue(stack);

            if (!isSpecial && !isFood && wealthUnit <= 0) {
                slotValid[slotIdx] = false;
                slotRejected[slotIdx] = true;
                continue;
            }

            slotValid[slotIdx] = true;
            int count = stack.getCount();
            int consumedInSlot = 0;

            for (int i = 0; i < count; i++) {
                if (isSpecial) {
                    double mul = TravelerEntity.getMultiplier(simSpecial, specialQuota);
                    if (mul <= 0.0) break;
                    totalPoints += (int) Math.round(35 * mul);
                    basePoints += 35;
                    simSpecial += 6;
                    deltaSpecial += 6;
                    consumedInSlot++;
                    if (mul < 1.0) slotDepreciated[slotIdx] = true;
                } else if (isFood) {
                    double mul = TravelerEntity.getMultiplier(simFood, foodQuota);
                    if (mul <= 0.0) break;
                    FoodProperties food = stack.getItem().getFoodProperties(stack, player);
                    double nut = food != null ? food.getNutrition() : 4;
                    double sat = food != null ? food.getSaturationModifier() : 0.6;
                    double baseVal = nut * 1.0 + sat * 1.5;
                    totalPoints += (int) Math.round(baseVal * mul);
                    basePoints += (int) Math.round(baseVal);
                    simFood += (int) Math.round(nut);
                    deltaFood += (int) Math.round(nut);
                    consumedInSlot++;
                    if (mul < 1.0) slotDepreciated[slotIdx] = true;
                } else {
                    double mul = TravelerEntity.getMultiplier(simWealth, wealthQuota);
                    if (mul <= 0.0) break;
                    totalPoints += (int) Math.round(wealthUnit * mul);
                    basePoints += wealthUnit;
                    simWealth += wealthUnit;
                    deltaWealth += wealthUnit;
                    consumedInSlot++;
                    if (mul < 1.0) slotDepreciated[slotIdx] = true;
                }
            }

            slotConsumed[slotIdx] = consumedInSlot;
            totalConsumed += consumedInSlot;

            if (consumedInSlot == 0 || consumedInSlot < count) {
                slotRejected[slotIdx] = true;
            }
        }

        return new SimulationResult(
                totalPoints, basePoints, deltaWealth, deltaFood, deltaSpecial,
                totalConsumed, slotConsumed, slotValid, slotDepreciated, slotRejected
        );
    }

    // ── 物资提交与积分核算 ────────────────────────────────────────────────────

    public void handleSubmit(ServerPlayer player) {
        if (!stillValid(player)) return;
        if (traveler == null) return;

        SimulationResult result = simulateSupply(inputContainer, traveler, player);

        if (!result.hasAnyValid()) {
            player.sendSystemMessage(Component.literal("§c[旅客] 抱歉，托盘中没有我当前需求的物资（贵金属财富、食品或特需清单）。"));
            return;
        }

        if (result.totalConsumed() == 0) {
            player.sendSystemMessage(Component.literal("§c[旅客] 托盘中的货品需求均已严重饱和（>200%），已停止收购！"));
            return;
        }

        // 仅扣除实际消耗的数量，未收购的余量保留在提交槽中
        for (int i = 0; i < 5; i++) {
            int consumed = result.slotConsumed()[i];
            if (consumed > 0) {
                ItemStack stack = inputContainer.getItem(i);
                if (consumed >= stack.getCount()) {
                    inputContainer.setItem(i, ItemStack.EMPTY);
                } else {
                    stack.shrink(consumed);
                    inputContainer.setItem(i, stack);
                }
            }
        }

        traveler.addCurrentWealth(result.deltaWealth());
        traveler.addCurrentFood(result.deltaFood());
        traveler.addCurrentSpecial(result.deltaSpecial());
        traveler.addSharedPoints(result.totalPoints());

        player.sendSystemMessage(Component.literal("§a[旅客] 批量收购完成！成功收购 " + result.totalConsumed() + " 件货品，为城镇累积 §e+" + result.totalPoints() + " 共享积分§a！"));

        // 声音反馈
        player.serverLevel().playSound(null, traveler.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0F, 1.2F);

        // 为所在城镇注入联邦声望
        ServerLevel sLevel = player.serverLevel();
        FederationStorage storage = FederationStorage.get(sLevel);
        TownHallRecord town = storage.getTown(traveler.getTownId());
        if (town != null) {
            int repAdd = Math.max(1, result.totalPoints() / 10);
            town.addReputation(repAdd);
            storage.setDirty();
        }

        // ── 检查三大偏好大满贯达成 ────────────────────────────────────────────
        if (!traveler.isCompletedTriple()
                && traveler.getCurrentWealth() >= traveler.getWealthQuota()
                && traveler.getCurrentFood() >= traveler.getFoodQuota()
                && traveler.getCurrentSpecial() >= traveler.getSpecialQuota()) {

            traveler.setCompletedTriple(true);

            // 盛大礼花与欢呼仪式
            sLevel.sendParticles(ParticleTypes.FIREWORK, traveler.getX(), traveler.getY() + 1.5, traveler.getZ(), 40, 0.8, 0.8, 0.8, 0.15);
            sLevel.playSound(null, traveler.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 2.0F, 1.0F);

            // 城镇暴涨 100 声望
            if (town != null) {
                town.addReputation(100);
                storage.setDirty();
            }

            // 赠予专属纪念道具
            ItemStack token = new ItemStack(CivilAdventureMod.TRAVELER_TOKEN.get());
            if (!player.getInventory().add(token)) {
                player.drop(token, false);
            }

            // 全服广播
            String tName = traveler.getDisplayName().getString();
            sLevel.getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("§6【★ 盛大贸易大满贯 ★】玩家 " + player.getName().getString() + " 满足了旅客 【" + tName + "】 的全部供需偏好！城镇声望暴涨 +100，并获得欢呼信物！"),
                    false
            );
            traveler.triggerAnim("action_controller", "grand_slam");
        } else {
            traveler.triggerAnim("action_controller", "trade_success");
        }

        broadcastSyncToViewers();
    }

    // ── 货品兑换（支持单件兑换与 Shift 批量买满） ──────────────────────────

    public void handleBuy(ServerPlayer player, int tradeIndex, boolean buyAll) {
        if (!stillValid(player)) return;
        if (traveler == null) return;
        List<TravelerEntity.ActiveTrade> trades = traveler.getActiveTrades();
        if (tradeIndex < 0 || tradeIndex >= trades.size()) return;

        TravelerEntity.ActiveTrade trade = trades.get(tradeIndex);
        if (trade.stock() <= 0) {
            player.sendSystemMessage(Component.literal("§c[旅客] 该货品已经售罄！"));
            return;
        }

        int sharedPoints = traveler.getSharedPoints();
        if (sharedPoints < trade.cost()) {
            player.sendSystemMessage(Component.literal("§c[旅客] 城镇共享积分不足！需要 " + trade.cost() + " 点积分（当前共有 " + sharedPoints + " 点）。"));
            return;
        }

        // 背包剩余空间检查
        int invCapacity = getInventorySpaceFor(player.getInventory(), trade.result());
        if (invCapacity <= 0) {
            player.sendSystemMessage(Component.literal("§c[旅客] 背包已满，无法容纳该物品！"));
            return;
        }

        int maxAffordable = sharedPoints / trade.cost();
        int toBuy = buyAll ? Math.min(trade.stock(), Math.min(maxAffordable, invCapacity)) : 1;
        if (toBuy <= 0) return;

        int totalCost = trade.cost() * toBuy;
        boolean ok = traveler.spendSharedPoints(totalCost);
        if (!ok) return;

        // 扣除库存
        trades.set(tradeIndex, new TravelerEntity.ActiveTrade(trade.result(), trade.cost(), trade.stock() - toBuy));

        // 给予玩家物品
        ItemStack resultTemplate = trade.result();
        Component itemName = resultTemplate.getHoverName();
        int remainingToGive = toBuy * resultTemplate.getCount();
        int maxStack = resultTemplate.getMaxStackSize();

        while (remainingToGive > 0) {
            int giveCount = Math.min(remainingToGive, maxStack);
            ItemStack stackToGive = resultTemplate.copy();
            stackToGive.setCount(giveCount);
            if (!player.getInventory().add(stackToGive)) {
                player.drop(stackToGive, false);
            }
            remainingToGive -= giveCount;
        }

        player.serverLevel().playSound(null, traveler.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1.0F, 1.0F);
        player.sendSystemMessage(Component.literal("§a[旅客] 交易愉快！成功兑换 ").append(itemName).append(toBuy > 1 ? " §e×" + toBuy + "§a！" : "§a！"));
        traveler.triggerAnim("action_controller", "trade_success");

        broadcastSyncToViewers();
    }

    public static int getInventorySpaceFor(Inventory inv, ItemStack target) {
        int space = 0;
        int maxStack = target.getMaxStackSize();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) {
                space += maxStack;
            } else if (ItemStack.isSameItemSameTags(stack, target)) {
                space += Math.max(0, maxStack - stack.getCount());
            }
        }
        return space / Math.max(1, target.getCount());
    }

    private static int getWealthUnitValue(ItemStack stack) {
        if (stack.is(Items.EMERALD)) return 2;
        if (stack.is(Items.EMERALD_BLOCK)) return 18;
        if (stack.is(Items.GOLD_INGOT)) return 1;
        if (stack.is(Items.GOLD_BLOCK)) return 9;
        if (stack.is(Items.DIAMOND)) return 10;
        if (stack.is(Items.DIAMOND_BLOCK)) return 90;
        if (stack.is(Items.NETHERITE_INGOT)) return 100;
        return 0;
    }
}
