package civil_adventure.menu;

import civil_adventure.CivilAdventureMod;
import civil_adventure.block.TownHallMonolithBlockEntity;
import civil_adventure.federation.FederationRecord;
import civil_adventure.federation.FederationStorage;
import civil_adventure.federation.TownHallRecord;
import civil_adventure.network.TownHallActionPayload;
import civil_adventure.network.TownHallSyncPayload;
import civil_adventure.siege.CustomTerritoryRecord;
import civil_adventure.siege.CustomTerritoryStorage;
import civil.towncenter.TownCenterLevelTable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.PacketDistributor;

import java.util.*;

/**
 * 市政方碑与联邦总署容器菜单：
 * 支持本地城镇管理，以及远程“跳转接管到子城镇”的跨城治理调度。
 */
public class TownHallMenu extends AbstractContainerMenu {

    private final BlockPos monolithPos;
    private final UUID localTownId;
    private UUID viewingTownId;

    // 客户端渲染用缓存状态
    private TownHallSyncPayload clientState;

    // 客户端构造器
    public TownHallMenu(int containerId, Inventory playerInv, FriendlyByteBuf extraData) {
        this(containerId, playerInv, extraData.readBlockPos(), extraData.readUUID());
    }

    // 服务端构造器
    public TownHallMenu(int containerId, Inventory playerInv, BlockPos monolithPos, UUID localTownId) {
        super(CivilAdventureMod.TOWN_HALL_MENU.get(), containerId);
        this.monolithPos = monolithPos;
        this.localTownId = localTownId;
        this.viewingTownId = localTownId;

        // 若在服务端，在菜单初始化完毕后立即下发完整数据包
        if (playerInv.player instanceof ServerPlayer sPlayer) {
            sPlayer.getServer().execute(this::sendSyncToClient);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(monolithPos.getX() + 0.5, monolithPos.getY() + 0.5, monolithPos.getZ() + 0.5) <= 64.0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    public BlockPos getMonolithPos() {
        return monolithPos;
    }

    public UUID getLocalTownId() {
        return localTownId;
    }

    public UUID getViewingTownId() {
        return viewingTownId;
    }

    public TownHallSyncPayload getClientState() {
        return clientState;
    }

    public void setClientState(TownHallSyncPayload state) {
        this.clientState = state;
        if (state != null) {
            this.viewingTownId = state.viewingTownId;
        }
    }

    // ── 服务端同步 ────────────────────────────────────────────────────────────

    public void sendSyncToClient() {
        // 查找玩家
        for (net.minecraft.server.level.ServerPlayer p : net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayers()) {
            if (p.containerMenu == this) {
                ServerLevel sLevel = p.serverLevel();
                FederationStorage fedStorage = FederationStorage.get(sLevel);

                TownHallRecord viewingTown = fedStorage.getTown(viewingTownId);
                if (viewingTown == null) {
                    viewingTown = fedStorage.getTown(localTownId);
                    this.viewingTownId = localTownId;
                }
                if (viewingTown == null) return;

                boolean inFed = viewingTown.getFederationId() != null;
                UUID fedId = viewingTown.getFederationId();
                String fedName = "";
                String leaderName = "";
                boolean isLeader = false;
                List<TownHallSyncPayload.SubTownEntry> subTowns = new ArrayList<>();

                if (inFed) {
                    FederationRecord fed = fedStorage.getFederation(fedId);
                    if (fed != null) {
                        fedName = fed.getName();
                        leaderName = fed.getLeaderName();
                        isLeader = p.getUUID().equals(fed.getLeaderUuid());

                        for (UUID subId : fed.getMemberTownIds()) {
                            TownHallRecord st = fedStorage.getTown(subId);
                            if (st != null) {
                                subTowns.add(new TownHallSyncPayload.SubTownEntry(
                                        st.getId(),
                                        st.getName(),
                                        st.getLevel(),
                                        st.getPos(),
                                        st.getActiveBuffs().size(),
                                        st.getId().equals(viewingTownId)
                                ));
                            }
                        }
                    }
                }

                boolean isRemote = !localTownId.equals(viewingTownId);

                TownHallSyncPayload payload = new TownHallSyncPayload(
                        viewingTown.getId(),
                        viewingTown.getName(),
                        viewingTown.getLevel(),
                        viewingTown.getOwnerName(),
                        viewingTown.getPos(),
                        isRemote,
                        viewingTown.getActiveBuffs(),
                        inFed,
                        fedId,
                        fedName,
                        leaderName,
                        isLeader,
                        subTowns
                );

                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), payload);
                break;
            }
        }
    }

    // ── 服务端指令交互响应 ────────────────────────────────────────────────────

    public void handleAction(ServerPlayer player, TownHallActionPayload pkt) {
        ServerLevel sLevel = player.serverLevel();
        FederationStorage fedStorage = FederationStorage.get(sLevel);

        switch (pkt.action) {
            case UPGRADE -> {
                UUID targetId = pkt.targetTownId;
                TownHallRecord town = fedStorage.getTown(targetId);
                if (town == null) break;

                int curLevel = town.getLevel();
                if (curLevel >= TownCenterLevelTable.maxLevel()) break;
                int cost = TownCenterLevelTable.upgradeCost(curLevel);

                // 扣除绿宝石块
                if (cost > 0) {
                    int available = 0;
                    for (ItemStack st : player.getInventory().items) {
                        if (st.is(Items.EMERALD_BLOCK)) available += st.getCount();
                    }
                    if (available < cost) break;

                    int rem = cost;
                    for (ItemStack st : player.getInventory().items) {
                        if (st.is(Items.EMERALD_BLOCK)) {
                            int shrink = Math.min(rem, st.getCount());
                            st.shrink(shrink);
                            rem -= shrink;
                            if (rem <= 0) break;
                        }
                    }
                }

                town.setLevel(curLevel + 1);
                if (pkt.stringArg != null && !pkt.stringArg.isBlank()) {
                    town.addActiveBuff(pkt.stringArg.trim());
                }
                fedStorage.setDirty();

                // 同步 CustomTerritoryRecord
                int r = TownCenterLevelTable.horizRadius(town.getLevel());
                float score = (float) (TownCenterLevelTable.rawValue(town.getLevel()) * 1000.0);
                CustomTerritoryStorage.get(sLevel).addTerritory(new CustomTerritoryRecord(
                        town.getId(),
                        town.getName(),
                        new ResourceLocation("civil", "civilization"),
                        town.getPos(),
                        r,
                        score
                ));

                // 若是本地当前方块，也刷新其 BlockEntity
                if (localTownId.equals(targetId)) {
                    BlockEntity be = sLevel.getBlockEntity(monolithPos);
                    if (be instanceof TownHallMonolithBlockEntity monolith) {
                        monolith.syncWithStorage();
                    }
                }
                sendSyncToClient();
            }
            case RENAME -> {
                TownHallRecord town = fedStorage.getTown(pkt.targetTownId);
                if (town != null && pkt.stringArg != null && !pkt.stringArg.isBlank()) {
                    String oldName = town.getName();
                    town.setName(pkt.stringArg.trim());
                    fedStorage.setDirty();
                    CustomTerritoryStorage.get(sLevel).removeTerritoryByName(oldName);
                    CustomTerritoryStorage.get(sLevel).addTerritory(new CustomTerritoryRecord(
                            town.getId(),
                            town.getName(),
                            new ResourceLocation("civil", "civilization"),
                            town.getPos(),
                            TownCenterLevelTable.horizRadius(town.getLevel()),
                            (float) (TownCenterLevelTable.rawValue(town.getLevel()) * 1000.0)
                    ));
                    if (localTownId.equals(pkt.targetTownId)) {
                        BlockEntity be = sLevel.getBlockEntity(monolithPos);
                        if (be instanceof TownHallMonolithBlockEntity monolith) {
                            monolith.renameTown(pkt.stringArg.trim());
                        }
                    }
                    sendSyncToClient();
                }
            }
            case CREATE_FEDERATION -> {
                if (pkt.stringArg != null && !pkt.stringArg.isBlank()) {
                    fedStorage.createFederation(pkt.stringArg.trim(), player.getUUID(), player.getName().getString(), localTownId);
                    sendSyncToClient();
                }
            }
            case JOIN_FEDERATION -> {
                if (pkt.uuidArg != null) {
                    fedStorage.joinFederation(pkt.uuidArg, localTownId);
                    sendSyncToClient();
                }
            }
            case LEAVE_FEDERATION -> {
                fedStorage.leaveFederation(localTownId);
                this.viewingTownId = localTownId;
                sendSyncToClient();
            }
            case SWITCH_VIEW -> {
                // 跳转接管到目标子城镇
                TownHallRecord target = fedStorage.getTown(pkt.targetTownId);
                if (target != null) {
                    this.viewingTownId = target.getId();
                    sendSyncToClient();
                }
            }
        }
    }
}
