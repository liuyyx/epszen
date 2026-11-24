package shit.zen.epsilon.gui.popup;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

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

/**
 * Epsilon 26.2 {@code StringListSelectPopup} 的 1.20.1 重写。
 *
 * <p>单行输入框兼作搜索与新增：输入时过滤列表，回车把文本加入列表；每行带
 * 上移/下移/删除按钮，列表可滚动并支持单选与多选。配色取 {@link EpsilonGuiTheme}，
 * 字体取 {@code FontPresets.epsilonDefault}，卡片圆角 9、阴影 alpha112/blur14、
 * 背景 rgba(0,0,0,50) scrim；所有派生宽高与半径均非负。</p>
 */
public final class EpsilonStringListPopup {

    public static final float DEFAULT_WIDTH = 210.0f;
    public static final float DEFAULT_HEIGHT = 224.0f;

    private static final Color SHADOW = new Color(0, 0, 0, EpsilonGuiTheme.POPUP_SHADOW_ALPHA);
    private static final float PADDING = 8.0f;
    private static final float TITLE_HEIGHT = 18.0f;
    private static final float INPUT_HEIGHT = 18.0f;
    private static final float ROW_HEIGHT = 18.0f;
    private static final float ROW_GAP = 2.0f;
    private static final float ROW_PITCH = ROW_HEIGHT + ROW_GAP;
    private static final float ACTION_WIDTH = 14.0f;
    private static final float ACTION_GAP = 3.0f;
    private static final float SCROLLBAR_WIDTH = 4.0f;
    private static final float SCROLLBAR_GUTTER = SCROLLBAR_WIDTH + 1.0f;
    private static final float MIN_THUMB_HEIGHT = 12.0f;
    private static final float SCROLL_STEP = 24.0f;
    private static final float SCROLL_DECAY = 0.86f;
    private static final float OPEN_OFFSET = 6.0f;
    private static final float SHADOW_OFFSET_Y = 2.0f;
    private static final long OPEN_ANIMATION_MS = 160L;
    private static final int MAX_QUERY_LENGTH = 64;

    private static final FontRenderer TITLE_FONT = FontPresets.epsilonDefault(13.0f);
    private static final FontRenderer SUMMARY_FONT = FontPresets.epsilonDefault(9.0f);
    private static final FontRenderer INPUT_FONT = FontPresets.epsilonDefault(11.0f);
    private static final FontRenderer ROW_FONT = FontPresets.epsilonDefault(11.0f);
    private static final FontRenderer ACTION_FONT = FontPresets.epsilonDefault(10.0f);

    private final List<String> options = new ArrayList<>();
    private final LinkedHashSet<String> selectedValues = new LinkedHashSet<>();
    private final List<Integer> visible = new ArrayList<>();

    private int[] hitIndex = new int[0];
    private float[] hitX = new float[0];
    private float[] hitY = new float[0];
    private float[] hitW = new float[0];
    private float[] hitH = new float[0];
    private int hitCount;

    private String title = "Select";
    private String query = "";
    private boolean multiSelect;
    private boolean open;
    private boolean inputFocused;
    private boolean draggingScrollbar;
    private float openProgress;
    private long openStartTime;

    private float boundsX;
    private float boundsY;
    private float boundsWidth;
    private float boundsHeight;
    private float cardY;

    private float viewportX;
    private float viewportY;
    private float viewportWidth;
    private float viewportHeight;
    private float contentHeight;
    private float maxScroll;
    private float scroll;
    private float scrollTarget;
    private float scrollVelocity;
    private float thumbHeight;

    private int focusedIndex = -1;
    private String hoveredRemove;
    private String hoveredMoveUp;
    private String hoveredMoveDown;

    private Consumer<List<String>> selectionListener;
    private Consumer<String> addListener;
    private Consumer<String> removeListener;
    private BiConsumer<String, Integer> moveListener;
    private Runnable closeListener;

    public EpsilonStringListPopup() {
        this(DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public EpsilonStringListPopup(float width, float height) {
        this.boundsWidth = Math.max(0.0f, width);
        this.boundsHeight = Math.max(0.0f, height);
        this.cardY = this.boundsY;
    }

    // ---------------------------------------------------------------------
    // Content / selection
    // ---------------------------------------------------------------------

    public void setOptions(List<String> values) {
        this.options.clear();
        if (values != null) {
            for (String value : values) {
                this.options.add(value == null ? "" : value);
            }
        }
        this.selectedValues.removeIf(value -> !this.options.contains(value));
        if (this.focusedIndex >= this.options.size()) {
            this.focusedIndex = this.options.isEmpty() ? -1 : this.options.size() - 1;
        }
        resetScroll();
        rebuildVisible();
    }

    public void setOptions(String... values) {
        setOptions(values == null ? null : Arrays.asList(values));
    }

    public List<String> getOptions() {
        return new ArrayList<>(this.options);
    }

    public void setMultiSelect(boolean multiSelect) {
        if (this.multiSelect == multiSelect) {
            return;
        }
        this.multiSelect = multiSelect;
        if (!multiSelect && this.selectedValues.size() > 1) {
            String first = firstSelected();
            this.selectedValues.clear();
            if (first != null) {
                this.selectedValues.add(first);
            }
            notifySelection();
        }
    }

    public boolean isMultiSelect() {
        return this.multiSelect;
    }

    public void setSelectedIndex(int index) {
        this.selectedValues.clear();
        if (index >= 0 && index < this.options.size()) {
            this.selectedValues.add(this.options.get(index));
        }
        this.focusedIndex = index;
        ensureVisible(index);
        notifySelection();
    }

    public int getSelectedIndex() {
        List<String> values = getSelectedValues();
        return values.isEmpty() ? -1 : this.options.indexOf(values.get(0));
    }

    public void setSelectedValues(Collection<String> values) {
        this.selectedValues.clear();
        if (values != null) {
            for (String value : values) {
                if (value != null && this.options.contains(value)) {
                    this.selectedValues.add(value);
                }
            }
        }
        if (!this.multiSelect && this.selectedValues.size() > 1) {
            String first = this.selectedValues.iterator().next();
            this.selectedValues.clear();
            this.selectedValues.add(first);
        }
        notifySelection();
    }

    public List<String> getSelectedValues() {
        List<String> result = new ArrayList<>();
        for (String option : this.options) {
            if (this.selectedValues.contains(option)) {
                result.add(option);
            }
        }
        return result;
    }

    public void setSelectionListener(Consumer<List<String>> listener) {
        this.selectionListener = listener;
    }

    /** 新增回调；未设置时直接修改本地选项列表。 */
    public void setAddListener(Consumer<String> listener) {
        this.addListener = listener;
    }

    /** 删除回调；未设置时直接修改本地选项列表。 */
    public void setRemoveListener(Consumer<String> listener) {
        this.removeListener = listener;
    }

    /** 排序回调，offset 为 -1（上移）或 1（下移）。 */
    public void setMoveListener(BiConsumer<String, Integer> listener) {
        this.moveListener = listener;
    }

    public void setCloseListener(Runnable listener) {
        this.closeListener = listener;
    }

    public void setTitle(String title) {
        this.title = title == null ? "" : title;
    }

    /** 设置搜索关键字；空串表示显示全部条目。 */
    public void setQuery(String query) {
        this.query = truncateQuery(query);
        resetScroll();
        rebuildVisible();
    }

    public String getQuery() {
        return this.query;
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    public void open() {
        this.open = true;
        this.openStartTime = System.nanoTime();
        this.openProgress = 0.0f;
        this.inputFocused = true;
        this.draggingScrollbar = false;
        this.hitCount = 0;
        resetScroll();
        rebuildVisible();
        this.focusedIndex = getSelectedIndex();
        if (this.focusedIndex < 0 && !this.visible.isEmpty()) {
            this.focusedIndex = this.visible.get(0);
        }
    }

    public void close() {
        if (!this.open) {
            return;
        }
        this.open = false;
        this.hitCount = 0;
        this.draggingScrollbar = false;
        if (this.closeListener != null) {
            this.closeListener.run();
        }
    }

    public boolean isOpen() {
        return this.open;
    }

    public boolean containsMouse(double mouseX, double mouseY) {
        return contains(this.boundsX, this.cardY, this.boundsWidth, this.boundsHeight, mouseX, mouseY);
    }

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    public void render(GuiGraphics guiGraphics, float x, float y, float width, float height,
                       int mouseX, int mouseY, float partialTick) {
        if (guiGraphics == null) {
            return;
        }
        this.boundsX = x;
        this.boundsY = y;
        this.boundsWidth = Math.max(0.0f, width);
        this.boundsHeight = Math.max(0.0f, height);
        this.hitCount = 0;
        if (!this.open) {
            return;
        }

        float frameBlend = Mth.clamp(partialTick * 0.35f, 0.05f, 1.0f);
        float elapsed = (System.nanoTime() - this.openStartTime) / 1_000_000.0f;
        float t = Mth.clamp(elapsed / (float) OPEN_ANIMATION_MS, 0.0f, 1.0f);
        float inverse = 1.0f - t;
        this.openProgress = 1.0f - inverse * inverse * inverse;
        final float progress = this.openProgress;
        this.cardY = this.boundsY - (1.0f - progress) * OPEN_OFFSET;
        updateLayout(frameBlend);

        Renderer.render(guiGraphics, context -> {
            float screenWidth = Math.max(0.0f, Minecraft.getInstance().getWindow().getGuiScaledWidth());
            float screenHeight = Math.max(0.0f, Minecraft.getInstance().getWindow().getGuiScaledHeight());
            fillRect(context, 0.0f, 0.0f, screenWidth, screenHeight, EpsilonGuiTheme.SCRIM, progress);
            context.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(this.boundsX, this.cardY,
                            this.boundsWidth, this.boundsHeight, cardRadius(this.boundsWidth, this.boundsHeight)),
                    0.0f, SHADOW_OFFSET_Y, EpsilonGuiTheme.POPUP_SHADOW_BLUR, 0.0f, rgba(SHADOW, progress));
            roundRect(context, new Rect(this.boundsX, this.cardY, this.boundsWidth, this.boundsHeight),
                    EpsilonGuiTheme.CARD_RADIUS, EpsilonGuiTheme.SURFACE_CONTAINER_LOW, progress);

            float titleY = this.cardY + (TITLE_HEIGHT - TITLE_FONT.getMetrics().capHeight()) * 0.5f;
            text(context, this.title, this.boundsX + PADDING, titleY, TITLE_FONT, EpsilonGuiTheme.TEXT_PRIMARY, progress);

            String summary = this.options.size() + " entries";
            float summaryWidth = GlHelper.getStringWidth(summary, SUMMARY_FONT);
            text(context, summary, Math.max(this.boundsX + PADDING,
                            this.boundsX + this.boundsWidth - PADDING - summaryWidth),
                    titleY + (TITLE_FONT.getMetrics().capHeight() - SUMMARY_FONT.getMetrics().capHeight()) * 0.5f,
                    SUMMARY_FONT, EpsilonGuiTheme.TEXT_MUTED, progress);

            drawInput(context, progress);

            if (this.viewportWidth <= 0.0f || this.viewportHeight <= 0.0f) {
                return;
            }
            context.save();
            context.clipRect(Rectangle.ofXYWH(this.viewportX, this.viewportY,
                    this.viewportWidth, this.viewportHeight), true);
            try {
                if (this.visible.isEmpty()) {
                    String empty = this.options.isEmpty() ? "No entries" : "No matches";
                    float textWidth = GlHelper.getStringWidth(empty, ROW_FONT);
                    text(context, empty, this.viewportX + Math.max(0.0f, (this.viewportWidth - textWidth) * 0.5f),
                            this.viewportY + Math.max(0.0f, (this.viewportHeight - ROW_FONT.getMetrics().capHeight()) * 0.5f),
                            ROW_FONT, EpsilonGuiTheme.TEXT_MUTED, progress);
                } else {
                    drawRows(context, mouseX, mouseY, progress);
                }
            } finally {
                context.restore();
            }

            drawScrollbar(context, progress);
        });
    }

    private void drawInput(DrawContext context, float progress) {
        Rect input = inputBounds(this.cardY);
        Color field = this.inputFocused ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH : EpsilonGuiTheme.SURFACE_CONTAINER;
        roundRect(context, input, EpsilonGuiTheme.INPUT_RADIUS, field, progress);
        if (this.inputFocused) {
            roundRect(context, new Rect(input.x, input.bottom() - 1.0f, input.width, 1.0f),
                    0.0f, EpsilonGuiTheme.PRIMARY, progress);
        }
        String placeholder = this.query.isEmpty() ? "Search / add entry" : this.query;
        Color textColor = this.query.isEmpty() ? EpsilonGuiTheme.TEXT_MUTED : EpsilonGuiTheme.TEXT_PRIMARY;
        float textY = input.y + Math.max(0.0f, (input.height - INPUT_FONT.getMetrics().capHeight()) * 0.5f);
        text(context, trimToWidth(placeholder, INPUT_FONT, input.width - 12.0f),
                input.x + 6.0f, textY, INPUT_FONT, textColor, progress);
        if (this.inputFocused && !this.query.isEmpty()) {
            float caretX = input.x + 6.0f
                    + Math.min(input.width - 8.0f, GlHelper.getStringWidth(this.query, INPUT_FONT));
            fillRect(context, caretX, input.y + 2.0f, 1.0f, Math.max(0.0f, input.height - 4.0f),
                    EpsilonGuiTheme.PRIMARY, progress);
        }
    }

    private void drawRows(DrawContext context, int mouseX, int mouseY, float progress) {
        this.hoveredRemove = null;
        this.hoveredMoveUp = null;
        this.hoveredMoveDown = null;
        float rowWidth = this.maxScroll > 0.0f
                ? Math.max(0.0f, this.viewportWidth - SCROLLBAR_GUTTER) : this.viewportWidth;

        for (int row = 0; row < this.visible.size(); row++) {
            int index = this.visible.get(row);
            String entry = this.options.get(index);
            float rowY = this.viewportY + row * ROW_PITCH - this.scroll;
            if (rowY + ROW_HEIGHT < this.viewportY || rowY > this.viewportY + this.viewportHeight) {
                continue;
            }
            Rect rowBounds = new Rect(this.viewportX, rowY, rowWidth, ROW_HEIGHT);
            boolean hovered = rowBounds.contains(mouseX, mouseY);
            boolean selected = isSelectedAt(index);

            Rect up = actionBounds(rowBounds, 2);
            Rect down = actionBounds(rowBounds, 1);
            Rect remove = actionBounds(rowBounds, 0);
            boolean upHovered = hovered && index > 0 && up.contains(mouseX, mouseY);
            boolean downHovered = hovered && index < this.options.size() - 1 && down.contains(mouseX, mouseY);
            boolean removeHovered = hovered && remove.contains(mouseX, mouseY);
            if (upHovered) this.hoveredMoveUp = entry;
            if (downHovered) this.hoveredMoveDown = entry;
            if (removeHovered) this.hoveredRemove = entry;

            Color background = selected
                    ? lerp(EpsilonGuiTheme.PRIMARY_CONTAINER, EpsilonGuiTheme.PRIMARY,
                            hovered ? 0.26f : 0.08f)
                    : (hovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST : EpsilonGuiTheme.SURFACE_CONTAINER);
            roundRect(context, rowBounds, EpsilonGuiTheme.CONTROL_RADIUS, background, progress);
            if (selected) {
                fillRect(context, rowBounds.x + 1.0f, rowY + 3.0f, 2.0f,
                        Math.max(0.0f, ROW_HEIGHT - 6.0f), EpsilonGuiTheme.PRIMARY, progress);
            }
            if (index == this.focusedIndex) {
                fillRect(context, rowBounds.x + 1.0f, rowY, Math.max(0.0f, rowWidth - 2.0f), 1.0f,
                        EpsilonGuiTheme.OUTLINE_SOFT, progress);
                fillRect(context, rowBounds.x + 1.0f, rowY + ROW_HEIGHT - 1.0f,
                        Math.max(0.0f, rowWidth - 2.0f), 1.0f, EpsilonGuiTheme.OUTLINE_SOFT, progress);
            }

            float labelX = rowBounds.x + 8.0f;
            if (this.multiSelect) {
                float boxX = rowBounds.x + 7.0f;
                float boxY = rowY + (ROW_HEIGHT - 10.0f) * 0.5f;
                roundRect(context, new Rect(boxX, boxY, 10.0f, 10.0f), 3.0f,
                        EpsilonGuiTheme.OUTLINE, progress);
                roundRect(context, new Rect(boxX + 1.0f, boxY + 1.0f, 8.0f, 8.0f), 2.0f,
                        selected ? EpsilonGuiTheme.PRIMARY : EpsilonGuiTheme.SURFACE_CONTAINER_LOW, progress);
                labelX = boxX + 15.0f;
            }

            float actionArea = ACTION_WIDTH * 3.0f + ACTION_GAP * 2.0f;
            String label = trimToWidth(entry, ROW_FONT,
                    Math.max(0.0f, rowBounds.right() - actionArea - 8.0f - labelX));
            Color textColor = selected ? EpsilonGuiTheme.PRIMARY
                    : hovered ? EpsilonGuiTheme.TEXT_PRIMARY : EpsilonGuiTheme.TEXT_SECONDARY;
            text(context, label, labelX, rowY + Math.max(0.0f, (ROW_HEIGHT - ROW_FONT.getMetrics().capHeight()) * 0.5f),
                    ROW_FONT, textColor, progress);

            drawAction(context, up, "\u2191", index > 0, upHovered, progress);
            drawAction(context, down, "\u2193", index < this.options.size() - 1, downHovered, progress);
            drawAction(context, remove, "-", true, removeHovered, progress);

            recordHit(index, rowBounds.x, rowY, rowWidth, ROW_HEIGHT);
        }
    }

    private Rect actionBounds(Rect row, int indexFromRight) {
        float x = row.right() - 6.0f - ACTION_WIDTH - indexFromRight * (ACTION_WIDTH + ACTION_GAP);
        return new Rect(x, row.y + 2.0f, ACTION_WIDTH, Math.max(0.0f, row.height - 4.0f));
    }

    private void drawAction(DrawContext context, Rect bounds, String label, boolean enabled,
                            boolean hovered, float progress) {
        if (enabled && hovered) {
            roundRect(context, bounds, 4.0f, EpsilonGuiTheme.withAlpha(
                    EpsilonGuiTheme.ON_SECONDARY_CONTAINER, 34), progress);
        }
        Color color = enabled ? EpsilonGuiTheme.ON_SECONDARY_CONTAINER
                : EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.ON_SECONDARY_CONTAINER, 80);
        float width = GlHelper.getStringWidth(label, ACTION_FONT);
        text(context, label, bounds.x + Math.max(0.0f, (bounds.width - width) * 0.5f),
                bounds.y + Math.max(0.0f, (bounds.height - ACTION_FONT.getMetrics().capHeight()) * 0.5f),
                ACTION_FONT, color, progress);
    }

    private void drawScrollbar(DrawContext context, float progress) {
        if (this.maxScroll <= 0.0f || this.viewportHeight <= 0.0f) {
            return;
        }
        float trackX = this.viewportX + this.viewportWidth - SCROLLBAR_WIDTH;
        float thumbY = this.viewportY + (this.viewportHeight - this.thumbHeight)
                * (this.scroll / this.maxScroll);
        roundRect(context, new Rect(trackX, this.viewportY, SCROLLBAR_WIDTH, this.viewportHeight),
                SCROLLBAR_WIDTH * 0.5f, EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 166), progress);
        roundRect(context, new Rect(trackX, thumbY, SCROLLBAR_WIDTH, this.thumbHeight),
                SCROLLBAR_WIDTH * 0.5f, EpsilonGuiTheme.PRIMARY, progress);
    }

    // ---------------------------------------------------------------------
    // Input
    // ---------------------------------------------------------------------

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.open || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (!containsMouse(mouseX, mouseY)) {
            close();
            return true;
        }
        this.inputFocused = inputBounds(this.cardY).contains(mouseX, mouseY);
        if (this.inputFocused) {
            return true;
        }
        if (this.maxScroll > 0.0f && contains(scrollTrackX(), this.viewportY,
                SCROLLBAR_WIDTH, this.viewportHeight, mouseX, mouseY)) {
            this.draggingScrollbar = true;
            applyTrackDrag(mouseY);
            return true;
        }
        if (this.hoveredMoveUp != null) {
            moveEntry(this.hoveredMoveUp, -1);
            return true;
        }
        if (this.hoveredMoveDown != null) {
            moveEntry(this.hoveredMoveDown, 1);
            return true;
        }
        if (this.hoveredRemove != null) {
            removeEntry(this.hoveredRemove);
            return true;
        }
        for (int i = 0; i < this.hitCount; i++) {
            if (contains(this.hitX[i], this.hitY[i], this.hitW[i], this.hitH[i], mouseX, mouseY)) {
                selectAt(this.hitIndex[i]);
                return true;
            }
        }
        return true;
    }

    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!this.draggingScrollbar) {
            return false;
        }
        this.draggingScrollbar = false;
        return true;
    }

    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (!this.draggingScrollbar) {
            return false;
        }
        applyTrackDrag(mouseY);
        return true;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (!this.open || this.maxScroll <= 0.0f
                || !contains(this.viewportX, this.viewportY, this.viewportWidth, this.viewportHeight, mouseX, mouseY)) {
            return false;
        }
        this.scrollVelocity -= (float) deltaY * SCROLL_STEP;
        return true;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.open) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (!this.query.isBlank()) {
                addEntry(this.query);
            } else if (this.focusedIndex >= 0) {
                selectAt(this.focusedIndex);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (!this.query.isEmpty()) {
                this.query = this.query.substring(0, this.query.length() - 1);
                rebuildVisible();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            this.query = "";
            resetScroll();
            rebuildVisible();
            return true;
        }
        if (this.visible.isEmpty()) {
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
                setFocusedIndex(this.visible.get(0));
                return true;
            case GLFW.GLFW_KEY_END:
                setFocusedIndex(this.visible.get(this.visible.size() - 1));
                return true;
            default:
                return false;
        }
    }

    public boolean charTyped(char codePoint, int modifiers) {
        if (!this.open || this.query.length() >= MAX_QUERY_LENGTH || codePoint < ' ') {
            return false;
        }
        this.query += codePoint;
        this.inputFocused = true;
        resetScroll();
        rebuildVisible();
        return true;
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private void rebuildVisible() {
        this.visible.clear();
        String needle = this.query.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < this.options.size(); i++) {
            if (needle.isEmpty() || this.options.get(i).toLowerCase(Locale.ROOT).contains(needle)) {
                this.visible.add(i);
            }
        }
        if (!this.visible.contains(this.focusedIndex)) {
            this.focusedIndex = this.visible.isEmpty() ? -1 : this.visible.get(0);
        }
    }

    private boolean isSelectedAt(int index) {
        if (index < 0 || index >= this.options.size()) {
            return false;
        }
        String option = this.options.get(index);
        return this.multiSelect ? this.selectedValues.contains(option) : Objects.equals(option, firstSelected());
    }

    private String firstSelected() {
        for (String option : this.options) {
            if (this.selectedValues.contains(option)) {
                return option;
            }
        }
        return null;
    }

    private void selectAt(int index) {
        if (index < 0 || index >= this.options.size()) {
            return;
        }
        String option = this.options.get(index);
        if (this.multiSelect) {
            if (!this.selectedValues.add(option)) {
                this.selectedValues.remove(option);
            }
        } else {
            this.selectedValues.clear();
            this.selectedValues.add(option);
        }
        this.focusedIndex = index;
        notifySelection();
    }

    private void addEntry(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (this.addListener != null) {
            this.addListener.accept(trimmed);
        }
        if (!this.options.contains(trimmed)) {
            this.options.add(trimmed);
        }
        this.query = "";
        resetScroll();
        rebuildVisible();
        setFocusedIndex(this.options.indexOf(trimmed));
    }

    private void removeEntry(String value) {
        if (value == null) {
            return;
        }
        if (this.removeListener != null) {
            this.removeListener.accept(value);
        }
        this.options.remove(value);
        this.selectedValues.remove(value);
        resetScroll();
        rebuildVisible();
        notifySelection();
    }

    private void moveEntry(String value, int offset) {
        int index = this.options.indexOf(value);
        int target = index + offset;
        if (index < 0 || target < 0 || target >= this.options.size()) {
            return;
        }
        String entry = this.options.remove(index);
        this.options.add(target, entry);
        if (this.moveListener != null) {
            this.moveListener.accept(value, offset);
        }
        rebuildVisible();
        setFocusedIndex(target);
    }

    private void notifySelection() {
        if (this.selectionListener != null) {
            this.selectionListener.accept(getSelectedValues());
        }
    }

    private void moveFocus(int delta) {
        int position = this.visible.indexOf(this.focusedIndex);
        if (position < 0) {
            position = delta > 0 ? -1 : this.visible.size();
        }
        int next = Mth.clamp(position + delta, 0, this.visible.size() - 1);
        setFocusedIndex(this.visible.get(next));
    }

    private void setFocusedIndex(int index) {
        if (index < 0 || index >= this.options.size()) {
            this.focusedIndex = -1;
            return;
        }
        this.focusedIndex = index;
        ensureVisible(index);
    }

    /** 把指定选项滚动进可视区域。 */
    public void ensureVisible(int index) {
        int position = this.visible.indexOf(index);
        if (position < 0 || this.viewportHeight <= 0.0f) {
            return;
        }
        float top = position * ROW_PITCH;
        float bottom = top + ROW_HEIGHT;
        if (top < this.scrollTarget) {
            this.scrollTarget = top;
        } else if (bottom > this.scrollTarget + this.viewportHeight) {
            this.scrollTarget = bottom - this.viewportHeight;
        }
        this.scrollTarget = Mth.clamp(this.scrollTarget, 0.0f, this.maxScroll);
    }

    private void updateLayout(float blend) {
        this.viewportX = this.boundsX + PADDING;
        this.viewportY = this.cardY + TITLE_HEIGHT + INPUT_HEIGHT + 14.0f;
        this.viewportWidth = Math.max(0.0f, this.boundsWidth - PADDING * 2.0f);
        this.viewportHeight = Math.max(0.0f,
                this.cardY + this.boundsHeight - PADDING - this.viewportY);

        this.contentHeight = this.visible.size() * ROW_PITCH;
        this.maxScroll = Math.max(0.0f, this.contentHeight - this.viewportHeight);
        this.scrollTarget = Mth.clamp(this.scrollTarget, 0.0f, this.maxScroll);
        if (Math.abs(this.scrollVelocity) > 0.01f) {
            float next = Mth.clamp(this.scroll + this.scrollVelocity * blend, 0.0f, this.maxScroll);
            this.scrollVelocity *= SCROLL_DECAY;
            if (Math.abs(this.scrollVelocity) < 0.3f) {
                this.scrollVelocity = 0.0f;
            }
            this.scroll = next;
        } else {
            this.scroll = Mth.lerp(blend, this.scroll, this.scrollTarget);
        }
        if (Math.abs(this.scrollTarget - this.scroll) < 0.05f) {
            this.scroll = this.scrollTarget;
        }
        this.scroll = Mth.clamp(this.scroll, 0.0f, this.maxScroll);

        this.thumbHeight = this.maxScroll <= 0.0f || this.contentHeight <= 0.0f
                ? this.viewportHeight
                : Mth.clamp(this.viewportHeight * this.viewportHeight / this.contentHeight,
                        Math.min(MIN_THUMB_HEIGHT, this.viewportHeight), this.viewportHeight);
    }

    private void resetScroll() {
        this.scroll = 0.0f;
        this.scrollTarget = 0.0f;
        this.scrollVelocity = 0.0f;
    }

    private float scrollTrackX() {
        return this.viewportX + this.viewportWidth - SCROLLBAR_WIDTH;
    }

    private void applyTrackDrag(double mouseY) {
        if (this.maxScroll <= 0.0f || this.viewportHeight <= this.thumbHeight) {
            resetScroll();
            return;
        }
        float usable = this.viewportHeight - this.thumbHeight;
        float fraction = (float) ((mouseY - this.viewportY - this.thumbHeight * 0.5f) / usable);
        this.scroll = Mth.clamp(fraction, 0.0f, 1.0f) * this.maxScroll;
        this.scrollTarget = this.scroll;
        this.scrollVelocity = 0.0f;
    }

    private Rect inputBounds(float popupY) {
        return new Rect(this.boundsX + PADDING, popupY + TITLE_HEIGHT + 2.0f,
                this.boundsWidth - PADDING * 2.0f, INPUT_HEIGHT);
    }

    private void recordHit(int index, float x, float y, float width, float height) {
        if (this.hitCount == this.hitIndex.length) {
            int capacity = Math.max(4, this.hitIndex.length * 2);
            this.hitIndex = Arrays.copyOf(this.hitIndex, capacity);
            this.hitX = Arrays.copyOf(this.hitX, capacity);
            this.hitY = Arrays.copyOf(this.hitY, capacity);
            this.hitW = Arrays.copyOf(this.hitW, capacity);
            this.hitH = Arrays.copyOf(this.hitH, capacity);
        }
        this.hitIndex[this.hitCount] = index;
        this.hitX[this.hitCount] = x;
        this.hitY[this.hitCount] = y;
        this.hitW[this.hitCount] = width;
        this.hitH[this.hitCount] = height;
        this.hitCount++;
    }

    private static String truncateQuery(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= MAX_QUERY_LENGTH ? value : value.substring(0, MAX_QUERY_LENGTH);
    }

    private static String trimToWidth(String value, FontRenderer font, float maxWidth) {
        if (value == null || value.isEmpty() || maxWidth <= 0.0f) {
            return "";
        }
        if (GlHelper.getStringWidth(value, font) <= maxWidth) {
            return value;
        }
        String ellipsis = "...";
        if (GlHelper.getStringWidth(ellipsis, font) > maxWidth) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        float used = 0.0f;
        for (int i = 0; i < value.length(); i++) {
            float width = GlHelper.getStringWidth(String.valueOf(value.charAt(i)), font);
            if (used + width > maxWidth - GlHelper.getStringWidth(ellipsis, font)) {
                break;
            }
            builder.append(value.charAt(i));
            used += width;
        }
        return builder.append(ellipsis).toString();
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

    private static boolean contains(float x, float y, float width, float height, double px, double py) {
        return px >= x && px <= x + Math.max(0.0f, width)
                && py >= y && py <= y + Math.max(0.0f, height);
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
