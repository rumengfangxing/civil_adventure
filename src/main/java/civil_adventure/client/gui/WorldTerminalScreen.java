package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.client.ClientClusterCache;
import civil_adventure.network.WorldTerminalActionPayload;
import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * 世界终端客户端情报控制台：
 * - 展示服务端持久化情报库中的全局危险区区块与敌对城镇清单（附带录入天数与录入者，清晰辨别维度刷新后的陈旧情报）；
 * - 支持一键录入本地侦察情报、按版本号增量拉取共享情报、以及维度重置后的情报清空。
 */
public class WorldTerminalScreen extends Screen {

    private final ResourceLocation dimension;
    private int panelX, panelY, panelW = 340, panelH = 224;
    private int page = 0;
    private static final int PER_PAGE = 4;

    public WorldTerminalScreen(ResourceLocation dimension) {
        super(Component.translatable("block.civil_adventure.world_terminal"));
        this.dimension = dimension;
    }

    @Override
    protected void init() {
        this.panelX = (this.width - this.panelW) / 2;
        this.panelY = (this.height - this.panelH) / 2;
        rebuildWidgets();
    }

    private void rebuildWidgets() {
        this.clearWidgets();

        // 录入本地情报
        this.addRenderableWidget(Button.builder(Component.literal("§a录入本地情报"), btn -> {
            Minecraft mc = Minecraft.getInstance();
            String recorder = mc.player != null ? mc.player.getName().getString() : "Player";
            long day = mc.level != null ? (mc.level.getDayTime() / 24000L) : 0L;
            var localChunks = ClientClusterCache.exportLocalChunksForTerminal(dimension, day, recorder);
            var localTowns = ClientClusterCache.exportLocalTownsForTerminal(dimension, day, recorder);
            CivilAdventureMod.CHANNEL.sendToServer(new WorldTerminalActionPayload(
                    WorldTerminalActionPayload.ACTION_UPLOAD,
                    ClientClusterCache.getTerminalRevision(dimension),
                    localChunks,
                    localTowns
            ));
        }).bounds(panelX + 12, panelY + panelH - 28, 96, 20).build());

        // 增量拉取共享情报
        this.addRenderableWidget(Button.builder(Component.literal("§b拉取共享情报"), btn -> {
            CivilAdventureMod.CHANNEL.sendToServer(new WorldTerminalActionPayload(
                    WorldTerminalActionPayload.ACTION_PULL,
                    ClientClusterCache.getTerminalRevision(dimension),
                    List.of(),
                    List.of()
            ));
        }).bounds(panelX + 114, panelY + panelH - 28, 96, 20).build());

        // 翻页按钮
        List<WorldTerminalStorage.RecordedTownIntel> towns = ClientClusterCache.getTerminalTowns(dimension);
        int maxPage = Math.max(0, (towns.size() - 1) / PER_PAGE);
        if (page > maxPage) page = maxPage;

        Button prevBtn = Button.builder(Component.literal("<"), btn -> {
            if (page > 0) { page--; rebuildWidgets(); }
        }).bounds(panelX + 218, panelY + panelH - 28, 22, 20).build();
        prevBtn.active = page > 0;
        this.addRenderableWidget(prevBtn);

        Button nextBtn = Button.builder(Component.literal(">"), btn -> {
            if (page < maxPage) { page++; rebuildWidgets(); }
        }).bounds(panelX + 244, panelY + panelH - 28, 22, 20).build();
        nextBtn.active = page < maxPage;
        this.addRenderableWidget(nextBtn);

        this.addRenderableWidget(Button.builder(Component.literal("关闭"), btn -> this.onClose())
                .bounds(panelX + panelW - 64, panelY + panelH - 28, 52, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g);

        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xEE11151B);
        g.fill(panelX, panelY, panelX + panelW, panelY + 2, 0xFF5CE1E6);
        g.fill(panelX, panelY + panelH - 1, panelX + panelW, panelY + panelH, 0xFF283340);
        g.fill(panelX, panelY, panelX + 1, panelY + panelH, 0xFF283340);
        g.fill(panelX + panelW - 1, panelY, panelX + panelW, panelY + panelH, 0xFF283340);

        long rev = ClientClusterCache.getTerminalRevision(dimension);
        int chunkCount = ClientClusterCache.getTerminalChunkCount(dimension);
        List<WorldTerminalStorage.RecordedTownIntel> towns = ClientClusterCache.getTerminalTowns(dimension);

        g.drawString(this.font, "§b世界情报终端 §8| §f" + dimension.getPath(), panelX + 12, panelY + 10, 0xFFFFFF, true);
        String revStr = "§7Rev #" + rev + " · 区块 " + chunkCount + " · 城镇 " + towns.size();
        g.drawString(this.font, revStr, panelX + panelW - this.font.width(revStr) - 12, panelY + 10, 0xCCCCCC, false);

        g.drawString(this.font, "§8不录入不改变 · 同步后自动在 Xaero 世界地图叠加共享情报层", panelX + 12, panelY + 24, 0x8E9BA8, false);

        int y = panelY + 42;
        if (towns.isEmpty()) {
            g.drawString(this.font, "§7当前维度情报库为空。请点击下方【录入本地情报】上传已侦察数据。", panelX + 16, y + 12, 0x99A3B0, false);
        } else {
            int start = page * PER_PAGE;
            int end = Math.min(towns.size(), start + PER_PAGE);
            for (int i = start; i < end; i++) {
                WorldTerminalStorage.RecordedTownIntel t = towns.get(i);
                g.fill(panelX + 12, y, panelX + panelW - 12, y + 34, 0xBB19202A);
                g.fill(panelX + 12, y, panelX + 15, y + 34, 0xFF000000 | (t.colorRgb() & 0xFFFFFF));

                String line1 = t.name() + " §7[" + t.factionName() + " · T" + t.tier() + " · " + t.directionName() + "]";
                String anchorInfo = t.anchorless() ? "API托管" : ("锚点 " + t.anchorCount());
                String line2 = String.format("§f坐标 (%d, %d, %d) §7| %s | §e第 %d 天 · %s 录入",
                        t.x(), t.y(), t.z(), anchorInfo, t.recordedDay(), t.recorder());

                g.drawString(this.font, line1, panelX + 20, y + 5, 0xFF000000 | (t.colorRgb() & 0xFFFFFF), true);
                g.drawString(this.font, line2, panelX + 20, y + 19, 0xC8D0DC, false);
                y += 38;
            }
        }

        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
