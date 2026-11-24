package shit.zen.gui.panel.setting;

import java.awt.Color;
import java.util.ArrayList;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.gui.popup.EpsilonStringListPopup;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.StringListSetting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Count chip for {@link StringListSetting} that opens the ported
 * {@link EpsilonStringListPopup}. The popup owns add/remove/reorder/search; the
 * edited list is written back with {@link StringListSetting#setValue(List)} when
 * the popup closes, after which the setting's own normalisation deduplicates it.
 */
public final class StringListSettingRenderer extends ClientBase implements SettingRenderer {
    private static final float ROW_HEIGHT = 24.0f;
    private static final float CHIP_HEIGHT = EpsilonGuiTheme.COMPACT_CHIP_HEIGHT;
    private static final float CHIP_PADDING = 7.0f;
    private static final float CHIP_GAP = 5.0f;
    private static final float LABEL_SCALE = 0.68f;
    private static final float CHIP_SCALE = 0.58f;

    private static final EpsilonStringListPopup POPUP = new EpsilonStringListPopup();

    private StringListSetting active;
    private float hover;

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof StringListSetting listSetting)) {
            return 0;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        FontRenderer nameFont = font(LABEL_SCALE, scale);
        float nameY = y + (rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        GlHelper.drawText(listSetting.getName(), x, nameY, nameFont,
                withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha));

        FontRenderer chipFont = font(CHIP_SCALE, scale);
        String summary = listSetting.size() + " entries";
        int chipWidth = chipWidth(summary, chipFont, width, scale);
        int chipHeight = Math.max(1, dim(CHIP_HEIGHT, scale));
        int chipX = x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale) - chipWidth);
        int chipY = y + (rowHeight - chipHeight) / 2;
        boolean overChip = inBounds(mouseX, mouseY, chipX, chipY, chipWidth, chipHeight);
        this.hover = animate(this.hover, overChip || POPUP.isOpen() && active == listSetting
                ? 1.0f : 0.0f);
        float radius = Math.max(0.0f, Math.min(dim(EpsilonGuiTheme.CHIP_RADIUS, scale),
                chipHeight * 0.5f));
        Color fill = blend(EpsilonGuiTheme.SECONDARY_CONTAINER,
                EpsilonGuiTheme.PRIMARY_CONTAINER, this.hover);
        rounded(guiGraphics, chipX, chipY, chipWidth, chipHeight, radius, argb(fill, alpha));

        float textY = chipY + Math.max(0.0f, (chipHeight - chipFont.getMetrics().capHeight()) * 0.5f);
        float inset = dim(CHIP_PADDING, scale);
        String shown = GuiTextMetrics.trimToWidth(summary,
                Math.max(0.0f, chipWidth - inset * 2 - dim(10.0f, scale)), chipFont);
        float shownWidth = Math.max(0.0f, GlHelper.getStringWidth(shown, chipFont));
        float textX = chipX + Math.max(0.0f, (chipWidth - shownWidth - dim(CHIP_GAP, scale)) * 0.5f);
        GlHelper.drawText(shown, textX, textY, chipFont,
                argb(EpsilonGuiTheme.ON_SECONDARY_CONTAINER, alpha));
        GlHelper.drawText("+", textX + shownWidth + dim(CHIP_GAP, scale), textY, chipFont,
                withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha));

        if (active == listSetting) {
            drawPopup(guiGraphics, mouseX, mouseY);
        }
        return rowHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (POPUP.isOpen()) {
            return POPUP.mouseClicked(mouseX, mouseY, button);
        }
        if (!(setting instanceof StringListSetting listSetting)
                || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        int chipWidth = chipWidth(listSetting.size() + " entries",
                font(CHIP_SCALE, scale), width, scale);
        int chipX = x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale) - chipWidth);
        int chipHeight = Math.max(1, dim(CHIP_HEIGHT, scale));
        int chipY = y + (dim(ROW_HEIGHT, scale) - chipHeight) / 2;
        if (!inBounds(mouseX, mouseY, chipX, chipY, chipWidth, chipHeight)) {
            return false;
        }
        open(listSetting);
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof StringListSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        return dim(ROW_HEIGHT, scale);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return POPUP.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return POPUP.charTyped(c, modifiers);
    }

    @Override
    public void onFocusLost() {
        if (POPUP.isOpen()) {
            POPUP.close();
        }
    }

    @Override
    public void onMouseMove(double mouseX, double mouseY) {
        if (POPUP.isOpen()) {
            POPUP.mouseDragged(mouseX, mouseY, GLFW.GLFW_MOUSE_BUTTON_LEFT, 0.0, 0.0);
        }
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
        POPUP.mouseReleased(mouseX, mouseY, button);
    }

    private void open(StringListSetting setting) {
        active = setting;
        POPUP.setTitle(setting.getName());
        POPUP.setOptions(setting.getValue());
        POPUP.setMultiSelect(true);
        POPUP.setSelectedValues(setting.getValue());
        POPUP.setCloseListener(() -> {
            StringListSetting target = active;
            active = null;
            if (target != null) {
                target.setValue(new ArrayList<>(POPUP.getOptions()));
            }
        });
        POPUP.open();
    }

    private static void drawPopup(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (!POPUP.isOpen()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        float screenWidth = Math.max(0.0f, client.getWindow().getGuiScaledWidth());
        float screenHeight = Math.max(0.0f, client.getWindow().getGuiScaledHeight());
        float width = Math.min(EpsilonStringListPopup.DEFAULT_WIDTH, screenWidth);
        float height = Math.min(EpsilonStringListPopup.DEFAULT_HEIGHT, screenHeight);
        POPUP.render(guiGraphics, Math.max(0.0f, (screenWidth - width) * 0.5f),
                Math.max(0.0f, (screenHeight - height) * 0.5f), width, height,
                mouseX, mouseY, 1.0f);
    }

    private static int chipWidth(String summary, FontRenderer font, int width, float scale) {
        float textWidth = Math.max(0.0f, GlHelper.getStringWidth(summary, font));
        int natural = dim(textWidth + CHIP_PADDING * 2.0f + 10.0f + CHIP_GAP, scale);
        return Math.max(1, Math.min(natural, Math.max(1, width / 2)));
    }

    private static float animate(float current, float target) {
        float next = LerpUtil.smoothLerp(current, target, 0.18f);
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
