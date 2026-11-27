package shit.zen.gui.panel;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.PanelClickGui;
import shit.zen.gui.panel.setting.SettingRenderer;
import shit.zen.gui.panel.setting.SettingRendererRegistry;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 gui/panel/view/ModuleDetailPanel + gui/panel/component/SettingRow
 * 的 1.20.1 实现：标题 + 36px 头部卡（键位、绑定模式提示、模块开关）+ MD3 圆角
 * 设置行卡片、惯性滚动与 2.5px 滚动条。设置控件始终由 {@link SettingRendererRegistry}
 * 绘制，输入亦由它分发。
 */
public class SettingsPanel extends ClientBase {

    public enum AnimationState { NONE, FADE_IN, FADE_OUT, SWITCHING }

    // 颜色在每次绘制时从 EpsilonGuiTheme 读取，applyPreset 后即时生效。
    private static int surfaceDim() { return EpsilonGuiTheme.SURFACE_DIM_ARGB; }
    private static int surfaceContainer() { return EpsilonGuiTheme.SURFACE_CONTAINER_ARGB; }
    private static int surfaceContainerHigh() { return EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB; }
    private static int surfaceContainerHighest() { return EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST_ARGB; }
    private static int primary() { return EpsilonGuiTheme.PRIMARY_ARGB; }
    private static int onPrimary() { return EpsilonGuiTheme.ON_PRIMARY_ARGB; }
    private static int onSecondaryContainer() { return EpsilonGuiTheme.ON_SECONDARY_CONTAINER_ARGB; }
    private static int outline() { return EpsilonGuiTheme.OUTLINE_ARGB; }
    private static int textPrimary() { return EpsilonGuiTheme.TEXT_PRIMARY_ARGB; }
    private static int textSecondary() { return EpsilonGuiTheme.TEXT_SECONDARY_ARGB; }
    private static int textMuted() { return EpsilonGuiTheme.TEXT_MUTED_ARGB; }
    private static int scrollbarIdle() { return EpsilonGuiTheme.OUTLINE_SOFT_ARGB; }
    private static int scrollbarThumb() { return EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.PRIMARY, 190).getRGB(); }

    // 尺寸：源 SettingRow 的行高/圆角/inset 与 ModuleDetailPanel 的视口/滚动条规则。
    private static final float SECTION_RADIUS = EpsilonGuiTheme.SECTION_RADIUS;
    private static final float CARD_RADIUS = EpsilonGuiTheme.CARD_RADIUS;
    private static final float ROW_HEIGHT = 28.0f;
    private static final float ROW_GAP = EpsilonGuiTheme.ROW_GAP;
    private static final float ROW_CONTENT_INSET = 5.0f;
    private static final float VIEWPORT_INSET = EpsilonGuiTheme.INNER_PADDING;
    private static final float HEADER_TOP = 78.0f;
    private static final float HEADER_CARD_Y = 42.0f;
    private static final float HEADER_CARD_HEIGHT = 36.0f;
    private static final float HEADER_CONTENT_INSET = 8.0f;
    private static final float CONTROL_GAP = 6.0f;
    private static final float BIND_HINT_WIDTH = 72.0f;
    private static final float VIEWPORT_BOTTOM_PADDING = 8.0f;
    private static final float SWITCH_WIDTH = EpsilonGuiTheme.SWITCH_WIDTH;
    private static final float SWITCH_HEIGHT = EpsilonGuiTheme.SWITCH_HEIGHT;
    private static final float TRACK_INSET = 7.0f;
    private static final float SCROLLBAR_WIDTH = 2.5f;
    private static final float SCROLL_MIN_THUMB = 10.0f;
    private static final float SCROLL_INERTIA = 0.86f;

    private float scrollOffset = 0.0f;
    private float scrollTarget = 0.0f;
    private float totalContentHeight = 0.0f;
    private float scrollVelocity = 0.0f;
    private float maxScroll = 0.0f;
    private boolean draggingScrollbar = false;
    private float dragOffset = 0.0f;
    private float scrollbarHoverAlpha = 0.0f;

    private final Map<Setting<?>, Float> rowHoverAnimations = new HashMap<>();
    private Module currentModule;
    private Module prevModule;
    private AnimationState animationState = AnimationState.NONE;
    private float transitionProgress = 0.0f;
    private float lastScale = 1.0f;
    private float enabledAlpha = 0.0f;
    private float toggleHoverAlpha = 0.0f;
    private float keybindHoverAlpha = 0.0f;

    private int panelX = 0;
    private int panelY = 0;
    private int panelWidth = 0;
    private int panelHeight = 0;
    private int viewportX = 0;
    private int viewportY = 0;
    private int viewportWidth = 0;
    private int viewportHeight = 0;
    private int settingX = 0;
    private int settingWidth = 0;
    private float trackX = 0.0f;
    private float trackY = 0.0f;
    private float trackHeight = 0.0f;
    private float thumbHeight = 0.0f;
    private float keybindX = 0.0f;
    private float keybindY = 0.0f;
    private float keybindWidth = 0.0f;
    private float keybindHeight = 0.0f;
    private float bindHintX = 0.0f;
    private float bindHintY = 0.0f;
    private float bindHintWidth = 0.0f;
    private float switchX = 0.0f;
    private float switchY = 0.0f;

    public void render(GuiGraphics guiGraphics, int x, int y, int width, int height,
                       int mouseX, int mouseY, Module module, float scale, float alpha) {
        float s = Math.max(0.01f, scale);
        this.panelX = x;
        this.panelY = y;
        this.panelWidth = Math.max(0, width);
        this.panelHeight = Math.max(0, height);
        if (Math.abs(s - this.lastScale) > 0.001f) {
            this.rescaleScroll(s);
            this.lastScale = s;
        }
        if (this.currentModule != module) {
            Module oldModule = this.currentModule;
            this.currentModule = module;
            this.prevModule = oldModule;
            this.rowHoverAnimations.clear();
            this.scrollOffset = 0.0f;
            this.scrollTarget = 0.0f;
            this.scrollVelocity = 0.0f;
            if (module == null && oldModule != null) {
                this.animationState = AnimationState.FADE_OUT;
            } else if (module != null) {
                this.animationState = AnimationState.FADE_IN;
            } else {
                this.animationState = AnimationState.NONE;
            }
            this.transitionProgress = 0.0f;
        }
        if (this.animationState != AnimationState.NONE) {
            this.transitionProgress = LerpUtil.smoothLerp(this.transitionProgress, 1.0f, 0.22f);
            if (this.transitionProgress > 0.99f) {
                this.transitionProgress = 1.0f;
                this.prevModule = null;
                this.animationState = AnimationState.NONE;
            }
        }

        final Module renderModule;
        final float slideY;
        final float bodyAlpha;
        if (this.animationState == AnimationState.FADE_OUT && this.prevModule != null) {
            renderModule = this.prevModule;
            slideY = this.transitionProgress * 24.0f * s;
            bodyAlpha = (1.0f - this.transitionProgress) * alpha;
        } else if (this.animationState == AnimationState.FADE_IN && this.currentModule != null) {
            renderModule = this.currentModule;
            slideY = (1.0f - this.transitionProgress) * -24.0f * s;
            bodyAlpha = this.transitionProgress * alpha;
        } else {
            renderModule = this.currentModule;
            slideY = 0.0f;
            bodyAlpha = alpha;
        }

        float a = clamp01(alpha);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.panelX, this.panelY,
                Math.max(0.0f, this.panelWidth), Math.max(0.0f, this.panelHeight),
                Math.max(0.0f, SECTION_RADIUS * s), withAlpha(surfaceDim(), a));
        if (this.panelWidth <= 0 || this.panelHeight <= 0) {
            return;
        }

        Module titleModule = this.animationState == AnimationState.FADE_OUT ? this.prevModule : this.currentModule;
        if (titleModule == null) {
            FontRenderer emptyFont = FontPresets.epsilonDefault(12.0f * s);
            GlHelper.drawText("No Module", this.panelX + 10.0f * s, this.panelY + 10.0f * s,
                    emptyFont, withAlpha(textMuted(), a));
            return;
        }
        this.renderHeader(guiGraphics, titleModule, mouseX, mouseY, s, a);

        this.recomputeLayout(renderModule, s);
        this.updateScroll();
        this.updateScrollbarHover(mouseX, mouseY, s);

        if (this.viewportWidth > 0 && this.viewportHeight > 0 && bodyAlpha > 0.01f) {
            this.renderSettings(guiGraphics, renderModule, mouseX, mouseY, s, bodyAlpha, slideY);
        }
        if (this.maxScroll > 0.0f && this.viewportHeight > 0) {
            this.renderScrollbar(guiGraphics, s, a);
        }
    }

    private void renderHeader(GuiGraphics guiGraphics, Module module, int mouseX, int mouseY,
                              float s, float a) {
        FontRenderer titleFont = FontPresets.epsilonDefault(17.0f * s);
        float titleX = this.panelX + 10.0f * s;
        float titleY = this.panelY + 6.0f * s;
        int titleColor = withAlpha(textPrimary(), a);
        if (module.isEnabled()) {
            TextGlow.drawGlowText(module.getName(), titleX, titleY, titleFont, titleColor,
                    withAlpha(primary(), (90.0f / 255.0f) * a), 10.0f * s);
        } else {
            GlHelper.drawText(module.getName(), titleX, titleY, titleFont, titleColor);
        }

        Category category = module.getCategory();
        String description = category == null ? module.getName() : category.displayName;
        drawEllipsized(guiGraphics, description, titleX, this.panelY + 27.0f * s,
                Math.max(0.0f, this.panelWidth - 20.0f * s),
                FontPresets.epsilonDefault(10.5f * s), withAlpha(textSecondary(), a));

        float cardX = this.panelX + VIEWPORT_INSET * s;
        float cardY = this.panelY + HEADER_CARD_Y * s;
        float cardWidth = Math.max(0.0f, this.panelWidth - 2.0f * VIEWPORT_INSET * s);
        float cardHeight = Math.max(0.0f, HEADER_CARD_HEIGHT * s);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), cardX, cardY, cardWidth, cardHeight,
                Math.max(0.0f, CARD_RADIUS * s), withAlpha(surfaceContainer(), a));

        float contentInset = Math.max(0.0f, HEADER_CONTENT_INSET * s);
        float gap = Math.max(0.0f, CONTROL_GAP * s);
        float switchWidth = Math.max(0.0f, SWITCH_WIDTH * s);
        float switchHeight = Math.max(0.0f, SWITCH_HEIGHT * s);
        float available = Math.max(0.0f, cardWidth - contentInset * 2.0f - gap * 2.0f - switchWidth);
        float hintWidth = Math.min(Math.max(0.0f, BIND_HINT_WIDTH * s), available);
        float keybindMaxWidth = Math.max(0.0f, available - hintWidth);

        // 源卡片的 Toggle/Hold 绑定模式与 Hidden 开关依赖 Module.BindMode / isHidden()，
        // 本工程的 Module 没有这些 API，故不绘制无效的 Hidden 控件；绑定模式仅作状态提示，
        // 真正可交互的是键位 chip 与模块开关。
        this.bindHintX = cardX + cardWidth - contentInset - switchWidth - gap - hintWidth;
        this.bindHintY = cardY + Math.max(0.0f, (cardHeight - EpsilonGuiTheme.CONTROL_HEIGHT * s) * 0.5f);
        this.bindHintWidth = hintWidth;
        this.drawKeybindChip(guiGraphics, module, cardX + contentInset, cardY, cardHeight,
                keybindMaxWidth, mouseX, mouseY, s, a);
        this.drawBindHint(guiGraphics, s, a);

        this.switchX = cardX + cardWidth - contentInset - switchWidth;
        this.switchY = cardY + Math.max(0.0f, (cardHeight - switchHeight) * 0.5f);
        boolean overSwitch = isPointInRect(mouseX, mouseY, this.switchX - 2.0f * s,
                this.switchY - 2.0f * s, SWITCH_WIDTH * s + 4.0f * s, SWITCH_HEIGHT * s + 4.0f * s);
        this.toggleHoverAlpha = animate(this.toggleHoverAlpha, overSwitch ? 1.0f : 0.0f, 0.3f);
        this.enabledAlpha = animate(this.enabledAlpha, module.isEnabled() ? 1.0f : 0.0f, 0.28f);
        this.drawSwitch(guiGraphics, this.switchX, this.switchY, this.enabledAlpha,
                this.toggleHoverAlpha, s, a);
    }

    private void drawKeybindChip(GuiGraphics guiGraphics, Module module, float cardX, float cardY,
                                 float cardHeight, float maxWidth, int mouseX, int mouseY,
                                 float s, float a) {
        FontRenderer chipFont = FontPresets.epsilonDefault(11.0f * s);
        String bindName = module.getBind().getName();
        if (bindName == null || bindName.isEmpty()) {
            bindName = "None";
        }
        float textWidth = GlHelper.getStringWidth(bindName, chipFont);
        float preferred = Math.max(56.0f * s, Math.min(120.0f * s, textWidth + 16.0f * s));
        this.keybindWidth = Math.max(0.0f, Math.min(preferred, maxWidth));
        this.keybindHeight = Math.max(0.0f, Math.min(18.0f * s, cardHeight));
        this.keybindX = cardX;
        this.keybindY = cardY + Math.max(0.0f, (cardHeight - this.keybindHeight) * 0.5f);
        boolean over = isPointInRect(mouseX, mouseY, this.keybindX, this.keybindY,
                this.keybindWidth, this.keybindHeight);
        this.keybindHoverAlpha = animate(this.keybindHoverAlpha, over ? 1.0f : 0.0f, 0.3f);
        int chipSurface = ColorUtil.interpolateColor(surfaceContainerHigh(), primary(),
                this.keybindHoverAlpha * 0.4f);
        float radius = Math.min(Math.max(0.0f, 8.0f * s), this.keybindHeight * 0.5f);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.keybindX, this.keybindY,
                this.keybindWidth, this.keybindHeight, radius, withAlpha(chipSurface, a));
        float textY = this.keybindY + Math.max(0.0f, (this.keybindHeight - chipFont.getMetrics().capHeight()) * 0.5f);
        drawEllipsized(guiGraphics, bindName, this.keybindX + 8.0f * s, textY,
                Math.max(0.0f, this.keybindWidth - 16.0f * s), chipFont, withAlpha(textPrimary(), a));
    }

    /** 绑定模式状态提示：本工程只有 Toggle 一种触发方式，故不提供无效果的切换开关。 */
    private void drawBindHint(GuiGraphics guiGraphics, float s, float a) {
        if (this.bindHintWidth <= 0.0f) {
            return;
        }
        float height = Math.max(0.0f, Math.min(EpsilonGuiTheme.CONTROL_HEIGHT * s, HEADER_CARD_HEIGHT * s));
        float outerRadius = Math.max(0.0f, EpsilonGuiTheme.CONTROL_RADIUS * s);
        float inset = Math.max(0.0f, s);
        float innerX = this.bindHintX + inset;
        float innerY = this.bindHintY + inset;
        float innerWidth = Math.max(0.0f, this.bindHintWidth - inset * 2.0f);
        float innerHeight = Math.max(0.0f, height - inset * 2.0f);
        if (innerWidth <= 0.0f || innerHeight <= 0.0f) {
            return;
        }

        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.bindHintX, this.bindHintY,
                this.bindHintWidth, height, outerRadius, withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, a));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), innerX, innerY, innerWidth, innerHeight,
                Math.max(0.0f, outerRadius - inset), withAlpha(surfaceContainerHigh(), a));

        float segmentWidth = innerWidth * 0.5f;
        float indicatorInset = Math.min(1.5f * s, Math.max(0.0f, segmentWidth * 0.25f));
        float indicatorWidth = Math.max(0.0f, segmentWidth - indicatorInset * 2.0f);
        float indicatorHeight = Math.max(0.0f, innerHeight - indicatorInset * 2.0f);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), innerX + indicatorInset, innerY + indicatorInset,
                indicatorWidth, indicatorHeight,
                Math.min(Math.max(0.0f, 4.0f * s), indicatorHeight * 0.5f),
                withAlpha(EpsilonGuiTheme.SECONDARY_CONTAINER_ARGB, a));
        RenderUtil.drawFilledRect(guiGraphics.pose(), innerX + segmentWidth - Math.max(0.0f, 0.5f * s),
                innerY + Math.max(0.0f, 3.0f * s), Math.max(0.0f, s),
                Math.max(0.0f, innerHeight - 6.0f * s), withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, a));

        FontRenderer font = FontPresets.epsilonDefault(9.0f * s);
        float labelHeight = Math.max(0.0f, font.getMetrics().capHeight());
        float labelY = innerY + Math.max(0.0f, (innerHeight - labelHeight) * 0.5f);
        float toggleWidth = GlHelper.getStringWidth("Toggle", font);
        if (toggleWidth <= segmentWidth) {
            GlHelper.drawText("Toggle", innerX + Math.max(0.0f, (segmentWidth - toggleWidth) * 0.5f),
                    labelY, font, withAlpha(onSecondaryContainer(), a));
        }
        float holdWidth = GlHelper.getStringWidth("Hold", font);
        if (holdWidth <= segmentWidth) {
            GlHelper.drawText("Hold", innerX + segmentWidth + Math.max(0.0f, (segmentWidth - holdWidth) * 0.5f),
                    labelY, font, withAlpha(textMuted(), a));
        }
    }

    private void drawSwitch(GuiGraphics guiGraphics, float x, float y, float toggle, float hover,
                            float s, float a) {
        float width = Math.max(0.0f, SWITCH_WIDTH * s);
        float height = Math.max(0.0f, SWITCH_HEIGHT * s);
        float radius = height / 2.0f;
        float knobSize = Math.max(0.0f, (8.0f + 4.0f * toggle) * s);
        float inset = (4.0f - 2.0f * toggle) * s;
        float knobCenterX = x + inset + (width - knobSize - 2.0f * inset) * toggle + knobSize / 2.0f;
        float knobCenterY = y + height / 2.0f;
        if (hover > 0.01f) {
            float halo = Math.max(0.0f, 20.0f * s);
            RenderUtil.drawRoundedRect(guiGraphics.pose(), knobCenterX - halo / 2.0f,
                    knobCenterY - halo / 2.0f, halo, halo, halo / 2.0f,
                    withAlpha(textPrimary(), (18.0f / 255.0f) * hover * a));
        }
        if (toggle < 0.99f) {
            float outline = Math.max(0.0f, s);
            RenderUtil.drawRoundedRect(guiGraphics.pose(), x - outline, y - outline,
                    Math.max(0.0f, width + 2.0f * outline), Math.max(0.0f, height + 2.0f * outline),
                    Math.max(0.0f, radius + outline),
                    withAlpha(outline(), (168.0f / 255.0f) * (1.0f - toggle) * a));
        }
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, width, height, radius,
                withAlpha(ColorUtil.interpolateColor(surfaceContainerHighest(), primary(), toggle), a));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), knobCenterX - knobSize / 2.0f,
                knobCenterY - knobSize / 2.0f, knobSize, knobSize, knobSize / 2.0f,
                withAlpha(ColorUtil.interpolateColor(outline(), onPrimary(), toggle), a));
    }

    private void renderSettings(GuiGraphics guiGraphics, Module module, int mouseX, int mouseY,
                                float s, float bodyAlpha, float slideY) {
        guiGraphics.pose().pushPose();
        try {
            guiGraphics.enableScissor(this.viewportX, this.viewportY,
                    this.viewportX + this.viewportWidth, this.viewportY + this.viewportHeight);
            guiGraphics.pose().translate(0.0f, slideY, 0.0f);
            float rowY = this.viewportY - this.scrollOffset;
            List<Setting<?>> settings = module == null ? null : module.getSettings();
            if (settings == null) {
                return;
            }
            SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
            for (Setting<?> setting : settings) {
                if (!isDisplayable(setting)) {
                    continue;
                }
                int rowHeight = this.rowHeight(setting, s);
                if (rowY + rowHeight >= this.viewportY
                        && rowY <= this.viewportY + this.viewportHeight) {
                    float hover = this.updateRowHover(setting, this.viewportX, rowY,
                            this.viewportWidth, rowHeight, mouseX, mouseY);
                    int surface = ColorUtil.interpolateColor(surfaceContainer(),
                            surfaceContainerHigh(), hover);
                    RenderUtil.drawRoundedRect(guiGraphics.pose(), this.viewportX, rowY,
                            Math.max(0.0f, this.viewportWidth), Math.max(0.0f, rowHeight),
                            Math.max(0.0f, CARD_RADIUS * s), withAlpha(surface, bodyAlpha));
                    int contentHeight = registry.getHeightForScroll(setting, s);
                    float contentY = rowY + Math.max(0.0f, (rowHeight - contentHeight) * 0.5f);
                    registry.render(guiGraphics, setting, this.settingX, Math.round(contentY),
                            this.settingWidth, mouseX, mouseY, bodyAlpha, s);
                }
                rowY += rowHeight + ROW_GAP * s;
            }
        } finally {
            guiGraphics.disableScissor();
            guiGraphics.pose().popPose();
        }
    }

    private float updateRowHover(Setting<?> setting, float x, float y, float width, float height,
                                 int mouseX, int mouseY) {
        boolean hovered = isPointInRect(mouseX, mouseY, x, y, width, height);
        float current = this.rowHoverAnimations.getOrDefault(setting, 0.0f);
        float next = animate(current, hovered ? 1.0f : 0.0f, 0.3f);
        this.rowHoverAnimations.put(setting, next);
        return next;
    }

    private int rowHeight(Setting<?> setting, float s) {
        int contentHeight = SettingRendererRegistry.getInstance().getHeightForScroll(setting, s);
        return Math.max(1, Math.round(Math.max(ROW_HEIGHT * Math.max(0.0f, s), contentHeight)));
    }

    private void renderScrollbar(GuiGraphics guiGraphics, float s, float a) {
        if (this.trackHeight <= 0.0f) {
            return;
        }
        float width = Math.max(0.0f, SCROLLBAR_WIDTH * s);
        float radius = width / 2.0f;
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.trackX, this.trackY,
                width, this.trackHeight, radius, withAlpha(scrollbarIdle(), a));
        int thumbColor = ColorUtil.interpolateColor(scrollbarIdle(), scrollbarThumb(),
                this.scrollbarHoverAlpha);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.trackX, this.getThumbY(),
                width, Math.max(0.0f, this.thumbHeight), radius, withAlpha(thumbColor, a));
    }

    public boolean onMouseClick(int mouseX, int mouseY, int button, float scale) {
        float s = Math.max(0.01f, scale);
        if (this.animationState != AnimationState.NONE || this.currentModule == null
                || this.panelWidth <= 0 || this.panelHeight <= 0) {
            return false;
        }
        this.recomputeLayout(this.currentModule, s);
        if (button == 0 && this.maxScroll > 0.0f && this.trackHeight > 0.0f
                && mouseX >= this.trackX - 2.0f * s && mouseX <= this.trackX + 6.0f * s
                && mouseY >= this.trackY && mouseY <= this.trackY + this.trackHeight) {
            this.draggingScrollbar = true;
            float thumbY = this.getThumbY();
            this.dragOffset = mouseY >= thumbY && mouseY <= thumbY + this.thumbHeight
                    ? mouseY - thumbY : this.thumbHeight / 2.0f;
            if (mouseY < thumbY || mouseY > thumbY + this.thumbHeight) {
                this.scrollToThumbTop(mouseY - this.dragOffset);
            }
            this.scrollVelocity = 0.0f;
            return true;
        }
        if (!this.isMouseOverPanel(mouseX, mouseY)) {
            return false;
        }
        if (button == 0 && this.keybindWidth > 0.0f
                && isPointInRect(mouseX, mouseY, this.keybindX, this.keybindY,
                        this.keybindWidth, this.keybindHeight)) {
            PanelClickGui.panelClickGui.selectModule(this.currentModule);
            return true;
        }
        if (button == 0 && this.switchY > 0.0f
                && isPointInRect(mouseX, mouseY, this.switchX, this.switchY,
                        SWITCH_WIDTH * s, SWITCH_HEIGHT * s)) {
            this.currentModule.toggle();
            shit.zen.epsilon.manager.EpsilonNotificationManager.moduleToggled(this.currentModule);
            PanelClickGui.panelClickGui.addToast(this.currentModule.getName() + " Module "
                    + (this.currentModule.isEnabled() ? "On" : "Off"));
            return true;
        }
        if (button != 0 || mouseX < this.viewportX || mouseX > this.viewportX + this.viewportWidth
                || mouseY < this.viewportY || mouseY > this.viewportY + this.viewportHeight) {
            return false;
        }
        List<Setting<?>> settings = this.currentModule.getSettings();
        if (settings == null) {
            return false;
        }
        SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
        float rowY = this.viewportY - this.scrollOffset;
        for (Setting<?> setting : settings) {
            if (!isDisplayable(setting)) {
                continue;
            }
            int rowHeight = this.rowHeight(setting, s);
            if (mouseY >= rowY && mouseY <= rowY + rowHeight) {
                int contentHeight = registry.getHeightForScroll(setting, s);
                float contentY = rowY + Math.max(0.0f, (rowHeight - contentHeight) * 0.5f);
                if (registry.onClick(setting, this.settingX, Math.round(contentY), this.settingWidth,
                        mouseX, mouseY, button, s)) {
                    return true;
                }
            }
            rowY += rowHeight + ROW_GAP * s;
        }
        return false;
    }

    public boolean isMouseOverPanel(int mouseX, int mouseY) {
        return isPointInRect(mouseX, mouseY, this.panelX, this.panelY,
                this.panelWidth, this.panelHeight);
    }

    public void onScroll(double scrollDelta, float scale) {
        if (this.totalContentHeight > this.viewportHeight && this.viewportHeight > 0) {
            this.scrollVelocity -= (float) scrollDelta * 24.0f * Math.max(0.01f, scale);
        }
    }

    public void onMouseDrag(double mouseX, double mouseY, float scale) {
        if (this.draggingScrollbar && this.maxScroll > 0.0f && this.trackHeight > 0.0f) {
            this.scrollToThumbTop((float) mouseY - this.dragOffset);
            this.scrollVelocity = 0.0f;
        }
        this.forwardMouseMove(mouseX, mouseY);
    }

    public void onMouseRelease(double mouseX, double mouseY, int button) {
        this.draggingScrollbar = false;
        this.scrollVelocity = 0.0f;
        this.forwardMouseRelease(mouseX, mouseY, button);
    }

    public Module getCurrentModule() {
        return this.currentModule;
    }

    public void setCurrentModule(Module module) {
        this.currentModule = module;
    }

    private void forwardMouseMove(double mouseX, double mouseY) {
        if (this.currentModule == null || this.currentModule.getSettings() == null) {
            return;
        }
        for (Setting<?> setting : this.currentModule.getSettings()) {
            if (!isDisplayable(setting)) {
                continue;
            }
            SettingRenderer renderer = SettingRendererRegistry.getInstance().findRenderer(setting);
            if (renderer != null) {
                renderer.onMouseMove(mouseX, mouseY);
            }
        }
    }

    private void forwardMouseRelease(double mouseX, double mouseY, int button) {
        if (this.currentModule == null || this.currentModule.getSettings() == null) {
            return;
        }
        for (Setting<?> setting : this.currentModule.getSettings()) {
            if (!isDisplayable(setting)) {
                continue;
            }
            SettingRenderer renderer = SettingRendererRegistry.getInstance().findRenderer(setting);
            if (renderer != null) {
                renderer.onMouseRelease(mouseX, mouseY, button);
            }
        }
    }

    private void recomputeLayout(Module module, float s) {
        int header = Math.round(HEADER_TOP * s);
        int inset = Math.round(VIEWPORT_INSET * s);
        int bottom = Math.round(VIEWPORT_BOTTOM_PADDING * s);
        this.viewportX = this.panelX + inset;
        this.viewportY = this.panelY + header;
        this.viewportWidth = Math.max(0, this.panelWidth - inset * 2);
        this.viewportHeight = Math.max(0, this.panelHeight - header - bottom);
        this.totalContentHeight = this.calculateContentHeight(module, s);
        this.maxScroll = Math.max(0.0f, this.totalContentHeight - this.viewportHeight);
        if (this.maxScroll > 0.0f && this.viewportHeight > 0) {
            this.viewportWidth = Math.max(0, this.viewportWidth - Math.round(8.0f * s));
        }
        int contentInset = Math.round(ROW_CONTENT_INSET * s);
        this.settingX = this.viewportX + contentInset;
        this.settingWidth = Math.max(0, this.viewportWidth - contentInset * 2);
        this.trackX = this.panelX + this.panelWidth - TRACK_INSET * s;
        this.trackY = this.viewportY;
        this.trackHeight = Math.max(0.0f, this.viewportHeight);
        float ratio = this.totalContentHeight > 0.0f ? this.trackHeight / this.totalContentHeight : 0.0f;
        this.thumbHeight = Math.min(this.trackHeight,
                Math.max(SCROLL_MIN_THUMB * s, ratio * this.trackHeight));
    }

    private float calculateContentHeight(Module module, float s) {
        if (module == null || module.getSettings() == null) {
            return 0.0f;
        }
        float total = 0.0f;
        for (Setting<?> setting : module.getSettings()) {
            if (isDisplayable(setting)) {
                total += this.rowHeight(setting, s) + ROW_GAP * s;
            }
        }
        return Math.max(0.0f, total);
    }

    private void updateScroll() {
        if (Math.abs(this.scrollVelocity) > 0.01f) {
            this.scrollTarget += this.scrollVelocity * 0.5f;
            this.scrollVelocity *= SCROLL_INERTIA;
            if (Math.abs(this.scrollVelocity) < 0.3f) {
                this.scrollVelocity = 0.0f;
            }
        }
        this.scrollTarget = clamp(this.scrollTarget, 0.0f, this.maxScroll);
        this.scrollOffset = Math.abs(this.scrollOffset - this.scrollTarget) > 0.01f
                ? LerpUtil.smoothLerp(this.scrollOffset, this.scrollTarget, 0.35f) : this.scrollTarget;
        this.scrollOffset = clamp(this.scrollOffset, 0.0f, this.maxScroll);
    }

    private void updateScrollbarHover(int mouseX, int mouseY, float s) {
        boolean hovered = this.maxScroll > 0.0f && (this.draggingScrollbar
                || (this.trackHeight > 0.0f && mouseX >= this.trackX - 2.0f * s
                    && mouseX <= this.trackX + 6.0f * s
                    && mouseY >= this.trackY && mouseY <= this.trackY + this.trackHeight));
        this.scrollbarHoverAlpha = animate(this.scrollbarHoverAlpha, hovered ? 1.0f : 0.0f, 0.2f);
    }

    private float getThumbY() {
        float travel = Math.max(0.0f, this.trackHeight - this.thumbHeight);
        float progress = this.maxScroll > 0.0f
                ? clamp(this.scrollOffset / this.maxScroll, 0.0f, 1.0f) : 0.0f;
        return this.trackY + progress * travel;
    }

    private void scrollToThumbTop(float thumbTopY) {
        float travel = Math.max(0.0f, this.trackHeight - this.thumbHeight);
        if (travel <= 0.0f) {
            this.scrollOffset = 0.0f;
            this.scrollTarget = 0.0f;
            return;
        }
        float progress = clamp((thumbTopY - this.trackY) / travel, 0.0f, 1.0f);
        this.scrollOffset = progress * this.maxScroll;
        this.scrollTarget = this.scrollOffset;
    }

    private void rescaleScroll(float scale) {
        if (this.lastScale <= 0.0f) {
            return;
        }
        float ratio = scale / this.lastScale;
        this.scrollVelocity = 0.0f;
        this.scrollOffset *= ratio;
        this.scrollTarget *= ratio;
        this.totalContentHeight = this.calculateContentHeight(this.currentModule, scale);
        this.clampScroll(scale);
    }

    private void clampScroll(float s) {
        float visible = Math.max(0.0f, this.panelHeight - (HEADER_TOP + VIEWPORT_BOTTOM_PADDING) * s);
        float max = Math.max(0.0f, this.totalContentHeight - visible);
        this.scrollOffset = clamp(this.scrollOffset, 0.0f, max);
        this.scrollTarget = clamp(this.scrollTarget, 0.0f, max);
    }

    private static void drawEllipsized(GuiGraphics guiGraphics, String text, float x, float y,
                                       float maxWidth, FontRenderer font, int color) {
        if (text == null || text.isEmpty() || maxWidth <= 0.0f) {
            return;
        }
        if (GlHelper.getStringWidth(text, font) <= maxWidth) {
            GlHelper.drawText(text, x, y, font, color);
            return;
        }
        String candidate = text;
        while (candidate.length() > 1
                && GlHelper.getStringWidth(candidate + "...", font) > maxWidth) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        GlHelper.drawText(candidate + "...", x, y, font, color);
    }

    private static boolean isDisplayable(Setting<?> setting) {
        return setting.getVisibility() == null || setting.getVisibility().displayable();
    }

    private static boolean isPointInRect(double x, double y, float rx, float ry, float rw, float rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    private static float animate(float current, float target, float progress) {
        return Math.abs(target - current) <= 0.001f
                ? target : LerpUtil.smoothLerp(current, target, progress);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp01(float value) {
        return clamp(value, 0.0f, 1.0f);
    }

    private static int withAlpha(int color, float alpha) {
        int origAlpha = (color >>> 24) & 0xFF;
        int newAlpha = Math.max(0, Math.min(255, Math.round(origAlpha * clamp01(alpha))));
        return newAlpha << 24 | color & 0xFFFFFF;
    }
}
