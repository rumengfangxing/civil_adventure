package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.entity.TravelerEntity;
import civil_adventure.menu.TravelerMenu;
import civil_adventure.network.TravelerSyncPayload;
import civil_adventure.network.TravelerTradePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 远疆商队行商 UI（定制像素贴图版）：
 * - 双窗物理分离（traveler_desk.png）、双页签分流（供货 / 商店）
 * - 所见即所得动态预览（预估增量、虚化呼吸条、无划线清爽积分 + 逗留倒计时）
 * - 非阻塞左侧 [?] 引导板（首次打开呼吸闪烁、2 页精简图文速览）
 * - 3×3 离散行步进滚动商店（保留原始下标映射与 Shift 批量兑换）
 */
public class TravelerScreen extends AbstractContainerScreen<TravelerMenu> {

    private static final ResourceLocation TEX_DESK =
            new ResourceLocation("civil_adventure", "textures/gui/traveler_desk.png");
    private static final ResourceLocation TEX_WIDGETS =
            new ResourceLocation("civil_adventure", "textures/gui/traveler_widgets.png");

    public enum Tab {
        SUPPLY,
        SHOP
    }

    public record DisplayTrade(TravelerSyncPayload.SyncedTrade trade, int originalIndex) {}

    private static boolean hasSeenGuide = false;

    private final TravelerEntity traveler;
    private Tab currentTab = Tab.SUPPLY;
    private boolean filterOnlyAffordable = false;
    private boolean showGuide = false;

    // 引导板分页状态 (共 2 页精简速览)
    private int guidePage = 0;
    private static final int TOTAL_GUIDE_PAGES = 2;

    // 商店滚动与拖动状态
    private int scrollRow = 0;
    private boolean isDraggingScrollBar = false;
    private int hoveredTradeIndex = -1;

    // 供货顺序模拟预估缓存
    private TravelerMenu.SimulationResult previewResult = new TravelerMenu.SimulationResult(
            0, 0, 0, 0, 0, 0,
            new int[5], new boolean[5], new boolean[5], new boolean[5]
    );

    // 动画呼吸周期计数与即时反馈 Toast
    private float animTick = 0f;
    private String toastMsg = null;
    private int toastTicks = 0;

    public TravelerScreen(TravelerMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 220;
        this.imageHeight = 242;
        this.traveler = menu.getTraveler();
    }

    @Override
    protected void init() {
        super.init();
        refreshSupplyPreview();
    }

    @Override
    public void containerTick() {
        super.containerTick();
        animTick += 1.0f;
        if (toastTicks > 0) {
            toastTicks--;
            if (toastTicks == 0) {
                toastMsg = null;
            }
        }
        refreshSupplyPreview();
    }

    public void onSyncUpdated() {
        refreshSupplyPreview();
    }

    private void refreshSupplyPreview() {
        if (currentTab == Tab.SUPPLY && traveler != null && minecraft != null && minecraft.player != null) {
            previewResult = TravelerMenu.simulateSupply(menu.getInputContainer(), traveler, minecraft.player);
        }
    }

    public void setToast(String msg) {
        this.toastMsg = msg;
        this.toastTicks = 45;
    }

    private void switchTab(Tab tab) {
        if (this.currentTab != tab) {
            this.currentTab = tab;
            menu.setTab(tab == Tab.SUPPLY ? TravelerMenu.Tab.SUPPLY : TravelerMenu.Tab.SHOP);
            if (traveler != null) {
                CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.switchTab(traveler.getId(), tab.ordinal()));
            }
            scrollRow = 0;
            hoveredTradeIndex = -1;
            refreshSupplyPreview();
            playClickSound();
        }
    }

    private void playClickSound() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    // ── 商店筛选与原始下标映射 ───────────────────────────────────────────────

    private List<DisplayTrade> getDisplayTrades() {
        List<DisplayTrade> list = new ArrayList<>();
        List<TravelerSyncPayload.SyncedTrade> rawTrades = menu.getClientTrades();

        if (rawTrades.isEmpty() && traveler != null) {
            for (int i = 0; i < traveler.getActiveTrades().size(); i++) {
                TravelerEntity.ActiveTrade at = traveler.getActiveTrades().get(i);
                list.add(new DisplayTrade(new TravelerSyncPayload.SyncedTrade(at.result(), at.cost(), at.stock()), i));
            }
        } else {
            for (int i = 0; i < rawTrades.size(); i++) {
                list.add(new DisplayTrade(rawTrades.get(i), i));
            }
        }

        // 排序：有货升序 → 售罄沉底
        list.sort((a, b) -> {
            boolean aHasStock = a.trade().stock() > 0;
            boolean bHasStock = b.trade().stock() > 0;
            if (aHasStock != bHasStock) {
                return aHasStock ? -1 : 1;
            }
            return Integer.compare(a.trade().cost(), b.trade().cost());
        });

        if (filterOnlyAffordable) {
            list.removeIf(dt -> dt.trade().stock() <= 0 || menu.getClientPoints() < dt.trade().cost());
        }

        return list;
    }

    private boolean hasAffordableInStockItem() {
        for (TravelerSyncPayload.SyncedTrade tr : menu.getClientTrades()) {
            if (tr.stock() > 0 && menu.getClientPoints() >= tr.cost()) {
                return true;
            }
        }
        return false;
    }

    // ── 渲染定制贴图背景与控件 ────────────────────────────────────────────────

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 1. 顶部外挂页签 (绘制于主面板后方/上方)
        boolean hoverSupplyTab = mouseX >= left + 6 && mouseX <= left + 62 && mouseY >= top && mouseY <= top + 17;
        int uSupply = currentTab == Tab.SUPPLY ? 0 : (hoverSupplyTab ? 112 : 56);
        graphics.blit(TEX_DESK, left + 6, top, uSupply, 218, 56, 18);

        boolean hoverShopTab = mouseX >= left + 64 && mouseX <= left + 120 && mouseY >= top && mouseY <= top + 17;
        int uShop = currentTab == Tab.SHOP ? 0 : (hoverShopTab ? 112 : 56);
        graphics.blit(TEX_DESK, left + 64, top, uShop, 218, 56, 18);

        // 2. 上方主交易台底板 (220×128) & 下方玩家背包底板 (176×90, 已含9x3+9x1凹槽)
        graphics.blit(TEX_DESK, left, top + 16, 0, 0, 220, 128);
        graphics.blit(TEX_DESK, left + 22, top + 152, 0, 128, 176, 90);

        // 选中页签无缝融合覆盖顶边 (重绘选中页签底边融合条)
        if (currentTab == Tab.SUPPLY) {
            graphics.blit(TEX_DESK, left + 6, top, 0, 218, 56, 18);
        } else {
            graphics.blit(TEX_DESK, left + 64, top, 0, 218, 56, 18);
        }

        // 页签图标与文字
        graphics.blit(TEX_DESK, left + 11, top + 4, 220, 84, 10, 10);
        graphics.drawString(this.font, "供货", left + 24, top + 5, currentTab == Tab.SUPPLY ? 0xFFFFD75E : 0xFFAAAAAA, false);

        graphics.blit(TEX_DESK, left + 69, top + 4, 232, 84, 10, 10);
        graphics.drawString(this.font, "商店", left + 82, top + 5, currentTab == Tab.SHOP ? 0xFFFFD75E : 0xFFAAAAAA, false);

        // 商店可买金色提示点 (未选中商店且有可买商品)
        if (currentTab != Tab.SHOP && hasAffordableInStockItem()) {
            graphics.blit(TEX_DESK, left + 113, top + 1, 220, 106, 6, 6);
        }

        // 商店页筛选胶囊 [全部 | 仅可买]
        if (currentTab == Tab.SHOP) {
            graphics.blit(TEX_WIDGETS, left + 154, top + 2, 176, filterOnlyAffordable ? 76 : 62, 60, 13);
            String filterTxt = filterOnlyAffordable ? "仅可买" : "全部";
            int fw = this.font.width(filterTxt);
            graphics.drawString(this.font, filterTxt, left + 154 + (60 - fw) / 2, top + 5, filterOnlyAffordable ? 0xFF55FF55 : 0xFFD8D0C8, false);
        }

        // 3. 左侧 [?] 书签 (x=-16, y=20, 16×18) — 首次未打开时呼吸闪烁提示
        boolean hoverGuideBtn = mouseX >= left - 16 && mouseX <= left && mouseY >= top + 20 && mouseY <= top + 38;
        int guideU = 220;
        int guideV = 0;
        if (hoverGuideBtn) {
            guideU = 236;
            guideV = 0;
        } else if (!hasSeenGuide && ((int) (animTick / 12.0f)) % 2 == 1) {
            guideU = 220;
            guideV = 18;
        }
        graphics.blit(TEX_DESK, left - 16, top + 20, guideU, guideV, 16, 18);

        // 4. 当前页签专属内容区
        if (currentTab == Tab.SUPPLY) {
            renderSupplyContentBg(graphics, mouseX, mouseY);
        } else {
            renderShopContentBg(graphics, mouseX, mouseY);
        }

        // 6. 左侧展开引导板 (x=-138, y=16, 122×136)
        if (showGuide) {
            int gx = left - 138;
            int gy = top + 16;
            graphics.blit(TEX_WIDGETS, gx, gy, 0, 0, 122, 136);
            renderGuidePageContent(graphics, gx + 7, gy + 7, guidePage);
            renderGuidePagination(graphics, gx, gy, 122, 136);
        }
    }

    private void renderSupplyContentBg(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 1. 3D 实体暖光壁龛 (50×62) + 实体模型渲染（屏蔽 NameTag）
        graphics.blit(TEX_WIDGETS, left + 8, top + 43, 124, 0, 50, 62);
        if (traveler != null) {
            Component savedCustomName = traveler.getCustomName();
            boolean wasNameVisible = traveler.isCustomNameVisible();
            traveler.setCustomName(null);
            traveler.setCustomNameVisible(false);
            try {
                InventoryScreen.renderEntityInInventoryFollowsMouse(
                        graphics,
                        left + 33,
                        top + 98,
                        24,
                        (float) (left + 33) - mouseX,
                        (float) (top + 65) - mouseY,
                        traveler
                );
            } finally {
                traveler.setCustomName(savedCustomName);
                traveler.setCustomNameVisible(wasNameVisible);
            }
        }

        // 2. 3 条需求进度条 (x=106, y=49/69/89, 52×8)
        if (traveler != null) {
            renderNeedBar(graphics, left + 106, top + 49, traveler.getCurrentWealth(), traveler.getWealthQuota(), previewResult.deltaWealth(), 178, 0x0055FF55);
            renderNeedBar(graphics, left + 106, top + 69, traveler.getCurrentFood(), traveler.getFoodQuota(), previewResult.deltaFood(), 186, 0x0055FF55);
            renderNeedBar(graphics, left + 106, top + 89, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), previewResult.deltaSpecial(), 194, 0x0055FF55);
        }

        // 3. 独立交货托盘底槽 (204×27)
        graphics.blit(TEX_WIDGETS, left + 8, top + 110, 0, 138, 204, 27);

        // 4. [交付] 按钮 (left+29, top+114, 54×20)
        boolean canDeliver = previewResult.hasAnyValid() && previewResult.totalConsumed() > 0;
        boolean hoverDeliver = mouseX >= left + 29 && mouseX <= left + 83 && mouseY >= top + 114 && mouseY <= top + 134;
        int deliverV = !canDeliver ? 40 : (hoverDeliver ? 20 : 0);
        graphics.blit(TEX_WIDGETS, left + 29, top + 114, 176, deliverV, 54, 20);
        String deliverTxt = "交付";
        int dw = this.font.width(deliverTxt);
        graphics.drawString(this.font, deliverTxt, left + 29 + (54 - dw) / 2, top + 120, canDeliver ? 0xFFFFFFFF : 0xFF777777, false);

        // 5. 5 格供货槽状态染色与空槽微引导暗纹
        for (int i = 0; i < 5; i++) {
            int slotX = left + 93 + i * 20;
            int slotY = top + 115;
            ItemStack stack = menu.getInputContainer().getItem(i);

            if (stack.isEmpty()) {
                graphics.blit(TEX_DESK, slotX, slotY, 236, 18, 18, 18);
                if (i < 3) {
                    // 空托盘前 3 格淡色占位暗纹（财富绿宝石 / 食物面包 / 特需星）
                    graphics.blit(TEX_WIDGETS, slotX + 1, slotY + 1, 56 + i * 18, 186, 16, 16);
                }
            } else if (previewResult.slotRejected()[i]) {
                graphics.blit(TEX_DESK, slotX, slotY, 220, 54, 18, 18);
            } else if (previewResult.slotDepreciated()[i]) {
                graphics.blit(TEX_DESK, slotX, slotY, 238, 36, 18, 18);
            } else if (previewResult.slotValid()[i]) {
                graphics.blit(TEX_DESK, slotX, slotY, 220, 36, 18, 18);
            } else {
                graphics.blit(TEX_DESK, slotX, slotY, 236, 18, 18, 18);
            }
        }

        // 6. 3 条需求类别物品图标
        if (traveler != null) {
            graphics.renderItem(new ItemStack(Items.EMERALD), left + 64, top + 44);
            graphics.renderItem(new ItemStack(Items.BREAD), left + 64, top + 64);
            ItemStack spec = traveler.getSpecialItem().isEmpty() ? new ItemStack(Items.COMPASS) : traveler.getSpecialItem();
            graphics.renderItem(spec, left + 64, top + 84);
        }
    }

    private void renderNeedBar(GuiGraphics graphics, int x, int y, int cur, int quota, int delta, int vFill, int unusedColor) {
        // 外框 (52×8)
        graphics.blit(TEX_WIDGETS, x, y, 0, 168, 52, 8);
        if (quota <= 0) return;

        double curRatio = Math.min(2.0, (double) cur / quota);
        int curWidth = (int) Math.round((curRatio / 2.0) * 50.0);

        // 0~100% 实心层 (最多 25px)
        int baseWidth = Math.min(curWidth, 25);
        if (baseWidth > 0) {
            graphics.blit(TEX_WIDGETS, x + 1, y + 1, 0, vFill, baseWidth, 6);
        }

        // 100~200% 溢出橙层 (最多 25px)
        if (curWidth > 25) {
            int overWidth = Math.min(curWidth - 25, 25);
            graphics.blit(TEX_WIDGETS, x + 26, y + 1, 0, 202, overWidth, 6);
        }

        // 虚化呼吸预估条
        if (delta > 0) {
            double nextRatio = Math.min(2.0, (double) (cur + delta) / quota);
            int nextWidth = (int) Math.round((nextRatio / 2.0) * 50.0);
            int ghostStart = Math.min(curWidth, 50);
            int ghostEnd = Math.min(nextWidth, 50);

            if (ghostEnd > ghostStart) {
                float alpha = 0.45f + 0.30f * (0.5f + 0.5f * (float) Math.sin(animTick * 0.18f));
                int alphaInt = ((int) (alpha * 255.0f)) << 24;
                int ghostColor = alphaInt | (cur + delta > quota ? 0x00FFAA00 : 0x0055FF55);
                graphics.fill(x + 1 + ghostStart, y + 1, x + 1 + ghostEnd, y + 7, ghostColor);
            }
        }
    }

    private void renderShopContentBg(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        List<DisplayTrade> trades = getDisplayTrades();
        int totalTrades = trades.size();
        int maxScrollRows = Math.max(0, (totalTrades + 2) / 3 - 3);
        if (scrollRow > maxScrollRows) scrollRow = maxScrollRows;
        if (scrollRow < 0) scrollRow = 0;

        int startIndex = scrollRow * 3;
        int endIndex = Math.min(totalTrades, startIndex + 9);
        hoveredTradeIndex = -1;

        for (int i = startIndex; i < endIndex; i++) {
            DisplayTrade dt = trades.get(i);
            int idxInPage = i - startIndex;
            int col = idxInPage % 3;
            int row = idxInPage / 3;

            int tileX = left + 8 + col * 65;
            int tileY = top + 42 + row * 32;

            boolean isHovered = mouseX >= tileX && mouseX <= tileX + 62 && mouseY >= tileY && mouseY <= tileY + 29;
            if (isHovered) {
                hoveredTradeIndex = dt.originalIndex();
            }

            boolean canAfford = menu.getClientPoints() >= dt.trade().cost();
            boolean inStock = dt.trade().stock() > 0;

            int vTile = !inStock ? 215 : (!canAfford ? 186 : (isHovered ? 157 : 128));
            graphics.blit(TEX_DESK, tileX, tileY, 176, vTile, 62, 29);

            // 左侧商品图标
            graphics.renderItem(dt.trade().result(), tileX + 5, tileY + 6);
            graphics.renderItemDecorations(this.font, dt.trade().result(), tileX + 5, tileY + 6);

            // 右上像素金币图标 + 价格数字
            graphics.blit(TEX_DESK, tileX + 24, tileY + 5, 220, 74, 8, 8);
            int priceColor = canAfford ? 0xFFFFD75E : 0xFFFF5555;
            graphics.drawString(this.font, String.valueOf(dt.trade().cost()), tileX + 34, tileY + 5, priceColor, false);

            // 右下库存文本
            String stockStr = inStock ? "余 " + dt.trade().stock() : "售罄";
            int stockColor = inStock ? 0xFFAAAAAA : 0xFFFF5555;
            graphics.drawString(this.font, stockStr, tileX + 24, tileY + 16, stockColor, false);
        }

        // 离散行步进滚动条轨道与黄铜滑块
        graphics.blit(TEX_DESK, left + 205, top + 42, 248, 54, 6, 93);
        if (maxScrollRows > 0) {
            int thumbY = top + 43 + (int) (((float) scrollRow / maxScrollRows) * 73.0f);
            graphics.blit(TEX_DESK, left + 206, thumbY, 240, 54, 4, 18);
        }
    }

    // ── 渲染文本、动态积分预览与 Tooltip ──────────────────────────────────────

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        if (traveler == null) return;

        // 公共顶栏：右侧动态积分预览优先排版并回传金币左边界，防止与倒计时重叠
        int coinLeftX = renderDynamicPointsPreview(graphics);

        String displayName = traveler.getDisplayName().getString();
        graphics.drawString(this.font, displayName, 8, 25, 0xFFE0D8D0, false);

        int mins = Math.max(1, (traveler.getRemainingTicks() + 1199) / 1200);
        String timeStr = mins + "m";
        int timerX = 8 + this.font.width(displayName) + 6;
        int timerWidth = 10 + this.font.width(timeStr);
        if (timerX + timerWidth + 4 < coinLeftX) {
            graphics.blit(TEX_DESK, timerX, 24, 230, 74, 8, 8);
            graphics.drawString(this.font, timeStr, timerX + 10, 25, mins < 3 ? 0xFFFFAA44 : 0xFFC9B8A3, false);
        }

        if (currentTab == Tab.SUPPLY) {
            renderSupplyLabels(graphics);

            // 前景层绘制拒收红叉（Z=200 置顶，确保方块类物品图标不遮挡）
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 200.0F);
            for (int i = 0; i < 5; i++) {
                if (!menu.getInputContainer().getItem(i).isEmpty() && previewResult.slotRejected()[i]) {
                    graphics.drawString(this.font, "×", 93 + i * 20 + 12, 115 + 1, 0xFFFF3333, true);
                }
            }
            graphics.pose().popPose();
        }

        if (toastTicks > 0 && toastMsg != null) {
            int tw = this.font.width(toastMsg);
            int tx = (this.imageWidth - tw) / 2;
            graphics.fill(tx - 3, 134, tx + tw + 3, 146, 0xEE141210);
            graphics.drawString(this.font, toastMsg, tx, 136, 0xFFFF5555, false);
        }
    }

    private int renderDynamicPointsPreview(GuiGraphics graphics) {
        int curPts = menu.getClientPoints();
        String textToDraw;
        int color = 0xFFFFD75E;

        if (currentTab == Tab.SUPPLY && previewResult.totalPoints() > 0) {
            int add = previewResult.totalPoints();
            int base = previewResult.basePoints();
            color = 0xFFFFFFFF;
            if (add == base) {
                textToDraw = curPts + "  §a+" + add;
            } else if (add > base) {
                textToDraw = curPts + "  §a+" + add + " §6↑";
            } else {
                textToDraw = curPts + "  §6+" + add + " §7↓";
            }
        } else if (currentTab == Tab.SHOP && hoveredTradeIndex >= 0) {
            TravelerSyncPayload.SyncedTrade tr = null;
            List<TravelerSyncPayload.SyncedTrade> clientTrades = menu.getClientTrades();
            if (hoveredTradeIndex < clientTrades.size()) {
                tr = clientTrades.get(hoveredTradeIndex);
            } else if (traveler != null && hoveredTradeIndex < traveler.getActiveTrades().size()) {
                TravelerEntity.ActiveTrade at = traveler.getActiveTrades().get(hoveredTradeIndex);
                tr = new TravelerSyncPayload.SyncedTrade(at.result(), at.cost(), at.stock());
            }

            if (tr != null) {
                int cost = tr.cost();
                boolean canAfford = curPts >= cost;
                color = 0xFFFFFFFF;
                textToDraw = curPts + (canAfford ? " §e-" : " §c-") + cost;
            } else {
                textToDraw = String.valueOf(curPts);
            }
        } else {
            textToDraw = String.valueOf(curPts);
        }

        int tw = this.font.width(textToDraw);
        int textX = 212 - tw;
        int coinLeftX = textX - 10;
        graphics.blit(TEX_DESK, coinLeftX, 24, 220, 74, 8, 8);
        graphics.drawString(this.font, textToDraw, textX, 25, color, false);
        return coinLeftX;
    }

    private void renderSupplyLabels(GuiGraphics graphics) {
        if (traveler == null) return;
        renderNeedRowLabels(graphics, 0, traveler.getCurrentWealth(), traveler.getWealthQuota(), previewResult.deltaWealth());
        renderNeedRowLabels(graphics, 1, traveler.getCurrentFood(), traveler.getFoodQuota(), previewResult.deltaFood());
        renderNeedRowLabels(graphics, 2, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), previewResult.deltaSpecial());
    }

    private void renderNeedRowLabels(GuiGraphics graphics, int rowIdx, int cur, int quota, int delta) {
        int rowY = 43 + rowIdx * 20;

        String term = TravelerEntity.getMarketTerm(cur, quota);
        int termColor = TravelerEntity.getMarketTermColor(cur, quota);
        graphics.drawString(this.font, term, 83, rowY + 5, termColor, false);

        if (quota > 0 && cur >= quota * 2) {
            graphics.drawString(this.font, "已满", 161, rowY + 5, 0xFFFF5555, false);
        } else if (delta > 0) {
            String s = cur + "/" + quota + " ";
            graphics.drawString(this.font, s, 161, rowY + 5, 0xFFCCCCCC, false);
            int incColor = (cur + delta > quota) ? 0xFFFFAA00 : 0xFF55FF55;
            graphics.drawString(this.font, "+" + delta, 161 + this.font.width(s), rowY + 5, incColor, false);
        } else {
            graphics.drawString(this.font, cur + "/" + quota, 161, rowY + 5, 0xFFAAAAAA, false);
        }
    }

    // ── 2 页精简图文引导板 ───────────────────────────────────────────────────

    private void renderGuidePageContent(GuiGraphics graphics, int x, int y, int page) {
        if (page == 0) {
            // 第 1 页：贸易指南
            graphics.drawString(this.font, "§6【1. 贸易指南】", x, y, 0xFFE0D8D0, false);

            graphics.drawString(this.font, "§e1. 拖入物资", x, y + 16, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7下方5格托盘支持混放", x, y + 26, 0xFFAAAAAA, false);

            graphics.drawString(this.font, "§e2. 交付赚分", x, y + 39, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7累积城镇与联邦共享分", x, y + 49, 0xFFAAAAAA, false);

            graphics.drawString(this.font, "§e3. 商店换货", x, y + 62, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7左键x1  Shift+左键买满", x, y + 72, 0xFFAAAAAA, false);

            graphics.drawString(this.font, "§6★三项喂满得大满贯", x, y + 88, 0xFFFFAA00, false);
            graphics.blit(TEX_DESK, x, y + 99, 220, 96, 8, 8);
            graphics.drawString(this.font, "§c境内遇害扣100声望", x + 10, y + 99, 0xFFFF5555, false);
        } else {
            // 第 2 页：弹性行情
            graphics.drawString(this.font, "§6【2. 弹性行情】", x, y, 0xFFE0D8D0, false);

            // 4 段彩色行情标尺图例 (106×14)
            graphics.blit(TEX_WIDGETS, x + 1, y + 18, 56, 168, 106, 14);

            graphics.drawString(this.font, "§a■ 紧缺/紧俏 §f2~3x溢价", x, y + 39, 0xFF55FF55, false);
            graphics.drawString(this.font, "§7■ 平稳区间  §f1.0x平价", x, y + 51, 0xFFCCCCCC, false);
            graphics.drawString(this.font, "§6■ 过剩压价  §f0.5~0.8x", x, y + 63, 0xFFFFAA00, false);
            graphics.drawString(this.font, "§c■ 达到200%  §c仓库拒收", x, y + 75, 0xFFFF5555, false);

            graphics.drawString(this.font, "§7未收物资关窗原样全退", x, y + 95, 0xFFAAAAAA, false);
        }
    }

    private void renderGuidePagination(GuiGraphics graphics, int gx, int gy, int gw, int gh) {
        int py = gy + gh - 15;

        // 左翻页箭头 (8×8)
        if (guidePage > 0) {
            graphics.blit(TEX_DESK, gx + 12, py + 1, 230, 96, 8, 8);
        }

        // 页码指示器 (居中)
        String pageStr = (guidePage + 1) + " / " + TOTAL_GUIDE_PAGES;
        int pw = this.font.width(pageStr);
        graphics.drawString(this.font, pageStr, gx + (gw - pw) / 2, py + 1, 0xFFCCCCCC, false);

        // 右翻页箭头 (8×8)
        if (guidePage < TOTAL_GUIDE_PAGES - 1) {
            graphics.blit(TEX_DESK, gx + gw - 20, py + 1, 238, 96, 8, 8);
        }
    }

    // ── Tooltip 浮窗 ──────────────────────────────────────────────────────────

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);

        int left = this.leftPos;
        int top = this.topPos;

        // 1. 悬停右上角积分预览区 Tooltip
        if (mouseX >= left + 140 && mouseX <= left + 214 && mouseY >= top + 20 && mouseY <= top + 36) {
            renderPointsTooltip(graphics, mouseX, mouseY);
        }

        // 2. 悬停供货行 Tooltip
        if (currentTab == Tab.SUPPLY && traveler != null && mouseX >= left + 64 && mouseX <= left + 214) {
            if (mouseY >= top + 44 && mouseY <= top + 62) {
                renderNeedTooltip(graphics, "财富需求", "收购金锭、绿宝石、钻石与下界合金", traveler.getCurrentWealth(), traveler.getWealthQuota(), previewResult.deltaWealth(), mouseX, mouseY);
            } else if (mouseY >= top + 64 && mouseY <= top + 82) {
                renderNeedTooltip(graphics, "食物需求", "收购各类高营养与高饱食度食品", traveler.getCurrentFood(), traveler.getFoodQuota(), previewResult.deltaFood(), mouseX, mouseY);
            } else if (mouseY >= top + 84 && mouseY <= top + 102) {
                ItemStack sItem = traveler.getSpecialItem();
                String specName = sItem.isEmpty() ? "特需指定物品" : sItem.getHoverName().getString();
                renderNeedTooltip(graphics, "特需货单", "指定收购: " + specName, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), previewResult.deltaSpecial(), mouseX, mouseY);
            }
        }

        // 3. 悬停商店商品卡片 Tooltip
        if (currentTab == Tab.SHOP) {
            List<DisplayTrade> trades = getDisplayTrades();
            int startIndex = scrollRow * 3;
            int endIndex = Math.min(trades.size(), startIndex + 9);

            for (int i = startIndex; i < endIndex; i++) {
                DisplayTrade dt = trades.get(i);
                int idxInPage = i - startIndex;
                int col = idxInPage % 3;
                int row = idxInPage / 3;
                int tileX = left + 8 + col * 65;
                int tileY = top + 42 + row * 32;

                if (mouseX >= tileX && mouseX <= tileX + 62 && mouseY >= tileY && mouseY <= tileY + 29) {
                    List<Component> tooltip = new ArrayList<>(getTooltipFromContainerItem(dt.trade().result()));
                    tooltip.add(Component.empty());
                    tooltip.add(Component.literal("§6单价: §e" + dt.trade().cost() + " 积分 §7| §f库存: §e" + dt.trade().stock()));
                    tooltip.add(Component.literal("§7[左键] 兑换 ×1  |  [Shift+左键] 批量买满"));
                    graphics.renderComponentTooltip(this.font, tooltip, mouseX, mouseY);
                    break;
                }
            }
        }
    }

    private void renderPointsTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        List<Component> list = new ArrayList<>();
        list.add(Component.literal("§6【商队城镇共享积分】"));
        list.add(Component.literal("§f当前共享余额: §e" + menu.getClientPoints() + " 点"));
        list.add(Component.literal("§7· 本聚落及所属联邦子城镇成员共享使用"));
        if (currentTab == Tab.SUPPLY && previewResult.totalPoints() > 0) {
            list.add(Component.empty());
            list.add(Component.literal("§a【预计本次交付】"));
            list.add(Component.literal("§f实得共享积分: §e+" + previewResult.totalPoints() + " 点"));
            list.add(Component.literal("§7基础平价值: " + previewResult.basePoints() + " 点"));
            if (previewResult.totalPoints() > previewResult.basePoints()) {
                list.add(Component.literal("§6行情加成: 享紧缺/紧俏高倍率溢价"));
            } else if (previewResult.totalPoints() < previewResult.basePoints()) {
                list.add(Component.literal("§7行情影响: 因商品过剩按阶梯贬值"));
            }
        }
        graphics.renderComponentTooltip(this.font, list, mouseX, mouseY);
    }

    private void renderNeedTooltip(GuiGraphics graphics, String title, String desc, int cur, int quota, int delta, int mouseX, int mouseY) {
        List<Component> list = new ArrayList<>();
        list.add(Component.literal("§e【" + title + "】"));
        list.add(Component.literal("§7" + desc));
        list.add(Component.literal("§f当前满足度: §b" + cur + " / " + quota));
        if (delta > 0) {
            list.add(Component.literal("§a本次交付增量: +" + delta));
        }
        graphics.renderComponentTooltip(this.font, list, mouseX, mouseY);
    }

    // ── 自定义矩形控件点击、商店购买与滚动处理 ────────────────────────────────

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int left = this.leftPos;
        int top = this.topPos;

        if (button == 0) {
            // 1. 顶部页签点击
            if (mouseX >= left + 6 && mouseX <= left + 62 && mouseY >= top && mouseY <= top + 17) {
                switchTab(Tab.SUPPLY);
                return true;
            }
            if (mouseX >= left + 64 && mouseX <= left + 120 && mouseY >= top && mouseY <= top + 17) {
                switchTab(Tab.SHOP);
                return true;
            }

            // 2. 商店筛选胶囊点击
            if (currentTab == Tab.SHOP && mouseX >= left + 154 && mouseX <= left + 214 && mouseY >= top + 2 && mouseY <= top + 15) {
                filterOnlyAffordable = !filterOnlyAffordable;
                scrollRow = 0;
                playClickSound();
                return true;
            }

            // 3. 左侧 [?] 书签点击
            if (mouseX >= left - 16 && mouseX <= left && mouseY >= top + 20 && mouseY <= top + 38) {
                showGuide = !showGuide;
                hasSeenGuide = true;
                playClickSound();
                return true;
            }

            // 4. 引导板翻页箭头点击
            if (showGuide) {
                int gx = left - 138;
                int gy = top + 16;
                int gw = 122;
                int gh = 136;
                int py = gy + gh - 16;

                if (mouseX >= gx + 8 && mouseX <= gx + 26 && mouseY >= py && mouseY <= py + 12) {
                    if (guidePage > 0) {
                        guidePage--;
                        playClickSound();
                    }
                    return true;
                }
                if (mouseX >= gx + gw - 26 && mouseX <= gx + gw - 8 && mouseY >= py && mouseY <= py + 12) {
                    if (guidePage < TOTAL_GUIDE_PAGES - 1) {
                        guidePage++;
                        playClickSound();
                    }
                    return true;
                }
            }

            // 5. 供货页 [交付] 按钮点击
            if (currentTab == Tab.SUPPLY && mouseX >= left + 29 && mouseX <= left + 83 && mouseY >= top + 114 && mouseY <= top + 134) {
                if (traveler != null && previewResult.hasAnyValid() && previewResult.totalConsumed() > 0) {
                    playClickSound();
                    CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.submitItem(traveler.getId()));
                }
                return true;
            }

            // 6. 商店页 3×3 商品砖块与滚动条点击
            if (currentTab == Tab.SHOP) {
                List<DisplayTrade> trades = getDisplayTrades();
                int startIndex = scrollRow * 3;
                int endIndex = Math.min(trades.size(), startIndex + 9);

                for (int i = startIndex; i < endIndex; i++) {
                    DisplayTrade dt = trades.get(i);
                    int idxInPage = i - startIndex;
                    int col = idxInPage % 3;
                    int row = idxInPage / 3;
                    int tileX = left + 8 + col * 65;
                    int tileY = top + 42 + row * 32;

                    if (mouseX >= tileX && mouseX <= tileX + 62 && mouseY >= tileY && mouseY <= tileY + 29) {
                        executeBuy(dt);
                        return true;
                    }
                }

                if (mouseX >= left + 205 && mouseX <= left + 211 && mouseY >= top + 42 && mouseY <= top + 135) {
                    isDraggingScrollBar = true;
                    return true;
                }
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void executeBuy(DisplayTrade dt) {
        if (dt.trade().stock() <= 0) {
            setToast("该货品已经售罄！");
            return;
        }

        if (menu.getClientPoints() < dt.trade().cost()) {
            setToast("城镇共享积分不足！");
            return;
        }

        if (minecraft != null && minecraft.player != null) {
            int space = TravelerMenu.getInventorySpaceFor(minecraft.player.getInventory(), dt.trade().result());
            if (space <= 0) {
                setToast("背包已满，无法容纳！");
                return;
            }
        }

        boolean isShift = hasShiftDown();
        playClickSound();
        CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.buyTrade(traveler.getId(), dt.originalIndex(), isShift));
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        isDraggingScrollBar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (isDraggingScrollBar && currentTab == Tab.SHOP) {
            int top = this.topPos;
            int totalTrades = getDisplayTrades().size();
            int maxScrollRows = Math.max(0, (totalTrades + 2) / 3 - 3);

            if (maxScrollRows > 0) {
                float relY = (float) (mouseY - (top + 43));
                float ratio = Mth.clamp(relY / 73.0f, 0.0f, 1.0f);
                scrollRow = Math.round(ratio * maxScrollRows);
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (currentTab == Tab.SHOP) {
            int totalTrades = getDisplayTrades().size();
            int maxScrollRows = Math.max(0, (totalTrades + 2) / 3 - 3);
            if (maxScrollRows > 0) {
                scrollRow = Mth.clamp(scrollRow - (int) Math.signum(delta), 0, maxScrollRows);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    // ── 关键防护：覆写 hasClickedOutside 防止抓物点击丢弃 ───────────────────

    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int button) {
        if (mouseX >= guiLeft - 16 && mouseX <= guiLeft && mouseY >= guiTop + 20 && mouseY <= guiTop + 38) {
            return false;
        }
        if (showGuide && mouseX >= guiLeft - 138 && mouseX <= guiLeft - 16 && mouseY >= guiTop + 16 && mouseY <= guiTop + 152) {
            return false;
        }
        if (mouseX >= guiLeft + 6 && mouseX <= guiLeft + 214 && mouseY >= guiTop && mouseY <= guiTop + 16) {
            return false;
        }
        boolean inUpper = mouseX >= guiLeft && mouseX <= guiLeft + this.imageWidth && mouseY >= guiTop + 16 && mouseY <= guiTop + 144;
        boolean inLower = mouseX >= guiLeft + 22 && mouseX <= guiLeft + 198 && mouseY >= guiTop + 152 && mouseY <= guiTop + 242;
        return !inUpper && !inLower;
    }
}
