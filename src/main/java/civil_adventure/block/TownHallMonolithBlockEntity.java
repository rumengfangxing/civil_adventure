package civil_adventure.block;

import civil_adventure.CivilAdventureMod;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
import civil_adventure.federation.VillageScanner;
import civil_adventure.federation.VillageScanner.LinkedTcInfo;
import civil_adventure.federation.VillageScanner.VillageReport;
import civil_adventure.menu.TownHallMenu;
import civil_adventure.siege.CustomTerritoryRecord;
import civil_adventure.siege.CustomTerritoryStorage;
import civil.towncenter.TownCenterLevelTable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/**
 * 市政方碑方块实体：
 * 聚落与联邦治理枢纽。
 * 依赖村庄基础设施，经历共存期与赎买自立；
 * 自动扫描合并周边 Civillis 讲台城镇中心，将单城 Buff 注入全联邦网络。
 */
public class TownHallMonolithBlockEntity extends BlockEntity implements MenuProvider {

    private UUID townId;
    private String townName = "新开拓据点";
    private UUID ownerUuid;
    private String ownerName = "开拓者";
    private int townLevel = 1;
    private UUID federationId;

    private boolean incorporated = false;
    private int villagers = 0;
    private int beds = 0;
    private int workstations = 0;
    private double civilScore = 0.0;
    private double baselineCivilScore = 0.0;
    private int buyoutPrice = 16;
    private int reputation = 0;
    private int linkedTcCount = 0;

    private final List<String> activeBuffs = new ArrayList<>();
    private int scanCooldown = 0;

    public TownHallMonolithBlockEntity(BlockPos pos, BlockState state) {
        super(CivilAdventureMod.TOWN_HALL_BLOCK_ENTITY.get(), pos, state);
        this.townId = UUID.randomUUID();
    }

    public void initializeTown(ServerPlayer creator) {
        this.ownerUuid = creator.getUUID();
        this.ownerName = creator.getName().getString();
        this.townName = creator.getName().getString() + " 的村落";
        this.incorporated = false;
        this.townLevel = 1;
        this.reputation = 0;
        this.baselineCivilScore = 0.0;
        this.activeBuffs.clear();
        scanVillage();
        syncWithStorage();
    }

    public void serverTick() {
        if (this.level == null || this.level.isClientSide()) return;

        // 每 40 ticks (2 秒) 周期性刷新村庄基础设施与扫描 Civillis 城镇中心
        if (++scanCooldown % 40 == 0) {
            scanVillage();
            syncWithStorage();
        }
    }

    /**
     * 扫描村庄基础设施与合并周边 Civillis 讲台城镇中心
     */
    public void scanVillage() {
        if (!(this.level instanceof ServerLevel sLevel)) return;

        VillageReport report = VillageScanner.scan(sLevel, worldPosition, 64);
        this.villagers = report.villagerCount();
        this.beds = report.bedCount();
        this.workstations = report.workstationCount();
        this.civilScore = report.civilScore();
        this.buyoutPrice = report.buyoutPrice();

        // 首次初始化村庄基线分 (若尚未收编且基线分未初始化)
        if (!this.incorporated && this.baselineCivilScore <= 0.0 && this.civilScore > 0.0) {
            this.baselineCivilScore = this.civilScore;
        }

        // 自动合并周边 Civillis 讲台城镇中心已激活的 Buff 与等级
        List<LinkedTcInfo> tcs = report.linkedTownCenters();
        this.linkedTcCount = tcs.size();

        Set<String> mergedBuffs = new LinkedHashSet<>();
        int maxLvl = 1;
        for (LinkedTcInfo tc : tcs) {
            if (tc.level() > maxLvl) maxLvl = tc.level();
            mergedBuffs.addAll(tc.activeBuffs());
        }

        this.townLevel = maxLvl;
        this.activeBuffs.clear();
        this.activeBuffs.addAll(mergedBuffs);
    }

    /**
     * 将本地方块实体数据同步到持久化存储与地缘系统
     */
    public void syncWithStorage() {
        if (!(this.level instanceof ServerLevel sLevel)) return;

        FederationStorage fedStorage = FederationStorage.get(sLevel);
        TownHallRecord existing = fedStorage.getTown(townId);
        if (existing == null) {
            existing = new TownHallRecord(townId, townName, ownerUuid, ownerName,
                    sLevel.dimension(), worldPosition, townLevel, federationId);
        }

        existing.setName(townName);
        existing.setLevel(townLevel);
        existing.setPos(worldPosition);
        existing.setIncorporated(incorporated);
        existing.setVillagers(villagers);
        existing.setBeds(beds);
        existing.setWorkstations(workstations);
        existing.setCivilScore(civilScore);
        existing.setBaselineCivilScore(baselineCivilScore);
        existing.setBuyoutPrice(buyoutPrice);
        existing.setReputation(reputation);
        existing.setLinkedTcCount(linkedTcCount);
        existing.setActiveBuffs(activeBuffs);

        this.federationId = existing.getFederationId();
        fedStorage.registerOrUpdateTown(existing);

        // 如果已收编自立，同步至 CustomTerritoryStorage 确立文明领地
        if (incorporated) {
            int horizRadius = TownCenterLevelTable.horizRadius(townLevel);
            float baseScore = (float) (TownCenterLevelTable.rawValue(townLevel) * 1000.0 + civilScore);
            CustomTerritoryRecord rec = new CustomTerritoryRecord(
                    townId,
                    townName,
                    new ResourceLocation("civil", "civilization"),
                    worldPosition,
                    horizRadius,
                    baseScore
            );
            CustomTerritoryStorage.get(sLevel).addTerritory(rec);
        }
        setChanged();
    }

    public enum AnnexFailureReason {
        NONE,
        INSUFFICIENT_VILLAGERS,
        MISSING_TOWN_CENTER,
        INSUFFICIENT_SCORE_GROWTH
    }

    /**
     * 校验文明共建自立三大前置条件：
     * A: 繁荣分增量达到目标 (civilScore >= baselineCivilScore + 15.0)
     * B: 村内已设立并合并讲台中心 (linkedTcCount >= 1)
     * C: 具备基础人口拥戴 (villagers >= 3)
     */
    public AnnexFailureReason checkCivilAnnexCondition() {
        if (this.villagers < 3) return AnnexFailureReason.INSUFFICIENT_VILLAGERS;
        if (this.linkedTcCount < 1) return AnnexFailureReason.MISSING_TOWN_CENTER;
        double target = this.baselineCivilScore + 15.0;
        if (this.civilScore < target) return AnnexFailureReason.INSUFFICIENT_SCORE_GROWTH;
        return AnnexFailureReason.NONE;
    }

    /**
     * 路径 A：文明共建收编自立
     */
    public boolean annexViaCivilBuild() {
        if (checkCivilAnnexCondition() != AnnexFailureReason.NONE) return false;
        this.incorporated = true;
        this.reputation += 100;
        syncWithStorage();
        return true;
    }

    /**
     * 路径 B：动态赎买金收编自立（消耗绿宝石）
     */
    public boolean buyoutVillage(ServerPlayer player) {
        if (buyoutPrice <= 0) return false;

        // 统计玩家背包绿宝石
        int emeraldCount = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(Items.EMERALD)) {
                emeraldCount += stack.getCount();
            }
        }
        if (emeraldCount < buyoutPrice) return false;

        // 扣除绿宝石
        int remaining = buyoutPrice;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(Items.EMERALD)) {
                int take = Math.min(remaining, stack.getCount());
                stack.shrink(take);
                remaining -= take;
                if (remaining <= 0) break;
            }
        }

        this.incorporated = true;
        this.reputation += 50;
        syncWithStorage();
        return true;
    }

    public void renameTown(String newName) {
        if (newName != null && !newName.isBlank()) {
            this.townName = newName.trim();
            syncWithStorage();
        }
    }

    public void onBlockDestroyed() {
        if (this.level instanceof ServerLevel sLevel) {
            FederationStorage.get(sLevel).removeTown(townId);
            CustomTerritoryStorage.get(sLevel).removeTerritoryByName(townName);
        }
    }

    // ── Getters ───────────────────────────────────────────────────────────────

    public UUID getTownId() { return townId; }
    public String getTownName() { return townName; }
    public int getTownLevel() { return townLevel; }
    public UUID getOwnerUuid() { return ownerUuid; }
    public String getOwnerName() { return ownerName; }
    public UUID getFederationId() { return federationId; }
    public boolean isIncorporated() { return incorporated; }
    public int getVillagers() { return villagers; }
    public int getBeds() { return beds; }
    public int getWorkstations() { return workstations; }
    public double getCivilScore() { return civilScore; }
    public double getBaselineCivilScore() { return baselineCivilScore; }
    public int getBuyoutPrice() { return buyoutPrice; }
    public int getReputation() { return reputation; }
    public int getLinkedTcCount() { return linkedTcCount; }
    public List<String> getActiveBuffs() { return activeBuffs; }

    // ── NBT 序列化 ───────────────────────────────────────────────────────────

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (townId != null) tag.putUUID("TownId", townId);
        tag.putString("TownName", townName);
        if (ownerUuid != null) tag.putUUID("OwnerUuid", ownerUuid);
        if (ownerName != null) tag.putString("OwnerName", ownerName);
        tag.putInt("Level", townLevel);
        if (federationId != null) tag.putUUID("FederationId", federationId);

        tag.putBoolean("Incorporated", incorporated);
        tag.putInt("Villagers", villagers);
        tag.putInt("Beds", beds);
        tag.putInt("Workstations", workstations);
        tag.putDouble("CivilScore", civilScore);
        tag.putDouble("BaselineCivilScore", baselineCivilScore);
        tag.putInt("BuyoutPrice", buyoutPrice);
        tag.putInt("Reputation", reputation);
        tag.putInt("LinkedTcCount", linkedTcCount);

        ListTag list = new ListTag();
        for (String b : activeBuffs) {
            list.add(StringTag.valueOf(b));
        }
        tag.put("ActiveBuffs", list);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.hasUUID("TownId")) this.townId = tag.getUUID("TownId");
        if (tag.contains("TownName")) this.townName = tag.getString("TownName");
        if (tag.hasUUID("OwnerUuid")) this.ownerUuid = tag.getUUID("OwnerUuid");
        if (tag.contains("OwnerName")) this.ownerName = tag.getString("OwnerName");
        if (tag.contains("Level")) this.townLevel = tag.getInt("Level");
        if (tag.hasUUID("FederationId")) this.federationId = tag.getUUID("FederationId");

        if (tag.contains("Incorporated")) this.incorporated = tag.getBoolean("Incorporated");
        if (tag.contains("Villagers")) this.villagers = tag.getInt("Villagers");
        if (tag.contains("Beds")) this.beds = tag.getInt("Beds");
        if (tag.contains("Workstations")) this.workstations = tag.getInt("Workstations");
        if (tag.contains("CivilScore")) this.civilScore = tag.getDouble("CivilScore");
        if (tag.contains("BaselineCivilScore")) this.baselineCivilScore = tag.getDouble("BaselineCivilScore");
        if (tag.contains("BuyoutPrice")) this.buyoutPrice = tag.getInt("BuyoutPrice");
        if (tag.contains("Reputation")) this.reputation = tag.getInt("Reputation");
        if (tag.contains("LinkedTcCount")) this.linkedTcCount = tag.getInt("LinkedTcCount");

        this.activeBuffs.clear();
        if (tag.contains("ActiveBuffs", Tag.TAG_LIST)) {
            ListTag list = tag.getList("ActiveBuffs", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                this.activeBuffs.add(list.getString(i));
            }
        }
    }

    // ── MenuProvider ──────────────────────────────────────────────────────────

    @Override
    public Component getDisplayName() {
        return Component.literal("§6【市政方碑 · " + townName + "】");
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return new TownHallMenu(containerId, playerInventory, this.worldPosition, this.townId);
    }
}
