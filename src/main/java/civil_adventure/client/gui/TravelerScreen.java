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
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 远方旅客弹性供需 3D 沉浸式交互 GUI：
 * - 左侧：3D 人形角色模型与三大需求进度条（财富、食物、特需）
 * - 右侧主区：宽敞的货品陈列阁（支持卡片展示与翻页）、物资提交槽与标准背包
 */
public class TravelerScreen extends AbstractContainerScreen<TravelerMenu> {

    private final TravelerEntity traveler;
    private int page = 0;
    private static final int ITEMS_PER_PAGE = 4;

    public TravelerScreen(TravelerMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 300;
        this.imageHeight = 224;
        this.traveler = menu.getTraveler();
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

        if (traveler == null) return;

        // 提交物资按钮 (与 inputSlot 相邻)
        addRenderableWidget(Button.builder(Component.literal("提交物资"), b -> {
            CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.submitItem(traveler.getId()));
        }).bounds(left + 144, top + 113, 56, 18).build());

        // 读取同步的货品清单（优先读 menu.getClientTrades() 副本，避免污染菜单状态）
        List<TravelerSyncPayload.SyncedTrade> trades = new ArrayList<>(menu.getClientTrades());
        if (trades.isEmpty() && traveler != null) {
            // 客户端备选 fallback（单机直连）
            for (TravelerEntity.ActiveTrade at : traveler.getActiveTrades()) {
                trades.add(new TravelerSyncPayload.SyncedTrade(at.result(), at.cost(), at.stock()));
            }
        }

        int totalTrades = trades.size();
        int maxPages = Math.max(1, (totalTrades + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        if (page >= maxPages) page = maxPages - 1;
        if (page < 0) page = 0;

        // 翻页按钮 (位于商品阁底部)
        if (maxPages > 1) {
            Button prevBtn = Button.builder(Component.literal("◀"), b -> {
                if (page > 0) {
                    page--;
                    rebuildWidgets();
                }
            }).bounds(left + 160, top + 94, 18, 14).build();
            prevBtn.active = page > 0;
            addRenderableWidget(prevBtn);

            Button nextBtn = Button.builder(Component.literal("▶"), b -> {
                if (page < maxPages - 1) {
                    page++;
                    rebuildWidgets();
                }
            }).bounds(left + 230, top + 94, 18, 14).build();
            nextBtn.active = page < maxPages - 1;
            addRenderableWidget(nextBtn);
        }

        // 商品兑换卡片按钮 (2x2 布局)
        int startIndex = page * ITEMS_PER_PAGE;
        int endIndex = Math.min(totalTrades, startIndex + ITEMS_PER_PAGE);

        for (int i = startIndex; i < endIndex; i++) {
            int tradeIdx = i;
            TravelerSyncPayload.SyncedTrade tr = trades.get(i);
            int idxInPage = i - startIndex;

            int col = idxInPage % 2;
            int row = idxInPage / 2;

            int cardX = left + 118 + col * 88;
            int cardY = top + 26 + row * 34;

            boolean canAfford = menu.getClientPoints() >= tr.cost() && tr.stock() > 0;

            Button buyBtn = Button.builder(Component.literal("兑换"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.buyTrade(traveler.getId(), tradeIdx));
            }).bounds(cardX + 50, cardY + 7, 32, 18).build();
            buyBtn.active = canAfford;
            addRenderableWidget(buyBtn);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 大理石科技深色底框
        graphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEE1E2124);
        graphics.fill(left + 2, top + 2, left + imageWidth - 2, top + imageHeight - 2, 0xEE2B2D31);

        // 顶部状态栏底框
        graphics.fill(left + 6, top + 6, left + imageWidth - 6, top + 22, 0xEE18191C);

        // 左侧栏整体底框 (包含 3D 模型与需求刻度)
        graphics.fill(left + 8, top + 24, left + 112, top + imageHeight - 8, 0xEE1D1F23);
        // 3D 模型展台高亮底框
        graphics.fill(left + 10, top + 26, left + 110, top + 82, 0xEE151619);

        // 渲染 3D 人形旅客动态模型
        if (traveler != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics,
                    left + 60,
                    top + 76,
                    28,
                    (float) (left + 60) - mouseX,
                    (float) (top + 45) - mouseY,
                    traveler
            );
        }

        // 渲染左侧三大需求进度条底槽与填充
        if (traveler != null) {
            renderNeedBar(graphics, left + 12, top + 96, 96, 5, traveler.getCurrentWealth(), traveler.getWealthQuota(), 0xFFFFD700);
            renderNeedBar(graphics, left + 12, top + 116, 96, 5, traveler.getCurrentFood(), traveler.getFoodQuota(), 0xFF55FF55);
            renderNeedBar(graphics, left + 12, top + 136, 96, 5, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), 0xFFFF55FF);
        }

        // 左下角大满贯说明小贴士底框
        graphics.fill(left + 10, top + 154, left + 110, top + 216, 0xEE151619);

        // 右侧商品阁陈列大底框
        graphics.fill(left + 116, top + 24, left + imageWidth - 8, top + 92, 0xEE18191C);

        // 绘制当前页的 2x2 商品卡片底槽
        List<TravelerSyncPayload.SyncedTrade> trades = menu.getClientTrades();
        int totalTrades = trades.size();
        int startIndex = page * ITEMS_PER_PAGE;
        int endIndex = Math.min(totalTrades, startIndex + ITEMS_PER_PAGE);

        for (int i = startIndex; i < endIndex; i++) {
            int idxInPage = i - startIndex;
            int col = idxInPage % 2;
            int row = idxInPage / 2;
            int cardX = left + 118 + col * 88;
            int cardY = top + 26 + row * 34;

            graphics.fill(cardX, cardY, cardX + 85, cardY + 31, 0xEE23252A);
            graphics.fill(cardX + 1, cardY + 1, cardX + 84, cardY + 30, 0xEE2A2C32);
        }

        // 中间物资提交槽位高亮框
        graphics.fill(left + 122, top + 113, left + 140, top + 131, 0xFF444444);
        graphics.fill(left + 123, top + 114, left + 139, top + 130, 0xFF181818);

        // 背包与快捷栏槽位高亮底框
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 9; ++c) {
                graphics.fill(left + 122 + c * 18, top + 139 + r * 18, left + 122 + c * 18 + 18, top + 139 + r * 18 + 18, 0x33000000);
            }
        }
        for (int c = 0; c < 9; ++c) {
            graphics.fill(left + 122 + c * 18, top + 197, left + 122 + c * 18 + 18, top + 197 + 18, 0x33000000);
        }
    }

    private void renderNeedBar(GuiGraphics graphics, int x, int y, int width, int height, int cur, int quota, int color) {
        graphics.fill(x, y, x + width, y + height, 0xFF111111);
        if (quota > 0) {
            double ratio = Math.min(2.0, (double) cur / quota);
            int fillWidth = (int) Math.round((ratio / 2.0) * width); // 200% 为满槽
            graphics.fill(x, y, x + fillWidth, y + height, color);
            // 100% 平衡线标尺
            int markX = x + width / 2;
            graphics.fill(markX, y - 1, markX + 1, y + height + 1, 0xFFFFFFFF);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        if (traveler == null) return;

        // 顶部标题
        if (menu.isClientCompletedTriple() || traveler.isCompletedTriple()) {
            graphics.drawString(this.font, "§6★ 盛大贸易大满贯达成！享有全城声望尊荣 ★", 10, 8, 0xFFCC00);
        } else {
            graphics.drawString(this.font, "§e" + traveler.getDisplayName().getString(), 10, 8, 0xFFFFFF);
        }

        // 剩余逗留时间
        int secs = traveler.getRemainingTicks() / 20;
        int mins = secs / 60;
        graphics.drawString(this.font, "§7⏳ " + String.format("%02d:%02d", mins, secs % 60), 250, 8, 0xAAAAAA);

        // ── 左侧面板文本 ──
        // 三大需求标签与浮动倍率
        double wMul = TravelerEntity.getMultiplier(traveler.getCurrentWealth(), traveler.getWealthQuota());
        graphics.drawString(this.font, "§e💰 财富: " + traveler.getCurrentWealth() + "/" + traveler.getWealthQuota(), 12, 86, 0xFFD700);
        graphics.drawString(this.font, TravelerEntity.getMultiplierBadge(wMul), 60, 86, 0xFFFFFF);

        double fMul = TravelerEntity.getMultiplier(traveler.getCurrentFood(), traveler.getFoodQuota());
        graphics.drawString(this.font, "§a🍖 食物: " + traveler.getCurrentFood() + "/" + traveler.getFoodQuota(), 12, 106, 0x55FF55);
        graphics.drawString(this.font, TravelerEntity.getMultiplierBadge(fMul), 60, 106, 0xFFFFFF);

        double sMul = TravelerEntity.getMultiplier(traveler.getCurrentSpecial(), traveler.getSpecialQuota());
        ItemStack sItem = traveler.getSpecialItem();
        String sName = sItem.isEmpty() ? "特需" : sItem.getHoverName().getString();
        if (sName.length() > 5) sName = sName.substring(0, 4) + "…";
        graphics.drawString(this.font, "§d🔮 " + sName + ": " + traveler.getCurrentSpecial() + "/" + traveler.getSpecialQuota(), 12, 126, 0xFF55FF);
        graphics.drawString(this.font, TravelerEntity.getMultiplierBadge(sMul), 60, 126, 0xFFFFFF);

        // 左下角大满贯提示
        graphics.drawString(this.font, "§6★ 贸易大满贯 ★", 16, 160, 0xFFAA00);
        graphics.drawString(this.font, "§7全喂满达到 100%", 16, 174, 0x888888);
        graphics.drawString(this.font, "§7奖励声望 +100", 16, 186, 0x888888);
        graphics.drawString(this.font, "§7并颁发欢呼信物", 16, 198, 0x888888);

        // ── 右侧面板文本 ──
        List<TravelerSyncPayload.SyncedTrade> trades = menu.getClientTrades();
        int totalTrades = trades.size();
        int maxPages = Math.max(1, (totalTrades + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);

        int startIndex = page * ITEMS_PER_PAGE;
        int endIndex = Math.min(totalTrades, startIndex + ITEMS_PER_PAGE);

        // 渲染商品卡片内容
        for (int i = startIndex; i < endIndex; i++) {
            TravelerSyncPayload.SyncedTrade tr = trades.get(i);
            int idxInPage = i - startIndex;
            int col = idxInPage % 2;
            int row = idxInPage / 2;

            int cardX = 118 + col * 88;
            int cardY = 26 + row * 34;

            // 渲染商品物品图标与角标
            graphics.renderItem(tr.result(), cardX + 3, cardY + 7);
            graphics.renderItemDecorations(this.font, tr.result(), cardX + 3, cardY + 7);

            // 价格与库存
            graphics.drawString(this.font, "§e" + tr.cost() + " 🪙", cardX + 22, cardY + 5, 0xFFFFFF);
            String stockStr = tr.stock() > 0 ? "§7余 " + tr.stock() : "§c售罄";
            graphics.drawString(this.font, stockStr, cardX + 22, cardY + 16, tr.stock() > 0 ? 0x888888 : 0xFF5555);
        }

        // 翻页指示器
        if (maxPages > 1) {
            String pageStr = (page + 1) + " / " + maxPages;
            graphics.drawString(this.font, pageStr, 192 - this.font.width(pageStr) / 2, 97, 0xAAAAAA);
        }

        // 提交物资区域文本
        graphics.drawString(this.font, "§6🪙 可用积分: §e" + menu.getClientPoints() + " 点", 204, 118, 0xFFFFFF);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);

        // 鼠标悬停在商品卡片图标上时展示完整物品 Tooltip
        List<TravelerSyncPayload.SyncedTrade> trades = menu.getClientTrades();
        int totalTrades = trades.size();
        int startIndex = page * ITEMS_PER_PAGE;
        int endIndex = Math.min(totalTrades, startIndex + ITEMS_PER_PAGE);

        for (int i = startIndex; i < endIndex; i++) {
            TravelerSyncPayload.SyncedTrade tr = trades.get(i);
            int idxInPage = i - startIndex;
            int col = idxInPage % 2;
            int row = idxInPage / 2;

            int iconX = this.leftPos + 118 + col * 88 + 3;
            int iconY = this.topPos + 26 + row * 34 + 7;

            if (mouseX >= iconX && mouseX <= iconX + 16 && mouseY >= iconY && mouseY <= iconY + 16) {
                graphics.renderTooltip(this.font, tr.result(), mouseX, mouseY);
                break;
            }
        }
    }
}
