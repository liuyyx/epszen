package shit.zen.epsilon.gui.view;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 面板顶栏（26.2 {@code TopBarPanel} 的 1.20.1 实现）：左侧标题、
 * 中部 MD3 filled field 搜索框、右侧按钮区。
 *
 * <p>源 TopBarPanel 本身为空壳，这里按其 MD3Theme.filledField* 的视觉语义绘制：
 * 圆角 7 搜索框、底边 2px PRIMARY 指示线、闪烁光标。标题使用 epsilonCinzel，
 * 文本使用 epsilonDefault，按钮/搜索图标使用 epsilonIcons。配色全部来自
 * {@link EpsilonGuiTheme}，所有宽高与圆角均钳制为非负。</p>
 */
public final class EpsilonTopBar {

    public static final float DEFAULT_HEIGHT = 38.0f;
    public static final int MAX_SEARCH_LENGTH = 64;

    private static final float CORNER_RADIUS = EpsilonGuiTheme.PANEL_RADIUS;
    private static final float FIELD_RADIUS = 7.0f;
    private static final float FIELD_HEIGHT = 22.0f;
    private static final float FIELD_INSET = 8.0f;
    private static final float PADDING = 14.0f;
    private static final float BUTTON_GAP = 6.0f;
    private static final float TITLE_GAP = 24.0f;
    private static final float TITLE_FONT_SIZE = 14.0f;
    private static final float TEXT_FONT_SIZE = 11.0f;
    private static final float ICON_FONT_SIZE = 12.0f;

    private static final String SEARCH_ICON = "\uE8B6";
    private static final String SETTINGS_ICON = "\uE8B8";
    private static final String CLOSE_ICON = "\uE5CD";

    /** 右侧按钮：id 用于回调区分，label 为按钮文字。 */
    public record Button(String id, String label) {
    }

    private final List<Button> buttons = new ArrayList<>();
    private final List<Float> buttonHover = new ArrayList<>();
    private final StringBuilder search = new StringBuilder();

    private String title;
    private String placeholder;
    private Consumer<String> buttonListener;
    private Consumer<String> searchListener;

    private int cursor;
    private boolean searchFocused;
    private float searchHover;

    private float boundsX;
    private float boundsY;
    private float boundsWidth;
    private float boundsHeight;
    private float searchX;
    private float searchY;
    private float searchWidth;
    private float searchHeight;
    private float[] buttonBounds = new float[0];

    public EpsilonTopBar() {
        this("Epsilon");
    }

    public EpsilonTopBar(String title) {
        this.title = title == null ? "" : title;
        this.placeholder = "Search";
        addButton(new Button("settings", "Settings"));
        addButton(new Button("close", "Close"));
    }

    /** 使用默认高度绘制顶栏。 */
    public void render(GuiGraphics guiGraphics, float x, float y, float width, int mouseX, int mouseY, float partialTick) {
        render(guiGraphics, x, y, width, DEFAULT_HEIGHT, mouseX, mouseY, partialTick);
    }

    /** 绘制顶栏，并记录本帧的命中区域供输入方法使用。 */
    public void render(GuiGraphics guiGraphics, float x, float y, float width, float height,
                       int mouseX, int mouseY, float partialTick) {
        this.boundsX = x;
        this.boundsY = y;
        this.boundsWidth = Math.max(0.0f, width);
        this.boundsHeight = Math.max(0.0f, height);

        float blend = Mth.clamp(partialTick * 0.25f, 0.05f, 1.0f);
        float scale = Mth.clamp(this.boundsHeight / DEFAULT_HEIGHT, 0.75f, 1.5f);
        FontRenderer titleFont = FontPresets.epsilonCinzel(TITLE_FONT_SIZE * scale);
        FontRenderer textFont = FontPresets.epsilonDefault(TEXT_FONT_SIZE * scale);
        FontRenderer iconFont = FontPresets.epsilonIcons(ICON_FONT_SIZE * scale);

        this.searchHover = Mth.lerp(blend, this.searchHover, contains(this.searchX, this.searchY,
                this.searchWidth, this.searchHeight, mouseX, mouseY) ? 1.0f : 0.0f);

        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, this.boundsWidth, this.boundsHeight,
                Math.max(0.0f, CORNER_RADIUS * scale), rgba(EpsilonGuiTheme.SURFACE_DIM, 1.0f));
        if (this.boundsHeight > 2.0f) {
            RenderUtil.drawFilledRect(guiGraphics.pose(), x + PADDING * 0.5f, y + this.boundsHeight - 1.0f,
                    Math.max(0.0f, this.boundsWidth - PADDING), 1.0f, rgba(EpsilonGuiTheme.OUTLINE, 0.4f));
        }

        float titleX = x + PADDING * scale;
        float titleHeight = Math.max(1.0f, titleFont.getMetrics().height());
        float titleY = y + Math.max(0.0f, (this.boundsHeight - titleHeight) * 0.5f);
        GlHelper.drawText(this.title, titleX, titleY, titleFont, rgba(EpsilonGuiTheme.TEXT_PRIMARY, 1.0f));
        float titleWidth = Math.max(0.0f, titleFont.getWidth(this.title));

        Layout layout = computeLayout(textFont, iconFont, x, y,
                titleX + titleWidth + TITLE_GAP * 0.5f * scale, scale);
        this.searchX = layout.searchX;
        this.searchY = layout.searchY;
        this.searchWidth = layout.searchWidth;
        this.searchHeight = layout.searchHeight;

        drawSearchField(guiGraphics, textFont, iconFont, mouseX, mouseY, blend, scale);
        for (int i = 0; i < this.buttons.size(); i++) {
            drawButton(guiGraphics, textFont, iconFont, i, layout, mouseX, mouseY, blend, scale);
        }
    }

    /** 点击搜索框或按钮时返回 true；点击空白处会取消搜索框焦点。 */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (contains(this.searchX, this.searchY, this.searchWidth, this.searchHeight, mouseX, mouseY)) {
            this.searchFocused = true;
            this.cursor = this.search.length();
            return true;
        }
        for (int i = 0; i < this.buttons.size(); i++) {
            int offset = buttonOffset(i);
            if (!contains(this.buttonBounds[offset], this.buttonBounds[offset + 1],
                    this.buttonBounds[offset + 2], this.buttonBounds[offset + 3], mouseX, mouseY)) {
                continue;
            }
            if (this.buttonListener != null) {
                this.buttonListener.accept(this.buttons.get(i).id());
            }
            return true;
        }
        if (this.searchFocused) {
            this.searchFocused = false;
            return true;
        }
        return false;
    }

    /** 仅搜索框聚焦时消费按键；Esc、方向键与退格等按 1.20.1 的 GLFW 键码处理。 */
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.searchFocused) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            this.searchFocused = false;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            this.cursor = Math.max(0, this.cursor - 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            this.cursor = Math.min(this.search.length(), this.cursor + 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_HOME) {
            this.cursor = 0;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_END) {
            this.cursor = this.search.length();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (this.cursor > 0) {
                this.search.deleteCharAt(this.cursor - 1);
                this.cursor--;
                notifySearchChanged();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            if (this.cursor < this.search.length()) {
                this.search.deleteCharAt(this.cursor);
                notifySearchChanged();
            }
            return true;
        }
        return false;
    }

    /** 搜索框聚焦时接收可打印字符。 */
    public boolean charTyped(char codePoint, int modifiers) {
        if (!this.searchFocused || codePoint < 32 || codePoint == 127 || this.search.length() >= MAX_SEARCH_LENGTH) {
            return false;
        }
        this.search.insert(this.cursor, codePoint);
        this.cursor++;
        notifySearchChanged();
        return true;
    }

    public String getSearchQuery() {
        return this.search.toString();
    }

    public void setSearchQuery(String query) {
        this.search.setLength(0);
        if (query != null) {
            this.search.append(query);
        }
        this.cursor = this.search.length();
    }

    public void clearSearch() {
        setSearchQuery("");
        notifySearchChanged();
    }

    public boolean isSearchFocused() {
        return this.searchFocused;
    }

    public void setSearchFocused(boolean focused) {
        this.searchFocused = focused;
        if (this.searchFocused) {
            this.cursor = this.search.length();
        }
    }

    public String getTitle() {
        return this.title;
    }

    public void setTitle(String title) {
        this.title = title == null ? "" : title;
    }

    public String getPlaceholder() {
        return this.placeholder;
    }

    public void setPlaceholder(String placeholder) {
        this.placeholder = placeholder == null ? "" : placeholder;
    }

    public List<Button> getButtons() {
        return List.copyOf(this.buttons);
    }

    public void addButton(Button button) {
        if (button == null) {
            return;
        }
        this.buttons.add(button);
        this.buttonHover.add(0.0f);
        this.buttonBounds = Arrays.copyOf(this.buttonBounds, this.buttons.size() * 4);
    }

    public void clearButtons() {
        this.buttons.clear();
        this.buttonHover.clear();
        this.buttonBounds = new float[0];
    }

    public void setButtonListener(Consumer<String> listener) {
        this.buttonListener = listener;
    }

    public void setSearchListener(Consumer<String> listener) {
        this.searchListener = listener;
    }

    /** 顶栏当前记录的命中区域是否包含指定屏幕坐标。 */
    public boolean containsMouse(double mouseX, double mouseY) {
        return contains(this.boundsX, this.boundsY, this.boundsWidth, this.boundsHeight, mouseX, mouseY);
    }

    private void drawSearchField(GuiGraphics guiGraphics, FontRenderer textFont, FontRenderer iconFont,
                                 int mouseX, int mouseY, float blend, float scale) {
        float hover = Math.max(this.searchHover, this.searchFocused ? 0.85f : 0.0f);
        Color surface = this.searchFocused
                ? lerp(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, EpsilonGuiTheme.PRIMARY_CONTAINER, 0.42f)
                : lerp(EpsilonGuiTheme.SURFACE_CONTAINER_LOW, EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST,
                Mth.clamp(hover * 0.85f, 0.0f, 1.0f));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.searchX, this.searchY,
                this.searchWidth, this.searchHeight, Math.max(0.0f, FIELD_RADIUS * scale), rgba(surface, 1.0f));

        Color indicator = this.searchFocused
                ? EpsilonGuiTheme.PRIMARY
                : lerp(withAlpha(EpsilonGuiTheme.OUTLINE, 96), withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, 136),
                Mth.clamp(hover * 0.55f, 0.0f, 1.0f));
        RenderUtil.drawFilledRect(guiGraphics.pose(), this.searchX + 1.0f,
                this.searchY + this.searchHeight - 2.0f,
                Math.max(0.0f, this.searchWidth - 2.0f), 2.0f, rgba(indicator, 1.0f));
        if (this.searchWidth <= 0.0f || this.searchHeight <= 0.0f) {
            return;
        }

        float iconHeight = Math.max(1.0f, iconFont.getMetrics().height());
        float iconX = this.searchX + FIELD_INSET * scale;
        float iconY = this.searchY + Math.max(0.0f, (this.searchHeight - iconHeight) / 2.0f);
        GlHelper.drawText(SEARCH_ICON, iconX, iconY, iconFont, rgba(EpsilonGuiTheme.TEXT_MUTED, 0.9f));

        float textX = iconX + Math.max(0.0f, iconFont.getWidth(SEARCH_ICON)) + 4.0f * scale;
        float textHeight = Math.max(1.0f, textFont.getMetrics().height());
        float textY = this.searchY + Math.max(0.0f, (this.searchHeight - textHeight) / 2.0f);
        String query = this.search.toString();
        if (query.isEmpty() && !this.searchFocused) {
            GlHelper.drawText(this.placeholder, textX, textY, textFont, rgba(EpsilonGuiTheme.TEXT_MUTED, 1.0f));
            return;
        }

        float available = Math.max(0.0f,
                this.searchX + this.searchWidth - FIELD_INSET * scale - textX - 2.0f);
        int start = 0;
        while (start < this.cursor && textFont.getWidth(query.substring(start, this.cursor)) > available) {
            start++;
        }
        int end = this.cursor;
        while (end < query.length() && textFont.getWidth(query.substring(start, end + 1)) <= available) {
            end++;
        }
        if (start > 0) {
            start--;
        }
        GlHelper.drawText(query.substring(start, end), textX, textY, textFont, rgba(EpsilonGuiTheme.TEXT_PRIMARY, 1.0f));

        if (this.searchFocused && ((System.currentTimeMillis() / 500L) & 1L) == 0L) {
            String beforeCaret = query.substring(start, this.cursor);
            float caretX = Math.min(this.searchX + this.searchWidth - FIELD_INSET * scale,
                    textX + Math.max(0.0f, textFont.getWidth(beforeCaret)) + 1.0f);
            RenderUtil.drawFilledRect(guiGraphics.pose(), caretX, textY - scale,
                    Math.max(0.5f, 1.2f * scale), textHeight + 2.0f * scale, rgba(EpsilonGuiTheme.PRIMARY, 1.0f));
        }
    }

    private void drawButton(GuiGraphics guiGraphics, FontRenderer textFont, FontRenderer iconFont,
                            int index, Layout layout, int mouseX, int mouseY, float blend, float scale) {
        int offset = buttonOffset(index);
        this.buttonBounds[offset] = layout.buttonX[index];
        this.buttonBounds[offset + 1] = layout.buttonY;
        this.buttonBounds[offset + 2] = layout.buttonWidth[index];
        this.buttonBounds[offset + 3] = layout.buttonHeight;
        float x = this.buttonBounds[offset];
        float y = this.buttonBounds[offset + 1];
        float w = Math.max(0.0f, this.buttonBounds[offset + 2]);
        float h = Math.max(0.0f, this.buttonBounds[offset + 3]);

        float hoverTarget = contains(x, y, w, h, mouseX, mouseY) ? 1.0f : 0.0f;
        float hover = Mth.lerp(blend, this.buttonHover.get(index), hoverTarget);
        this.buttonHover.set(index, hover);
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }

        Color surface = lerp(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, EpsilonGuiTheme.PRIMARY_CONTAINER, 0.15f + hover * 0.5f);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, w, h,
                Math.max(0.0f, FIELD_RADIUS * scale), rgba(surface, 1.0f));

        Button button = this.buttons.get(index);
        String label = button.label() == null ? "" : button.label();
        String icon = iconFor(button);
        float iconWidth = icon.isEmpty() ? 0.0f : Math.max(0.0f, iconFont.getWidth(icon));
        float gap = icon.isEmpty() ? 0.0f : 4.0f * scale;
        float labelWidth = Math.max(0.0f, textFont.getWidth(label));
        float contentX = x + Math.max(0.0f, (w - iconWidth - gap - labelWidth) / 2.0f);
        int color = rgba(hover > 0.5f ? EpsilonGuiTheme.PRIMARY : EpsilonGuiTheme.TEXT_PRIMARY, 1.0f);
        if (!icon.isEmpty()) {
            float iconHeight = Math.max(1.0f, iconFont.getMetrics().height());
            GlHelper.drawText(icon, contentX, y + Math.max(0.0f, (h - iconHeight) / 2.0f),
                    iconFont, color);
        }
        float textHeight = Math.max(1.0f, textFont.getMetrics().height());
        GlHelper.drawText(label, contentX + iconWidth + gap,
                y + Math.max(0.0f, (h - textHeight) / 2.0f), textFont, color);
    }

    private Layout computeLayout(FontRenderer textFont, FontRenderer iconFont,
                                 float x, float y, float contentLeft, float scale) {
        int count = this.buttons.size();
        float[] buttonWidths = new float[count];
        float[] buttonXs = new float[count];
        float totalWidth = 0.0f;
        for (int i = 0; i < count; i++) {
            Button button = this.buttons.get(i);
            String icon = iconFor(button);
            String label = button.label() == null ? "" : button.label();
            float iconWidth = icon.isEmpty() ? 0.0f : Math.max(0.0f, iconFont.getWidth(icon));
            float gap = icon.isEmpty() ? 0.0f : 4.0f * scale;
            buttonWidths[i] = Math.max(44.0f * scale,
                    iconWidth + gap + Math.max(0.0f, textFont.getWidth(label)) + 18.0f * scale);
            totalWidth += buttonWidths[i];
        }
        if (count > 1) {
            totalWidth += BUTTON_GAP * scale * (count - 1);
        }

        float buttonAreaRight = x + this.boundsWidth - PADDING * scale;
        float buttonHeight = Math.min(FIELD_HEIGHT * scale,
                Math.max(16.0f * scale, this.boundsHeight - 8.0f * scale));
        float buttonY = y + Math.max(0.0f, (this.boundsHeight - buttonHeight) * 0.5f);
        float cursorX = buttonAreaRight - totalWidth;
        for (int i = 0; i < count; i++) {
            buttonXs[i] = cursorX;
            cursorX += buttonWidths[i] + BUTTON_GAP * scale;
        }

        float fieldHeight = Math.min(FIELD_HEIGHT * scale,
                Math.max(16.0f * scale, this.boundsHeight - 8.0f * scale));
        float fieldY = y + Math.max(0.0f, (this.boundsHeight - fieldHeight) * 0.5f);
        float fieldRight = buttonAreaRight - totalWidth - (count == 0 ? 0.0f : TITLE_GAP * 0.5f * scale);
        float fieldWidth = Math.max(0.0f, Math.min(220.0f * scale, fieldRight - contentLeft));
        return new Layout(contentLeft, fieldY, fieldWidth, fieldHeight,
                buttonXs, buttonWidths, buttonY, buttonHeight);
    }

    private static String iconFor(Button button) {
        String id = button.id() == null ? "" : button.id().toLowerCase(Locale.ROOT);
        if (id.contains("close") || id.contains("exit")) {
            return CLOSE_ICON;
        }
        if (id.contains("setting") || id.contains("config")) {
            return SETTINGS_ICON;
        }
        if (id.contains("search")) {
            return SEARCH_ICON;
        }
        return "";
    }

    private static int buttonOffset(int index) {
        return index * 4;
    }

    private void notifySearchChanged() {
        if (this.searchListener != null) {
            this.searchListener.accept(this.search.toString());
        }
    }

    private static boolean contains(float x, float y, float width, float height, double mouseX, double mouseY) {
        return width > 0.0f && height > 0.0f
                && mouseX >= x && mouseX <= x + width
                && mouseY >= y && mouseY <= y + height;
    }

    private static int rgba(Color color, float alpha) {
        int a = Math.round(color.getAlpha() * Mth.clamp(alpha, 0.0f, 1.0f));
        return a << 24 | color.getRed() << 16 | color.getGreen() << 8 | color.getBlue();
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                Mth.clamp(alpha, 0, 255));
    }

    private static Color lerp(Color from, Color to, float delta) {
        float t = Mth.clamp(delta, 0.0f, 1.0f);
        return new Color(
                (int) (from.getRed() + (to.getRed() - from.getRed()) * t),
                (int) (from.getGreen() + (to.getGreen() - from.getGreen()) * t),
                (int) (from.getBlue() + (to.getBlue() - from.getBlue()) * t),
                (int) (from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t));
    }

    private record Layout(float searchX, float searchY, float searchWidth, float searchHeight,
                          float[] buttonX, float[] buttonWidth, float buttonY, float buttonHeight) {
    }
}
