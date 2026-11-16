package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.menu.TownHallMenu;
import civil_adventure.network.TownHallActionPayload;
import civil_adventure.network.TownHallSyncPayload;
import civil.registry.TownCenterLevelRegistry;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.*;

/**
 * 市政方碑与自由联邦双标签页交互屏：
 * 聚落市政：村庄共存、基础设施核算、文明共建与动态赎买自立、合并周边 Civillis 讲台增益；
 * 自由联邦：去等级化文明分与声望辐射、全联邦增益池共享、子城镇跨城跳转监管视察。
 */
public class TownHallScreen extends AbstractContainerScreen<TownHallMenu> {

    private int activeTab = 0; // 0 = 聚落市政, 1 = 自由联邦

    private EditBox renameInput;
    private EditBox fedNameInput;

    public TownHallScreen(TownHallMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 280;
        this.imageHeight = 230;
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
        addRenderableWidget(Button.builder(Component.literal("🏛️ 聚落市政"), b -> {
            activeTab = 0;
            rebuildWidgets();
        }).bounds(left + 10, top + 8, 90, 20).build());

        addRenderableWidget(Button.builder(Component.literal("🌐 自由联邦"), b -> {
            activeTab = 1;
            rebuildWidgets();
        }).bounds(left + 105, top + 8, 90, 20).build());

        TownHallSyncPayload state = menu.getClientState();
        if (state == null) return;

        if (activeTab == 0) {
            initTownCenterTab(left, top, state);
        } else {
            initFederationTab(left, top, state);
        }
    }

    private void initTownCenterTab(int left, int top, TownHallSyncPayload state) {
        // 如果处于远程监管视角，提供返回本地主城按钮
        if (state.isRemote) {
            addRenderableWidget(Button.builder(Component.literal("↩ 返回本地市政"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.switchView(menu.getLocalTownId()));
            }).bounds(left + 200, top + 8, 72, 20).build());
        }

        // 改名输入框与按钮
        renameInput = new EditBox(this.font, left + 14, top + 36, 175, 18, Component.literal("城镇名称"));
        renameInput.setValue(state.townName);
        addRenderableWidget(renameInput);

        addRenderableWidget(Button.builder(Component.literal("修改名称"), b -> {
            String newName = renameInput.getValue();
            if (!newName.isBlank()) {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.rename(state.viewingTownId, newName));
            }
        }).bounds(left + 195, top + 35, 72, 20).build());

        if (!state.incorporated) {
            // ── 未收编自立：村庄共存模式 ────────────────────────────
            // 路径 A + B + C：文明共建自立综合判定
            boolean hasVillagers = state.villagers >= 3;
            boolean hasLectern = state.linkedTcCount >= 1;
            double targetScore = state.baselineCivilScore + 15.0;
            boolean scoreReached = state.civilScore >= targetScore;
            boolean canCivilAnnex = hasVillagers && hasLectern && scoreReached;

            String annexBtnText;
            if (canCivilAnnex) {
                annexBtnText = "🏛️ 文明共建自立 (已达标)";
            } else if (!hasVillagers) {
                annexBtnText = "§8🏛️ 共建自立 (需常住村民>=3)";
            } else if (!hasLectern) {
                annexBtnText = "§8🏛️ 共建自立 (需村内放置讲台)";
            } else {
                annexBtnText = "§8🏛️ 共建自立 (需繁荣分>=" + String.format("%.1f", targetScore) + ")";
            }

            Button annexBtn = Button.builder(Component.literal(annexBtnText), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.annexCivil(state.viewingTownId));
            }).bounds(left + 14, top + 115, 252, 20).build();
            annexBtn.active = canCivilAnnex;
            addRenderableWidget(annexBtn);

            // 路径 B：动态资金赎买
            String buyoutText = "💰 资金赎买 (" + state.buyoutPrice + " 绿宝石)";
            addRenderableWidget(Button.builder(Component.literal(buyoutText), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.buyoutVillage(state.viewingTownId));
            }).bounds(left + 14, top + 140, 175, 20).build());

            // 刷新扫描按钮
            addRenderableWidget(Button.builder(Component.literal("🔄 刷新扫描"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.refreshScan(state.viewingTownId));
            }).bounds(left + 195, top + 140, 72, 20).build());
        } else {
            // ── 已收编自立：正式自治市政模式 ────────────────────────────
            addRenderableWidget(Button.builder(Component.literal("🔄 重新扫描合并 Civillis 讲台中心"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.refreshScan(state.viewingTownId));
            }).bounds(left + 14, top + 185, 252, 20).build());
        }
    }

    private void initFederationTab(int left, int top, TownHallSyncPayload state) {
        if (!state.incorporated) {
            // 尚未完成村庄收编自立，无法参与联邦
            return;
        }

        if (!state.inFederation) {
            // 未加入联邦：提供创立自由联邦输入框
            fedNameInput = new EditBox(this.font, left + 14, top + 55, 160, 18, Component.literal("联邦名称"));
            fedNameInput.setValue(state.townName + " 自由联邦");
            addRenderableWidget(fedNameInput);

            addRenderableWidget(Button.builder(Component.literal("⭐ 创立新联邦"), b -> {
                String fName = fedNameInput.getValue();
                if (!fName.isBlank()) {
                    CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.createFederation(state.viewingTownId, fName));
                }
            }).bounds(left + 180, top + 54, 86, 20).build());
        } else {
            // 已在联邦：提供退出按钮与子城镇列表（跳转监管）
            addRenderableWidget(Button.builder(Component.literal("退出联邦"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.leaveFederation(state.viewingTownId));
            }).bounds(left + 200, top + 8, 70, 20).build());

            // 罗列子城镇治理列表
            int rowY = top + 88;
            int count = 0;
            for (TownHallSyncPayload.SubTownEntry sub : state.subTowns) {
                if (count >= 4) break; // 最多同屏展示前 4 座子城镇
                UUID subId = sub.id();
                boolean isCur = sub.isCurrent();

                if (!isCur) {
                    addRenderableWidget(Button.builder(Component.literal("🕹️ 跳转监管"), b -> {
                        CivilAdventureMod.CHANNEL.sendToServer(TownHallActionPayload.switchView(subId));
                        activeTab = 0; // 切换监管后自动跳转至市政面板视察
                    }).bounds(left + 195, rowY - 1, 72, 18).build());
                } else {
                    Button curBtn = Button.builder(Component.literal("§a[当前治理]"), b -> {})
                            .bounds(left + 195, rowY - 1, 72, 18).build();
                    curBtn.active = false;
                    addRenderableWidget(curBtn);
                }

                rowY += 26;
                count++;
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 典雅科技大理石底色与科技边框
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
            // ── 聚落市政标签页 ──────────────────────────────────────────
            if (state.isRemote) {
                graphics.drawString(this.font, "§e⚡ 远程监管视角：正在监管子城镇 【" + state.townName + "】", 14, 34, 0xFFFF55);
            }

            if (!state.incorporated) {
                // 村庄依附与共存中
                if (state.villagers == 0) {
                    graphics.drawString(this.font, "§c🥀 荒芜死城 / 无常住村民 (无法共建自立)", 14, 58, 0xFF5555);
                } else if (state.villagers < 3) {
                    graphics.drawString(this.font, "§e🌾 稀疏聚落 (村民不足，共建需>=3人)", 14, 58, 0xFFCC00);
                } else {
                    graphics.drawString(this.font, "§e🌾 村庄依附与共存中 (未确立正式市政自立)", 14, 58, 0xFFCC00);
                }
                graphics.drawString(this.font, "§7本方碑依赖村落聚落，需共建增量或赎买确立正式市政。", 14, 70, 0x888888);

                String villagerText = state.villagers < 3 ? "§c" + state.villagers + "/3" : "§a" + state.villagers;
                String tcText = state.linkedTcCount < 1 ? "§c" + state.linkedTcCount + "座 (需>=1)" : "§6" + state.linkedTcCount + "座";
                String wsText = state.workstations > 12 ? "§b" + state.workstations + " §8(上限12)" : "§b" + state.workstations;

                String infra = "§f👥 村民: " + villagerText + "   §f🛏️ 床位: §e" + state.beds + "   §f🛠️ 工位: " + wsText;
                graphics.drawString(this.font, infra, 14, 85, 0xFFFFFF);

                double targetScore = state.baselineCivilScore + 15.0;
                String scoreInfo = "§f🏛️ 繁荣分: §d" + String.format("%.1f", state.civilScore) +
                        " §7(基线 " + String.format("%.1f", state.baselineCivilScore) + " / 需>=" + String.format("%.1f", targetScore) + ")" +
                        "   §f📜 讲台: " + tcText;
                graphics.drawString(this.font, scoreInfo, 14, 98, 0xFFFFFF);

                graphics.drawString(this.font, "§7💡 共建条件：①村民>=3  ②放置并合并讲台  ③繁荣分增量>=15.0", 14, 168, 0xAAAAAA);
                graphics.drawString(this.font, "§7   在村内放置讲台并扩建村庄，即可满足共建自立立宪条件。", 14, 180, 0x888888);
                if (state.villagers == 0) {
                    graphics.drawString(this.font, "§e💰 空村折旧提示：无村民荒芜聚落享受 50% 资产折旧赎买优惠！", 14, 198, 0xFFFF55);
                } else {
                    graphics.drawString(this.font, "§8赎买公式：16 + 村民*3 + 床位(上限12) + 工位(上限12) + 文明分/25", 14, 198, 0x777777);
                }
            } else {
                // 已收编正式自治市政
                graphics.drawString(this.font, "§a✔ 已收编正式自治市政 (文明保护区)", 14, 58, 0x55FF55);

                graphics.drawString(this.font, "§f市政阶位: §aLv." + state.level + " §7(由合并讲台最高阶决定)", 14, 72, 0xFFFFFF);
                graphics.drawString(this.font, "§f属地文明分: §b" + String.format("%.1f", state.civilScore) + "   §7|   §f🎖️ 聚落声望: §e+" + state.reputation, 14, 84, 0xCCCCCC);
                graphics.drawString(this.font, "§f👥 聚落设施: §a" + state.villagers + " 村民 §7/ §e" + state.beds + " 床位 §7/ §b" + state.workstations + " 工位", 14, 96, 0xCCCCCC);
                graphics.drawString(this.font, "§f📜 已扫描合并 Civillis 城镇中心: §6" + state.linkedTcCount + " 座", 14, 108, 0xFFAA00);

                graphics.drawString(this.font, "§e⚡ 周边 Civillis 讲台合并的领域增益 (" + state.activeBuffs.size() + " 项):", 14, 126, 0xFFFF55);
                if (state.activeBuffs.isEmpty()) {
                    graphics.drawString(this.font, "§8周边 96 格内未扫描到已激活的讲台 (请前往讲台供奉升级)", 14, 142, 0x888888);
                } else {
                    int lineY = 142;
                    StringBuilder sb = new StringBuilder();
                    int count = 0;
                    for (String bId : state.activeBuffs) {
                        var offerOpt = TownCenterLevelRegistry.getOffer(bId);
                        String name = offerOpt.map(o -> o.effect() != null ? o.effect().getDisplayName().getString() : o.translationKey()).orElse(bId);
                        sb.append("§b[").append(name).append("] ");
                        count++;
                        if (count % 3 == 0) {
                            graphics.drawString(this.font, sb.toString(), 14, lineY, 0x55FFFF);
                            sb.setLength(0);
                            lineY += 12;
                        }
                    }
                    if (sb.length() > 0) {
                        graphics.drawString(this.font, sb.toString(), 14, lineY, 0x55FFFF);
                    }
                }

                graphics.drawString(this.font, "§8提示：市政方碑不收升级费，讲台升级后在此刷新即可同步。", 14, 212, 0x777777);
            }
        } else {
            // ── 自由联邦标签页 ──────────────────────────────────────────
            if (!state.incorporated) {
                graphics.drawString(this.font, "§c⚠️ 当前聚落处于【村庄共存期】，尚未确立正式市政地位。", 14, 55, 0xFF5555);
                graphics.drawString(this.font, "§7必须在「聚落市政」标签页先完成【文明共建】或【资金赎买】，", 14, 75, 0xAAAAAA);
                graphics.drawString(this.font, "§7方可创立或加入自由联邦网络。", 14, 88, 0xAAAAAA);

                graphics.drawString(this.font, "§e联邦特性预览：", 14, 120, 0xFFFF55);
                graphics.drawString(this.font, "§b✦ 联邦影响力由所有子城镇的【文明分】与【总声望】共同驱动。", 14, 138, 0x55FFFF);
                graphics.drawString(this.font, "§d✦ 联邦网络将全域汇聚并共享所有子城镇的 Civillis 讲台增益！", 14, 153, 0xFFAAFF);
                graphics.drawString(this.font, "§a✦ 仅在联邦处豁免 11 区块间距，允许多城密集共存。", 14, 168, 0x55FF55);
            } else if (!state.inFederation) {
                graphics.drawString(this.font, "§7当前城镇尚未加入任何联邦网络。", 14, 38, 0xAAAAAA);
                graphics.drawString(this.font, "§e创立联邦后，可容纳多座子城镇共存互联！", 14, 88, 0xFFFF55);
                graphics.drawString(this.font, "§b✦ 联邦去等级化：影响力由下辖城镇【文明分】与【声望】驱动。", 14, 108, 0x55FFFF);
                graphics.drawString(this.font, "§d✦ 联邦增益池共享：汇集各子城镇所有已激活的讲台 Buff。", 14, 125, 0xFFAAFF);
                graphics.drawString(this.font, "§f✦ 跨城跳转监管：在联邦面板一键视察并治理子城镇。", 14, 142, 0xFFFFFF);
                graphics.drawString(this.font, "§a✦ 密集共存：仅在联邦处豁免 11 区块硬性间距限制。", 14, 159, 0x55FF55);
            } else {
                graphics.drawString(this.font, "§6🌐 联邦名称: §f" + state.federationName, 14, 34, 0xFFAA00);
                graphics.drawString(this.font, "§7盟主领袖: §b" + state.leaderName + " §7| 成员城镇: §e" + state.subTowns.size() + " 座", 14, 46, 0xAAAAAA);
                graphics.drawString(this.font, "§f总文明分: §b" + String.format("%.1f", state.totalCivilScore) + " §7| 🎖️ 总声望: §e+" + state.totalReputation + " §7| 📡 辐射: §a+" + state.influenceRadiusChunks + " 区块", 14, 58, 0xCCCCCC);

                graphics.drawString(this.font, "§a下辖成员城镇治理列表 (点击【跳转监管】进行远程视察):", 14, 74, 0x55FF55);

                int rowY = 88;
                for (TownHallSyncPayload.SubTownEntry sub : state.subTowns) {
                    String title = "§f" + sub.name() + " §7(" + sub.pos().getX() + ", " + sub.pos().getZ() + ") §a[Lv." + sub.level() + "]";
                    graphics.drawString(this.font, title, 14, rowY, 0xFFFFFF);

                    String detail = "§7文明分: §b" + String.format("%.1f", sub.civilScore()) + " §7| 声望: §e+" + sub.reputation() + " §7| 讲台增益: §d" + sub.buffCount() + " 项";
                    graphics.drawString(this.font, detail, 14, rowY + 11, 0xAAAAAA);

                    rowY += 26;
                }

                graphics.drawString(this.font, "§d💡 联邦增益全域共享：任一城镇的居民均享全联邦所有讲台 Buff！", 14, 212, 0xFFAAFF);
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
