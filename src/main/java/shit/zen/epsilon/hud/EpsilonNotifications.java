package shit.zen.epsilon.hud;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.manager.EpsilonNotificationManager.Entry;
import shit.zen.epsilon.manager.EpsilonNotificationManager.Mode;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.Rectangle;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Notifications HUD element to MC 1.20.1.
 *
 * <p>Epsilon's Lumin render graph, UiTree scopes and icon font do not exist here;
 * its backdrop blur shader is replaced by {@link RenderUtil#drawBlurredRect}.
 * The three notification styles are drawn with
 * {@link DrawContext} primitives and {@link FontRenderer} metrics through
 * {@link GlRenderEvent}; animation timings, geometry and text fitting follow
 * the original implementation.</p>
 */
public class EpsilonNotifications extends HudElement {

    public static EpsilonNotifications INSTANCE;

    private static final float QUANTUM_WIDTH = 160.0f;
    private static final float QUANTUM_HEIGHT = 30.0f;
    private static final float QUANTUM_RADIUS = 9.0f;
    private static final float QUANTUM_ICON_SIZE = 18.0f;
    private static final String WARNING_ICON = "\uf083";
    private static final float QUANTUM_PADDING = 8.0f;
    private static final float QUANTUM_CONTENT_GAP = 6.0f;
    private static final float QUANTUM_GAP = 5.0f;
    private static final float QUANTUM_SLIDE_MARGIN = 12.0f;
    private static final long QUANTUM_TRANSITION = 200L;

    private static final float AKARIN_MIN_WIDTH = 110.0f;
    private static final float AKARIN_HEIGHT = 29.0f;
    private static final float AKARIN_RADIUS = 6.0f;
    private static final float AKARIN_TEXT_X = 6.0f;
    private static final float AKARIN_RIGHT_PADDING = 6.0f;
    private static final float AKARIN_STRIPE_WIDTH = 1.5f;
    private static final float AKARIN_GAP = 5.0f;
    private static final float AKARIN_SLIDE_MARGIN = 10.0f;
    private static final long AKARIN_TRANSITION = 200L;

    private static final float NVIDIA_ACCENT_WIDTH = 2.4f;
    private static final float NVIDIA_TEXT_PADDING = 6.0f;
    private static final float NVIDIA_GAP = 3.0f;
    private static final float NVIDIA_LINE_GAP = 1.8f;
    private static final float NVIDIA_SUBTITLE_SCALE = 0.92f;

    public final ModeSetting style = new ModeSetting("Style", "NVIDIA", "Quantum", "Akarin").withDefault("Quantum");
    public final NumberSetting scale = new NumberSetting("Scale", 1.0, 0.5, 2.0, 0.05);
    public final NumberSetting fontScale = new NumberSetting("Font Scale", 0.8, 0.5, 2.0, 0.05);

    public final ColorSetting quantumBackgroundColor = new ColorSetting("Background Color", new Color(0, 0, 0, 50),
            () -> this.style.is("Quantum"));
    public final BooleanSetting quantumBackgroundBlur = new BooleanSetting("Background Blur", true,
            () -> this.style.is("Quantum"));
    public final NumberSetting quantumBlurStrength = new NumberSetting("Blur Strength", 5.0, 1.0, 20.0, 1.0,
            () -> this.style.is("Quantum") && this.quantumBackgroundBlur.getValue());

    public final NumberSetting quantumDisplayTime = new NumberSetting("Quantum Display Time", 5000, 500, 10000, 100,
            () -> this.style.is("Quantum"));
    public final BooleanSetting quantumDropShadow = new BooleanSetting("Drop Shadow", true,
            () -> this.style.is("Quantum"));
    public final NumberSetting quantumShadowBlur = new NumberSetting("Shadow Blur", 10.0, 2.0, 32.0, 1.0,
            () -> this.style.is("Quantum") && this.quantumDropShadow.getValue());

    public final ColorSetting quantumShadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 110),
            () -> this.style.is("Quantum") && this.quantumDropShadow.getValue());

    public final BooleanSetting akarinBackgroundBlur = new BooleanSetting("Akarin Background Blur", true,
            () -> this.style.is("Akarin"));
    public final NumberSetting akarinBlurStrength = new NumberSetting("Akarin Blur Strength", 15.0, 1.0, 30.0, 1.0,
            () -> this.style.is("Akarin") && this.akarinBackgroundBlur.getValue());
    public final NumberSetting akarinDisplayTime = new NumberSetting("Akarin Display Time", 800, 500, 10000, 100,
            () -> this.style.is("Akarin"));
    public final NumberSetting akarinBackgroundAlpha = new NumberSetting("Akarin Background Alpha", 80, 0, 255, 1,
            () -> this.style.is("Akarin"));
    public final NumberSetting akarinRadius = new NumberSetting("Akarin Radius", AKARIN_RADIUS, 0.0, 14.0, 0.5,
            () -> this.style.is("Akarin"));

    public final NumberSetting nvidiaDisplayTime = new NumberSetting("Display Time", 2000, 500, 5000, 100,
            () -> this.style.is("NVIDIA"));
    public final NumberSetting nvidiaWidth = new NumberSetting("Width", 120, 80, 300, 1,
            () -> this.style.is("NVIDIA"));
    public final NumberSetting nvidiaHeight = new NumberSetting("Height", 30, 24, 80, 1,
            () -> this.style.is("NVIDIA"));
    public final NumberSetting nvidiaBackgroundAlpha = new NumberSetting("Background Alpha", 145, 0, 255, 1,
            () -> this.style.is("NVIDIA"));
    public final NumberSetting subtitleYOffset = new NumberSetting("Subtitle Y Offset", 0.4, -10.0, 20.0, 0.1,
            () -> this.style.is("NVIDIA"));

    private final FontRenderer textFont = FontPresets.epsilonDefault(GuiTextMetrics.BASE_FONT_SIZE);
    private final FontRenderer iconFont = FontPresets.epsilonIcons(GuiTextMetrics.BASE_FONT_SIZE);
    private final Map<Entry, SpringState> quantumStates = new IdentityHashMap<>();

    public EpsilonNotifications() {
        super("Notifications");
        INSTANCE = this;
        EpsilonNotificationManager.INSTANCE.setDisplayTimeSupplier(this::getDisplayTime);
        setX(3.2f);
        setY(3.2f);
        setWidth(QUANTUM_WIDTH);
        setHeight(QUANTUM_HEIGHT);
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        // All notification geometry is emitted through DrawContext in onGlRender.
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        EpsilonNotificationManager manager = EpsilonNotificationManager.INSTANCE;
        manager.update();
        Entry preview = isHudEditorOpen()
                ? EpsilonNotificationManager.preview("Resident Mode", "Drag to adjust position",
                        this.style.is("Quantum") ? Mode.INFO : Mode.SUCCESS)
                : null;
        if (manager.isEmpty() && preview == null) return;

        DrawContext context = event.drawContext();
        context.save();
        try {
            if (this.style.is("Quantum")) {
                renderQuantum(context, x, y, preview);
            } else if (this.style.is("Akarin")) {
                renderAkarin(context, x, y, preview);
            } else {
                renderNvidia(context, x, y, preview);
            }
        } finally {
            context.restore();
        }
    }

    public void onSettings() {
        this.quantumStates.clear();
    }

    private enum HorizontalAnchor { LEFT, CENTER, RIGHT }

    private enum VerticalAnchor { TOP, CENTER, BOTTOM }

    private static boolean isHudEditorOpen() {
        if (mc == null || mc.screen == null) return false;
        String name = mc.screen.getClass().getName().toLowerCase(Locale.ROOT);
        return name.contains("hud") && name.contains("editor");
    }

    private HorizontalAnchor horizontalAnchor() {
        if (mc == null || mc.getWindow() == null) return HorizontalAnchor.LEFT;
        float screenWidth = mc.getWindow().getGuiScaledWidth();
        float splitLeft = screenWidth / 3.0f;
        boolean left = getX() <= splitLeft;
        boolean right = getX() + getWidth() >= splitLeft * 2.0f;
        if ((left && right) || (!left && !right)) return HorizontalAnchor.CENTER;
        return left ? HorizontalAnchor.LEFT : HorizontalAnchor.RIGHT;
    }

    private VerticalAnchor verticalAnchor() {
        if (mc == null || mc.getWindow() == null) return VerticalAnchor.TOP;
        float screenHeight = mc.getWindow().getGuiScaledHeight();
        float splitTop = screenHeight / 3.0f;
        boolean top = getY() <= splitTop;
        boolean bottom = getY() + getHeight() >= splitTop * 2.0f;
        if ((top && bottom) || (!top && !bottom)) return VerticalAnchor.CENTER;
        return top ? VerticalAnchor.TOP : VerticalAnchor.BOTTOM;
    }

    public int getDisplayTime() {
        if (this.style.is("Quantum")) return this.quantumDisplayTime.getValue().intValue();
        if (this.style.is("Akarin")) return this.akarinDisplayTime.getValue().intValue();
        return this.nvidiaDisplayTime.getValue().intValue();
    }

    public float getScale() {
        return this.scale.getValue().floatValue();
    }

    public float getFontScale() {
        return this.fontScale.getValue().floatValue();
    }

    public void clearQuantum() {
        this.quantumStates.clear();
    }

    // ------------------------------------------------------------------ Quantum

    private void renderQuantum(DrawContext context, float boundsX, float boundsY, Entry preview) {
        List<Entry> entries = snapshot();
        entries.removeIf(entry -> quantumProgress(entry) <= 0.001f);
        Collections.reverse(entries);
        if (entries.isEmpty() && preview != null) entries.add(preview);
        if (entries.isEmpty()) return;

        float s = getScale();
        float toastWidth = QUANTUM_WIDTH * s;
        float toastHeight = QUANTUM_HEIGHT * s;
        float gap = QUANTUM_GAP * s;
        setWidth(toastWidth);
        setHeight((QUANTUM_HEIGHT * entries.size() + QUANTUM_GAP * (entries.size() - 1)) * s);
        // Entry.equals() treats two replaceable entries with the same id as equal, so
        // retainAll() would keep stale keys forever. Prune by identity instead.
        this.quantumStates.keySet().removeIf(key -> {
            for (Entry entry : entries) {
                if (entry == key) {
                    return false;
                }
            }
            return true;
        });

        HorizontalAnchor horizontalAnchor = horizontalAnchor();
        boolean stackUp = verticalAnchor() == VerticalAnchor.BOTTOM;
        float targetY = stackUp ? boundsY + getHeight() - toastHeight : boundsY;
        for (Entry entry : entries) {
            float progress = quantumProgress(entry);
            SpringState state = this.quantumStates.computeIfAbsent(entry, ignored -> new SpringState());
            float renderY = state.update(targetY);
            renderQuantumToast(context, entry, boundsX, renderY, toastWidth, toastHeight, s,
                    progress, horizontalAnchor);
            targetY += stackUp ? -(toastHeight + gap) : toastHeight + gap;
        }
    }

    private void renderQuantumToast(DrawContext context, Entry entry, float boundsX, float y,
                                    float width, float height, float s, float progress,
                                    HorizontalAnchor horizontalAnchor) {
        float eased = smoothStep(progress);
        float direction = horizontalAnchor == HorizontalAnchor.LEFT ? -1.0f : 1.0f;
        float actualX = boundsX + direction * (1.0f - eased) * (width + QUANTUM_SLIDE_MARGIN * s);
        int alpha = Math.round(255.0f * eased);
        float radius = Math.max(0.0f, QUANTUM_RADIUS * s);
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float blurStrength = Math.max(0.0f, this.quantumBlurStrength.getValue().floatValue());
        if (this.quantumBackgroundBlur.getValue() && blurStrength > 0.0f
                && safeWidth > 0.0f && safeHeight > 0.0f) {
            RenderUtil.drawBlurredRect(context.getPoseStack(), actualX, y, safeWidth, safeHeight, radius,
                    blurStrength, 1.0f, 0xFFFFFFFF);
        }
        if (this.quantumDropShadow.getValue()) {
            // The source shadow is centred on the toast and extends one blur radius on every side.
            context.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(actualX, y, safeWidth, safeHeight, radius),
                    0.0f, 0.0f, Math.max(0.0f, 2.0f * this.quantumShadowBlur.getValue().floatValue() * s), 0.0f,
                    this.quantumShadowColor.getValue().getRGB());
        }
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(actualX, y, safeWidth, safeHeight, radius),
                fill(withAlpha(this.quantumBackgroundColor.getValue().getRGB(), eased)));

        float iconSize = QUANTUM_ICON_SIZE * s;
        float iconX = actualX + QUANTUM_PADDING * s;
        float iconY = y + (safeHeight - iconSize) * 0.5f;
        drawQuantumIcon(context, entry.getMode(), iconX, iconY, iconSize, alpha);

        float contentX = iconX + iconSize + QUANTUM_CONTENT_GAP * s;
        float contentRight = actualX + safeWidth - QUANTUM_PADDING * s;
        context.save();
        context.clip(Rectangle.ofXYWH(actualX, y, safeWidth, safeHeight));
        quantumContent(context, entry, contentX, contentRight, y, height, s, getFontScale(), alpha);
        context.restore();
    }

    private void quantumContent(DrawContext context, Entry entry, float x, float right, float y,
                                float height, float s, float fontScale, int alpha) {
        float titleScale = fitScale(entry.getTitle(), fontScale * s, right - x);
        float subScale = fitScale(entry.getSubTitle(), titleScale * 0.86f, right - x);
        boolean hasSub = !entry.getSubTitle().isEmpty();
        float titleHeight = textHeight(titleScale);
        float subHeight = hasSub ? textHeight(subScale) : 0.0f;
        float lineGap = hasSub ? 1.5f * s : 0.0f;
        float contentHeight = titleHeight + lineGap + subHeight;
        float titleY = y + (height - contentHeight) * 0.5f;
        drawText(context, entry.getTitle(), x, titleY, titleScale,
                ColorUtil.fromARGB(255, 255, 255, alpha));
        if (hasSub) {
            drawText(context, entry.getSubTitle(), x, titleY + titleHeight + lineGap, subScale,
                    ColorUtil.fromARGB(255, 255, 255, Math.round(alpha * 0.7f)));
        }
    }

    private void drawQuantumIcon(DrawContext context, Mode mode, float x, float y, float size, int alpha) {
        float iconScale = size / 48.0f;
        float cx = x + size * 0.5f;
        float cy = y + size * 0.5f;
        int color = quantumColor(mode, alpha);
        float time = System.nanoTime() / 1_000_000_000.0f;

        switch (mode) {
            case SUCCESS: {
                dashedCircle(context, cx, cy, 22.0f * iconScale, 2.0f * iconScale, 16.0f, 12.0f,
                        withAlpha(color, 0.2f));
                float phase = positiveModulo(time, 2.5f) / 2.5f;
                if (phase < 0.4f) {
                    float local = phase < 0.15f ? phase / 0.15f : (phase - 0.15f) / 0.25f;
                    float ringScale = phase < 0.15f ? 0.8f + 0.3f * local : 1.1f + 0.2f * local;
                    float ringAlpha = phase < 0.15f ? 0.4f * local : 0.4f * (1.0f - local);
                    circle(context, cx, cy, 18.0f * iconScale * ringScale,
                            2.0f * iconScale, withAlpha(color, ringAlpha));
                }
                float check = clamp(positiveModulo(time, 3.0f) / 0.7f, 0.0f, 1.0f);
                float x1 = cx - 10.0f * iconScale;
                float x2 = cx - 3.0f * iconScale;
                float y2 = cy + 7.0f * iconScale;
                progressLine(context, x1, cy, x2, y2, 1.4f * iconScale, check * 1.85f, color);
                progressLine(context, x2, y2, cx + 10.0f * iconScale, cy - 7.0f * iconScale,
                        1.4f * iconScale, (check - 0.46f) * 1.85f, color);
                break;
            }
            case INFO: {
                circle(context, cx, cy, 20.0f * iconScale, 0.5f * iconScale, withAlpha(color, 0.2f));
                circle(context, cx, cy, 12.0f * iconScale, 0.5f * iconScale, withAlpha(color, 0.1f));
                float angle = positiveModulo(time, 4.0f) / 4.0f * 360.0f;
                gradientArc(context, cx, cy, 15.5f * iconScale, 9.0f * iconScale,
                        angle - 90.0f, 78.0f, false, angle, alpha, 0.12f, 0.38f);
                float[][] points = {{14.0f, -6.0f, 0.2f}, {-14.0f, 6.0f, 0.8f}, {4.0f, 16.0f, 1.4f}};
                for (float[] point : points) {
                    float pointPhase = positiveModulo(time - point[2], 2.0f) / 2.0f;
                    float pulse = pointPhase < 0.5f ? pointPhase * 2.0f : (1.0f - pointPhase) * 2.0f;
                    dot(context, cx + point[0] * iconScale, cy + point[1] * iconScale,
                            (0.75f + pulse * 0.45f) * iconScale, withAlpha(color, pulse));
                }
                dot(context, cx, cy, 1.5f * iconScale, color);
                break;
            }
            case WARNING: {
                float renderScale = iconScale * 48.0f / QUANTUM_ICON_SIZE;
                circle(context, cx, cy, 10.2f * renderScale, 0.45f * renderScale, withAlpha(color, 0.16f));
                circle(context, cx, cy, 8.0f * renderScale, 0.35f * renderScale, withAlpha(color, 0.09f));
                float sweep = 58.0f + 10.0f * (0.5f + 0.5f * (float) Math.sin(time * 1.4f));
                float angle = positiveModulo(time * 38.0f, 360.0f);
                gradientArc(context, cx, cy, 11.0f * renderScale, 1.15f * renderScale,
                        angle, sweep, true, angle - 90.0f, alpha, 0.12f, 0.32f);
                float pulse = positiveModulo(time, 2.8f) / 2.8f;
                float pulseWave = pulse < 0.5f ? pulse * 2.0f : (1.0f - pulse) * 2.0f;
                circle(context, cx, cy, (11.4f + pulseWave * 1.1f) * renderScale, 0.3f * renderScale,
                        withAlpha(color, 0.04f + pulseWave * 0.05f));
                float iconWidth = this.iconFont.getWidth(WARNING_ICON) * renderScale;
                float iconHeight = this.iconFont.getBounds(WARNING_ICON).getHeight() * renderScale;
                context.save();
                try {
                    context.translate(cx - iconWidth * 0.5f, cy - iconHeight * 0.5f);
                    context.scale(renderScale, renderScale);
                    context.drawString(WARNING_ICON, 0.0f, 0.0f, this.iconFont, fill(color));
                } finally {
                    context.restore();
                }
                break;
            }
            case ERROR: {
                float phase = positiveModulo(time, 2.0f) / 2.0f;
                if (phase < 0.6f) {
                    float local = phase < 0.3f ? phase / 0.3f : (phase - 0.3f) / 0.3f;
                    float ringScale = phase < 0.3f ? 1.4f - 0.4f * local : 1.0f - 0.3f * local;
                    float ringAlpha = phase < 0.3f ? 0.4f * local : 0.4f * (1.0f - local);
                    dashedCircle(context, cx, cy, 20.0f * iconScale * ringScale, 1.0f * iconScale,
                            22.0f, 18.0f, withAlpha(color, ringAlpha));
                }
                float crossTime = positiveModulo(time, 2.0f);
                float first = clamp((crossTime - 0.1f) / 0.4f, 0.0f, 1.0f);
                float second = clamp((crossTime - 0.2f) / 0.4f, 0.0f, 1.0f);
                progressLine(context, cx - 8.0f * iconScale, cy - 8.0f * iconScale,
                        cx + 8.0f * iconScale, cy + 8.0f * iconScale, 1.4f * iconScale, first, color);
                progressLine(context, cx + 8.0f * iconScale, cy - 8.0f * iconScale,
                        cx - 8.0f * iconScale, cy + 8.0f * iconScale, 1.4f * iconScale, second, color);
                break;
            }
        }
    }

    private float quantumProgress(Entry entry) {
        float enter = entry.shouldSkipIntroAnim()
                ? 1.0f
                : clamp(entry.getElapsedTime() / (float) QUANTUM_TRANSITION, 0.0f, 1.0f);
        long exitTime = entry.getExitTime();
        if (exitTime < 0L) return enter;
        return 1.0f - clamp(exitTime / (float) QUANTUM_TRANSITION, 0.0f, 1.0f);
    }

    // ------------------------------------------------------------------- Akarin

    private void renderAkarin(DrawContext context, float boundsX, float boundsY, Entry preview) {
        List<Entry> entries = snapshot();
        entries.removeIf(entry -> akarinProgress(entry) <= 0.001f);
        Collections.reverse(entries);
        if (entries.isEmpty() && preview != null) entries.add(preview);
        if (entries.isEmpty()) return;

        float s = getScale();
        float boundsWidth = akarinWidth(entries, s);
        setWidth(boundsWidth);
        setHeight(akarinTotalHeight(entries.size(), s));

        HorizontalAnchor horizontalAnchor = horizontalAnchor();
        boolean stackUp = verticalAnchor() == VerticalAnchor.BOTTOM;
        float cardHeight = AKARIN_HEIGHT * s;
        float gap = AKARIN_GAP * s;
        float targetY = stackUp ? boundsY + getHeight() - cardHeight : boundsY;
        for (Entry entry : entries) {
            float cardWidth = akarinWidth(Collections.singletonList(entry), s);
            float baseX = horizontalAnchor == HorizontalAnchor.RIGHT
                    ? boundsX + boundsWidth - cardWidth
                    : horizontalAnchor == HorizontalAnchor.CENTER
                            ? boundsX + (boundsWidth - cardWidth) * 0.5f
                            : boundsX;
            renderAkarinToast(context, entry, baseX, targetY, cardWidth, cardHeight, s,
                    akarinProgress(entry), horizontalAnchor);
            targetY += stackUp ? -(cardHeight + gap) : cardHeight + gap;
        }
    }

    private void renderAkarinToast(DrawContext context, Entry entry, float boundsX, float y,
                                   float width, float height, float s, float progress,
                                   HorizontalAnchor horizontalAnchor) {
        float eased = easeOutCubic(progress);
        float direction = horizontalAnchor == HorizontalAnchor.LEFT ? -1.0f : 1.0f;
        float actualX = boundsX + direction * (1.0f - eased) * (width + AKARIN_SLIDE_MARGIN * s);
        int alpha = Math.round(255.0f * eased);
        float radius = Math.max(0.0f, this.akarinRadius.getValue().floatValue() * s);
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float blurStrength = Math.max(0.0f, this.akarinBlurStrength.getValue().floatValue() * Math.max(0.0f, s));
        if (this.akarinBackgroundBlur.getValue() && blurStrength > 0.0f
                && safeWidth > 0.0f && safeHeight > 0.0f) {
            RenderUtil.drawBlurredRect(context.getPoseStack(), actualX, y, safeWidth, safeHeight, radius,
                    blurStrength, 1.0f, 0xFFFFFFFF);
        }
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(actualX, y, safeWidth, safeHeight, radius),
                fill(ColorUtil.fromARGB(8, 12, 22,
                        Math.round(this.akarinBackgroundAlpha.getValue().floatValue() * eased))));

        float stripeY = y + 5.0f * s;
        float stripeHeight = Math.max(4.0f * s, textHeight(akarinTitleScale(s)) * 0.68f);
        int topTheme = themeColor(0, 0L, entry.getMode().rgb());
        int bottomTheme = themeColor(1, 1L, tint(entry.getMode().rgb(), 0.6f));
        int topColor = withAbsoluteAlpha(topTheme, Math.round(alpha * 0.13f));
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(actualX - 0.2f * s, stripeY - 1.5f * s,
                        (AKARIN_STRIPE_WIDTH + 1.5f) * s, stripeHeight + 3.0f * s, 2.0f * s),
                fill(topColor));
        Paint gradient = new Paint().setGradCoords(new Paint.GradientCoords(
                actualX, stripeY, actualX, stripeY + stripeHeight,
                withAbsoluteAlpha(topTheme, alpha),
                withAbsoluteAlpha(bottomTheme, alpha)));
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(actualX, stripeY,
                AKARIN_STRIPE_WIDTH * s, stripeHeight, AKARIN_STRIPE_WIDTH * 0.5f * s), gradient);

        float textX = actualX + AKARIN_TEXT_X * s;
        float titleScale = akarinTitleScale(s);
        float statusScale = akarinStatusScale(s);
        drawText(context, "Module", textX, y + 4.5f * s, titleScale,
                ColorUtil.fromARGB(244, 246, 250, alpha));
        context.save();
        context.clip(Rectangle.ofXYWH(actualX, y, safeWidth, safeHeight));
        drawText(context, akarinStatusText(entry), textX, y + 15.5f * s, statusScale,
                ColorUtil.fromARGB(244, 246, 250, Math.round(alpha * (160.0f / 255.0f))));
        context.restore();
    }

    private static int themeColor(int index, long offsetStep, int fallbackRgb) {
        EpsilonModuleList moduleList = EpsilonModuleList.INSTANCE;
        if (moduleList == null) return fallbackRgb;
        Color color = moduleList.getThemeColor(index, offsetStep);
        return color == null ? fallbackRgb : color.getRGB();
    }

    private float akarinWidth(List<Entry> entries, float s) {
        float maxWidth = AKARIN_MIN_WIDTH * s;
        float titleScale = akarinTitleScale(s);
        float statusScale = akarinStatusScale(s);
        for (Entry entry : entries) {
            maxWidth = Math.max(maxWidth, AKARIN_TEXT_X * s
                    + Math.max(textWidth("Module", titleScale),
                            textWidth(akarinStatusText(entry), statusScale))
                    + AKARIN_RIGHT_PADDING * s);
        }
        return maxWidth;
    }

    private static float akarinTotalHeight(int count, float s) {
        if (count <= 0) return AKARIN_HEIGHT * s;
        return (AKARIN_HEIGHT * count + AKARIN_GAP * (count - 1)) * s;
    }

    private float akarinTitleScale(float s) {
        return Math.max(0.25f, getFontScale() * 0.95f * s);
    }

    private float akarinStatusScale(float s) {
        return Math.max(0.25f, getFontScale() * s);
    }

    private static String akarinStatusText(Entry entry) {
        String title = entry.getTitle();
        String subTitle = entry.getSubTitle();
        if (subTitle.isEmpty()) return title;
        if (title.isEmpty()) return subTitle;
        return subTitle + " " + title;
    }

    private float akarinProgress(Entry entry) {
        float enter = entry.shouldSkipIntroAnim()
                ? 1.0f
                : clamp(entry.getElapsedTime() / (float) AKARIN_TRANSITION, 0.0f, 1.0f);
        long exitTime = entry.getExitTime();
        if (exitTime < 0L) return enter;
        return enter * (1.0f - clamp(exitTime / (float) AKARIN_TRANSITION, 0.0f, 1.0f));
    }

    // ------------------------------------------------------------------ NVIDIA

    private enum NvidiaStage { ENTER_BAR, ENTER_CONTENT, SHOW, EXIT_CONTENT, EXIT_BAR, HIDDEN }

    private record NvidiaFrame(NvidiaStage stage, float progress, float occupied) {
    }

    private record NvidiaEntry(Entry notification, NvidiaFrame frame) {
    }

    private void renderNvidia(DrawContext context, float boundsX, float boundsY, Entry preview) {
        float s = getScale();
        float boxWidth = this.nvidiaWidth.getValue().floatValue() * s;
        float boxHeight = this.nvidiaHeight.getValue().floatValue() * s;
        float spacing = boxHeight + NVIDIA_GAP * s;
        float textScale = getFontScale() * s;
        int backgroundAlpha = this.nvidiaBackgroundAlpha.getValue().intValue();

        List<NvidiaEntry> entries = new ArrayList<>();
        for (Entry notification : snapshot()) {
            NvidiaFrame frame = nvidiaFrame(notification, spacing);
            if (frame.stage() == NvidiaStage.HIDDEN) continue;
            entries.add(new NvidiaEntry(notification, frame));
        }
        if (entries.isEmpty() && preview != null) {
            entries.add(new NvidiaEntry(preview, new NvidiaFrame(NvidiaStage.SHOW, 1.0f, spacing)));
        }
        if (entries.isEmpty()) return;

        setWidth(boxWidth);
        setHeight(boxHeight);

        float totalOccupied = 0.0f;
        for (NvidiaEntry entry : entries) {
            totalOccupied += entry.frame().occupied();
        }
        float resolvedHeight = Math.max(boxHeight, totalOccupied);
        HorizontalAnchor horizontalAnchor = horizontalAnchor();
        float currentY = verticalAnchor() == VerticalAnchor.BOTTOM
                ? boundsY + boxHeight - resolvedHeight : boundsY;
        for (NvidiaEntry entry : entries) {
            NvidiaFrame frame = entry.frame();
            if (frame.stage() == NvidiaStage.ENTER_BAR || frame.stage() == NvidiaStage.EXIT_BAR) {
                float width = boxWidth * frame.progress();
                float barX = horizontalAnchor == HorizontalAnchor.LEFT
                        ? boundsX : boundsX + boxWidth - width;
                context.drawRectXYWH(barX, currentY, width, boxHeight,
                        fill(entry.notification().getMode().rgb()));
            } else {
                renderNvidiaContent(context, entry.notification(), boundsX, currentY, boxWidth, boxHeight,
                        s, textScale, backgroundAlpha, frame.progress(), horizontalAnchor);
            }
            currentY += frame.occupied();
        }
    }

    private void renderNvidiaContent(DrawContext context, Entry entry, float x, float y, float boxWidth,
                                     float boxHeight, float s, float textScale, int backgroundAlpha,
                                     float progress, HorizontalAnchor horizontalAnchor) {
        context.drawRectXYWH(x, y, boxWidth, boxHeight,
                fill(ColorUtil.fromARGB(0, 0, 0, backgroundAlpha)));
        boolean clip = nvidiaTextExceedsBox(entry, boxWidth, boxHeight, s, textScale);
        if (clip) context.save();
        try {
            if (clip) context.clip(Rectangle.ofXYWH(x, y, boxWidth, boxHeight));
            nvidiaText(context, entry, x, y, boxWidth, boxHeight, s, textScale,
                    Math.round(255.0f * progress), horizontalAnchor);
        } finally {
            if (clip) context.restore();
        }

        float accentWidth = NVIDIA_ACCENT_WIDTH * s
                + (boxWidth - NVIDIA_ACCENT_WIDTH * s) * (1.0f - progress);
        float accentX = horizontalAnchor == HorizontalAnchor.LEFT
                ? x + boxWidth - accentWidth : x;
        context.drawRectXYWH(accentX, y, accentWidth, boxHeight,
                fill(entry.getMode().rgb()));
    }

    private void nvidiaText(DrawContext context, Entry entry, float x, float y, float boxWidth,
                            float boxHeight, float s, float desiredScale, int alpha,
                            HorizontalAnchor horizontalAnchor) {
        boolean hasSubtitle = !entry.getSubTitle().isEmpty();
        float fittedScale = nvidiaFitScale(entry, boxWidth, s, desiredScale);
        float subtitleScale = fittedScale * NVIDIA_SUBTITLE_SCALE;
        float lineGap = NVIDIA_LINE_GAP * fittedScale
                + this.subtitleYOffset.getValue().floatValue() * s;
        float titleHeight = textHeight(fittedScale);
        float subtitleHeight = hasSubtitle ? textHeight(subtitleScale) : 0.0f;
        float contentHeight = titleHeight + subtitleHeight + (hasSubtitle ? lineGap : 0.0f);
        float textX = x + (horizontalAnchor == HorizontalAnchor.LEFT
                ? NVIDIA_TEXT_PADDING * s : (NVIDIA_ACCENT_WIDTH + NVIDIA_TEXT_PADDING) * s);
        float titleY = y + (boxHeight - contentHeight) * 0.5f;

        drawText(context, entry.getTitle(), textX, titleY, fittedScale,
                ColorUtil.fromARGB(255, 255, 255, alpha));
        if (hasSubtitle) {
            drawText(context, entry.getSubTitle(), textX, titleY + titleHeight + lineGap,
                    subtitleScale, withAlpha(entry.getMode().rgb(), (alpha / 255.0f) * 0.86f));
        }
    }

    private float nvidiaFitScale(Entry entry, float boxWidth, float s, float desiredScale) {
        float maxWidth = Math.max(textWidth(entry.getTitle(), desiredScale),
                textWidth(entry.getSubTitle(), desiredScale * NVIDIA_SUBTITLE_SCALE));
        float availableWidth = Math.max(1.0f,
                boxWidth - (NVIDIA_TEXT_PADDING * 2.0f + NVIDIA_ACCENT_WIDTH) * s);
        float ratio = maxWidth > availableWidth ? availableWidth / maxWidth : 1.0f;
        return Math.max(0.35f, desiredScale * ratio);
    }

    private boolean nvidiaTextExceedsBox(Entry entry, float boxWidth, float boxHeight,
                                         float s, float desiredScale) {
        float fittedScale = nvidiaFitScale(entry, boxWidth, s, desiredScale);
        float subtitleScale = fittedScale * NVIDIA_SUBTITLE_SCALE;
        float maxWidth = Math.max(textWidth(entry.getTitle(), fittedScale),
                textWidth(entry.getSubTitle(), subtitleScale));
        float availableWidth = Math.max(1.0f,
                boxWidth - (NVIDIA_TEXT_PADDING * 2.0f + NVIDIA_ACCENT_WIDTH) * s);
        float titleHeight = textHeight(fittedScale);
        if (entry.getSubTitle().isEmpty()) return maxWidth > availableWidth || titleHeight > boxHeight;
        float subtitleHeight = textHeight(subtitleScale);
        float lineGap = NVIDIA_LINE_GAP * fittedScale
                + this.subtitleYOffset.getValue().floatValue() * s;
        float contentHeight = titleHeight + lineGap + subtitleHeight;
        float top = (boxHeight - contentHeight) * 0.5f;
        return maxWidth > availableWidth || top < 0.0f || top + contentHeight > boxHeight;
    }

    private NvidiaFrame nvidiaFrame(Entry entry, float spacing) {
        long elapsedTime = entry.getElapsedTime();
        if (!entry.shouldSkipIntroAnim()) {
            if (elapsedTime <= 300L) {
                return new NvidiaFrame(NvidiaStage.ENTER_BAR,
                        easeOutCubic(elapsedTime / 300.0f), spacing * easeOutCubic(elapsedTime / 300.0f));
            }
            if (elapsedTime <= 500L) {
                return new NvidiaFrame(NvidiaStage.ENTER_CONTENT,
                        easeOutCubic((elapsedTime - 300L) / 200.0f), spacing);
            }
        }
        long exitTime = entry.getExitTime();
        if (exitTime < 0L) return new NvidiaFrame(NvidiaStage.SHOW, 1.0f, spacing);
        if (exitTime <= 200L) {
            return new NvidiaFrame(NvidiaStage.EXIT_CONTENT,
                    1.0f - easeOutCubic(exitTime / 200.0f), spacing);
        }
        if (exitTime <= 500L) {
            float progress = 1.0f - easeOutCubic((exitTime - 200L) / 300.0f);
            return new NvidiaFrame(NvidiaStage.EXIT_BAR, progress, spacing * progress);
        }
        return new NvidiaFrame(NvidiaStage.HIDDEN, 0.0f, 0.0f);
    }

    // ------------------------------------------------------------------ helpers

    private static List<Entry> snapshot() {
        return new ArrayList<>(EpsilonNotificationManager.INSTANCE.getNotifications());
    }

    private float textWidth(String text, float textScale) {
        return this.textFont.getWidth(text) * textScale;
    }

    private float textHeight(float textScale) {
        return this.textFont.getMetrics().height() * textScale;
    }

    private void drawText(DrawContext context, String text, float x, float y, float textScale, int color) {
        if (text == null || text.isEmpty()) return;
        context.save();
        context.translate(x, y);
        context.scale(textScale, textScale);
        context.drawString(text, 0.0f, 0.0f, this.textFont, fill(color));
        context.restore();
    }

    private float fitScale(String text, float desiredScale, float availableWidth) {
        if (text == null || text.isEmpty()) return desiredScale;
        float width = textWidth(text, desiredScale);
        if (width <= availableWidth) return desiredScale;
        return Math.max(0.35f, desiredScale * availableWidth / Math.max(width, 0.001f));
    }

    private static Paint fill(int color) {
        return new Paint().setColor(color);
    }

    private static Paint strokePaint(int color, float width) {
        return new Paint().setColor(color)
                .setStrokeCap(Paint.StrokeCap.STROKE)
                .setStrokeWidth(Math.max(0.35f, width));
    }

    private static void circle(DrawContext context, float cx, float cy, float radius, float stroke, int color) {
        context.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, 0.0f, 360.0f, false,
                strokePaint(color, stroke));
    }

    private static void gradientArc(DrawContext context, float cx, float cy, float radius, float stroke,
                                    float startAngle, float sweepAngle, boolean roundCap, float rotation,
                                    int baseColor, float middleAlpha, float endAlpha) {
        float safeRadius = Math.max(0.01f, radius);
        float safeStroke = Math.max(0.01f, stroke);
        float sweep = clamp(sweepAngle, 0.0f, 360.0f);
        if (sweep <= 0.0f) return;
        int segments = Math.max(2, (int) Math.ceil(sweep / 6.0f));
        float step = sweep / segments;
        for (int i = 0; i < segments; i++) {
            float segmentStart = startAngle + i * step;
            float factor = gradientAlphaAt(segmentStart + step * 0.5f, rotation, middleAlpha, endAlpha);
            context.drawArc(cx - safeRadius, cy - safeRadius, cx + safeRadius, cy + safeRadius,
                    segmentStart, step + 0.25f, false, strokePaint(withAlpha(baseColor, factor), safeStroke));
        }
        if (roundCap) {
            float capRadius = safeStroke * 0.5f;
            float endAngle = startAngle + sweep;
            dot(context, cx + (float) Math.cos(Math.toRadians(startAngle)) * safeRadius,
                    cy + (float) Math.sin(Math.toRadians(startAngle)) * safeRadius, capRadius,
                    withAlpha(baseColor, gradientAlphaAt(startAngle, rotation, middleAlpha, endAlpha)));
            dot(context, cx + (float) Math.cos(Math.toRadians(endAngle)) * safeRadius,
                    cy + (float) Math.sin(Math.toRadians(endAngle)) * safeRadius, capRadius,
                    withAlpha(baseColor, gradientAlphaAt(endAngle, rotation, middleAlpha, endAlpha)));
        }
    }

    private static float gradientAlphaAt(float angle, float rotation, float middleAlpha, float endAlpha) {
        float position = positiveModulo(angle - rotation, 360.0f) / 360.0f;
        return position <= 0.5f
                ? position * 2.0f * middleAlpha
                : middleAlpha + (position - 0.5f) * 2.0f * (endAlpha - middleAlpha);
    }

    private static void dashedCircle(DrawContext context, float cx, float cy, float radius, float stroke,
                                     float dash, float gap, int color) {
        float safeRadius = Math.max(0.01f, radius);
        float capRadius = Math.max(0.01f, stroke * 0.5f);
        float step = dash + gap;
        for (float angle = 0.0f; angle < 360.0f; angle += step) {
            float sweep = Math.min(dash, 360.0f - angle);
            context.drawArc(cx - safeRadius, cy - safeRadius, cx + safeRadius, cy + safeRadius, angle,
                    sweep, false, strokePaint(color, stroke));
            dot(context, cx + (float) Math.cos(Math.toRadians(angle)) * safeRadius,
                    cy + (float) Math.sin(Math.toRadians(angle)) * safeRadius, capRadius, color);
            dot(context, cx + (float) Math.cos(Math.toRadians(angle + sweep)) * safeRadius,
                    cy + (float) Math.sin(Math.toRadians(angle + sweep)) * safeRadius, capRadius, color);
        }
    }

    private static void dot(DrawContext context, float cx, float cy, float radius, int color) {
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(cx - radius, cy - radius,
                radius * 2.0f, radius * 2.0f, radius), fill(color));
    }

    private static void progressLine(DrawContext context, float x1, float y1, float x2, float y2,
                                     float radius, float progress, int color) {
        float clamped = clamp(progress, 0.0f, 1.0f);
        if (clamped <= 0.0f) return;
        float dx = x2 - x1;
        float dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        int steps = Math.max(2, (int) Math.ceil(length / Math.max(radius, 0.35f)));
        int visibleSteps = Math.max(1, Math.round(steps * clamped));
        for (int i = 0; i < visibleSteps; i++) {
            float t = i / (float) (steps - 1);
            dot(context, x1 + dx * t, y1 + dy * t, radius, color);
        }
    }

    private static int quantumColor(Mode mode, int alpha) {
        switch (mode) {
            case SUCCESS:
                return ColorUtil.fromARGB(0x00, 0xFF, 0xAA, alpha);
            case INFO:
                return ColorUtil.fromARGB(0x00, 0xAA, 0xFF, alpha);
            case WARNING:
                return ColorUtil.fromARGB(0xFF, 0xCC, 0x00, alpha);
            default:
                return ColorUtil.fromARGB(0xFF, 0x33, 0x66, alpha);
        }
    }

    private static int withAlpha(int rgb, float factor) {
        float clamped = clamp(factor, 0.0f, 1.0f);
        return ColorUtil.fromARGB(ColorUtil.getRed(rgb), ColorUtil.getGreen(rgb),
                ColorUtil.getBlue(rgb), Math.round(ColorUtil.getAlpha(rgb) * clamped));
    }

    private static int withAbsoluteAlpha(int rgb, int alpha) {
        return ColorUtil.fromARGB(ColorUtil.getRed(rgb), ColorUtil.getGreen(rgb),
                ColorUtil.getBlue(rgb), Math.max(0, Math.min(255, alpha)));
    }

    private static int tint(int rgb, float factor) {
        return ColorUtil.fromARGB(Math.round(ColorUtil.getRed(rgb) * factor),
                Math.round(ColorUtil.getGreen(rgb) * factor),
                Math.round(ColorUtil.getBlue(rgb) * factor), ColorUtil.getAlpha(rgb));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float easeOutCubic(float t) {
        float inverted = 1.0f - clamp(t, 0.0f, 1.0f);
        return 1.0f - inverted * inverted * inverted;
    }

    private static float smoothStep(float t) {
        float clamped = clamp(t, 0.0f, 1.0f);
        return clamped * clamped * (3.0f - 2.0f * clamped);
    }

    private static float positiveModulo(float value, float divisor) {
        float result = value % divisor;
        return result < 0.0f ? result + divisor : result;
    }

    private static final class SpringState {
        private float currentY = Float.NaN;
        private float velocityY;
        private long lastTime = System.nanoTime();

        float update(float targetY) {
            long now = System.nanoTime();
            if (!Float.isFinite(this.currentY)) {
                this.currentY = targetY;
                this.lastTime = now;
                return this.currentY;
            }
            float delta = Math.min((now - this.lastTime) / 1_000_000_000.0f, 0.1f);
            this.lastTime = now;
            float displacement = this.currentY - targetY;
            float force = -200.0f * displacement - 25.0f * this.velocityY;
            this.velocityY += force * delta;
            this.currentY += this.velocityY * delta;
            if (Math.abs(displacement) < 0.5f && Math.abs(this.velocityY) < 5.0f) {
                this.currentY = targetY;
                this.velocityY = 0.0f;
            }
            return this.currentY;
        }
    }
}
