package shit.zen.epsilon.gui.view;

import java.awt.Color;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiScrollBarUtils;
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
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 {@code gui/panel/view/ModuleDetailPanel} 的 1.20.1 实现。
 *
 * <p>标题 + 描述行 + 头部控制卡 + 可滚动设置列表。头部卡的键位 chip 点击进入真实键位
 * 捕获模式，按键后写回 {@link Module#setKey(int)}；源实现中的 Toggle/Hold 绑定模式与
 * Hidden 分段控件依赖 {@code Module.BindMode}/{@code Module.isHidden()}，本工程的
 * {@link Module} 没有对应 API，因此不绘制假控件。配色与尺寸取自
 * {@link EpsilonGuiTheme}，滚动条几何与惯性取自 {@link GuiScrollBarUtils}。</p>
 */
public final class EpsilonModuleDetailPanel {

    private static final float TITLE_SIZE = 16.0f;
    private static final float DESCRIPTION_SIZE = 10.5f;
    private static final float HEADER_CARD_Y = 46.0f;
    private static final float HEADER_CARD_HEIGHT = 36.0f;
    private static final float HEADER_CARD_INSET = 3.0f;
    private static final float HEADER_CONTENT_INSET = EpsilonGuiTheme.PANEL_TITLE_INSET + 2.0f;
    private static final float CONTROL_GAP = 6.0f;
    private static final float KEYBIND_SIZE = EpsilonGuiTheme.CONTROL_HEIGHT;
    private static final float KEYBIND_RADIUS = 8.0f;
    private static final float BIND_HINT_WIDTH = 72.0f;
    private static final float ROW_HEIGHT = 28.0f;
    private static final float ROW_CONTENT_INSET = EpsilonGuiTheme.ROW_CONTENT_INSET;
    private static final float VIEWPORT_TOP_GAP = 6.0f;
    private static final float VIEWPORT_BOTTOM_PADDING = 10.0f;
    private static final float SCROLL_STEP = 24.0f;
    private static final float SCROLL_STOP_VELOCITY = 0.3f;

    private Module module;
    private String description;

    private boolean hasLayout;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int headerX;
    private int headerY;
    private int headerWidth;
    private int headerHeight;
    private float keybindX;
    private float keybindY;
    private float keybindSize;
    private float bindHintX;
    private float bindHintY;
    private float bindHintWidth;
    private int viewportX;
    private int viewportY;
    private int viewportWidth;
    private int viewportHeight;
    private int settingX;
    private int settingWidth;
    private float rowWidth;

    private float scrollOffset;
    private float scrollTarget;
    private float scrollVelocity;
    private float totalContentHeight;
    private float maxScroll;

    private boolean draggingScrollbar;
    private float dragOffset;
    private float scrollbarHoverAlpha;
    private boolean binding;
    private float bindFocusAlpha;
    private float keybindHoverAlpha;

    private final Map<Setting<?>, Float> rowHover = new HashMap<>();
    private float scale = 1.0f;
    private float alpha = 1.0f;

    public EpsilonModuleDetailPanel() {
    }

    public EpsilonModuleDetailPanel(Module module) {
        this.module = module;
    }

    public Module getModule() {
        return this.module;
    }

    public void setModule(Module module) {
        if (this.module == module) {
            return;
        }
        this.module = module;
        this.description = null;
        this.binding = false;
        this.rowHover.clear();
        this.resetScroll();
    }

    /** 可选的显式描述；传入 null 或空串时回退为模块分类名。 */
    public void setDescription(String description) {
        this.description = description == null || description.isEmpty() ? null : description;
    }

    public void resetScroll() {
        this.scrollOffset = 0.0f;
        this.scrollTarget = 0.0f;
        this.scrollVelocity = 0.0f;
        this.draggingScrollbar = false;
        this.dragOffset = 0.0f;
    }

    public boolean isBinding() {
        return this.binding;
    }

    public void cancelBinding() {
        this.binding = false;
    }

    public void render(GuiGraphics guiGraphics, int x, int y, int width, int height,
                       int mouseX, int mouseY, float scale, float alpha) {
        this.scale = Math.max(0.25f, scale);
        this.alpha = clamp01(alpha);
        this.panelX = x;
        this.panelY = y;
        this.panelWidth = Math.max(0, width);
        this.panelHeight = Math.max(0, height);
        this.hasLayout = true;

        float s = this.scale;
        float a = this.alpha;
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.panelX, this.panelY,
                this.panelWidth, this.panelHeight, Math.max(0.0f, EpsilonGuiTheme.SECTION_RADIUS * s),
                withAlpha(EpsilonGuiTheme.SURFACE_DIM, a));
        if (this.panelWidth <= 0 || this.panelHeight <= 0) {
            return;
        }
        if (this.module == null) {
            GlHelper.drawText("No Module", this.panelX + 10.0f * s, this.panelY + 10.0f * s,
                    FontPresets.epsilonDefault(12.0f * s), withAlpha(EpsilonGuiTheme.TEXT_MUTED, a));
            return;
        }

        layout(s);
        updateScroll();
        updateAnimations(mouseX, mouseY, s);
        renderTitle(guiGraphics, s, a);
        renderHeader(guiGraphics, mouseX, mouseY, s, a);
        if (this.viewportWidth > 0 && this.viewportHeight > 0) {
            renderSettings(guiGraphics, mouseX, mouseY, s, a);
        }
        if (this.maxScroll > 0.0f && this.viewportHeight > 0) {
            renderScrollbar(guiGraphics, s, a);
        }
    }

    private void layout(float s) {
        int inset = Math.round(HEADER_CARD_INSET * s);
        this.headerX = this.panelX + inset;
        this.headerY = this.panelY + Math.round(HEADER_CARD_Y * s);
        this.headerWidth = Math.max(0, this.panelWidth - inset * 2);
        this.headerHeight = Math.max(0, Math.round(HEADER_CARD_HEIGHT * s));

        float controlHeight = Math.max(0.0f, EpsilonGuiTheme.CONTROL_HEIGHT * s);
        float gap = Math.max(0.0f, CONTROL_GAP * s);
        float contentInset = Math.max(0.0f, HEADER_CONTENT_INSET * s);
        this.keybindSize = Math.min(Math.max(0.0f, KEYBIND_SIZE * s),
                Math.max(0.0f, this.headerWidth - contentInset * 2.0f));
        this.bindHintWidth = Math.max(0.0f, BIND_HINT_WIDTH * s);
        float groupWidth = this.keybindSize + gap + this.bindHintWidth;
        float groupX = Math.max(this.headerX + contentInset,
                this.headerX + this.headerWidth - contentInset - groupWidth);
        this.keybindX = groupX;
        this.keybindY = this.headerY + (this.headerHeight - controlHeight) / 2.0f;
        this.bindHintX = this.keybindX + this.keybindSize + gap;
        this.bindHintY = this.keybindY;
        this.bindHintWidth = Math.min(this.bindHintWidth,
                Math.max(0.0f, this.headerX + this.headerWidth - contentInset - this.bindHintX));

        this.viewportX = this.panelX + inset;
        this.viewportY = this.headerY + this.headerHeight + Math.round(VIEWPORT_TOP_GAP * s);
        this.viewportWidth = Math.max(0, this.panelWidth - inset * 2);
        this.viewportHeight = Math.max(0,
                this.panelY + this.panelHeight - this.viewportY - Math.round(VIEWPORT_BOTTOM_PADDING * s));

        this.totalContentHeight = calculateContentHeight(this.module, s);
        this.maxScroll = Math.max(0.0f, this.totalContentHeight - this.viewportHeight);
        this.rowWidth = this.maxScroll > 0.0f
                ? Math.max(0.0f, this.viewportWidth - GuiScrollBarUtils.TOTAL_WIDTH * s)
                : Math.max(0.0f, this.viewportWidth);
        int contentInsetPx = Math.round(ROW_CONTENT_INSET * s);
        this.settingX = this.viewportX + contentInsetPx;
        this.settingWidth = Math.max(0, (int) Math.round(this.rowWidth) - contentInsetPx * 2);
    }

    private void renderTitle(GuiGraphics guiGraphics, float s, float a) {
        FontRenderer titleFont = FontPresets.epsilonCinzel(TITLE_SIZE * s);
        float titleHeight = Math.max(0.0f, titleFont.getMetrics().capHeight());
        float titleY = this.panelY + 10.0f * s
                + Math.max(0.0f, EpsilonGuiTheme.CONTROL_HEIGHT * s - titleHeight) / 2.0f;
        float titleX = this.panelX + Math.max(0.0f, EpsilonGuiTheme.PANEL_TITLE_INSET * s);
        if (this.module.isEnabled()) {
            int glowColor = withAlpha(EpsilonGuiTheme.PRIMARY, a * (90.0f / 255.0f));
            float offset = Math.max(0.75f, 0.75f * s);
            GlHelper.drawText(this.module.getName(), titleX - offset, titleY, titleFont, glowColor);
            GlHelper.drawText(this.module.getName(), titleX + offset, titleY, titleFont, glowColor);
            GlHelper.drawText(this.module.getName(), titleX, titleY - offset, titleFont, glowColor);
            GlHelper.drawText(this.module.getName(), titleX, titleY + offset, titleFont, glowColor);
            TextGlow.drawGlowText(this.module.getName(), titleX, titleY, titleFont,
                    withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, a), glowColor,
                    Math.max(0.0f, 10.0f * s));
        } else {
            GlHelper.drawText(this.module.getName(), titleX, titleY, titleFont,
                    withAlpha(EpsilonGuiTheme.TEXT_PRIMARY, a));
        }

        FontRenderer descriptionFont = FontPresets.epsilonDefault(DESCRIPTION_SIZE * s);
        float descriptionY = titleY + titleHeight + 2.0f * s;
        float maxWidth = Math.max(0.0f, this.panelWidth - 12.0f * s);
        drawEllipsized(getDescription(), titleX, descriptionY, maxWidth, descriptionFont,
                withAlpha(EpsilonGuiTheme.TEXT_SECONDARY, a));
    }

    private void renderHeader(GuiGraphics guiGraphics, int mouseX, int mouseY, float s, float a) {
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.headerX, this.headerY,
                this.headerWidth, this.headerHeight,
                Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER, a));
        drawKeybindChip(guiGraphics, mouseX, mouseY, s, a);
        drawBindHint(guiGraphics, s, a);
    }

    private void drawKeybindChip(GuiGraphics guiGraphics, int mouseX, int mouseY, float s, float a) {
        float focus = clamp01(this.bindFocusAlpha);
        float hover = clamp01(this.keybindHoverAlpha);
        float halo = 1.5f * s * focus;
        if (halo > 0.01f) {
            RenderUtil.drawRoundedRect(guiGraphics.pose(), this.keybindX - halo,
                    this.keybindY - halo, Math.max(0.0f, this.keybindSize + halo * 2.0f),
                    Math.max(0.0f, this.keybindSize + halo * 2.0f),
                    Math.max(0.0f, KEYBIND_RADIUS * s + halo),
                    withAlpha(EpsilonGuiTheme.PRIMARY, a * (28.0f / 255.0f) * focus));
        }

        int background = lerpArgb(EpsilonGuiTheme.SECONDARY_CONTAINER_ARGB,
                EpsilonGuiTheme.PRIMARY_CONTAINER_ARGB, focus);
        int foreground = lerpArgb(EpsilonGuiTheme.ON_SECONDARY_CONTAINER_ARGB,
                EpsilonGuiTheme.ON_PRIMARY_CONTAINER_ARGB, focus);
        float radius = Math.min(Math.max(0.0f, KEYBIND_RADIUS * s), this.keybindSize / 2.0f);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.keybindX, this.keybindY,
                this.keybindSize, this.keybindSize, radius, withAlpha(background, a));
        if (hover > 0.01f) {
            RenderUtil.drawRoundedRect(guiGraphics.pose(), this.keybindX, this.keybindY,
                    this.keybindSize, this.keybindSize, radius,
                    withAlpha(foreground, a * ((this.binding ? 18.0f : 12.0f) / 255.0f) * hover));
        }

        String label = this.binding ? "..." : compactBindName(this.module.getBind().getName());
        FontRenderer font = FontPresets.epsilonDefault((label.length() >= 3 ? 8.5f : 10.0f) * s);
        float textWidth = GlHelper.getStringWidth(label, font);
        float textY = this.keybindY
                + Math.max(0.0f, this.keybindSize - Math.max(0.0f, font.getMetrics().capHeight())) / 2.0f;
        GlHelper.drawText(label, this.keybindX + Math.max(0.0f, (this.keybindSize - textWidth) / 2.0f),
                textY, font, withAlpha(foreground, a));
    }

    /**
     * 键位绑定模式提示：本工程 Module 只有 Toggle 这一种实际触发方式，故只展示当前模式，
     * 不提供无效果的 Toggle/Hold 分段开关。
     */
    private void drawBindHint(GuiGraphics guiGraphics, float s, float a) {
        if (this.bindHintWidth <= 0.0f || this.headerHeight <= 0.0f) {
            return;
        }
        float height = Math.min(Math.max(0.0f, EpsilonGuiTheme.CONTROL_HEIGHT * s), this.headerHeight);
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
                this.bindHintWidth, height, outerRadius, withAlpha(EpsilonGuiTheme.OUTLINE_SOFT, a));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), innerX, innerY, innerWidth, innerHeight,
                Math.max(1.0f, outerRadius - inset), withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, a));

        float segmentWidth = innerWidth / 2.0f;
        float indicatorInset = Math.min(1.5f * s, Math.max(0.0f, segmentWidth / 4.0f));
        float indicatorWidth = Math.max(0.0f, segmentWidth - indicatorInset * 2.0f);
        float indicatorHeight = Math.max(0.0f, innerHeight - indicatorInset * 2.0f);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), innerX + indicatorInset,
                innerY + indicatorInset, indicatorWidth, indicatorHeight,
                Math.min(Math.max(4.0f * s, outerRadius - 2.0f * s), indicatorHeight / 2.0f),
                withAlpha(EpsilonGuiTheme.SECONDARY_CONTAINER, a));
        RenderUtil.drawFilledRect(guiGraphics.pose(), innerX + segmentWidth - 0.5f * s,
                innerY + 3.0f * s, Math.max(1.0f, s),
                Math.max(0.0f, innerHeight - 6.0f * s),
                withAlpha(EpsilonGuiTheme.OUTLINE_SOFT, a));

        FontRenderer font = FontPresets.epsilonDefault(9.0f * s);
        float labelHeight = Math.max(0.0f, font.getMetrics().capHeight());
        float labelY = innerY + Math.max(0.0f, (innerHeight - labelHeight) / 2.0f);
        float toggleWidth = GlHelper.getStringWidth("Toggle", font);
        float holdWidth = GlHelper.getStringWidth("Hold", font);
        GlHelper.drawText("Toggle", innerX + Math.max(0.0f, (segmentWidth - toggleWidth) / 2.0f),
                labelY, font, withAlpha(EpsilonGuiTheme.ON_SECONDARY_CONTAINER, a));
        GlHelper.drawText("Hold", innerX + segmentWidth + Math.max(0.0f, (segmentWidth - holdWidth) / 2.0f),
                labelY, font, withAlpha(EpsilonGuiTheme.TEXT_MUTED, a));
    }

    private void renderSettings(GuiGraphics guiGraphics, int mouseX, int mouseY, float s, float a) {
        guiGraphics.pose().pushPose();
        try {
            guiGraphics.enableScissor(this.viewportX, this.viewportY,
                    this.viewportX + this.viewportWidth, this.viewportY + this.viewportHeight);
            float rowY = this.viewportY - this.scrollOffset;
            SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
            List<Setting<?>> settings = this.module.getSettings();
            if (settings == null) {
                return;
            }
            for (Setting<?> setting : settings) {
                if (!isDisplayable(setting)) {
                    continue;
                }
                float rowHeight = rowHeight(setting, s);
                if (rowY + rowHeight >= this.viewportY
                        && rowY <= this.viewportY + this.viewportHeight) {
                    float hover = animate(this.rowHover.getOrDefault(setting, 0.0f),
                            mouseX >= this.viewportX && mouseX <= this.viewportX + this.rowWidth
                                    && mouseY >= rowY && mouseY <= rowY + rowHeight ? 1.0f : 0.0f,
                            0.3f);
                    this.rowHover.put(setting, hover);
                    int surface = lerpArgb(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB,
                            EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, hover);
                    RenderUtil.drawRoundedRect(guiGraphics.pose(), this.viewportX, rowY,
                            this.rowWidth, rowHeight,
                            Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s), withAlpha(surface, a));
                    int contentHeight = Math.max(0, registry.getHeightForScroll(setting, s));
                    float contentY = rowY + Math.max(0.0f, (rowHeight - contentHeight) / 2.0f);
                    registry.render(guiGraphics, setting, this.settingX, Math.round(contentY),
                            this.settingWidth, mouseX, mouseY, a, s);
                }
                rowY += rowHeight + Math.max(0.0f, EpsilonGuiTheme.ROW_GAP * s);
            }
        } finally {
            guiGraphics.disableScissor();
            guiGraphics.pose().popPose();
        }
    }

    private void renderScrollbar(GuiGraphics guiGraphics, float s, float a) {
        float trackHeight = Math.max(0.0f, this.viewportHeight);
        if (trackHeight <= 0.0f) {
            return;
        }
        float thumbHeight = thumbHeight(s);
        float travel = Math.max(0.0f, trackHeight - thumbHeight);
        float thumbY = this.viewportY + travel * GuiScrollBarUtils.scrollRatio(this.scrollOffset, this.maxScroll);
        float hover = clamp01(this.scrollbarHoverAlpha);
        float width = Math.max(0.0f,
                (GuiScrollBarUtils.WIDTH + (GuiScrollBarUtils.HOVER_WIDTH - GuiScrollBarUtils.WIDTH) * hover) * s);
        float baseX = this.viewportX + this.viewportWidth - GuiScrollBarUtils.RIGHT_INSET * s;
        float x = baseX - (width - GuiScrollBarUtils.WIDTH * s) / 2.0f;
        int color = lerpArgb(withAlpha(EpsilonGuiTheme.OUTLINE, 64),
                withAlpha(EpsilonGuiTheme.PRIMARY, 190), hover);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, thumbY, width, thumbHeight,
                Math.max(0.0f, width / 2.0f), withAlpha(color, a));
    }

    public boolean isMouseOver(int mouseX, int mouseY) {
        return this.hasLayout && mouseX >= this.panelX && mouseX <= this.panelX + this.panelWidth
                && mouseY >= this.panelY && mouseY <= this.panelY + this.panelHeight;
    }

    public boolean mouseClicked(int mouseX, int mouseY, int button) {
        if (!isMouseOver(mouseX, mouseY) || this.module == null) {
            return false;
        }
        float s = this.scale;

        boolean overKeybind = contains(mouseX, mouseY, this.keybindX, this.keybindY,
                this.keybindSize, this.keybindSize);
        if (this.binding) {
            this.binding = false;
            if (overKeybind) {
                return true;
            }
        }

        if (button == 0 && this.maxScroll > 0.0f && this.viewportHeight > 0
                && contains(mouseX, mouseY,
                        this.viewportX + this.viewportWidth - GuiScrollBarUtils.HIT_WIDTH * this.scale,
                        this.viewportY, GuiScrollBarUtils.HIT_WIDTH * this.scale, this.viewportHeight)) {
            this.draggingScrollbar = true;
            float thumbY = thumbTopY();
            this.dragOffset = mouseY >= thumbY && mouseY <= thumbY + thumbHeight(s)
                    ? mouseY - thumbY : thumbHeight(s) / 2.0f;
            if (mouseY < thumbY || mouseY > thumbY + thumbHeight(s)) {
                scrollToThumbTop(mouseY - this.dragOffset);
            }
            return true;
        }

        if (button == 0 && overKeybind) {
            this.binding = true;
            return true;
        }
        if (button != 0 || mouseX < this.viewportX || mouseX > this.viewportX + this.viewportWidth
                || mouseY < this.viewportY || mouseY > this.viewportY + this.viewportHeight) {
            return false;
        }

        List<Setting<?>> settings = this.module.getSettings();
        if (settings == null) {
            return false;
        }
        SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
        float rowY = this.viewportY - this.scrollOffset;
        for (Setting<?> setting : settings) {
            if (!isDisplayable(setting)) {
                continue;
            }
            float rowHeight = rowHeight(setting, s);
            if (mouseY >= rowY && mouseY <= rowY + rowHeight) {
                int contentHeight = Math.max(0, registry.getHeightForScroll(setting, s));
                int contentY = Math.round(rowY + Math.max(0.0f, (rowHeight - contentHeight) / 2.0f));
                if (registry.onClick(setting, this.settingX, contentY, this.settingWidth,
                        mouseX, mouseY, button, s)) {
                    return true;
                }
            }
            rowY += rowHeight + Math.max(0.0f, EpsilonGuiTheme.ROW_GAP * s);
        }
        return false;
    }

    public boolean mouseReleased(int mouseX, int mouseY, int button) {
        boolean consumed = this.draggingScrollbar;
        this.draggingScrollbar = false;
        forwardMouseRelease(mouseX, mouseY, button);
        return consumed;
    }

    public boolean mouseDragged(int mouseX, int mouseY, int button) {
        if (this.draggingScrollbar && this.maxScroll > 0.0f && this.viewportHeight > 0) {
            scrollToThumbTop(mouseY - this.dragOffset);
            this.scrollVelocity = 0.0f;
            return true;
        }
        forwardMouseMove(mouseX, mouseY);
        return false;
    }

    public void mouseMoved(double mouseX, double mouseY) {
        forwardMouseMove(mouseX, mouseY);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.module == null || this.maxScroll <= 0.0f
                || !contains(mouseX, mouseY, this.viewportX, this.viewportY,
                        this.viewportWidth, this.viewportHeight)) {
            return false;
        }
        this.scrollVelocity = GuiScrollBarUtils.wheelVelocity(this.scrollVelocity, scrollY,
                SCROLL_STEP * this.scale);
        return true;
    }

    /** 键位捕获模式下由宿主 Screen 转发键盘事件。 */
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.binding || this.module == null) {
            return false;
        }
        this.binding = false;
        if (keyCode == 256) {
            return true;
        }
        this.module.setKey(keyCode == 259 || keyCode == 261 ? -1 : keyCode);
        return true;
    }

    private void forwardMouseMove(double mouseX, double mouseY) {
        if (this.module == null || this.module.getSettings() == null) {
            return;
        }
        for (Setting<?> setting : this.module.getSettings()) {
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
        if (this.module == null || this.module.getSettings() == null) {
            return;
        }
        for (Setting<?> setting : this.module.getSettings()) {
            if (!isDisplayable(setting)) {
                continue;
            }
            SettingRenderer renderer = SettingRendererRegistry.getInstance().findRenderer(setting);
            if (renderer != null) {
                renderer.onMouseRelease(mouseX, mouseY, button);
            }
        }
    }

    private void updateScroll() {
        this.scrollTarget = GuiScrollBarUtils.advanceScroll(this.scrollTarget, this.scrollVelocity,
                0.5f, this.maxScroll);
        this.scrollVelocity = GuiScrollBarUtils.decayVelocity(this.scrollVelocity, SCROLL_STOP_VELOCITY);
        this.scrollTarget = GuiScrollBarUtils.clamp(this.scrollTarget, 0.0f, this.maxScroll);
        this.scrollOffset = Math.abs(this.scrollOffset - this.scrollTarget) > 0.01f
                ? LerpUtil.smoothLerp(this.scrollOffset, this.scrollTarget, 0.35f) : this.scrollTarget;
        this.scrollOffset = GuiScrollBarUtils.clamp(this.scrollOffset, 0.0f, this.maxScroll);
    }

    private void updateAnimations(int mouseX, int mouseY, float s) {
        this.keybindHoverAlpha = animate(this.keybindHoverAlpha,
                contains(mouseX, mouseY, this.keybindX, this.keybindY,
                        this.keybindSize, this.keybindSize) ? 1.0f : 0.0f, 0.3f);
        this.bindFocusAlpha = animate(this.bindFocusAlpha, this.binding ? 1.0f : 0.0f, 0.25f);
        boolean overTrack = this.maxScroll > 0.0f && contains(mouseX, mouseY,
                this.viewportX + this.viewportWidth - GuiScrollBarUtils.HIT_WIDTH * s,
                this.viewportY, GuiScrollBarUtils.HIT_WIDTH * s, this.viewportHeight);
        this.scrollbarHoverAlpha = animate(this.scrollbarHoverAlpha,
                this.draggingScrollbar || overTrack ? 1.0f : 0.0f, 0.2f);
    }

    private float thumbHeight(float s) {
        return GuiScrollBarUtils.thumbHeight(this.viewportHeight, this.totalContentHeight,
                Math.max(0.0f, GuiScrollBarUtils.MIN_THUMB_HEIGHT * s));
    }

    private float thumbTopY() {
        float travel = Math.max(0.0f, this.viewportHeight - thumbHeight(this.scale));
        return this.viewportY + travel * GuiScrollBarUtils.scrollRatio(this.scrollOffset, this.maxScroll);
    }

    private void scrollToThumbTop(float thumbTopY) {
        float travel = Math.max(0.0f, this.viewportHeight - thumbHeight(this.scale));
        this.scrollOffset = this.scrollTarget = travel <= 0.0f ? 0.0f
                : GuiScrollBarUtils.scrollFromThumbTopY(thumbTopY, this.viewportY, travel, this.maxScroll);
    }

    private float rowHeight(Setting<?> setting, float s) {
        int contentHeight = Math.max(0,
                SettingRendererRegistry.getInstance().getHeightForScroll(setting, s));
        return Math.max(Math.max(0.0f, ROW_HEIGHT * s), contentHeight);
    }

    private float calculateContentHeight(Module target, float s) {
        List<Setting<?>> settings = target.getSettings();
        if (settings == null) {
            return 0.0f;
        }
        float total = 0.0f;
        for (Setting<?> setting : settings) {
            if (isDisplayable(setting)) {
                total += rowHeight(setting, s) + Math.max(0.0f, EpsilonGuiTheme.ROW_GAP * s);
            }
        }
        return Math.max(0.0f, total);
    }

    private String getDescription() {
        if (this.description != null) {
            return this.description;
        }
        Category category = this.module.getCategory();
        return category == null ? this.module.getName() : category.displayName;
    }

    private static boolean isDisplayable(Setting<?> setting) {
        return setting.getVisibility() == null || setting.getVisibility().displayable();
    }

    private static boolean contains(double x, double y, float rx, float ry, float rw, float rh) {
        return rw >= 0.0f && rh >= 0.0f && x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    private static float animate(float current, float target, float progress) {
        return Math.abs(target - current) <= 0.001f
                ? target : LerpUtil.smoothLerp(current, target, progress);
    }

    private static void drawEllipsized(String text, float x, float y, float maxWidth,
                                       FontRenderer font, int color) {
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

    private static String compactBindName(String name) {
        if (name == null || name.isEmpty()) {
            return "None";
        }
        if ("None".equals(name) || "Unknown".equals(name)) {
            return "None";
        }
        String spaced = name.replaceAll("(?<=[a-z0-9])(?=[A-Z])", " ");
        String[] parts = spaced.split("[^A-Za-z0-9]+");
        StringBuilder initials = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty() && Character.isLetterOrDigit(part.charAt(0))) {
                initials.append(Character.toUpperCase(part.charAt(0)));
            }
            if (initials.length() == 3) {
                break;
            }
        }
        if (initials.length() >= 2) {
            return initials.toString();
        }
        String compact = name.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        if (compact.isEmpty()) {
            return name.length() > 3 ? name.substring(0, 3) : name;
        }
        return compact.length() > 3 ? compact.substring(0, 3) : compact;
    }

    private static int withAlpha(Color color, float alpha) {
        return withAlpha(color.getRGB(), alpha);
    }

    private static int withAlpha(int argb, float alpha) {
        int a = Math.round(((argb >>> 24) & 0xFF) * clamp01(alpha));
        return (Math.max(0, Math.min(255, a)) << 24) | argb & 0xFFFFFF;
    }

    private static int lerpArgb(int from, int to, float progress) {
        float t = clamp01(progress);
        int a = channel(from >>> 24, to >>> 24, t);
        int r = channel(from >>> 16, to >>> 16, t);
        int g = channel(from >>> 8, to >>> 8, t);
        int b = channel(from, to, t);
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int channel(int from, int to, float progress) {
        int a = from & 0xFF;
        int b = to & 0xFF;
        return Math.max(0, Math.min(255, Math.round(a + (b - a) * progress)));
    }

    private static float clamp01(float value) {
        return value < 0.0f ? 0.0f : (value > 1.0f ? 1.0f : value);
    }
}
