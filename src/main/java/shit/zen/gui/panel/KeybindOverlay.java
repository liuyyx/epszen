package shit.zen.gui.panel;

import java.awt.Color;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.gui.PanelClickGui;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Renderer;
import shit.zen.render.RoundedRectangle;
import shit.zen.utils.math.LerpUtil;

/**
 * Epsilon 26.2 {@code gui/panel/component/setting/KeybindSettingRow} 的 1.20.1 重写。
 *
 * <p>保留宿主 {@link PanelClickGui#selectModule(Module)} 使用的公共 API：宿主在捕获期间
 * 把鼠标点击转发给 {@link #cancel()}，把键盘事件转发给 {@link #onKeyPress(int, int, int)}。
 * 键帽尺寸 56×18、圆角 8、聚焦光环、{@code "..."} 监听态与 GLFW/鼠标键名格式化均取自
 * 源 KeybindSettingRow / KeybindUtils。配色取自 {@link EpsilonGuiTheme}，文字用
 * {@code epsilonDefault}，图标用 {@code epsilonIcons}；所有宽高与圆角均钳制为非负。</p>
 */
public class KeybindOverlay
extends ClientBase {
    private static final int NO_KEY = -1;
    private static final int MOUSE_OFFSET = -2;
    private static final String ICON_KEY = "\uE73C";
    private static final String ICON_CLOSE = "\uE5CD";

    private static final float CARD_WIDTH = 240.0f;
    private static final float CARD_HEIGHT = 124.0f;
    private static final float INSET = 12.0f;
    private static final float CHIP_WIDTH = 56.0f;
    private static final float CHIP_HEIGHT = 18.0f;
    private static final float CHIP_RADIUS = 8.0f;
    private static final float HALO_INSET = 1.5f;
    private static final float TITLE_SCALE = 0.86f;
    private static final float LABEL_SCALE = 0.68f;
    private static final float CHIP_SCALE = 0.52f;
    private static final float HINT_SCALE = 0.58f;
    private static final long PULSE_MS = 1200L;

    private boolean isActive = false;
    private Module targetModule = null;
    private float alpha = 0.0f;
    private float focus = 0.0f;
    private long startTime = 0L;
    private String lastKeyName = "None";

    public void startBinding(Module module) {
        this.targetModule = module;
        this.isActive = true;
        this.startTime = System.currentTimeMillis();
        this.alpha = Math.max(this.alpha, 0.12f);
        this.focus = Math.max(this.focus, 0.12f);
        this.lastKeyName = formatKey(module == null ? NO_KEY : module.getKey());
    }

    /** 宿主把捕获期间的鼠标点击转发到这里；Esc 的清除逻辑见 {@link #onKeyPress}. */
    public void cancel() {
        this.isActive = false;
        this.targetModule = null;
    }

    public boolean isVisible() {
        return this.isActive && this.alpha > 0.01f;
    }

    public void render(GuiGraphics guiGraphics, int screenWidth, int screenHeight, float scale) {
        if (guiGraphics == null || (!this.isActive && this.alpha <= 0.001f)) {
            return;
        }
        this.updateAlpha();
        if (this.alpha <= 0.001f) {
            return;
        }
        float zoom = Math.max(0.0f, scale);
        float cardWidth = Math.max(0.0f, CARD_WIDTH * zoom);
        float cardHeight = Math.max(0.0f, CARD_HEIGHT * zoom);
        float cardX = ((float) screenWidth - cardWidth) * 0.5f;
        float cardY = ((float) screenHeight - cardHeight) * 0.5f;

        Renderer.render(guiGraphics, context -> {
            context.drawRectXYWH(0.0f, 0.0f, Math.max(0.0f, screenWidth),
                    Math.max(0.0f, screenHeight), GlHelper.toPaint(argb(EpsilonGuiTheme.SCRIM, this.alpha)));
            float radius = cardRadius(cardWidth, cardHeight, EpsilonGuiTheme.PANEL_RADIUS * zoom);
            context.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(cardX, cardY, cardWidth, cardHeight, radius),
                    0.0f, 0.0f, Math.max(0.0f, EpsilonGuiTheme.PANEL_SHADOW_BLUR * zoom), 0.0f,
                    argb(EpsilonGuiTheme.SHADOW, this.alpha));
            context.drawRoundedRect(RoundedRectangle.ofXYWHR(cardX, cardY, cardWidth, cardHeight, radius),
                    GlHelper.toPaint(argb(EpsilonGuiTheme.SURFACE_CONTAINER_LOW, this.alpha)));
            drawCard(context, cardX, cardY, cardWidth, zoom, this.alpha, this.focus);
        });
    }

    public boolean onKeyPress(int keyCode, int scanCode, int modifiers) {
        if (!this.isVisible()) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            clearBinding();
            this.cancel();
            return true;
        }
        if (this.targetModule == null || keyCode < 0 || keyCode == GLFW.GLFW_KEY_UNKNOWN) {
            return false;
        }
        this.targetModule.setKey(keyCode);
        this.lastKeyName = formatKey(keyCode);
        saveConfig();
        String name = this.targetModule.getName();
        PanelClickGui.panelClickGui.addToast(name + " bound to " + formatKey(keyCode).toUpperCase(Locale.US));
        this.cancel();
        return true;
    }

    private void clearBinding() {
        if (this.targetModule == null) {
            return;
        }
        this.targetModule.setKey(NO_KEY);
        this.lastKeyName = "None";
        saveConfig();
        PanelClickGui.panelClickGui.addToast(this.targetModule.getName() + " keybind cleared");
    }

    private static void saveConfig() {
        if (ZenClient.isReady()) {
            ZenClient.instance.getConfigManager().saveAll();
        }
    }

    private void updateAlpha() {
        float alphaTarget = this.isActive ? 1.0f : 0.0f;
        this.alpha = LerpUtil.lerp(this.alpha, alphaTarget, 0.12f);
        if (Math.abs(this.alpha - alphaTarget) <= 0.01f) {
            this.alpha = alphaTarget;
        }
        float focusTarget = this.isActive ? 1.0f : 0.0f;
        this.focus = LerpUtil.lerp(this.focus, focusTarget, 0.14f);
        if (Math.abs(this.focus - focusTarget) <= 0.01f) {
            this.focus = focusTarget;
        }
    }

    private void drawCard(DrawContext context, float cardX, float cardY,
                          float cardWidth, float zoom, float alpha, float focus) {
        float inset = Math.max(0.0f, INSET * zoom);
        float iconSize = Math.max(1.0f, 18.0f * zoom);
        FontRenderer iconFont = FontPresets.epsilonIcons(iconSize);
        FontRenderer titleFont = font(TITLE_SCALE, zoom);
        drawText(ICON_KEY, cardX + inset, cardY + inset + GuiTextMetrics.lineHeight(iconFont),
                iconFont, argb(EpsilonGuiTheme.PRIMARY, alpha));
        drawText("KEYBIND", cardX + inset + iconSize + 6.0f * zoom,
                cardY + inset + GuiTextMetrics.lineHeight(titleFont), titleFont,
                argb(EpsilonGuiTheme.TEXT_PRIMARY, alpha));

        FontRenderer labelFont = font(LABEL_SCALE, zoom);
        String moduleText = this.targetModule == null ? "Module: -"
                : "Module: " + this.targetModule.getName();
        String fitted = GuiTextMetrics.trimToWidth(moduleText, Math.max(0.0f, cardWidth - inset * 2.0f), labelFont);
        drawText(fitted, cardX + inset, cardY + 33.0f * zoom, labelFont,
                argb(EpsilonGuiTheme.TEXT_SECONDARY, alpha));

        float chipWidth = Math.max(0.0f, CHIP_WIDTH * zoom);
        float chipHeight = Math.max(0.0f, CHIP_HEIGHT * zoom);
        float chipX = cardX + (cardWidth - chipWidth) * 0.5f;
        float chipY = cardY + 52.0f * zoom;
        float chipRadius = cardRadius(chipWidth, chipHeight, CHIP_RADIUS * zoom);

        float pulse = 0.85f + 0.15f * (float) Math.sin(
                (System.currentTimeMillis() - this.startTime) * Math.PI * 2.0 / PULSE_MS);
        float halo = focus * pulse;
        if (halo > 0.01f) {
            float haloInset = Math.max(0.0f, HALO_INSET * halo * zoom);
            context.drawRoundedRect(RoundedRectangle.ofXYWHR(chipX - haloInset, chipY - haloInset,
                            chipWidth + haloInset * 2.0f, chipHeight + haloInset * 2.0f,
                            cardRadius(chipWidth + haloInset * 2.0f, chipHeight + haloInset * 2.0f,
                                    chipRadius + haloInset)),
                    GlHelper.toPaint(argb(EpsilonGuiTheme.PRIMARY, 28.0f / 255.0f * halo * alpha)));
        }
        Color chipSurface = blend(EpsilonGuiTheme.SECONDARY_CONTAINER, EpsilonGuiTheme.PRIMARY_CONTAINER, focus);
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(chipX, chipY, chipWidth, chipHeight, chipRadius),
                GlHelper.toPaint(argb(chipSurface, alpha)));
        Color chipText = blend(EpsilonGuiTheme.ON_SECONDARY_CONTAINER,
                EpsilonGuiTheme.ON_PRIMARY_CONTAINER, focus);
        FontRenderer chipFont = font(CHIP_SCALE, zoom);
        String chipLabel = this.isActive ? "..." : keyName();
        float chipTextWidth = Math.max(0.0f, GlHelper.getStringWidth(chipLabel, chipFont));
        drawText(chipLabel, chipX + (chipWidth - chipTextWidth) * 0.5f,
                chipY + (chipHeight - GuiTextMetrics.lineHeight(chipFont)) * 0.5f,
                chipFont, argb(chipText, alpha));

        FontRenderer hintFont = font(HINT_SCALE, zoom);
        String hint = this.isActive ? "Listening..." : "Press any key to bind";
        drawCentered(hint, cardX + cardWidth * 0.5f, cardY + 78.0f * zoom, hintFont,
                argb(EpsilonGuiTheme.PRIMARY, alpha));

        String current = "Current: " + keyName();
        drawCentered(GuiTextMetrics.trimToWidth(current, Math.max(0.0f, cardWidth - inset * 2.0f), hintFont),
                cardX + cardWidth * 0.5f, cardY + 92.0f * zoom, hintFont,
                argb(EpsilonGuiTheme.TEXT_SECONDARY, alpha));

        FontRenderer closeFont = FontPresets.epsilonIcons(Math.max(1.0f, 12.0f * zoom));
        float closeWidth = Math.max(0.0f, GlHelper.getStringWidth(ICON_CLOSE, closeFont));
        String cancelText = "Click or ESC to cancel";
        float cancelWidth = Math.max(0.0f, GlHelper.getStringWidth(cancelText, hintFont));
        float cancelX = cardX + (cardWidth - closeWidth - 4.0f * zoom - cancelWidth) * 0.5f;
        drawText(ICON_CLOSE, cancelX, cardY + 110.0f * zoom + GuiTextMetrics.lineHeight(closeFont),
                closeFont, argb(EpsilonGuiTheme.TEXT_MUTED, alpha));
        drawText(cancelText, cancelX + closeWidth + 4.0f * zoom, cardY + 110.0f * zoom,
                hintFont, argb(EpsilonGuiTheme.TEXT_MUTED, alpha));
    }

    private String keyName() {
        int key = this.targetModule == null ? NO_KEY : this.targetModule.getKey();
        return this.targetModule == null ? this.lastKeyName : formatKey(key);
    }

    private static String formatKey(int keyCode) {
        if (keyCode == NO_KEY || keyCode == 0) {
            return "None";
        }
        if (keyCode <= MOUSE_OFFSET) {
            int button = MOUSE_OFFSET - keyCode;
            String mouse = InputConstants.Type.MOUSE.getOrCreate(button).getDisplayName().getString();
            return mouse == null || mouse.isEmpty() ? "Mouse " + button : mouse;
        }
        String key = InputConstants.Type.KEYSYM.getOrCreate(keyCode).getDisplayName().getString();
        return key == null || key.isEmpty() ? "Key " + keyCode : key;
    }

    private static FontRenderer font(float scale, float zoom) {
        return FontPresets.epsilonDefault(Math.max(1.0f, GuiTextMetrics.BASE_FONT_SIZE * scale * zoom));
    }

    private static void drawText(String text, float x, float y, FontRenderer font, int color) {
        GlHelper.drawText(text, x, y, font, color);
    }

    private static void drawCentered(String text, float centerX, float y, FontRenderer font, int color) {
        drawText(text, centerX - Math.max(0.0f, GlHelper.getStringWidth(text, font)) * 0.5f, y, font, color);
    }

    private static float cardRadius(float width, float height, float radius) {
        return Math.max(0.0f, Math.min(Math.max(0.0f, radius), Math.min(width, height) * 0.5f));
    }

    private static Color blend(Color from, Color to, float amount) {
        float t = Math.max(0.0f, Math.min(1.0f, amount));
        return new Color(
                Math.round(from.getRed() + (to.getRed() - from.getRed()) * t),
                Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t),
                Math.round(from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t));
    }

    private static int argb(Color color, float progress) {
        float alpha = Math.max(0.0f, Math.min(1.0f, progress));
        return EpsilonGuiTheme.withAlpha(color, (int) (color.getAlpha() * alpha)).getRGB();
    }

    public Module getTargetModule() {
        return this.targetModule;
    }
}
