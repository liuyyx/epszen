package shit.zen.gui.newclickgui;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.NewClickGui;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.StencilHelper;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easings;
import shit.zen.utils.misc.CursorUtil;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderHelper;
import shit.zen.utils.render.RenderUtil;

/**
 * One MD3 card in the New ClickGui: a numbered header, a clipped module list
 * and a thin scroll bar. Dimensions are always clamped to non-negative values.
 */
public class CategoryPanel extends UIElement {

    public static final float WIDTH = Math.max(0.0f, EpsilonGuiTheme.PANEL_WIDTH);
    public static final float INNER_PADDING = Math.max(0.0f, EpsilonGuiTheme.INNER_PADDING);
    public static final float CONTENT_WIDTH = Math.max(0.0f, WIDTH - INNER_PADDING * 2.0f);
    public static final float HEADER_HEIGHT = 30.0f;

    public static final CustomFont FONT_TITLE = font(FontPresets.epsilonDefault(11.0f));
    public static final CustomFont FONT_BODY = font(FontPresets.epsilonDefault(10.0f));
    public static final CustomFont FONT_SMALL = font(FontPresets.epsilonDefault(9.0f));
    public static final CustomFont FONT_ICON = font(FontPresets.epsilonIcons(12.0f));

    private static final float HEADER_TOP = INNER_PADDING;
    private static final float CONTENT_TOP = HEADER_TOP + HEADER_HEIGHT + EpsilonGuiTheme.SECTION_GAP;
    private static final float MIN_PANEL_HEIGHT = Math.max(0.0f, CONTENT_TOP + 12.0f);
    private static final String ELLIPSIS = "...";

    private static final Map<Category, String> CATEGORY_ICONS = new HashMap<>();

    @Getter
    private final List<ModuleElement> moduleElements = new ArrayList<>();
    @Getter
    private final Category category;
    private final String indexLabel;
    private float posX;
    private float posY;
    private float panelHeight;
    @Getter @Setter
    private boolean isHovered;
    @Getter @Setter
    private boolean isDragging;
    @Getter @Setter
    private float dragOffsetX;
    @Getter @Setter
    private float dragOffsetY;
    @Getter @Setter
    private float scrollAmount;
    @Getter @Setter
    private float prevHeight;
    @Getter
    private final SmoothAnimationTimer scaleTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer scrollTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer tooltipTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer collapseTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer hoverTimer = new SmoothAnimationTimer();
    @Getter
    private final SmoothAnimationTimer focusTimer = new SmoothAnimationTimer();
    @Getter @Setter
    private SettingElement<?> hoveredSettingElement;
    @Getter @Setter
    private String tooltipText = "";
    @Getter @Setter
    private String tooltipText2 = "";
    @Getter @Setter
    private boolean isCollapsed;
    @Getter @Setter
    private boolean showTooltip;
    @Getter @Setter
    private float savedPosX;
    @Getter @Setter
    private float savedPosY;
    @Getter @Setter
    private float savedScrollAmount;
    @Getter @Setter
    private float savedHeight;

    public CategoryPanel(Category category) {
        this.category = category;
        this.indexLabel = indexLabel(category);
        this.resetModules();
    }

    private static String indexLabel(Category category) {
        Category[] categories = Category.epsilonValues();
        for (int i = 0; i < categories.length; i++) {
            if (categories[i] == category) {
                return String.format(Locale.ROOT, "%02d", i + 1);
            }
        }
        return "00";
    }

    private static CustomFont font(FontRenderer renderer) {
        CustomFont resolved = renderer.getFont();
        return resolved != null ? resolved : FontPresets.epsilonDefault(renderer.getSize()).getFont();
    }

    /** Clamps a preferred corner radius to the shortest side of a rectangle. */
    public static float radius(float preferred, float width, float height) {
        float shorter = Math.min(Math.max(0.0f, width), Math.max(0.0f, height));
        return Math.max(0.0f, Math.min(Math.max(0.0f, preferred), shorter / 2.0f));
    }

    private float initialHeight() {
        float rows = 0.0f;
        for (ModuleElement moduleElement : this.moduleElements) {
            rows += Math.max(0.0f, moduleElement.getHeight());
        }
        return Math.max(0.0f, CONTENT_TOP + rows + INNER_PADDING);
    }

    /** Rebuilds all rows from the module manager, dropping previous row state. */
    public void resetModules() {
        this.moduleElements.clear();
        for (Module module : ZenClient.getInstance().getModuleManager().getModulesByCategory(this.category)) {
            this.moduleElements.add(new ModuleElement(this, module));
        }
        this.panelHeight = initialHeight();
        this.scrollAmount = 0.0f;
    }

    /** Reuses existing rows so expansion and animation state survive a list change. */
    public void refreshModules() {
        Map<Module, ModuleElement> existing = new HashMap<>();
        for (ModuleElement moduleElement : this.moduleElements) {
            existing.put(moduleElement.getModule(), moduleElement);
        }
        this.moduleElements.clear();
        for (Module module : ZenClient.getInstance().getModuleManager().getModulesByCategory(this.category)) {
            ModuleElement moduleElement = existing.get(module);
            this.moduleElements.add(moduleElement != null ? moduleElement : new ModuleElement(this, module));
        }
        this.panelHeight = initialHeight();
    }

    @Override
    public void render(NewClickGui clickGui, GuiGraphics guiGraphics, PoseStack poseStack, int mouseX, int mouseY,
                       float alpha, float partialTicks) {
        this.isHovered = CursorUtil.isInBounds(mouseX, mouseY, this.posX, this.posY, WIDTH, this.panelHeight);
        if (this.isHovered) {
            NewClickGui.focusedPanel = this;
        }

        this.scaleTimer.animate(clickGui.isClosing() ? 0.0 : 1.0, 0.2, Easings.EASE_OUT_POW3);
        this.scaleTimer.tick();
        this.hoverTimer.animate(this.isHovered && !this.isDragging ? 1.0 : 0.0, 0.16, Easings.EASE_OUT_POW3);
        this.hoverTimer.tick();
        this.focusTimer.animate(NewClickGui.focusedPanel == this ? 1.0 : 0.0, 0.18, Easings.EASE_OUT_POW3);
        this.focusTimer.tick();
        this.collapseTimer.animate(this.isCollapsed ? 0.0 : 1.0, 0.18, Easings.EASE_OUT_POW3);
        this.collapseTimer.tick();
        if (!this.isCollapsed) {
            this.prevHeight = this.panelHeight;
        }

        float totalContentHeight = 0.0f;
        for (ModuleElement moduleElement : this.moduleElements) {
            totalContentHeight += Math.max(0.0f, moduleElement.getHeight());
        }
        float maxPanelHeight = Math.max(MIN_PANEL_HEIGHT, clickGui.height - 56.0f);
        this.panelHeight = Mth.clamp(CONTENT_TOP + totalContentHeight, MIN_PANEL_HEIGHT, maxPanelHeight);
        float contentHeight = contentHeight();
        float maxScroll = Math.max(0.0f, totalContentHeight - contentHeight);
        this.scrollAmount = Mth.clamp(this.scrollAmount, 0.0f, maxScroll);
        this.scrollTimer.animate(this.scrollAmount, 0.18, Easings.EASE_OUT_POW3);
        this.scrollTimer.tick();

        this.tooltipTimer.animate(this.showTooltip ? 1.0 : 0.0, 0.16, Easings.EASE_OUT_POW3);
        this.tooltipTimer.tick();

        if (this.isDragging) {
            float minX = NewClickGui.EDGE_MARGIN;
            float maxX = Math.max(minX, clickGui.width - WIDTH - NewClickGui.EDGE_MARGIN);
            float minY = NewClickGui.PANEL_TOP;
            float maxY = Math.max(minY, clickGui.height - this.panelHeight - NewClickGui.EDGE_MARGIN);
            this.posX = Mth.clamp((float) mouseX + this.dragOffsetX, minX, maxX);
            this.posY = Mth.clamp((float) mouseY + this.dragOffsetY, minY, maxY);
        }

        RenderHelper.pushScaleAround(poseStack, this.posX + WIDTH / 2.0f,
                this.posY + this.panelHeight / 2.0f, 0.99f + 0.01f * this.scaleTimer.getValueF());

        RenderUtil.drawShadow(poseStack, this.posX, this.posY, WIDTH, this.panelHeight,
                EpsilonGuiTheme.PANEL_SHADOW_BLUR / 2,
                ColorUtil.fromARGB(0, 0, 0, (int) (100.0f * alpha)));
        float panelRadius = radius(EpsilonGuiTheme.PANEL_RADIUS, WIDTH, this.panelHeight);
        RenderUtil.drawRoundedRect(poseStack, this.posX, this.posY, WIDTH, this.panelHeight, panelRadius,
                ColorUtil.withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, alpha * 0.85f));
        RenderUtil.drawRoundedRect(poseStack, this.posX + 1.0f, this.posY + 1.0f,
                Math.max(0.0f, WIDTH - 2.0f), Math.max(0.0f, this.panelHeight - 2.0f),
                radius(EpsilonGuiTheme.PANEL_RADIUS, WIDTH - 2.0f, this.panelHeight - 2.0f),
                ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_ARGB, alpha));

        drawHeader(poseStack, alpha);

        float contentX = contentX();
        float contentY = contentY();
        float contentRadius = radius(EpsilonGuiTheme.SECTION_RADIUS, CONTENT_WIDTH, contentHeight);
        RenderUtil.drawRoundedRect(poseStack, contentX, contentY, CONTENT_WIDTH, contentHeight, contentRadius,
                ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_DIM_ARGB, alpha * 0.92f));

        StencilHelper.beginWrite(false);
        RenderUtil.drawRoundedRect(poseStack, contentX, contentY, CONTENT_WIDTH, contentHeight, contentRadius, -1);
        StencilHelper.beginRead(true);
        float elementY = contentY - Mth.clamp(this.scrollTimer.getValueF(), 0.0f, maxScroll);
        for (ModuleElement moduleElement : this.moduleElements) {
            moduleElement.setX(contentX);
            moduleElement.setY(elementY);
            moduleElement.render(clickGui, guiGraphics, poseStack, mouseX, mouseY, alpha, partialTicks);
            elementY += Math.max(0.0f, moduleElement.getHeight());
        }
        StencilHelper.end();

        if (maxScroll > 0.0f) {
            drawScrollBar(poseStack, contentX, contentY, contentHeight, totalContentHeight, maxScroll, alpha);
        }
        drawTooltip(poseStack, mouseX, mouseY, alpha);
        RenderHelper.popPose(poseStack);
    }

    private void drawHeader(PoseStack poseStack, float alpha) {
        float headerX = this.posX + INNER_PADDING;
        float headerY = this.posY + HEADER_TOP;
        float focusAmount = Mth.clamp(this.focusTimer.getValueF(), 0.0f, 1.0f);
        float hoverAmount = Mth.clamp(this.hoverTimer.getValueF(), 0.0f, 1.0f);
        int headerColor = blend(EpsilonGuiTheme.SURFACE_CONTAINER_LOW_ARGB,
                EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, 0.25f + 0.5f * hoverAmount);
        RenderUtil.drawRoundedRect(poseStack, headerX, headerY, CONTENT_WIDTH, HEADER_HEIGHT,
                radius(EpsilonGuiTheme.SECTION_RADIUS, CONTENT_WIDTH, HEADER_HEIGHT),
                ColorUtil.withAlpha(headerColor, alpha));
        if (focusAmount > 0.01f) {
            RenderUtil.drawRoundedRect(poseStack, headerX, headerY, CONTENT_WIDTH, HEADER_HEIGHT,
                    radius(EpsilonGuiTheme.SECTION_RADIUS, CONTENT_WIDTH, HEADER_HEIGHT),
                    ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.13f * focusAmount));
        }

        float accentHeight = Math.max(0.0f, HEADER_HEIGHT - 10.0f);
        RenderUtil.drawRoundedRect(poseStack, headerX + 2.0f,
                headerY + (HEADER_HEIGHT - accentHeight) / 2.0f, 2.0f, accentHeight, 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB,
                        alpha * Math.max(0.22f, focusAmount)));

        float textY = headerY + Math.max(0.0f, (HEADER_HEIGHT - FONT_BODY.getFontHeight()) / 2.0f);
        FONT_SMALL.drawString(poseStack, this.indexLabel, headerX + 7.0f, textY + 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.9f));

        String icon = CATEGORY_ICONS.get(this.category);
        if (icon != null) {
            FONT_ICON.drawString(poseStack, icon, headerX + 23.0f,
                    headerY + Math.max(0.0f, (HEADER_HEIGHT - FONT_ICON.getFontHeight()) / 2.0f),
                    ColorUtil.withAlpha(blend(EpsilonGuiTheme.TEXT_MUTED_ARGB,
                            EpsilonGuiTheme.PRIMARY_ARGB, focusAmount), alpha * 0.95f));
        }

        String count = String.valueOf(this.moduleElements.size());
        float countWidth = Math.max(0.0f, FONT_SMALL.getStringWidth(count));
        float titleLeft = headerX + 38.0f;
        float titleRight = headerX + CONTENT_WIDTH - 6.0f - countWidth - 4.0f;
        String title = fit(FONT_TITLE, this.category.displayName, Math.max(0.0f, titleRight - titleLeft));
        FONT_TITLE.drawString(poseStack, title, titleLeft,
                headerY + Math.max(0.0f, (HEADER_HEIGHT - FONT_TITLE.getFontHeight()) / 2.0f),
                ColorUtil.withAlpha(blend(EpsilonGuiTheme.TEXT_PRIMARY_ARGB,
                        EpsilonGuiTheme.PRIMARY_ARGB, focusAmount), alpha));
        FONT_SMALL.drawString(poseStack, count, headerX + CONTENT_WIDTH - 6.0f - countWidth, textY + 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB, alpha * 0.9f));

        RenderUtil.drawFilledRect(poseStack, headerX + 3.0f, headerY + HEADER_HEIGHT - 1.0f,
                Math.max(0.0f, CONTENT_WIDTH - 6.0f), 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, alpha * 0.9f));
    }

    private void drawScrollBar(PoseStack poseStack, float contentX, float contentY, float contentHeight,
                               float totalContentHeight, float maxScroll, float alpha) {
        float trackHeight = Math.max(0.0f, contentHeight - 8.0f);
        if (trackHeight <= 0.0f) {
            return;
        }
        float thumbHeight = Mth.clamp(contentHeight * contentHeight / Math.max(1.0f, totalContentHeight),
                Math.min(18.0f, trackHeight), trackHeight);
        float progress = maxScroll > 0.0f ? Mth.clamp(this.scrollAmount / maxScroll, 0.0f, 1.0f) : 0.0f;
        float thumbY = contentY + 4.0f + (trackHeight - thumbHeight) * progress;
        float trackX = contentX + CONTENT_WIDTH - 3.0f;
        RenderUtil.drawRoundedRect(poseStack, trackX, contentY + 4.0f, 2.0f, trackHeight, 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB, alpha * 0.22f));
        RenderUtil.drawRoundedRect(poseStack, trackX, thumbY, 2.0f, thumbHeight, 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.8f));
    }

    private void drawTooltip(PoseStack poseStack, int mouseX, int mouseY, float alpha) {
        float tooltipAmount = Mth.clamp(this.tooltipTimer.getValueF(), 0.0f, 1.0f);
        if (tooltipAmount <= 0.0f || this.tooltipText.isEmpty()) {
            return;
        }
        String text = fit(FONT_BODY, this.tooltipText, 220.0f);
        float width = Math.max(0.0f, FONT_BODY.getStringWidth(text) + 12.0f);
        float height = Math.max(0.0f, FONT_BODY.getFontHeight() + 8.0f);
        float x = (float) mouseX + 8.0f;
        float y = (float) mouseY + 8.0f;
        RenderUtil.drawShadow(poseStack, x, y, width, height, 8,
                ColorUtil.fromARGB(0, 0, 0, (int) (90.0f * alpha * tooltipAmount)));
        RenderUtil.drawRoundedRect(poseStack, x, y, width, height, radius(EpsilonGuiTheme.CARD_RADIUS, width, height),
                ColorUtil.withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, alpha * tooltipAmount));
        RenderUtil.drawRoundedRect(poseStack, x + 1.0f, y + 1.0f, Math.max(0.0f, width - 2.0f),
                Math.max(0.0f, height - 2.0f), radius(EpsilonGuiTheme.CARD_RADIUS, width - 2.0f, height - 2.0f),
                ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, alpha * tooltipAmount));
        FONT_BODY.drawString(poseStack, text, x + 6.0f, y + 4.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha * tooltipAmount));
    }

    private float contentX() {
        return this.posX + INNER_PADDING;
    }

    private float contentY() {
        return this.posY + CONTENT_TOP;
    }

    private float contentHeight() {
        return Math.max(0.0f, this.panelHeight - CONTENT_TOP - INNER_PADDING);
    }

    @Override
    public void reset() {
        this.isDragging = false;
        this.isHovered = false;
        this.dragOffsetX = 0.0f;
        this.dragOffsetY = 0.0f;
        this.scrollAmount = 0.0f;
        this.showTooltip = false;
        this.hoveredSettingElement = null;
        this.tooltipText = "";
        this.tooltipText2 = "";
        this.isCollapsed = false;
        this.prevHeight = 0.0f;
        this.scaleTimer.setFromValue(0.0);
        this.scaleTimer.setCurrentValue(0.0);
        this.scrollTimer.setFromValue(0.0);
        this.scrollTimer.setCurrentValue(0.0);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.isHovered) {
            return false;
        }
        float headerY = this.posY + HEADER_TOP;
        if (CursorUtil.isInBounds((float) mouseX, (float) mouseY, this.posX, headerY, WIDTH, HEADER_HEIGHT)) {
            this.isDragging = true;
            this.dragOffsetX = this.posX - (float) mouseX;
            this.dragOffsetY = this.posY - (float) mouseY;
            return true;
        }
        if (CursorUtil.isInBounds((float) mouseX, (float) mouseY, contentX(), contentY(),
                CONTENT_WIDTH, contentHeight())) {
            for (ModuleElement moduleElement : this.moduleElements) {
                if (moduleElement.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        for (ModuleElement moduleElement : this.moduleElements) {
            if (moduleElement.mouseReleased(mouseX, mouseY, button)) {
                return true;
            }
        }
        this.isDragging = false;
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        if (!this.isHovered) {
            return false;
        }
        this.scrollAmount = Math.max(0.0f, this.scrollAmount - (float) scrollDelta * 34.0f);
        return true;
    }

    /** Shared 26x16 MD3 switch with an animated handle. */
    public static void drawSwitch(PoseStack poseStack, float x, float y, float progress, float alpha) {
        float amount = Mth.clamp(progress, 0.0f, 1.0f);
        float width = Math.max(0.0f, EpsilonGuiTheme.SWITCH_WIDTH);
        float height = Math.max(0.0f, EpsilonGuiTheme.SWITCH_HEIGHT);
        float trackRadius = radius(height / 2.0f, width, height);
        int track = blend(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST_ARGB, EpsilonGuiTheme.PRIMARY_ARGB, amount);
        if (amount < 0.99f) {
            RenderUtil.drawRoundedRect(poseStack, x - 0.5f, y - 0.5f, width + 1.0f, height + 1.0f,
                    radius(height / 2.0f + 0.5f, width + 1.0f, height + 1.0f),
                    ColorUtil.withAlpha(EpsilonGuiTheme.OUTLINE_ARGB, alpha * 0.7f * (1.0f - amount)));
        }
        RenderUtil.drawRoundedRect(poseStack, x, y, width, height, trackRadius, ColorUtil.withAlpha(track, alpha));
        float handleSize = Math.max(0.0f, EpsilonGuiTheme.SWITCH_HANDLE_OFF
                + (EpsilonGuiTheme.SWITCH_HANDLE_ON - EpsilonGuiTheme.SWITCH_HANDLE_OFF) * amount);
        float inset = 4.0f - 2.0f * amount;
        int knob = blend(EpsilonGuiTheme.OUTLINE_ARGB, EpsilonGuiTheme.ON_PRIMARY_ARGB, amount);
        RenderUtil.drawRoundedRect(poseStack, x + inset, y + (height - handleSize) / 2.0f,
                handleSize, handleSize, radius(handleSize / 2.0f, handleSize, handleSize),
                ColorUtil.withAlpha(knob, alpha));
    }

    /** ARGB lerp used by the MD3 state layers. */
    public static int blend(int from, int to, float progress) {
        float t = Mth.clamp(progress, 0.0f, 1.0f);
        int r = Math.round(ColorUtil.getRed(from) + (ColorUtil.getRed(to) - ColorUtil.getRed(from)) * t);
        int g = Math.round(ColorUtil.getGreen(from) + (ColorUtil.getGreen(to) - ColorUtil.getGreen(from)) * t);
        int b = Math.round(ColorUtil.getBlue(from) + (ColorUtil.getBlue(to) - ColorUtil.getBlue(from)) * t);
        int a = Math.round(ColorUtil.getAlpha(from) + (ColorUtil.getAlpha(to) - ColorUtil.getAlpha(from)) * t);
        return ColorUtil.fromARGB(r, g, b, a);
    }

    /** Truncates a label with an ellipsis so no MD3 card ever overflows its slot. */
    public static String fit(CustomFont font, String text, float maxWidth) {
        float limit = Math.max(0.0f, maxWidth);
        if (font.getStringWidth(text) <= limit) {
            return text;
        }
        int length = text.length();
        while (length > 0 && font.getStringWidth(text.substring(0, length) + ELLIPSIS) > limit) {
            length--;
        }
        return text.substring(0, length) + ELLIPSIS;
    }

    @Override
    public float getX() {
        return this.posX;
    }

    @Override
    public float getY() {
        return this.posY;
    }

    @Override
    public float getHeight() {
        return this.panelHeight;
    }

    @Override
    public void setX(float x) {
        this.posX = x;
    }

    @Override
    public void setY(float y) {
        this.posY = y;
    }

    @Override
    public void setHeight(float height) {
        this.panelHeight = Math.max(0.0f, height);
    }

    static {
        CATEGORY_ICONS.put(Category.COMBAT, "\uE074");
        CATEGORY_ICONS.put(Category.MOVEMENT, "\uE511");
        CATEGORY_ICONS.put(Category.PLAYER, "\uE7FD");
        CATEGORY_ICONS.put(Category.RENDER, "\uE8F4");
    }
}
