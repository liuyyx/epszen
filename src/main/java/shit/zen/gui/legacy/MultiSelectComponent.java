package shit.zen.gui.legacy;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.List;
import lombok.Getter;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontStore;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.MultiSelectSetting;

/**
 * Dropdown-style multi-select widget: a selection-count pill in the header and pill-shaped
 * option chips. Colours and hit-testing follow the Epsilon 26.2 StringListSettingWidget /
 * AbstractSetSettingWidget and the string-list popup rows.
 */
public class MultiSelectComponent extends SettingComponent {
    private static final int PADDING_X = 6;
    private static final int FIELD_RADIUS = 5;
    private static final int OPTION_HEIGHT = 14;
    private static final int OPTION_GAP = 1;
    private static final int DROPDOWN_GAP = 2;
    private static final int CHIP_RADIUS = EpsilonGuiTheme.CHIP_RADIUS;
    private static final int ACCENT_WIDTH = 2;
    private static final float TEXT_SIZE = 12.0f;
    private static final float SELECTED_HOVER_MIX = 0.24f;
    private static final float SELECTED_IDLE_MIX = 0.08f;

    private static final FontRenderer TEXT_RENDERER = FontPresets.epsilonDefault(TEXT_SIZE);

    private final MultiSelectSetting multiSelectSetting;
    @Getter
    private boolean dropdownOpen;

    public MultiSelectComponent(Setting<?> setting, ModuleButton moduleButton, int yOffset) {
        super(setting, moduleButton, yOffset);
        this.multiSelectSetting = (MultiSelectSetting)setting;
    }

    /** Epsilon font with the legacy font as a load-failure fallback. */
    private static CustomFont font() {
        CustomFont font = TEXT_RENDERER.getFont();
        return font != null ? font : FontStore.OPENSANS_16;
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

    /** Trims text to a non-negative pixel width, keeping an ellipsis when it fits. */
    private static String fitText(CustomFont font, String text, float maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        float limit = Math.max(0.0f, maxWidth);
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

    @Override
    public void renderWithAlpha(PoseStack poseStack, int mouseX, int mouseY, float partialTicks, float alpha) {
        CustomFont font = font();
        int fieldX = this.fieldX();
        int fieldWidth = this.fieldWidth();
        int fieldY = this.fieldY();
        int fieldHeight = this.fieldHeight();
        if (fieldWidth <= 0 || fieldHeight <= 0) {
            return;
        }

        boolean fieldHovered = this.isHeaderHovered(mouseX, mouseY);
        boolean active = fieldHovered || this.dropdownOpen;
        Color surface = ModuleButton.lerpColor(EpsilonGuiTheme.SURFACE_CONTAINER_LOW,
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, active ? 1.0f : 0.25f);
        Color outline = ModuleButton.lerpColor(EpsilonGuiTheme.OUTLINE_SOFT, EpsilonGuiTheme.PRIMARY,
                active ? 1.0f : 0.0f);
        ModuleButton.drawRounded(poseStack, fieldX, fieldY, fieldWidth, fieldHeight, FIELD_RADIUS,
                ModuleButton.alphaColor(outline, alpha));
        ModuleButton.drawRounded(poseStack, fieldX + 1, fieldY + 1,
                Math.max(0, fieldWidth - 2), Math.max(0, fieldHeight - 2),
                Math.max(0, FIELD_RADIUS - 1), ModuleButton.alphaColor(surface, alpha));

        List<String> options = this.multiSelectSetting.getOptions();
        int total = options == null ? 0 : options.size();
        int selectedCount = 0;
        if (options != null) {
            for (String option : options) {
                if (option != null && this.multiSelectSetting.isSelected(option)) {
                    ++selectedCount;
                }
            }
        }

        float chipWidth = font.getStringWidth(selectedCount + "/" + total) + PADDING_X * 2;
        chipWidth = Math.min(chipWidth, Math.max(0.0f, (float)fieldWidth - PADDING_X * 2));
        float chipHeight = Math.max(0.0f, fieldHeight - 4);
        float chipX = Math.max((float)fieldX,
                (float)(fieldX + fieldWidth) - PADDING_X - chipWidth);
        float chipY = (float)fieldY + ((float)fieldHeight - chipHeight) / 2.0f;
        ModuleButton.drawRounded(poseStack, chipX, chipY, chipWidth, chipHeight, CHIP_RADIUS,
                ModuleButton.alphaColor(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, alpha));
        font.drawString(poseStack,
                fitText(font, selectedCount + "/" + total, Math.max(0.0f, chipWidth - PADDING_X * 2)),
                chipX + PADDING_X, chipY + (chipHeight - font.getFontHeight()) / 2.0f,
                ModuleButton.alphaColor(selectedCount > 0
                        ? EpsilonGuiTheme.PRIMARY : EpsilonGuiTheme.TEXT_SECONDARY, alpha));

        String name = this.multiSelectSetting.getName() == null ? "" : this.multiSelectSetting.getName();
        float nameX = (float)(fieldX + PADDING_X);
        float nameY = (float)fieldY + ((float)fieldHeight - font.getFontHeight()) / 2.0f;
        font.drawString(poseStack, fitText(font, name, chipX - nameX - 4.0f), nameX, nameY,
                ModuleButton.alphaColor(EpsilonGuiTheme.TEXT_PRIMARY, alpha));

        if (!this.dropdownOpen || options == null || options.isEmpty()) {
            return;
        }
        int dropdownY = fieldY + fieldHeight + DROPDOWN_GAP;
        int dropdownHeight = Math.max(0, this.getDropdownHeight());
        for (int i = 0; i < options.size(); ++i) {
            String option = options.get(i);
            if (option == null) {
                continue;
            }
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
            boolean isSelected = this.multiSelectSetting.isSelected(option);
            Color chip = isSelected
                    ? ModuleButton.lerpColor(EpsilonGuiTheme.PRIMARY_CONTAINER, EpsilonGuiTheme.PRIMARY,
                            optionHovered ? SELECTED_HOVER_MIX : SELECTED_IDLE_MIX)
                    : (optionHovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST
                            : EpsilonGuiTheme.SURFACE_CONTAINER);
            ModuleButton.drawRounded(poseStack, fieldX, optionY, fieldWidth, optionHeight, CHIP_RADIUS,
                    ModuleButton.alphaColor(chip, alpha));
            if (isSelected) {
                ModuleButton.drawRounded(poseStack, fieldX + 1, optionY + 2, ACCENT_WIDTH,
                        Math.max(0, optionHeight - 4), 1.0f,
                        ModuleButton.alphaColor(EpsilonGuiTheme.PRIMARY, alpha));
            }
            float optionTextX = (float)(fieldX + PADDING_X + ACCENT_WIDTH + 2);
            float optionTextY = (float)optionY + ((float)optionHeight - font.getFontHeight()) / 2.0f;
            Color textColor = isSelected ? EpsilonGuiTheme.PRIMARY
                    : (optionHovered ? EpsilonGuiTheme.TEXT_PRIMARY : EpsilonGuiTheme.TEXT_SECONDARY);
            font.drawString(poseStack,
                    fitText(font, option, (float)(fieldX + fieldWidth) - PADDING_X - optionTextX),
                    optionTextX, optionTextY, ModuleButton.alphaColor(textColor, alpha));
        }
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        int fieldX = this.fieldX();
        int fieldWidth = this.fieldWidth();
        int fieldY = this.fieldY();
        int fieldHeight = this.fieldHeight();
        if (this.dropdownOpen) {
            int dropdownY = fieldY + fieldHeight + DROPDOWN_GAP;
            int dropdownHeight = Math.max(0, this.getDropdownHeight());
            if (mouseX >= (double)fieldX && mouseX <= (double)(fieldX + fieldWidth)
                    && mouseY >= (double)dropdownY && mouseY < (double)(dropdownY + dropdownHeight)) {
                if (button == 0) {
                    List<String> options = this.multiSelectSetting.getOptions();
                    List<String> values = this.multiSelectSetting.getValue();
                    int index = (int)((mouseY - (double)dropdownY) / (double)this.optionStep());
                    if (options != null && values != null && index >= 0 && index < options.size()) {
                        String option = options.get(index);
                        if (option != null) {
                            if (this.multiSelectSetting.isSelected(option)) {
                                values.remove(option);
                            } else {
                                values.add(option);
                            }
                        }
                    }
                }
                return;
            }
        }
        if ((button == 0 || button == 1) && this.isHeaderHovered(mouseX, mouseY)) {
            this.dropdownOpen = !this.dropdownOpen;
            this.parentButton.panel.recalcLayout();
        }
    }

    public int getDropdownHeight() {
        if (!this.dropdownOpen) {
            return 0;
        }
        List<String> options = this.multiSelectSetting.getOptions();
        int count = options == null ? 0 : options.size();
        if (count <= 0) {
            return 0;
        }
        return Math.max(0, count * OPTION_HEIGHT + (count - 1) * OPTION_GAP);
    }

    private boolean isHeaderHovered(double mouseX, double mouseY) {
        int fieldX = this.fieldX();
        int fieldWidth = this.fieldWidth();
        int fieldY = this.fieldY();
        int fieldHeight = this.fieldHeight();
        return mouseX >= (double)fieldX && mouseX <= (double)(fieldX + fieldWidth)
                && mouseY >= (double)fieldY && mouseY <= (double)(fieldY + fieldHeight);
    }

    @Override
    public boolean isHovered(double mouseX, double mouseY) {
        if (this.isHeaderHovered(mouseX, mouseY)) {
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

    /** Closes any dropdown left open when the GUI was closed. */
    public void resetState() {
        if (this.dropdownOpen) {
            this.dropdownOpen = false;
            this.parentButton.panel.recalcLayout();
        }
    }
}
