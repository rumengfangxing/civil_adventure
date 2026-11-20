package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.entity.TravelerEntity;
import civil_adventure.menu.TravelerMenu;
import civil_adventure.network.TravelerSyncPayload;
import civil_adventure.network.TravelerTradePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 远疆商队行商 UI：
 * - 双窗物理分离（中间 8px 镂空）、双页签分流（供货 / 商店）
 * - 所见即所得动态预览（预估增量、虚化呼吸条、无划线清爽积分）
 * - 非阻塞左侧 [?] 引导板（常驻显示、支持 3 页翻页引导完整玩法）
 * - 3×3 离散行步进滚动商店（保留原始下标映射与 Shift 批量兑换）
 */
public class TravelerScreen extends AbstractContainerScreen<TravelerMenu> {

    public enum Tab {
        SUPPLY,
        SHOP
    }

    public record DisplayTrade(TravelerSyncPayload.SyncedTrade trade, int originalIndex) {}

    private final TravelerEntity traveler;
    private Tab currentTab = Tab.SUPPLY;
    private boolean filterOnlyAffordable = false;
    private boolean showGuide = false;

    // 引导板分页状态 (共 3 页分段详解)
    private int guidePage = 0;
    private static final int TOTAL_GUIDE_PAGES = 3;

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

    // 控件引用
    private Button supplyTabBtn;
    private Button shopTabBtn;
    private Button filterBtn;
    private Button guideBtn;
    private Button deliverBtn;

    public TravelerScreen(TravelerMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 220;
        this.imageHeight = 242;
        this.traveler = menu.getTraveler();
    }

    @Override
    protected void init() {
        super.init();
        rebuildWidgets();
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

        // 供货页实时重新计算托盘模拟预估
        refreshSupplyPreview();
    }

    private void refreshSupplyPreview() {
        if (currentTab == Tab.SUPPLY && traveler != null && minecraft != null && minecraft.player != null) {
            previewResult = TravelerMenu.simulateSupply(menu.getInputContainer(), traveler, minecraft.player);
            if (deliverBtn != null) {
                deliverBtn.active = previewResult.hasAnyValid() && previewResult.totalConsumed() > 0;
            }
        }
    }

    public void setToast(String msg) {
        this.toastMsg = msg;
        this.toastTicks = 45;
    }

    public void rebuildWidgets() {
        clearWidgets();
        int left = this.leftPos;
        int top = this.topPos;

        if (traveler == null) return;

        // 1. 顶部外挂页签区 (y = 0 ~ 18)
        // 页签 1: [📦 供货] (x=6, y=0, w=56, h=18)
        supplyTabBtn = Button.builder(Component.literal("📦 供货"), b -> {
            switchTab(Tab.SUPPLY);
        }).bounds(left + 6, top, 56, 18).build();
        addRenderableWidget(supplyTabBtn);

        // 页签 2: [🛒 商店] (x=64, y=0, w=56, h=18)
        shopTabBtn = Button.builder(Component.literal("🛒 商店"), b -> {
            switchTab(Tab.SHOP);
        }).bounds(left + 64, top, 56, 18).build();
        addRenderableWidget(shopTabBtn);

        // 商店筛选开关: [全部 | 可买] (x=154, y=2, w=60, h=13)
        if (currentTab == Tab.SHOP) {
            String filterLabel = filterOnlyAffordable ? "§a[仅可买]" : "§7[全部]";
            filterBtn = Button.builder(Component.literal(filterLabel), b -> {
                filterOnlyAffordable = !filterOnlyAffordable;
                scrollRow = 0;
                rebuildWidgets();
            }).bounds(left + 154, top + 2, 60, 13).build();
            addRenderableWidget(filterBtn);
        }

        // 2. 左侧外挂 [?] 引导按钮 (x=-16, y=20, w=16, h=18)
        guideBtn = Button.builder(Component.literal("?"), b -> {
            showGuide = !showGuide;
        }).bounds(left - 16, top + 20, 16, 18).build();
        addRenderableWidget(guideBtn);

        // 3. 供货页交付按钮 (x=29, y=114, w=54, h=20)
        if (currentTab == Tab.SUPPLY) {
            deliverBtn = Button.builder(Component.literal("◀ 交付"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.submitItem(traveler.getId()));
            }).bounds(left + 29, top + 114, 54, 20).build();
            deliverBtn.active = previewResult.hasAnyValid() && previewResult.totalConsumed() > 0;
            addRenderableWidget(deliverBtn);
        }

        // 切换或重建时立即零延迟刷新预估
        refreshSupplyPreview();
    }

    private void switchTab(Tab tab) {
        if (this.currentTab != tab) {
            this.currentTab = tab;
            menu.setTab(tab == Tab.SUPPLY ? TravelerMenu.Tab.SUPPLY : TravelerMenu.Tab.SHOP);
            CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.switchTab(traveler.getId(), tab.ordinal()));
            scrollRow = 0;
            hoveredTradeIndex = -1;
            rebuildWidgets();
        }
    }

    // ── 商店筛选与原始下标映射 ───────────────────────────────────────────────

    private List<DisplayTrade> getDisplayTrades() {
        List<DisplayTrade> list = new ArrayList<>();
        List<TravelerSyncPayload.SyncedTrade> rawTrades = menu.getClientTrades();

        // 客户端 fallback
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

        // 筛选：仅看可买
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

    // ── 渲染背景双窗与各区底板 ────────────────────────────────────────────────

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 1. 上方主交易台底板 (x=0, y=16, w=220, h=128)
        drawBeveledBox(graphics, left, top + 16, 220, 128, 0xFF2A2623, 0xFF4A433D, 0xFF141210);

        // 2. 下方独立玩家背包底板 (x=22, y=152, w=176, h=90)
        drawBeveledBox(graphics, left + 22, top + 152, 176, 90, 0xFF2A2623, 0xFF4A433D, 0xFF141210);

        // 3. 玩家背包槽位边框底槽 (x = 29 + col * 18, y = 159 + row * 18; 快捷栏 y = 217)
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 9; ++c) {
                drawRecessedSlot(graphics, left + 29 + c * 18, top + 159 + r * 18);
            }
        }
        for (int c = 0; c < 9; ++c) {
            drawRecessedSlot(graphics, left + 29 + c * 18, top + 217);
        }

        // 4. 公共顶栏底部分割线 (y = 38)
        graphics.fill(left + 6, top + 38, left + 214, top + 39, 0xFF141210);
        graphics.fill(left + 6, top + 39, left + 214, top + 40, 0xFF3D3732);

        // 5. 页签融合连通绘制
        if (currentTab == Tab.SUPPLY) {
            graphics.fill(left + 7, top + 16, left + 61, top + 18, 0xFF2A2623);
        } else {
            graphics.fill(left + 65, top + 16, left + 119, top + 18, 0xFF2A2623);
        }

        // 商店页签未选中且有可买商品时，点亮金色 4x4 提示点 (x=114, y=2)
        if (currentTab != Tab.SHOP && hasAffordableInStockItem()) {
            graphics.fill(left + 114, top + 2, left + 118, top + 6, 0xFFFFD75E);
            graphics.fill(left + 115, top + 3, left + 117, top + 5, 0xFFFFAA00);
        }

        // 6. 根据当前页签渲染专属内容区
        if (currentTab == Tab.SUPPLY) {
            renderSupplyContentBg(graphics, mouseX, mouseY);
        } else {
            renderShopContentBg(graphics, mouseX, mouseY);
        }

        // 7. 渲染左侧展开的独立说明板 (x=-138, y=16, w=122, h=136)
        if (showGuide) {
            int gx = left - 138;
            int gy = top + 16;
            int gw = 122;
            int gh = 136;
            drawBeveledBox(graphics, gx, gy, gw, gh, 0xFF221F1C, 0xFF4A433D, 0xFF141210);

            // 顶部分割线
            graphics.fill(gx + 4, gy + 16, gx + gw - 4, gy + 17, 0xFF141210);
            graphics.fill(gx + 4, gy + 17, gx + gw - 4, gy + 18, 0xFF352F2B);

            // 底部分割线
            graphics.fill(gx + 4, gy + gh - 20, gx + gw - 4, gy + gh - 19, 0xFF141210);
            graphics.fill(gx + 4, gy + gh - 19, gx + gw - 4, gy + gh - 18, 0xFF352F2B);

            // 常驻渲染当前页引导文案（无需光标悬停即清晰可见！）
            renderGuidePageContent(graphics, gx + 6, gy + 4, guidePage);

            // 底部翻页控制器
            renderGuidePagination(graphics, gx, gy, gw, gh, mouseX, mouseY);
        }
    }

    private void renderSupplyContentBg(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 3.1 左侧 NPC 立绘凹槽底框 (x=8, y=43, w=50, h=62)
        drawRecessedWell(graphics, left + 8, top + 43, 50, 62);

        // 渲染 3D 实体模型（彻底消除头顶浮动 NameTag 文字）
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

        // 右侧 3 条需求进度条底槽与呼吸虚化预估条 (x=106, w=52, h=8)
        if (traveler != null) {
            renderNeedBar(graphics, left + 106, top + 49, 52, 8, traveler.getCurrentWealth(), traveler.getWealthQuota(), previewResult.deltaWealth(), 0xFFFFD700);
            renderNeedBar(graphics, left + 106, top + 69, 52, 8, traveler.getCurrentFood(), traveler.getFoodQuota(), previewResult.deltaFood(), 0xFF55FF55);
            renderNeedBar(graphics, left + 106, top + 89, 52, 8, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), previewResult.deltaSpecial(), 0xFFCC66FF);
        }

        // 3.2 下半区：独立交货托盘底色 (x=8, y=110, w=204, h=27)
        drawRecessedWell(graphics, left + 8, top + 110, 204, 27);

        // 5 格提交槽位 (x = 93 + i * 20, y = 115, 18x18)
        for (int i = 0; i < 5; i++) {
            int slotX = left + 93 + i * 20;
            int slotY = top + 115;
            drawRecessedSlot(graphics, slotX, slotY);

            // 单格实时防呆染色与小红叉反馈
            ItemStack stackInSlot = menu.getInputContainer().getItem(i);
            if (!stackInSlot.isEmpty()) {
                if (previewResult.slotRejected()[i]) {
                    // 无效物品或超 200% 拒收：淡红底色 + 右上角小叉
                    graphics.fill(slotX + 1, slotY + 1, slotX + 17, slotY + 17, 0x44FF3333);
                    graphics.drawString(this.font, "✕", slotX + 11, slotY + 1, 0xFFFF3333, false);
                } else if (previewResult.slotDepreciated()[i]) {
                    // 100%~200% 贬值区：淡橙半透明内框
                    graphics.fill(slotX + 1, slotY + 1, slotX + 17, slotY + 17, 0x33FFAA00);
                } else if (previewResult.slotValid()[i]) {
                    // 高倍率正常区：淡绿半透明内框
                    graphics.fill(slotX + 1, slotY + 1, slotX + 17, slotY + 17, 0x3355FF55);
                }
            }
        }
    }

    private void renderNeedBar(GuiGraphics graphics, int x, int y, int width, int height, int cur, int quota, int delta, int baseColor) {
        // 底槽
        graphics.fill(x, y, x + width, y + height, 0xFF181513);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, 0xFF24201D);

        if (quota <= 0) return;

        double curRatio = Math.min(2.0, (double) cur / quota);
        int curWidth = (int) Math.round((curRatio / 2.0) * (width - 2));

        // 1. 实心层
        if (curWidth > 0) {
            int fillBaseWidth = Math.min(curWidth, (width - 2) / 2);
            graphics.fill(x + 1, y + 1, x + 1 + fillBaseWidth, y + height - 1, baseColor);

            // 100%~200% 溢出叠加琥珀橙色
            if (curWidth > (width - 2) / 2) {
                graphics.fill(x + 1 + (width - 2) / 2, y + 1, x + 1 + curWidth, y + height - 1, 0xFFE68A00);
            }
        }

        // 2. 虚化预估条 (Ghost Bar)：半透明呼吸闪烁 (alpha 0.45 ~ 0.75)
        if (delta > 0) {
            double nextRatio = Math.min(2.0, (double) (cur + delta) / quota);
            int nextWidth = (int) Math.round((nextRatio / 2.0) * (width - 2));
            int ghostStart = Math.min(curWidth, width - 2);
            int ghostEnd = Math.min(nextWidth, width - 2);

            if (ghostEnd > ghostStart) {
                float alpha = 0.45f + 0.30f * (0.5f + 0.5f * (float) Math.sin(animTick * 0.18f));
                int alphaInt = ((int) (alpha * 255.0f)) << 24;
                int ghostColor = alphaInt | (cur + delta > quota ? 0x00FFAA00 : 0x0055FF55);
                graphics.fill(x + 1 + ghostStart, y + 1, x + 1 + ghostEnd, y + height - 1, ghostColor);
            }
        }

        // 100% 平衡线标尺
        int markX = x + width / 2;
        graphics.fill(markX, y, markX + 1, y + height, 0xFFFFFFFF);
    }

    private void renderShopContentBg(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        List<DisplayTrade> trades = getDisplayTrades();
        int totalTrades = trades.size();
        int maxScrollRows = Math.max(0, (totalTrades + 2) / 3 - 3);
        if (scrollRow > maxScrollRows) scrollRow = maxScrollRows;
        if (scrollRow < 0) scrollRow = 0;

        // 4.2 3×3 商品网格 (x=8, y=42, 62×29 px)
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

            // 砖块底色与边框状态分层
            int bgColor = !inStock ? 0xFF181615 : (!canAfford ? 0xFF201D1B : (isHovered ? 0xFF352F2B : 0xFF26221F));
            int borderColor = isHovered && inStock && canAfford ? 0xFFFFD75E : 0xFF141210;

            drawBeveledBox(graphics, tileX, tileY, 62, 29, bgColor, 0xFF4A433D, borderColor);

            // 左侧商品图标 (tileX + 5, tileY + 6)
            graphics.renderItem(dt.trade().result(), tileX + 5, tileY + 6);
            graphics.renderItemDecorations(this.font, dt.trade().result(), tileX + 5, tileY + 6);

            // 右上价格与右下库存文本
            String priceStr = "🪙 " + dt.trade().cost();
            int priceColor = canAfford ? 0xFFFFD75E : 0xFFFF5555;
            graphics.drawString(this.font, priceStr, tileX + 24, tileY + 5, priceColor, false);

            String stockStr = inStock ? "余 " + dt.trade().stock() : "售罄";
            int stockColor = inStock ? 0xFFAAAAAA : 0xFFFF5555;
            graphics.drawString(this.font, stockStr, tileX + 24, tileY + 16, stockColor, false);
        }

        // 4.3 离散行步进滚动条 (x=205, y=42, w=6, h=93)
        graphics.fill(left + 205, top + 42, left + 211, top + 135, 0xFF141210);
        graphics.fill(left + 206, top + 43, left + 210, top + 134, 0xFF1D1A18);

        if (maxScrollRows > 0) {
            int trackH = 91;
            int thumbH = Math.max(16, trackH / (maxScrollRows + 1));
            int thumbY = top + 43 + (int) (((float) scrollRow / maxScrollRows) * (trackH - thumbH));
            graphics.fill(left + 206, thumbY, left + 210, thumbY + thumbH, 0xFF4A433D);
            graphics.fill(left + 206, thumbY, left + 209, thumbY + thumbH - 1, 0xFF706760);
        } else {
            // 商品不足 9 个时滑块锁定
            graphics.fill(left + 206, top + 43, left + 210, top + 134, 0xFF2A2623);
        }
    }

    // ── 渲染文本、动态积分预览与 Tooltip ──────────────────────────────────────

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        if (traveler == null) return;

        // 1. 公共顶栏 (y = 20 ~ 37)
        // 左侧 NPC 标题（绝不做大满贯文字/图标提示）
        graphics.drawString(this.font, traveler.getDisplayName().getString(), 8, 25, 0xFFE0D8D0, false);

        // 右侧可用积分动态预览区 (废除划线杠掉数字，清爽显示增量与标签)
        renderDynamicPointsPreview(graphics);

        // 2. 供货页文本渲染
        if (currentTab == Tab.SUPPLY) {
            renderSupplyLabels(graphics);
        }

        // 3. 即时 Toast 提示渲染 (例如满包拦截提示)
        if (toastTicks > 0 && toastMsg != null) {
            int tw = this.font.width(toastMsg);
            int tx = (this.imageWidth - tw) / 2;
            graphics.fill(tx - 3, 134, tx + tw + 3, 146, 0xEE141210);
            graphics.drawString(this.font, toastMsg, tx, 136, 0xFFFF5555, false);
        }
    }

    private void renderDynamicPointsPreview(GuiGraphics graphics) {
        int curPts = menu.getClientPoints();
        String baseStr = "🪙 " + curPts;

        if (currentTab == Tab.SUPPLY && previewResult.totalPoints() > 0) {
            int add = previewResult.totalPoints();
            int base = previewResult.basePoints();

            if (add == base) {
                // 平价收购：绿色增量
                String full = baseStr + "  §a+" + add;
                graphics.drawString(this.font, full, 212 - this.font.width(full), 25, 0xFFFFFFFF, false);
            } else if (add > base) {
                // 溢价收购：亮绿增量与溢价标记 (不划线杠掉数字)
                String full = baseStr + "  §a+" + add + " §6(溢价)";
                graphics.drawString(this.font, full, 212 - this.font.width(full), 25, 0xFFFFFFFF, false);
            } else {
                // 饱和贬值：橙黄增量与贬值标记
                String full = baseStr + "  §6+" + add + " §7(贬值)";
                graphics.drawString(this.font, full, 212 - this.font.width(full), 25, 0xFFFFFFFF, false);
            }
        } else if (currentTab == Tab.SHOP && hoveredTradeIndex >= 0) {
            // 商店悬停商品：预览扣分 (O(1) 直接下标访问，杜绝 record 值匹配碰撞)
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
                String decStr = (canAfford ? "§e -" : "§c -") + cost;
                String full = baseStr + decStr;
                graphics.drawString(this.font, full, 212 - this.font.width(baseStr + " -" + cost), 25, 0xFFFFFFFF, false);
            } else {
                graphics.drawString(this.font, baseStr, 212 - this.font.width(baseStr), 25, 0xFFFFD75E, false);
            }
        } else {
            graphics.drawString(this.font, baseStr, 212 - this.font.width(baseStr), 25, 0xFFFFD75E, false);
        }
    }

    private void renderSupplyLabels(GuiGraphics graphics) {
        if (traveler == null) return;

        // 3 条需求行 (财富 / 食物 / 特需)
        renderNeedRowLabels(graphics, 0, traveler.getCurrentWealth(), traveler.getWealthQuota(), previewResult.deltaWealth());
        renderNeedRowLabels(graphics, 1, traveler.getCurrentFood(), traveler.getFoodQuota(), previewResult.deltaFood());
        renderNeedRowLabels(graphics, 2, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), previewResult.deltaSpecial());
    }

    private void renderNeedRowLabels(GuiGraphics graphics, int rowIdx, int cur, int quota, int delta) {
        int rowY = 44 + rowIdx * 20;

        // 1. 类别物品图标 (x=64, w=16)
        ItemStack iconStack = rowIdx == 0 ? new ItemStack(Items.EMERALD)
                : (rowIdx == 1 ? new ItemStack(Items.BREAD) : traveler.getSpecialItem());
        if (iconStack.isEmpty()) iconStack = new ItemStack(Items.COMPASS);
        graphics.renderItem(iconStack, 64, rowY);

        // 2. 2 字行情词 (x=82, w=22)
        String term = TravelerEntity.getMarketTerm(cur, quota);
        int termColor = TravelerEntity.getMarketTermColor(cur, quota);
        graphics.drawString(this.font, term, 83, rowY + 5, termColor, false);

        // 3. 数值增量读数 (x=161, w=52)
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

    // ── 引导板内容分段渲染（共 3 页全貌） ────────────────────────────────────

    private void renderGuidePageContent(GuiGraphics graphics, int x, int y, int page) {
        if (page == 0) {
            // 第 1 页：商队供货基础
            graphics.drawString(this.font, "§6【1. 供货基础】", x, y, 0xFFE0D8D0, false);
            graphics.drawString(this.font, "§e商队逗留: §71天(20分)", x, y + 15, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7漫步城镇周边，带来", x, y + 26, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7稀有货品与收购清单。", x, y + 36, 0xFFAAAAAA, false);

            graphics.drawString(this.font, "§e物资投入与交付:", x, y + 50, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7· 5格托盘支持任意混放", x, y + 61, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 💰 财富: 贵金属折价", x, y + 71, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 🍖 食物: 饱食度换算", x, y + 81, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 🔮 特需: 行商急需品", x, y + 91, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 交付累积城镇共享积分", x, y + 101, 0xFFAAAAAA, false);
        } else if (page == 1) {
            // 第 2 页：弹性行情与汇率
            graphics.drawString(this.font, "§6【2. 供求弹性行情】", x, y, 0xFFE0D8D0, false);
            graphics.drawString(this.font, "§e浮动倍率机制:", x, y + 15, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§a· 紧缺/紧俏: §f1.5~3x 溢价", x, y + 26, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 平稳区间: §f1.0x 正常平价", x, y + 36, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§6· 过剩贬值: §f0.5~0.8x 压价", x, y + 46, 0xFFAAAAAA, false);

            graphics.drawString(this.font, "§e饱和上限与安全退还:", x, y + 60, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§c· 需求达200%后拒收!", x, y + 71, 0xFFFF5555, false);
            graphics.drawString(this.font, "§7· 饱和货物绝不乱扣", x, y + 81, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 未收物资关窗原样全退", x, y + 91, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 虚化呼吸条预览落点", x, y + 101, 0xFFAAAAAA, false);
        } else {
            // 第 3 页：商店兑换与联邦大满贯
            graphics.drawString(this.font, "§6【3. 商店与大满贯】", x, y, 0xFFE0D8D0, false);
            graphics.drawString(this.font, "§e商店快捷兑换:", x, y + 14, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7· 共享积分兑换珍贵物资", x, y + 25, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· 城镇/子城镇成员共享", x, y + 35, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· [左键] 兑换 1 份", x, y + 45, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§7· [Shift+左键] 批量买满", x, y + 55, 0xFFAAAAAA, false);

            graphics.drawString(this.font, "§e联邦声望与大满贯:", x, y + 68, 0xFFFFD75E, false);
            graphics.drawString(this.font, "§7· 交货 10:1 注入城镇声望", x, y + 78, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§6· 三项喂满达成【大满贯】!", x, y + 88, 0xFFFFAA00, false);
            graphics.drawString(this.font, "§7  全城暴涨+100声望得信物", x, y + 98, 0xFFAAAAAA, false);
            graphics.drawString(this.font, "§c· ⚠️ 境内遇害暴扣100声望", x, y + 108, 0xFFFF5555, false);
        }
    }

    private void renderGuidePagination(GuiGraphics graphics, int gx, int gy, int gw, int gh, int mouseX, int mouseY) {
        int py = gy + gh - 16;

        // ◀ 按钮 (gx + 8, py, 16, 12)
        boolean prevHover = mouseX >= gx + 8 && mouseX <= gx + 24 && mouseY >= py && mouseY <= py + 12;
        boolean prevActive = guidePage > 0;
        int prevBg = prevHover && prevActive ? 0xFF4A433D : 0xFF1C1917;
        drawBeveledBox(graphics, gx + 8, py, 16, 12, prevBg, 0xFF4A433D, 0xFF141210);
        graphics.drawString(this.font, "◀", gx + 13, py + 2, prevActive ? 0xFFFFFFFF : 0xFF555555, false);

        // 页码指示器 (居中)
        String pageStr = (guidePage + 1) + " / " + TOTAL_GUIDE_PAGES;
        int pw = this.font.width(pageStr);
        graphics.drawString(this.font, pageStr, gx + (gw - pw) / 2, py + 2, 0xFFAAAAAA, false);

        // ▶ 按钮 (gx + gw - 24, py, 16, 12)
        boolean nextHover = mouseX >= gx + gw - 24 && mouseX <= gx + gw - 8 && mouseY >= py && mouseY <= py + 12;
        boolean nextActive = guidePage < TOTAL_GUIDE_PAGES - 1;
        int nextBg = nextHover && nextActive ? 0xFF4A433D : 0xFF1C1917;
        drawBeveledBox(graphics, gx + gw - 24, py, 16, 12, nextBg, 0xFF4A433D, 0xFF141210);
        graphics.drawString(this.font, "▶", gx + gw - 19, py + 2, nextActive ? 0xFFFFFFFF : 0xFF555555, false);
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

        // 3. 悬停商店商品卡片 Tooltip（附带左键/Shift 提示）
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
                    tooltip.add(Component.literal("§6🪙 单价: §e" + dt.trade().cost() + " 积分 §7| §f库存: §e" + dt.trade().stock()));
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
        list.add(Component.literal("§f当前共享余额: §e" + menu.getClientPoints() + " 🪙"));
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
        list.add(Component.literal("§f满足进度: " + cur + " / " + quota + (delta > 0 ? " §a(+" + delta + ")" : "")));
        list.add(Component.literal("§f行情评估: " + TravelerEntity.getMarketTerm(cur, quota)));
        graphics.renderComponentTooltip(this.font, list, mouseX, mouseY);
    }

    // ── 鼠标点击、快捷键与滚动处理 ──────────────────────────────────────────

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int left = this.leftPos;
        int top = this.topPos;

        // 1. 引导板翻页控制点击
        if (showGuide && button == 0) {
            int gx = left - 138;
            int gy = top + 16;
            int gw = 122;
            int gh = 136;
            int py = gy + gh - 16;

            // ◀ 按钮
            if (mouseX >= gx + 8 && mouseX <= gx + 24 && mouseY >= py && mouseY <= py + 12) {
                if (guidePage > 0) {
                    guidePage--;
                    if (minecraft != null) {
                        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    }
                }
                return true;
            }

            // ▶ 按钮
            if (mouseX >= gx + gw - 24 && mouseX <= gx + gw - 8 && mouseY >= py && mouseY <= py + 12) {
                if (guidePage < TOTAL_GUIDE_PAGES - 1) {
                    guidePage++;
                    if (minecraft != null) {
                        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    }
                }
                return true;
            }
        }

        // 2. 商店商品卡片点击购买
        if (currentTab == Tab.SHOP && button == 0) {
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

            // 滚动条轨道点击
            if (mouseX >= left + 205 && mouseX <= left + 211 && mouseY >= top + 42 && mouseY <= top + 135) {
                isDraggingScrollBar = true;
                return true;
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
            setToast("可用积分不足！");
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
            int left = this.leftPos;
            int top = this.topPos;
            int totalTrades = getDisplayTrades().size();
            int maxScrollRows = Math.max(0, (totalTrades + 2) / 3 - 3);

            if (maxScrollRows > 0) {
                float relY = (float) (mouseY - (top + 43));
                float ratio = Mth.clamp(relY / 75.0f, 0.0f, 1.0f);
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
        // 1. 左侧书签 [?] 区域 (x = -16 ~ 0, y = 20 ~ 38)
        if (mouseX >= guiLeft - 16 && mouseX <= guiLeft && mouseY >= guiTop + 20 && mouseY <= guiTop + 38) {
            return false;
        }

        // 2. 左侧展开的侧边引导板区域 (x = -138 ~ -16, y = 16 ~ 152)
        if (showGuide && mouseX >= guiLeft - 138 && mouseX <= guiLeft - 16 && mouseY >= guiTop + 16 && mouseY <= guiTop + 152) {
            return false;
        }

        // 3. 顶部页签区域 (y = 0 ~ 16)
        if (mouseX >= guiLeft + 6 && mouseX <= guiLeft + 214 && mouseY >= guiTop && mouseY <= guiTop + 16) {
            return false;
        }

        // 4. 上方商队交易台 (x = 0 ~ 220, y = 16 ~ 144)
        boolean inUpper = mouseX >= guiLeft && mouseX <= guiLeft + this.imageWidth && mouseY >= guiTop + 16 && mouseY <= guiTop + 144;

        // 5. 下方独立玩家背包 (x = 22 ~ 198, y = 152 ~ 242)
        boolean inLower = mouseX >= guiLeft + 22 && mouseX <= guiLeft + 198 && mouseY >= guiTop + 152 && mouseY <= guiTop + 242;

        return !inUpper && !inLower;
    }

    // ── 像素风格几何立体边框辅助绘制 ─────────────────────────────────────────

    private void drawBeveledBox(GuiGraphics graphics, int x, int y, int w, int h, int bg, int light, int shadow) {
        graphics.fill(x, y, x + w, y + h, shadow);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        // 上边与左边 1px 亮条
        graphics.fill(x + 1, y + 1, x + w - 1, y + 2, light);
        graphics.fill(x + 1, y + 1, x + 2, y + h - 1, light);
    }

    private void drawRecessedWell(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, 0xFF141210);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF1C1917);
        // 顶部与左侧内阴影
        graphics.fill(x + 1, y + 1, x + w - 1, y + 2, 0xFF100E0D);
        graphics.fill(x + 1, y + 1, x + 2, y + h - 1, 0xFF100E0D);
        // 底部与右侧反光微亮边
        graphics.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, 0xFF352F2B);
        graphics.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, 0xFF352F2B);
    }

    private void drawRecessedSlot(GuiGraphics graphics, int x, int y) {
        graphics.fill(x, y, x + 18, y + 18, 0xFF141210);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF181513);
        // 凹槽光影
        graphics.fill(x + 1, y + 1, x + 17, y + 2, 0xFF100E0D);
        graphics.fill(x + 1, y + 1, x + 2, y + 17, 0xFF100E0D);
        graphics.fill(x + 1, y + 16, x + 17, y + 17, 0xFF352F2B);
        graphics.fill(x + 16, y + 1, x + 17, y + 17, 0xFF352F2B);
    }
}
