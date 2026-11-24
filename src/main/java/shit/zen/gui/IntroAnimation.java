package shit.zen.gui;

import java.awt.Color;

import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;

/**
 * 启动阶段的品牌淡入动画。时序取自 Epsilon 26.2 主菜单的 EASE_OUT_CUBIC 入场：
 * 850ms 入场、每项 0.065 的错峰揭示、520ms 停留、650ms 退场。字形使用
 * {@code epsilonCinzel} / {@code epsilonDefault}，颜色与强调线取自
 * {@link EpsilonGuiTheme}；所有参与绘制的宽高、半径与缩放均钳制为非负。
 */
public class IntroAnimation
extends ClientBase {
    private static volatile boolean isActive = false;

    private static final long INTRO_MS = 850L;
    private static final long HOLD_MS = 520L;
    private static final long FADE_OUT_MS = 650L;
    private static final long TOTAL_MS = INTRO_MS + HOLD_MS + FADE_OUT_MS;

    private static final float STAGGER = 0.065f;
    private static final float REVEAL_SPAN = 0.62f;
    private static final float SLIDE_DISTANCE = 31.0f;
    private static final float ZOOM_FROM = 1.32f;
    private static final float ZOOM_TO = 1.0f;
    private static final float LOGO_SIZE = 64.0f;
    private static final float EN_SIZE = 18.0f;
    private static final float EN_GAP = 12.0f;
    private static final float ACCENT_HEIGHT = 2.0f;
    private static final float GLOW_RADIUS = 6.0f;
    private static final float MAX_SCALE = 2.5f;
    private static final float BACKDROP_ALPHA = 0.78f;

    private long startTime = -1L;
    private boolean finished = false;

    public IntroAnimation() {
        isActive = true;
    }

    public static boolean isRunning() {
        return isActive;
    }

    @EventTarget(value=4)
    public void onRender(GlRenderEvent glRenderEvent) {
        if (this.finished) {
            return;
        }
        if (this.startTime < 0L) {
            this.startTime = System.currentTimeMillis();
        }
        long elapsed = Math.max(0L, System.currentTimeMillis() - this.startTime);
        if (elapsed >= TOTAL_MS) {
            this.finish();
            return;
        }

        float screenWidth = Math.max(0.0f, (float)mc.getWindow().getGuiScaledWidth());
        float screenHeight = Math.max(0.0f, (float)mc.getWindow().getGuiScaledHeight());
        if (screenWidth <= 0.0f || screenHeight <= 0.0f) {
            return;
        }

        float intro = IntroAnimation.easeOutCubic((float)elapsed / (float)INTRO_MS);
        float fadeOut = IntroAnimation.easeInCubic((float)(elapsed - INTRO_MS - HOLD_MS) / (float)FADE_OUT_MS);
        float visibility = IntroAnimation.clamp01(intro) * (1.0f - IntroAnimation.clamp01(fadeOut));
        if (visibility <= 0.0f) {
            return;
        }

        Color backdrop = EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SURFACE_DIM,
                (int)(BACKDROP_ALPHA * 255.0f * visibility));
        GlHelper.drawRect(0.0f, 0.0f, screenWidth, screenHeight, GlHelper.toPaint(backdrop));

        float zoom = IntroAnimation.nonNegative(IntroAnimation.lerp(ZOOM_FROM, ZOOM_TO, intro));
        zoom = Math.min(MAX_SCALE, Math.max(0.01f, zoom));
        float logoSize = Math.max(1.0f, Math.round(LOGO_SIZE * zoom / 2.0f) * 2.0f);
        FontRenderer zFont = FontPresets.epsilonCinzel(logoSize);
        FontRenderer enFont = FontPresets.epsilonDefault(Math.max(1.0f, EN_SIZE));

        float zAppear = IntroAnimation.easeOutCubic(IntroAnimation.staged(intro, 0.0f));
        float enAppear = IntroAnimation.easeOutCubic(IntroAnimation.staged(intro, STAGGER));

        float zWidth = IntroAnimation.nonNegative(GlHelper.getStringWidth("Z", zFont));
        float enWidth = IntroAnimation.nonNegative(GlHelper.getStringWidth("EN", enFont));
        float gap = IntroAnimation.nonNegative(EN_GAP * zoom);
        float groupWidth = IntroAnimation.nonNegative(zWidth + gap + enWidth * enAppear);
        float centerX = screenWidth * 0.5f;
        float centerY = screenHeight * 0.5f;

        float zX = IntroAnimation.nonNegative(centerX - groupWidth * 0.5f
                + (1.0f - zAppear) * SLIDE_DISTANCE * zoom);
        float enX = IntroAnimation.nonNegative(zX + zWidth + gap);
        float zCap = Math.max(1.0f, Math.abs(zFont.getMetrics().capHeight()));
        float enCap = Math.max(1.0f, Math.abs(enFont.getMetrics().capHeight()));
        float zY = IntroAnimation.nonNegative(centerY + zCap * 0.5f);
        float enY = IntroAnimation.nonNegative(centerY + enCap * 0.5f
                + (1.0f - enAppear) * 8.0f * zoom);

        int zAlpha = (int)(255.0f * visibility * zAppear);
        int zColor = IntroAnimation.alpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, zAlpha);
        int zGlow = IntroAnimation.alpha(EpsilonGuiTheme.PRIMARY_ARGB, (int)(zAlpha * 0.55f));
        GlHelper.drawTextBlurred("Z", zX, zY, zFont, zColor, zGlow,
                IntroAnimation.nonNegative(GLOW_RADIUS * zoom));

        if (enAppear > 0.001f) {
            int enColor = IntroAnimation.alpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB,
                    (int)(255.0f * visibility * enAppear));
            GlHelper.drawText("EN", enX, enY, enFont, enColor);
        }

        float accentWidth = Math.max(1.0f, Math.min(screenWidth, groupWidth * 0.68f));
        float accentHeight = Math.max(1.0f, ACCENT_HEIGHT * zoom);
        float accentRadius = Math.max(0.0f, Math.min(EpsilonGuiTheme.CARD_RADIUS * zoom,
                Math.min(accentWidth, accentHeight) * 0.5f));
        float accentX = Math.max(0.0f, Math.min(screenWidth - accentWidth, centerX - accentWidth * 0.5f));
        float accentY = Math.max(0.0f, Math.min(screenHeight - accentHeight,
                centerY + zCap * 0.5f + 14.0f * zoom));
        int accentColor = IntroAnimation.alpha(EpsilonGuiTheme.PRIMARY_ARGB,
                (int)(200.0f * visibility * zAppear));
        GlHelper.drawRoundedRect(accentX, accentY, accentWidth, accentHeight, accentRadius,
                GlHelper.toPaint(accentColor));
    }

    private void finish() {
        if (!this.finished) {
            this.finished = true;
            try {
                ZenClient.instance.getEventBus().unregister(this);
            } catch (Throwable throwable) {
                // empty catch block
            }
            isActive = false;
        }
    }

    private static float staged(float intro, float delay) {
        return IntroAnimation.clamp01((intro - delay) / REVEAL_SPAN);
    }

    private static int alpha(int argb, int value) {
        int clamped = Math.max(0, Math.min(255, value));
        return (clamped << 24) | (argb & 0xFFFFFF);
    }

    private static float nonNegative(float value) {
        return Float.isFinite(value) && value > 0.0f ? value : 0.0f;
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value) || value <= 0.0f) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    private static float easeOutCubic(float t) {
        float clamped = IntroAnimation.clamp01(t);
        return 1.0f - (1.0f - clamped) * (1.0f - clamped) * (1.0f - clamped);
    }

    private static float easeInCubic(float t) {
        float clamped = IntroAnimation.clamp01(t);
        return clamped * clamped * clamped;
    }
}
