package shit.zen.gui.panel.setting;

import java.awt.Color;

import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.KeybindSetting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Key-cap renderer for {@link KeybindSetting}: 56×18 rounded chip, focus halo
 * and {@code "..."} listening state from Epsilon 26.2 KeybindSettingRow.
 * Mouse buttons are stored with {@link KeybindSetting#encodeMouseButton(int)}
 * (negative values); keyboard codes are stored as GLFW key codes.
 */
public final class KeybindSettingRenderer extends ClientBase implements SettingRenderer {
    private static final float ROW_HEIGHT = 24.0f;
    private static final float CHIP_WIDTH = 56.0f;
    private static final float CHIP_HEIGHT = 18.0f;
    private static final float CHIP_RADIUS = 8.0f;
    private static final float HALO_INSET = 1.5f;
    private static final float LABEL_SCALE = 0.68f;
    private static final float KEY_SCALE = 0.52f;

    private KeybindSetting listening;
    private float focus;
    private float hover;

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof KeybindSetting keySetting)) {
            return 0;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        FontRenderer nameFont = font(LABEL_SCALE, scale);
        float nameY = y + (rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        GlHelper.drawText(keySetting.getName(), x, nameY, nameFont,
                withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha));

        int chipWidth = Math.max(1, Math.min(dim(CHIP_WIDTH, scale), Math.max(1, width / 2)));
        int chipHeight = Math.max(1, dim(CHIP_HEIGHT, scale));
        int chipX = x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale) - chipWidth);
        int chipY = y + (rowHeight - chipHeight) / 2;
        int radius = Math.max(0, Math.min(dim(CHIP_RADIUS, scale), Math.min(chipWidth, chipHeight) / 2));
        boolean active = listening == keySetting;
        boolean overChip = inBounds(mouseX, mouseY, chipX, chipY, chipWidth, chipHeight);
        this.focus = animate(this.focus, active ? 1.0f : 0.0f);
        this.hover = animate(this.hover, overChip || active ? 1.0f : 0.0f);

        if (this.focus > 0.01f) {
            float inset = Math.max(0.0f, HALO_INSET * this.focus * Math.max(0.0f, scale));
            float haloWidth = chipWidth + inset * 2.0f;
            float haloHeight = chipHeight + inset * 2.0f;
            float haloRadius = Math.max(0.0f, Math.min(radius + inset,
                    Math.min(haloWidth, haloHeight) * 0.5f));
            rounded(guiGraphics, chipX - inset, chipY - inset, haloWidth, haloHeight, haloRadius,
                    withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * this.focus * (28.0f / 255.0f)));
        }

        Color background = blend(EpsilonGuiTheme.SECONDARY_CONTAINER,
                EpsilonGuiTheme.PRIMARY_CONTAINER, this.focus);
        rounded(guiGraphics, chipX, chipY, chipWidth, chipHeight, radius,
                argb(background, alpha));
        if (this.hover > 0.01f) {
            Color foreground = blend(EpsilonGuiTheme.ON_SECONDARY_CONTAINER,
                    EpsilonGuiTheme.ON_PRIMARY_CONTAINER, this.focus);
            int hoverAlpha = active ? 18 : 12;
            rounded(guiGraphics, chipX, chipY, chipWidth, chipHeight, radius,
                    argb(EpsilonGuiTheme.withAlpha(foreground,
                            Math.round(hoverAlpha * this.hover)), alpha));
        }

        String label = active ? "..." : keySetting.format();
        FontRenderer keyFont = font(KEY_SCALE, scale);
        float labelWidth = Math.max(0.0f, GlHelper.getStringWidth(label, keyFont));
        float labelX = chipX + Math.max(0.0f, (chipWidth - labelWidth) * 0.5f);
        float labelY = chipY + Math.max(0.0f, (chipHeight - keyFont.getMetrics().capHeight()) * 0.5f);
        Color foreground = blend(EpsilonGuiTheme.ON_SECONDARY_CONTAINER,
                EpsilonGuiTheme.ON_PRIMARY_CONTAINER, this.focus);
        GlHelper.drawText(label, labelX, labelY, keyFont, argb(foreground, alpha));
        return rowHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof KeybindSetting keySetting)) {
            return false;
        }
        int chipWidth = Math.max(1, Math.min(dim(CHIP_WIDTH, scale), Math.max(1, width / 2)));
        int chipHeight = Math.max(1, dim(CHIP_HEIGHT, scale));
        int chipX = x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale) - chipWidth);
        int chipY = y + (dim(ROW_HEIGHT, scale) - chipHeight) / 2;
        if (!inBounds(mouseX, mouseY, chipX, chipY, chipWidth, chipHeight)) {
            if (listening != null) {
                stopListening();
            }
            return false;
        }
        if (listening == keySetting && button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            bind(keySetting, KeybindSetting.encodeMouseButton(button));
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (listening == keySetting) {
            stopListening();
        } else {
            listening = keySetting;
        }
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof KeybindSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        return dim(ROW_HEIGHT, scale);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        KeybindSetting setting = listening;
        if (setting == null) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            stopListening();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            bind(setting, KeybindSetting.NONE);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UNKNOWN || keyCode < 0) {
            return false;
        }
        bind(setting, keyCode);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return false;
    }

    @Override
    public void onFocusLost() {
        stopListening();
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
    }

    private void bind(KeybindSetting setting, int keyCode) {
        setting.setValue(keyCode);
        stopListening();
        if (PanelClickGui.panelClickGui != null) {
            PanelClickGui.panelClickGui.addToast(
                    setting.getName() + " bound to " + setting.format().toUpperCase(java.util.Locale.US));
        }
    }

    private void stopListening() {
        listening = null;
    }

    private static float animate(float current, float target) {
        float next = LerpUtil.smoothLerp(current, target, 0.16f);
        return Math.abs(target - next) < 0.01f ? target : Math.max(0.0f, Math.min(1.0f, next));
    }

    private static FontRenderer font(float baseScale, float uiScale) {
        return FontPresets.epsilonDefault(Math.max(1.0f,
                GuiTextMetrics.BASE_FONT_SIZE * baseScale * Math.max(0.0f, uiScale)));
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static int dim(float value, float scale) {
        return Math.max(0, Math.round(value * Math.max(0.0f, scale)));
    }

    private static Color blend(Color from, Color to, float amount) {
        float t = Math.max(0.0f, Math.min(1.0f, amount));
        return new Color(
                Math.round(from.getRed() + (to.getRed() - from.getRed()) * t),
                Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t),
                Math.round(from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t));
    }

    private static int argb(Color color, float alpha) {
        float progress = Math.max(0.0f, Math.min(1.0f, alpha));
        return EpsilonGuiTheme.withAlpha(color, (int) (color.getAlpha() * progress)).getRGB();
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
}
