package shit.zen.epsilon.hud;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.Locale;
import net.minecraft.util.Mth;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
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
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Scaffold Block HUD element to MC 1.20.1 / OpenZen.
 *
 * <p>The original asked Epsilon's {@code Scaffold.INSTANCE} for the remaining block count. The
 * faithful 1.20.1 counterpart is {@link EpsilonScaffold}, which exposes the same
 * {@code getBlockCount()} (offhand plus hotbar, with the bridged-block filters). Editor preview is
 * detected from the HUD editor screen, and the Lumin blur/shadow scopes are drawn through
 * OpenZen's {@link RenderUtil} and {@link DrawContext}.</p>
 */
public final class EpsilonScaffoldBlock extends HudElement {

    public static EpsilonScaffoldBlock INSTANCE;

    private final NumberSetting scale = new NumberSetting("Scale", 0.7, 0.5, 2.0, 0.1);
    private final NumberSetting cornerRadius = new NumberSetting("Corner Radius", 5.0, 0.0, 20.0, 0.5);
    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(15, 15, 15, 50));
    private final ColorSetting textColor = new ColorSetting("Text Color", new Color(248, 249, 252, 245));
    private final ColorSetting textSecondary = new ColorSetting("Text Secondary", new Color(210, 214, 225, 170));
    private final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 9.0, 2.0, 32.0, 1.0, this.drawShadow::getValue);
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 90), this.drawShadow::getValue);
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5, 1, 16, 1);
    private final BooleanSetting smoothNumber = new BooleanSetting("Smooth Number", true);
    private final NumberSetting numberDelay = new NumberSetting("Number Delay", 0.15, 0.0, 0.5, 0.01, this.smoothNumber::getValue);

    private static final String LABEL = "Blocks";
    private static final float BASE_HEIGHT = 24.0f;
    private static final float BASE_PAD_X = 7.0f;
    private static final float BASE_LABEL_GAP = 2.6f;
    private static final float NUMBER_FONT_SIZE = GuiTextMetrics.BASE_FONT_SIZE;
    private static final float LABEL_FONT_RATIO = 0.62f;

    private boolean initialized;
    private String previousCountText = "0";
    private String targetCountText = "0";
    private String pendingCountText = "0";
    private float numberAnimProgress = 1.0f;
    private float delayTimer;
    private float visibilityProgress;
    private long lastFrameMs;

    public EpsilonScaffoldBlock() {
        super("Scaffold Block");
        setWidth(84.0f);
        setHeight(28.0f);
    }

    @Override
    protected void onEnable() {
        this.resetAnimation();
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        this.resetAnimation();
        super.onDisable();
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        // All drawing for this element happens in the GUI (GlRender) pass.
    }

    public void onSettings() {
        // Settings are registered by ModuleManager; no custom settings screen is needed.
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        int liveBlockCount = scaffold == null ? 0 : Math.max(0, scaffold.getBlockCount());
        boolean preview = isHudEditorOpen() || this.isDragging();
        boolean shouldShow = preview || (scaffold != null && scaffold.isEnabled() && liveBlockCount > 0);
        int blockCount = preview ? Math.max(64, liveBlockCount) : liveBlockCount;

        long now = System.currentTimeMillis();
        if (this.lastFrameMs == 0L) {
            this.lastFrameMs = now;
        }
        float elapsedMs = (float) (now - this.lastFrameMs);
        this.lastFrameMs = now;
        float frameTimeSec = Mth.clamp(elapsedMs / 1000.0f, 0.0f, 0.1f);

        this.updateVisibilityAnimation(shouldShow, Mth.clamp(elapsedMs / 220.0f, 0.0f, 1.0f));
        AnimationState animation = this.createAnimationState();
        if (!shouldShow && animation.panelProgress() <= 0.01f) {
            this.resetAnimation();
            return;
        }
        if (shouldShow) {
            this.syncNumberAnimation(blockCount, frameTimeSec);
        } else if (!this.initialized) {
            return;
        }

        float scaled = Math.max(0.01f, this.scale.getValue().floatValue());
        FontRenderer numberFont = FontPresets.epsilonDefault(NUMBER_FONT_SIZE * scaled);
        FontRenderer labelFont = FontPresets.epsilonDefault(NUMBER_FONT_SIZE * LABEL_FONT_RATIO * scaled);
        Layout layout = this.createLayout(numberFont, labelFont, x);
        this.setWidth(layout.totalWidth());
        this.setHeight(layout.height());

        DrawContext drawContext = event.drawContext();
        this.drawBackground(drawContext, event.poseStack(), layout, y, animation);
        this.drawText(drawContext, numberFont, labelFont, layout, y, animation);
    }

    private void updateVisibilityAnimation(boolean shouldShow, float delta) {
        this.visibilityProgress = shouldShow
                ? Math.min(1.0f, this.visibilityProgress + delta)
                : Math.max(0.0f, this.visibilityProgress - delta);
    }

    private AnimationState createAnimationState() {
        float rawVisibility = Mth.clamp(this.visibilityProgress, 0.0f, 1.0f);
        float easedVisibility = (float) Math.pow(rawVisibility, 3.0);
        float panelProgress = (float) Easings.EASE_OUT_SINE.ease(easedVisibility);
        float contentProgress = (float) Easings.EASE_OUT_SINE.ease(Mth.clamp((rawVisibility - 0.08f) / 0.92f, 0.0f, 1.0f));
        float contentAlpha = contentProgress * contentProgress * (3.0f - 2.0f * contentProgress);
        return new AnimationState(panelProgress, contentProgress, contentAlpha);
    }

    private Layout createLayout(FontRenderer numberFont, FontRenderer labelFont, float renderX) {
        float scaled = Math.max(0.01f, this.scale.getValue().floatValue());
        float height = Math.max(0.0f, BASE_HEIGHT * scaled);
        float radius = Math.max(0.0f, this.cornerRadius.getValue().floatValue() * scaled);
        float padX = BASE_PAD_X * scaled;
        float labelGap = BASE_LABEL_GAP * scaled;
        float numberColumnWidth = Math.max(
                numberFont.getWidth(this.previousCountText),
                numberFont.getWidth(this.targetCountText)
        ) + 4.0f * scaled;
        float labelWidth = labelFont.getWidth(LABEL);
        float totalWidth = Math.max(0.0f, padX * 2.0f + numberColumnWidth + labelGap + labelWidth);
        return new Layout(height, radius, padX, numberColumnWidth, labelWidth, labelGap, totalWidth, renderX);
    }

    private void drawBackground(DrawContext drawContext, PoseStack poseStack,
                                Layout layout, float y, AnimationState animation) {
        float animatedWidth = Math.max(0.0f, layout.totalWidth() * animation.panelProgress());
        float animatedX = Mth.lerp(animation.panelProgress(), layout.centerX(), layout.renderX());
        float animatedRadius = Math.max(0.0f, Math.min(layout.radius(), animatedWidth / 2.0f));
        if (animatedWidth <= 0.01f) {
            return;
        }

        if (this.backgroundBlur.getValue()) {
            RenderUtil.drawBlurredRect(
                    poseStack, animatedX, y, animatedWidth, layout.height(), animatedRadius,
                    Math.max(0.0f, this.blurStrength.getValue().floatValue()), 1.0f, 0xFFFFFFFF
            );
        }
        if (this.drawShadow.getValue()) {
            drawContext.drawBlurredRoundedRect(
                    RoundedRectangle.ofXYWHR(animatedX, y, animatedWidth, layout.height(), animatedRadius),
                    0.0f, 0.0f, Math.max(0.0f, this.shadowBlur.getValue().floatValue()), 0.0f,
                    withAlpha(this.shadowColor.getValue(), animation.contentAlpha()).getRGB()
            );
        }

        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(this.backgroundColor.getValue(), animation.contentAlpha()).getRGB());
            drawContext.drawRoundedRect(
                    RoundedRectangle.ofXYWHR(animatedX, y, animatedWidth, layout.height(), animatedRadius),
                    paint
            );
        }
    }

    private void drawText(DrawContext drawContext, FontRenderer numberFont, FontRenderer labelFont,
                          Layout layout, float y, AnimationState animation) {
        float numberColumnX = layout.renderX() + layout.padX();
        float numberY = y + (layout.height() - numberFont.getMetrics().height()) / 2.0f;
        float animatedNumberColumnX = Mth.lerp(animation.contentProgress(),
                layout.centerX() - layout.numberColumnWidth() / 2.0f, numberColumnX);
        float animatedWidth = Math.max(0.0f, layout.totalWidth() * animation.panelProgress());
        float animatedX = Mth.lerp(animation.panelProgress(), layout.centerX(), layout.renderX());

        boolean requiresScissor = animation.panelProgress() < 1.0f
                || this.smoothNumber.getValue() && this.numberAnimProgress < 1.0f;
        if (requiresScissor) {
            drawContext.save();
            drawContext.clipRect(Rectangle.ofXYWH(animatedX, y, animatedWidth, layout.height()), true);
        }
        try (Paint paint = new Paint()) {
            if (this.smoothNumber.getValue()) {
                this.drawRollingNumber(drawContext, paint, numberFont, animatedNumberColumnX,
                        layout.numberColumnWidth(), numberY, animation.contentAlpha());
            } else {
                paint.setColor(withAlpha(this.textColor.getValue(), animation.contentAlpha()).getRGB());
                drawContext.drawString(this.targetCountText, animatedNumberColumnX, numberY, numberFont, paint);
            }

            float labelX = numberColumnX + layout.numberColumnWidth() + layout.labelGap();
            float animatedLabelX = Mth.lerp(animation.contentProgress(),
                    layout.centerX() - layout.labelWidth() / 2.0f, labelX);
            float labelY = y + (layout.height() - labelFont.getMetrics().height()) / 2.0f;
            paint.setColor(withAlpha(this.textSecondary.getValue(), animation.contentAlpha()).getRGB());
            drawContext.drawString(LABEL, animatedLabelX, labelY, labelFont, paint);
        } finally {
            if (requiresScissor) {
                drawContext.restore();
            }
        }
    }

    private void syncNumberAnimation(int blockCount, float frameTimeSec) {
        String nextText = Integer.toString(blockCount);
        if (!this.initialized) {
            this.previousCountText = nextText;
            this.targetCountText = nextText;
            this.pendingCountText = nextText;
            this.numberAnimProgress = 1.0f;
            this.delayTimer = 0.0f;
            this.initialized = true;
            return;
        }

        if (!this.smoothNumber.getValue()) {
            this.previousCountText = nextText;
            this.targetCountText = nextText;
            this.pendingCountText = nextText;
            this.numberAnimProgress = 1.0f;
            this.delayTimer = 0.0f;
            return;
        }

        if (!nextText.equals(this.targetCountText)) {
            this.pendingCountText = nextText;
            this.delayTimer += frameTimeSec;
            if (this.delayTimer >= this.numberDelay.getValue().floatValue()) {
                this.previousCountText = this.targetCountText;
                this.targetCountText = this.pendingCountText;
                this.numberAnimProgress = 0.0f;
                this.delayTimer = 0.0f;
            }
        } else {
            this.delayTimer = 0.0f;
        }

        if (this.numberAnimProgress < 1.0f) {
            this.numberAnimProgress = Math.min(1.0f, this.numberAnimProgress + frameTimeSec * 3.0f);
            if (this.numberAnimProgress >= 1.0f) {
                this.previousCountText = this.targetCountText;
            }
        }
    }

    private void drawRollingNumber(DrawContext drawContext, Paint paint, FontRenderer numberFont,
                                   float columnX, float columnWidth, float textY, float alphaMul) {
        String previous = this.previousCountText;
        String target = this.targetCountText;
        int maxLen = Math.max(previous.length(), target.length());
        float contentWidth = Math.max(numberFont.getWidth(previous), numberFont.getWidth(target));
        float charX = columnX + Math.max(0.0f, (columnWidth - contentWidth) / 2.0f);
        float slideOffset = Math.max(0.0f, 4.0f * this.scale.getValue().floatValue());

        for (int i = 0; i < maxLen; i++) {
            char previousChar = i < previous.length() ? previous.charAt(i) : '\0';
            char targetChar = i < target.length() ? target.charAt(i) : '\0';

            float slotWidth = 0.0f;
            if (previousChar != '\0') {
                slotWidth = Math.max(slotWidth, numberFont.getWidth(String.valueOf(previousChar)));
            }
            if (targetChar != '\0') {
                slotWidth = Math.max(slotWidth, numberFont.getWidth(String.valueOf(targetChar)));
            }

            if (previousChar == targetChar) {
                if (targetChar != '\0') {
                    paint.setColor(withAlpha(this.textColor.getValue(), alphaMul).getRGB());
                    drawContext.drawString(String.valueOf(targetChar), charX, textY, numberFont, paint);
                }
            } else {
                float oldAlpha = 1.0f - this.numberAnimProgress;
                float newAlpha = this.numberAnimProgress;
                if (previousChar != '\0' && oldAlpha > 0.01f) {
                    paint.setColor(withAlpha(this.textColor.getValue(), oldAlpha * alphaMul).getRGB());
                    drawContext.drawString(String.valueOf(previousChar), charX,
                            textY - this.numberAnimProgress * slideOffset, numberFont, paint);
                }
                if (targetChar != '\0' && newAlpha > 0.01f) {
                    paint.setColor(withAlpha(this.textColor.getValue(), newAlpha * alphaMul).getRGB());
                    drawContext.drawString(String.valueOf(targetChar), charX,
                            textY + (1.0f - this.numberAnimProgress) * slideOffset, numberFont, paint);
                }
            }
            charX += slotWidth;
        }
    }

    private static boolean isHudEditorOpen() {
        if (mc == null || mc.screen == null) {
            return false;
        }
        String name = mc.screen.getClass().getName().toLowerCase(Locale.ROOT);
        return name.contains("hud") && name.contains("editor");
    }

    private void resetAnimation() {
        this.initialized = false;
        this.previousCountText = "0";
        this.targetCountText = "0";
        this.pendingCountText = "0";
        this.numberAnimProgress = 1.0f;
        this.delayTimer = 0.0f;
        this.visibilityProgress = 0.0f;
        this.lastFrameMs = 0L;
    }

    private static Color withAlpha(Color color, float alphaMul) {
        int alpha = Mth.clamp((int) (color.getAlpha() * alphaMul), 0, 255);
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }

    private record AnimationState(float panelProgress, float contentProgress, float contentAlpha) {
    }

    private record Layout(float height, float radius, float padX, float numberColumnWidth,
                          float labelWidth, float labelGap, float totalWidth, float renderX) {
        private float centerX() {
            return this.renderX + this.totalWidth / 2.0f;
        }
    }
}
