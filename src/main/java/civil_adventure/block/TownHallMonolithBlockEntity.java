package civil_adventure.block;

import civil_adventure.CivilAdventureMod;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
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
 * 城镇核心控制中心，直通 Civillis 的 12 阶升级数据与 Buff 池，
 * 并与 FederationStorage、CustomTerritoryStorage 实时同步。
 */
public class TownHallMonolithBlockEntity extends BlockEntity implements MenuProvider {

    private UUID townId;
    private String townName = "新开拓据点";
    private UUID ownerUuid;
    private String ownerName = "开拓者";
    private int townLevel = 1;
    private UUID federationId;
    private final List<String> activeBuffs = new ArrayList<>();

    private boolean initializedInStorage = false;

    public TownHallMonolithBlockEntity(BlockPos pos, BlockState state) {
        super(CivilAdventureMod.TOWN_HALL_BLOCK_ENTITY.get(), pos, state);
        this.townId = UUID.randomUUID();
    }

    public void initializeTown(ServerPlayer creator) {
        this.ownerUuid = creator.getUUID();
        this.ownerName = creator.getName().getString();
        this.townName = creator.getName().getString() + " 的据点";
        this.townLevel = 1;
        this.activeBuffs.clear();
        syncWithStorage();
    }

    public void serverTick() {
        if (this.level == null || this.level.isClientSide()) return;
        if (!initializedInStorage) {
            syncWithStorage();
            initializedInStorage = true;
        }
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
            existing.setActiveBuffs(activeBuffs);
            fedStorage.registerOrUpdateTown(existing);
        } else {
            existing.setName(townName);
            existing.setLevel(townLevel);
            existing.setPos(worldPosition);
            existing.setActiveBuffs(activeBuffs);
            this.federationId = existing.getFederationId();
            fedStorage.setDirty();
        }

        // 同步至 CustomTerritoryStorage 注册文明派系据点 (civil:civilization)
        int horizRadius = TownCenterLevelTable.horizRadius(townLevel);
        float baseScore = (float) (TownCenterLevelTable.rawValue(townLevel) * 1000.0);
        CustomTerritoryRecord rec = new CustomTerritoryRecord(
                townId,
                townName,
                new ResourceLocation("civil", "civilization"),
                worldPosition,
                horizRadius,
                baseScore
        );
        CustomTerritoryStorage.get(sLevel).addTerritory(rec);
        setChanged();
    }

    /**
     * 升级城镇阶位并选取新解锁的 Buff
     */
    public boolean upgradeTown(ServerPlayer player, String chosenBuffOfferId) {
        if (townLevel >= TownCenterLevelTable.maxLevel()) return false;
        int nextLevel = townLevel + 1;
        int cost = TownCenterLevelTable.upgradeCost(townLevel);

        if (cost > 0) {
            // 检查玩家背包中是否有足够的绿宝石块
            int emeraldBlockCount = 0;
            for (ItemStack stack : player.getInventory().items) {
                if (stack.is(Items.EMERALD_BLOCK)) {
                    emeraldBlockCount += stack.getCount();
                }
            }
            if (emeraldBlockCount < cost) return false;

            // 扣除绿宝石块
            int remainingCost = cost;
            for (ItemStack stack : player.getInventory().items) {
                if (stack.is(Items.EMERALD_BLOCK)) {
                    int toShrink = Math.min(remainingCost, stack.getCount());
                    stack.shrink(toShrink);
                    remainingCost -= toShrink;
                    if (remainingCost <= 0) break;
                }
            }
        }

        this.townLevel = nextLevel;
        if (chosenBuffOfferId != null && !chosenBuffOfferId.isEmpty()) {
            if (!activeBuffs.contains(chosenBuffOfferId)) {
                activeBuffs.add(chosenBuffOfferId);
            }
        }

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

    // ── Getters & Setters ─────────────────────────────────────────────────────

    public UUID getTownId() { return townId; }
    public String getTownName() { return townName; }
    public int getTownLevel() { return townLevel; }
    public UUID getOwnerUuid() { return ownerUuid; }
    public String getOwnerName() { return ownerName; }
    public UUID getFederationId() { return federationId; }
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
