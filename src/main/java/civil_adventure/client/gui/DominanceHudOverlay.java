package civil_adventure.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 顶部轻量级地缘事件 / 势力确立 HUD 横幅：
 * 参照 Civillis 极简风格，悬浮于屏幕正上方，带有呼吸入场侧边饰条与平滑淡入淡出动效。
 * 替代遮挡准星的原版全屏大标题，保持视野通透与简约精致。
 */
public class DominanceHudOverlay {

    private static String currentTitle = "";
    private static String currentSubtitle = "";
    private static int currentColorRgb = 0xFFAA00;
    private static long startTimeMs = 0L;
    private static long totalDurationMs = 4500L;

    private static final long FADE_IN_MS = 500L;
    private static final long FADE_OUT_MS = 600L;
    private static final int BAR_WIDTH = 2;
    private static final int BAR_HEIGHT = 12;

    public static void clear() {
        currentTitle = "";
        currentSubtitle = "";
        startTimeMs = 0L;
    }

    public static void show(String title, String subtitle, int colorRgb, int durationTicks) {
        currentTitle = title != null ? title.trim() : "";
        currentSubtitle = subtitle != null ? subtitle.trim() : "";
        currentColorRgb = (colorRgb != 0) ? (colorRgb & 0xFFFFFF) : 0xFFAA00;

        long durationMs = durationTicks > 0 ? (durationTicks * 50L) : 4500L;
        totalDurationMs = Math.max(FADE_IN_MS + FADE_OUT_MS + 500L, durationMs);
        startTimeMs = System.currentTimeMillis();
    }

    public static void render(GuiGraphics guiGraphics, int screenWidth, int screenHeight) {
        if (startTimeMs <= 0L || currentTitle.isEmpty()) return;

        long elapsedMs = System.currentTimeMillis() - startTimeMs;
        if (elapsedMs >= totalDurationMs) {
            startTimeMs = 0L;
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) return;
        Font font = mc.font;
        if (font == null) return;

        // 计算当前透明度 (0.0 ~ 1.0)
        float alpha;
        long holdMs = totalDurationMs - FADE_IN_MS - FADE_OUT_MS;
        if (elapsedMs < FADE_IN_MS) {
            float t = (float) elapsedMs / (float) FADE_IN_MS;
            alpha = easeOutCubic(t);
        } else if (elapsedMs < FADE_IN_MS + holdMs) {
            alpha = 1.0f;
        } else {
            float t = (float) (elapsedMs - FADE_IN_MS - holdMs) / (float) FADE_OUT_MS;
            alpha = 1.0f - easeInCubic(t);
        }

        int a = (int) (alpha * 255.0f);
        if (a < 5) return;

        // 计算侧边饰条展开平移效果 (入场由近及远平滑滑出 6 像素)
        float travelOffset = 0.0f;
        if (elapsedMs < FADE_IN_MS) {
            float t = (float) elapsedMs / (float) FADE_IN_MS;
            travelOffset = (1.0f - easeOutCubic(t)) * 6.0f;
        }

        int titleWidth = font.width(currentTitle);
        int subtitleWidth = currentSubtitle.isEmpty() ? 0 : font.width(currentSubtitle);
        int maxTextWidth = Math.max(titleWidth, subtitleWidth);

        int cx = screenWidth / 2;
        int topY = 28; // 位于屏幕顶部安全区，不遮挡准星与顶部 BossBar

        boolean hasSubtitle = !currentSubtitle.isEmpty();
        int pillHeight = hasSubtitle ? 25 : 16;
        int pillHalfW = (maxTextWidth / 2) + 16;

        // 1. 绘制极简毛玻璃半透明暗底胶囊 (35% alpha)
        int bgAlpha = (int) (alpha * 0x55);
        int bgColor = (bgAlpha << 24);
        guiGraphics.fill(cx - pillHalfW, topY - 3, cx + pillHalfW, topY - 3 + pillHeight, bgColor);

        // 2. 绘制双侧垂直彩色主题标尺 (仿 Civillis 视觉元素与微妙阴影)
        int barAlpha = (int) (alpha * 255.0f);
        int barColor = (barAlpha << 24) | currentColorRgb;
        int barShadowColor = ((int) (barAlpha * 0.45f) << 24);

        int leftBarX = (int) (cx - (titleWidth / 2.0f) - 8.0f - travelOffset);
        int rightBarX = (int) (cx + (titleWidth / 2.0f) + 6.0f + travelOffset);
        int barY = topY - 1;

        // 标尺背部柔和暗影
        guiGraphics.fill(leftBarX + 1, barY + 1, leftBarX + 1 + BAR_WIDTH, barY + 1 + BAR_HEIGHT, barShadowColor);
        guiGraphics.fill(rightBarX + 1, barY + 1, rightBarX + 1 + BAR_WIDTH, barY + 1 + BAR_HEIGHT, barShadowColor);
        // 标尺主题色主体
        guiGraphics.fill(leftBarX, barY, leftBarX + BAR_WIDTH, barY + BAR_HEIGHT, barColor);
        guiGraphics.fill(rightBarX, barY, rightBarX + BAR_WIDTH, barY + BAR_HEIGHT, barColor);

        // 3. 绘制主标题文本 (居中，高对比亮色带阴影)
        int titleTextColor = (a << 24) | 0xFFFFFF;
        guiGraphics.drawString(font, currentTitle, cx - (titleWidth / 2), topY, titleTextColor, true);

        // 4. 绘制副标题 / 优势态标语 (若有，柔和浅灰，位于第二行)
        if (hasSubtitle) {
            int subAlpha = (int) (alpha * 210.0f);
            int subTextColor = (subAlpha << 24) | 0xCCCCCC;
            guiGraphics.drawString(font, currentSubtitle, cx - (subtitleWidth / 2), topY + 12, subTextColor, true);
        }
    }

    private static float easeOutCubic(float t) {
        float f = Math.max(0.0f, Math.min(1.0f, t)) - 1.0f;
        return f * f * f + 1.0f;
    }

    private static float easeInCubic(float t) {
        float f = Math.max(0.0f, Math.min(1.0f, t));
        return f * f * f;
    }
}
