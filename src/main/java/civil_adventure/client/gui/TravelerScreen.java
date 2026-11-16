package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.entity.TravelerEntity;
import civil_adventure.menu.TravelerMenu;
import civil_adventure.network.TravelerTradePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * 远方旅客弹性供需 3D 沉浸式交互 GUI：
 * 左侧 3D 动态模型渲染；
 * 中间三大弹性需求进度条、实时浮动倍率与物资提交；
 * 右侧积分陈列货单与即时兑换。
 */
public class TravelerScreen extends AbstractContainerScreen<TravelerMenu> {

    private final TravelerEntity traveler;

    public TravelerScreen(TravelerMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 282;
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
        }).bounds(left + 134, top + 109, 58, 18).build());

        // 货单兑换按钮
        List<TravelerEntity.ActiveTrade> trades = traveler.getActiveTrades();
        List<Integer> stocks = menu.getClientStocks();

        int rowY = top + 26;
        for (int i = 0; i < trades.size(); i++) {
            if (i >= 4) break;
            int tradeIdx = i;
            TravelerEntity.ActiveTrade tr = trades.get(i);
            int stock = (i < stocks.size()) ? stocks.get(i) : tr.stock();
            boolean canAfford = menu.getClientPoints() >= tr.cost() && stock > 0;

            Button buyBtn = Button.builder(Component.literal("兑换"), b -> {
                CivilAdventureMod.CHANNEL.sendToServer(TravelerTradePayload.buyTrade(traveler.getId(), tradeIdx));
            }).bounds(left + 238, rowY + 1, 36, 16).build();
            buyBtn.active = canAfford;
            addRenderableWidget(buyBtn);

            rowY += 26;
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;

        // 大理石科技深色质感底板
        graphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEE1E2124);
        graphics.fill(left + 2, top + 2, left + imageWidth - 2, top + imageHeight - 2, 0xEE2B2D31);

        // 顶部状态栏底框
        graphics.fill(left + 6, top + 6, left + imageWidth - 6, top + 22, 0xEE18191C);

        // 左侧 3D 旅客模型展台底框
        graphics.fill(left + 8, top + 26, left + 76, top + 132, 0xEE1A1B1E);
        graphics.fill(left + 9, top + 27, left + 75, top + 131, 0xEE222428);

        // 渲染 3D 人形旅客动态模型
        if (traveler != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics,
                    left + 42,
                    top + 115,
                    36,
                    (float) (left + 42) - mouseX,
                    (float) (top + 60) - mouseY,
                    traveler
            );
        }

        // 中间物资提交槽位高亮框
        graphics.fill(left + 113, top + 109, left + 131, top + 127, 0xFF444444);
        graphics.fill(left + 114, top + 110, left + 130, top + 126, 0xFF1E1E1E);

        // 右侧货品展台底框
        graphics.fill(left + 196, top + 24, left + imageWidth - 6, top + 132, 0xEE18191C);

        // 渲染三大需求进度条底槽与填充
        if (traveler != null) {
            renderNeedBar(graphics, left + 82, top + 34, 108, 6, traveler.getCurrentWealth(), traveler.getWealthQuota(), 0xFFFFD700);
            renderNeedBar(graphics, left + 82, top + 60, 108, 6, traveler.getCurrentFood(), traveler.getFoodQuota(), 0xFF55FF55);
            renderNeedBar(graphics, left + 82, top + 86, 108, 6, traveler.getCurrentSpecial(), traveler.getSpecialQuota(), 0xFFFF55FF);
        }

        // 背包与快捷栏槽位高亮底框
        for (int r = 0; r < 3; ++r) {
            for (int c = 0; c < 9; ++c) {
                graphics.fill(left + 35 + c * 18, top + 141 + r * 18, left + 35 + c * 18 + 18, top + 141 + r * 18 + 18, 0x33000000);
            }
        }
        for (int c = 0; c < 9; ++c) {
            graphics.fill(left + 35 + c * 18, top + 199, left + 35 + c * 18 + 18, top + 199 + 18, 0x33000000);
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
        graphics.drawString(this.font, "§7⏳ " + String.format("%02d:%02d", mins, secs % 60), 235, 8, 0xAAAAAA);

        // 三大需求标签与浮动倍率徽章
        double wMul = TravelerEntity.getMultiplier(traveler.getCurrentWealth(), traveler.getWealthQuota());
        graphics.drawString(this.font, "§e💰 财富: " + traveler.getCurrentWealth() + "/" + traveler.getWealthQuota(), 82, 24, 0xFFD700);
        graphics.drawString(this.font, TravelerEntity.getMultiplierBadge(wMul), 140, 24, 0xFFFFFF);

        double fMul = TravelerEntity.getMultiplier(traveler.getCurrentFood(), traveler.getFoodQuota());
        graphics.drawString(this.font, "§a🍖 食物: " + traveler.getCurrentFood() + "/" + traveler.getFoodQuota(), 82, 50, 0x55FF55);
        graphics.drawString(this.font, TravelerEntity.getMultiplierBadge(fMul), 140, 50, 0xFFFFFF);

        double sMul = TravelerEntity.getMultiplier(traveler.getCurrentSpecial(), traveler.getSpecialQuota());
        ItemStack sItem = traveler.getSpecialItem();
        String sName = sItem.isEmpty() ? "特需" : sItem.getHoverName().getString();
        if (sName.length() > 6) sName = sName.substring(0, 5) + "…";
        graphics.drawString(this.font, "§d🔮 " + sName + ": " + traveler.getCurrentSpecial() + "/" + traveler.getSpecialQuota(), 82, 76, 0xFF55FF);
        graphics.drawString(this.font, TravelerEntity.getMultiplierBadge(sMul), 140, 76, 0xFFFFFF);

        // 提交槽位提示
        graphics.drawString(this.font, "§7投入物品", 80, 114, 0x888888);

        // 积分存折
        graphics.drawString(this.font, "§6🪙 可用积分: §e" + menu.getClientPoints() + " 点", 36, 131, 0xFFFFFF);

        // 货单列表
        List<TravelerEntity.ActiveTrade> trades = traveler.getActiveTrades();
        List<Integer> stocks = menu.getClientStocks();
        int rowY = 26;
        for (int i = 0; i < trades.size(); i++) {
            if (i >= 4) break;
            TravelerEntity.ActiveTrade tr = trades.get(i);
            int stock = (i < stocks.size()) ? stocks.get(i) : tr.stock();

            // 渲染商品图标
            graphics.renderItem(tr.result(), 200, rowY);
            graphics.renderItemDecorations(this.font, tr.result(), 200, rowY);

            // 费用与库存
            String costStr = "§e" + tr.cost() + "§7点";
            graphics.drawString(this.font, costStr, 218, rowY + 1, 0xFFFFFF);
            String stockStr = stock > 0 ? "§8余" + stock : "§c售罄";
            graphics.drawString(this.font, stockStr, 218, rowY + 9, 0x888888);

            rowY += 26;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);
    }
}
