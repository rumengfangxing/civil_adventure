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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.PacketDistributor;

import java.util.*;

/**
 * 市政方碑与联邦总署容器菜单：
 * 支持本地聚落市政管理（村庄共存、赎买/共建自立、合并文明中心），
 * 以及远程“跳转监管到子城镇”的跨城治理调度。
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
        for (ServerPlayer p : net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer().getPlayerList().getPlayers()) {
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
                double totalCivilScore = 0.0;
                int totalReputation = 0;
                int influenceRadiusChunks = 0;
                List<TownHallSyncPayload.SubTownEntry> subTowns = new ArrayList<>();

                if (inFed) {
                    FederationRecord fed = fedStorage.getFederation(fedId);
                    if (fed != null) {
                        fedName = fed.getName();
                        leaderName = fed.getLeaderName();
                        isLeader = p.getUUID().equals(fed.getLeaderUuid());
                        totalCivilScore = fed.calculateTotalCivilScore(fedStorage);
                        totalReputation = fed.calculateTotalReputation(fedStorage);
                        influenceRadiusChunks = fed.calculateInfluenceRadiusChunks(fedStorage);

                        for (UUID subId : fed.getMemberTownIds()) {
                            TownHallRecord st = fedStorage.getTown(subId);
                            if (st != null) {
                                subTowns.add(new TownHallSyncPayload.SubTownEntry(
                                        st.getId(),
                                        st.getName(),
                                        st.getLevel(),
                                        st.getPos(),
                                        st.getActiveBuffs().size(),
                                        st.getId().equals(viewingTownId),
                                        st.getCivilScore(),
                                        st.getReputation(),
                                        st.isIncorporated(),
                                        st.getVillagers(),
                                        st.getBeds()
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
                        viewingTown.isIncorporated(),
                        viewingTown.getVillagers(),
                        viewingTown.getBeds(),
                        viewingTown.getWorkstations(),
                        viewingTown.getCivilScore(),
                        viewingTown.getBaselineCivilScore(),
                        viewingTown.getBuyoutPrice(),
                        viewingTown.getReputation(),
                        viewingTown.getLinkedTcCount(),
                        inFed,
                        fedId,
                        fedName,
                        leaderName,
                        isLeader,
                        totalCivilScore,
                        totalReputation,
                        influenceRadiusChunks,
                        subTowns
                );

                CivilAdventureMod.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), payload);
                break;
            }
        }
    }

    // ── 服务端指令交互响应 ────────────────────────────────────────────────────

    public void handleAction(ServerPlayer player, TownHallActionPayload pkt) {
        if (!stillValid(player)) return;
        ServerLevel sLevel = player.serverLevel();
        FederationStorage fedStorage = FederationStorage.get(sLevel);

        switch (pkt.action) {
            case BUYOUT_VILLAGE -> {
                UUID targetId = pkt.targetTownId;
                TownHallRecord town = fedStorage.getTown(targetId);
                if (town == null || town.isIncorporated()) break;

                // 若是本地当前方块，走方块实体方法
                if (localTownId.equals(targetId)) {
                    BlockEntity be = sLevel.getBlockEntity(monolithPos);
                    if (be instanceof TownHallMonolithBlockEntity monolith) {
                        boolean ok = monolith.buyoutVillage(player);
                        if (ok) {
                            player.sendSystemMessage(Component.literal("§a[市政总署] 已支付 " + monolith.getBuyoutPrice() + " 绿宝石完成赎买，本村庄聚落已正式收编为自治市政！"));
                        } else {
                            player.sendSystemMessage(Component.literal("§c[市政总署] 绿宝石不足！需拥有 " + monolith.getBuyoutPrice() + " 绿宝石方可赎买。"));
                        }
                    }
                } else {
                    // 远程代付处理
                    int price = town.getBuyoutPrice();
                    int emeralds = 0;
                    for (ItemStack st : player.getInventory().items) {
                        if (st.is(net.minecraft.world.item.Items.EMERALD)) emeralds += st.getCount();
                    }
                    if (emeralds >= price && price > 0) {
                        int rem = price;
                        for (ItemStack st : player.getInventory().items) {
                            if (st.is(net.minecraft.world.item.Items.EMERALD)) {
                                int shrink = Math.min(rem, st.getCount());
                                st.shrink(shrink);
                                rem -= shrink;
                                if (rem <= 0) break;
                            }
                        }
                        syncRemoteMonolithAndTerritory(sLevel, town, 50);
                        fedStorage.setDirty();
                        player.sendSystemMessage(Component.literal("§a[市政总署] 远程代付赎买金成功，子城镇已确立自治地位！"));
                    } else {
                        player.sendSystemMessage(Component.literal("§c[市政总署] 绿宝石不足！需 " + price + " 绿宝石。"));
                    }
                }
                sendSyncToClient();
            }
            case ANNEX_CIVIL -> {
                UUID targetId = pkt.targetTownId;
                TownHallRecord town = fedStorage.getTown(targetId);
                if (town == null || town.isIncorporated()) break;

                if (localTownId.equals(targetId)) {
                    BlockEntity be = sLevel.getBlockEntity(monolithPos);
                    if (be instanceof TownHallMonolithBlockEntity monolith) {
                        var reason = monolith.checkCivilAnnexCondition();
                        if (reason == TownHallMonolithBlockEntity.AnnexFailureReason.NONE) {
                            monolith.annexViaCivilBuild();
                            player.sendSystemMessage(Component.literal("§a[市政总署] 聚落常住人口充沛、已确立讲台核心并完成文明共建增量！获得村民拥戴，正式宣布自治立宪！"));
                        } else if (reason == TownHallMonolithBlockEntity.AnnexFailureReason.INSUFFICIENT_VILLAGERS) {
                            player.sendSystemMessage(Component.literal("§c[市政总署] 聚落常住人口不足 (当前 " + monolith.getVillagers() + "，共建需 >= 3 人)！无法推举自治立宪！"));
                        } else if (reason == TownHallMonolithBlockEntity.AnnexFailureReason.MISSING_TOWN_CENTER) {
                            player.sendSystemMessage(Component.literal("§c[市政总署] 尚未在村内设立 Civillis 讲台城镇中心 (需 >= 1 座)！请先放置并供奉讲台！"));
                        } else if (reason == TownHallMonolithBlockEntity.AnnexFailureReason.INSUFFICIENT_SCORE_GROWTH) {
                            double target = monolith.getBaselineCivilScore() + 15.0;
                            player.sendSystemMessage(Component.literal("§c[市政总署] 文明繁荣增量尚未达标 (当前 " + String.format("%.1f", monolith.getCivilScore()) + "，共建目标 >= " + String.format("%.1f", target) + "，基线 " + String.format("%.1f", monolith.getBaselineCivilScore()) + " + 15.0)！"));
                        }
                    }
                } else {
                    double target = town.getBaselineCivilScore() + 15.0;
                    if (town.getVillagers() >= 3 && town.getLinkedTcCount() >= 1 && town.getCivilScore() >= target) {
                        syncRemoteMonolithAndTerritory(sLevel, town, 100);
                        fedStorage.setDirty();
                        player.sendSystemMessage(Component.literal("§a[市政总署] 子城镇人口充足、设立讲台且繁荣增量达标，已确立自治自立！"));
                    } else {
                        player.sendSystemMessage(Component.literal("§c[市政总署] 该子城镇尚未满足共建自立条件 (需村民>=3、讲台>=1座、文明增量+15.0)！"));
                    }
                }
                sendSyncToClient();
            }
            case REFRESH_SCAN -> {
                if (localTownId.equals(pkt.targetTownId)) {
                    BlockEntity be = sLevel.getBlockEntity(monolithPos);
                    if (be instanceof TownHallMonolithBlockEntity monolith) {
                        monolith.scanVillage();
                        monolith.syncWithStorage();
                        player.sendSystemMessage(Component.literal("§a[市政总署] 已重新扫描周边基础设施与 Civillis 文明讲台！"));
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
                    // 仅当城镇已自立收编时才同步到文明领地存储
                    if (town.isIncorporated()) {
                        CustomTerritoryStorage.get(sLevel).removeTerritoryByName(oldName);
                        CustomTerritoryStorage.get(sLevel).addTerritory(new CustomTerritoryRecord(
                                town.getId(),
                                town.getName(),
                                new ResourceLocation("civil", "civilization"),
                                town.getPos(),
                                TownCenterLevelTable.horizRadius(town.getLevel()),
                                (float) (TownCenterLevelTable.rawValue(town.getLevel()) * 1000.0)
                        ));
                    }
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
                TownHallRecord town = fedStorage.getTown(localTownId);
                if (town == null || !town.isIncorporated()) {
                    player.sendSystemMessage(Component.literal("§c[联邦] 只有已完成村庄收编自立的市政实体方可创立联邦！"));
                    break;
                }
                if (pkt.stringArg != null && !pkt.stringArg.isBlank()) {
                    fedStorage.createFederation(pkt.stringArg.trim(), player.getUUID(), player.getName().getString(), localTownId);
                    player.sendSystemMessage(Component.literal("§6[联邦] ★ 自由联邦【" + pkt.stringArg.trim() + "】已宣告成立！"));
                    sendSyncToClient();
                }
            }
            case JOIN_FEDERATION -> {
                TownHallRecord town = fedStorage.getTown(localTownId);
                if (town == null || !town.isIncorporated()) {
                    player.sendSystemMessage(Component.literal("§c[联邦] 只有已完成村庄收编自立的市政实体方可加入联邦！"));
                    break;
                }
                if (pkt.uuidArg != null) {
                    fedStorage.joinFederation(pkt.uuidArg, localTownId);
                    sendSyncToClient();
                }
            }
            case LEAVE_FEDERATION -> {
                fedStorage.leaveFederation(localTownId);
                this.viewingTownId = localTownId;
                player.sendSystemMessage(Component.literal("§e[联邦] 本城镇已退出联邦网络。"));
                sendSyncToClient();
            }
            case SWITCH_VIEW -> {
                // 远程跳转监管到目标子城镇
                TownHallRecord target = fedStorage.getTown(pkt.targetTownId);
                if (target != null) {
                    this.viewingTownId = target.getId();
                    sendSyncToClient();
                }
            }
        }
    }

    private void syncRemoteMonolithAndTerritory(ServerLevel sLevel, TownHallRecord town, int repDelta) {
        town.setIncorporated(true);
        town.addReputation(repDelta);

        // 1. 同步远程已加载的方块实体 (若其区块处于已加载态)
        BlockPos pos = town.getPos();
        if (sLevel.isLoaded(pos)) {
            BlockEntity be = sLevel.getBlockEntity(pos);
            if (be instanceof TownHallMonolithBlockEntity remoteMonolith) {
                remoteMonolith.setIncorporated(true);
                remoteMonolith.addReputation(repDelta);
                remoteMonolith.setChanged();
            }
        }

        // 2. 写入 CustomTerritoryStorage 确立文明领地保护区
        int horizRadius = TownCenterLevelTable.horizRadius(town.getLevel());
        float baseScore = (float) (TownCenterLevelTable.rawValue(town.getLevel()) * 1000.0 + town.getCivilScore());
        CustomTerritoryStorage.get(sLevel).addTerritory(new CustomTerritoryRecord(
                town.getId(),
                town.getName(),
                new net.minecraft.resources.ResourceLocation("civil", "civilization"),
                pos,
                horizRadius,
                baseScore
        ));
    }
}
