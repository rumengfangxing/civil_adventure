package civil_adventure.client.gui;

import civil_adventure.CivilAdventureMod;
import civil_adventure.client.ClientClusterCache;
import civil_adventure.client.WorldTerminalSession;
import civil_adventure.network.AdventureClusterSyncPayload;
import civil_adventure.terminal.TacticalPinIcons;
import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * Xaero 大地图世界终端模式叠加交互层（通过 Forge ScreenEvent 挂载，零 Mixin 混淆风险）：
 * - 仅在 WorldTerminalSession.isActive() 且当前界面为 xaero.map.gui.GuiMap 时生效；
 * - 提供顶部状态栏、底部居中控制台、可折叠右侧情报抽屉（据点/标注/压制器点击飞行定位）、
 *   标注详情与 8 表情快捷反应卡片，以及标点模式 / Shift+右键快速创建战术标注。
 */
@Mod.EventBusSubscriber(modid = CivilAdventureMod.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class WorldTerminalMapOverlay {

    private static final int DRAWER_W = 172;
    private static final int DRAWER_TOP = 34;
    private static final int DRAWER_ROW_H = 30;

    private static final int CARD_W = 224;
    private static final int CARD_H = 114;

    private record RectBtn(String id, String label, int x, int y, int w, int h, int accentRgb, boolean active) {
        boolean hit(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private WorldTerminalMapOverlay() {}

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (WorldTerminalSession.isXaeroGuiMap(event.getScreen()) && WorldTerminalSession.isActive()) {
            WorldTerminalSession.onGuiMapClosed();
        }
    }

    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!WorldTerminalSession.isActive() || !WorldTerminalSession.isXaeroGuiMap(event.getScreen())) return;
        if (event.getKeyCode() == 256) { // ESC
            if (WorldTerminalSession.isPinPlacementMode()) {
                WorldTerminalSession.setPinPlacementMode(false);
                event.setCanceled(true);
            } else if (WorldTerminalSession.getSelectedPinId() != null) {
                WorldTerminalSession.setSelectedPinId(null);
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!WorldTerminalSession.isActive() || !WorldTerminalSession.isXaeroGuiMap(event.getScreen())) return;
        if (!WorldTerminalSession.isDrawerOpen()) return;
        Screen screen = event.getScreen();
        int dx = screen.width - DRAWER_W - 8;
        int dy = DRAWER_TOP;
        int dh = screen.height - DRAWER_TOP - 40;
        if (event.getMouseX() >= dx && event.getMouseX() <= dx + DRAWER_W
                && event.getMouseY() >= dy && event.getMouseY() <= dy + dh) {
            int cur = WorldTerminalSession.getDrawerScroll();
            WorldTerminalSession.setDrawerScroll(cur + (event.getScrollDelta() < 0 ? 1 : -1));
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (!WorldTerminalSession.isActive() || !WorldTerminalSession.isXaeroGuiMap(event.getScreen())) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.font;
        int sw = event.getScreen().width;
        int sh = event.getScreen().height;
        int mx = event.getMouseX();
        int my = event.getMouseY();
        ResourceLocation dim = WorldTerminalSession.getDimension() != null
                ? WorldTerminalSession.getDimension() : mc.level.dimension().location();

        // 1. 终端模式战术外框（极克制的青色边界）
        g.fill(0, 0, sw, 2, 0xCC5CE1E6);
        g.fill(0, sh - 2, sw, sh, 0x995CE1E6);
        g.fill(0, 0, 2, sh, 0x885CE1E6);
        g.fill(sw - 2, 0, sw, sh, 0x885CE1E6);

        // 2. 顶部居中状态栏
        long rev = ClientClusterCache.getTerminalRevision(dim);
        int chunks = ClientClusterCache.getTerminalChunkCount(dim);
        int towns = mergeTownCount(dim);
        int pins = ClientClusterCache.getTerminalPins(dim).size();
        int sups = ClientClusterCache.getTerminalSuppressors(dim).size();

        String header = "§b世界情报终端 §8| §f" + dim.getPath()
                + " §8| §7Rev #" + rev
                + " · 区块 " + chunks + " · 据点 " + towns
                + " · 标注 " + pins + " · 压制器 " + sups;
        int hw = font.width(header) + 20;
        int hx = (sw - hw) / 2;
        g.fill(hx, 4, hx + hw, 22, 0xDE0E141C);
        g.fill(hx, 4, hx + hw, 5, 0xFF5CE1E6);
        g.fill(hx, 21, hx + hw, 22, 0xFF233242);
        g.drawString(font, header, hx + 10, 9, 0xFFFFFF, true);

        // 标点模式提示条
        if (WorldTerminalSession.isPinPlacementMode()) {
            String tip = "§e[标点模式] 左键点击地图任意位置放置战术标注 · 按 ESC 退出";
            int tw = font.width(tip) + 16;
            int tx = (sw - tw) / 2;
            g.fill(tx, 25, tx + tw, 40, 0xE6221B0D);
            g.fill(tx, 25, tx + tw, 26, 0xFFFFCA28);
            g.drawString(font, tip, tx + 8, 29, 0xFFE082, true);
        }

        // 3. 底部居中工具条
        List<RectBtn> toolbar = buildToolbar(sw, sh);
        int barLeft = toolbar.get(0).x - 6;
        int barRight = toolbar.get(toolbar.size() - 1).x + toolbar.get(toolbar.size() - 1).w + 6;
        int barTop = sh - 32;
        g.fill(barLeft, barTop, barRight, sh - 6, 0xE00D131B);
        g.fill(barLeft, barTop, barRight, barTop + 1, 0xAA5CE1E6);
        for (RectBtn b : toolbar) {
            boolean hov = b.hit(mx, my);
            int bg = b.active ? 0xE61D3546 : (hov ? 0xDD1A2633 : 0xCC121922);
            int border = b.active ? (0xFF000000 | b.accentRgb) : (hov ? 0xFF6B859E : 0xFF283747);
            g.fill(b.x, b.y, b.x + b.w, b.y + b.h, bg);
            g.fill(b.x, b.y, b.x + b.w, b.y + 1, border);
            g.fill(b.x, b.y + b.h - 1, b.x + b.w, b.y + b.h, border);
            g.fill(b.x, b.y, b.x + 1, b.y + b.h, border);
            g.fill(b.x + b.w - 1, b.y, b.x + b.w, b.y + b.h, border);
            int lw = font.width(b.label);
            g.drawString(font, b.label, b.x + (b.w - lw) / 2, b.y + 5, 0xFFFFFF, false);
        }

        // 4. 右侧可折叠情报抽屉
        if (WorldTerminalSession.isDrawerOpen()) {
            renderDrawer(g, font, dim, sw, sh, mx, my);
        }

        // 5. 选中标注详情与快捷表情回应卡片（左下角）
        UUID selId = WorldTerminalSession.getSelectedPinId();
        if (selId != null) {
            WorldTerminalStorage.TacticalPinView pin = ClientClusterCache.getTerminalPin(dim, selId);
            if (pin != null) {
                renderSelectedPinCard(g, font, mc, pin, sh, mx, my);
            } else {
                WorldTerminalSession.setSelectedPinId(null);
            }
        }
    }

    @SubscribeEvent
    public static void onMouseClicked(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!WorldTerminalSession.isActive() || !WorldTerminalSession.isXaeroGuiMap(event.getScreen())) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        Screen screen = event.getScreen();
        int sw = screen.width;
        int sh = screen.height;
        double mx = event.getMouseX();
        double my = event.getMouseY();
        int button = event.getButton();
        ResourceLocation dim = WorldTerminalSession.getDimension() != null
                ? WorldTerminalSession.getDimension() : mc.level.dimension().location();

        // 1. 底部工具条点击
        if (button == 0) {
            for (RectBtn b : buildToolbar(sw, sh)) {
                if (b.hit(mx, my)) {
                    handleToolbarClick(b.id, screen);
                    event.setCanceled(true);
                    return;
                }
            }
        }

        // 2. 选中标注详情卡片点击
        UUID selId = WorldTerminalSession.getSelectedPinId();
        if (selId != null) {
            WorldTerminalStorage.TacticalPinView pin = ClientClusterCache.getTerminalPin(dim, selId);
            if (pin != null) {
                int cx = 10;
                int cy = sh - CARD_H - 40;
                if (mx >= cx && mx <= cx + CARD_W && my >= cy && my <= cy + CARD_H) {
                    if (button == 0) {
                        handlePinCardClick(mc, screen, pin, cx, cy, mx, my);
                    }
                    event.setCanceled(true);
                    return;
                }
            }
        }

        // 3. 右侧情报抽屉点击
        if (WorldTerminalSession.isDrawerOpen()) {
            int dx = sw - DRAWER_W - 8;
            int dy = DRAWER_TOP;
            int dh = sh - DRAWER_TOP - 40;
            if (mx >= dx && mx <= dx + DRAWER_W && my >= dy && my <= dy + dh) {
                if (button == 0) {
                    handleDrawerClick(dim, dx, dy, dh, mx, my);
                }
                event.setCanceled(true);
                return;
            }
        }

        // 4. 标点模式左键 或 Shift+右键快速在地图上放置标注
        if ((WorldTerminalSession.isPinPlacementMode() && button == 0)
                || (button == 1 && Screen.hasShiftDown())) {
            int wx = (int) Math.floor(WorldTerminalSession.screenToWorldX(mx));
            int wz = (int) Math.floor(WorldTerminalSession.screenToWorldZ(my));
            int wy = mc.player != null ? mc.player.blockPosition().getY() : 64;
            WorldTerminalSession.setPinPlacementMode(false);
            WorldTerminalSession.setPreserveNextClose(true);
            mc.setScreen(new TacticalPinEditorScreen(screen, null, wx, wy, wz, "thumbs_up", ""));
            event.setCanceled(true);
            return;
        }

        // 5. 左键点击地图上的战术标注图标 -> 选中并打开快捷反应卡
        if (button == 0 && WorldTerminalSession.isShowPins()) {
            for (WorldTerminalStorage.TacticalPinView p : ClientClusterCache.getTerminalPins(dim)) {
                double sx = WorldTerminalSession.worldToScreenX(p.x());
                double sy = WorldTerminalSession.worldToScreenZ(p.z());
                if (Math.abs(mx - sx) <= 11.0 && Math.abs(my - sy) <= 11.0) {
                    WorldTerminalSession.setSelectedPinId(p.pinId());
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }

    private static List<RectBtn> buildToolbar(int sw, int sh) {
        int y = sh - 28;
        int h = 18;
        int gap = 4;
        String[][] spec = {
                {"upload",     "§a录入侦察", "56"},
                {"pull",       "§b拉取同步", "56"},
                {"place_pin",  WorldTerminalSession.isPinPlacementMode() ? "§e取消标点" : "§f+ 标点", "48"},
                {"suppressor", "压制器圈",   "48"},
                {"pins",       "战术标注",   "48"},
                {"drawer",     "情报栏",     "40"},
                {"close",      "§c关闭",     "34"}
        };
        int totalW = 0;
        for (String[] s : spec) totalW += Integer.parseInt(s[2]) + gap;
        totalW -= gap;

        int x = (sw - totalW) / 2;
        List<RectBtn> list = new ArrayList<>();
        for (String[] s : spec) {
            int w = Integer.parseInt(s[2]);
            boolean act = switch (s[0]) {
                case "place_pin" -> WorldTerminalSession.isPinPlacementMode();
                case "suppressor" -> WorldTerminalSession.isShowSuppressors();
                case "pins" -> WorldTerminalSession.isShowPins();
                case "drawer" -> WorldTerminalSession.isDrawerOpen();
                default -> false;
            };
            int rgb = switch (s[0]) {
                case "upload" -> 0x4CAF50;
                case "pull" -> 0x5CE1E6;
                case "place_pin" -> 0xFFCA28;
                case "close" -> 0xEF5350;
                default -> 0x5CE1E6;
            };
            list.add(new RectBtn(s[0], s[1], x, y, w, h, rgb, act));
            x += w + gap;
        }
        return list;
    }

    private static void handleToolbarClick(String id, Screen screen) {
        switch (id) {
            case "upload" -> WorldTerminalSession.sendScoutedUpload();
            case "pull" -> WorldTerminalSession.sendPull();
            case "place_pin" -> WorldTerminalSession.togglePinPlacementMode();
            case "suppressor" -> WorldTerminalSession.toggleShowSuppressors();
            case "pins" -> WorldTerminalSession.toggleShowPins();
            case "drawer" -> WorldTerminalSession.toggleDrawer();
            case "close" -> {
                WorldTerminalSession.closeSession();
                screen.onClose();
            }
        }
    }

    private static void renderDrawer(GuiGraphics g, Font font, ResourceLocation dim, int sw, int sh, int mx, int my) {
        int dx = sw - DRAWER_W - 8;
        int dy = DRAWER_TOP;
        int dh = sh - DRAWER_TOP - 40;
        if (dh < 60) return;

        g.fill(dx, dy, dx + DRAWER_W, dy + dh, 0xDF0E141C);
        g.fill(dx, dy, dx + DRAWER_W, dy + 1, 0xAA5CE1E6);
        g.fill(dx, dy + dh - 1, dx + DRAWER_W, dy + dh, 0xFF243444);
        g.fill(dx, dy, dx + 1, dy + dh, 0xFF243444);
        g.fill(dx + DRAWER_W - 1, dy, dx + DRAWER_W, dy + dh, 0xFF243444);

        // 3 个分页标签
        String[] tabs = {"据点", "标注", "压制器"};
        int tabW = DRAWER_W / 3;
        for (int i = 0; i < 3; i++) {
            int tx = dx + i * tabW;
            boolean sel = WorldTerminalSession.getDrawerTab() == i;
            g.fill(tx, dy + 1, tx + tabW, dy + 19, sel ? 0xE61B2E3E : 0xAA0C1118);
            if (sel) g.fill(tx, dy + 18, tx + tabW, dy + 20, 0xFF5CE1E6);
            int lw = font.width(tabs[i]);
            g.drawString(font, tabs[i], tx + (tabW - lw) / 2, dy + 6, sel ? 0x5CE1E6 : 0x99A5B2, false);
        }

        int listTop = dy + 24;
        int maxRows = Math.max(1, (dh - 38) / DRAWER_ROW_H);
        int tab = WorldTerminalSession.getDrawerTab();

        if (tab == WorldTerminalSession.TAB_TOWNS) {
            List<DrawerTownItem> items = collectMergedTowns(dim);
            if (items.isEmpty()) {
                g.drawString(font, "§7暂无已侦察敌对据点", dx + 10, listTop + 8, 0x8E9BA8, false);
            } else {
                int scroll = clampScroll(items.size(), maxRows);
                for (int i = 0; i < maxRows && (scroll + i) < items.size(); i++) {
                    DrawerTownItem item = items.get(scroll + i);
                    int ry = listTop + i * DRAWER_ROW_H;
                    boolean hov = mx >= dx + 4 && mx <= dx + DRAWER_W - 4 && my >= ry && my <= ry + DRAWER_ROW_H - 2;
                    g.fill(dx + 4, ry, dx + DRAWER_W - 4, ry + DRAWER_ROW_H - 2, hov ? 0xCC1E2B38 : 0x99141C26);
                    g.fill(dx + 4, ry, dx + 7, ry + DRAWER_ROW_H - 2, 0xFF000000 | (item.rgb & 0xFFFFFF));

                    String l1 = font.plainSubstrByWidth(item.name + " §7T" + item.tier, DRAWER_W - 28);
                    String l2 = item.fromTerminal ? ("§8第" + item.day + "天 · " + item.x + "," + item.z) : ("§a实时 §7· " + item.x + "," + item.z);
                    g.drawString(font, l1, dx + 11, ry + 4, 0xFF000000 | (item.rgb & 0xFFFFFF), false);
                    g.drawString(font, font.plainSubstrByWidth(l2, DRAWER_W - 28), dx + 11, ry + 16, 0xB8C4D0, false);

                    if (item.fromTerminal) {
                        g.drawString(font, "§c×", dx + DRAWER_W - 14, ry + 4, 0xEF5350, false);
                    }
                }
            }
        } else if (tab == WorldTerminalSession.TAB_PINS) {
            List<WorldTerminalStorage.TacticalPinView> pins = ClientClusterCache.getTerminalPins(dim);
            if (pins.isEmpty()) {
                g.drawString(font, "§7暂无标注（Shift+右键添加）", dx + 8, listTop + 8, 0x8E9BA8, false);
            } else {
                int scroll = clampScroll(pins.size(), maxRows);
                for (int i = 0; i < maxRows && (scroll + i) < pins.size(); i++) {
                    WorldTerminalStorage.TacticalPinView p = pins.get(scroll + i);
                    int ry = listTop + i * DRAWER_ROW_H;
                    boolean sel = p.pinId().equals(WorldTerminalSession.getSelectedPinId());
                    boolean hov = mx >= dx + 4 && mx <= dx + DRAWER_W - 4 && my >= ry && my <= ry + DRAWER_ROW_H - 2;
                    g.fill(dx + 4, ry, dx + DRAWER_W - 4, ry + DRAWER_ROW_H - 2, sel ? 0xDD1F3446 : (hov ? 0xCC1A2633 : 0x99141C26));

                    TacticalPinIcons.IconDef icon = TacticalPinIcons.getOrDefault(p.iconId());
                    g.blit(icon.texture(), dx + 8, ry + 6, 0, 0, 16, 16, 16, 16);

                    String title = p.text().isEmpty() ? icon.label() : p.text();
                    g.drawString(font, font.plainSubstrByWidth(title, DRAWER_W - 34), dx + 28, ry + 4, 0xFFFFFF, false);
                    String sub = "§7" + p.authorName() + " · " + p.x() + "," + p.z()
                            + (p.totalReactions() > 0 ? (" §e+" + p.totalReactions()) : "");
                    g.drawString(font, font.plainSubstrByWidth(sub, DRAWER_W - 34), dx + 28, ry + 16, 0xA8B5C4, false);
                }
            }
        } else {
            List<WorldTerminalStorage.SuppressorTelemetry> sups = ClientClusterCache.getTerminalSuppressors(dim);
            if (sups.isEmpty()) {
                g.drawString(font, "§7当前维度无运行中压制器", dx + 10, listTop + 8, 0x8E9BA8, false);
            } else {
                int scroll = clampScroll(sups.size(), maxRows);
                for (int i = 0; i < maxRows && (scroll + i) < sups.size(); i++) {
                    WorldTerminalStorage.SuppressorTelemetry s = sups.get(scroll + i);
                    int ry = listTop + i * DRAWER_ROW_H;
                    boolean hov = mx >= dx + 4 && mx <= dx + DRAWER_W - 4 && my >= ry && my <= ry + DRAWER_ROW_H - 2;
                    g.fill(dx + 4, ry, dx + DRAWER_W - 4, ry + DRAWER_ROW_H - 2, hov ? 0xCC1A2B36 : 0x99141C26);
                    g.fill(dx + 4, ry, dx + 7, ry + DRAWER_ROW_H - 2, 0xFF5CE1E6);

                    g.drawString(font, "§b战术压制器 §7R=" + s.radiusBlocks() + "m", dx + 11, ry + 4, 0x5CE1E6, false);
                    String info = "§7" + s.x() + "," + s.z() + " | 镇压" + s.jammedBuffCount()
                            + (s.blockSpread() ? " §a封锁" : "");
                    g.drawString(font, font.plainSubstrByWidth(info, DRAWER_W - 18), dx + 11, ry + 16, 0xC0CCD8, false);
                }
            }
        }

        g.drawString(font, "§8点击定位 · Shift+右键快速标点", dx + 8, dy + dh - 12, 0x7A8896, false);
    }

    private static void handleDrawerClick(ResourceLocation dim, int dx, int dy, int dh, double mx, double my) {
        // 分页标签点击
        if (my >= dy && my <= dy + 20) {
            int tabW = DRAWER_W / 3;
            int idx = Math.max(0, Math.min(2, (int) ((mx - dx) / tabW)));
            WorldTerminalSession.setDrawerTab(idx);
            return;
        }

        int listTop = dy + 24;
        int maxRows = Math.max(1, (dh - 38) / DRAWER_ROW_H);
        int rowIdx = (int) ((my - listTop) / DRAWER_ROW_H);
        if (rowIdx < 0 || rowIdx >= maxRows) return;

        int tab = WorldTerminalSession.getDrawerTab();
        if (tab == WorldTerminalSession.TAB_TOWNS) {
            List<DrawerTownItem> items = collectMergedTowns(dim);
            int idx = clampScroll(items.size(), maxRows) + rowIdx;
            if (idx >= 0 && idx < items.size()) {
                DrawerTownItem item = items.get(idx);
                if (item.fromTerminal && mx >= dx + DRAWER_W - 18) {
                    WorldTerminalSession.sendDismissStaleTown(item.id);
                } else {
                    WorldTerminalSession.requestCameraFocus(item.x, item.z);
                }
            }
        } else if (tab == WorldTerminalSession.TAB_PINS) {
            List<WorldTerminalStorage.TacticalPinView> pins = ClientClusterCache.getTerminalPins(dim);
            int idx = clampScroll(pins.size(), maxRows) + rowIdx;
            if (idx >= 0 && idx < pins.size()) {
                WorldTerminalStorage.TacticalPinView p = pins.get(idx);
                WorldTerminalSession.setSelectedPinId(p.pinId());
                WorldTerminalSession.requestCameraFocus(p.x(), p.z());
            }
        } else {
            List<WorldTerminalStorage.SuppressorTelemetry> sups = ClientClusterCache.getTerminalSuppressors(dim);
            int idx = clampScroll(sups.size(), maxRows) + rowIdx;
            if (idx >= 0 && idx < sups.size()) {
                WorldTerminalStorage.SuppressorTelemetry s = sups.get(idx);
                WorldTerminalSession.requestCameraFocus(s.x(), s.z());
            }
        }
    }

    private static void renderSelectedPinCard(GuiGraphics g, Font font, Minecraft mc,
                                              WorldTerminalStorage.TacticalPinView pin, int sh, int mx, int my) {
        int cx = 10;
        int cy = sh - CARD_H - 40;
        TacticalPinIcons.IconDef mainIcon = TacticalPinIcons.getOrDefault(pin.iconId());

        g.fill(cx, cy, cx + CARD_W, cy + CARD_H, 0xEE0F151E);
        g.fill(cx, cy, cx + CARD_W, cy + 2, 0xFF000000 | mainIcon.accentRgb());
        g.fill(cx, cy + CARD_H - 1, cx + CARD_W, cy + CARD_H, 0xFF283747);
        g.fill(cx, cy, cx + 1, cy + CARD_H, 0xFF283747);
        g.fill(cx + CARD_W - 1, cy, cx + CARD_W, cy + CARD_H, 0xFF283747);

        g.blit(mainIcon.texture(), cx + 8, cy + 8, 0, 0, 16, 16, 16, 16);
        g.drawString(font, "§f" + mainIcon.label() + " §7(" + pin.x() + ", " + pin.z() + ")", cx + 28, cy + 8, 0xFFFFFF, true);
        g.drawString(font, "§8" + pin.authorName() + " · 第 " + pin.createdDay() + " 天", cx + 28, cy + 19, 0x99A5B2, false);
        g.drawString(font, "§7×", cx + CARD_W - 12, cy + 6, 0xCCCCCC, false);

        String body = pin.text().isEmpty() ? "§8（无附加文字）" : pin.text();
        g.drawString(font, font.plainSubstrByWidth(body, CARD_W - 16), cx + 8, cy + 34, 0xE6EEF8, false);

        // 快捷表情反应条（8 个高频像素表情，点击切换 +1 / 取消）
        Map<String, WorldTerminalStorage.ReactionSummary> rMap = new HashMap<>();
        for (WorldTerminalStorage.ReactionSummary r : pin.reactions()) {
            rMap.put(r.iconId(), r);
        }
        List<TacticalPinIcons.IconDef> quick = TacticalPinIcons.quickReactions();
        int qy = cy + 50;
        int qx = cx + 8;
        int cellW = 25;
        for (int i = 0; i < quick.size(); i++) {
            TacticalPinIcons.IconDef rDef = quick.get(i);
            WorldTerminalStorage.ReactionSummary rs = rMap.get(rDef.id());
            int count = rs != null ? rs.count() : 0;
            boolean mine = rs != null && rs.reactedByMe();
            int bx = qx + i * (cellW + 1);
            boolean hov = mx >= bx && mx <= bx + cellW && my >= qy && my <= qy + 32;

            g.fill(bx, qy, bx + cellW, qy + 32, mine ? 0xDD1E3A4C : (hov ? 0xCC1B2632 : 0x99131A23));
            if (mine) g.fill(bx, qy, bx + cellW, qy + 1, 0xFF5CE1E6);
            g.blit(rDef.texture(), bx + 4, qy + 3, 0, 0, 16, 16, 16, 16);
            String cStr = count > 0 ? String.valueOf(count) : "·";
            int cw = font.width(cStr);
            g.drawString(font, cStr, bx + (cellW - cw) / 2, qy + 21, mine ? 0x5CE1E6 : (count > 0 ? 0xFFE082 : 0x5A6674), false);
        }

        // 底部操作按钮：定位 / 编辑 / 删除
        boolean canEdit = mc.player != null && (mc.player.getUUID().equals(pin.authorUuid()) || mc.player.hasPermissions(2));
        int by = cy + CARD_H - 22;
        drawMiniBtn(g, font, "§b定位", cx + 8, by, 44, 16, mx, my);
        if (canEdit) {
            drawMiniBtn(g, font, "§e编辑", cx + 58, by, 44, 16, mx, my);
            drawMiniBtn(g, font, "§c删除", cx + 108, by, 44, 16, mx, my);
        }
    }

    private static void handlePinCardClick(Minecraft mc, Screen parentMap, WorldTerminalStorage.TacticalPinView pin,
                                           int cx, int cy, double mx, double my) {
        // 关闭按钮
        if (mx >= cx + CARD_W - 16 && my <= cy + 18) {
            WorldTerminalSession.setSelectedPinId(null);
            return;
        }
        // 8 表情快捷反应条
        List<TacticalPinIcons.IconDef> quick = TacticalPinIcons.quickReactions();
        int qy = cy + 50;
        int qx = cx + 8;
        int cellW = 25;
        if (my >= qy && my <= qy + 32) {
            for (int i = 0; i < quick.size(); i++) {
                int bx = qx + i * (cellW + 1);
                if (mx >= bx && mx <= bx + cellW) {
                    WorldTerminalSession.sendToggleReaction(pin.pinId(), quick.get(i).id());
                    return;
                }
            }
        }
        // 底部按钮
        int by = cy + CARD_H - 22;
        if (my >= by && my <= by + 16) {
            if (mx >= cx + 8 && mx <= cx + 52) {
                WorldTerminalSession.requestCameraFocus(pin.x(), pin.z());
                return;
            }
            boolean canEdit = mc.player != null && (mc.player.getUUID().equals(pin.authorUuid()) || mc.player.hasPermissions(2));
            if (canEdit && mx >= cx + 58 && mx <= cx + 102) {
                WorldTerminalSession.setPreserveNextClose(true);
                mc.setScreen(new TacticalPinEditorScreen(parentMap, pin.pinId(),
                        pin.x(), pin.y(), pin.z(), pin.iconId(), pin.text()));
                return;
            }
            if (canEdit && mx >= cx + 108 && mx <= cx + 152) {
                WorldTerminalSession.sendDeletePin(pin.pinId());
            }
        }
    }

    private static void drawMiniBtn(GuiGraphics g, Font font, String label, int x, int y, int w, int h, int mx, int my) {
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + h;
        g.fill(x, y, x + w, y + h, hov ? 0xDD1F2D3B : 0xBB151E28);
        g.fill(x, y, x + w, y + 1, hov ? 0xFF5CE1E6 : 0xFF2D3E50);
        int lw = font.width(label);
        g.drawString(font, label, x + (w - lw) / 2, y + 4, 0xFFFFFF, false);
    }

    private static int clampScroll(int size, int maxRows) {
        int maxScroll = Math.max(0, size - maxRows);
        int cur = WorldTerminalSession.getDrawerScroll();
        if (cur > maxScroll) {
            WorldTerminalSession.setDrawerScroll(maxScroll);
            return maxScroll;
        }
        return cur;
    }

    private record DrawerTownItem(UUID id, String name, int tier, int rgb, int x, int z, boolean fromTerminal, long day) {}

    private static int mergeTownCount(ResourceLocation dim) {
        return collectMergedTowns(dim).size();
    }

    private static List<DrawerTownItem> collectMergedTowns(ResourceLocation dim) {
        List<DrawerTownItem> list = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (AdventureClusterSyncPayload.TownPinInfo live : ClientClusterCache.getTownPins(dim)) {
            seen.add(live.id());
            list.add(new DrawerTownItem(live.id(), live.name(), live.tier(), live.colorRgb(), live.x(), live.z(), false, 0L));
        }
        for (WorldTerminalStorage.RecordedTownIntel t : ClientClusterCache.getTerminalTowns(dim)) {
            if (seen.contains(t.townId())) continue;
            list.add(new DrawerTownItem(t.townId(), t.name(), t.tier(), t.colorRgb(), t.x(), t.z(), true, t.recordedDay()));
        }
        return list;
    }
}
