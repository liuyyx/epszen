package shit.zen.gui.panel.setting;

import java.util.Locale;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Slider renderer for {@link NumberSetting}: a three-pixel track with a PRIMARY
 * fill and round knob, a compact value input box, and min/max captions.
 *
 * <p>The fill uses the source widget's clamped {@code (value - min) / (max - min)}
 * ratio. Left-drag changes the value in step increments; clicking the input box
 * (or right-clicking the track) opens the numeric editor routed through
 * {@link PanelClickGui}'s key and char forwarding.</p>
 */
public class NumberSettingRenderer extends ClientBase implements SettingRenderer {
    // 结构色统一从 EpsilonGuiTheme 实时读取，保留源调色板数值。
    private static int track() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 255).getRGB(); }
    private static int fill() { return EpsilonGuiTheme.PRIMARY_ARGB; }
    private static int textPrimary() { return EpsilonGuiTheme.TEXT_PRIMARY_ARGB; }
    private static int textMuted() { return EpsilonGuiTheme.TEXT_MUTED_ARGB; }
    private static int textGlow() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, 60).getRGB(); }
    private static int surfaceHigh() { return EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB; }
    private static int outlineSoft() { return EpsilonGuiTheme.OUTLINE_SOFT_ARGB; }

    private static final float ROW_HEIGHT = 31.0f;
    private static final float TRACK_TOP = 16.0f;
    private static final float TRACK_HEIGHT = 3.0f;
    private static final float TRACK_RADIUS = 1.5f;
    private static final float KNOB_RADIUS = 3.5f;
    private static final float INPUT_WIDTH = 46.0f;
    private static final float INPUT_HEIGHT = 14.0f;
    private static final float INPUT_TOP = 2.0f;

    private static NumberSetting editingNumberSetting;
    private static String editingText = "";

    private boolean dragging;
    private NumberSetting dragSetting;
    private int lastTrackX;
    private int lastTrackY;
    private int lastTrackWidth;
    private float lastScale = 1.0f;

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof NumberSetting numberSetting) || numberSetting.getValue() == null) {
            return 0;
        }
        Layout layout = layout(x, y, width, scale);
        lastTrackX = layout.trackX;
        lastTrackY = layout.trackY;
        lastTrackWidth = layout.trackWidth;
        lastScale = scale;

        if (dragging && dragSetting == numberSetting) {
            updateFromMouse(numberSetting, mouseX, layout);
        }

        FontRenderer nameFont = FontPresets.epsilonDefault(Math.max(6.0f, 13.0f * scale));
        float nameY = y + dim(8.0f, scale) - nameFont.getMetrics().capHeight() * 0.5f;
        float nameSpace = Math.max(0.0f, layout.inputX - x - dim(4.0f, scale));
        TextGlow.drawGlowText(fitText(numberSetting.getName(), nameFont, nameSpace),
                x, nameY, nameFont, withAlpha(textPrimary(), alpha),
                withAlpha(textGlow(), alpha), 4.0f * scale);

        boolean editing = numberSetting == editingNumberSetting;
        if (!editing) {
            float progress = progress(numberSetting);
            rounded(guiGraphics, layout.trackX, layout.trackY, layout.trackWidth, layout.trackHeight,
                    dim(TRACK_RADIUS, scale), withAlpha(track(), alpha));
            float filledWidth = layout.trackWidth * progress;
            if (filledWidth > 0.5f) {
                rounded(guiGraphics, layout.trackX, layout.trackY, filledWidth, layout.trackHeight,
                        dim(TRACK_RADIUS, scale), withAlpha(fill(), alpha));
            }
            int knobRadius = Math.max(1, dim(KNOB_RADIUS, scale));
            float knobX = layout.trackX + layout.trackWidth * progress;
            float knobY = layout.trackY + layout.trackHeight * 0.5f;
            rounded(guiGraphics, knobX - knobRadius, knobY - knobRadius,
                    knobRadius * 2L, knobRadius * 2L, knobRadius, withAlpha(fill(), alpha));
            drawCaptions(guiGraphics, numberSetting, layout, alpha, scale);
        }
        drawInput(guiGraphics, numberSetting, layout, editing, alpha, scale);
        return layout.rowHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof NumberSetting numberSetting) || numberSetting.getValue() == null) {
            return false;
        }
        Layout layout = layout(x, y, width, scale);
        boolean overInput = inBounds(mouseX, mouseY, layout.inputX, layout.inputY,
                layout.inputWidth, layout.inputHeight);
        if (button == 1) {
            if (overInput || inBounds(mouseX, mouseY, layout.trackX, layout.trackY - dim(6.0f, scale),
                    layout.trackWidth, layout.trackHeight + dim(12.0f, scale))) {
                startEditing(numberSetting);
                return true;
            }
            return false;
        }
        if (button != 0) {
            return false;
        }
        if (editingNumberSetting == numberSetting) {
            commitEdit();
            return true;
        }
        if (overInput) {
            startEditing(numberSetting);
            return true;
        }
        if (!inBounds(mouseX, mouseY, layout.trackX, layout.trackY - dim(6.0f, scale),
                layout.trackWidth, layout.trackHeight + dim(12.0f, scale))) {
            return false;
        }
        dragging = true;
        dragSetting = numberSetting;
        updateFromMouse(numberSetting, mouseX, layout);
        return true;
    }

    @Override
    public void onMouseMove(double mouseX, double mouseY) {
        if (!dragging || dragSetting == null) {
            return;
        }
        Layout layout = new Layout(dim(ROW_HEIGHT, lastScale), lastTrackX, lastTrackY,
                lastTrackWidth, Math.max(1, dim(TRACK_HEIGHT, lastScale)), 0, 0, 0, 0);
        updateFromMouse(dragSetting, (int) Math.round(mouseX), layout);
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
        if (!dragging) {
            return;
        }
        dragging = false;
        if (dragSetting != null && PanelClickGui.panelClickGui != null) {
            PanelClickGui.panelClickGui.addToast(
                    dragSetting.getName() + " set to " + formatValue(dragSetting.getValue()));
        }
        dragSetting = null;
    }

    /** Clears a half-finished edit when the GUI is closed or the click misses. */
    public static void clearEditing() {
        editingNumberSetting = null;
        editingText = "";
    }

    public static boolean onKeyPress(int keyCode, int scanCode, int modifiers) {
        if (editingNumberSetting == null) {
            return false;
        }
        if (keyCode == 257 || keyCode == 335) {
            commitEdit();
            return true;
        }
        if (keyCode == 256) {
            clearEditing();
            return true;
        }
        if (keyCode == 259 && !editingText.isEmpty()) {
            editingText = editingText.substring(0, editingText.length() - 1);
            return true;
        }
        return false;
    }

    public static boolean onCharTyped(char c) {
        if (editingNumberSetting == null) {
            return false;
        }
        if (Character.isDigit(c) || c == '-' && editingText.isEmpty()
                || c == '.' && !editingText.contains(".")) {
            editingText += c;
            return true;
        }
        return false;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof NumberSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        return dim(ROW_HEIGHT, scale);
    }

    private static void startEditing(NumberSetting setting) {
        editingNumberSetting = setting;
        editingText = formatValue(setting.getValue());
    }

    private static void commitEdit() {
        NumberSetting setting = editingNumberSetting;
        String text = editingText;
        clearEditing();
        if (setting == null || text.isEmpty() || "-".equals(text) || ".".equals(text)) {
            return;
        }
        try {
            double min = setting.getMin().doubleValue();
            double max = setting.getMax().doubleValue();
            double parsed = Math.max(min, Math.min(max, Double.parseDouble(text)));
            applyValue(setting, parsed);
            if (PanelClickGui.panelClickGui != null) {
                PanelClickGui.panelClickGui.addToast(
                        setting.getName() + " set to " + formatValue(setting.getValue()));
            }
        } catch (NumberFormatException ignored) {
            if (PanelClickGui.panelClickGui != null) {
                PanelClickGui.panelClickGui.addToast("Invalid input, edit cancelled");
            }
        }
    }

    private static float progress(NumberSetting setting) {
        double min = setting.getMin().doubleValue();
        double max = setting.getMax().doubleValue();
        double value = setting.getValue().doubleValue();
        double range = max - min;
        if (range <= 0.0 || !Double.isFinite(range) || !Double.isFinite(value)) {
            return 0.0f;
        }
        return (float) Math.max(0.0, Math.min(1.0, (value - min) / range));
    }

    private static void updateFromMouse(NumberSetting setting, int mouseX, Layout layout) {
        if (layout.trackWidth <= 0) {
            return;
        }
        double min = setting.getMin().doubleValue();
        double max = setting.getMax().doubleValue();
        double range = max - min;
        if (range <= 0.0 || !Double.isFinite(range)) {
            return;
        }
        double ratio = Math.max(0.0,
                Math.min(1.0, (mouseX - layout.trackX) / (double) layout.trackWidth));
        double step = Math.abs(setting.getStep().doubleValue());
        double value = step > 0.0 && Double.isFinite(step)
                ? min + Math.round(ratio * range / step) * step
                : min + ratio * range;
        value = Math.round(value * 1.0E6) / 1.0E6;
        applyValue(setting, Math.max(min, Math.min(max, value)));
    }

    /** Keeps the setting's numeric type unchanged, rounding integral types. */
    private static void applyValue(NumberSetting setting, double value) {
        Number current = setting.getValue();
        if (current instanceof Integer || current instanceof Short || current instanceof Byte) {
            setting.setValue((int) Math.round(value));
        } else if (current instanceof Long) {
            setting.setValue(Math.round(value));
        } else if (current instanceof Float) {
            setting.setValue((float) value);
        } else {
            setting.setValue(value);
        }
    }

    private static String formatValue(Number value) {
        if (value instanceof Integer || value instanceof Long || value instanceof Short
                || value instanceof Byte) {
            return Long.toString(value.longValue());
        }
        double number = Double.isFinite(value.doubleValue()) ? value.doubleValue() : 0.0;
        return String.format(Locale.US, "%.2f", number);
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

    private static void drawCaptions(GuiGraphics guiGraphics, NumberSetting setting, Layout layout,
                                     float alpha, float scale) {
        FontRenderer font = FontPresets.epsilonDefault(Math.max(5.0f, 9.0f * scale));
        float labelY = layout.trackY + layout.trackHeight + dim(3.0f, scale);
        GlHelper.drawText(formatValue(setting.getMin()), layout.trackX, labelY, font,
                withAlpha(textMuted(), alpha));
        String max = formatValue(setting.getMax());
        float maxX = layout.trackX + layout.trackWidth - GlHelper.getStringWidth(max, font);
        GlHelper.drawText(max, Math.max(layout.trackX, maxX), labelY, font,
                withAlpha(textMuted(), alpha));
    }

    private static void drawInput(GuiGraphics guiGraphics, NumberSetting setting, Layout layout,
                                  boolean editing, float alpha, float scale) {
        int radius = Math.max(1, dim(4.0f, scale));
        rounded(guiGraphics, layout.inputX, layout.inputY, layout.inputWidth, layout.inputHeight,
                radius, withAlpha(editing ? fill() : outlineSoft(), alpha));
        int inset = Math.max(1, Math.round(scale));
        rounded(guiGraphics, layout.inputX + inset, layout.inputY + inset,
                layout.inputWidth - inset * 2L, layout.inputHeight - inset * 2L,
                Math.max(0, radius - inset), withAlpha(editing ? surfaceHigh() : track(), alpha));

        FontRenderer font = FontPresets.epsilonDefault(Math.max(5.0f, 11.0f * scale));
        String text = editing ? editingText : formatValue(setting.getValue());
        String shown = fitText(text, font, layout.inputWidth - dim(8.0f, scale));
        float textY = layout.inputY + (layout.inputHeight - font.getMetrics().capHeight()) * 0.5f;
        float textX = layout.inputX + dim(4.0f, scale);
        GlHelper.drawText(shown, textX, textY, font, withAlpha(editing ? fill() : textPrimary(), alpha));
        if (editing) {
            float caretX = textX + GlHelper.getStringWidth(shown, font) + 1.0f;
            float cycle = (System.currentTimeMillis() % 1000L) / 1000.0f;
            float pulse = (float) (Math.sin(cycle * Math.PI * 2.0) * 0.5 + 0.5);
            RenderUtil.drawFilledRect(guiGraphics.pose(), Math.min(caretX,
                            layout.inputX + layout.inputWidth - dim(3.0f, scale)),
                    textY, Math.max(1.0f, scale), font.getMetrics().capHeight(),
                    withAlpha(fill(), alpha * pulse));
        }
    }


    private static Layout layout(int x, int y, int width, float scale) {
        int rowHeight = dim(ROW_HEIGHT, scale);
        int padding = dim(6.0f, scale);
        int trackX = x + padding;
        int trackWidth = Math.max(1, width - padding * 2);
        int trackY = y + dim(TRACK_TOP, scale);
        int inputWidth = Math.max(1, Math.min(dim(INPUT_WIDTH, scale), width / 2));
        int inputX = x + width - padding - inputWidth;
        int inputY = y + dim(INPUT_TOP, scale);
        int inputHeight = Math.max(1, dim(INPUT_HEIGHT, scale));
        return new Layout(rowHeight, trackX, trackY, trackWidth,
                Math.max(1, dim(TRACK_HEIGHT, scale)), inputX, inputY, inputWidth, inputHeight);
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static int dim(float value, float scale) {
        return Math.max(0, Math.round(value * Math.max(0.0f, scale)));
    }

    private static int withAlpha(int color, float alpha) {
        int original = (color >>> 24) & 0xFF;
        int combined = Math.round(original * Math.max(0.0f, Math.min(1.0f, alpha)));
        return (combined << 24) | (color & 0xFFFFFF);
    }

    private static void rounded(GuiGraphics guiGraphics, float x, float y, float width,
                                float height, float radius, int color) {
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float safeRadius = Math.max(0.0f, Math.min(radius, Math.min(safeWidth, safeHeight) * 0.5f));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, safeWidth, safeHeight, safeRadius, color);
    }

    private record Layout(int rowHeight, int trackX, int trackY, int trackWidth, int trackHeight,
                          int inputX, int inputY, int inputWidth, int inputHeight) {
    }
}
