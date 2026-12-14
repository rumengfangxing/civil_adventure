package civil_adventure.client;

import civil_adventure.client.profile.OverlayProfile;
import civil_adventure.client.profile.OverlayProfileRegistry;
import civil_adventure.config.AdventureConfig;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.network.AdventureClusterSyncPayload;
import civil_adventure.terminal.WorldTerminalStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Xaero 大地图战术覆层渲染器：
 * - 柔和冒险区外围 L 形角标（面）；
 * - 独立鲜明的【敌对城镇图钉】（点：双环堡垒菱形 + 阶位标 + 悬停显示派系/方向/剩余锚点/坐标）；
 * - 融合展示【世界终端共享情报】中的历史城镇图钉（附带录入天数与录入者，清晰辨识维度刷新后的陈旧情报）。
 */
public final class AdaptiveMapOverlayRenderer {

    private AdaptiveMapOverlayRenderer() {}

    public static void renderWorldMapOverlays(GuiGraphics guiGraphics, double cameraX, double cameraZ, double scale,
                                              int screenWidth, int screenHeight, int mouseX, int mouseY, float partialTicks) {
        if (AdventureConfig.WORLDMAP_SHADER_ENABLED != null && !AdventureConfig.WORLDMAP_SHADER_ENABLED.get()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        ResourceLocation dim = mc.level.dimension().location();

        double guiScale = mc.getWindow().getGuiScale();
        if (guiScale <= 0.0) guiScale = 1.0;
        double effectiveScale = scale / guiScale;
        if (effectiveScale <= 0.0) return;

        float timeSec = (float) ((System.currentTimeMillis() % 10000000L) / 1000.0);

        double mouseWorldX = (mouseX - screenWidth / 2.0) / effectiveScale + cameraX;
        double mouseWorldZ = (mouseY - screenHeight / 2.0) / effectiveScale + cameraZ;
        int hoverCx = (int) Math.floor(mouseWorldX / 16.0);
        int hoverCz = (int) Math.floor(mouseWorldZ / 16.0);
        long hoverChunkKey = ChunkCoordPacker.pack(hoverCx, hoverCz);

        // 1. 渲染冒险区外围角标
        List<ClientClusterCache.ZoneCluster> clusters = ClientClusterCache.getUnscoutedDangerClusters(dim);
        ClientClusterCache.ZoneCluster hoveredCluster = null;
        int hoveredClusterColor = 0xF08252;
        String hoveredClusterName = Component.translatable("civil_adventure.map.unknown_danger").getString();

        for (ClientClusterCache.ZoneCluster cluster : clusters) {
            AdventureClusterSyncPayload.FactionInfo faction = cluster.getDominantFaction();
            String factionKey = faction != null ? faction.nameKey() : null;
            OverlayProfile profile = OverlayProfileRegistry.findProfile(dim, factionKey, cluster.getEstimatedScore());
            if (profile != null && !profile.showOnWorldmap) continue;

            float bx1 = (float) ((cluster.minCx * 16.0 - cameraX) * effectiveScale + screenWidth / 2.0);
            float bz1 = (float) ((cluster.minCz * 16.0 - cameraZ) * effectiveScale + screenHeight / 2.0);
            float bx2 = (float) (((cluster.maxCx + 1) * 16.0 - cameraX) * effectiveScale + screenWidth / 2.0);
            float bz2 = (float) (((cluster.maxCz + 1) * 16.0 - cameraZ) * effectiveScale + screenHeight / 2.0);
            float bw = bx2 - bx1;
            float bh = bz2 - bz1;
            if (bx2 < 0 || bx1 > screenWidth || bz2 < 0 || bz1 > screenHeight || Math.max(bw, bh) < 10.0f) continue;

            int factionRgb = resolveFactionColor(faction, profile);
            boolean areaHit = cluster.chunkKeys.contains(hoverChunkKey);
            if (areaHit && hoveredCluster == null) {
                hoveredCluster = cluster;
                hoveredClusterColor = factionRgb;
                hoveredClusterName = resolveFactionName(faction);
            }

            if (bw >= 18.0f && bh >= 18.0f) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(timeSec * 2.4f + (cluster.minCx * 0.7f));
                double opacity = AdventureConfig.MAP_OVERLAY_OPACITY != null ? AdventureConfig.MAP_OVERLAY_OPACITY.get() : 0.45;
                int cornerAlpha = (int) Math.max(0, Math.min(255, Math.round((areaHit ? 0xCC : (0x48 + pulse * 0x2C)) * Math.max(0.15, opacity * 1.4))));
                int cornerColor = (cornerAlpha << 24) | factionRgb;
                int arm = (int) Math.max(3.0f, Math.min(7.0f, Math.min(bw, bh) * 0.22f));
                drawCornerBrackets(guiGraphics, (int) bx1, (int) bz1, (int) bx2, (int) bz2, arm, cornerColor);
            }
        }

        // 2. 渲染独立的【敌对城镇图钉】（实时城镇优先，其次叠加世界终端共享情报城镇）
        Set<UUID> renderedTownIds = new HashSet<>();
        HoveredTownTooltip hoveredTown = null;

        for (AdventureClusterSyncPayload.TownPinInfo pin : ClientClusterCache.getTownPins(dim)) {
            renderedTownIds.add(pin.id());
            float sx = (float) ((pin.x() - cameraX) * effectiveScale + screenWidth / 2.0);
            float sy = (float) ((pin.z() - cameraZ) * effectiveScale + screenHeight / 2.0);
            if (sx < -24 || sx > screenWidth + 24 || sy < -24 || sy > screenHeight + 24) continue;

            boolean hit = Math.abs(mouseX - sx) <= 10.0f && Math.abs(mouseY - sy) <= 10.0f;
            float pulse = 0.5f + 0.5f * (float) Math.sin(timeSec * 3.0f + pin.x() * 0.05f);
            int rgb = (pin.colorRgb() & 0xFFFFFF) != 0 ? (pin.colorRgb() & 0xFFFFFF) : 0xE53935;

            drawHostileTownPin(guiGraphics, mc.font, Math.round(sx), Math.round(sy), rgb, pin.tier(), hit, false, pulse);
            if (effectiveScale >= 0.35 || hit) {
                drawCompactFactionPill(guiGraphics, mc.font, Math.round(sx), Math.round(sy) + 10, pin.name(), rgb, hit);
            }
            if (hit) {
                hoveredTown = new HoveredTownTooltip(
                        pin.name(), pin.factionName(), rgb, pin.tier(), pin.directionName(),
                        pin.anchorCount(), pin.anchorless(), pin.x(), pin.y(), pin.z(), false, 0L, ""
                );
            }
        }

        for (WorldTerminalStorage.RecordedTownIntel t : ClientClusterCache.getTerminalTowns(dim)) {
            if (renderedTownIds.contains(t.townId())) continue;
            float sx = (float) ((t.x() - cameraX) * effectiveScale + screenWidth / 2.0);
            float sy = (float) ((t.z() - cameraZ) * effectiveScale + screenHeight / 2.0);
            if (sx < -24 || sx > screenWidth + 24 || sy < -24 || sy > screenHeight + 24) continue;

            boolean hit = Math.abs(mouseX - sx) <= 10.0f && Math.abs(mouseY - sy) <= 10.0f;
            int rgb = (t.colorRgb() & 0xFFFFFF) != 0 ? (t.colorRgb() & 0xFFFFFF) : 0x5CE1E6;

            drawHostileTownPin(guiGraphics, mc.font, Math.round(sx), Math.round(sy), rgb, t.tier(), hit, true, 0.3f);
            if (effectiveScale >= 0.45 || hit) {
                drawCompactFactionPill(guiGraphics, mc.font, Math.round(sx), Math.round(sy) + 10, "[终端] " + t.name(), rgb, hit);
            }
            if (hit) {
                hoveredTown = new HoveredTownTooltip(
                        t.name(), t.factionName(), rgb, t.tier(), t.directionName(),
                        t.anchorCount(), t.anchorless(), t.x(), t.y(), t.z(), true, t.recordedDay(), t.recorder()
                );
            }
        }

        // 3. 悬停详情浮窗（城镇图钉优先级高于普通冒险区）
        if (hoveredTown != null) {
            drawTownTooltipCard(guiGraphics, mc.font, mouseX, mouseY, screenWidth, screenHeight, hoveredTown);
        } else if (hoveredCluster != null) {
            drawClusterTooltipCard(guiGraphics, mc.font, mouseX, mouseY, screenWidth, screenHeight,
                    hoveredCluster, hoveredClusterName, hoveredClusterColor);
        }
    }

    private record HoveredTownTooltip(
            String name, String factionName, int rgb, int tier, String directionName,
            int anchorCount, boolean anchorless, int x, int y, int z,
            boolean fromTerminal, long recordedDay, String recorder
    ) {}

    private static int resolveFactionColor(AdventureClusterSyncPayload.FactionInfo faction, OverlayProfile profile) {
        if (faction != null && (faction.colorRgb() & 0xFFFFFF) != 0) return faction.colorRgb() & 0xFFFFFF;
        if (profile != null && (profile.borderColor & 0xFFFFFF) != 0) return profile.borderColor & 0xFFFFFF;
        return 0xF08252;
    }

    private static String resolveFactionName(AdventureClusterSyncPayload.FactionInfo faction) {
        if (faction == null || faction.nameKey() == null || faction.nameKey().isEmpty()) {
            return Component.translatable("civil_adventure.map.unknown_danger").getString();
        }
        return Component.translatable(faction.nameKey()).getString();
    }

    private static void drawCornerBrackets(GuiGraphics g, int x1, int y1, int x2, int y2, int arm, int color) {
        if (x2 - x1 < arm * 2 || y2 - y1 < arm * 2) return;
        g.fill(x1, y1, x1 + arm, y1 + 1, color);
        g.fill(x1, y1, x1 + 1, y1 + arm, color);
        g.fill(x2 - arm, y1, x2, y1 + 1, color);
        g.fill(x2 - 1, y1, x2, y1 + arm, color);
        g.fill(x1, y2 - 1, x1 + arm, y2, color);
        g.fill(x1, y2 - arm, x1 + 1, y2, color);
        g.fill(x2 - arm, y2 - 1, x2, y2, color);
        g.fill(x2 - 1, y2 - arm, x2, y2, color);
    }

    private static void drawHostileTownPin(GuiGraphics g, Font font, int cx, int cy, int rgb, int tier,
                                           boolean hovered, boolean fromTerminal, float pulse) {
        int bg = hovered ? 0xF01C1816 : (fromTerminal ? 0xBB101820 : 0xDC141110);
        int ringAlpha = hovered ? 0xFF : (fromTerminal ? 0xAA : (int) (0xC0 + pulse * 0x38));
        int border = (ringAlpha << 24) | rgb;
        int radius = hovered ? 7 : 6;

        for (int dy = -radius; dy <= radius; dy++) {
            int span = radius - Math.abs(dy);
            g.fill(cx - span, cy + dy, cx + span + 1, cy + dy + 1, bg);
        }
        for (int dy = -(radius - 1); dy <= (radius - 1); dy++) {
            int span = (radius - 1) - Math.abs(dy);
            g.fill(cx - span, cy + dy, cx - span + 1, cy + dy + 1, border);
            g.fill(cx + span, cy + dy, cx + span + 1, cy + dy + 1, border);
        }

        // 中心阶位数字
        String tStr = String.valueOf(Math.max(1, tier));
        int tw = font.width(tStr);
        g.drawString(font, tStr, cx - tw / 2, cy - 3, hovered ? 0xFFFFFFFF : (0xFF000000 | rgb), false);
    }

    private static void drawCompactFactionPill(GuiGraphics g, Font font, int cx, int topY, String text, int rgb, boolean hovered) {
        int tw = font.width(text);
        int w = tw + 10;
        int x1 = cx - w / 2;
        int y1 = topY;
        int x2 = x1 + w;
        int y2 = y1 + 12;

        int bg = hovered ? 0xE2141210 : 0xB0100E0C;
        int border = hovered ? (0xCC000000 | rgb) : 0x88332E2A;
        g.fill(x1, y1, x2, y2, bg);
        g.fill(x1, y1, x2, y1 + 1, border);
        g.fill(x1, y2 - 1, x2, y2, border);
        g.fill(x1, y1, x1 + 2, y2, 0xFF000000 | rgb);

        g.drawString(font, text, x1 + 6, y1 + 2, hovered ? 0xFFFFFFFF : 0xFFE0D8D0, true);
    }

    private static void drawTownTooltipCard(GuiGraphics g, Font font, int mouseX, int mouseY,
                                            int screenWidth, int screenHeight, HoveredTownTooltip info) {
        String anchorText = info.anchorless() ? "API 托管" : ("剩余锚点: " + info.anchorCount());
        String dirText = (info.directionName() != null && !info.directionName().isEmpty()) ? info.directionName() : "未特化";
        String line1 = info.name() + "  [Tier " + info.tier() + "]";
        String line2 = "派系: " + info.factionName() + " · 方向: " + dirText;
        String line3 = anchorText + " · 坐标 (" + info.x() + ", " + info.y() + ", " + info.z() + ")";
        String line4 = info.fromTerminal()
                ? ("终端共享情报 · 第 " + info.recordedDay() + " 天由 " + info.recorder() + " 录入")
                : "实时敌对城镇 · 摧毁全部锚点或部署压制核心应对";

        int maxW = Math.max(Math.max(font.width(line1), font.width(line2)), Math.max(font.width(line3), font.width(line4)));
        int cardW = maxW + 18;
        int cardH = 50;

        int x = mouseX + 12;
        int y = mouseY + 12;
        if (x + cardW > screenWidth - 6) x = mouseX - cardW - 8;
        if (y + cardH > screenHeight - 6) y = mouseY - cardH - 8;
        x = Math.max(6, x);
        y = Math.max(6, y);

        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 300.0F);
        g.fill(x, y, x + cardW, y + cardH, 0xF012151B);
        g.fill(x, y, x + cardW, y + 1, 0xFF3A4452);
        g.fill(x, y + cardH - 1, x + cardW, y + cardH, 0xFF3A4452);
        g.fill(x + cardW - 1, y, x + cardW, y + cardH, 0xFF3A4452);
        g.fill(x, y, x + 3, y + cardH, 0xFF000000 | info.rgb());

        g.drawString(font, line1, x + 8, y + 5, 0xFF000000 | info.rgb(), true);
        g.drawString(font, line2, x + 8, y + 16, 0xFFE2E6EC, false);
        g.drawString(font, line3, x + 8, y + 27, 0xFFB8C2CE, false);
        g.drawString(font, line4, x + 8, y + 38, info.fromTerminal() ? 0xFF66E0E8 : 0xFF9AA3AD, false);
        g.pose().popPose();
    }

    private static void drawClusterTooltipCard(GuiGraphics g, Font font, int mouseX, int mouseY,
                                               int screenWidth, int screenHeight,
                                               ClientClusterCache.ZoneCluster cluster, String factionName, int rgb) {
        int chunkCount = cluster.chunkKeys != null ? cluster.chunkKeys.size() : 1;
        String line1 = factionName;
        String line2 = Component.translatable("civil_adventure.map.unscouted_danger", chunkCount).getString();
        String line3 = Component.translatable("civil_adventure.map.suppressor_hint").getString();

        int maxW = Math.max(font.width(line1), Math.max(font.width(line2), font.width(line3)));
        int cardW = maxW + 16;
        int cardH = 38;

        int x = mouseX + 12;
        int y = mouseY + 12;
        if (x + cardW > screenWidth - 6) x = mouseX - cardW - 8;
        if (y + cardH > screenHeight - 6) y = mouseY - cardH - 8;
        x = Math.max(6, x);
        y = Math.max(6, y);

        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 300.0F);
        g.fill(x, y, x + cardW, y + cardH, 0xEC141210);
        g.fill(x, y, x + cardW, y + 1, 0xFF3E3833);
        g.fill(x, y + cardH - 1, x + cardW, y + cardH, 0xFF3E3833);
        g.fill(x + cardW - 1, y, x + cardW, y + cardH, 0xFF3E3833);
        g.fill(x, y, x + 2, y + cardH, 0xFF000000 | rgb);

        g.drawString(font, line1, x + 8, y + 5, 0xFF000000 | rgb, true);
        g.drawString(font, line2, x + 8, y + 16, 0xFFD0C8C0, false);
        g.drawString(font, line3, x + 8, y + 26, 0xFF8E867E, false);
        g.pose().popPose();
    }
}
