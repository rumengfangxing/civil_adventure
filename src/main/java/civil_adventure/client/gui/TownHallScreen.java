package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.menu.TownHallMenu;
import civil_adventure.network.TownHallActionPayload;
import civil_adventure.network.TownHallSyncPayload;
import civil.registry.TownCenterLevelRegistry;
import civil.registry.TownCenterLevelRegistry.LevelStep;
import civil.registry.TownCenterLevelRegistry.ZoneBuffOffer;
import civil.towncenter.TownCenterLevelTable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.*;

/**
 * 市政方碑与联邦总署双标签页交互屏：
 * 包含城镇阶位晋升、数据包增益选取、全联邦子城镇巡视与远程“跳转接管”治理。
 */
public class TownHallScreen extends AbstractContainerScreen<TownHallMenu> {

    private int activeTab = 0; // 0 = 城镇中心, 1 = 联邦总署

    private EditBox renameInput;
    private EditBox fedNameInput;

    private String selectedBuffOfferId = null;

    public TownHallScreen(TownHallMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 280;
        this.imageHeight = 220;
    }

    @Override
    protected void init() {
        super.init();
        rebuildWidgets();
    }

    public void rebuildWidgets() {
        clearWidgets();
        int left = this.leftPos;
        int top = this.topPos;

        // 标签栏切换按钮
        addRenderableWidget(Button.builder(Component.literal("🏛️ 城镇中心"), b -> {
            activeTab = 0;
            rebuildWidgets();
        }).bounds(left + 10, top + 8, 85, 20).build());

        addRenderableWidget(Button.builder(Component.literal("🌐 联邦总署"), b -> {
            activeTab = 1;
            rebuildWidgets();
        }).bounds(left + 100, top + 8, 85, 20).build());

        TownHallSyncPayload state = menu.getClientState();
        if (state == null) return;

        if (activeTab == 0) {
            initTownCenterTab(left, top, state);
        } else {
            initFederationTab(left, top, state);
        }
    }

    private void initTownCenterTab(int left, int top, TownHallSyncPayload state) {
        // 如果处于远程接管视角，提供返回主城按钮
        if (state.isRemote) {
            addRenderableWidget(Button.builder(Component.literal("↩ 返回本地主城"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.switchView(menu.getLocalTownId()));
            }).bounds(left + 190, top + 8, 80, 20).build());
        }

        // 改名输入框与按钮
        renameInput = new EditBox(this.font, left + 14, top + 48, 140, 18, Component.literal("城镇名称"));
        renameInput.setValue(state.townName);
        addRenderableWidget(renameInput);

        addRenderableWidget(Button.builder(Component.literal("修改名称"), b -> {
            String newName = renameInput.getValue();
            if (!newName.isBlank()) {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.rename(state.viewingTownId, newName));
            }
        }).bounds(left + 160, top + 47, 65, 20).build());

        // 升级逻辑
        int curLevel = state.level;
        int maxLvl = TownCenterLevelTable.maxLevel();

        if (curLevel < maxLvl) {
            int targetLevel = curLevel + 1;
            int cost = TownCenterLevelTable.upgradeCost(curLevel);

            // 读取下阶段可选择的 Buff Offers (来自 civil_town_center_levels 数据包)
            Optional<LevelStep> stepOpt = TownCenterLevelRegistry.getStep(targetLevel);
            List<ZoneBuffOffer> offers = stepOpt.map(LevelStep::zoneBuffOffers).orElse(List.of());

            if (selectedBuffOfferId == null && !offers.isEmpty()) {
                selectedBuffOfferId = offers.get(0).id();
            }

            int btnY = top + 100;
            int btnIdx = 0;
            for (ZoneBuffOffer offer : offers) {
                if (btnIdx >= 3) break; // 最多排列一行展示
                boolean selected = offer.id().equals(selectedBuffOfferId);
                String prefix = selected ? "§a✔ " : "";
                String offerName = offer.translationKey();
                if (offer.effect() != null) {
                    offerName = offer.effect().getDisplayName().getString();
                }

                String btnLabel = prefix + offerName;
                String oId = offer.id();
                addRenderableWidget(Button.builder(Component.literal(btnLabel), b -> {
                    selectedBuffOfferId = oId;
                    rebuildWidgets();
                }).bounds(left + 14 + (btnIdx * 84), btnY, 80, 20).build());
                btnIdx++;
            }

            // 升级确认按钮
            String upgText = "▲ 晋升至 Lv." + targetLevel + " (" + cost + " 绿宝石块)";
            addRenderableWidget(Button.builder(Component.literal(upgText), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.upgrade(state.viewingTownId, selectedBuffOfferId));
            }).bounds(left + 14, top + 126, 252, 22).build());
        }
    }

    private void initFederationTab(int left, int top, TownHallSyncPayload state) {
        if (!state.inFederation) {
            // 未加入联邦：提供创立联邦输入框
            fedNameInput = new EditBox(this.font, left + 14, top + 60, 160, 18, Component.literal("联邦名称"));
            fedNameInput.setValue(state.townName + " 自由联邦");
            addRenderableWidget(fedNameInput);

            addRenderableWidget(Button.builder(Component.literal("⭐ 创立新联邦"), b -> {
                String fName = fedNameInput.getValue();
                if (!fName.isBlank()) {
                    CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.createFederation(state.viewingTownId, fName));
                }
            }).bounds(left + 180, top + 59, 86, 20).build());
        } else {
            // 已在联邦：子城镇列表与跳转接管
            addRenderableWidget(Button.builder(Component.literal("退出联邦"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.leaveFederation(state.viewingTownId));
            }).bounds(left + 200, top + 8, 70, 20).build());

            // 罗列子城镇列表（支持点击【跳转接管】）
            int rowY = top + 64;
            int count = 0;
            for (TownHallSyncPayload.SubTownEntry sub : state.subTowns) {
                if (count >= 4) break; // 最多显示前 4 个或翻页
                UUID subId = sub.id();
                boolean isCur = sub.isCurrent();

                if (!isCur) {
                    addRenderableWidget(Button.builder(Component.literal("🕹️ 跳转接管"), b -> {
                        CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.switchView(subId));
                        activeTab = 0; // 切换接管后自动跳转至城镇中心面板直接治理
                    }).bounds(left + 195, rowY - 2, 75, 18).build());
                } else {
                    addRenderableWidget(Button.builder(Component.literal("§a[当前治理中]"), b -> {})
                            .bounds(left + 195, rowY - 2, 75, 18).build());
                }

                rowY += 24;
                count++;
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 优雅大理石质感底色与科技边框
        graphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEE1E2124);
        graphics.fill(left + 2, top + 2, left + imageWidth - 2, top + imageHeight - 2, 0xEE2B2D31);

        // 标签栏底框
        graphics.fill(left + 6, top + 6, left + imageWidth - 6, top + 32, 0xEE18191C);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        TownHallSyncPayload state = menu.getClientState();
        if (state == null) {
            graphics.drawString(this.font, "正在同步城镇地缘数据...", 14, 45, 0xAAAAAA);
            return;
        }

        if (activeTab == 0) {
            // ── 城镇中心标签页 ──────────────────────────────────────────
            if (state.isRemote) {
                graphics.drawString(this.font, "§e⚡ 远程接管视角：正在监管子城镇 【" + state.townName + "】", 14, 34, 0xFFFF55);
            } else {
                graphics.drawString(this.font, "§6🏛️ 本地城镇中心 (领主: " + state.ownerName + ")", 14, 34, 0xFFA500);
            }

            // 属性面板
            int curLevel = state.level;
            int r = TownCenterLevelTable.horizRadius(curLevel);
            double baseScore = TownCenterLevelTable.rawValue(curLevel) * 1000.0;

            graphics.drawString(this.font, "§f当前阶位: §aLv." + curLevel + " / " + TownCenterLevelTable.maxLevel(), 14, 72, 0xFFFFFF);
            graphics.drawString(this.font, "§7领地半径: §e" + r + " 区块 §7| 基础文明分: §b" + String.format("%.0f", baseScore), 14, 84, 0xAAAAAA);

            if (curLevel < TownCenterLevelTable.maxLevel()) {
                graphics.drawString(this.font, "§6请选择晋升解锁的领域增益 (来自 civil_town_center_levels):", 14, 98, 0xFFAA00);
            } else {
                graphics.drawString(this.font, "§6★ 本城镇已达到最高繁荣阶位 (已解锁全部特权)", 14, 110, 0xFFAA00);
            }

            // 激活的增益列表
            graphics.drawString(this.font, "§e已激活的地缘增益池 (" + state.activeBuffs.size() + " 项):", 14, 155, 0xFFFF55);
            if (state.activeBuffs.isEmpty()) {
                graphics.drawString(this.font, "§8暂无激活增益 (请提升城镇阶位进行解锁)", 14, 170, 0x888888);
            } else {
                int by = 168;
                StringBuilder sb = new StringBuilder();
                for (String bId : state.activeBuffs) {
                    var offerOpt = TownCenterLevelRegistry.getOffer(bId);
                    String name = offerOpt.map(o -> o.effect() != null ? o.effect().getDisplayName().getString() : o.translationKey()).orElse(bId);
                    sb.append("§b[").append(name).append("] ");
                }
                graphics.drawString(this.font, sb.toString(), 14, by, 0x55FFFF);
            }
        } else {
            // ── 联邦总署标签页 ──────────────────────────────────────────
            if (!state.inFederation) {
                graphics.drawString(this.font, "§7当前城镇尚未加入任何联邦网络。", 14, 40, 0xAAAAAA);
                graphics.drawString(this.font, "§e创立联邦可联通多座城镇，跨城共享全部解锁的增益效果！", 14, 90, 0xFFFF55);
            } else {
                graphics.drawString(this.font, "§6🌐 联邦名称: §f" + state.federationName, 14, 34, 0xFFAA00);
                graphics.drawString(this.font, "§7盟主领袖: §b" + state.leaderName + " §7| 下辖子城镇: §e" + state.subTowns.size() + " 座", 14, 46, 0xAAAAAA);

                graphics.drawString(this.font, "§a下辖子城镇治理列表 (可远程跳转接管):", 14, 58, 0x55FF55);

                int rowY = 70;
                for (TownHallSyncPayload.SubTownEntry sub : state.subTowns) {
                    String info = "§f" + sub.name() + " §7[Lv." + sub.level() + "] (" + sub.pos().getX() + ", " + sub.pos().getZ() + ") §e★" + sub.buffCount();
                    graphics.drawString(this.font, info, 14, rowY, 0xFFFFFF);
                    rowY += 24;
                }

                graphics.drawString(this.font, "§d💡 联邦增益已全域互联：居民在任一盟友城镇均享全套 Buff！", 14, 195, 0xFFAAFF);
            }
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);
    }
}
