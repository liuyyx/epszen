package shit.zen.epsilon.gui.component;

import java.awt.Color;
import java.util.Locale;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.modules.Module;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Rectangle;
import shit.zen.render.Renderer;

/**
 * 模块列表中的单行展示组件，对齐 26.2 源 {@code gui/panel/component/ModuleRow}。
 *
 * <p>一行包含模块名称、分类副标题、行尾键位提示与 26×16 的 MD3 开关；启用态叠加
 * PRIMARY 状态层。绘制使用 1.20.1 的 GuiGraphics / OpenZen Renderer，不依赖 26.2
 * 的 UiTree DSL。所有绘制尺寸、半径均钳制为非负。</p>
 */
public final class EpsilonModuleRow {

    public static final float HEIGHT = 34.0f;
    public static final float SWITCH_WIDTH = EpsilonGuiTheme.SWITCH_WIDTH;
    public static final float SWITCH_HEIGHT = EpsilonGuiTheme.SWITCH_HEIGHT;
    public static final float KEYBIND_CLIP_WIDTH = 40.0f;
    public static final float KEYBIND_TOGGLE_GAP = 8.0f;

    private static final float CARD_RADIUS = EpsilonGuiTheme.CARD_RADIUS;
    private static final float ROW_LABEL_INSET = 9.0f;
    private static final float ROW_TRAILING_INSET = 5.0f;
    private static final float LINE_GAP = 2.0f;

    private static final float SWITCH_HANDLE_SIZE_OFF = EpsilonGuiTheme.SWITCH_HANDLE_SIZE_OFF;
    private static final float SWITCH_HANDLE_SIZE_ON = EpsilonGuiTheme.SWITCH_HANDLE_SIZE_ON;
    private static final float SWITCH_HANDLE_INSET_OFF = EpsilonGuiTheme.SWITCH_HANDLE_INSET_OFF;
    private static final float SWITCH_HANDLE_INSET_ON = EpsilonGuiTheme.SWITCH_HANDLE_INSET_ON;
    private static final float SWITCH_STATE_LAYER_SIZE = EpsilonGuiTheme.SWITCH_STATE_LAYER_SIZE;

    private final Module module;
    private final Rectangle bounds;
    private final Rectangle toggleBounds;

    public EpsilonModuleRow(Module module, float x, float y, float width) {
        this(module, Rectangle.ofXYWH(x, y, width, HEIGHT));
    }

    public EpsilonModuleRow(Module module, Rectangle bounds) {
        if (module == null) {
            throw new IllegalArgumentException("module must not be null");
        }
        this.module = module;
        this.bounds = bounds;
        float switchX = bounds.getRight() - ROW_TRAILING_INSET - SWITCH_WIDTH;
        float switchY = bounds.getY() + (bounds.getHeight() - SWITCH_HEIGHT) / 2.0f;
        this.toggleBounds = Rectangle.ofXYWH(switchX, switchY, SWITCH_WIDTH, SWITCH_HEIGHT);
    }

    public Module getModule() {
        return module;
    }

    public Rectangle getBounds() {
        return bounds;
    }

    /** 返回行内开关的命中/绘制区域。 */
    public Rectangle getToggleBounds() {
        return toggleBounds;
    }

    public boolean isHovered(float mouseX, float mouseY) {
        return contains(bounds, mouseX, mouseY);
    }

    public boolean isToggleHovered(float mouseX, float mouseY) {
        return contains(toggleBounds, mouseX, mouseY);
    }

    private static boolean contains(Rectangle rect, float mouseX, float mouseY) {
        return rect.getWidth() > 0.0f && rect.getHeight() > 0.0f
                && mouseX >= rect.getX() && mouseX <= rect.getRight()
                && mouseY >= rect.getY() && mouseY <= rect.getBottom();
    }

    /** 立即根据鼠标位置与模块状态渲染（进度直接取 0/1）。 */
    public void render(GuiGraphics guiGraphics, float mouseX, float mouseY, float alpha) {
        boolean enabled = module.isEnabled();
        render(guiGraphics,
                isHovered(mouseX, mouseY) ? 1.0f : 0.0f,
                enabled ? 1.0f : 0.0f,
                enabled ? 1.0f : 0.0f,
                isToggleHovered(mouseX, mouseY) ? 1.0f : 0.0f,
                alpha);
    }

    public void render(GuiGraphics guiGraphics, float mouseX, float mouseY) {
        render(guiGraphics, mouseX, mouseY, 1.0f);
    }

    /** 兼容旧调用：选中态与开关态使用同一进度。 */
    public void render(GuiGraphics guiGraphics, float hoverProgress, float toggleProgress,
                       float toggleHoverProgress, float alpha) {
        render(guiGraphics, hoverProgress, toggleProgress, toggleProgress, toggleHoverProgress, alpha);
    }

    /**
     * 由外部驱动动画进度进行渲染，供列表容器做统一缓动。
     *
     * @param hoverProgress       行悬停进度 0..1
     * @param selectedProgress    选中态进度 0..1（文本色与状态层）
     * @param toggleProgress      开关进度 0..1
     * @param toggleHoverProgress 开关悬停进度 0..1
     * @param alpha               整体透明度 0..1
     */
    public void render(GuiGraphics guiGraphics, float hoverProgress, float selectedProgress,
                       float toggleProgress, float toggleHoverProgress, float alpha) {
        float hover = clamp01(hoverProgress);
        float selected = clamp01(selectedProgress);
        float toggle = clamp01(toggleProgress);
        float toggleHover = clamp01(toggleHoverProgress);
        float opacity = clamp01(alpha);

        Renderer.render(guiGraphics, drawContext -> {
            float x = bounds.getX();
            float y = bounds.getY();
            float w = Math.max(0.0f, bounds.getWidth());
            float h = Math.max(0.0f, bounds.getHeight());
            if (w <= 0.0f || h <= 0.0f) {
                return;
            }
            float radius = Math.max(0.0f, Math.min(CARD_RADIUS, Math.min(w, h) / 2.0f));

            Color surface = lerp(EpsilonGuiTheme.SURFACE_CONTAINER, EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, hover);
            GlHelper.drawRoundedRect(x, y, w, h, radius, GlHelper.toPaint(argb(surface, opacity)));

            if (selected > 0.01f) {
                int layerAlpha = Math.round(42.0f * selected);
                Color highlight = withAlpha(EpsilonGuiTheme.PRIMARY, layerAlpha);
                GlHelper.drawRoundedRect(x, y, w, h, radius, GlHelper.toPaint(argb(highlight, opacity)));
            }

            FontRenderer titleFont = FontPresets.epsilonDefault(16.0f);
            FontRenderer descFont = FontPresets.epsilonDefault(12.0f);
            FontRenderer keyFont = FontPresets.epsilonDefault(10.0f);
            float titleHeight = Math.max(1.0f, titleFont.getMetrics().height());
            float descHeight = Math.max(1.0f, descFont.getMetrics().height());
            float keyHeight = Math.max(1.0f, keyFont.getMetrics().height());
            float totalTextHeight = titleHeight + LINE_GAP + descHeight;
            float textX = x + ROW_LABEL_INSET;
            float titleY = y + Math.max(0.0f, (h - totalTextHeight) / 2.0f);
            float descY = titleY + titleHeight + LINE_GAP;
            float keyY = y + Math.max(0.0f, (h - keyHeight) / 2.0f);

            String keybindText = formatKeybind(module.getBind().getName());
            float keyWidth = Math.max(0.0f, keyFont.getWidth(keybindText));
            float clipRight = Math.max(textX, toggleBounds.getX() - KEYBIND_TOGGLE_GAP);
            float clipWidth = Math.max(0.0f, Math.min(keyWidth, KEYBIND_CLIP_WIDTH));
            float clipX = clipRight - clipWidth;
            float labelWidth = Math.max(0.0f, clipX - textX - 6.0f);

            Color titleColor = lerp(EpsilonGuiTheme.TEXT_PRIMARY, EpsilonGuiTheme.ON_PRIMARY_CONTAINER, selected);
            Color descColor = lerp(EpsilonGuiTheme.TEXT_SECONDARY, withAlpha(EpsilonGuiTheme.ON_PRIMARY_CONTAINER, 180), selected);
            int keyColor = argb(EpsilonGuiTheme.TEXT_MUTED, opacity);

            GlHelper.drawText(visibleSlice(titleFont, module.getName(), labelWidth, 0.0f),
                    textX, titleY, titleFont, argb(titleColor, opacity));
            GlHelper.drawText(visibleSlice(descFont, module.getCategory().displayName, labelWidth, 0.0f),
                    textX, descY, descFont, argb(descColor, opacity));

            if (keyWidth <= KEYBIND_CLIP_WIDTH + 0.5f) {
                GlHelper.drawText(keybindText, clipRight - keyWidth, keyY, keyFont, keyColor);
            } else if (clipWidth > 0.0f) {
                float overflow = keyWidth - clipWidth;
                float scroll = overflow * marqueePhase();
                GlHelper.drawText(visibleSlice(keyFont, keybindText, clipWidth, scroll),
                        clipX, keyY, keyFont, keyColor);
            }

            drawSwitch(toggle, toggleHover, opacity);
        });
    }

    /** 键位文本是否超出行尾 40px 的显示区（与源 ModuleRow 的跑马灯判定一致）。 */
    public boolean hasOverflowingKeybind() {
        return hasOverflowingKeybind(FontPresets.epsilonDefault(10.0f));
    }

    public boolean hasOverflowingKeybind(FontRenderer font) {
        if (font == null) {
            return false;
        }
        return font.getWidth(formatKeybind(module.getBind().getName())) > KEYBIND_CLIP_WIDTH + 0.5f;
    }

    private void drawSwitch(float toggle, float toggleHover, float opacity) {
        float sx = toggleBounds.getX();
        float sy = toggleBounds.getY();
        float sw = Math.max(0.0f, toggleBounds.getWidth());
        float sh = Math.max(0.0f, toggleBounds.getHeight());
        if (sw <= 0.0f || sh <= 0.0f) {
            return;
        }
        float radius = Math.max(0.0f, Math.min(sw, sh) / 2.0f);
        Color trackColor = lerp(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, EpsilonGuiTheme.PRIMARY, toggle);

        float outlineAlpha = 1.0f - toggle;
        if (outlineAlpha > 0.01f && sw > 2.0f && sh > 2.0f) {
            Color outline = withAlpha(EpsilonGuiTheme.OUTLINE, Math.round(168.0f * outlineAlpha));
            GlHelper.drawRoundedRect(sx, sy, sw, sh, radius,
                    GlHelper.toPaint(argb(outline, opacity)));
            GlHelper.drawRoundedRect(sx + 1.0f, sy + 1.0f, sw - 2.0f, sh - 2.0f,
                    Math.max(0.0f, radius - 1.0f), GlHelper.toPaint(argb(trackColor, opacity)));
        } else {
            GlHelper.drawRoundedRect(sx, sy, sw, sh, radius, GlHelper.toPaint(argb(trackColor, opacity)));
        }

        float knobSize = Math.max(1.0f, lerpFloat(SWITCH_HANDLE_SIZE_OFF, SWITCH_HANDLE_SIZE_ON, toggle));
        float stretch = 4.0f * toggle * (1.0f - toggle);
        float knobWidth = Math.max(1.0f, knobSize + 3.5f * stretch);
        float inset = lerpFloat(SWITCH_HANDLE_INSET_OFF, SWITCH_HANDLE_INSET_ON, toggle);
        float knobMinX = sx + inset + knobWidth / 2.0f;
        float knobMaxX = sx + sw - inset - knobWidth / 2.0f;
        if (knobMaxX < knobMinX) {
            knobMinX = sx + sw / 2.0f;
            knobMaxX = knobMinX;
        }
        float knobCenterX = knobMinX + (knobMaxX - knobMinX) * toggle;
        float knobCenterY = sy + sh / 2.0f;

        if (toggleHover > 0.02f) {
            int haloAlpha = Math.round(18.0f * toggleHover);
            float half = Math.max(0.0f, SWITCH_STATE_LAYER_SIZE / 2.0f);
            GlHelper.drawRoundedRect(knobCenterX - half, knobCenterY - half,
                    half * 2.0f, half * 2.0f, half,
                    GlHelper.toPaint(argb(withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, haloAlpha), opacity)));
        }

        Color knobColor = lerp(EpsilonGuiTheme.OUTLINE, EpsilonGuiTheme.ON_PRIMARY, toggle);
        GlHelper.drawRoundedRect(knobCenterX - knobWidth / 2.0f, knobCenterY - knobSize / 2.0f,
                knobWidth, knobSize, Math.max(0.0f, knobSize / 2.0f),
                GlHelper.toPaint(argb(knobColor, opacity)));
    }

    private static float marqueePhase() {
        long period = 5000L;
        long pause = 800L;
        long t = System.currentTimeMillis() % period;
        long travel = (period - pause * 2L) / 2L;
        if (t < pause) {
            return 0.0f;
        }
        if (t < pause + travel) {
            return (t - pause) / (float) travel;
        }
        if (t < pause + travel + pause) {
            return 1.0f;
        }
        return 1.0f - (t - pause - travel - pause) / (float) travel;
    }

    private static String formatKeybind(String keyName) {
        if (keyName == null || keyName.isEmpty()) {
            return "";
        }
        return keyName.toUpperCase(Locale.ROOT);
    }

    /** 按像素宽度裁切文本；overlap 时用滚动偏移模拟源工程的 marqueeText 剪裁区。 */
    private static String visibleSlice(FontRenderer font, String text, float maxWidth, float scroll) {
        if (text == null || text.isEmpty() || maxWidth <= 0.0f) {
            return "";
        }
        int length = text.length();
        float skip = Math.max(0.0f, scroll);
        int start = 0;
        while (start < length && font.getWidth(text.substring(0, start + 1)) < skip) {
            start++;
        }
        int end = start;
        while (end < length && font.getWidth(text.substring(start, end + 1)) <= maxWidth) {
            end++;
        }
        if (end == start) {
            end = Math.min(length, start + 1);
        }
        return text.substring(start, end);
    }

    private static Color lerp(Color from, Color to, float t) {
        t = clamp01(t);
        return new Color(
                (int) Math.round(from.getRed() + (to.getRed() - from.getRed()) * t),
                (int) Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                (int) Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t),
                (int) Math.round(from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t));
    }

    private static float lerpFloat(float from, float to, float t) {
        return from + (to - from) * clamp01(t);
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                Math.max(0, Math.min(255, alpha)));
    }

    private static int argb(Color color, float opacity) {
        int a = Math.max(0, Math.min(255, Math.round(color.getAlpha() * clamp01(opacity))));
        return a << 24 | color.getRed() << 16 | color.getGreen() << 8 | color.getBlue();
    }

    private static float clamp01(float value) {
        return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
    }
}
