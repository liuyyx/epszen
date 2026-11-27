package shit.zen.gui.panel.setting;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.popup.EpsilonColorPickerPopup;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Colour renderer: a rounded 12x12 swatch opens the full Epsilon RGBA picker for
 * {@link ColorSetting}. Other colour adapters use the compact built-in palette.
 *
 * <p>All panel geometry is rounded with {@link Math#round(float)} after scaling;
 * the Epsilon popup keeps its own fixed logical size because its channel rows
 * are laid out in unscaled pixels.</p>
 */
public class ColorSettingRenderer extends ClientBase implements SettingRenderer {
    private static final Color[] PALETTE = {
            new Color(255, 255, 255), new Color(189, 189, 189), new Color(117, 117, 117), new Color(66, 66, 66),
            new Color(0, 0, 0), new Color(244, 67, 54), new Color(233, 30, 99), new Color(156, 39, 176),
            new Color(103, 58, 183), new Color(63, 81, 181), new Color(33, 150, 243), new Color(3, 169, 244),
            new Color(0, 188, 212), new Color(0, 150, 136), new Color(76, 175, 80), new Color(139, 195, 74),
            new Color(205, 220, 57), new Color(255, 235, 59), new Color(255, 193, 7), new Color(255, 152, 0),
            new Color(255, 87, 34), new Color(121, 85, 72), new Color(96, 125, 139), new Color(255, 175, 210)
    };
    private static final int[] ALPHA_LEVELS = {255, 192, 128, 64, 0};
    private static final int PALETTE_COLUMNS = 8;
    private static final int PALETTE_ROWS = PALETTE.length / PALETTE_COLUMNS;

    // 结构色取自 EpsilonGuiTheme；PALETTE 是用户可选色板，不属于主题色。
    private static int swatchBackground() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 255).getRGB(); }
    private static int swatchOutline() { return EpsilonGuiTheme.OUTLINE_SOFT_ARGB; }
    private static int popupBackground() { return EpsilonGuiTheme.SURFACE_CONTAINER_ARGB; }
    private static int popupOutline() { return EpsilonGuiTheme.OUTLINE_SOFT_ARGB; }
    private static int selection() { return EpsilonGuiTheme.PRIMARY_ARGB; }
    private static int textPrimary() { return EpsilonGuiTheme.TEXT_PRIMARY_ARGB; }
    private static int textGlow() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, 60).getRGB(); }

    private static final float ROW_HEIGHT = 24.0f;
    private static final float SWATCH_SIZE = 12.0f;
    private static final float SWATCH_RADIUS = 5.0f;
    private static final float CARD_RADIUS = 9.0f;
    private static final float CELL_RADIUS = 2.0f;
    private static final float TRAILING_INSET = 5.0f;
    private static final float POPUP_GAP = 2.0f;
    private static final int EPSILON_POPUP_WIDTH = 146;
    private static final int EPSILON_POPUP_HEIGHT = 202;

    private final Map<Setting<?>, Boolean> openStates = new HashMap<>();
    private final Map<Setting<?>, Float> openAnimations = new HashMap<>();
    private final Map<Setting<?>, Float> hoverAnimations = new HashMap<>();
    private final Map<Setting<?>, EpsilonColorPickerPopup> epsilonPopups = new HashMap<>();

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        Setting<Color> colorSetting = asColorSetting(setting);
        if (colorSetting == null || colorSetting.getValue() == null) {
            return 0;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        int swatchSize = Math.max(1, dim(SWATCH_SIZE, scale));
        int swatchX = x + width - swatchSize - dim(TRAILING_INSET, scale);
        int swatchY = y + (rowHeight - swatchSize) / 2;

        FontRenderer nameFont = FontPresets.epsilonDefault(Math.max(6.0f, 13.0f * scale));
        float nameY = y + (rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        TextGlow.drawGlowText(setting.getName(), x, nameY, nameFont,
                applyAlpha(textPrimary(), alpha), applyAlpha(textGlow(), alpha), 4.0f * scale);

        boolean hovered = inBounds(mouseX, mouseY, swatchX - 2, swatchY - 2,
                swatchSize + 4, swatchSize + 4);
        float hover = animate(hoverAnimations, setting, hovered ? 1.0f : 0.0f, 0.25f);
        int swatchRadius = Math.max(0, Math.round(SWATCH_RADIUS * scale));
        rounded(guiGraphics, swatchX, swatchY, swatchSize, swatchSize, swatchRadius,
                applyAlpha(swatchBackground(), alpha));
        rounded(guiGraphics, swatchX, swatchY, swatchSize, swatchSize, swatchRadius,
                applyAlpha(colorSetting.getValue().getRGB(), alpha));
        rounded(guiGraphics, swatchX, swatchY, swatchSize, swatchSize, swatchRadius,
                applyAlpha(blendAlpha(swatchOutline(), Math.round(96.0f + 100.0f * hover)), alpha));

        boolean open = openStates.getOrDefault(setting, false);
        if (!open) {
            closeEpsilonPopup(setting);
            openAnimations.put(setting, 0.0f);
            return rowHeight;
        }
        animate(openAnimations, setting, 1.0f, 0.25f);
        int gap = Math.max(0, Math.round(POPUP_GAP * scale));

        if (setting instanceof ColorSetting epsilonSetting) {
            int popupX = Math.max(x, x + width - EPSILON_POPUP_WIDTH);
            int popupY = y + rowHeight + gap;
            EpsilonColorPickerPopup popup = epsilonPopups.get(setting);
            if (popup == null || popup.getX() != popupX || popup.getY() != popupY) {
                popup = new EpsilonColorPickerPopup(popupX, popupY,
                        EPSILON_POPUP_WIDTH, EPSILON_POPUP_HEIGHT, epsilonSetting);
                epsilonPopups.put(setting, popup);
            }
            popup.render(guiGraphics, mouseX, mouseY, 0.0f);
            return rowHeight + gap + EPSILON_POPUP_HEIGHT;
        }

        PickerMetrics metrics = new PickerMetrics(scale);
        int pickerX = Math.max(x, x + width - metrics.width);
        int pickerY = y + rowHeight + gap;
        drawPalette(guiGraphics, colorSetting, pickerX, pickerY, metrics, alpha);
        return rowHeight + gap + metrics.height;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        Setting<Color> colorSetting = asColorSetting(setting);
        if (colorSetting == null || colorSetting.getValue() == null) {
            return false;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        int swatchSize = Math.max(1, dim(SWATCH_SIZE, scale));
        int swatchX = x + width - swatchSize - dim(TRAILING_INSET, scale);
        int swatchY = y + (rowHeight - swatchSize) / 2;
        boolean overSwatch = inBounds(mouseX, mouseY, swatchX - 2, swatchY - 2,
                swatchSize + 4, swatchSize + 4);
        boolean open = openStates.getOrDefault(setting, false);

        if (button == 1 && overSwatch) {
            cycleColor(setting, colorSetting);
            return true;
        }
        if (button != 0) {
            return false;
        }
        if (overSwatch) {
            if (open) {
                closeEpsilonPopup(setting);
                openStates.put(setting, false);
            } else {
                for (Setting<?> key : openStates.keySet()) {
                    if (key != setting) {
                        closeEpsilonPopup(key);
                    }
                }
                openStates.replaceAll((key, value) -> Boolean.FALSE);
                openAnimations.replaceAll((key, value) -> 0.0f);
                openStates.put(setting, true);
            }
            return true;
        }
        if (!open) {
            return false;
        }
        int gap = Math.max(0, Math.round(POPUP_GAP * scale));
        int popupY = y + rowHeight + gap;
        if (setting instanceof ColorSetting) {
            EpsilonColorPickerPopup popup = epsilonPopups.get(setting);
            int popupX = Math.max(x, x + width - EPSILON_POPUP_WIDTH);
            if (popup != null && inBounds(mouseX, mouseY, popupX, popupY,
                    EPSILON_POPUP_WIDTH, EPSILON_POPUP_HEIGHT)) {
                popup.mouseClicked(mouseX, mouseY, button);
                return true;
            }
            closeEpsilonPopup(setting);
            openStates.put(setting, false);
            return true;
        }

        PickerMetrics metrics = new PickerMetrics(scale);
        int pickerX = Math.max(x, x + width - metrics.width);
        int stride = metrics.cell + metrics.gap;
        int gridX = mouseX - (pickerX + metrics.pad);
        int gridY = mouseY - (popupY + metrics.gridY);
        int column = gridX / stride;
        int row = gridY / stride;
        if (gridX >= 0 && gridY >= 0 && column >= 0 && column < PALETTE_COLUMNS
                && row >= 0 && row < PALETTE_ROWS
                && gridX - column * stride <= metrics.cell && gridY - row * stride <= metrics.cell) {
            Color chosen = PALETTE[row * PALETTE_COLUMNS + column];
            Color current = colorSetting.getValue();
            colorSetting.setValue(new Color(chosen.getRed(), chosen.getGreen(), chosen.getBlue(), current.getAlpha()));
            notifyChange(setting, colorSetting.getValue());
            return true;
        }

        int alphaX = mouseX - (pickerX + metrics.pad);
        int alphaY = mouseY - (popupY + metrics.alphaY);
        if (alphaY >= 0 && alphaY <= metrics.cell) {
            int alphaWidth = metrics.alphaSegmentWidth();
            for (int i = 0; i < ALPHA_LEVELS.length; i++) {
                int segmentX = i * (alphaWidth + metrics.gap);
                if (alphaX >= segmentX && alphaX <= segmentX + alphaWidth) {
                    Color current = colorSetting.getValue();
                    colorSetting.setValue(new Color(current.getRed(), current.getGreen(), current.getBlue(),
                            ALPHA_LEVELS[i]));
                    notifyChange(setting, colorSetting.getValue());
                    return true;
                }
            }
        }
        if (inBounds(mouseX, mouseY, pickerX, popupY, metrics.width, metrics.height)) {
            return true;
        }
        openStates.put(setting, false);
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof ColorSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        if (!openStates.getOrDefault(setting, false)) {
            return dim(ROW_HEIGHT, scale);
        }
        int gap = Math.max(0, Math.round(POPUP_GAP * scale));
        int popupHeight = setting instanceof ColorSetting
                ? EPSILON_POPUP_HEIGHT : new PickerMetrics(scale).height;
        return dim(ROW_HEIGHT, scale) + gap + popupHeight;
    }

    @Override
    public void onMouseMove(double mouseX, double mouseY) {
        for (Map.Entry<Setting<?>, EpsilonColorPickerPopup> entry : epsilonPopups.entrySet()) {
            EpsilonColorPickerPopup popup = entry.getValue();
            if (openStates.getOrDefault(entry.getKey(), false)) {
                popup.mouseDragged(mouseX, mouseY, 0, 0.0, 0.0);
            }
        }
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
        for (Map.Entry<Setting<?>, EpsilonColorPickerPopup> entry : epsilonPopups.entrySet()) {
            if (openStates.getOrDefault(entry.getKey(), false)) {
                entry.getValue().mouseReleased(mouseX, mouseY, button);
            }
        }
    }

    private void drawPalette(GuiGraphics guiGraphics, Setting<Color> setting, int pickerX, int pickerY,
                             PickerMetrics metrics, float alpha) {
        int cardRadius = Math.max(0, Math.round(CARD_RADIUS * metrics.scale));
        rounded(guiGraphics, pickerX, pickerY, metrics.width, metrics.height, cardRadius,
                applyAlpha(popupBackground(), alpha));
        rounded(guiGraphics, pickerX, pickerY, metrics.width, metrics.height, cardRadius,
                applyAlpha(popupOutline(), alpha * 0.6f));

        Color current = setting.getValue();
        int cellRadius = Math.max(0, Math.round(CELL_RADIUS * metrics.scale));
        for (int i = 0; i < PALETTE.length; i++) {
            int cellX = pickerX + metrics.pad + (i % PALETTE_COLUMNS) * (metrics.cell + metrics.gap);
            int cellY = pickerY + metrics.gridY + (i / PALETTE_COLUMNS) * (metrics.cell + metrics.gap);
            if (sameRgb(PALETTE[i], current)) {
                rounded(guiGraphics, cellX - 1, cellY - 1, metrics.cell + 2, metrics.cell + 2,
                        cellRadius, applyAlpha(selection(), alpha));
            }
            rounded(guiGraphics, cellX, cellY, metrics.cell, metrics.cell,
                    cellRadius, applyAlpha(PALETTE[i].getRGB(), alpha));
        }

        int alphaWidth = metrics.alphaSegmentWidth();
        for (int i = 0; i < ALPHA_LEVELS.length; i++) {
            int cellX = pickerX + metrics.pad + i * (alphaWidth + metrics.gap);
            int cellY = pickerY + metrics.alphaY;
            if (current.getAlpha() == ALPHA_LEVELS[i]) {
                rounded(guiGraphics, cellX - 1, cellY - 1, alphaWidth + 2, metrics.cell + 2,
                        cellRadius, applyAlpha(selection(), alpha));
            }
            rounded(guiGraphics, cellX, cellY, alphaWidth, metrics.cell, cellRadius,
                    applyAlpha(new Color(current.getRed(), current.getGreen(), current.getBlue(),
                            ALPHA_LEVELS[i]).getRGB(), alpha));
        }

        FontRenderer labelFont = FontPresets.epsilonDefault(Math.max(5.0f, 9.0f * metrics.scale));
        TextGlow.drawGlowText("Alpha " + current.getAlpha(), pickerX + metrics.pad,
                pickerY + metrics.labelY, labelFont, applyAlpha(textPrimary(), alpha),
                applyAlpha(textGlow(), alpha), 4.0f * metrics.scale);
    }

    private void closeEpsilonPopup(Setting<?> setting) {
        EpsilonColorPickerPopup popup = epsilonPopups.remove(setting);
        if (popup != null) {
            popup.close();
        }
    }

    private static float animate(Map<Setting<?>, Float> animations, Setting<?> setting,
                                 float target, float speed) {
        float current = animations.getOrDefault(setting, target);
        current = Math.abs(target - current) > 0.01f
                ? LerpUtil.smoothLerp(current, target, speed) : target;
        current = Math.max(0.0f, Math.min(1.0f, current));
        animations.put(setting, current);
        return current;
    }

    private static void cycleColor(Setting<?> setting, Setting<Color> colorSetting) {
        Color current = colorSetting.getValue();
        int index = -1;
        for (int i = 0; i < PALETTE.length; i++) {
            if (sameRgb(PALETTE[i], current)) {
                index = i;
                break;
            }
        }
        Color next = PALETTE[(index + 1 + PALETTE.length) % PALETTE.length];
        colorSetting.setValue(new Color(next.getRed(), next.getGreen(), next.getBlue(), current.getAlpha()));
        notifyChange(setting, colorSetting.getValue());
    }

    private static void notifyChange(Setting<?> setting, Color color) {
        if (PanelClickGui.panelClickGui != null) {
            PanelClickGui.panelClickGui.addToast(
                    setting.getName() + " set to #" + String.format("%08X", color.getRGB()));
        }
    }

    @SuppressWarnings("unchecked")
    private static Setting<Color> asColorSetting(Setting<?> setting) {
        if (setting == null || !(setting.getValue() instanceof Color)) {
            return null;
        }
        return (Setting<Color>) setting;
    }

    private static boolean sameRgb(Color first, Color second) {
        return (first.getRGB() & 0x00FFFFFF) == (second.getRGB() & 0x00FFFFFF);
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static int blendAlpha(int color, int alpha) {
        return Math.max(0, Math.min(255, alpha)) << 24 | color & 0xFFFFFF;
    }

    private static int applyAlpha(int color, float alpha) {
        int original = color >>> 24 & 0xFF;
        int combined = Math.round(original * Math.max(0.0f, Math.min(1.0f, alpha)));
        return combined << 24 | color & 0xFFFFFF;
    }

    private static int dim(float value, float scale) {
        return Math.max(0, Math.round(value * Math.max(0.0f, scale)));
    }

    private static void rounded(GuiGraphics guiGraphics, float x, float y, float width,
                                float height, float radius, int color) {
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float safeRadius = Math.max(0.0f, Math.min(radius, Math.min(safeWidth, safeHeight) * 0.5f));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, safeWidth, safeHeight, safeRadius, color);
    }

    private static final class PickerMetrics {
        private final float scale;
        private final int pad;
        private final int cell;
        private final int gap;
        private final int gridW;
        private final int width;
        private final int gridY;
        private final int alphaY;
        private final int labelY;
        private final int height;

        private PickerMetrics(float scale) {
            this.scale = Math.max(0.1f, scale);
            this.pad = Math.max(0, Math.round(4.0f * this.scale));
            this.cell = Math.max(1, Math.round(14.0f * this.scale));
            this.gap = Math.max(0, Math.round(2.0f * this.scale));
            this.gridW = PALETTE_COLUMNS * this.cell + (PALETTE_COLUMNS - 1) * this.gap;
            this.width = this.gridW + this.pad * 2;
            this.gridY = this.pad;
            this.alphaY = this.gridY + PALETTE_ROWS * (this.cell + this.gap) + Math.round(2.0f * this.scale);
            this.labelY = this.alphaY + this.cell + Math.round(2.0f * this.scale);
            this.height = this.labelY + Math.round(10.0f * this.scale) + this.pad;
        }

        private int alphaSegmentWidth() {
            return Math.max(1, (this.gridW - (ALPHA_LEVELS.length - 1) * this.gap) / ALPHA_LEVELS.length);
        }
    }
}
