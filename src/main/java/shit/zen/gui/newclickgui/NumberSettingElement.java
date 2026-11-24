package shit.zen.gui.newclickgui;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.NewClickGui;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easings;
import shit.zen.utils.math.MathUtil;
import shit.zen.utils.misc.CursorUtil;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderUtil;

/** Number setting rendered as a thin track with an accent fill and knob. */
public class NumberSettingElement extends SettingElement<NumberSetting> {

    private static final float PADDING = 5.0f;
    private static final float TRACK_WIDTH = Math.max(0.0f, CategoryPanel.CONTENT_WIDTH - PADDING * 2.0f);
    private static final float TRACK_HEIGHT = 3.0f;
    private static final float KNOB_SIZE = 8.0f;
    private static final float TRACK_Y = 20.0f;

    private final SmoothAnimationTimer sliderTimer = new SmoothAnimationTimer();
    private boolean isTruncated;
    private boolean isHovered;
    private boolean isDragging;

    public NumberSettingElement(CategoryPanel categoryPanel, NumberSetting numberSetting) {
        super(categoryPanel, numberSetting);
    }

    @Override
    public float getHeight() {
        return 32.0f;
    }

    @Override
    public void render(NewClickGui clickGui, GuiGraphics guiGraphics, PoseStack poseStack, int mouseX, int mouseY,
                       float alpha, float partialTicks) {
        this.isHovered = CursorUtil.isInBounds(mouseX, mouseY, this.x, this.y,
                Math.max(0.0f, CategoryPanel.CONTENT_WIDTH), getHeight());
        this.visibilityTimer.animate(this.setting.getVisibility().displayable() ? 1.0 : 0.0,
                0.18, Easings.EASE_OUT_POW3);
        this.visibilityTimer.tick();
        alpha *= Mth.clamp(this.visibilityTimer.getValueF(), 0.0f, 1.0f);
        if (Mth.equal(alpha, 0.0f)) {
            return;
        }

        float valueWidth = Math.max(0.0f, CategoryPanel.FONT_SMALL.getStringWidth("888.88"));
        float maxLabelWidth = Math.max(1.0f, CategoryPanel.CONTENT_WIDTH - PADDING * 2.0f - valueWidth - 6.0f);
        String name = this.setting.getName();
        String fitted = CategoryPanel.fit(CategoryPanel.FONT_BODY, name, maxLabelWidth);
        this.isTruncated = !fitted.equals(name);
        CategoryPanel.FONT_BODY.drawString(poseStack, fitted, this.x + PADDING, this.y + 3.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, alpha * 0.95f));
        String valueText = String.format(Locale.ROOT, "%.2f", this.setting.getValue().doubleValue());
        CategoryPanel.FONT_SMALL.drawString(poseStack, valueText,
                this.x + CategoryPanel.CONTENT_WIDTH - PADDING
                        - Math.max(0.0f, CategoryPanel.FONT_SMALL.getStringWidth(valueText)),
                this.y + 3.0f, ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha));

        float min = this.setting.getMin().floatValue();
        float max = this.setting.getMax().floatValue();
        float range = Math.max(0.0f, max - min);
        float progress = range <= 0.0f ? 0.0f
                : Mth.clamp((this.setting.getValue().floatValue() - min) / range, 0.0f, 1.0f);
        this.sliderTimer.animate(progress, 0.18, Easings.EASE_OUT_POW3);
        this.sliderTimer.tick();

        if (this.isDragging) {
            double rawValue = min + range * ((double) mouseX - (this.x + PADDING))
                    / Math.max(1.0d, TRACK_WIDTH);
            double step = Math.max(1.0e-6d, Math.abs(this.setting.getStep().doubleValue()));
            double stepped = Math.round(MathUtil.clamp(rawValue, min, max) / step) * step;
            this.setting.setValue(Math.round(stepped * 1000.0d) / 1000.0d);
        }

        float trackX = this.x + PADDING;
        float trackY = this.y + TRACK_Y;
        float fill = Mth.clamp(this.sliderTimer.getValueF(), 0.0f, 1.0f) * TRACK_WIDTH;
        RenderUtil.drawRoundedRect(poseStack, trackX, trackY, TRACK_WIDTH, TRACK_HEIGHT,
                CategoryPanel.radius(TRACK_HEIGHT / 2.0f, TRACK_WIDTH, TRACK_HEIGHT),
                ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST_ARGB, alpha));
        if (fill > 0.0f) {
            RenderUtil.drawRoundedRect(poseStack, trackX, trackY, fill, TRACK_HEIGHT,
                    CategoryPanel.radius(TRACK_HEIGHT / 2.0f, fill, TRACK_HEIGHT),
                    ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB,
                            alpha * (this.isDragging ? 1.0f : 0.85f)));
        }
        float knobX = Mth.clamp(trackX + fill - KNOB_SIZE / 2.0f, trackX,
                Math.max(trackX, trackX + TRACK_WIDTH - KNOB_SIZE));
        RenderUtil.drawRoundedRect(poseStack, knobX - 2.0f, trackY - 2.0f,
                KNOB_SIZE + 4.0f, KNOB_SIZE + 4.0f, KNOB_SIZE / 2.0f + 2.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.16f));
        RenderUtil.drawRoundedRect(poseStack, knobX,
                trackY + Math.max(0.0f, (TRACK_HEIGHT - KNOB_SIZE) / 2.0f),
                KNOB_SIZE, KNOB_SIZE, KNOB_SIZE / 2.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha));

        if (this.isHovered && this.isTruncated) {
            this.parentPanel.setHoveredSettingElement(this);
            this.parentPanel.setTooltipText(this.setting.getName());
            this.parentPanel.setShowTooltip(true);
        } else if (this.parentPanel.getHoveredSettingElement() == this) {
            this.parentPanel.setShowTooltip(false);
            this.parentPanel.setHoveredSettingElement(null);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.setting.getVisibility().displayable() || !this.isHovered) {
            return false;
        }
        float trackX = this.x + PADDING;
        float trackY = this.y + TRACK_Y;
        if (CursorUtil.isInBounds((float) mouseX, (float) mouseY, trackX, trackY - 3.0f,
                TRACK_WIDTH, TRACK_HEIGHT + 6.0f)) {
            this.isDragging = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.isDragging = false;
        return false;
    }
}
