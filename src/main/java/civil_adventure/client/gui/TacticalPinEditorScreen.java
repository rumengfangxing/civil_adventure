package civil_adventure.client.gui;

import civil_adventure.client.WorldTerminalSession;
import civil_adventure.terminal.TacticalPinIcons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * 战术标注编辑弹窗：
 * 叠加于 Xaero 大地图之上（保留终端会话状态），提供 16 个像素风评价/战术表情图标选择与原生中文输入法 EditBox。
 */
public class TacticalPinEditorScreen extends Screen {

    private final Screen parentMap;
    @Nullable
    private final UUID editPinId;
    private final int worldX;
    private final int worldY;
    private final int worldZ;

    private String selectedIconId;
    private String currentText;
    private EditBox textBox;

    private int panelX, panelY;
    private static final int PANEL_W = 280;
    private static final int PANEL_H = 178;
    private static final int GRID_COLS = 8;
    private static final int CELL_SIZE = 28;
    private static final int CELL_GAP = 4;

    public TacticalPinEditorScreen(Screen parentMap, @Nullable UUID editPinId,
                                   int worldX, int worldY, int worldZ,
                                   String initialIconId, String initialText) {
        super(Component.literal(editPinId == null ? "新增战术标注" : "编辑战术标注"));
        this.parentMap = parentMap;
        this.editPinId = editPinId;
        this.worldX = worldX;
        this.worldY = worldY;
        this.worldZ = worldZ;
        this.selectedIconId = TacticalPinIcons.getOrDefault(initialIconId).id();
        this.currentText = initialText != null ? initialText : "";
    }

    @Override
    protected void init() {
        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = (this.height - PANEL_H) / 2;

        this.textBox = new EditBox(this.font, panelX + 14, panelY + 114, PANEL_W - 28, 20, Component.literal("标注备注"));
        this.textBox.setMaxLength(48);
        this.textBox.setValue(this.currentText);
        this.textBox.setResponder(s -> this.currentText = s);
        this.addRenderableWidget(this.textBox);
        this.setInitialFocus(this.textBox);

        this.addRenderableWidget(Button.builder(Component.literal("§a确认标注"), btn -> submitAndReturn())
                .bounds(panelX + 14, panelY + PANEL_H - 28, 120, 20).build());

        this.addRenderableWidget(Button.builder(Component.literal("取消"), btn -> returnToMap())
                .bounds(panelX + PANEL_W - 134, panelY + PANEL_H - 28, 120, 20).build());
    }

    private void submitAndReturn() {
        WorldTerminalSession.sendAddOrEditPin(editPinId, worldX, worldY, worldZ, selectedIconId, currentText);
        returnToMap();
    }

    private void returnToMap() {
        Minecraft.getInstance().setScreen(parentMap);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            List<TacticalPinIcons.IconDef> icons = TacticalPinIcons.all();
            int gridStartX = panelX + (PANEL_W - (GRID_COLS * CELL_SIZE + (GRID_COLS - 1) * CELL_GAP)) / 2;
            int gridStartY = panelY + 34;
            for (int i = 0; i < icons.size(); i++) {
                int col = i % GRID_COLS;
                int row = i / GRID_COLS;
                int bx = gridStartX + col * (CELL_SIZE + CELL_GAP);
                int by = gridStartY + row * (CELL_SIZE + CELL_GAP);
                if (mouseX >= bx && mouseX <= bx + CELL_SIZE && mouseY >= by && mouseY <= by + CELL_SIZE) {
                    this.selectedIconId = icons.get(i).id();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) { // ESC
            returnToMap();
            return true;
        }
        if (keyCode == 257 || keyCode == 335) { // Enter / Numpad Enter
            submitAndReturn();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // 半透明压暗背景
        g.fill(0, 0, this.width, this.height, 0x88080B10);

        // 主面板
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xF210161E);
        g.fill(panelX, panelY, panelX + PANEL_W, panelY + 2, 0xFF5CE1E6);
        g.fill(panelX, panelY + PANEL_H - 1, panelX + PANEL_W, panelY + PANEL_H, 0xFF2B3A4A);
        g.fill(panelX, panelY, panelX + 1, panelY + PANEL_H, 0xFF2B3A4A);
        g.fill(panelX + PANEL_W - 1, panelY, panelX + PANEL_W, panelY + PANEL_H, 0xFF2B3A4A);

        String title = (editPinId == null ? "§b新增战术标注" : "§b编辑战术标注")
                + " §7(" + worldX + ", " + worldZ + ")";
        g.drawString(this.font, title, panelX + 14, panelY + 10, 0xFFFFFF, true);

        TacticalPinIcons.IconDef selectedDef = TacticalPinIcons.getOrDefault(selectedIconId);
        String chosenLabel = "§7已选: §f" + selectedDef.label();
        g.drawString(this.font, chosenLabel, panelX + PANEL_W - this.font.width(chosenLabel) - 14, panelY + 10, 0xCCCCCC, false);

        g.drawString(this.font, "§8选择像素评价表情 / 战术图标（共 16 种）:", panelX + 14, panelY + 22, 0x8E9BA8, false);

        // 8x2 像素表情网格
        List<TacticalPinIcons.IconDef> icons = TacticalPinIcons.all();
        int gridStartX = panelX + (PANEL_W - (GRID_COLS * CELL_SIZE + (GRID_COLS - 1) * CELL_GAP)) / 2;
        int gridStartY = panelY + 34;
        TacticalPinIcons.IconDef hovered = null;

        for (int i = 0; i < icons.size(); i++) {
            TacticalPinIcons.IconDef def = icons.get(i);
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            int bx = gridStartX + col * (CELL_SIZE + CELL_GAP);
            int by = gridStartY + row * (CELL_SIZE + CELL_GAP);
            boolean isSel = def.id().equals(selectedIconId);
            boolean isHov = mouseX >= bx && mouseX <= bx + CELL_SIZE && mouseY >= by && mouseY <= by + CELL_SIZE;
            if (isHov) hovered = def;

            int bg = isSel ? 0xE6223446 : (isHov ? 0xCC1C2632 : 0xAA131A22);
            int border = isSel ? (0xFF000000 | def.accentRgb()) : (isHov ? 0xFF6A839C : 0xFF263240);
            g.fill(bx, by, bx + CELL_SIZE, by + CELL_SIZE, bg);
            g.fill(bx, by, bx + CELL_SIZE, by + 1, border);
            g.fill(bx, by + CELL_SIZE - 1, bx + CELL_SIZE, by + CELL_SIZE, border);
            g.fill(bx, by, bx + 1, by + CELL_SIZE, border);
            g.fill(bx + CELL_SIZE - 1, by, bx + CELL_SIZE, by + CELL_SIZE, border);

            g.blit(def.texture(), bx + 6, by + 6, 0, 0, 16, 16, 16, 16);
        }

        g.drawString(this.font, "§7自定义备注（最多 48 字，可留空）:", panelX + 14, panelY + 102, 0xB0BCC8, false);

        super.render(g, mouseX, mouseY, partialTick);

        if (hovered != null) {
            g.renderTooltip(this.font, Component.literal(hovered.label() + " §8[" + hovered.category().displayName() + "]"), mouseX, mouseY);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
