package shit.zen.gui.newclickgui;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.NewClickGui;
import shit.zen.settings.impl.MultiSelectSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easings;
import shit.zen.utils.misc.CursorUtil;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderUtil;

/** Compact multi-select field with a thin animated option list. */
public class MultiSelectSettingElement extends SettingElement<MultiSelectSetting> {

    private static final float PADDING = 5.0f;
    private static final float FIELD_Y = 13.0f;
    private static final float FIELD_HEIGHT = Math.max(0.0f, EpsilonGuiTheme.SETTING_HEIGHT);
    private static final float OPTION_STEP = FIELD_HEIGHT + EpsilonGuiTheme.SETTING_GAP;
    private static final float COLLAPSED_HEIGHT = FIELD_Y + FIELD_HEIGHT + 4.0f;
    private static final String ELLIPSIS = "...";

    @Getter
    private final SmoothAnimationTimer hoverTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer visTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer highlightTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer highlightYTimer = new SmoothAnimationTimer();
    @Getter @Setter
    private boolean isDropdownHovered;
    @Getter @Setter
    private boolean isOpen;
    @Getter @Setter
    private String hoveredOption;
    @Getter @Setter
    private boolean hasMultipleSelected;
    @Getter @Setter
    private boolean isTooltipShown;

    public MultiSelectSettingElement(CategoryPanel categoryPanel, MultiSelectSetting multiSelectSetting) {
        super(categoryPanel, multiSelectSetting);
    }

    @Override
    public void render(NewClickGui clickGui, GuiGraphics guiGraphics, PoseStack poseStack, int mouseX, int mouseY,
                       float alpha, float partialTicks) {
        float width = Math.max(0.0f, CategoryPanel.CONTENT_WIDTH);
        float fieldX = this.x + PADDING;
        float fieldWidth = Math.max(0.0f, width - PADDING * 2.0f);
        float fieldY = this.y + FIELD_Y;
        float listY = fieldY + FIELD_HEIGHT + EpsilonGuiTheme.SETTING_GAP;
        List<String> options = this.setting.getOptions();

        this.hoveredOption = null;
        this.isDropdownHovered = CursorUtil.isInBounds(mouseX, mouseY, fieldX, fieldY, fieldWidth, FIELD_HEIGHT);
        this.hoverTimer.animate(this.isDropdownHovered || this.isOpen ? 1.0 : 0.0, 0.16, Easings.EASE_OUT_POW3);
        this.hoverTimer.tick();
        this.visibilityTimer.animate(this.setting.getVisibility().displayable() ? 1.0 : 0.0,
                0.18, Easings.EASE_OUT_POW3);
        this.visibilityTimer.tick();
        this.visTimer.animate(this.isOpen ? 1.0 : 0.0, 0.18, Easings.EASE_OUT_POW3);
        this.visTimer.tick();
        alpha *= Mth.clamp(this.visibilityTimer.getValueF(), 0.0f, 1.0f);
        if (Mth.equal(alpha, 0.0f)) {
            return;
        }

        String name = CategoryPanel.fit(CategoryPanel.FONT_BODY, this.setting.getName(), fieldWidth);
        CategoryPanel.FONT_BODY.drawString(poseStack, name, fieldX, this.y + 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, alpha * 0.95f));

        float openAmount = Mth.clamp(this.visTimer.getValueF(), 0.0f, 1.0f);
        int fieldSurface = CategoryPanel.blend(EpsilonGuiTheme.SURFACE_CONTAINER_LOW_ARGB,
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, Mth.clamp(this.hoverTimer.getValueF(), 0.0f, 1.0f));
        RenderUtil.drawRoundedRect(poseStack, fieldX, fieldY, fieldWidth, FIELD_HEIGHT,
                CategoryPanel.radius(EpsilonGuiTheme.CARD_RADIUS, fieldWidth, FIELD_HEIGHT),
                ColorUtil.withAlpha(fieldSurface, alpha));

        List<String> selected = this.setting.getValue();
        this.hasMultipleSelected = selected.size() > 1;
        String selectedLabel = selected.isEmpty() ? "" : selected.get(0);
        if (this.hasMultipleSelected) {
            selectedLabel = selectedLabel + ELLIPSIS;
        }
        float arrowWidth = Math.max(0.0f, CategoryPanel.FONT_SMALL.getStringWidth("v"));
        selectedLabel = CategoryPanel.fit(CategoryPanel.FONT_SMALL, selectedLabel,
                Math.max(0.0f, fieldWidth - arrowWidth - 12.0f));
        float fieldTextY = fieldY + Math.max(0.0f, (FIELD_HEIGHT - CategoryPanel.FONT_SMALL.getFontHeight()) / 2.0f);
        CategoryPanel.FONT_SMALL.drawString(poseStack, selectedLabel, fieldX + 4.0f, fieldTextY,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha * 0.95f));
        CategoryPanel.FONT_SMALL.drawString(poseStack, "v",
                fieldX + fieldWidth - arrowWidth - 3.0f, fieldTextY,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB, alpha * 0.9f));

        if (openAmount > 0.01f && !options.isEmpty()) {
            float visibleHeight = Math.max(0.0f, options.size() * OPTION_STEP - EpsilonGuiTheme.SETTING_GAP)
                    * openAmount;
            RenderUtil.drawShadow(poseStack, fieldX, listY, fieldWidth, visibleHeight, 8,
                    ColorUtil.fromARGB(0, 0, 0, (int) (EpsilonGuiTheme.SCRIM.getAlpha() * alpha)));
            RenderUtil.drawRoundedRect(poseStack, fieldX, listY, fieldWidth, visibleHeight,
                    CategoryPanel.radius(EpsilonGuiTheme.SECTION_RADIUS, fieldWidth, visibleHeight),
                    ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_DIM_ARGB, alpha));

            float optionY = listY;
            for (String option : options) {
                float optionBottom = optionY + FIELD_HEIGHT;
                boolean visible = optionBottom <= listY + visibleHeight + 0.01f;
                if (visible && CursorUtil.isInBounds(mouseX, mouseY, fieldX, optionY, fieldWidth, FIELD_HEIGHT)) {
                    this.hoveredOption = option;
                    this.highlightYTimer.animate(optionY, 0.16, Easings.EASE_OUT_POW3);
                }
                if (visible) {
                    if (option.equals(this.hoveredOption)) {
                        RenderUtil.drawRoundedRect(poseStack, fieldX + 1.0f, optionY,
                                Math.max(0.0f, fieldWidth - 2.0f), FIELD_HEIGHT,
                                CategoryPanel.radius(EpsilonGuiTheme.CARD_RADIUS,
                                        fieldWidth - 2.0f, FIELD_HEIGHT),
                                ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB,
                                        alpha * 0.9f));
                    }
                    boolean isSelected = selected.contains(option);
                    int textColor = isSelected ? EpsilonGuiTheme.PRIMARY_ARGB : EpsilonGuiTheme.TEXT_SECONDARY_ARGB;
                    String label = CategoryPanel.fit(CategoryPanel.FONT_SMALL, option,
                            Math.max(0.0f, fieldWidth - 14.0f));
                    CategoryPanel.FONT_SMALL.drawString(poseStack, label, fieldX + 5.0f,
                            optionY + Math.max(0.0f, (FIELD_HEIGHT - CategoryPanel.FONT_SMALL.getFontHeight()) / 2.0f),
                            ColorUtil.withAlpha(textColor, alpha * openAmount));
                    if (isSelected) {
                        float dotY = optionY + (FIELD_HEIGHT - 5.0f) / 2.0f;
                        RenderUtil.drawRoundedRect(poseStack, fieldX + fieldWidth - 9.0f, dotY,
                                5.0f, 5.0f, 2.5f,
                                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * openAmount));
                    }
                }
                optionY += OPTION_STEP;
            }
        } else {
            this.highlightYTimer.animate(fieldY, 0.16, Easings.EASE_OUT_POW3);
        }
        this.highlightTimer.animate(this.hoveredOption == null || !this.isOpen ? 0.0 : 1.0,
                0.16, Easings.EASE_OUT_POW3);
        this.highlightTimer.tick();
        this.highlightYTimer.tick();
        float highlightAmount = Mth.clamp(this.highlightTimer.getValueF(), 0.0f, 1.0f);
        if (highlightAmount > 0.01f) {
            RenderUtil.drawRoundedRect(poseStack, fieldX, this.highlightYTimer.getValueF(),
                    fieldWidth, FIELD_HEIGHT, CategoryPanel.radius(EpsilonGuiTheme.CARD_RADIUS,
                            fieldWidth, FIELD_HEIGHT),
                    ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * highlightAmount * 0.12f));
        }

        this.isTooltipShown = this.isDropdownHovered && this.hasMultipleSelected;
        if (this.isTooltipShown) {
            this.parentPanel.setHoveredSettingElement(this);
            this.parentPanel.setTooltipText(this.setting.getValue().toString());
            this.parentPanel.setShowTooltip(true);
        } else if (this.parentPanel.getHoveredSettingElement() == this) {
            this.parentPanel.setShowTooltip(false);
            this.parentPanel.setHoveredSettingElement(null);
        }
    }

    @Override
    public float getHeight() {
        return Math.max(0.0f, COLLAPSED_HEIGHT
                + (this.isOpen ? OPTION_STEP * this.setting.getOptions().size() : 0.0f));
    }

    @Override
    public float getAnimatedHeight() {
        return Math.max(0.0f, COLLAPSED_HEIGHT + OPTION_STEP * this.setting.getOptions().size()
                * Mth.clamp(this.visTimer.getValueF(), 0.0f, 1.0f));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.setting.getVisibility().displayable()) {
            return false;
        }
        if (this.isDropdownHovered) {
            this.isOpen = !this.isOpen;
            return true;
        }
        if (this.hoveredOption != null && this.isOpen) {
            List<String> values = new ArrayList<>(this.setting.getValue());
            if (values.contains(this.hoveredOption)) {
                if (values.size() > 1) {
                    values.remove(this.hoveredOption);
                }
            } else {
                values.add(this.hoveredOption);
            }
            this.setting.setValue(values);
            return true;
        }
        return false;
    }
}
