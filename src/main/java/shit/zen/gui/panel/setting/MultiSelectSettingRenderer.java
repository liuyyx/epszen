package shit.zen.gui.panel.setting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.MultiSelectSetting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Multi-select renderer: a compact field with a selection-count chip opens a
 * popup of 16px pill-shaped option chips (999px radius, clamped to a pill).
 * An empty option list keeps the field but produces no popup geometry.
 */
public class MultiSelectSettingRenderer extends ClientBase implements SettingRenderer {
    // 结构色统一从 EpsilonGuiTheme 实时读取，保留源调色板数值。
    private static int textPrimary() { return EpsilonGuiTheme.TEXT_PRIMARY_ARGB; }
    private static int textSecondary() { return EpsilonGuiTheme.TEXT_SECONDARY_ARGB; }
    private static int textMuted() { return EpsilonGuiTheme.TEXT_MUTED_ARGB; }
    private static int textGlow() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, 60).getRGB(); }
    private static int surfaceLow() { return EpsilonGuiTheme.SURFACE_CONTAINER_LOW_ARGB; }
    private static int surface() { return EpsilonGuiTheme.SURFACE_CONTAINER_ARGB; }
    private static int surfaceHigh() { return EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB; }
    private static int outlineSoft() { return EpsilonGuiTheme.OUTLINE_SOFT_ARGB; }
    private static int primary() { return EpsilonGuiTheme.PRIMARY_ARGB; }
    private static int primaryContainer() { return EpsilonGuiTheme.PRIMARY_CONTAINER_ARGB; }

    private static final float ROW_HEIGHT = 24.0f;
    private static final float CHIP_HEIGHT = 16.0f;
    private static final float CHIP_RADIUS = 999.0f;
    private static final float CHIP_PADDING_X = 6.0f;
    private static final float CHIP_MIN_WIDTH = 32.0f;
    private static final float FIELD_PADDING_X = 6.0f;
    private static final float FIELD_RADIUS = 5.0f;
    private static final float POPUP_GAP = 2.0f;
    private static final float POPUP_PADDING = 2.0f;
    private static final float OPTION_GAP = 1.0f;

    private final Map<MultiSelectSetting, Boolean> openStates = new HashMap<>();
    private final Map<MultiSelectSetting, Float> openAnimations = new HashMap<>();
    private final Map<MultiSelectSetting, Float> fieldHoverAnimations = new HashMap<>();
    private final Map<MultiSelectSetting, Map<String, Float>> optionHoverAnimations = new HashMap<>();

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof MultiSelectSetting multiSelectSetting)) {
            return 0;
        }
        List<String> options = options(multiSelectSetting);
        Layout layout = layout(x, y, width, scale, options.size());

        boolean open = openStates.getOrDefault(multiSelectSetting, false);
        float openProgress = animate(openAnimations, multiSelectSetting, open ? 1.0f : 0.0f, 0.18f);
        boolean fieldHovered = inBounds(mouseX, mouseY, layout.fieldX, layout.fieldY,
                layout.fieldWidth, layout.fieldHeight);
        float fieldHover = animate(fieldHoverAnimations, multiSelectSetting,
                fieldHovered || open ? 1.0f : 0.0f, 0.25f);

        int fieldRadius = Math.max(1, dim(FIELD_RADIUS, scale));
        rounded(guiGraphics, layout.fieldX, layout.fieldY, layout.fieldWidth, layout.fieldHeight,
                fieldRadius, withAlpha(lerpArgb(outlineSoft(), primary(),
                        fieldHover * 0.6f + openProgress * 0.4f), alpha));
        int inset = Math.max(1, Math.round(scale));
        rounded(guiGraphics, layout.fieldX + inset, layout.fieldY + inset,
                layout.fieldWidth - inset * 2L, layout.fieldHeight - inset * 2L,
                Math.max(0, fieldRadius - inset),
                withAlpha(lerpArgb(surfaceLow(), surfaceHigh(), fieldHover), alpha));

        FontRenderer nameFont = FontPresets.epsilonDefault(Math.max(6.0f, 13.0f * scale));
        float nameY = layout.fieldY + (layout.fieldHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        float nameSpace = Math.max(0.0f, layout.countX - layout.fieldX - dim(FIELD_PADDING_X, scale) * 2L);
        TextGlow.drawGlowText(fitText(multiSelectSetting.getName(), nameFont, nameSpace),
                layout.fieldX + dim(FIELD_PADDING_X, scale), nameY, nameFont,
                withAlpha(textPrimary(), alpha), withAlpha(textGlow(), alpha), 4.0f * scale);

        List<String> values = multiSelectSetting.getValue();
        int selectedCount = values == null ? 0 : countSelected(multiSelectSetting, options);
        drawCountChip(guiGraphics, layout, selectedCount, options.size(), alpha, scale);

        int expandedHeight = Math.min(layout.popupHeight,
                Math.round(layout.popupHeight * openProgress));
        if (!options.isEmpty() && expandedHeight > 0) {
            drawOptions(guiGraphics, multiSelectSetting, options, layout, expandedHeight,
                    mouseX, mouseY, alpha, scale);
        }
        return layout.fieldHeight + expandedHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof MultiSelectSetting multiSelectSetting)) {
            return false;
        }
        List<String> options = options(multiSelectSetting);
        Layout layout = layout(x, y, width, scale, options.size());
        boolean open = openStates.getOrDefault(multiSelectSetting, false);

        if (inBounds(mouseX, mouseY, layout.fieldX, layout.fieldY, layout.fieldWidth, layout.fieldHeight)) {
            if (button == 0 || button == 1) {
                openStates.put(multiSelectSetting, !open);
                return true;
            }
            return false;
        }
        if (!open) {
            return false;
        }
        if (button != 0) {
            return true;
        }
        int expandedHeight = Math.min(layout.popupHeight,
                Math.round(layout.popupHeight * openAnimations.getOrDefault(multiSelectSetting, 0.0f)));
        if (expandedHeight > 0 && inBounds(mouseX, mouseY, layout.popupX, layout.popupY,
                layout.popupWidth, expandedHeight)) {
            int optionY = layout.popupY + layout.popupPadding;
            for (String option : options) {
                if (inBounds(mouseX, mouseY, layout.popupX, optionY,
                        layout.popupWidth, layout.chipHeight)) {
                    toggleOption(multiSelectSetting, option);
                    return true;
                }
                optionY += layout.chipHeight + layout.optionGap;
            }
        }
        openStates.put(multiSelectSetting, false);
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof MultiSelectSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        if (!(setting instanceof MultiSelectSetting multiSelectSetting)) {
            return dim(ROW_HEIGHT, scale);
        }
        int popupHeight = popupHeight(scale, options(multiSelectSetting).size());
        float open = openAnimations.getOrDefault(multiSelectSetting, 0.0f);
        return dim(ROW_HEIGHT, scale) + Math.min(popupHeight, Math.round(popupHeight * open));
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
    }

    private void drawCountChip(GuiGraphics guiGraphics, Layout layout, int selectedCount,
                               int totalCount, float alpha, float scale) {
        int radius = Math.max(1, layout.chipHeight / 2);
        rounded(guiGraphics, layout.countX, layout.countY, layout.countWidth, layout.chipHeight,
                radius, withAlpha(surface(), alpha));
        rounded(guiGraphics, layout.countX, layout.countY, layout.countWidth, layout.chipHeight,
                radius, withAlpha(outlineSoft(), alpha * 0.8f));
        FontRenderer font = FontPresets.epsilonDefault(Math.max(5.0f, 11.0f * scale));
        String text = selectedCount + "/" + totalCount;
        float textY = layout.countY + (layout.chipHeight - font.getMetrics().capHeight()) * 0.5f;
        GlHelper.drawText(fitText(text, font, layout.countWidth - dim(CHIP_PADDING_X, scale) * 2L),
                layout.countX + dim(CHIP_PADDING_X, scale), textY, font,
                withAlpha(selectedCount > 0 ? primary() : textMuted(), alpha));
    }

    private void drawOptions(GuiGraphics guiGraphics, MultiSelectSetting setting, List<String> options,
                             Layout layout, int expandedHeight, int mouseX, int mouseY,
                             float alpha, float scale) {
        rounded(guiGraphics, layout.popupX, layout.popupY, layout.popupWidth, expandedHeight,
                Math.max(1, dim(FIELD_RADIUS, scale)), withAlpha(surface(), alpha));
        rounded(guiGraphics, layout.popupX, layout.popupY, layout.popupWidth, expandedHeight,
                Math.max(1, dim(FIELD_RADIUS, scale)), withAlpha(outlineSoft(), alpha * 0.7f));

        Map<String, Float> optionHovers = optionHoverAnimations.computeIfAbsent(setting, key -> new HashMap<>());
        FontRenderer font = FontPresets.epsilonDefault(Math.max(5.0f, 11.0f * scale));
        int optionY = layout.popupY + layout.popupPadding;
        for (String option : options) {
            if (optionY >= layout.popupY + expandedHeight) {
                break;
            }
            int height = Math.min(layout.chipHeight,
                    Math.max(0, layout.popupY + expandedHeight - optionY));
            if (height <= 0 || option == null) {
                optionY += layout.chipHeight + layout.optionGap;
                continue;
            }
            float hover = animate(optionHovers, option,
                    inBounds(mouseX, mouseY, layout.popupX, optionY, layout.popupWidth, height)
                            ? 1.0f : 0.0f, 0.25f);
            boolean selected = setting.getValue() != null && setting.isSelected(option);
            int chipRadius = Math.max(1, Math.round(Math.min(height * 0.5f, CHIP_RADIUS)));
            rounded(guiGraphics, layout.popupX, optionY, layout.popupWidth, height, chipRadius,
                    withAlpha(selected
                            ? lerpArgb(primaryContainer(), primary(), hover * 0.18f)
                            : lerpArgb(surfaceLow(), surfaceHigh(), hover), alpha));
            if (!selected) {
                rounded(guiGraphics, layout.popupX, optionY, layout.popupWidth, height,
                        chipRadius, withAlpha(outlineSoft(), alpha));
            }
            if (selected) {
                RenderUtil.drawFilledRect(guiGraphics.pose(), layout.popupX + inset(scale),
                        optionY + inset(scale), Math.max(1, Math.round(2.0f * scale)),
                        Math.max(0, height - inset(scale) * 2), withAlpha(primary(), alpha));
            } else if (hover > 0.01f) {
                rounded(guiGraphics, layout.popupX, optionY, layout.popupWidth, height, chipRadius,
                        withAlpha(textPrimary(), alpha * hover * (12.0f / 255.0f)));
            }
            float textY = optionY + (height - font.getMetrics().capHeight()) * 0.5f;
            GlHelper.drawText(fitText(option, font,
                            layout.popupWidth - dim(14.0f, scale) - inset(scale) * 2L),
                    layout.popupX + dim(7.0f, scale) + inset(scale) * 2L,
                    textY, font,
                    withAlpha(selected ? primary() : lerpArgb(textSecondary(), textPrimary(), hover), alpha));
            optionY += layout.chipHeight + layout.optionGap;
        }
    }

    private static List<String> options(MultiSelectSetting setting) {
        List<String> options = setting.getOptions();
        return options == null ? new ArrayList<>() : options;
    }

    private static int countSelected(MultiSelectSetting setting, List<String> options) {
        List<String> values = setting.getValue();
        if (values == null) {
            return 0;
        }
        int count = 0;
        for (String option : options) {
            if (option != null && values.contains(option)) {
                count++;
            }
        }
        return count;
    }

    private static void toggleOption(MultiSelectSetting setting, String option) {
        if (option == null) {
            return;
        }
        List<String> values = setting.getValue();
        if (values == null) {
            values = new ArrayList<>();
            setting.setValue(values);
        }
        boolean nowSelected = !values.contains(option);
        if (nowSelected) {
            values.add(option);
        } else {
            values.remove(option);
        }
        if (PanelClickGui.panelClickGui != null) {
            PanelClickGui.panelClickGui.addToast(
                    option + (nowSelected ? " enabled" : " disabled"));
        }
    }

    private static Layout layout(int x, int y, int width, float scale, int optionCount) {
        int rowHeight = dim(ROW_HEIGHT, scale);
        int chipHeight = Math.max(2, dim(CHIP_HEIGHT, scale));
        int padding = dim(CHIP_PADDING_X, scale);
        FontRenderer countFont = FontPresets.epsilonDefault(Math.max(5.0f, 11.0f * scale));
        int countWidth = Math.max(dim(CHIP_MIN_WIDTH, scale),
                Math.min(Math.max(1, width - padding * 2),
                        Math.round(GlHelper.getStringWidth("0/" + optionCount, countFont)) + padding * 2));
        int countX = x + width - padding - countWidth;
        int countY = y + (rowHeight - chipHeight) / 2;

        int popupHeight = popupHeight(scale, optionCount);
        return new Layout(x, y, Math.max(1, width), rowHeight, countX, countY, countWidth,
                chipHeight, x, y + rowHeight + dim(POPUP_GAP, scale), Math.max(1, width),
                popupHeight, Math.max(0, dim(POPUP_PADDING, scale)),
                Math.max(0, dim(OPTION_GAP, scale)));
    }

    private static int popupHeight(float scale, int optionCount) {
        if (optionCount <= 0) {
            return 0;
        }
        int padding = Math.max(0, dim(POPUP_PADDING, scale));
        int chipHeight = Math.max(2, dim(CHIP_HEIGHT, scale));
        int gap = Math.max(0, dim(OPTION_GAP, scale));
        return padding * 2 + optionCount * chipHeight + (optionCount - 1) * gap;
    }

    private static String fitText(String text, FontRenderer font, float maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        float available = Math.max(0.0f, maxWidth);
        if (GlHelper.getStringWidth(text, font) <= available) {
            return text;
        }
        String ellipsis = "...";
        if (GlHelper.getStringWidth(ellipsis, font) > available) {
            return "";
        }
        String trimmed = text;
        while (!trimmed.isEmpty() && GlHelper.getStringWidth(trimmed + ellipsis, font) > available) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed + ellipsis;
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static float animate(Map<MultiSelectSetting, Float> animations, MultiSelectSetting setting,
                                 float target, float speed) {
        float current = animations.getOrDefault(setting, target);
        current = Math.abs(target - current) > 0.01f
                ? LerpUtil.smoothLerp(current, target, speed) : target;
        current = Math.max(0.0f, Math.min(1.0f, current));
        animations.put(setting, current);
        return current;
    }

    private static float animate(Map<String, Float> animations, String key, float target, float speed) {
        float current = animations.getOrDefault(key, target);
        current = Math.abs(target - current) > 0.01f
                ? LerpUtil.smoothLerp(current, target, speed) : target;
        current = Math.max(0.0f, Math.min(1.0f, current));
        animations.put(key, current);
        return current;
    }

    private static int dim(float value, float scale) {
        return Math.max(0, Math.round(value * Math.max(0.0f, scale)));
    }

    private static int inset(float scale) {
        return Math.max(1, Math.round(scale));
    }

    private static int withAlpha(int color, float alpha) {
        int original = (color >>> 24) & 0xFF;
        int combined = Math.round(original * Math.max(0.0f, Math.min(1.0f, alpha)));
        return (combined << 24) | (color & 0xFFFFFF);
    }

    private static int lerpArgb(int from, int to, float t) {
        float progress = Math.max(0.0f, Math.min(1.0f, t));
        int a = Math.round(lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, progress));
        int r = Math.round(lerp((from >>> 16) & 0xFF, (to >>> 16) & 0xFF, progress));
        int g = Math.round(lerp((from >>> 8) & 0xFF, (to >>> 8) & 0xFF, progress));
        int b = Math.round(lerp(from & 0xFF, to & 0xFF, progress));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    private static void rounded(GuiGraphics guiGraphics, float x, float y, float width,
                                float height, float radius, int color) {
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float safeRadius = Math.max(0.0f, Math.min(radius, Math.min(safeWidth, safeHeight) * 0.5f));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, safeWidth, safeHeight, safeRadius, color);
    }

    private record Layout(int fieldX, int fieldY, int fieldWidth, int fieldHeight,
                          int countX, int countY, int countWidth, int chipHeight,
                          int popupX, int popupY, int popupWidth, int popupHeight,
                          int popupPadding, int optionGap) {
    }
}
