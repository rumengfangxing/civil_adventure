package civil_adventure.client;

import civil_adventure.client.profile.OverlayProfile;
import civil_adventure.client.profile.OverlayProfileRegistry;
import civil_adventure.config.AdventureConfig;
import civil_adventure.core.ChunkCoordPacker;
import civil_adventure.network.AdventureClusterSyncPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Xaero 大地图战术覆层渲染器：
 * - 常驻：贴合真实区块外围的 L 形微弱战术角标 + 固定尺寸派系警示菱形图钉（放大时附带 1.0x 原生清晰派系短标签）
 * - 交互：鼠标悬停在危险区区块或图钉上时，按需展开深色细边框战术详情浮窗（图钉直接命中优先于区块命中）
 * [修复 MAP-01] 文案全面走 Component.translatable 本地化。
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

        List<ClientClusterCache.ZoneCluster> clusters = ClientClusterCache.getUnscoutedDangerClusters(dim);
        if (clusters.isEmpty()) return;

        double guiScale = mc.getWindow().getGuiScale();
        if (guiScale <= 0.0) guiScale = 1.0;
        double effectiveScale = scale / guiScale;
        if (effectiveScale <= 0.0) return;

        float timeSec = (float) ((System.currentTimeMillis() % 10000000L) / 1000.0);

        // 反推鼠标所在区块，用于像素级精准命中悬停
        double mouseWorldX = (mouseX - screenWidth / 2.0) / effectiveScale + cameraX;
        double mouseWorldZ = (mouseY - screenHeight / 2.0) / effectiveScale + cameraZ;
        int hoverCx = (int) Math.floor(mouseWorldX / 16.0);
        int hoverCz = (int) Math.floor(mouseWorldZ / 16.0);
        long hoverChunkKey = ChunkCoordPacker.pack(hoverCx, hoverCz);

        ClientClusterCache.ZoneCluster hoveredCluster = null;
        boolean hoveredByPin = false;
        int hoveredColorRgb = 0xF08252;
        String hoveredFactionName = Component.translatable("civil_adventure.map.unknown_danger").getString();

        List<float[]> renderedPins = new ArrayList<>();

        for (ClientClusterCache.ZoneCluster cluster : clusters) {
            AdventureClusterSyncPayload.FactionInfo faction = cluster.getDominantFaction();
            String factionKey = faction != null ? faction.nameKey() : null;
            OverlayProfile profile = OverlayProfileRegistry.findProfile(dim, factionKey, cluster.getEstimatedScore());
            if (profile != null && !profile.showOnWorldmap) {
                continue;
            }

            // 真实外接矩形屏幕坐标
            float bx1 = (float) ((cluster.minCx * 16.0 - cameraX) * effectiveScale + screenWidth / 2.0);
            float bz1 = (float) ((cluster.minCz * 16.0 - cameraZ) * effectiveScale + screenHeight / 2.0);
            float bx2 = (float) (((cluster.maxCx + 1) * 16.0 - cameraX) * effectiveScale + screenWidth / 2.0);
            float bz2 = (float) (((cluster.maxCz + 1) * 16.0 - cameraZ) * effectiveScale + screenHeight / 2.0);
            float bw = bx2 - bx1;
            float bh = bz2 - bz1;

            // 视锥剪裁
            if (bx2 < 0 || bx1 > screenWidth || bz2 < 0 || bz1 > screenHeight || Math.max(bw, bh) < 8.0f) {
                continue;
            }

            float pinX = (float) ((cluster.getCenterWorldX() - cameraX) * effectiveScale + screenWidth / 2.0);
            float pinY = (float) ((cluster.getCenterWorldZ() - cameraZ) * effectiveScale + screenHeight / 2.0);

            int factionRgb = resolveFactionColor(faction, profile);
            String factionName = resolveFactionName(faction);

            boolean pinHit = Math.abs(mouseX - pinX) <= 9.0f && Math.abs(mouseY - pinY) <= 9.0f;
            boolean areaHit = cluster.chunkKeys.contains(hoverChunkKey);
            boolean isHovered = pinHit || areaHit;

            // 图钉直接命中优先于区块面积命中
            if (pinHit || (areaHit && !hoveredByPin && hoveredCluster == null)) {
                hoveredCluster = cluster;
                hoveredByPin = pinHit;
                hoveredColorRgb = factionRgb;
                hoveredFactionName = factionName;
            }

            // 1. 贴合真实区域矩形的微弱 L 形角标
            if (bw >= 18.0f && bh >= 18.0f) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(timeSec * 2.4f + (cluster.minCx * 0.7f));
                int cornerAlpha = isHovered ? 0xDD : (int) (0x55 + pulse * 0x35);
                int cornerColor = (cornerAlpha << 24) | factionRgb;
                int arm = (int) Math.max(3.0f, Math.min(7.0f, Math.min(bw, bh) * 0.22f));
                drawCornerBrackets(guiGraphics, (int) bx1, (int) bz1, (int) bx2, (int) bz2, arm, cornerColor);
            }

            // 2. 质心固定尺寸精致菱形图钉（过滤小于 3 区块的碎块或距离过近的重叠点，除非被悬停）
            int chunkCount = cluster.chunkKeys != null ? cluster.chunkKeys.size() : 0;
            if (chunkCount < 3 && !isHovered) {
                continue;
            }

            boolean tooClose = false;
            if (!isHovered) {
                for (float[] prev : renderedPins) {
                    float dx = pinX - prev[0];
                    float dy = pinY - prev[1];
                    if (dx * dx + dy * dy < 32.0f * 32.0f) {
                        tooClose = true;
                        break;
                    }
                }
            }
            if (tooClose) continue;
            renderedPins.add(new float[]{pinX, pinY});

            float pulse = 0.5f + 0.5f * (float) Math.sin(timeSec * 3.0f + cluster.minCz * 0.9f);
            drawTacticalDiamondPin(guiGraphics, Math.round(pinX), Math.round(pinY), factionRgb, isHovered, pulse);

            // 3. 放大视图 LOD：当区块屏幕尺寸够宽敞时，在图钉下方以 1.0x 原生清晰字体显示简短派系名
            if ((bw >= 64.0f && bh >= 32.0f && chunkCount >= 4) || isHovered) {
                drawCompactFactionPill(guiGraphics, mc.font, Math.round(pinX), Math.round(pinY) + 9, factionName, factionRgb, isHovered);
            }
        }

        // 4. 悬停详情浮窗（最后绘制以确保置于最顶层）
        if (hoveredCluster != null) {
            drawHoverTooltipCard(guiGraphics, mc.font, mouseX, mouseY, screenWidth, screenHeight,
                    hoveredCluster, hoveredFactionName, hoveredColorRgb);
        }
    }

    private static int resolveFactionColor(AdventureClusterSyncPayload.FactionInfo faction, OverlayProfile profile) {
        if (faction != null && (faction.colorRgb() & 0xFFFFFF) != 0) {
            return faction.colorRgb() & 0xFFFFFF;
        }
        if (profile != null && (profile.borderColor & 0xFFFFFF) != 0) {
            return profile.borderColor & 0xFFFFFF;
        }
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

    private static void drawTacticalDiamondPin(GuiGraphics g, int cx, int cy, int rgb, boolean hovered, float pulse) {
        int bg = hovered ? 0xEE1A1614 : 0xCC12100E;
        int border = (hovered ? 0xFF000000 : ((int) (0xBB + pulse * 0x35) << 24)) | rgb;
        int core = hovered ? 0xFFFFFFFF : ((0xD0 << 24) | rgb);

        for (int dy = -5; dy <= 5; dy++) {
            int span = 5 - Math.abs(dy);
            g.fill(cx - span, cy + dy, cx + span + 1, cy + dy + 1, bg);
        }
        for (int dy = -4; dy <= 4; dy++) {
            int span = 4 - Math.abs(dy);
            g.fill(cx - span, cy + dy, cx - span + 1, cy + dy + 1, border);
            g.fill(cx + span, cy + dy, cx + span + 1, cy + dy + 1, border);
        }
        g.fill(cx - 1, cy, cx + 2, cy + 1, core);
        g.fill(cx, cy - 1, cx + 1, cy + 2, core);
    }

    private static void drawCompactFactionPill(GuiGraphics g, Font font, int cx, int topY, String text, int rgb, boolean hovered) {
        int tw = font.width(text);
        int w = tw + 10;
        int x1 = cx - w / 2;
        int y1 = topY;
        int x2 = x1 + w;
        int y2 = y1 + 12;

        int bg = hovered ? 0xDD141210 : 0xAA100E0C;
        int border = hovered ? (0xCC000000 | rgb) : 0x88332E2A;
        g.fill(x1, y1, x2, y2, bg);
        g.fill(x1, y1, x2, y1 + 1, border);
        g.fill(x1, y2 - 1, x2, y2, border);
        g.fill(x1, y1, x1 + 2, y2, 0xFF000000 | rgb);

        g.drawString(font, text, x1 + 6, y1 + 2, hovered ? 0xFFFFFFFF : 0xFFE0D8D0, true);
    }

    private static void drawHoverTooltipCard(GuiGraphics g, Font font, int mouseX, int mouseY,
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
