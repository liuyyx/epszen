package shit.zen.epsilon.gui.view;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.manager.ModuleManager;
import shit.zen.modules.Category;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;

/**
 * Epsilon 26.2 {@code gui/panel/view/CategoryRailPanel} 的 1.20.1 实现。
 *
 * <p>折叠宽 42、展开宽 120；顶部汉堡按钮切换展开状态，分类项显示源工程对应的
 * 图标、名称与模块数，选中项以 SECONDARY_CONTAINER 作底、PRIMARY 作左侧指示条。
 * 只显示 {@link Category#epsilonValues()} 的四个分类，底部为客户端设置入口。</p>
 *
 * <p>状态自持，由父界面通过 render / mouseClicked 驱动；getAnimatedWidth()
 * 返回当前动画宽度供布局使用。所有绘制宽高与圆角均钳制为非负。</p>
 */
public class EpsilonCategoryRail {

    public static final float COLLAPSED_WIDTH = EpsilonGuiTheme.RAIL_COLLAPSED_WIDTH;
    public static final float EXPANDED_WIDTH = EpsilonGuiTheme.RAIL_EXPANDED_WIDTH;

    private static final float ITEM_HEIGHT = 34.0f;
    private static final float ITEM_SPACING = 38.0f;
    private static final float START_Y = 40.0f;
    private static final float ITEM_INSET = 5.0f;
    private static final float MENU_BUTTON_SIZE = 28.0f;
    private static final float MENU_BUTTON_INSET = 4.0f;
    private static final float RAIL_ICON_X_OFFSET = 2.0f;
    private static final float HEADER_TEXT_X = 38.0f;
    private static final float HEADER_TITLE_Y = 7.0f;

    private static final String HEADER_TITLE = "EPSILON";
    private static final String HEADER_SUBTITLE = "26.2";
    private static final String SETTINGS_ICON = "\uE8B8";
    private static final String SETTINGS_LABEL = "Client Settings";

    /** 与源 IconChars / Category 逐项对应：COMBAT/PLAYER/MOVEMENT/RENDER。 */
    private static final Map<Category, String> CATEGORY_ICONS = Map.of(
            Category.COMBAT, "\uF889",
            Category.PLAYER, "\uF0D3",
            Category.MOVEMENT, "\uE566",
            Category.RENDER, "\uE3AE");

    private boolean expanded = false;
    private Category selectedCategory = Category.COMBAT;
    private boolean clientSettingMode = false;

    private float expandProgress = 0.0f;
    private float menuHover;
    private float settingsHover;
    private final Map<Category, Float> categoryHover = new HashMap<>();
    private float selectionY = START_Y;

    private Category hoveredCategory;
    private boolean menuButtonHovered;
    private boolean settingsButtonHovered;

    private float boundsX;
    private float boundsY;
    private float boundsWidth;
    private float boundsHeight;
    private boolean hasBounds;

    private Consumer<Category> selectionListener;

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean expanded) {
        this.expanded = expanded;
    }

    public void toggleExpanded() {
        this.expanded = !this.expanded;
    }

    public Category getSelectedCategory() {
        return selectedCategory;
    }

    public void setSelectedCategory(Category category) {
        if (category == null || category == this.selectedCategory) {
            return;
        }
        this.selectedCategory = category;
        this.clientSettingMode = false;
        if (selectionListener != null) {
            selectionListener.accept(category);
        }
    }

    public boolean isClientSettingMode() {
        return clientSettingMode;
    }

    public void setClientSettingMode(boolean clientSettingMode) {
        this.clientSettingMode = clientSettingMode;
    }

    public void setSelectionListener(Consumer<Category> selectionListener) {
        this.selectionListener = selectionListener;
    }

    /** 返回当前动画宽度，可用于父界面提前布局。 */
    public float getAnimatedWidth() {
        return COLLAPSED_WIDTH + (EXPANDED_WIDTH - COLLAPSED_WIDTH) * expandProgress;
    }

    /** 是否仍有动画在进行。 */
    public boolean hasActiveAnimations() {
        if (Math.abs(expandProgress - (expanded ? 1.0f : 0.0f)) > 0.001f) {
            return true;
        }
        if (Math.abs(menuHover - (menuButtonHovered ? 1.0f : 0.0f)) > 0.001f) {
            return true;
        }
        if (Math.abs(settingsHover - (settingsButtonHovered ? 1.0f : 0.0f)) > 0.001f) {
            return true;
        }
        if (Math.abs(selectionY - computeSelectionTargetY()) > 0.001f) {
            return true;
        }
        for (Category category : Category.epsilonValues()) {
            float target = category == hoveredCategory ? 1.0f : 0.0f;
            if (Math.abs(categoryHover.getOrDefault(category, 0.0f) - target) > 0.001f) {
                return true;
            }
        }
        return false;
    }

    /** 渲染分类栏；x/y/height 均钳制为非负值。 */
    public void render(GuiGraphics guiGraphics, float x, float y, float height, int mouseX, int mouseY) {
        this.boundsX = x;
        this.boundsY = y;
        this.boundsHeight = Math.max(0.0f, height);
        this.boundsWidth = Math.max(0.0f, getAnimatedWidth());
        this.hasBounds = true;

        updateHover(mouseX, mouseY);
        advanceAnimations();
        this.boundsWidth = Math.max(0.0f, getAnimatedWidth());

        draw(guiGraphics);
    }

    /** 处理左键点击；返回 true 表示事件已被本组件消费。 */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !hasBounds) {
            return false;
        }
        float mx = (float) mouseX;
        float my = (float) mouseY;

        if (contains(getMenuButtonX(), getMenuButtonY(), MENU_BUTTON_SIZE, MENU_BUTTON_SIZE, mx, my)) {
            toggleExpanded();
            return true;
        }

        float itemY = boundsY + START_Y;
        for (Category category : Category.epsilonValues()) {
            if (contains(boundsX + ITEM_INSET, itemY, getItemWidth(), ITEM_HEIGHT, mx, my)) {
                setClientSettingMode(false);
                setSelectedCategory(category);
                return true;
            }
            itemY += ITEM_SPACING;
        }

        if (contains(boundsX + ITEM_INSET, boundsY + getSettingsButtonY(),
                getItemWidth(), ITEM_HEIGHT, mx, my)) {
            setClientSettingMode(true);
            return true;
        }
        return false;
    }

    /** 鼠标是否位于分类栏矩形内。 */
    public boolean isMouseOver(double mouseX, double mouseY) {
        return hasBounds && contains(boundsX, boundsY, boundsWidth, boundsHeight, (float) mouseX, (float) mouseY);
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    private void draw(GuiGraphics guiGraphics) {
        Renderer.render(guiGraphics, ctx -> {
            float bx = boundsX;
            float by = boundsY;
            float bw = Math.max(0.0f, boundsWidth);
            float bh = Math.max(0.0f, boundsHeight);
            if (bw <= 0.0f || bh <= 0.0f) {
                return;
            }
            float content = clamp01(expandProgress);
            float radius = Math.max(0.0f, Math.min(EpsilonGuiTheme.PANEL_RADIUS, Math.min(bw, bh) / 2.0f));

            FontRenderer titleFont = FontPresets.epsilonCinzel(13.0f);
            FontRenderer subtitleFont = FontPresets.epsilonDefault(9.0f);
            FontRenderer iconFont = FontPresets.epsilonIcons(20.0f);
            FontRenderer labelFont = FontPresets.epsilonDefault(11.0f);
            FontRenderer countFont = FontPresets.epsilonDefault(10.0f);

            GlHelper.drawRoundedRect(bx, by, bw, bh, radius,
                    paint(EpsilonGuiTheme.SURFACE_CONTAINER_LOW_ARGB));

            drawMenuButton(bx, by);
            drawHeader(bx, by, bw, content, titleFont, subtitleFont);

            // 选中态：SECONDARY_CONTAINER 底 + PRIMARY 左侧指示条。
            float selectedY = by + selectionY;
            float itemWidth = getItemWidth();
            if (itemWidth > 0.0f) {
                float cardRadius = Math.max(0.0f, Math.min(EpsilonGuiTheme.CARD_RADIUS,
                        Math.min(itemWidth, ITEM_HEIGHT) / 2.0f));
                GlHelper.drawRoundedRect(bx + ITEM_INSET, selectedY, itemWidth, ITEM_HEIGHT,
                        cardRadius, paint(EpsilonGuiTheme.SECONDARY_CONTAINER_ARGB));
                float barHeight = Math.max(0.0f, ITEM_HEIGHT - 14.0f);
                if (barHeight > 0.0f) {
                    GlHelper.drawRoundedRect(bx + ITEM_INSET, selectedY + 7.0f, 3.0f, barHeight,
                            1.5f, paint(EpsilonGuiTheme.PRIMARY_ARGB));
                }
            }

            float itemY = by + START_Y;
            for (Category category : Category.epsilonValues()) {
                boolean selected = !clientSettingMode && category == selectedCategory;
                drawCategoryItem(bx, itemY, bw, category, selected, content,
                        iconFont, labelFont, countFont);
                itemY += ITEM_SPACING;
            }

            drawSettingsItem(bx, by, bw, bh, content, iconFont, labelFont);
        });
    }

    private void drawMenuButton(float bx, float by) {
        float mx = bx + MENU_BUTTON_INSET + RAIL_ICON_X_OFFSET;
        float my = by + MENU_BUTTON_INSET;
        int bg = lerpColor(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, 0),
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, clamp01(menuHover));
        float radius = Math.max(0.0f, Math.min(12.0f, MENU_BUTTON_SIZE / 2.0f));
        GlHelper.drawRoundedRect(mx, my, MENU_BUTTON_SIZE, MENU_BUTTON_SIZE, radius, paint(bg));

        float glyphWidth = 12.0f;
        float glyphHeight = 10.0f;
        float gx = mx + (MENU_BUTTON_SIZE - glyphWidth) / 2.0f;
        float gy = my + (MENU_BUTTON_SIZE - glyphHeight) / 2.0f;
        int lineColor = EpsilonGuiTheme.TEXT_PRIMARY_ARGB;
        GlHelper.drawRect(gx, gy, glyphWidth, 1.6f, paint(lineColor));
        GlHelper.drawRect(gx, gy + 4.0f, glyphWidth, 1.6f, paint(lineColor));
        GlHelper.drawRect(gx, gy + 8.0f, glyphWidth, 1.6f, paint(lineColor));
    }

    private void drawHeader(float bx, float by, float bw, float content,
                            FontRenderer titleFont, FontRenderer subtitleFont) {
        if (content <= 0.02f || bw <= HEADER_TEXT_X + 4.0f) {
            return;
        }
        float titleX = bx + HEADER_TEXT_X + (1.0f - content) * 8.0f;
        float titleY = by + HEADER_TITLE_Y;
        int titleAlpha = Math.round(255.0f * content);
        GlHelper.drawText(HEADER_TITLE, titleX, titleY, titleFont,
                withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, titleAlpha));

        float titleHeight = Math.max(1.0f, titleFont.getMetrics().height());
        float subtitleY = titleY + titleHeight + 3.0f;
        float subtitleHeight = Math.max(1.0f, subtitleFont.getMetrics().height());
        GlHelper.drawText(HEADER_SUBTITLE, bx + HEADER_TEXT_X + (1.0f - content) * 10.0f,
                subtitleY, subtitleFont,
                withAlpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, Math.round(210.0f * content)));

        float dividerY = subtitleY + subtitleHeight + 4.0f;
        float dividerWidth = Math.max(0.0f, (bw - 14.0f) * content);
        if (dividerWidth <= 0.0f) {
            return;
        }
        float dividerX = bx + 7.0f + (1.0f - content) * 6.0f;
        GlHelper.drawRect(dividerX, dividerY, dividerWidth, 1.0f,
                paint(withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, Math.round(120.0f * content))));
        GlHelper.drawRect(dividerX, dividerY, Math.min(18.0f, dividerWidth), 1.0f,
                paint(withAlpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, Math.round(52.0f * content))));
    }

    private void drawCategoryItem(float bx, float itemY, float bw, Category category, boolean selected,
                                  float content, FontRenderer iconFont, FontRenderer labelFont,
                                  FontRenderer countFont) {
        float itemWidth = getItemWidth();
        if (itemWidth <= 0.0f) {
            return;
        }
        float hover = clamp01(categoryHover.getOrDefault(category, 0.0f));
        if (hover > 0.01f && !selected) {
            float radius = Math.max(0.0f, Math.min(EpsilonGuiTheme.CARD_RADIUS,
                    Math.min(itemWidth, ITEM_HEIGHT) / 2.0f));
            GlHelper.drawRoundedRect(bx + ITEM_INSET, itemY, itemWidth, ITEM_HEIGHT, radius,
                    paint(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, Math.round(200.0f * hover))));
        }

        String icon = CATEGORY_ICONS.get(category);
        if (icon == null) {
            return;
        }
        float iconCenterX = getMenuButtonX() + MENU_BUTTON_SIZE / 2.0f;
        float iconWidth = Math.max(0.0f, GlHelper.getStringWidth(icon, iconFont));
        float iconHeight = Math.max(1.0f, iconFont.getMetrics().height());
        float iconX = iconCenterX - iconWidth / 2.0f;
        float iconY = itemY + Math.max(0.0f, (ITEM_HEIGHT - iconHeight) / 2.0f);
        int iconColor = selected ? EpsilonGuiTheme.PRIMARY_ARGB
                : lerpColor(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, EpsilonGuiTheme.TEXT_PRIMARY_ARGB, hover);
        GlHelper.drawText(icon, iconX, iconY, iconFont, iconColor);

        if (content <= 0.02f || bw <= HEADER_TEXT_X + 8.0f) {
            return;
        }
        float offset = (1.0f - content) * 5.0f;
        int labelColor = selected ? EpsilonGuiTheme.ON_SECONDARY_CONTAINER_ARGB : EpsilonGuiTheme.TEXT_PRIMARY_ARGB;
        float labelHeight = Math.max(1.0f, labelFont.getMetrics().height());
        float labelY = itemY + Math.max(0.0f, (ITEM_HEIGHT - labelHeight) / 2.0f);
        GlHelper.drawText(category.displayName, bx + HEADER_TEXT_X + offset, labelY, labelFont,
                withAlpha(labelColor, Math.round(255.0f * content)));

        String count = Integer.toString(getCategoryCount(category));
        float countWidth = Math.max(0.0f, GlHelper.getStringWidth(count, countFont));
        float countHeight = Math.max(1.0f, countFont.getMetrics().height());
        float countY = itemY + Math.max(0.0f, (ITEM_HEIGHT - countHeight) / 2.0f);
        int countColor = selected ? EpsilonGuiTheme.ON_SECONDARY_CONTAINER_ARGB : EpsilonGuiTheme.TEXT_SECONDARY_ARGB;
        GlHelper.drawText(count, bx + bw - 12.0f - countWidth, countY, countFont,
                withAlpha(countColor, Math.round(220.0f * content)));
    }

    private void drawSettingsItem(float bx, float by, float bw, float bh, float content,
                                  FontRenderer iconFont, FontRenderer labelFont) {
        float sy = by + getSettingsButtonY(bh);
        float hover = clamp01(settingsHover);
        boolean selected = clientSettingMode;

        float itemWidth = getItemWidth();
        if (itemWidth > 0.0f && hover > 0.01f && !selected) {
            float radius = Math.max(0.0f, Math.min(EpsilonGuiTheme.CARD_RADIUS,
                    Math.min(itemWidth, ITEM_HEIGHT) / 2.0f));
            GlHelper.drawRoundedRect(bx + ITEM_INSET, sy, itemWidth, ITEM_HEIGHT, radius,
                    paint(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, Math.round(200.0f * hover))));
        }

        float iconCenterX = getMenuButtonX() + MENU_BUTTON_SIZE / 2.0f;
        float iconWidth = Math.max(0.0f, GlHelper.getStringWidth(SETTINGS_ICON, iconFont));
        float iconHeight = Math.max(1.0f, iconFont.getMetrics().height());
        float iconY = sy + Math.max(0.0f, (ITEM_HEIGHT - iconHeight) / 2.0f);
        int iconColor = selected ? EpsilonGuiTheme.PRIMARY_ARGB
                : lerpColor(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, EpsilonGuiTheme.TEXT_PRIMARY_ARGB, hover);
        GlHelper.drawText(SETTINGS_ICON, iconCenterX - iconWidth / 2.0f, iconY, iconFont, iconColor);

        if (content <= 0.02f || bw <= HEADER_TEXT_X + 8.0f) {
            return;
        }
        int labelColor = selected ? EpsilonGuiTheme.ON_SECONDARY_CONTAINER_ARGB : EpsilonGuiTheme.TEXT_PRIMARY_ARGB;
        float labelHeight = Math.max(1.0f, labelFont.getMetrics().height());
        float labelY = sy + Math.max(0.0f, (ITEM_HEIGHT - labelHeight) / 2.0f);
        GlHelper.drawText(SETTINGS_LABEL, bx + HEADER_TEXT_X + (1.0f - content) * 5.0f,
                labelY, labelFont, withAlpha(labelColor, Math.round(255.0f * content)));
    }

    // ------------------------------------------------------------------
    // 输入与动画
    // ------------------------------------------------------------------

    private void updateHover(int mouseX, int mouseY) {
        menuButtonHovered = contains(getMenuButtonX(), getMenuButtonY(),
                MENU_BUTTON_SIZE, MENU_BUTTON_SIZE, mouseX, mouseY);
        settingsButtonHovered = contains(boundsX + ITEM_INSET, boundsY + getSettingsButtonY(),
                getItemWidth(), ITEM_HEIGHT, mouseX, mouseY);

        hoveredCategory = null;
        float itemY = boundsY + START_Y;
        for (Category category : Category.epsilonValues()) {
            if (contains(boundsX + ITEM_INSET, itemY, getItemWidth(), ITEM_HEIGHT, mouseX, mouseY)) {
                hoveredCategory = category;
                break;
            }
            itemY += ITEM_SPACING;
        }
    }

    private void advanceAnimations() {
        expandProgress = approach(expandProgress, expanded ? 1.0f : 0.0f, 0.18f);
        menuHover = approach(menuHover, menuButtonHovered ? 1.0f : 0.0f, 0.2f);
        settingsHover = approach(settingsHover, settingsButtonHovered ? 1.0f : 0.0f, 0.2f);
        selectionY = approach(selectionY, computeSelectionTargetY(), 0.25f);
        for (Category category : Category.epsilonValues()) {
            float current = categoryHover.getOrDefault(category, 0.0f);
            categoryHover.put(category, approach(current, category == hoveredCategory ? 1.0f : 0.0f, 0.2f));
        }
    }

    private float computeSelectionTargetY() {
        if (clientSettingMode) {
            return getSettingsButtonY();
        }
        float y = START_Y;
        for (Category category : Category.epsilonValues()) {
            if (category == selectedCategory) {
                return y;
            }
            y += ITEM_SPACING;
        }
        return START_Y;
    }

    private static float approach(float current, float target, float factor) {
        float value = current + (target - current) * factor;
        return Math.abs(target - value) < 0.001f ? target : value;
    }

    private static float clamp01(float value) {
        return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
    }

    // ------------------------------------------------------------------
    // 几何与颜色工具
    // ------------------------------------------------------------------

    private float getMenuButtonX() {
        return boundsX + MENU_BUTTON_INSET + RAIL_ICON_X_OFFSET;
    }

    private float getMenuButtonY() {
        return boundsY + MENU_BUTTON_INSET;
    }

    private float getItemWidth() {
        return Math.max(0.0f, boundsWidth - ITEM_INSET * 2.0f);
    }

    private float getSettingsButtonY() {
        return getSettingsButtonY(boundsHeight);
    }

    private float getSettingsButtonY(float height) {
        return Math.max(0.0f, height - ITEM_HEIGHT - 5.0f);
    }

    private static boolean contains(float x, float y, float width, float height, float px, float py) {
        return width > 0.0f && height > 0.0f
                && px >= x && px <= x + width
                && py >= y && py <= y + height;
    }

    private static int getCategoryCount(Category category) {
        if (ZenClient.instance == null || ZenClient.instance.getModuleManager() == null) {
            return 0;
        }
        ModuleManager manager = ZenClient.instance.getModuleManager();
        return manager.getModulesByCategory(category).size();
    }

    private static Paint paint(int argb) {
        return new Paint().setColor(argb);
    }

    private static int withAlpha(int argb, int alpha) {
        return argb & 0x00FFFFFF | Math.max(0, Math.min(255, alpha)) << 24;
    }

    private static int lerpColor(int from, int to, float t) {
        float inv = 1.0f - clamp01(t);
        int a = (int) (((from >>> 24) & 0xFF) * inv + ((to >>> 24) & 0xFF) * clamp01(t));
        int r = (int) (((from >>> 16) & 0xFF) * inv + ((to >>> 16) & 0xFF) * clamp01(t));
        int g = (int) (((from >>> 8) & 0xFF) * inv + ((to >>> 8) & 0xFF) * clamp01(t));
        int b = (int) ((from & 0xFF) * inv + (to & 0xFF) * clamp01(t));
        return a << 24 | r << 16 | g << 8 | b;
    }
}
