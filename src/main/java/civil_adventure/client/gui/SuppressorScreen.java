package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.network.SuppressorConfigurePayload;
import civil_adventure.network.SuppressorOpenScreenPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * 冒险区压制核心战术配置界面：
 * - 实时展示扫描半径内侦测到的敌对城镇、发展方向、阶位与剩余锚点数；
 * - 玩家自选勾选需要镇压的城镇增幅条目与“封锁蔓延”开关；
 * - 动态汇总按效果一次性消耗的物品清单并一键提交启动或关闭干扰场。
 */
public class SuppressorScreen extends Screen {

    private final SuppressorOpenScreenPayload data;
    private final Set<String> selectedBuffs = new LinkedHashSet<>();
    private final Map<String, SuppressorOpenScreenPayload.DetectedBuffInfo> uniqueBuffs = new LinkedHashMap<>();
    private boolean blockSpread;

    private int panelX, panelY, panelW = 320, panelH = 224;

    public SuppressorScreen(SuppressorOpenScreenPayload data) {
        super(Component.translatable("block.civil_adventure.adventure_suppressor"));
        this.data = data;
        this.blockSpread = data.blockSpread();
        this.selectedBuffs.addAll(data.selectedBuffIds());
        for (SuppressorOpenScreenPayload.DetectedTownInfo town : data.towns()) {
            for (SuppressorOpenScreenPayload.DetectedBuffInfo buff : town.activeBuffs()) {
                uniqueBuffs.putIfAbsent(buff.id(), buff);
            }
        }
    }

    @Override
    protected void init() {
        this.panelX = (this.width - this.panelW) / 2;
        this.panelY = (this.height - this.panelH) / 2;
        rebuildWidgets();
    }

    private void rebuildWidgets() {
        this.clearWidgets();

        // 右侧：可镇压增幅条目勾选列表（最多展示前 5 条，紧凑排布）
        int rightX = panelX + 162;
        int curY = panelY + 46;
        int shown = 0;
        for (SuppressorOpenScreenPayload.DetectedBuffInfo buff : uniqueBuffs.values()) {
            if (shown >= 5) break;
            final String buffId = buff.id();
            boolean checked = selectedBuffs.contains(buffId);
            String prefix = checked ? "§a[✓] " : "§7[ ] ";
            String label = prefix + buff.displayName() + " §8(T" + buff.minTier() + ")";
            this.addRenderableWidget(Button.builder(Component.literal(label), btn -> {
                if (selectedBuffs.contains(buffId)) selectedBuffs.remove(buffId);
                else selectedBuffs.add(buffId);
                rebuildWidgets();
            }).bounds(rightX, curY, 146, 18).build());
            curY += 20;
            shown++;
        }

        // 封锁蔓延开关
        String spreadLabel = (blockSpread ? "§b[✓] " : "§7[ ] ") + "封锁敌对蔓延 (消耗 x" + data.spreadBlockCost() + ")";
        this.addRenderableWidget(Button.builder(Component.literal(spreadLabel), btn -> {
            blockSpread = !blockSpread;
            rebuildWidgets();
        }).bounds(rightX, panelY + 152, 146, 20).build());

        // 底部按钮：启动/应用配置 & 停止干扰 & 关闭
        this.addRenderableWidget(Button.builder(Component.literal("§a启动 / 应用干扰"), btn -> {
            CivilAdventureMod.CHANNEL.sendToServer(new SuppressorConfigurePayload(
                    data.blockPos(), new ArrayList<>(selectedBuffs), blockSpread, true
            ));
            this.onClose();
        }).bounds(panelX + 12, panelY + panelH - 28, 112, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("§c停止干扰"), btn -> {
            CivilAdventureMod.CHANNEL.sendToServer(new SuppressorConfigurePayload(
                    data.blockPos(), List.of(), false, false
            ));
            this.onClose();
        }).bounds(panelX + 130, panelY + panelH - 28, 86, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("关闭"), btn -> this.onClose())
                .bounds(panelX + panelW - 76, panelY + panelH - 28, 64, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);

        // 主面板深色战术底框
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xEE14171C);
        g.fill(panelX, panelY, panelX + panelW, panelY + 2, 0xFF3FA9F5);
        g.fill(panelX, panelY + panelH - 1, panelX + panelW, panelY + panelH, 0xFF2B3542);
        g.fill(panelX, panelY, panelX + 1, panelY + panelH, 0xFF2B3542);
        g.fill(panelX + panelW - 1, panelY, panelX + panelW, panelY + panelH, 0xFF2B3542);

        // 标题与当前状态
        String statusText = switch (data.mode()) {
            case 1 -> "§e调谐中 " + Math.min(100, (int) (data.tuningProgress() * 100.0 / Math.max(1, data.tuningTotal()))) + "%";
            case 2 -> "§a干扰场维持中";
            default -> "§7待机";
        };
        g.drawString(this.font, "§b冒险区压制核心 §8| §f半径 " + data.radiusBlocks() + "m", panelX + 12, panelY + 10, 0xFFFFFF, true);
        g.drawString(this.font, statusText, panelX + panelW - this.font.width(statusText) - 12, panelY + 10, 0xFFFFFF, true);

        // 分栏标题
        g.drawString(this.font, "§7周边侦测敌对城镇 (" + data.towns().size() + ")", panelX + 12, panelY + 30, 0xCCCCCC, false);
        g.drawString(this.font, "§7自选镇压目标（按效果一次性扣材）", panelX + 162, panelY + 30, 0xCCCCCC, false);

        // 左侧城镇情报卡片
        int ty = panelY + 46;
        if (data.towns().isEmpty()) {
            g.drawString(this.font, "§8扫描半径内无活跃敌对城镇", panelX + 14, ty + 6, 0x888888, false);
        } else {
            int maxTowns = Math.min(4, data.towns().size());
            for (int i = 0; i < maxTowns; i++) {
                SuppressorOpenScreenPayload.DetectedTownInfo t = data.towns().get(i);
                g.fill(panelX + 12, ty, panelX + 154, ty + 30, 0xBB1C2129);
                g.fill(panelX + 12, ty, panelX + 14, ty + 30, 0xFF000000 | (t.colorRgb() & 0xFFFFFF));
                g.drawString(this.font, this.font.plainSubstrByWidth(t.name(), 132), panelX + 18, ty + 4, 0xFF000000 | (t.colorRgb() & 0xFFFFFF), true);
                String anchorStr = t.anchorless() ? "API" : ("锚点:" + t.anchorCount());
                String sub = "T" + t.tier() + " · " + t.directionName() + " · " + anchorStr + " · " + t.distBlocks() + "m";
                g.drawString(this.font, this.font.plainSubstrByWidth(sub, 132), panelX + 18, ty + 16, 0xB8C0CC, false);
                ty += 34;
            }
        }

        if (uniqueBuffs.isEmpty()) {
            g.drawString(this.font, "§8当前无镇压目标条目", panelX + 164, panelY + 52, 0x888888, false);
        }

        // 消耗品汇总栏
        String costSummary = buildCostSummary();
        g.drawString(this.font, costSummary, panelX + 12, panelY + panelH - 44, 0xE6D39A, false);

        super.render(g, mouseX, mouseY, partialTick);
    }

    private String buildCostSummary() {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (String id : selectedBuffs) {
            SuppressorOpenScreenPayload.DetectedBuffInfo info = uniqueBuffs.get(id);
            String item = (info != null && !info.costItem().isEmpty()) ? info.costItem() : data.defaultCostItem();
            int defaultCost = civil_adventure.config.AdventureConfig.SUPPRESSOR_BUFF_COST != null ? civil_adventure.config.AdventureConfig.SUPPRESSOR_BUFF_COST.get() : 2;
            int count = (info != null && info.costCount() > 0) ? info.costCount() : defaultCost;
            map.merge(item, count, Integer::sum);
        }
        if (blockSpread && data.spreadBlockCost() > 0) {
            map.merge(data.defaultCostItem(), data.spreadBlockCost(), Integer::sum);
        }
        if (map.isEmpty()) return "§7预计消耗：无（请勾选镇压条目或封锁蔓延）";

        StringBuilder sb = new StringBuilder("§6本次启动消耗：");
        boolean first = true;
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            if (!first) sb.append("，");
            first = false;
            sb.append(resolveItemName(e.getKey())).append(" x").append(e.getValue());
        }
        return sb.toString();
    }

    private static String resolveItemName(String itemId) {
        ResourceLocation loc = ResourceLocation.tryParse(itemId);
        if (loc != null && BuiltInRegistries.ITEM.containsKey(loc)) {
            return BuiltInRegistries.ITEM.get(loc).getDescription().getString();
        }
        return itemId;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
