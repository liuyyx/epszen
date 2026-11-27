package shit.zen.gui.panel.setting;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * MD3 switch for {@link BooleanSetting}: 26x16 track, an 8px-to-12px stretching
 * handle, an outline in the off state and PRIMARY when enabled.
 *
 * <p>All geometry is rounded to whole pixels after scaling so the thin outline
 * and the 20px state layer stay crisp at every panel scale.</p>
 */
public class BooleanSettingRenderer extends ClientBase implements SettingRenderer {
    // 每次绘制读取主题，applyPreset 后颜色即时同步；数值与源 MD3 调色板一致。
    private static int trackOff() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 255).getRGB(); }
    private static int trackOn() { return EpsilonGuiTheme.PRIMARY_ARGB; }
    private static int outline() { return EpsilonGuiTheme.OUTLINE_ARGB; }
    private static int outlineHover() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, 168).getRGB(); }
    private static int knobOff() { return EpsilonGuiTheme.TEXT_MUTED_ARGB; }
    private static int knobOn() { return EpsilonGuiTheme.ON_PRIMARY_ARGB; }
    private static int textPrimary() { return EpsilonGuiTheme.TEXT_PRIMARY_ARGB; }
    private static int textGlow() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, 60).getRGB(); }

    private static final float ROW_HEIGHT = 24.0f;
    private static final float SWITCH_WIDTH = 26.0f;
    private static final float SWITCH_HEIGHT = 16.0f;
    private static final float HANDLE_OFF = 8.0f;
    private static final float HANDLE_ON = 12.0f;
    private static final float INSET_OFF = 4.0f;
    private static final float INSET_ON = 2.0f;
    private static final float STATE_LAYER = 20.0f;
    private static final float TRAILING_INSET = 5.0f;

    private final Map<BooleanSetting, Float> toggleAnimations = new HashMap<>();
    private final Map<BooleanSetting, Float> hoverAnimations = new HashMap<>();

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof BooleanSetting booleanSetting)) {
            return 0;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        int switchWidth = Math.max(2, dim(SWITCH_WIDTH, scale));
        int switchHeight = Math.max(2, dim(SWITCH_HEIGHT, scale));
        int switchX = x + width - switchWidth - dim(TRAILING_INSET, scale);
        int switchY = y + (rowHeight - switchHeight) / 2;

        float toggleTarget = Boolean.TRUE.equals(booleanSetting.getValue()) ? 1.0f : 0.0f;
        float toggle = animate(toggleAnimations, booleanSetting, toggleTarget, 0.2f);
        float hoverTarget = inBounds(mouseX, mouseY, switchX - 2, switchY - 2,
                switchWidth + 4, switchHeight + 4) ? 1.0f : 0.0f;
        float hover = animate(hoverAnimations, booleanSetting, hoverTarget, 0.25f);

        FontRenderer nameFont = FontPresets.epsilonDefault(Math.max(6.0f, 13.0f * scale));
        float nameY = y + (rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        TextGlow.drawGlowText(booleanSetting.getName(), x, nameY, nameFont,
                withAlpha(textPrimary(), alpha), withAlpha(textGlow(), alpha), 4.0f * scale);

        float radius = switchHeight * 0.5f;
        int trackColor = lerpArgb(trackOff(), trackOn(), toggle);
        if (toggle < 0.99f) {
            int outlineWidth = Math.max(1, Math.round(scale));
            int outlineColor = lerpArgb(outline(), outlineHover(), hover);
            rounded(guiGraphics, switchX, switchY, switchWidth, switchHeight, radius,
                    withAlpha(outlineColor, alpha * (1.0f - toggle)));
            rounded(guiGraphics, switchX + outlineWidth, switchY + outlineWidth,
                    switchWidth - outlineWidth * 2L, switchHeight - outlineWidth * 2L,
                    Math.max(0.0f, radius - outlineWidth), withAlpha(trackColor, alpha));
        } else {
            rounded(guiGraphics, switchX, switchY, switchWidth, switchHeight, radius,
                    withAlpha(trackColor, alpha));
        }

        int knobSize = Math.max(2, Math.round(lerp(HANDLE_OFF, HANDLE_ON, toggle) * scale));
        float inset = lerp(INSET_OFF, INSET_ON, toggle) * scale;
        float minCenterX = switchX + inset + knobSize * 0.5f;
        float maxCenterX = switchX + switchWidth - inset - knobSize * 0.5f;
        float low = Math.min(minCenterX, maxCenterX);
        float high = Math.max(minCenterX, maxCenterX);
        float knobCenterX = low + (high - low) * toggle;
        float knobCenterY = switchY + switchHeight * 0.5f;

        if (hover > 0.01f) {
            int layerSize = Math.max(1, dim(STATE_LAYER, scale));
            rounded(guiGraphics, knobCenterX - layerSize * 0.5f, knobCenterY - layerSize * 0.5f,
                    layerSize, layerSize, layerSize * 0.5f,
                    withAlpha(textPrimary(), alpha * hover * (18.0f / 255.0f)));
        }
        rounded(guiGraphics, knobCenterX - knobSize * 0.5f, knobCenterY - knobSize * 0.5f,
                knobSize, knobSize, knobSize * 0.5f,
                withAlpha(lerpArgb(knobOff(), knobOn(), toggle), alpha));
        return rowHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof BooleanSetting booleanSetting) || button != 0) {
            return false;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        if (!inBounds(mouseX, mouseY, x, y, width, rowHeight)) {
            return false;
        }
        boolean newValue = !Boolean.TRUE.equals(booleanSetting.getValue());
        booleanSetting.setValue(newValue);
        if (PanelClickGui.panelClickGui != null) {
            PanelClickGui.panelClickGui.addToast(booleanSetting.getName() + (newValue ? " is On" : " is Off"));
        }
        return true;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof BooleanSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        return dim(ROW_HEIGHT, scale);
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
    }

    private static float animate(Map<BooleanSetting, Float> animations, BooleanSetting setting,
                                 float target, float speed) {
        float current = animations.getOrDefault(setting, target);
        current = Math.abs(target - current) > 0.01f
                ? LerpUtil.smoothLerp(current, target, speed) : target;
        current = clamp(current);
        animations.put(setting, current);
        return current;
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static int dim(float value, float scale) {
        return Math.max(0, Math.round(value * Math.max(0.0f, scale)));
    }

    private static float clamp(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * clamp(t);
    }

    private static int withAlpha(int color, float alpha) {
        int original = (color >>> 24) & 0xFF;
        int combined = Math.round(original * clamp(alpha));
        return (combined << 24) | (color & 0xFFFFFF);
    }

    private static int lerpArgb(int from, int to, float t) {
        float progress = clamp(t);
        int a = Math.round(lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, progress));
        int r = Math.round(lerp((from >>> 16) & 0xFF, (to >>> 16) & 0xFF, progress));
        int g = Math.round(lerp((from >>> 8) & 0xFF, (to >>> 8) & 0xFF, progress));
        int b = Math.round(lerp(from & 0xFF, to & 0xFF, progress));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static void rounded(GuiGraphics guiGraphics, float x, float y, float width,
                                float height, float radius, int color) {
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float safeRadius = Math.max(0.0f, Math.min(radius, Math.min(safeWidth, safeHeight) * 0.5f));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, safeWidth, safeHeight, safeRadius, color);
    }
}
