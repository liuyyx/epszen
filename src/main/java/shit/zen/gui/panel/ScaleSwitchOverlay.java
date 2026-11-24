package shit.zen.gui.panel;

import java.awt.Color;
import java.util.Locale;

import net.minecraft.client.gui.GuiGraphics;

import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Renderer;
import shit.zen.render.RoundedRectangle;
import shit.zen.utils.math.LerpUtil;

/**
 * GUI 缩放切换时的全屏覆盖层：淡入 → 3 秒等待 → 淡出。
 *
 * <p>宿主 {@code PanelClickGui} 负责面板本身的淡出/等待/淡入时序，本类只绘制遮罩、
 * 等待卡片与 3 秒进度条；{@link #hide()} 由宿主在等待结束后调用。配色取自
 * {@link EpsilonGuiTheme}，文字用 {@code epsilonDefault}，沙漏图标用
 * {@code epsilonIcons}；所有宽高与圆角均钳制为非负，公共 API 保持不变。</p>
 */
public class ScaleSwitchOverlay
extends ClientBase {
    private static final String ICON_HOURGLASS = "\uEBFF";

    private static final long WAIT_MS = 3000L;
    private static final float CARD_WIDTH = 240.0f;
    private static final float CARD_HEIGHT = 118.0f;
    private static final float INSET = 14.0f;
    private static final float TITLE_SCALE = 0.82f;
    private static final float VALUE_SCALE = 1.30f;
    private static final float DETAIL_SCALE = 0.62f;
    private static final float TRACK_HEIGHT = 4.0f;

    private boolean isActive = false;
    private float alpha = 0.0f;
    private long startTime = 0L;
    private float fromScale = 1.0f;
    private float toScale = 1.0f;

    public void show(float fromScale, float toScale) {
        this.fromScale = Math.max(0.0f, fromScale);
        this.toScale = Math.max(0.0f, toScale);
        this.isActive = true;
        this.startTime = System.currentTimeMillis();
    }

    public void hide() {
        this.isActive = false;
    }

    public boolean isShowing() {
        return this.isActive;
    }

    public boolean isFullyShown() {
        return this.isActive && this.alpha >= 0.999f;
    }

    public boolean isFullyHidden() {
        return !this.isActive && this.alpha <= 0.001f;
    }

    public void render(GuiGraphics guiGraphics, int screenWidth, int screenHeight, float scale) {
        if (guiGraphics == null || (!this.isActive && this.alpha <= 0.001f)) {
            return;
        }
        this.updateAlpha();
        if (this.alpha <= 0.001f) {
            return;
        }
        float zoom = Math.max(0.0f, scale);
        float cardWidth = Math.max(0.0f, CARD_WIDTH * zoom);
        float cardHeight = Math.max(0.0f, CARD_HEIGHT * zoom);
        float cardX = ((float) screenWidth - cardWidth) * 0.5f;
        float cardY = ((float) screenHeight - cardHeight) * 0.5f;

        Renderer.render(guiGraphics, context -> {
            context.drawRectXYWH(0.0f, 0.0f, Math.max(0.0f, screenWidth),
                    Math.max(0.0f, screenHeight),
                    GlHelper.toPaint(argb(EpsilonGuiTheme.SURFACE_DIM, 0.82f * this.alpha)));
            float radius = cardRadius(cardWidth, cardHeight, EpsilonGuiTheme.PANEL_RADIUS * zoom);
            context.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(cardX, cardY, cardWidth, cardHeight, radius),
                    0.0f, 0.0f, Math.max(0.0f, EpsilonGuiTheme.PANEL_SHADOW_BLUR * zoom), 0.0f,
                    argb(EpsilonGuiTheme.SHADOW, this.alpha));
            context.drawRoundedRect(RoundedRectangle.ofXYWHR(cardX, cardY, cardWidth, cardHeight, radius),
                    GlHelper.toPaint(argb(EpsilonGuiTheme.SURFACE_CONTAINER_LOW, this.alpha)));
            drawCard(context, cardX, cardY, cardWidth, zoom, this.alpha);
        });
    }

    private void updateAlpha() {
        float target = this.isActive ? 1.0f : 0.0f;
        this.alpha = LerpUtil.lerp(this.alpha, target, 0.12f);
        if (Math.abs(this.alpha - target) <= 0.01f) {
            this.alpha = target;
        }
    }

    private void drawCard(DrawContext context, float cardX, float cardY,
                          float cardWidth, float zoom, float alpha) {
        float inset = Math.max(0.0f, INSET * zoom);
        float iconSize = Math.max(1.0f, 18.0f * zoom);
        FontRenderer iconFont = FontPresets.epsilonIcons(iconSize);
        FontRenderer titleFont = font(TITLE_SCALE, zoom);
        drawText(ICON_HOURGLASS, cardX + inset, cardY + inset + GuiTextMetrics.lineHeight(iconFont),
                iconFont, argb(EpsilonGuiTheme.PRIMARY, alpha));
        drawText("SWITCHING SCALE", cardX + inset + iconSize + 6.0f * zoom,
                cardY + inset + GuiTextMetrics.lineHeight(titleFont), titleFont,
                argb(EpsilonGuiTheme.TEXT_PRIMARY, alpha));

        FontRenderer captionFont = font(DETAIL_SCALE, zoom);
        drawText("CURRENT SCALE", cardX + inset, cardY + 36.0f * zoom, captionFont,
                argb(EpsilonGuiTheme.TEXT_MUTED, alpha));

        FontRenderer valueFont = font(VALUE_SCALE, zoom);
        String value = String.format(Locale.US, "%d%%", Math.round(this.toScale * 100.0f));
        drawCentered(value, cardX + cardWidth * 0.5f, cardY + 68.0f * zoom, valueFont,
                argb(EpsilonGuiTheme.PRIMARY, alpha));

        String detail = String.format(Locale.US, "%d%% -> %d%%",
                Math.round(this.fromScale * 100.0f), Math.round(this.toScale * 100.0f));
        drawCentered(detail, cardX + cardWidth * 0.5f, cardY + 80.0f * zoom, captionFont,
                argb(EpsilonGuiTheme.TEXT_SECONDARY, alpha));

        float trackX = cardX + inset;
        float trackWidth = Math.max(0.0f, cardWidth - inset * 2.0f);
        float trackY = cardY + 90.0f * zoom;
        float trackHeight = Math.max(0.0f, TRACK_HEIGHT * zoom);
        float trackRadius = cardRadius(trackWidth, trackHeight, trackHeight * 0.5f);
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(trackX, trackY, trackWidth, trackHeight, trackRadius),
                GlHelper.toPaint(argb(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, alpha)));
        long elapsed = Math.max(0L, System.currentTimeMillis() - this.startTime);
        float progress = Math.max(0.0f, Math.min(1.0f, (float) elapsed / (float) WAIT_MS));
        float fillWidth = trackWidth * progress;
        if (fillWidth > 0.0f && trackHeight > 0.0f) {
            context.drawRoundedRect(RoundedRectangle.ofXYWHR(trackX, trackY, fillWidth, trackHeight,
                            cardRadius(fillWidth, trackHeight, trackHeight * 0.5f)),
                    GlHelper.toPaint(argb(EpsilonGuiTheme.PRIMARY, alpha)));
        }

        drawText("Please wait...", cardX + inset, cardY + 108.0f * zoom, captionFont,
                argb(EpsilonGuiTheme.TEXT_MUTED, alpha));
    }

    private static FontRenderer font(float scale, float zoom) {
        return FontPresets.epsilonDefault(Math.max(1.0f, GuiTextMetrics.BASE_FONT_SIZE * scale * zoom));
    }

    private static void drawText(String text, float x, float y, FontRenderer font, int color) {
        GlHelper.drawText(text, x, y, font, color);
    }

    private static void drawCentered(String text, float centerX, float y, FontRenderer font, int color) {
        drawText(text, centerX - Math.max(0.0f, GlHelper.getStringWidth(text, font)) * 0.5f, y, font, color);
    }

    private static float cardRadius(float width, float height, float radius) {
        return Math.max(0.0f, Math.min(Math.max(0.0f, radius), Math.min(width, height) * 0.5f));
    }

    private static int argb(Color color, float progress) {
        float alpha = Math.max(0.0f, Math.min(1.0f, progress));
        return EpsilonGuiTheme.withAlpha(color, (int) (color.getAlpha() * alpha)).getRGB();
    }
}
