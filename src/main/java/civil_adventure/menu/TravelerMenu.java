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
 * 支持物资投入自动识别核算、浮动汇率积分结算、三大偏好大满贯判定与珍品兑换。
 */
public class TravelerMenu extends AbstractContainerMenu {

    private final TravelerEntity traveler;
    private final Container inputContainer = new SimpleContainer(5);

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
            traveler.setTradingPlayer(playerInv.player);
        }

        // Slots 0~4: 物资提交托盘 (5个横向槽位)
        for (int i = 0; i < 5; ++i) {
            this.addSlot(new Slot(this.inputContainer, i, 123 + i * 18, 113) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return true;
                }
            });
        }

        // 玩家背包槽位 (5~31)，位于右侧主功能区下方
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 9; ++c) {
                this.addSlot(new Slot(playerInv, c + r * 9 + 9, 123 + c * 18, 140 + r * 18));
            }
        }

        // 玩家快捷栏槽位 (32~40)
        for (int c = 0; c < 9; ++c) {
            this.addSlot(new Slot(playerInv, c, 123 + c * 18, 198));
        }

        // 初始化下发一次完整同步包
        if (playerInv.player instanceof ServerPlayer sPlayer) {
            sPlayer.getServer().execute(this::sendSyncToClient);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return traveler != null && traveler.isAlive() && player.distanceToSqr(traveler) <= 64.0;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (traveler != null && traveler.getTradingPlayer() == player) {
            traveler.setTradingPlayer(null);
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
                // 从背包/快捷栏优先移入提交托盘 (槽位 0~4)
                if (!this.moveItemStackTo(slotStack, 0, 5, false)) {
                    // 托盘已满时，在背包与快捷栏之间互转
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

    public void sendSyncToClient() {
        if (traveler == null) return;
        for (ServerPlayer p : net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayers()) {
            if (p.containerMenu == this) {
                int pts = traveler.getPlayerPoints(p.getUUID());
                List<TravelerSyncPayload.SyncedTrade> syncedTrades = new ArrayList<>();
                for (TravelerEntity.ActiveTrade tr : traveler.getActiveTrades()) {
                    syncedTrades.add(new TravelerSyncPayload.SyncedTrade(tr.result().copy(), tr.cost(), tr.stock()));
                }
                TravelerSyncPayload payload = new TravelerSyncPayload(traveler.getId(), pts, syncedTrades, traveler.isCompletedTriple());
                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), payload);
                break;
            }
        }
    }

    // ── 物资提交与积分核算 ────────────────────────────────────────────────────

    public void handleSubmit(ServerPlayer player) {
        if (!stillValid(player)) return;
        if (traveler == null) return;

        ItemStack specialReq = traveler.getSpecialItem();
        int totalConsumed = 0;
        int totalPoints = 0;
        boolean hasAnyValidItemType = false;

        // 遍历提交托盘全部 5 个槽位进行智能匹配与结算
        for (int slotIdx = 0; slotIdx < 5; slotIdx++) {
            ItemStack stack = inputContainer.getItem(slotIdx);
            if (stack.isEmpty()) continue;

            boolean isSpecial = !specialReq.isEmpty() && ItemStack.isSameItemSameTags(stack, specialReq);
            boolean isFood = stack.isEdible();
            int wealthUnit = getWealthUnitValue(stack);

            if (!isSpecial && !isFood && wealthUnit <= 0) {
                // 不符合任何需求的物品，保留在槽位中跳过
                continue;
            }

            hasAnyValidItemType = true;
            int count = stack.getCount();
            int slotConsumed = 0;

            // 逐个结算，确保需求条跨越 20%/50%/100%/200% 阈值时倍率实时阶梯衰减，达到 200% 饱和后停止扣除
            for (int i = 0; i < count; i++) {
                if (isSpecial) {
                    double mul = TravelerEntity.getMultiplier(traveler.getCurrentSpecial(), traveler.getSpecialQuota());
                    if (mul <= 0.0) break;
                    totalPoints += (int) Math.round(35 * mul);
                    traveler.addCurrentSpecial(6);
                    slotConsumed++;
                } else if (isFood) {
                    double mul = TravelerEntity.getMultiplier(traveler.getCurrentFood(), traveler.getFoodQuota());
                    if (mul <= 0.0) break;
                    FoodProperties food = stack.getItem().getFoodProperties(stack, player);
                    double nut = food != null ? food.getNutrition() : 4;
                    double sat = food != null ? food.getSaturationModifier() : 0.6;
                    totalPoints += (int) Math.round((nut * 1.0 + sat * 1.5) * mul);
                    traveler.addCurrentFood((int) Math.round(nut));
                    slotConsumed++;
                } else {
                    double mul = TravelerEntity.getMultiplier(traveler.getCurrentWealth(), traveler.getWealthQuota());
                    if (mul <= 0.0) break;
                    totalPoints += (int) Math.round(wealthUnit * mul);
                    traveler.addCurrentWealth(wealthUnit);
                    slotConsumed++;
                }
            }

            if (slotConsumed > 0) {
                totalConsumed += slotConsumed;
                if (slotConsumed >= count) {
                    inputContainer.setItem(slotIdx, ItemStack.EMPTY);
                } else {
                    stack.shrink(slotConsumed);
                    inputContainer.setItem(slotIdx, stack);
                }
            }
        }

        if (!hasAnyValidItemType) {
            player.sendSystemMessage(Component.literal("§c[旅客] 抱歉，托盘中没有我当前需求的物资（贵金属财富、食品或特需清单）。"));
            return;
        }

        if (totalConsumed == 0) {
            player.sendSystemMessage(Component.literal("§c[旅客] 托盘中的货品需求均已严重饱和（>200%），已停止收购！"));
            return;
        }

        traveler.addPlayerPoints(player.getUUID(), totalPoints);
        player.sendSystemMessage(Component.literal("§a[旅客] 批量收购完成！成功收购 " + totalConsumed + " 件货品，获得 §e+" + totalPoints + " 积分§a！"));

        // 声音反馈
        player.serverLevel().playSound(null, traveler.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0F, 1.2F);

        // 为所在城镇注入联邦声望
        ServerLevel sLevel = player.serverLevel();
        FederationStorage storage = FederationStorage.get(sLevel);
        TownHallRecord town = storage.getTown(traveler.getTownId());
        if (town != null) {
            int repAdd = Math.max(1, totalPoints / 10);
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
        }

        sendSyncToClient();
    }

    // ── 货品兑换 ────────────────────────────────────────────────────────────

    public void handleBuy(ServerPlayer player, int tradeIndex) {
        if (!stillValid(player)) return;
        if (traveler == null) return;
        List<TravelerEntity.ActiveTrade> trades = traveler.getActiveTrades();
        if (tradeIndex < 0 || tradeIndex >= trades.size()) return;

        TravelerEntity.ActiveTrade trade = trades.get(tradeIndex);
        if (trade.stock() <= 0) {
            player.sendSystemMessage(Component.literal("§c[旅客] 该货品已经售罄！"));
            return;
        }

        boolean ok = traveler.spendPlayerPoints(player.getUUID(), trade.cost());
        if (!ok) {
            player.sendSystemMessage(Component.literal("§c[旅客] 积分不足！需要 " + trade.cost() + " 点积分。"));
            return;
        }

        // 扣除库存
        trades.set(tradeIndex, new TravelerEntity.ActiveTrade(trade.result(), trade.cost(), trade.stock() - 1));

        // 给予玩家物品（先获取物品展示组件，避免 add(res) 将其消耗为空栈而显示空气）
        ItemStack res = trade.result().copy();
        Component itemName = res.getHoverName();
        if (!player.getInventory().add(res)) {
            player.drop(res, false);
        }

        player.serverLevel().playSound(null, traveler.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1.0F, 1.0F);
        player.sendSystemMessage(Component.literal("§a[旅客] 交易愉快！成功兑换 ").append(itemName).append("§a！"));

        sendSyncToClient();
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
