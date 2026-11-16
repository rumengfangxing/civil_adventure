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
    private final Container inputContainer = new SimpleContainer(1);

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

        // Slot 0: 物资提交槽位 (位于右侧面板中段)
        this.addSlot(new Slot(this.inputContainer, 0, 123, 114) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return true;
            }
        });

        // 玩家背包槽位 (9~35)，位于右侧主功能区下方
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 9; ++c) {
                this.addSlot(new Slot(playerInv, c + r * 9 + 9, 123 + c * 18, 140 + r * 18));
            }
        }

        // 玩家快捷栏槽位 (0~8)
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
        this.clearContainer(player, this.inputContainer);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack itemstack = ItemStack.EMPTY;
        Slot slot = this.slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack slotStack = slot.getItem();
            itemstack = slotStack.copy();

            if (index == 0) {
                // 从提交槽移入背包
                if (!this.moveItemStackTo(slotStack, 1, 37, true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                // 从背包移入提交槽
                if (!this.moveItemStackTo(slotStack, 0, 1, false)) {
                    return ItemStack.EMPTY;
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
        ItemStack stack = inputContainer.getItem(0);
        if (stack.isEmpty() || traveler == null) return;

        int count = stack.getCount();
        ItemStack specialReq = traveler.getSpecialItem();

        boolean isSpecial = !specialReq.isEmpty() && ItemStack.isSameItemSameTags(stack, specialReq);
        boolean isFood = stack.isEdible();
        int wealthUnit = getWealthUnitValue(stack);

        int pointsAwarded = 0;

        if (isSpecial) {
            // 特需物品结算
            double mul = TravelerEntity.getMultiplier(traveler.getCurrentSpecial(), traveler.getSpecialQuota());
            if (mul <= 0.0) {
                player.sendSystemMessage(Component.literal("§c[旅客] 我的特需货品已经极其充裕，暂时不收购了。"));
                return;
            }
            int basePoints = 35;
            pointsAwarded = (int) Math.round(basePoints * mul * count);
            traveler.addCurrentSpecial(count * 6);
            player.sendSystemMessage(Component.literal("§6[旅客] 绝妙的特需宝物！以 " + TravelerEntity.getMultiplierBadge(mul) + " 结算，获得 §e+" + pointsAwarded + " 积分§6！"));
        } else if (isFood) {
            // 营养食物结算
            double mul = TravelerEntity.getMultiplier(traveler.getCurrentFood(), traveler.getFoodQuota());
            if (mul <= 0.0) {
                player.sendSystemMessage(Component.literal("§c[旅客] 粮食仓库已经严重饱和爆仓，无法容纳更多食物。"));
                return;
            }
            FoodProperties food = stack.getItem().getFoodProperties(stack, player);
            double nut = food != null ? food.getNutrition() : 4;
            double sat = food != null ? food.getSaturationModifier() : 0.6;
            double base = nut * 1.0 + sat * 1.5;
            pointsAwarded = (int) Math.round(base * mul * count);
            traveler.addCurrentFood((int) Math.round(count * nut));
            player.sendSystemMessage(Component.literal("§e[旅客] 感谢款待！丰盛食物以 " + TravelerEntity.getMultiplierBadge(mul) + " 结算，获得 §e+" + pointsAwarded + " 积分§e！"));
        } else if (wealthUnit > 0) {
            // 贵金属财富结算
            double mul = TravelerEntity.getMultiplier(traveler.getCurrentWealth(), traveler.getWealthQuota());
            if (mul <= 0.0) {
                player.sendSystemMessage(Component.literal("§c[旅客] 我的钱箱已经装满了贵金属，不再需要注入资金。"));
                return;
            }
            pointsAwarded = (int) Math.round(wealthUnit * mul * count);
            traveler.addCurrentWealth(count * wealthUnit);
            player.sendSystemMessage(Component.literal("§a[旅客] 充裕的资金流通！以 " + TravelerEntity.getMultiplierBadge(mul) + " 结算，获得 §e+" + pointsAwarded + " 积分§a！"));
        } else {
            player.sendSystemMessage(Component.literal("§c[旅客] 抱歉，我目前只收购贵金属财富、营养食品或特需清单中的物品。"));
            return;
        }

        // 消耗物品
        inputContainer.setItem(0, ItemStack.EMPTY);
        traveler.addPlayerPoints(player.getUUID(), pointsAwarded);

        // 声音反馈
        player.serverLevel().playSound(null, traveler.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0F, 1.2F);

        // 为所在城镇注入联邦声望
        ServerLevel sLevel = player.serverLevel();
        FederationStorage storage = FederationStorage.get(sLevel);
        TownHallRecord town = storage.getTown(traveler.getTownId());
        if (town != null) {
            int repAdd = Math.max(1, pointsAwarded / 10);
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

        // 给予玩家物品
        ItemStack res = trade.result().copy();
        if (!player.getInventory().add(res)) {
            player.drop(res, false);
        }

        player.serverLevel().playSound(null, traveler.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.PLAYERS, 1.0F, 1.0F);
        player.sendSystemMessage(Component.literal("§a[旅客] 交易愉快！成功兑换 " + res.getDisplayName().getString() + "！"));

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
