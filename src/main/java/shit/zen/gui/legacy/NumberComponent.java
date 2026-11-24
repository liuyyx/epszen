package shit.zen.gui.legacy;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Locale;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontStore;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon dropdown-style numeric slider for a {@link NumberSetting}.
 *
 * <p>Mirrors {@code IntSliderWidget} / {@code DoubleSliderWidget}: a three-pixel
 * track, a PRIMARY fill and a round PRIMARY knob, with the current value shown
 * at the end of the row. The condensed 16px legacy setting row keeps the label
 * and value above the track; dragging snaps to the setting's step.</p>
 */
public class NumberComponent extends SettingComponent {
    private static final int PADDING_X = 6;
    private static final float TRACK_HEIGHT = 3.0f;
    private static final float TRACK_RADIUS = 1.5f;
    private static final float KNOB_RADIUS = 3.5f;
    /** DropdownTheme.SETTING_TEXT_SCALE (0.65) applied to the 16px base font. */
    private static final float TEXT_SIZE = 10.4f;

    private boolean dragging;
    private final NumberSetting numberSetting;

    public NumberComponent(Setting<?> setting, ModuleButton moduleButton, int yOffset) {
        super(setting, moduleButton, yOffset);
        this.numberSetting = (NumberSetting)setting;
        this.dragging = false;
    }

    @Override
    public void renderWithAlpha(PoseStack poseStack, int mouseX, int mouseY, float partialTicks, float alpha) {
        int rowY = this.parentButton.getSettingAreaY() + this.yOffset;
        int sectionX = this.parentButton.getSettingX();
        int sectionWidth = this.parentButton.getSettingWidth();
        int rowHeight = Math.max(0, this.parentButton.getSettingRowHeight());

        float trackX = (float)sectionX + PADDING_X;
        float trackWidth = Math.max(0.0f, (float)sectionWidth - PADDING_X * 2.0f);
        // Keep the circular knob inside the row: centre = trackY + 1.5, radius = 3.5.
        float trackY = (float)rowY + Math.max(0.0f, (float)rowHeight - KNOB_RADIUS * 2.0f);

        if (this.dragging) {
            this.updateSliderValue(mouseX, trackX, trackWidth);
        }

        CustomFont textFont = textFont();
        String name = this.numberSetting.getName() == null ? "" : this.numberSetting.getName();
        String valueText = this.formatValue();
        float textY = (float)rowY + Math.max(0.0f, (trackY - (float)rowY - textFont.getFontHeight()) / 2.0f);
        int textColor = ModuleButton.alphaColor(EpsilonGuiTheme.TEXT_SECONDARY, alpha);
        textFont.drawString(poseStack, name, trackX, textY, textColor);
        float valueX = Math.max(trackX, trackX + trackWidth - textFont.getStringWidth(valueText));
        textFont.drawString(poseStack, valueText, valueX, textY, textColor);

        float progress = progress();
        ModuleButton.drawRounded(poseStack, trackX, trackY, trackWidth, TRACK_HEIGHT, TRACK_RADIUS,
                ModuleButton.alphaColor(EpsilonGuiTheme.SURFACE_CONTAINER, alpha));
        float filledWidth = Math.max(0.0f, trackWidth * progress);
        if (filledWidth > 0.5f) {
            ModuleButton.drawRounded(poseStack, trackX, trackY, filledWidth, TRACK_HEIGHT, TRACK_RADIUS,
                    ModuleButton.alphaColor(EpsilonGuiTheme.PRIMARY, alpha));
        }
        float knobX = trackX + trackWidth * progress;
        float knobY = trackY + TRACK_HEIGHT / 2.0f;
        float diameter = Math.max(0.0f, KNOB_RADIUS * 2.0f);
        ModuleButton.drawRounded(poseStack, knobX - KNOB_RADIUS, knobY - KNOB_RADIUS,
                diameter, diameter, Math.max(0.0f, KNOB_RADIUS),
                ModuleButton.alphaColor(EpsilonGuiTheme.PRIMARY, alpha));
    }

    /** Matches the source widgets' clamped {@code (value - min) / (max - min)}. */
    private float progress() {
        double min = this.numberSetting.getMin().doubleValue();
        double max = this.numberSetting.getMax().doubleValue();
        double range = max - min;
        if (range <= 0.0) {
            return 0.0f;
        }
        double ratio = (this.numberSetting.getValue().doubleValue() - min) / range;
        return (float)Math.max(0.0, Math.min(1.0, ratio));
    }

    private static CustomFont textFont() {
        CustomFont font = FontPresets.epsilonDefault(TEXT_SIZE).getFont();
        return font == null ? FontStore.OPENSANS_16 : font;
    }

    /** DoubleSliderWidget always renders two decimals (DecimalFormat "#0.00"). */
    private String formatValue() {
        return String.format(Locale.ROOT, "%.2f", this.numberSetting.getValue().doubleValue());
    }

    private void updateSliderValue(double mouseX, float trackX, float trackWidth) {
        if (trackWidth <= 0.0f) {
            return;
        }
        double min = this.numberSetting.getMin().doubleValue();
        double max = this.numberSetting.getMax().doubleValue();
        double range = max - min;
        if (range <= 0.0) {
            return;
        }
        double ratio = Math.max(0.0,
                Math.min(1.0, (mouseX - (double)trackX) / (double)trackWidth));
        double step = Math.abs(this.numberSetting.getStep().doubleValue());
        double value = step > 0.0
                ? min + Math.round(ratio * range / step) * step
                : min + ratio * range;
        applyValue(Math.max(min, Math.min(value, max)));
    }

    /** Applies the snapped value without changing the setting's numeric type. */
    private void applyValue(double value) {
        Number current = this.numberSetting.getValue();
        if (current instanceof Integer) {
            this.numberSetting.setValue((int)Math.round(value));
        } else if (current instanceof Long) {
            this.numberSetting.setValue(Math.round(value));
        } else if (current instanceof Float) {
            this.numberSetting.setValue((float)value);
        } else {
            this.numberSetting.setValue(value);
        }
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        int rowY = this.parentButton.getSettingAreaY() + this.yOffset;
        int rowHeight = Math.max(0, this.parentButton.getSettingRowHeight());
        float trackX = (float)this.parentButton.getSettingX() + PADDING_X;
        float trackWidth = Math.max(0.0f, (float)this.parentButton.getSettingWidth() - PADDING_X * 2.0f);
        boolean overSlider = mouseX >= (double)trackX && mouseX <= (double)(trackX + trackWidth)
                && mouseY >= (double)rowY && mouseY <= (double)(rowY + rowHeight);
        if (button == 0 && overSlider) {
            this.dragging = true;
            this.updateSliderValue(mouseX, trackX, trackWidth);
        }
    }

    @Override
    public void mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            this.dragging = false;
        }
    }

    /** Clears a half-finished slider drag when the GUI is reopened. */
    public void resetState() {
        this.dragging = false;
    }
}
