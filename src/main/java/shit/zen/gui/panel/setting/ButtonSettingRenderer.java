package shit.zen.gui.panel.setting;

import java.awt.Color;

import net.minecraft.client.gui.GuiGraphics;

import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.ButtonSetting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/** Action row for {@link ButtonSetting}: clicking anywhere runs the injected Runnable. */
public final class ButtonSettingRenderer extends ClientBase implements SettingRenderer {
    private static final float ROW_HEIGHT = 24.0f;
    private static final float BUTTON_WIDTH = 52.0f;
    private static final float LABEL_SCALE = 0.68f;
    private static final float ACTION_SCALE = 0.56f;

    private float hover;

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof ButtonSetting buttonSetting)) {
            return 0;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        boolean overRow = inBounds(mouseX, mouseY, x, y, width, rowHeight);
        this.hover = animate(this.hover, overRow ? 1.0f : 0.0f);

        Color rowSurface = blend(EpsilonGuiTheme.SURFACE_CONTAINER_LOW,
                EpsilonGuiTheme.SURFACE_CONTAINER, this.hover);
        rounded(guiGraphics, x, y, width, rowHeight,
                Math.min(dim(EpsilonGuiTheme.CARD_RADIUS, scale), rowHeight / 2.0f),
                argb(rowSurface, alpha));

        FontRenderer nameFont = font(LABEL_SCALE, scale);
        float nameY = y + (rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        float nameInset = dim(EpsilonGuiTheme.ROW_CONTENT_INSET, scale);
        float nameSpace = Math.max(0.0f, width - buttonWidth(width, scale) - nameInset * 2);
        GlHelper.drawText(GuiTextMetrics.trimToWidth(buttonSetting.getName(), nameSpace, nameFont),
                x + nameInset, nameY, nameFont, withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha));

        int buttonWidth = buttonWidth(width, scale);
        int buttonHeight = Math.max(1, dim(EpsilonGuiTheme.BUTTON_HEIGHT, scale));
        int buttonX = x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale) - buttonWidth);
        int buttonY = y + (rowHeight - buttonHeight) / 2;
        int radius = Math.max(0, Math.min(dim(EpsilonGuiTheme.BUTTON_RADIUS, scale),
                Math.min(buttonWidth, buttonHeight) / 2));
        Color fill = blend(EpsilonGuiTheme.SECONDARY_CONTAINER,
                EpsilonGuiTheme.PRIMARY_CONTAINER, this.hover);
        rounded(guiGraphics, buttonX, buttonY, buttonWidth, buttonHeight, radius, argb(fill, alpha));

        FontRenderer actionFont = font(ACTION_SCALE, scale);
        String label = "Run";
        float labelWidth = Math.max(0.0f, GlHelper.getStringWidth(label, actionFont));
        float labelX = buttonX + Math.max(0.0f, (buttonWidth - labelWidth) * 0.5f);
        float labelY = buttonY + Math.max(0.0f, (buttonHeight - actionFont.getMetrics().capHeight()) * 0.5f);
        Color text = blend(EpsilonGuiTheme.ON_SECONDARY_CONTAINER,
                EpsilonGuiTheme.ON_PRIMARY_CONTAINER, this.hover);
        GlHelper.drawText(label, labelX, labelY, actionFont, argb(text, alpha));
        return rowHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof ButtonSetting buttonSetting)
                || button != org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (!inBounds(mouseX, mouseY, x, y, width, Math.max(1, dim(ROW_HEIGHT, scale)))) {
            return false;
        }
        buttonSetting.click();
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof ButtonSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        return dim(ROW_HEIGHT, scale);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return false;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return false;
    }

    @Override
    public void onFocusLost() {
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
    }

    private static float animate(float current, float target) {
        float next = LerpUtil.smoothLerp(current, target, 0.18f);
        return Math.abs(target - next) < 0.01f ? target : Math.max(0.0f, Math.min(1.0f, next));
    }

    private static int buttonWidth(int width, float scale) {
        return Math.max(1, Math.min(dim(BUTTON_WIDTH, scale), Math.max(1, width / 2)));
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
