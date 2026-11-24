package shit.zen.gui.legacy;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import lombok.Getter;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontStore;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Dropdown-style enum widget aligned with the Epsilon 26.2 {@code EnumWidget}:
 * a rounded value field that opens a list of modes, with PRIMARY highlighting
 * for the current value and the selected option.
 */
public class ModeComponent extends SettingComponent {
    private static final int PADDING_X = 6;
    private static final int FIELD_RADIUS = 5;
    private static final int OPTION_HEIGHT = 14;
    private static final int OPTION_GAP = 1;
    /** DropdownTheme.SETTING_GAP: one setting gap between the field and the list. */
    private static final int DROPDOWN_GAP = ModuleButton.SETTING_GAP;
    private static final int CHEVRON_SPACE = 14;
    private static final float ACCENT_WIDTH = 2.0f;

    /** EnumWidget text scales applied to GuiTextMetrics.BASE_FONT_SIZE (16). */
    private static final float BASE_FONT_SIZE = 16.0f;
    private static final float LABEL_TEXT_SIZE = BASE_FONT_SIZE * 0.54f;
    private static final float FIELD_TEXT_SIZE = BASE_FONT_SIZE * 0.5f;
    private static final float OPTION_TEXT_SIZE = BASE_FONT_SIZE * 0.48f;

    private static final FontRenderer LABEL_RENDERER = FontPresets.epsilonDefault(LABEL_TEXT_SIZE);
    private static final FontRenderer VALUE_RENDERER = FontPresets.epsilonDefault(FIELD_TEXT_SIZE);
    private static final FontRenderer OPTION_RENDERER = FontPresets.epsilonDefault(OPTION_TEXT_SIZE);

    private final ModeSetting modeSetting;
    @Getter
    private boolean dropdownOpen = false;

    public ModeComponent(Setting<?> setting, ModuleButton moduleButton, int yOffset) {
        super(setting, moduleButton, yOffset);
        this.modeSetting = (ModeSetting)setting;
    }

    /** Epsilon font with the legacy font as a load-failure fallback. */
    private static CustomFont font(FontRenderer renderer) {
        CustomFont font = renderer.getFont();
        return font != null ? font : FontStore.OPENSANS_16;
    }

    /** Trims text to a non-negative pixel width, keeping an ellipsis when it fits. */
    private static String fitText(CustomFont font, String text, float maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        float limit = Math.max(0.0f, maxWidth);
        if (limit <= 0.0f) {
            return "";
        }
        if (font.getStringWidth(text) <= limit) {
            return text;
        }
        String ellipsis = "...";
        if (font.getStringWidth(ellipsis) > limit) {
            StringBuilder clipped = new StringBuilder();
            for (int i = 0; i < text.length(); ++i) {
                String next = clipped + String.valueOf(text.charAt(i));
                if (font.getStringWidth(next) > limit) {
                    break;
                }
                clipped.append(text.charAt(i));
            }
            return clipped.toString();
        }
        String head = text;
        while (!head.isEmpty() && font.getStringWidth(head + ellipsis) > limit) {
            head = head.substring(0, head.length() - 1);
        }
        return head.isEmpty() ? "" : head + ellipsis;
    }

    private int fieldX() {
        return this.parentButton.getSettingX() + PADDING_X;
    }

    private int fieldWidth() {
        return Math.max(0, this.parentButton.getSettingWidth() - PADDING_X * 2);
    }

    private int fieldY() {
        return this.parentButton.getSettingAreaY() + this.yOffset;
    }

    private int fieldHeight() {
        return Math.max(0, this.parentButton.getSettingRowHeight());
    }

    private int optionStep() {
        return OPTION_HEIGHT + OPTION_GAP;
    }

    @Override
    public void renderWithAlpha(PoseStack poseStack, int mouseX, int mouseY, float partialTicks, float alpha) {
        CustomFont labelFont = font(LABEL_RENDERER);
        CustomFont valueFont = font(VALUE_RENDERER);
        CustomFont optionFont = font(OPTION_RENDERER);
        int fieldX = this.fieldX();
        int fieldWidth = this.fieldWidth();
        int fieldY = this.fieldY();
        int fieldHeight = this.fieldHeight();
        if (fieldWidth <= 0 || fieldHeight <= 0) {
            return;
        }

        boolean fieldHovered = this.isFieldHovered(mouseX, mouseY);
        boolean active = fieldHovered || this.dropdownOpen;
        Color outline = ModuleButton.lerpColor(EpsilonGuiTheme.OUTLINE_SOFT, EpsilonGuiTheme.PRIMARY,
                active ? 1.0f : 0.0f);
        Color surface = ModuleButton.lerpColor(EpsilonGuiTheme.SURFACE_CONTAINER,
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, active ? 1.0f : 0.0f);
        ModuleButton.drawRounded(poseStack, fieldX, fieldY, fieldWidth, fieldHeight, FIELD_RADIUS,
                ModuleButton.alphaColor(outline, alpha));
        ModuleButton.drawRounded(poseStack, fieldX + 1, fieldY + 1,
                Math.max(0, fieldWidth - 2), Math.max(0, fieldHeight - 2),
                Math.max(0, FIELD_RADIUS - 1), ModuleButton.alphaColor(surface, alpha));

        String current = this.modeSetting.getValue() == null ? "" : this.modeSetting.getValue();
        String name = this.modeSetting.getName() == null ? "" : this.modeSetting.getName();
        float contentLeft = (float)(fieldX + PADDING_X);
        float contentRight = (float)(fieldX + fieldWidth - CHEVRON_SPACE);
        float available = Math.max(0.0f, contentRight - contentLeft - 4.0f);
        // Keep at least part of the label visible even when the value is long.
        float maxValueWidth = available * 0.6f;
        String valueText = fitText(valueFont, current, maxValueWidth);
        float valueWidth = Math.min(valueFont.getStringWidth(valueText), Math.max(0.0f, maxValueWidth));
        float valueX = Math.max(contentLeft, contentRight - valueWidth);
        String labelText = fitText(labelFont, name, valueX - contentLeft - 4.0f);

        float labelY = (float)fieldY + Math.max(0.0f,
                ((float)fieldHeight - labelFont.getFontHeight()) / 2.0f);
        float valueY = (float)fieldY + Math.max(0.0f,
                ((float)fieldHeight - valueFont.getFontHeight()) / 2.0f);
        if (!labelText.isEmpty()) {
            labelFont.drawString(poseStack, labelText, contentLeft, labelY,
                    ModuleButton.alphaColor(EpsilonGuiTheme.TEXT_PRIMARY, alpha));
        }
        if (!valueText.isEmpty()) {
            valueFont.drawString(poseStack, valueText, valueX, valueY,
                    ModuleButton.alphaColor(EpsilonGuiTheme.PRIMARY, alpha));
        }
        this.drawChevron(poseStack, (float)(fieldX + fieldWidth) - 8.0f,
                (float)fieldY + (float)fieldHeight / 2.0f,
                this.dropdownOpen ? 1.0f : 0.0f,
                ModuleButton.alphaColor(active ? EpsilonGuiTheme.PRIMARY : EpsilonGuiTheme.TEXT_PRIMARY, alpha));

        if (!this.dropdownOpen) {
            return;
        }
        String[] modes = this.getModes();
        int dropdownHeight = Math.max(0, this.getDropdownHeight());
        if (modes.length == 0 || dropdownHeight <= 0) {
            return;
        }
        int dropdownY = fieldY + fieldHeight + DROPDOWN_GAP;
        ModuleButton.drawRounded(poseStack, fieldX, dropdownY, fieldWidth, dropdownHeight,
                FIELD_RADIUS, ModuleButton.alphaColor(EpsilonGuiTheme.SURFACE_CONTAINER, alpha));

        for (int i = 0; i < modes.length; ++i) {
            String mode = modes[i];
            int optionY = dropdownY + i * this.optionStep();
            if (optionY >= dropdownY + dropdownHeight) {
                break;
            }
            int optionHeight = Math.max(0, Math.min(OPTION_HEIGHT, dropdownY + dropdownHeight - optionY));
            if (optionHeight <= 0) {
                continue;
            }
            boolean optionHovered = mouseX >= (double)fieldX && mouseX <= (double)(fieldX + fieldWidth)
                    && mouseY >= (double)optionY && mouseY < (double)(optionY + optionHeight);
            boolean isSelected = mode != null && mode.equals(current);
            Color optionSurface = isSelected
                    ? ModuleButton.lerpColor(EpsilonGuiTheme.SURFACE_CONTAINER, EpsilonGuiTheme.PRIMARY, 0.18f)
                    : (optionHovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH : EpsilonGuiTheme.SURFACE_CONTAINER);
            ModuleButton.drawRounded(poseStack, fieldX, optionY, fieldWidth, optionHeight,
                    FIELD_RADIUS, ModuleButton.alphaColor(optionSurface, alpha));
            if (isSelected) {
                ModuleButton.drawRounded(poseStack, fieldX + 1, optionY, ACCENT_WIDTH, optionHeight,
                        ACCENT_WIDTH / 2.0f, ModuleButton.alphaColor(EpsilonGuiTheme.PRIMARY, alpha));
            }
            float textX = (float)(fieldX + PADDING_X) + ACCENT_WIDTH + 2.0f;
            float maxTextWidth = Math.max(0.0f, (float)(fieldX + fieldWidth) - PADDING_X - textX);
            float textY = (float)optionY + Math.max(0.0f,
                    ((float)optionHeight - optionFont.getFontHeight()) / 2.0f);
            optionFont.drawString(poseStack, fitText(optionFont, mode, maxTextWidth), textX, textY,
                    ModuleButton.alphaColor(isSelected ? EpsilonGuiTheme.PRIMARY : EpsilonGuiTheme.TEXT_PRIMARY,
                            alpha));
        }
    }

    private static void drawChevron(PoseStack pose, float centerX, float centerY, float progress, int color) {
        float p = Math.max(0.0f, Math.min(1.0f, progress));
        if (p >= 0.5f) {
            RenderUtil.drawFilledRect(pose, centerX - 3.0f, centerY - 1.0f, 6, 1, color);
            RenderUtil.drawFilledRect(pose, centerX - 2.0f, centerY, 4, 1, color);
            RenderUtil.drawFilledRect(pose, centerX - 1.0f, centerY + 1.0f, 2, 1, color);
        } else {
            RenderUtil.drawFilledRect(pose, centerX - 1.0f, centerY - 3.0f, 1, 6, color);
            RenderUtil.drawFilledRect(pose, centerX, centerY - 2.0f, 1, 4, color);
            RenderUtil.drawFilledRect(pose, centerX + 1.0f, centerY - 1.0f, 1, 2, color);
        }
    }

    private boolean isFieldHovered(double mouseX, double mouseY) {
        int fieldX = this.fieldX();
        int fieldWidth = this.fieldWidth();
        int fieldY = this.fieldY();
        int fieldHeight = this.fieldHeight();
        return mouseX >= (double)fieldX && mouseX <= (double)(fieldX + fieldWidth)
                && mouseY >= (double)fieldY && mouseY <= (double)(fieldY + fieldHeight);
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        int fieldX = this.fieldX();
        int fieldWidth = this.fieldWidth();
        int fieldY = this.fieldY();
        int fieldHeight = this.fieldHeight();
        String[] modes = this.getModes();

        if (this.dropdownOpen) {
            int dropdownY = fieldY + fieldHeight + DROPDOWN_GAP;
            int dropdownHeight = Math.max(0, this.getDropdownHeight());
            if (mouseX >= (double)fieldX && mouseX <= (double)(fieldX + fieldWidth)
                    && mouseY >= (double)dropdownY && mouseY < (double)(dropdownY + dropdownHeight)) {
                int itemIndex = (int)((mouseY - (double)dropdownY) / (double)this.optionStep());
                if (itemIndex >= 0 && itemIndex < modes.length && modes[itemIndex] != null) {
                    this.modeSetting.setValue(modes[itemIndex]);
                }
                this.dropdownOpen = false;
                this.parentButton.panel.recalcLayout();
                return;
            }
        }

        if ((button == 0 || button == 1) && this.isFieldHovered(mouseX, mouseY) && modes.length > 1) {
            this.dropdownOpen = !this.dropdownOpen;
            this.parentButton.panel.recalcLayout();
            return;
        }
        if (this.dropdownOpen) {
            this.dropdownOpen = false;
            this.parentButton.panel.recalcLayout();
        }
    }

    @Override
    public boolean isHovered(double mouseX, double mouseY) {
        if (this.isFieldHovered(mouseX, mouseY)) {
            return true;
        }
        if (this.dropdownOpen) {
            int fieldX = this.fieldX();
            int fieldWidth = this.fieldWidth();
            int dropdownY = this.fieldY() + this.fieldHeight() + DROPDOWN_GAP;
            int dropdownHeight = Math.max(0, this.getDropdownHeight());
            return mouseX >= (double)fieldX && mouseX <= (double)(fieldX + fieldWidth)
                    && mouseY >= (double)dropdownY && mouseY <= (double)(dropdownY + dropdownHeight);
        }
        return false;
    }

    @Override
    public void mouseReleased(double mouseX, double mouseY, int button) {
        super.mouseReleased(mouseX, mouseY, button);
    }

    /** Closes any dropdown left open when the GUI was closed. */
    public void resetState() {
        if (this.dropdownOpen) {
            this.dropdownOpen = false;
            this.parentButton.panel.recalcLayout();
        }
    }

    /** 14px per option plus a 1px gap; fits the module's extra layout height exactly. */
    public int getDropdownHeight() {
        int count = this.getModes().length;
        if (count <= 0) {
            return 0;
        }
        return Math.max(0, count * OPTION_HEIGHT + (count - 1) * OPTION_GAP);
    }

    public String[] getModes() {
        String[] modes = this.modeSetting.getModes();
        return modes == null ? new String[0] : modes;
    }
}
