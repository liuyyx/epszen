package shit.zen.gui.newclickgui;

import com.mojang.blaze3d.vertex.PoseStack;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.NewClickGui;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easings;
import shit.zen.utils.misc.CursorUtil;
import shit.zen.utils.render.ColorUtil;

/** Thin boolean row with the shared 26x16 switch. */
public class BooleanSettingElement extends SettingElement<BooleanSetting> {

    private static final float PADDING = 5.0f;

    @Getter @Setter
    private boolean isTruncated;
    @Getter @Setter
    private boolean isHovered;
    @Getter
    private final SmoothAnimationTimer toggleTimer = new SmoothAnimationTimer();

    public BooleanSettingElement(CategoryPanel categoryPanel, BooleanSetting booleanSetting) {
        super(categoryPanel, booleanSetting);
    }

    @Override
    public void render(NewClickGui clickGui, GuiGraphics guiGraphics, PoseStack poseStack, int mouseX, int mouseY,
                       float alpha, float partialTicks) {
        float width = Math.max(0.0f, CategoryPanel.CONTENT_WIDTH);
        float height = getHeight();
        this.isHovered = CursorUtil.isInBounds(mouseX, mouseY, this.x, this.y, width, height);
        this.visibilityTimer.animate(this.setting.getVisibility().displayable() ? 1.0 : 0.0,
                0.18, Easings.EASE_OUT_POW3);
        this.visibilityTimer.tick();
        alpha *= Mth.clamp(this.visibilityTimer.getValueF(), 0.0f, 1.0f);
        if (Mth.equal(alpha, 0.0f)) {
            return;
        }
        this.toggleTimer.animate(Boolean.TRUE.equals(this.setting.getValue()) ? 1.0 : 0.0,
                0.18, Easings.EASE_OUT_POW3);
        this.toggleTimer.tick();

        float switchX = this.x + width - PADDING - EpsilonGuiTheme.SWITCH_WIDTH;
        float switchY = this.y + Math.max(0.0f, (height - EpsilonGuiTheme.SWITCH_HEIGHT) / 2.0f);
        float maxLabelWidth = Math.max(1.0f, switchX - this.x - PADDING - 7.0f);
        String name = CategoryPanel.fit(CategoryPanel.FONT_BODY, this.setting.getName(), maxLabelWidth);
        this.isTruncated = !name.equals(this.setting.getName());
        float nameY = this.y + Math.max(0.0f, (height - CategoryPanel.FONT_BODY.getFontHeight()) / 2.0f);
        CategoryPanel.FONT_BODY.drawString(poseStack, name, this.x + PADDING, nameY,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, alpha * 0.95f));
        CategoryPanel.drawSwitch(poseStack, switchX, switchY, this.toggleTimer.getValueF(), alpha);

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
    public float getHeight() {
        return 24.0f;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.setting.getVisibility().displayable() || !this.isHovered) {
            return false;
        }
        if (CursorUtil.isInBounds((float) mouseX, (float) mouseY, this.x, this.y,
                Math.max(0.0f, CategoryPanel.CONTENT_WIDTH), getHeight())) {
            this.setting.setValue(!Boolean.TRUE.equals(this.setting.getValue()));
            return true;
        }
        return false;
    }
}
