package shit.zen.gui.panel.setting;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Enum selector: the current value sits inside a compact assist chip and a
 * click opens a popup list where the active mode is highlighted with PRIMARY.
 */
public class ModeSettingRenderer extends ClientBase implements SettingRenderer {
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
    private static final float CHIP_MIN_WIDTH = 42.0f;
    private static final float CHIP_PADDING_X = 7.0f;
    private static final float CHEVRON_SPACE = 13.0f;
    private static final float TRAILING_INSET = 5.0f;
    private static final float POPUP_MIN_WIDTH = 96.0f;
    private static final float POPUP_PADDING = 2.0f;
    private static final float POPUP_GAP = 2.0f;
    private static final float OPTION_HEIGHT = 14.0f;
    private static final float OPTION_GAP = 1.0f;

    private final Map<ModeSetting, Boolean> openStates = new HashMap<>();
    private final Map<ModeSetting, Float> openAnimations = new HashMap<>();
    private final Map<ModeSetting, Float> chipHoverAnimations = new HashMap<>();
    private final Map<ModeSetting, Map<String, Float>> optionHoverAnimations = new HashMap<>();

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof ModeSetting modeSetting)) {
            return 0;
        }
        String[] modes = modes(modeSetting);
        String value = modeSetting.getValue();
        Layout layout = layout(x, y, width, scale, value, modes.length);

        boolean open = openStates.getOrDefault(modeSetting, false);
        float openProgress = animate(openAnimations, modeSetting, open ? 1.0f : 0.0f, 0.18f);
        boolean chipHovered = inBounds(mouseX, mouseY, layout.chipX, layout.chipY,
                layout.chipWidth, layout.chipHeight);
        float chipHover = animate(chipHoverAnimations, modeSetting,
                chipHovered || open ? 1.0f : 0.0f, 0.25f);

        FontRenderer nameFont = FontPresets.epsilonDefault(Math.max(6.0f, 13.0f * scale));
        float nameY = y + (layout.rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        TextGlow.drawGlowText(modeSetting.getName(), x, nameY, nameFont,
                withAlpha(value == null ? textMuted() : textPrimary(), alpha),
                withAlpha(textGlow(), alpha), 4.0f * scale);

        int chipRadius = Math.max(1, layout.chipHeight / 2);
        rounded(guiGraphics, layout.chipX, layout.chipY, layout.chipWidth, layout.chipHeight,
                chipRadius, withAlpha(lerpArgb(outlineSoft(), primary(), chipHover * 0.7f + openProgress * 0.3f), alpha));
        int inset = Math.max(1, Math.round(scale));
        int chipFill = lerpArgb(surfaceLow(), surfaceHigh(), chipHover);
        chipFill = lerpArgb(chipFill, primaryContainer(), openProgress * 0.75f);
        rounded(guiGraphics, layout.chipX + inset, layout.chipY + inset,
                layout.chipWidth - inset * 2L, layout.chipHeight - inset * 2L,
                Math.max(0.0f, chipRadius - inset), withAlpha(chipFill, alpha));

        FontRenderer chipFont = valueFont(scale);
        String display = value == null || value.isEmpty() ? "None" : value;
        float chipTextY = layout.chipY + (layout.chipHeight - chipFont.getMetrics().capHeight()) * 0.5f;
        GlHelper.drawText(fitText(display, chipFont, layout.chipWidth - dim(CHEVRON_SPACE, scale)
                        - dim(CHIP_PADDING_X, scale) * 2L),
                layout.chipX + dim(CHIP_PADDING_X, scale), chipTextY, chipFont,
                withAlpha(value == null ? textMuted() : primary(), alpha));
        drawChevron(guiGraphics, layout.chipX + layout.chipWidth - dim(8.0f, scale),
                layout.chipY + layout.chipHeight * 0.5f, Math.max(2, dim(5.0f, scale)),
                open, withAlpha(open ? primary() : textMuted(), alpha));

        int expandedHeight = Math.min(layout.popupHeight,
                Math.round(layout.popupHeight * openProgress));
        if (modes.length > 0 && expandedHeight > 0) {
            drawPopup(guiGraphics, modeSetting, modes, value, layout, expandedHeight,
                    mouseX, mouseY, alpha, scale);
        }
        return layout.rowHeight + expandedHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof ModeSetting modeSetting)) {
            return false;
        }
        String[] modes = modes(modeSetting);
        Layout layout = layout(x, y, width, scale, modeSetting.getValue(), modes.length);
        boolean open = openStates.getOrDefault(modeSetting, false);

        if (inBounds(mouseX, mouseY, layout.chipX, layout.chipY, layout.chipWidth, layout.chipHeight)) {
            if (button == 0 || button == 1) {
                openStates.put(modeSetting, !open);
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
                Math.round(layout.popupHeight * openAnimations.getOrDefault(modeSetting, 0.0f)));
        if (expandedHeight > 0 && inBounds(mouseX, mouseY, layout.popupX, layout.popupY,
                layout.popupWidth, expandedHeight)) {
            int optionY = layout.popupY + layout.popupPadding;
            for (String mode : modes) {
                if (mode == null) {
                    optionY += layout.optionHeight + layout.optionGap;
                    continue;
                }
                if (inBounds(mouseX, mouseY, layout.popupX, optionY, layout.popupWidth, layout.optionHeight)) {
                    modeSetting.setValue(mode);
                    openStates.put(modeSetting, false);
                    if (PanelClickGui.panelClickGui != null) {
                        PanelClickGui.panelClickGui.addToast(modeSetting.getName() + " set to " + mode);
                    }
                    return true;
                }
                optionY += layout.optionHeight + layout.optionGap;
            }
        }
        openStates.put(modeSetting, false);
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof ModeSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        if (!(setting instanceof ModeSetting modeSetting)) {
            return dim(ROW_HEIGHT, scale);
        }
        int popupHeight = popupHeight(scale, modes(modeSetting).length);
        float open = openAnimations.getOrDefault(modeSetting, 0.0f);
        return dim(ROW_HEIGHT, scale) + Math.min(popupHeight, Math.round(popupHeight * open));
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
    }

    private void drawPopup(GuiGraphics guiGraphics, ModeSetting setting, String[] modes, String value,
                           Layout layout, int expandedHeight, int mouseX, int mouseY,
                           float alpha, float scale) {
        rounded(guiGraphics, layout.popupX, layout.popupY, layout.popupWidth, expandedHeight,
                Math.max(1, dim(4.0f, scale)), withAlpha(surface(), alpha));
        rounded(guiGraphics, layout.popupX, layout.popupY, layout.popupWidth, expandedHeight,
                Math.max(1, dim(4.0f, scale)), withAlpha(outlineSoft(), alpha * 0.8f));

        Map<String, Float> optionHovers = optionHoverAnimations.computeIfAbsent(setting, key -> new HashMap<>());
        FontRenderer optionFont = FontPresets.epsilonDefault(Math.max(5.0f, 11.0f * scale));
        int optionY = layout.popupY + layout.popupPadding;
        for (String mode : modes) {
            if (mode == null || optionY >= layout.popupY + expandedHeight) {
                if (mode != null) {
                    optionY += layout.optionHeight + layout.optionGap;
                }
                continue;
            }
            int visibleHeight = Math.min(layout.optionHeight,
                    Math.max(0, layout.popupY + expandedHeight - optionY));
            if (visibleHeight <= 0) {
                optionY += layout.optionHeight + layout.optionGap;
                continue;
            }
            float hover = animate(optionHovers, mode,
                    inBounds(mouseX, mouseY, layout.popupX, optionY, layout.popupWidth, visibleHeight)
                            ? 1.0f : 0.0f, 0.25f);
            boolean selected = Objects.equals(mode, value);
            if (selected) {
                rounded(guiGraphics, layout.popupX, optionY, layout.popupWidth, visibleHeight,
                        Math.max(1, dim(4.0f, scale)), withAlpha(primaryContainer(), alpha));
                RenderUtil.drawFilledRect(guiGraphics.pose(), layout.popupX + inset(scale),
                        optionY + inset(scale), Math.max(1, Math.round(2.0f * scale)),
                        Math.max(0, visibleHeight - inset(scale) * 2), withAlpha(primary(), alpha));
            }
            if (hover > 0.01f) {
                rounded(guiGraphics, layout.popupX, optionY, layout.popupWidth, visibleHeight,
                        Math.max(1, dim(4.0f, scale)),
                        withAlpha(textPrimary(), alpha * hover * (12.0f / 255.0f)));
            }
            float textY = optionY + (visibleHeight - optionFont.getMetrics().capHeight()) * 0.5f;
            int textColor = selected ? primary() : lerpArgb(textSecondary(), textPrimary(), hover);
            GlHelper.drawText(fitText(mode, optionFont,
                            layout.popupWidth - dim(12.0f, scale) - inset(scale) * 2L),
                    layout.popupX + dim(6.0f, scale) + inset(scale) * 2L,
                    textY, optionFont, withAlpha(textColor, alpha));
            optionY += layout.optionHeight + layout.optionGap;
        }
    }
    private static String[] modes(ModeSetting setting) {
        String[] modes = setting.getModes();
        return modes == null ? new String[0] : modes;
    }

    private static FontRenderer valueFont(float scale) {
        return FontPresets.epsilonDefault(Math.max(6.0f, 12.0f * scale));
    }

    private static Layout layout(int x, int y, int width, float scale, String value, int modeCount) {
        int rowHeight = dim(ROW_HEIGHT, scale);
        int chipHeight = Math.max(2, dim(CHIP_HEIGHT, scale));
        int trailing = dim(TRAILING_INSET, scale);
        int usableWidth = Math.max(1, width - trailing * 2);
        String display = value == null || value.isEmpty() ? "None" : value;
        int textWidth = Math.max(0, Math.round(GlHelper.getStringWidth(display, valueFont(scale))));
        int chipWidth = Math.max(dim(CHIP_MIN_WIDTH, scale),
                Math.min(usableWidth,
                        textWidth + dim(CHIP_PADDING_X * 2.0f + CHEVRON_SPACE, scale)));
        int chipX = x + width - trailing - chipWidth;
        int chipY = y + (rowHeight - chipHeight) / 2;

        int popupWidth = Math.max(chipWidth, Math.min(Math.max(1, width), dim(POPUP_MIN_WIDTH, scale)));
        int popupX = Math.max(x, Math.min(chipX + chipWidth - popupWidth, x + width - popupWidth));
        int popupY = chipY + chipHeight + dim(POPUP_GAP, scale);
        return new Layout(rowHeight, chipX, chipY, chipWidth, chipHeight,
                popupX, popupY, popupWidth, popupHeight(scale, modeCount),
                Math.max(0, dim(POPUP_PADDING, scale)),
                Math.max(1, dim(OPTION_HEIGHT, scale)),
                Math.max(0, dim(OPTION_GAP, scale)));
    }

    private static int popupHeight(float scale, int modeCount) {
        if (modeCount <= 0) {
            return 0;
        }
        int padding = Math.max(0, dim(POPUP_PADDING, scale));
        int optionHeight = Math.max(1, dim(OPTION_HEIGHT, scale));
        int gap = Math.max(0, dim(OPTION_GAP, scale));
        return padding * 2 + modeCount * optionHeight + (modeCount - 1) * gap;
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

    private static void drawChevron(GuiGraphics guiGraphics, float centerX, float centerY,
                                    float size, boolean up, int color) {
        int rows = Math.max(1, Math.round(size));
        float rowHeight = Math.max(0.5f, size / rows);
        for (int i = 0; i < rows; i++) {
            float t = i / (float) rows;
            float halfWidth = Math.max(0.0f, size * 0.5f * (up ? t : 1.0f - t));
            float rowY = centerY - size * 0.5f + t * size;
            RenderUtil.drawFilledRect(guiGraphics.pose(), centerX - halfWidth, rowY,
                    halfWidth * 2.0f, rowHeight, color);
        }
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static float animate(Map<ModeSetting, Float> animations, ModeSetting setting,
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

    private record Layout(int rowHeight, int chipX, int chipY, int chipWidth, int chipHeight,
                          int popupX, int popupY, int popupWidth, int popupHeight,
                          int popupPadding, int optionHeight, int optionGap) {
    }
}
