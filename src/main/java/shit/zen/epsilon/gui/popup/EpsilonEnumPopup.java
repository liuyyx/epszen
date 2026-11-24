package shit.zen.epsilon.gui.popup;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Rectangle;
import shit.zen.render.Renderer;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.ModeSetting;

/**
 * Epsilon 26.2 {@code EnumSelectPopup} 的 1.20.1 重写。
 *
 * <p>选项列表最多显示 5 项，超出部分滚动；当前值用 MD3 SECONDARY_CONTAINER 高亮，
 * 悬停项用 SURFACE_CONTAINER_HIGH/HIGHEST 混合色。支持鼠标滚轮/点击及
 * ↑/↓/Home/End/Enter/Esc 键盘导航。配色取 {@link EpsilonGuiTheme}，字体取
 * {@code FontPresets.epsilonDefault}；卡片圆角 9、阴影 alpha112/blur14、
 * 背景 rgba(0,0,0,50) scrim，所有派生宽高与半径非负。</p>
 *
 * @param <E> 选项值类型（枚举常量或字符串均可）
 */
public final class EpsilonEnumPopup<E> {

    public static final int MAX_VISIBLE_ITEMS = 5;

    private static final float ITEM_HEIGHT = 24.0f;
    private static final float ITEM_INNER_HEIGHT = 22.0f;
    private static final float CONTENT_PADDING = 6.0f;
    private static final float ITEM_RADIUS = 8.0f;
    private static final float INDICATOR_SIZE = 4.0f;
    private static final float SCROLLBAR_WIDTH = 2.0f;
    private static final float OPEN_OFFSET = 6.0f;
    private static final float SHADOW_OFFSET_Y = 2.0f;
    private static final long OPEN_ANIMATION_MS = 140L;
    private static final long CLOSE_ANIMATION_MS = 120L;
    private static final Color SHADOW = new Color(0, 0, 0, EpsilonGuiTheme.POPUP_SHADOW_ALPHA);
    private static final FontRenderer ITEM_FONT = FontPresets.epsilonDefault(11.0f);

    private final List<E> values = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private final Function<E, String> labelMapper;
    private final Consumer<E> onSelected;

    private float x;
    private float y;
    private float requestedHeight;
    private float width;
    private float height;
    private float cardY;

    private int selectedIndex = -1;
    private int hoveredIndex = -1;
    private int focusedIndex = -1;

    private float scroll;
    private float maxScroll;
    private boolean scrollable;

    private boolean open;
    private float openProgress;
    private long animationStartTime;
    private float animationFrom;
    private float animationTarget;

    public EpsilonEnumPopup(float x, float y, float width, float height,
                            List<E> values, E current, Function<E, String> labelMapper,
                            Consumer<E> onSelected) {
        this.x = x;
        this.y = y;
        this.cardY = y;
        this.width = Math.max(0.0f, width);
        this.requestedHeight = Math.max(0.0f, height);
        this.labelMapper = labelMapper;
        this.onSelected = onSelected;
        setValues(values, current);
    }

    public EpsilonEnumPopup(float x, float y, float width, float height,
                            E[] values, E current, Function<E, String> labelMapper,
                            Consumer<E> onSelected) {
        this(x, y, width, height,
                safeList(values), current, labelMapper, onSelected);
    }

    /** 以字符串选项构造，可直接对接 OpenZen 的 ModeSetting。 */
    public static EpsilonEnumPopup<String> forStrings(float x, float y, float width, float height,
                                                       String[] options, String current,
                                                       Consumer<String> onSelected) {
        return new EpsilonEnumPopup<>(x, y, width, height, options, current,
                value -> value, onSelected);
    }

    /** 直接绑定一个 ModeSetting：读取其 modes / 当前值，选中后回写 setValue。 */
    public static EpsilonEnumPopup<String> forModeSetting(float x, float y, float width, float height,
                                                          ModeSetting setting) {
        return forStrings(x, y, width, height, setting.getModes(), setting.getValue(),
                setting::setValue);
    }

    /** 替换选项集合并刷新选中项；current 用于定位当前高亮。 */
    public void setValues(List<E> newValues, E current) {
        this.values.clear();
        this.labels.clear();
        if (newValues != null) {
            for (E value : newValues) {
                if (value == null) {
                    continue;
                }
                this.values.add(value);
                this.labels.add(labelText(value));
            }
        }
        this.selectedIndex = indexOfValue(current);
        this.focusedIndex = this.values.isEmpty() ? -1 : Math.max(0, this.selectedIndex);
        this.scroll = 0.0f;
        this.hoveredIndex = -1;
        applyHeightCap();
        recomputeScroll();
    }

    public void setBounds(float x, float y, float width, float height) {
        this.x = x;
        this.y = y;
        this.cardY = y;
        this.width = Math.max(0.0f, width);
        this.requestedHeight = Math.max(0.0f, height);
        applyHeightCap();
        recomputeScroll();
    }

    public void setPosition(float x, float y) {
        this.x = x;
        this.y = y;
        this.cardY = y;
    }

    public void setOpen(boolean open) {
        if (this.open == open) {
            return;
        }
        this.animationFrom = this.openProgress;
        this.animationTarget = open ? 1.0f : 0.0f;
        this.animationStartTime = System.nanoTime();
        this.open = open;
        if (!open) {
            this.hoveredIndex = -1;
        }
    }

    public boolean isOpen() {
        return this.open;
    }

    public void toggle() {
        setOpen(!this.open);
    }

    public void close() {
        setOpen(false);
    }

    public int getSelectedIndex() {
        return this.selectedIndex;
    }

    public E getSelectedValue() {
        return this.selectedIndex >= 0 && this.selectedIndex < this.values.size()
                ? this.values.get(this.selectedIndex) : null;
    }

    public void setSelected(E value) {
        int index = indexOfValue(value);
        if (index < 0) {
            return;
        }
        this.selectedIndex = index;
        this.focusedIndex = index;
        ensureFocusedVisible();
    }

    public List<E> getValues() {
        return List.copyOf(this.values);
    }

    public int getFocusedIndex() {
        return this.focusedIndex;
    }

    public boolean isScrollable() {
        return this.scrollable;
    }

    public float getX() {
        return this.x;
    }

    public float getY() {
        return this.y;
    }

    public float getWidth() {
        return this.width;
    }

    public float getHeight() {
        return this.height;
    }

    /** 绘制弹窗：淡入位移动画，宽高与所有派生尺寸均钳制为非负。 */
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        if (guiGraphics == null) {
            return;
        }
        float elapsed = (System.nanoTime() - this.animationStartTime) / 1_000_000.0f;
        long duration = this.open ? OPEN_ANIMATION_MS : CLOSE_ANIMATION_MS;
        float t = Mth.clamp(elapsed / (float) Math.max(1L, duration), 0.0f, 1.0f);
        float inverse = 1.0f - t;
        float eased = 1.0f - inverse * inverse * inverse;
        this.openProgress = Mth.lerp(eased, this.animationFrom, this.animationTarget);
        if (this.openProgress <= 0.001f) {
            return;
        }
        final float progress = this.openProgress;
        this.cardY = this.y - (1.0f - progress) * OPEN_OFFSET;

        Renderer.render(guiGraphics, context -> {
            float screenWidth = Math.max(0.0f, Minecraft.getInstance().getWindow().getGuiScaledWidth());
            float screenHeight = Math.max(0.0f, Minecraft.getInstance().getWindow().getGuiScaledHeight());
            fillRect(context, 0.0f, 0.0f, screenWidth, screenHeight, EpsilonGuiTheme.SCRIM, progress);
            context.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(this.x, this.cardY,
                            this.width, this.height, cardRadius(this.width, this.height)),
                    0.0f, SHADOW_OFFSET_Y, EpsilonGuiTheme.POPUP_SHADOW_BLUR, 0.0f, rgba(SHADOW, progress));
            roundRect(context, new Rect(this.x, this.cardY, this.width, this.height),
                    EpsilonGuiTheme.CARD_RADIUS, EpsilonGuiTheme.SURFACE_CONTAINER_LOW, progress);

            Rect viewport = viewportBounds(this.cardY);
            if (viewport.width <= 0.0f || viewport.height <= 0.0f) {
                return;
            }
            context.save();
            context.clipRect(Rectangle.ofXYWH(viewport.x, viewport.y, viewport.width, viewport.height), true);
            try {
                drawItems(context, viewport, mouseX, mouseY, progress);
            } finally {
                context.restore();
            }
            drawScrollbar(context, viewport, progress);
        });
    }

    private void drawItems(DrawContext context, Rect viewport, int mouseX, int mouseY, float progress) {
        this.hoveredIndex = -1;
        float itemWidth = Math.max(0.0f, viewport.width - (this.scrollable ? 6.0f : 0.0f));
        float startY = viewport.y - this.scroll;
        int first = Math.max(0, (int) Math.floor(this.scroll / ITEM_HEIGHT) - 1);
        int last = Math.min(this.values.size() - 1,
                (int) Math.ceil((this.scroll + viewport.height) / ITEM_HEIGHT) + 1);

        for (int i = first; i <= last; i++) {
            float itemY = startY + i * ITEM_HEIGHT;
            if (itemY + ITEM_INNER_HEIGHT <= viewport.y || itemY >= viewport.bottom()) {
                continue;
            }
            Rect item = new Rect(viewport.x, itemY, itemWidth, ITEM_INNER_HEIGHT);
            boolean hovered = item.contains(mouseX, mouseY) && mouseY >= viewport.y && mouseY <= viewport.bottom();
            if (hovered) {
                this.hoveredIndex = i;
            }
            boolean selected = i == this.selectedIndex;

            Color background = selected ? EpsilonGuiTheme.SECONDARY_CONTAINER
                    : hovered ? lerp(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH,
                            EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 0.55f)
                    : EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 0);
            Color textColor = selected ? EpsilonGuiTheme.ON_SECONDARY_CONTAINER
                    : hovered ? EpsilonGuiTheme.TEXT_PRIMARY : EpsilonGuiTheme.TEXT_SECONDARY;

            if (background.getAlpha() > 0) {
                roundRect(context, item, ITEM_RADIUS, background, progress);
            }
            if (i == this.focusedIndex) {
                fillRect(context, item.x - 1.0f, item.y + 3.0f, 2.0f,
                        Math.max(0.0f, item.height - 6.0f), EpsilonGuiTheme.PRIMARY, progress);
            }
            if (selected) {
                float dotY = item.y + (item.height - INDICATOR_SIZE) * 0.5f;
                roundRect(context, new Rect(item.x + 8.0f, dotY, INDICATOR_SIZE, INDICATOR_SIZE),
                        INDICATOR_SIZE * 0.5f, EpsilonGuiTheme.PRIMARY, progress);
            }
            float textX = item.x + (selected ? 22.0f : 10.0f);
            float textY = item.y + Math.max(0.0f, (item.height - ITEM_FONT.getMetrics().capHeight()) * 0.5f);
            text(context, this.labels.get(i), textX, textY, ITEM_FONT, textColor, progress);
        }
    }

    private void drawScrollbar(DrawContext context, Rect viewport, float progress) {
        if (!this.scrollable || this.maxScroll <= 0.0f || viewport.height <= 0.0f) {
            return;
        }
        float trackX = this.x + this.width - SCROLLBAR_WIDTH - CONTENT_PADDING * 0.5f;
        fillRect(context, trackX, viewport.y, SCROLLBAR_WIDTH, viewport.height,
                EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.OUTLINE, 96), progress);
        float fullHeight = this.values.size() * ITEM_HEIGHT;
        float rawThumb = viewport.height * viewport.height / Math.max(1.0f, fullHeight);
        float thumbHeight = Mth.clamp(rawThumb, Math.min(4.0f, viewport.height), viewport.height);
        float thumbY = viewport.y + (viewport.height - thumbHeight) * (this.scroll / this.maxScroll);
        roundRect(context, new Rect(trackX, thumbY, SCROLLBAR_WIDTH, thumbHeight),
                SCROLLBAR_WIDTH * 0.5f, EpsilonGuiTheme.PRIMARY, progress);
    }

    /** 鼠标左键点击选项：命中则回调并关闭，返回 true 表示消费事件。 */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.open || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (mouseX < this.x || mouseX > this.x + this.width
                || mouseY < this.cardY || mouseY > this.cardY + this.height) {
            return false;
        }
        Rect viewport = viewportBounds(this.cardY);
        if (mouseY < viewport.y || mouseY > viewport.bottom()) {
            return false;
        }
        float itemWidth = Math.max(0.0f, viewport.width - (this.scrollable ? 6.0f : 0.0f));
        if (mouseX < viewport.x || mouseX > viewport.x + itemWidth) {
            return false;
        }
        int index = (int) Math.floor((mouseY - viewport.y + this.scroll) / ITEM_HEIGHT);
        if (index < 0 || index >= this.values.size()) {
            return false;
        }
        float itemY = viewport.y + index * ITEM_HEIGHT - this.scroll;
        if (mouseY > itemY + ITEM_INNER_HEIGHT) {
            return false;
        }
        selectIndex(index);
        return true;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (!this.open || !this.scrollable || this.maxScroll <= 0.0f) {
            return false;
        }
        if (mouseX < this.x || mouseX > this.x + this.width
                || mouseY < this.cardY || mouseY > this.cardY + this.height) {
            return false;
        }
        this.scroll = Mth.clamp(this.scroll - (float) scrollY * ITEM_HEIGHT, 0.0f, this.maxScroll);
        return true;
    }

    /** 兼容同时转发水平/垂直滚动量的宿主；水平量对本弹窗无意义。 */
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        return mouseScrolled(mouseX, mouseY, deltaY);
    }

    /** 键盘导航：↑/↓ 移动、Home/End 跳转、Enter/Space 选中、Esc 关闭。 */
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.open) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            setOpen(false);
            return true;
        }
        if (this.values.isEmpty()) {
            return false;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_UP:
                moveFocus(-1);
                return true;
            case GLFW.GLFW_KEY_DOWN:
                moveFocus(1);
                return true;
            case GLFW.GLFW_KEY_HOME:
                setFocusedIndex(0);
                return true;
            case GLFW.GLFW_KEY_END:
                setFocusedIndex(this.values.size() - 1);
                return true;
            case GLFW.GLFW_KEY_ENTER:
            case GLFW.GLFW_KEY_KP_ENTER:
            case GLFW.GLFW_KEY_SPACE:
                selectIndex(this.focusedIndex);
                return true;
            default:
                return false;
        }
    }

    private void selectIndex(int index) {
        if (index < 0 || index >= this.values.size()) {
            return;
        }
        this.selectedIndex = index;
        this.focusedIndex = index;
        E value = this.values.get(index);
        if (this.onSelected != null) {
            this.onSelected.accept(value);
        }
        setOpen(false);
    }

    private void moveFocus(int delta) {
        int count = this.values.size();
        int current = Math.max(0, this.focusedIndex);
        setFocusedIndex((current + delta + count) % count);
    }

    private void setFocusedIndex(int index) {
        if (this.values.isEmpty()) {
            this.focusedIndex = -1;
            return;
        }
        this.focusedIndex = Mth.clamp(index, 0, this.values.size() - 1);
        ensureFocusedVisible();
    }

    private void ensureFocusedVisible() {
        if (this.focusedIndex < 0) {
            return;
        }
        float viewportHeight = Math.max(0.0f, this.height - CONTENT_PADDING * 2.0f);
        float itemTop = this.focusedIndex * ITEM_HEIGHT;
        float itemBottom = itemTop + ITEM_HEIGHT;
        if (itemTop < this.scroll) {
            this.scroll = itemTop;
        } else if (itemBottom > this.scroll + viewportHeight) {
            this.scroll = itemBottom - viewportHeight;
        }
        this.scroll = Mth.clamp(this.scroll, 0.0f, this.maxScroll);
    }

    private void applyHeightCap() {
        float capped = MAX_VISIBLE_ITEMS * ITEM_HEIGHT + CONTENT_PADDING * 2.0f;
        this.height = this.values.size() > MAX_VISIBLE_ITEMS ? capped : this.requestedHeight;
    }

    private void recomputeScroll() {
        float viewportHeight = Math.max(0.0f, this.height - CONTENT_PADDING * 2.0f);
        this.maxScroll = Math.max(0.0f, this.values.size() * ITEM_HEIGHT - viewportHeight);
        this.scrollable = this.values.size() > MAX_VISIBLE_ITEMS && this.maxScroll > 0.0f;
        this.scroll = Mth.clamp(this.scroll, 0.0f, this.maxScroll);
    }

    private Rect viewportBounds(float popupY) {
        return new Rect(this.x + CONTENT_PADDING, popupY + CONTENT_PADDING,
                this.width - CONTENT_PADDING * 2.0f, this.height - CONTENT_PADDING * 2.0f);
    }

    private static <E> List<E> safeList(E[] values) {
        List<E> result = new ArrayList<>();
        if (values != null) {
            for (E value : values) {
                result.add(value);
            }
        }
        return result;
    }

    private String labelText(E value) {
        String text = this.labelMapper == null ? null : this.labelMapper.apply(value);
        return text == null ? String.valueOf(value) : text;
    }

    private int indexOfValue(E value) {
        if (value == null) {
            return -1;
        }
        for (int i = 0; i < this.values.size(); i++) {
            if (value.equals(this.values.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static void text(DrawContext context, String value, float x, float y,
                             FontRenderer font, Color color, float progress) {
        GlHelper.drawText(value, x, y, font, rgba(color, progress));
    }

    private static void roundRect(DrawContext context, Rect bounds, float radius, Color color, float progress) {
        float safe = Math.min(Math.max(0.0f, radius), Math.min(bounds.width, bounds.height) * 0.5f);
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(bounds.x, bounds.y, bounds.width, bounds.height, safe),
                GlHelper.toPaint(rgba(color, progress)));
    }

    private static void fillRect(DrawContext context, float x, float y, float width, float height,
                                 Color color, float progress) {
        context.drawRectXYWH(x, y, Math.max(0.0f, width), Math.max(0.0f, height),
                GlHelper.toPaint(rgba(color, progress)));
    }

    private static float cardRadius(float width, float height) {
        return Math.min(EpsilonGuiTheme.CARD_RADIUS, Math.min(width, height) * 0.5f);
    }

    private static int rgba(Color color, float progress) {
        float alpha = Mth.clamp(progress, 0.0f, 1.0f) * Mth.clamp(color.getAlpha() / 255.0f, 0.0f, 1.0f);
        return EpsilonGuiTheme.withAlpha(color, Mth.clamp((int) (alpha * 255.0f), 0, 255)).getRGB();
    }

    private static Color lerp(Color from, Color to, float delta) {
        float t = Mth.clamp(delta, 0.0f, 1.0f);
        return new Color(
                (int) (from.getRed() + (to.getRed() - from.getRed()) * t),
                (int) (from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                (int) (from.getBlue() + (to.getBlue() - from.getBlue()) * t),
                (int) (from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t));
    }

    private static final class Rect {
        private final float x;
        private final float y;
        private final float width;
        private final float height;

        private Rect(float x, float y, float width, float height) {
            this.x = x;
            this.y = y;
            this.width = Math.max(0.0f, width);
            this.height = Math.max(0.0f, height);
        }

        private boolean contains(double px, double py) {
            return px >= this.x && px <= this.right() && py >= this.y && py <= this.bottom();
        }

        private float right() {
            return this.x + this.width;
        }

        private float bottom() {
            return this.y + this.height;
        }
    }
}
