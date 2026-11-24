package shit.zen.gui.panel;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.modules.Category;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Renderer;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 {@code CategoryRailPanel} 的分类图标栏（1.20.1 实现）。
 *
 * <p>只显示 {@link Category#epsilonValues()} 中的四个分类；图标使用 Epsilon 的
 * icons.ttf（{@code FontPresets.epsilonIcons}），选中项以 PRIMARY 高亮并使用
 * PRIMARY_CONTAINER 卡片底，其余配色取 {@link EpsilonGuiTheme}。所有宽高、
 * 半径与插值结果均钳制为非负。
 */
public class CategoryBar extends ClientBase {

    /** MD3Theme.RAIL_COLLAPSED_WIDTH。 */
    private static final float RAIL_WIDTH = 42.0f;
    /** MD3Theme 的分类项尺寸：项高 34、步进 38、起始 Y 40。 */
    private static final float ITEM_HEIGHT = 34.0f;
    private static final float ITEM_SPACING = 38.0f;
    private static final float START_Y = 40.0f;
    private static final float ITEM_INSET = 5.0f;
    private static final float ICON_FONT_SIZE = 20.0f;
    private static final float ACCENT_WIDTH = 3.0f;
    private static final float ACCENT_INSET_Y = 7.0f;

    /** Epsilon 26.2 Category.icon（IconChars），对应 epsilon/icons.ttf。 */
    private static final Map<Category, String> CATEGORY_ICONS = new EnumMap<>(Category.class);

    static {
        CATEGORY_ICONS.put(Category.COMBAT, "\uF889");
        CATEGORY_ICONS.put(Category.PLAYER, "\uF0D3");
        CATEGORY_ICONS.put(Category.MOVEMENT, "\uE566");
        CATEGORY_ICONS.put(Category.RENDER, "\uE3AE");
    }

    private static final Category[] CATEGORIES = Category.epsilonValues();

    private final Map<Category, Float> hoverAnimations = new EnumMap<>(Category.class);
    private Category selectedCategory = Category.COMBAT;
    private Category hoveredCategory;
    private float selectionY = START_Y;
    private float boundsX;
    private float boundsY;
    private float boundsWidth;
    private float boundsHeight;

    public void render(GuiGraphics guiGraphics, int originX, int originY, int mouseX, int mouseY, float scale, float alpha) {
        if (guiGraphics == null) {
            return;
        }
        float safeScale = positiveScale(scale);
        float railWidth = dim(RAIL_WIDTH * safeScale);
        float railHeight = dim((START_Y + CATEGORIES.length * ITEM_SPACING + ITEM_INSET) * safeScale);
        this.boundsX = originX;
        this.boundsY = originY;
        this.boundsWidth = railWidth;
        this.boundsHeight = railHeight;

        this.updateHover(mouseX, mouseY, safeScale);
        this.advanceAnimations();

        Renderer.renderConsumer(drawContext -> {
            RenderUtil.drawRoundedRect(drawContext.getPoseStack(), boundsX, boundsY,
                    boundsWidth, boundsHeight, dim(EpsilonGuiTheme.PANEL_RADIUS * safeScale),
                    withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_LOW.getRGB(),
                            EpsilonGuiTheme.SURFACE_CONTAINER_LOW.getAlpha() * clamp01(alpha)));

            float itemX = boundsX + dim(ITEM_INSET * safeScale);
            float itemWidth = Math.max(0.0f, boundsWidth - dim(ITEM_INSET * 2.0f * safeScale));
            float itemHeight = dim(ITEM_HEIGHT * safeScale);

            // 选中态：PRIMARY_CONTAINER 底 + PRIMARY 竖条
            float selectedY = boundsY + dim(this.selectionY * safeScale);
            RenderUtil.drawRoundedRect(drawContext.getPoseStack(), itemX, selectedY,
                    itemWidth, itemHeight, dim(EpsilonGuiTheme.CARD_RADIUS * safeScale),
                    withAlpha(EpsilonGuiTheme.PRIMARY_CONTAINER.getRGB(),
                            EpsilonGuiTheme.PRIMARY_CONTAINER.getAlpha() * clamp01(alpha)));
            float accentHeight = Math.max(0.0f, itemHeight - dim(ACCENT_INSET_Y * 2.0f * safeScale));
            RenderUtil.drawFilledRect(drawContext.getPoseStack(), itemX,
                    selectedY + dim(ACCENT_INSET_Y * safeScale),
                    dim(ACCENT_WIDTH * safeScale), accentHeight,
                    withAlpha(EpsilonGuiTheme.PRIMARY.getRGB(), 255.0f * clamp01(alpha)));

            FontRenderer iconFont = FontPresets.epsilonIcons(fontSize(ICON_FONT_SIZE * safeScale));
            for (int i = 0; i < CATEGORIES.length; i++) {
                Category category = CATEGORIES[i];
                String icon = CATEGORY_ICONS.get(category);
                if (icon == null) {
                    continue;
                }
                float itemY = boundsY + dim((START_Y + i * ITEM_SPACING) * safeScale);
                boolean selected = category == this.selectedCategory;
                float hover = selected ? 0.0f : this.hoverAnimations.getOrDefault(category, 0.0f);

                if (hover > 0.01f) {
                    RenderUtil.drawRoundedRect(drawContext.getPoseStack(), itemX, itemY,
                            itemWidth, itemHeight, dim(EpsilonGuiTheme.CARD_RADIUS * safeScale),
                            withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH.getRGB(), 200.0f * hover * clamp01(alpha)));
                }

                float iconWidth = GlHelper.getStringWidth(icon, iconFont);
                float iconX = itemX + Math.max(0.0f, (itemWidth - iconWidth) * 0.5f);
                float iconY = itemY + Math.max(0.0f, (itemHeight - iconFont.getMetrics().height()) * 0.5f);
                int iconArgb = selected ? EpsilonGuiTheme.PRIMARY_ARGB
                        : lerpColor(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, EpsilonGuiTheme.TEXT_PRIMARY_ARGB, hover);
                GlHelper.drawText(icon, iconX, iconY, iconFont, applyAlpha(iconArgb, alpha));
            }
        });
    }

    public boolean onMouseClick(int originX, int originY, int mouseX, int mouseY, float scale) {
        float safeScale = positiveScale(scale);
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (this.categoryContains(originX, originY, i, mouseX, mouseY, safeScale)) {
                this.selectedCategory = CATEGORIES[i];
                return true;
            }
        }
        return false;
    }

    public Category getSelectedCategory() {
        return this.selectedCategory;
    }

    public void setSelectedCategory(Category category) {
        if (category == null || category == this.selectedCategory) {
            return;
        }
        this.selectedCategory = category;
    }

    public boolean isMouseOverAnyCategory(int originX, int originY, int mouseX, int mouseY, float scale) {
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (this.categoryContains(originX, originY, i, mouseX, mouseY, positiveScale(scale))) {
                return true;
            }
        }
        return false;
    }

    public int getTotalWidth(float scale) {
        return dimInt(RAIL_WIDTH * positiveScale(scale));
    }

    public int getCategoryHeight(float scale) {
        return dimInt(ITEM_HEIGHT * positiveScale(scale));
    }

    /** 是否仍有分类栏动画在进行（供宿主决定是否持续重绘）。 */
    public boolean hasActiveAnimations() {
        if (Math.abs(this.selectionY - this.selectionTargetY()) > 0.001f) {
            return true;
        }
        for (Category category : CATEGORIES) {
            float target = category == this.hoveredCategory ? 1.0f : 0.0f;
            if (Math.abs(this.hoverAnimations.getOrDefault(category, 0.0f) - target) > 0.001f) {
                return true;
            }
        }
        return false;
    }

    private void updateHover(int mouseX, int mouseY, float scale) {
        this.hoveredCategory = null;
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (this.categoryContains(this.boundsX, this.boundsY, i, mouseX, mouseY, scale)) {
                this.hoveredCategory = CATEGORIES[i];
                break;
            }
        }
    }

    private void advanceAnimations() {
        this.selectionY = approach(this.selectionY, this.selectionTargetY(), 0.25f);
        for (Category category : CATEGORIES) {
            float current = this.hoverAnimations.getOrDefault(category, 0.0f);
            float target = category == this.hoveredCategory ? 1.0f : 0.0f;
            this.hoverAnimations.put(category, clamp01(approach(current, target, 0.2f)));
        }
    }

    private float selectionTargetY() {
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (CATEGORIES[i] == this.selectedCategory) {
                return START_Y + i * ITEM_SPACING;
            }
        }
        return START_Y;
    }

    private boolean categoryContains(float originX, float originY, int index,
                                     int mouseX, int mouseY, float scale) {
        float itemX = originX + dim(ITEM_INSET * scale);
        float itemY = originY + dim((START_Y + index * ITEM_SPACING) * scale);
        float itemWidth = Math.max(0.0f, dim(RAIL_WIDTH * scale) - dim(ITEM_INSET * 2.0f * scale));
        float itemHeight = dim(ITEM_HEIGHT * scale);
        return mouseX >= itemX && mouseX <= itemX + itemWidth
                && mouseY >= itemY && mouseY <= itemY + itemHeight;
    }

    private static float approach(float current, float target, float factor) {
        float value = current + (target - current) * clamp01(factor);
        if (Math.abs(target - value) < 0.001f) {
            return target;
        }
        return value;
    }

    private static float positiveScale(float scale) {
        return Float.isFinite(scale) ? Math.max(0.0f, scale) : 0.0f;
    }

    private static float clamp01(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, Math.min(1.0f, value)) : 0.0f;
    }

    /** 非负的浮点尺寸。 */
    private static float dim(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
    }

    private static int dimInt(float value) {
        return (int) dim(value);
    }

    private static float fontSize(float value) {
        return Math.max(1.0f, dim(value));
    }

    private static int withAlpha(int argb, float alpha) {
        return withAlpha(argb, (int) (255.0f * clamp01(alpha)));
    }

    private static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0xFFFFFF);
    }

    private static int applyAlpha(int argb, float alpha) {
        int original = (argb >>> 24) & 0xFF;
        return withAlpha(argb, (int) (original * clamp01(alpha)));
    }

    private static int lerpColor(int from, int to, float t) {
        float progress = clamp01(t);
        float inverse = 1.0f - progress;
        int a = (int) (((from >>> 24) & 0xFF) * inverse + ((to >>> 24) & 0xFF) * progress);
        int r = (int) (((from >>> 16) & 0xFF) * inverse + ((to >>> 16) & 0xFF) * progress);
        int g = (int) (((from >>> 8) & 0xFF) * inverse + ((to >>> 8) & 0xFF) * progress);
        int b = (int) ((from & 0xFF) * inverse + (to & 0xFF) * progress);
        return a << 24 | r << 16 | g << 8 | b;
    }
}
