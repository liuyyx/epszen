package shit.zen.gui.legacy;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontStore;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easing;
import shit.zen.utils.math.Easings;

/**
 * Dropdown-style boolean setting, aligned with the Epsilon 26.2
 * {@code gui.dropdown.widget.BoolWidget}: a 22x12 rounded track, a 6-&gt;9px
 * knob with elastic horizontal stretch, MD3 interpolated colours, epsilon
 * default label font and the source's 180ms cubic toggle animation.
 */
public class BooleanComponent
extends SettingComponent {
    private static final float SWITCH_WIDTH = 22.0f;
    private static final float SWITCH_HEIGHT = 12.0f;
    private static final float SWITCH_RADIUS = 6.0f;
    private static final float KNOB_SIZE_OFF = 6.0f;
    private static final float KNOB_SIZE_ON = 9.0f;
    private static final float KNOB_INSET_OFF = 3.5f;
    private static final float KNOB_INSET_ON = 2.0f;
    private static final float STATE_LAYER_SIZE = 16.0f;
    private static final float KNOB_STRETCH = 3.5f;
    private static final float HIT_PADDING = 2.0f;
    private static final int PADDING_X = (int)EpsilonGuiTheme.SETTING_PADDING_X;
    /** DropdownTheme.SETTING_TEXT_SCALE applied to the 16px base font. */
    private static final float TEXT_SIZE = 16.0f * EpsilonGuiTheme.SETTING_TEXT_SCALE;
    /** Source MD3Theme.switchTrackOutline uses 168 for the dark palette. */
    private static final int OUTLINE_MAX_ALPHA = 168;
    private static final int STATE_LAYER_MAX_ALPHA = 18;
    private static final float TOGGLE_DURATION = EpsilonGuiTheme.ANIM_TOGGLE / 1000.0f;
    private static final float HOVER_DURATION = EpsilonGuiTheme.ANIM_HOVER / 1000.0f;
    private static final float KNOB_DURATION = 450.0f / 1000.0f;
    private static final Easing EASE_OUT_CUBIC = Easings.EASE_OUT_POW3;
    /** Same curve as the source Easing.EASE_OUT_ELASTIC used by knobBounceAnim. */
    private static final Easing EASE_OUT_ELASTIC = t -> {
        if (t == 0.0 || t == 1.0) {
            return t;
        }
        return Math.pow(2.0, -10.0 * t)
                * Math.sin((t * 10.0 - 0.75) * (2.0 * Math.PI / 3.0)) * 0.5 + 1.0;
    };

    private final BooleanSetting booleanSetting;
    private final SmoothAnimationTimer toggleAnim = new SmoothAnimationTimer();
    private final SmoothAnimationTimer knobBounceAnim = new SmoothAnimationTimer();
    private final SmoothAnimationTimer hoverAnim = new SmoothAnimationTimer();

    public BooleanComponent(Setting<?> setting, ModuleButton moduleButton, int yOffset) {
        super(setting, moduleButton, yOffset);
        this.booleanSetting = (BooleanSetting)setting;
        float initial = this.booleanSetting.getValue() ? 1.0f : 0.0f;
        initialise(this.toggleAnim, initial, TOGGLE_DURATION, EASE_OUT_CUBIC);
        initialise(this.knobBounceAnim, initial, KNOB_DURATION, EASE_OUT_ELASTIC);
        initialise(this.hoverAnim, 0.0, HOVER_DURATION, EASE_OUT_CUBIC);
    }

    /** Seeds a timer with a finished state so the first frame does not animate. */
    private static void initialise(SmoothAnimationTimer timer, double value,
                                   float durationSeconds, Easing easing) {
        timer.setEasing(easing);
        timer.setDuration(durationSeconds * 1000.0);
        timer.setStartTime(0L);
        timer.setFromValue(value);
        timer.setToValue(value);
        timer.setCurrentValue(value);
    }

    /**
     * Restarts a fixed-duration animation on every target change. SmoothAnimationTimer.animate
     * rejects a reverse animation when the target equals the current start value, so state is
     * written explicitly (same approach as ModuleButton).
     */
    private static void drive(SmoothAnimationTimer timer, boolean active,
                              float durationSeconds, Easing easing) {
        double target = active ? 1.0 : 0.0;
        if (Math.abs(timer.getToValue() - target) < 0.001) {
            return;
        }
        timer.setEasing(easing);
        timer.setDuration(durationSeconds * 1000.0);
        timer.setStartTime(System.currentTimeMillis());
        timer.setFromValue(timer.getValueF());
        timer.setToValue(target);
    }

    @Override
    public void renderWithAlpha(PoseStack poseStack, int mouseX, int mouseY, float partialTicks, float alpha) {
        boolean value = this.booleanSetting.getValue();
        drive(this.toggleAnim, value, TOGGLE_DURATION, EASE_OUT_CUBIC);
        drive(this.knobBounceAnim, value, KNOB_DURATION, EASE_OUT_ELASTIC);
        drive(this.hoverAnim, isHovered(mouseX, mouseY), HOVER_DURATION, EASE_OUT_CUBIC);
        this.toggleAnim.tick();
        this.knobBounceAnim.tick();
        this.hoverAnim.tick();

        float toggle = clamp01(this.toggleAnim.getValueF());
        float bounce = this.knobBounceAnim.getValueF();
        float hover = clamp01(this.hoverAnim.getValueF());
        float opacity = clamp01(alpha);

        int rowY = this.parentButton.getSettingAreaY() + this.yOffset;
        int sectionX = this.parentButton.getSettingX();
        int sectionWidth = this.parentButton.getSettingWidth();
        int rowHeight = Math.max(0, this.parentButton.getSettingRowHeight());
        if (sectionWidth <= 0 || rowHeight <= 0) {
            return;
        }
        float sx = (float)sectionX + sectionWidth - PADDING_X - SWITCH_WIDTH;
        float sy = (float)rowY + Math.max(0.0f, ((float)rowHeight - SWITCH_HEIGHT) * 0.5f);

        CustomFont labelFont = textFont();
        String name = this.booleanSetting.getName() == null ? "" : this.booleanSetting.getName();
        float labelY = (float)rowY + Math.max(0.0f, ((float)rowHeight - labelFont.getFontHeight()) * 0.5f);
        labelFont.drawString(poseStack, name, sectionX + PADDING_X, labelY,
                ModuleButton.alphaColor(EpsilonGuiTheme.TEXT_PRIMARY, opacity));

        Color trackColor = ModuleButton.lerpColor(
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, EpsilonGuiTheme.PRIMARY, toggle);
        float outlineWidth = Math.max(0.0f, 1.0f + (1.0f - toggle) * 0.1f);
        if (toggle < 0.9999f && outlineWidth > 0.01f) {
            Color outlineBase = ModuleButton.lerpColor(EpsilonGuiTheme.OUTLINE,
                    EpsilonGuiTheme.TEXT_PRIMARY, Math.min(1.0f, hover * 0.35f));
            Color outline = EpsilonGuiTheme.withAlpha(outlineBase,
                    (int)Math.round(OUTLINE_MAX_ALPHA * (1.0f - toggle)));
            ModuleButton.drawRounded(poseStack, sx, sy, SWITCH_WIDTH, SWITCH_HEIGHT,
                    SWITCH_RADIUS, ModuleButton.alphaColor(outline, opacity));
            float innerWidth = Math.max(0.0f, SWITCH_WIDTH - outlineWidth * 2.0f);
            float innerHeight = Math.max(0.0f, SWITCH_HEIGHT - outlineWidth * 2.0f);
            ModuleButton.drawRounded(poseStack, sx + outlineWidth, sy + outlineWidth,
                    innerWidth, innerHeight, Math.max(0.0f, SWITCH_RADIUS - outlineWidth),
                    ModuleButton.alphaColor(trackColor, opacity));
        } else {
            ModuleButton.drawRounded(poseStack, sx, sy, SWITCH_WIDTH, SWITCH_HEIGHT,
                    SWITCH_RADIUS, ModuleButton.alphaColor(trackColor, opacity));
        }

        float knobSize = Math.max(0.0f, lerp(toggle, KNOB_SIZE_OFF, KNOB_SIZE_ON));
        float stretch = Math.max(0.0f, 4.0f * toggle * (1.0f - toggle));
        float knobWidth = Math.max(0.0f, knobSize + KNOB_STRETCH * stretch);
        float inset = lerp(toggle, KNOB_INSET_OFF, KNOB_INSET_ON);
        float knobMinX = sx + inset + knobWidth * 0.5f;
        float knobMaxX = Math.max(knobMinX, sx + SWITCH_WIDTH - inset - knobWidth * 0.5f);
        float knobCx = lerp(bounce, knobMinX, knobMaxX);
        float knobCy = sy + SWITCH_HEIGHT * 0.5f;

        if (hover > 0.02f) {
            float half = Math.max(0.0f, STATE_LAYER_SIZE * 0.5f);
            Color stateLayer = EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY,
                    (int)Math.round(STATE_LAYER_MAX_ALPHA * hover));
            ModuleButton.drawRounded(poseStack, knobCx - half, knobCy - half,
                    half * 2.0f, half * 2.0f, half,
                    ModuleButton.alphaColor(stateLayer, opacity));
        }

        Color knobColor = ModuleButton.lerpColor(EpsilonGuiTheme.OUTLINE,
                EpsilonGuiTheme.ON_PRIMARY, toggle);
        ModuleButton.drawRounded(poseStack, knobCx - knobWidth * 0.5f, knobCy - knobSize * 0.5f,
                knobWidth, knobSize, Math.max(0.0f, knobSize * 0.5f),
                ModuleButton.alphaColor(knobColor, opacity));
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && isHovered(mouseX, mouseY)) {
            boolean previous = this.booleanSetting.getValue();
            this.booleanSetting.setValue(!previous);
            if (previous != this.booleanSetting.getValue()) {
                this.parentButton.panel.recalcLayout();
            }
        }
        super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void mouseReleased(double mouseX, double mouseY, int button) {
        super.mouseReleased(mouseX, mouseY, button);
    }

    /** Source BoolWidget hit-tests the 22x12 switch with a 2px margin. */
    @Override
    public boolean isHovered(double mouseX, double mouseY) {
        int sectionX = this.parentButton.getSettingX();
        int sectionWidth = this.parentButton.getSettingWidth();
        int rowHeight = Math.max(0, this.parentButton.getSettingRowHeight());
        if (sectionWidth <= 0 || rowHeight <= 0) {
            return false;
        }
        float sx = (float)sectionX + sectionWidth - PADDING_X - SWITCH_WIDTH;
        float sy = (float)(this.parentButton.getSettingAreaY() + this.yOffset)
                + Math.max(0.0f, ((float)rowHeight - SWITCH_HEIGHT) * 0.5f);
        return mouseX >= (double)(sx - HIT_PADDING)
                && mouseX <= (double)(sx + SWITCH_WIDTH + HIT_PADDING)
                && mouseY >= (double)(sy - HIT_PADDING)
                && mouseY <= (double)(sy + SWITCH_HEIGHT + HIT_PADDING);
    }

    private static CustomFont textFont() {
        CustomFont font = FontPresets.epsilonDefault(TEXT_SIZE).getFont();
        return font == null ? FontStore.OPENSANS_16 : font;
    }

    private static float lerp(float progress, float from, float to) {
        return from + (to - from) * progress;
    }

    private static float clamp01(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }
}
