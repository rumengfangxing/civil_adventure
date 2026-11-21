package civil_adventure.entity;

import civil_adventure.CivilAdventureMod;
import civil_adventure.federation.FederationRecord;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
import civil_adventure.menu.TravelerMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.*;

/**
 * 远方旅客实体：
 * 漫步于市镇周边的特殊人形行商（8 职业 + GeckoLib 4 骨骼动画），拥有三大弹性需求条（财富、食物、特需）与浮动汇率，
 * 在其逗留期间满足其需求将为联邦注入声望，全部喂满达成【大满贯】仪式！
 * 安保高压线：在境内遇害死亡将重扣城镇声望。
 */
public class TravelerEntity extends PathfinderMob implements MenuProvider, GeoEntity {

    private static final EntityDataAccessor<Integer> WEALTH_QUOTA = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CURRENT_WEALTH = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FOOD_QUOTA = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CURRENT_FOOD = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SPECIAL_QUOTA = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CURRENT_SPECIAL = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> REMAINING_TICKS = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> TITLE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<ItemStack> SPECIAL_ITEM = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Boolean> COMPLETED_TRIPLE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> PROFESSION_ID = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> IS_TRADING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SHOWING_LEDGER_IDLE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public record ActiveTrade(ItemStack result, int cost, int stock) {
        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.put("Result", result.save(new CompoundTag()));
            tag.putInt("Cost", cost);
            tag.putInt("Stock", stock);
            return tag;
        }

        public static ActiveTrade load(CompoundTag tag) {
            ItemStack res = ItemStack.of(tag.getCompound("Result"));
            int cost = tag.getInt("Cost");
            int stock = tag.getInt("Stock");
            return new ActiveTrade(res, cost, stock);
        }
    }

    private UUID townId;
    private String professionId = "merchant";
    private final List<ActiveTrade> activeTrades = new ArrayList<>();
    private int sharedPoints = 0;
    private final Set<UUID> tradingPlayerIds = new LinkedHashSet<>();

    // 活人感待机小动作 & 靠近挥手状态 (仅服务端调度)
    private int greetCooldown = 0;
    private int idleFidgetCooldown = 140;
    private int ledgerIdleTicks = 0;
    private int lastFidgetIdx = -1;

    public TravelerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.28D)
                .add(Attributes.FOLLOW_RANGE, 32.0D);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new PanicGoal(this, 1.25D));
        this.goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Monster.class, 8.0F, 1.0D, 1.25D));
        this.goalSelector.addGoal(3, new MoveTowardsRestrictionGoal(this, 0.6D) {
            @Override
            public boolean canUse() {
                return !TravelerEntity.this.isTrading() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !TravelerEntity.this.isTrading() && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(4, new WaterAvoidingRandomStrollGoal(this, 0.5D) {
            @Override
            public boolean canUse() {
                return !TravelerEntity.this.isTrading() && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return !TravelerEntity.this.isTrading() && super.canContinueToUse();
            }
        });
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(WEALTH_QUOTA, 60);
        this.entityData.define(CURRENT_WEALTH, 10);
        this.entityData.define(FOOD_QUOTA, 50);
        this.entityData.define(CURRENT_FOOD, 8);
        this.entityData.define(SPECIAL_QUOTA, 30);
        this.entityData.define(CURRENT_SPECIAL, 5);
        this.entityData.define(REMAINING_TICKS, 24000);
        this.entityData.define(TITLE, "行商");
        this.entityData.define(SPECIAL_ITEM, ItemStack.EMPTY);
        this.entityData.define(COMPLETED_TRIPLE, false);
        this.entityData.define(PROFESSION_ID, "merchant");
        this.entityData.define(IS_TRADING, false);
        this.entityData.define(SHOWING_LEDGER_IDLE, false);
    }

    /**
     * 绑定城镇并随机初始化职业与需求条
     */
    public void initTown(TownHallRecord town) {
        this.townId = town.getId();
        this.restrictTo(town.getPos(), 24);

        TravelerProfession prof = TravelerProfession.getRandom(this.random);
        this.professionId = prof.id;
        this.entityData.set(PROFESSION_ID, prof.id);

        String randName = prof.randomNames.get(this.random.nextInt(prof.randomNames.size()));
        this.setCustomName(Component.literal(prof.title + " · " + randName));
        this.setCustomNameVisible(true);
        this.entityData.set(TITLE, prof.title);

        // 随机设定配额 (40 ~ 80)
        int wQuota = 40 + this.random.nextInt(41);
        int fQuota = 35 + this.random.nextInt(36);
        int sQuota = 20 + this.random.nextInt(26);

        this.entityData.set(WEALTH_QUOTA, wQuota);
        this.entityData.set(CURRENT_WEALTH, (int) (wQuota * (0.10 + this.random.nextDouble() * 0.25)));

        this.entityData.set(FOOD_QUOTA, fQuota);
        this.entityData.set(CURRENT_FOOD, (int) (fQuota * (0.10 + this.random.nextDouble() * 0.25)));

        this.entityData.set(SPECIAL_QUOTA, sQuota);
        this.entityData.set(CURRENT_SPECIAL, (int) (sQuota * (0.10 + this.random.nextDouble() * 0.20)));

        this.entityData.set(SPECIAL_ITEM, prof.defaultSpecialItem.copy());
        this.entityData.set(REMAINING_TICKS, 24000); // 逗留 1 个游戏日 (20分钟)

        this.activeTrades.clear();
        for (TravelerProfession.TradeOffer offer : prof.defaultTrades) {
            this.activeTrades.add(new ActiveTrade(offer.result().copy(), offer.costPoints(), offer.initialStock()));
        }
    }

    // ── 弹性供需汇率核心模型 ──────────────────────────────────────────────────

    /**
     * 根据满足度计算弹性兑换倍率：
     * 0% ~ 20%: 3.0x (300% 极度饥渴)
     * 20% ~ 50%: 2.0x (200% 匮乏求购)
     * 50% ~ 75%: 1.25x (125% 适量缺口)
     * 75% ~ 100%: 1.0x (100% 正常平价)
     * 100% ~ 150%: 0.8x (80% 轻度压价)
     * 150% ~ 200%: 0.5x (50% 严重饱和)
     * > 200%: 0.0x (拒收)
     */
    public static double getMultiplier(int current, int quota) {
        if (quota <= 0) return 1.0;
        double ratio = (double) current / quota;
        if (ratio <= 0.20) return 3.0;
        if (ratio <= 0.50) return 2.0;
        if (ratio <= 0.75) return 1.25;
        if (ratio <= 1.00) return 1.0;
        if (ratio <= 1.50) return 0.8;
        // 【修复 UI-02】严格小于 2.00，与 getMarketTerm (ratio >= 2.0 -> "拒收") 及 UI (cur >= quota * 2 -> "已满") 保持 100% 一致
        if (ratio < 2.00) return 0.5;
        return 0.0;
    }

    public static String getMultiplierBadge(double multiplier) {
        if (multiplier >= 3.0) return "§c300% (极度紧缺)";
        if (multiplier >= 2.0) return "§6200% (匮乏求购)";
        if (multiplier >= 1.25) return "§e125% (适量缺口)";
        if (multiplier >= 1.0) return "§a100% (正常平价)";
        if (multiplier >= 0.8) return "§780% (轻度压价)";
        if (multiplier >= 0.5) return "§850% (严重饱和)";
        return "§4拒收 (仓库爆满)";
    }

    public static String getShortMultiplierBadge(double multiplier) {
        if (multiplier >= 3.0) return "§c300%";
        if (multiplier >= 2.0) return "§6200%";
        if (multiplier >= 1.25) return "§e125%";
        if (multiplier >= 1.0) return "§a100%";
        if (multiplier >= 0.8) return "§780%";
        if (multiplier >= 0.5) return "§850%";
        return "§4拒收";
    }

    public static String getMarketTerm(int current, int quota) {
        if (quota <= 0) return "平稳";
        double ratio = (double) current / quota;
        if (ratio >= 2.0) return "拒收";
        double multiplier = getMultiplier(current, quota);
        if (multiplier <= 0.0) return "拒收";
        if (multiplier >= 2.5) return "紧缺";
        if (multiplier >= 1.5) return "紧俏";
        if (multiplier >= 1.0) return "平稳";
        return "过剩";
    }

    public static int getMarketTermColor(int current, int quota) {
        if (quota <= 0) return 0xFFCCCCCC;
        double ratio = (double) current / quota;
        if (ratio >= 2.0) return 0xFFFF5555;
        double multiplier = getMultiplier(current, quota);
        if (multiplier <= 0.0) return 0xFFFF5555;
        if (multiplier >= 2.5) return 0xFF55FF55;
        if (multiplier >= 1.5) return 0xFF90EE90;
        if (multiplier >= 1.0) return 0xFFCCCCCC;
        return 0xFFFFAA00;
    }

    public String getProfessionId() {
        return TravelerProfession.normalizeId(this.entityData.get(PROFESSION_ID));
    }

    public void addTradingPlayer(Player player) {
        if (player != null) {
            this.tradingPlayerIds.add(player.getUUID());
            if (!this.level().isClientSide()) {
                this.entityData.set(IS_TRADING, true);
            }
        }
    }

    public void removeTradingPlayer(Player player) {
        if (player != null) {
            this.tradingPlayerIds.remove(player.getUUID());
            if (!this.level().isClientSide()) {
                this.entityData.set(IS_TRADING, !this.tradingPlayerIds.isEmpty());
            }
        }
    }

    public boolean isTrading() {
        if (this.level().isClientSide()) {
            return this.entityData.get(IS_TRADING);
        }
        return !this.tradingPlayerIds.isEmpty();
    }

    public boolean isShowingLedger() {
        return this.isTrading() || this.entityData.get(SHOWING_LEDGER_IDLE);
    }

    // ── 城镇共享积分管理与消费 ────────────────────────────────────────────────

    public int getSharedPoints() {
        return sharedPoints;
    }

    public void setSharedPoints(int points) {
        this.sharedPoints = Math.max(0, points);
    }

    public void addSharedPoints(int delta) {
        this.sharedPoints = Math.max(0, this.sharedPoints + delta);
    }

    public boolean spendSharedPoints(int cost) {
        if (this.sharedPoints >= cost) {
            this.sharedPoints -= cost;
            return true;
        }
        return false;
    }

    public int getPlayerPoints(UUID playerUuid) {
        return getSharedPoints();
    }

    public void addPlayerPoints(UUID playerUuid, int delta) {
        addSharedPoints(delta);
    }

    public boolean spendPlayerPoints(UUID playerUuid, int cost) {
        return spendSharedPoints(cost);
    }

    // ── 城镇与子城镇成员特许准入校验 ──────────────────────────────────────────

    public static boolean canPlayerInteractWithTraveler(TravelerEntity traveler, Player player) {
        if (player == null) return false;
        if (player.hasPermissions(2)) {
            return true; // 管理员与调试权限豁免
        }

        UUID townId = traveler.getTownId();
        if (townId == null) {
            if (player.level() instanceof ServerLevel sLevel) {
                FederationStorage storage = FederationStorage.get(sLevel);
                TownHallRecord nearest = null;
                double nearestDistSq = Double.MAX_VALUE;
                for (TownHallRecord t : storage.getAllTowns()) {
                    if (t.getDimension().equals(sLevel.dimension())) {
                        double d = t.getPos().distSqr(traveler.blockPosition());
                        if (d < nearestDistSq && d <= 64.0 * 64.0) {
                            nearestDistSq = d;
                            nearest = t;
                        }
                    }
                }
                if (nearest != null) {
                    traveler.initTown(nearest);
                    townId = nearest.getId();
                }
            }
        }

        if (townId == null) {
            return true; // 纯野外独立游商，不限制交互
        }

        if (!(player.level() instanceof ServerLevel sLevel)) {
            return true;
        }

        FederationStorage storage = FederationStorage.get(sLevel);
        TownHallRecord town = storage.getTown(townId);
        if (town == null) {
            return true;
        }

        UUID pUuid = player.getUUID();

        // 1. 本城镇主成员校验 (领主/镇长 或 登记成员)
        if (town.isMember(pUuid)) {
            return true;
        }

        // 2. 本城镇安家居民校验 (床位/重生点位于领地范围内)
        if (player instanceof ServerPlayer sPlayer && isPlayerResidentInTown(storage, town, sPlayer)) {
            return true;
        }

        // 3. 联邦网络及下辖子城镇成员校验
        if (town.getFederationId() != null) {
            FederationRecord fed = storage.getFederation(town.getFederationId());
            if (fed != null) {
                if (fed.getLeaderUuid() != null && fed.getLeaderUuid().equals(pUuid)) {
                    return true;
                }
                for (UUID subTownId : fed.getMemberTownIds()) {
                    TownHallRecord subTown = storage.getTown(subTownId);
                    if (subTown != null) {
                        if (subTown.isMember(pUuid)) {
                            return true;
                        }
                        if (player instanceof ServerPlayer sPlayer && isPlayerResidentInTown(storage, subTown, sPlayer)) {
                            return true;
                        }
                    }
                }
            }
        }

        return false;
    }

    private static boolean isPlayerResidentInTown(FederationStorage storage, TownHallRecord town, ServerPlayer player) {
        BlockPos respawnPos = player.getRespawnPosition();
        ResourceKey<Level> respawnDim = player.getRespawnDimension();
        if (respawnPos != null && respawnDim != null && respawnDim.equals(town.getDimension())) {
            int radiusChunks = 6;
            if (town.getFederationId() != null) {
                FederationRecord fed = storage.getFederation(town.getFederationId());
                if (fed != null) {
                    radiusChunks = Math.max(6, fed.calculateInfluenceRadiusChunks(storage));
                }
            }
            double radiusBlocks = radiusChunks * 16.0;
            return town.getPos().distSqr(respawnPos) <= radiusBlocks * radiusBlocks;
        }
        return false;
    }

    // ── 交互与菜单 ────────────────────────────────────────────────────────────

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND && !this.level().isClientSide() && player instanceof ServerPlayer sPlayer) {
            if (!canPlayerInteractWithTraveler(this, sPlayer)) {
                String townName = "本聚落";
                FederationStorage storage = FederationStorage.get(sPlayer.serverLevel());
                if (this.townId != null) {
                    TownHallRecord town = storage.getTown(this.townId);
                    if (town != null) {
                        townName = "【" + town.getName() + "】";
                    }
                }
                sPlayer.sendSystemMessage(Component.literal("§c[商队行商] 抱歉，本商队受 " + townName + " 市政与联邦特许专营保护，仅限本聚落及所属联邦子城镇的成员进行贸易！"));
                sPlayer.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1.0F, 1.0F);
                this.triggerAnim("action_controller", "reject");
                return InteractionResult.CONSUME;
            }

            this.addTradingPlayer(sPlayer);
            NetworkHooks.openScreen(sPlayer, this, buf -> buf.writeInt(this.getId()));
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }

    @Override
    public Component getDisplayName() {
        return this.getCustomName() != null ? this.getCustomName() : Component.literal("远方旅客");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInv, Player player) {
        return new TravelerMenu(containerId, playerInv, this);
    }

    // ── 生命周期与安保高压线 ──────────────────────────────────────────────────

    @Override
    public void tick() {
        super.tick();

        if (!this.level().isClientSide()) {
            if (!this.tradingPlayerIds.isEmpty()) {
                Player focusTarget = null;
                Iterator<UUID> it = this.tradingPlayerIds.iterator();
                while (it.hasNext()) {
                    Player p = this.level().getPlayerByUUID(it.next());
                    if (p == null || !p.isAlive() || this.distanceToSqr(p) > 64.0
                            || !(p.containerMenu instanceof TravelerMenu tm && tm.getTraveler() == this)) {
                        it.remove();
                    } else if (focusTarget == null) {
                        focusTarget = p;
                    }
                }
                if (focusTarget != null) {
                    this.getNavigation().stop();
                    this.getLookControl().setLookAt(focusTarget, 30.0F, 30.0F);
                }
            }
            boolean nowTrading = !this.tradingPlayerIds.isEmpty();
            if (this.entityData.get(IS_TRADING) != nowTrading) {
                this.entityData.set(IS_TRADING, nowTrading);
            }

            // ── 活人感待机小动作 & 玩家靠近挥手迎客 ──────────────────────────
            if (this.greetCooldown > 0) {
                this.greetCooldown--;
            }

            boolean isPanicking = this.isPanickingNow();
            boolean isStationary = !nowTrading && !isPanicking && this.getDeltaMovement().horizontalDistanceSqr() < 0.002;

            if (this.ledgerIdleTicks > 0) {
                this.ledgerIdleTicks--;
                if (this.ledgerIdleTicks <= 0 || !isStationary) {
                    this.ledgerIdleTicks = 0;
                    if (this.entityData.get(SHOWING_LEDGER_IDLE)) {
                        this.entityData.set(SHOWING_LEDGER_IDLE, false);
                    }
                }
            } else if (this.entityData.get(SHOWING_LEDGER_IDLE)) {
                this.entityData.set(SHOWING_LEDGER_IDLE, false);
            }

            if (isStationary) {
                // 1. 每 10 tick 检测 5 格内玩家，触发挥手招揽
                if (this.greetCooldown <= 0 && this.tickCount % 10 == 0) {
                    Player nearestPlayer = null;
                    double bestDist = 25.0D; // 5.0^2
                    for (Player p : this.level().players()) {
                        if (p.isAlive() && !p.isSpectator() && !p.isCrouching()) {
                            double d = this.distanceToSqr(p);
                            if (d <= bestDist) {
                                bestDist = d;
                                nearestPlayer = p;
                            }
                        }
                    }
                    if (nearestPlayer != null) {
                        this.getLookControl().setLookAt(nearestPlayer, 30.0F, 30.0F);
                        this.triggerAnim("idle_fidget_controller", "greet_wave");
                        this.greetCooldown = 400; // 20 秒冷却
                        this.idleFidgetCooldown = Math.max(this.idleFidgetCooldown, 80);
                    }
                }

                // 2. 随机待机小动作
                if (this.idleFidgetCooldown > 0) {
                    this.idleFidgetCooldown--;
                } else {
                    String[] fidgets = {
                            "idle_adjust_pack",
                            "idle_check_ledger",
                            "idle_look_around",
                            "idle_stretch",
                            "idle_tip_hat"
                    };
                    int idx = this.random.nextInt(fidgets.length);
                    if (idx == this.lastFidgetIdx) {
                        idx = (idx + 1 + this.random.nextInt(fidgets.length - 1)) % fidgets.length;
                    }
                    this.lastFidgetIdx = idx;
                    this.triggerAnim("idle_fidget_controller", fidgets[idx]);
                    if (idx == 1) { // idle_check_ledger
                        this.ledgerIdleTicks = 52; // ~2.6s
                        this.entityData.set(SHOWING_LEDGER_IDLE, true);
                    }
                    this.idleFidgetCooldown = 120 + this.random.nextInt(140); // 6~13 秒
                }
            }

            int rem = this.entityData.get(REMAINING_TICKS);
            if (rem > 0) {
                this.entityData.set(REMAINING_TICKS, rem - 1);
            } else {
                // 逗留时间到期，和平告别离去
                if (this.level() instanceof ServerLevel sLevel) {
                    sLevel.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1.0, this.getZ(), 20, 0.5, 0.5, 0.5, 0.1);
                    sLevel.playSound(null, this.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 1.0F, 1.0F);
                }
                this.discard();
            }
        }
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);

        if (!this.level().isClientSide() && this.level() instanceof ServerLevel sLevel) {
            // 旅客在境内不幸遇害：暴扣 100 声望！
            if (townId != null) {
                FederationStorage storage = FederationStorage.get(sLevel);
                TownHallRecord town = storage.getTown(townId);
                if (town != null) {
                    town.addReputation(-100);
                    storage.setDirty();
                }
            }

            // 全服广播警报与丧钟
            String nameStr = this.getDisplayName().getString();
            sLevel.getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("§c【安保严重失职】来自远方的旅客 【" + nameStr + "】 在城镇境内不幸遇害！城镇声望暴跌 -100！"),
                    false
            );
            sLevel.playSound(null, this.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2.0F, 0.6F);
        }
    }

    // ── Getters & Setters ─────────────────────────────────────────────────────

    public int getWealthQuota() { return this.entityData.get(WEALTH_QUOTA); }
    public int getCurrentWealth() { return this.entityData.get(CURRENT_WEALTH); }
    public void addCurrentWealth(int delta) { this.entityData.set(CURRENT_WEALTH, getCurrentWealth() + delta); }

    public int getFoodQuota() { return this.entityData.get(FOOD_QUOTA); }
    public int getCurrentFood() { return this.entityData.get(CURRENT_FOOD); }
    public void addCurrentFood(int delta) { this.entityData.set(CURRENT_FOOD, getCurrentFood() + delta); }

    public int getSpecialQuota() { return this.entityData.get(SPECIAL_QUOTA); }
    public int getCurrentSpecial() { return this.entityData.get(CURRENT_SPECIAL); }
    public void addCurrentSpecial(int delta) { this.entityData.set(CURRENT_SPECIAL, getCurrentSpecial() + delta); }

    public int getRemainingTicks() { return this.entityData.get(REMAINING_TICKS); }
    public String getProfessionTitle() { return this.entityData.get(TITLE); }
    public ItemStack getSpecialItem() { return this.entityData.get(SPECIAL_ITEM); }
    public boolean isCompletedTriple() { return this.entityData.get(COMPLETED_TRIPLE); }
    public void setCompletedTriple(boolean completed) { this.entityData.set(COMPLETED_TRIPLE, completed); }

    public UUID getTownId() { return townId; }
    public List<ActiveTrade> getActiveTrades() { return activeTrades; }

    // ── NBT 序列化 ───────────────────────────────────────────────────────────

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (townId != null) tag.putUUID("TownId", townId);
        tag.putString("ProfessionId", professionId);
        tag.putInt("WealthQuota", getWealthQuota());
        tag.putInt("CurrentWealth", getCurrentWealth());
        tag.putInt("FoodQuota", getFoodQuota());
        tag.putInt("CurrentFood", getCurrentFood());
        tag.putInt("SpecialQuota", getSpecialQuota());
        tag.putInt("CurrentSpecial", getCurrentSpecial());
        tag.putInt("RemainingTicks", getRemainingTicks());
        tag.putString("Title", getProfessionTitle());
        tag.put("SpecialItem", getSpecialItem().save(new CompoundTag()));
        tag.putBoolean("CompletedTriple", isCompletedTriple());

        ListTag tradeList = new ListTag();
        for (ActiveTrade trade : activeTrades) {
            tradeList.add(trade.save());
        }
        tag.put("Trades", tradeList);

        tag.putInt("SharedPoints", this.sharedPoints);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("TownId")) this.townId = tag.getUUID("TownId");
        if (tag.contains("ProfessionId")) {
            this.professionId = TravelerProfession.normalizeId(tag.getString("ProfessionId"));
            this.entityData.set(PROFESSION_ID, this.professionId);
        }
        if (tag.contains("WealthQuota")) this.entityData.set(WEALTH_QUOTA, tag.getInt("WealthQuota"));
        if (tag.contains("CurrentWealth")) this.entityData.set(CURRENT_WEALTH, tag.getInt("CurrentWealth"));
        if (tag.contains("FoodQuota")) this.entityData.set(FOOD_QUOTA, tag.getInt("FoodQuota"));
        if (tag.contains("CurrentFood")) this.entityData.set(CURRENT_FOOD, tag.getInt("CurrentFood"));
        if (tag.contains("SpecialQuota")) this.entityData.set(SPECIAL_QUOTA, tag.getInt("SpecialQuota"));
        if (tag.contains("CurrentSpecial")) this.entityData.set(CURRENT_SPECIAL, tag.getInt("CurrentSpecial"));
        if (tag.contains("RemainingTicks")) this.entityData.set(REMAINING_TICKS, tag.getInt("RemainingTicks"));
        if (tag.contains("Title")) this.entityData.set(TITLE, tag.getString("Title"));
        if (tag.contains("SpecialItem")) this.entityData.set(SPECIAL_ITEM, ItemStack.of(tag.getCompound("SpecialItem")));
        if (tag.contains("CompletedTriple")) this.entityData.set(COMPLETED_TRIPLE, tag.getBoolean("CompletedTriple"));

        this.activeTrades.clear();
        if (tag.contains("Trades", Tag.TAG_LIST)) {
            ListTag list = tag.getList("Trades", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                this.activeTrades.add(ActiveTrade.load(list.getCompound(i)));
            }
        }

        if (tag.contains("SharedPoints")) {
            this.sharedPoints = tag.getInt("SharedPoints");
        } else if (tag.contains("PlayerPoints", Tag.TAG_LIST)) {
            ListTag list = tag.getList("PlayerPoints", Tag.TAG_COMPOUND);
            int sum = 0;
            for (int i = 0; i < list.size(); i++) {
                sum += list.getCompound(i).getInt("Points");
            }
            this.sharedPoints = sum;
        }
    }

    // ── GeckoLib 4 动画状态机与一次性动作触发 ────────────────────────────────

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("idle");
    private static final RawAnimation ANIM_WALK = RawAnimation.begin().thenLoop("walk");
    private static final RawAnimation ANIM_TRADING = RawAnimation.begin().thenLoop("trading");
    private static final RawAnimation ANIM_PANIC = RawAnimation.begin().thenLoop("panic");
    private static final RawAnimation ANIM_TRADE_SUCCESS = RawAnimation.begin().thenPlay("trade_success");
    private static final RawAnimation ANIM_GRAND_SLAM = RawAnimation.begin().thenPlay("grand_slam");
    private static final RawAnimation ANIM_REJECT = RawAnimation.begin().thenPlay("reject");

    private static final RawAnimation ANIM_IDLE_ADJUST_PACK = RawAnimation.begin().thenPlay("idle_adjust_pack");
    private static final RawAnimation ANIM_IDLE_CHECK_LEDGER = RawAnimation.begin().thenPlay("idle_check_ledger");
    private static final RawAnimation ANIM_IDLE_LOOK_AROUND = RawAnimation.begin().thenPlay("idle_look_around");
    private static final RawAnimation ANIM_IDLE_STRETCH = RawAnimation.begin().thenPlay("idle_stretch");
    private static final RawAnimation ANIM_IDLE_TIP_HAT = RawAnimation.begin().thenPlay("idle_tip_hat");
    private static final RawAnimation ANIM_GREET_WAVE = RawAnimation.begin().thenPlay("greet_wave");

    private boolean isPanickingNow() {
        return this.hurtTime > 0
                || (this.getLastHurtByMob() != null
                    && (this.tickCount - this.getLastHurtByMobTimestamp()) < 100);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // 1. 基础循环控制器（最低优先级）
        controllers.add(new AnimationController<>(this, "main_controller", 3, state -> {
            if (this.isPanickingNow()) {
                return state.setAndContinue(ANIM_PANIC);
            }
            if (this.isTrading()) {
                return state.setAndContinue(ANIM_TRADING);
            }
            // 原版漫步速度(0.5D)下 walkAnimation.speed() 常低于 GeckoLib 默认 0.15F 阈值，导致滑步
            boolean isWalking = state.isMoving()
                    || this.walkAnimation.speed() > 0.015F
                    || this.getDeltaMovement().horizontalDistanceSqr() > 0.0002;
            if (isWalking) {
                return state.setAndContinue(ANIM_WALK);
            }
            return state.setAndContinue(ANIM_IDLE);
        }));

        // 2. 活人感待机小动作 & 招手控制器（中优先级，移动/交易/受惊时强制重置并打断）
        controllers.add(new AnimationController<>(this, "idle_fidget_controller", 5, state -> {
            boolean isWalking = state.isMoving()
                    || this.walkAnimation.speed() > 0.015F
                    || this.getDeltaMovement().horizontalDistanceSqr() > 0.0002;
            if (isWalking || this.isTrading() || this.isPanickingNow()) {
                state.getController().forceAnimationReset();
                return PlayState.STOP;
            }
            return PlayState.CONTINUE;
        })
                .triggerableAnim("idle_adjust_pack", ANIM_IDLE_ADJUST_PACK)
                .triggerableAnim("idle_check_ledger", ANIM_IDLE_CHECK_LEDGER)
                .triggerableAnim("idle_look_around", ANIM_IDLE_LOOK_AROUND)
                .triggerableAnim("idle_stretch", ANIM_IDLE_STRETCH)
                .triggerableAnim("idle_tip_hat", ANIM_IDLE_TIP_HAT)
                .triggerableAnim("greet_wave", ANIM_GREET_WAVE));

        // 3. 核心交互动作控制器（最高优先级，确保不被待机小动作覆盖）
        controllers.add(new AnimationController<>(this, "action_controller", 0, state -> PlayState.STOP)
                .triggerableAnim("trade_success", ANIM_TRADE_SUCCESS)
                .triggerableAnim("grand_slam", ANIM_GRAND_SLAM)
                .triggerableAnim("reject", ANIM_REJECT));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.geoCache;
    }
}
