package shit.zen.gui.panel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.gui.PanelClickGui;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Rectangle;
import shit.zen.render.Renderer;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 {@code gui/panel/view/ModuleListPanel} 与
 * {@code gui/panel/component/ModuleRow} 的 1.20.1 实现：仅列出当前分类的模块，
 * 双行卡片、行内 MD3 开关、顶部搜索框和惯性滚动列表。
 */
public class ModuleListPanel {

    private static final float ROW_HEIGHT = 34.0f;
    private static final float ROW_GAP = 3.0f;
    private static final float VIEWPORT_INSET = 3.0f;
    private static final float HEADER_HEIGHT = 34.0f;
    private static final float VIEWPORT_BOTTOM_GAP = 6.0f;
    private static final float TITLE_INSET = 6.0f;
    private static final float CARD_RADIUS = 9.0f;
    private static final float ROW_LABEL_INSET = 9.0f;
    private static final float ROW_TRAILING_INSET = 5.0f;
    private static final float LINE_GAP = 2.0f;
    private static final float KEYBIND_CLIP_WIDTH = 40.0f;
    private static final float KEYBIND_TOGGLE_GAP = 8.0f;
    private static final float SWITCH_WIDTH = 26.0f;
    private static final float SWITCH_HEIGHT = 16.0f;
    private static final float SEARCH_WIDTH = 76.0f;
    private static final float SEARCH_HEIGHT = 18.0f;
    private static final float SEARCH_TOP = 8.0f;
    private static final float SWITCH_STATE_LAYER_SIZE = 20.0f;
    private static final float SCROLL_TRACK_WIDTH = 10.0f;
    private static final float SCROLL_MIN_THUMB = 10.0f;
    private static final float SCROLL_IDLE_WIDTH = 3.5f;
    private static final float SCROLL_HOVER_WIDTH = 2.5f;
    private static final float SCROLL_RIGHT_INSET = 2.5f;
    private static final long MARQUEE_PERIOD_MS = 5000L;
    private static final long MARQUEE_PAUSE_MS = 800L;

    private final Map<Module, Float> hoverAnimations = new HashMap<>();
    private final Map<Module, Float> selectedAnimations = new HashMap<>();
    private final Map<Module, Float> toggleAnimations = new HashMap<>();
    private final Map<Module, Float> switchHoverAnimations = new HashMap<>();
    private final List<Module> categoryModules = new ArrayList<>();
    private final List<Module> visibleModules = new ArrayList<>();

    private Module hoveredModule;
    private Category currentCategory;
    private String searchQuery = "";
    private float searchHover;
    private float lastScale = 1.0f;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;

    private float scrollOffset = 0.0f;
    private float scrollTarget = 0.0f;
    private float totalContentHeight = 0.0f;
    private float scrollVelocity = 0.0f;
    private float scrollTrackX = 0.0f;
    private float scrollTrackY = 0.0f;
    private float scrollTrackHeight = 0.0f;
    private float scrollThumbHeight = 0.0f;
    private float scrollMaxScroll = 0.0f;
    private float scrollbarHover;
    private boolean isDraggingScrollbar;
    private float scrollbarDragOffset;

    /** 更新搜索词；搜索只在当前分类模块内进行。 */
    public void setSearchQuery(String query) {
        this.searchQuery = query == null ? "" : query;
        this.rebuildVisibleModules();
        this.scrollOffset = 0.0f;
        this.scrollTarget = 0.0f;
        this.scrollVelocity = 0.0f;
    }

    public void render(GuiGraphics guiGraphics, int x, int y, int width, int height,
                       int mouseX, int mouseY, Category category, float scale, float alpha) {
        float safeScale = Math.max(0.01f, scale);
        float opacity = clamp01(alpha);
        this.panelX = x;
        this.panelY = y;
        this.panelWidth = Math.max(0, width);
        this.panelHeight = Math.max(0, height);

        if (Math.abs(safeScale - this.lastScale) > 0.001f) {
            this.rescaleScroll(safeScale);
            this.lastScale = safeScale;
        }
        if (category != this.currentCategory) {
            this.updateCategory(category);
        }

        if (Math.abs(this.scrollVelocity) > 0.01f) {
            this.scrollTarget += this.scrollVelocity * 0.5f;
            this.scrollVelocity *= 0.86f;
            if (Math.abs(this.scrollVelocity) < 0.3f) {
                this.scrollVelocity = 0.0f;
            }
        }

        float vx = this.viewportX(safeScale);
        float vy = this.viewportY(safeScale);
        float vw = this.viewportWidth(safeScale);
        float vh = this.viewportHeight(safeScale);
        this.totalContentHeight = this.visibleModules.size() * this.rowPitch(safeScale);
        this.clampScroll(safeScale);
        this.scrollOffset = Math.abs(this.scrollOffset - this.scrollTarget) > 0.01f
                ? LerpUtil.smoothLerp(this.scrollOffset, this.scrollTarget, 0.35f) : this.scrollTarget;
        this.updateScrollbarGeometry(vx, vy, vw, vh, safeScale);

        float searchTarget = isPointInRect(mouseX, mouseY, this.searchX(safeScale), this.searchY(safeScale),
                Math.max(0.0f, SEARCH_WIDTH * safeScale), Math.max(0.0f, SEARCH_HEIGHT * safeScale)) ? 1.0f : 0.0f;
        this.searchHover = LerpUtil.smoothLerp(this.searchHover, searchTarget, 0.2f);

        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.panelX, this.panelY,
                Math.max(0, this.panelWidth), Math.max(0, this.panelHeight),
                Math.max(0.0f, EpsilonGuiTheme.SECTION_RADIUS * safeScale),
                applyAlpha(EpsilonGuiTheme.SURFACE_DIM.getRGB(), opacity));

        Renderer.render(guiGraphics, drawContext -> {
            this.drawHeader(guiGraphics, safeScale, opacity);
            this.drawSearchField(guiGraphics, safeScale, opacity);
            drawContext.save();
            drawContext.clip(Rectangle.ofXYWH(vx, vy, vw, vh));
            this.drawRows(guiGraphics, vx, vy, vw, vh, mouseX, mouseY, opacity, safeScale);
            drawContext.restore();
            this.drawScrollbar(mouseX, mouseY, safeScale, opacity);
        });
    }

    private void updateCategory(Category category) {
        this.currentCategory = category;
        this.hoveredModule = null;
        this.categoryModules.clear();
        if (category != null) {
            List<Module> modules = ZenClient.instance.getModuleManager().getModules();
            for (Module module : modules) {
                if (module.getCategory() == category) {
                    this.categoryModules.add(module);
                }
            }
            this.categoryModules.sort(Comparator.comparing(Module::getName));
        }
        this.rebuildVisibleModules();
        this.scrollOffset = 0.0f;
        this.scrollTarget = 0.0f;
        this.scrollVelocity = 0.0f;
    }

    private void rebuildVisibleModules() {
        this.visibleModules.clear();
        String lowered = this.searchQuery.trim().toLowerCase(Locale.ROOT);
        for (Module module : this.categoryModules) {
            if (lowered.isEmpty()
                    || module.getName().toLowerCase(Locale.ROOT).contains(lowered)
                    || module.getCategory().displayName.toLowerCase(Locale.ROOT).contains(lowered)) {
                this.visibleModules.add(module);
            }
        }
    }

    private void drawHeader(GuiGraphics guiGraphics, float scale, float alpha) {
        FontRenderer titleFont = FontPresets.epsilonDefault(15.0f * scale);
        FontRenderer subtitleFont = FontPresets.epsilonDefault(10.5f * scale);
        String title = this.currentCategory == null ? "Modules" : this.currentCategory.displayName;
        GlHelper.drawText(title, this.panelX + TITLE_INSET * scale,
                this.panelY + 9.0f * scale, titleFont,
                applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY.getRGB(), alpha));

        String count = this.visibleModules.size() + " MODULES";
        float countWidth = GlHelper.getStringWidth(count, subtitleFont);
        float countX = this.panelX + this.panelWidth - countWidth
                - (SEARCH_WIDTH + 2.0f * TITLE_INSET) * scale;
        GlHelper.drawText(count, Math.max(this.panelX + TITLE_INSET * scale, countX),
                this.panelY + 21.0f * scale, subtitleFont,
                applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY.getRGB(), 0.75f * alpha));
    }

    private void drawSearchField(GuiGraphics guiGraphics, float scale, float alpha) {
        float x = this.searchX(scale);
        float y = this.searchY(scale);
        float w = Math.max(0.0f, SEARCH_WIDTH * scale);
        float h = Math.max(0.0f, SEARCH_HEIGHT * scale);
        int surface = lerpArgb(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH.getRGB(),
                EpsilonGuiTheme.PRIMARY_CONTAINER.getRGB(), this.searchHover * 0.5f);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, w, h,
                Math.max(0.0f, Math.min(w, h) / 2.0f), applyAlpha(surface, alpha));

        boolean placeholder = this.searchQuery.isEmpty();
        String text = placeholder ? "Search" : this.searchQuery;
        FontRenderer font = FontPresets.epsilonDefault(9.5f * scale);
        float textHeight = Math.max(0.0f, GlHelper.getFontAscent(font));
        float textY = y + Math.max(0.0f, (h - textHeight) / 2.0f);
        int color = placeholder ? EpsilonGuiTheme.TEXT_MUTED.getRGB() : EpsilonGuiTheme.TEXT_PRIMARY.getRGB();
        float maxWidth = Math.max(0.0f, w - 16.0f * scale);
        GlHelper.drawText(clipText(text, font, maxWidth), x + 8.0f * scale, textY, font,
                applyAlpha(color, alpha));
    }

    private void drawRows(GuiGraphics guiGraphics, float vx, float vy, float vw, float vh,
                          int mouseX, int mouseY, float alpha, float scale) {
        if (this.visibleModules.isEmpty()) {
            FontRenderer emptyFont = FontPresets.epsilonDefault(12.0f * scale);
            GlHelper.drawText("No modules", vx + 8.0f * scale, vy + 16.0f * scale, emptyFont,
                    applyAlpha(EpsilonGuiTheme.TEXT_MUTED.getRGB(), alpha));
            return;
        }

        float rowWidth = Math.max(0.0f, vw - (this.scrollMaxScroll > 0.0f
                ? SCROLL_TRACK_WIDTH * scale : 0.0f));
        float rowHeight = Math.max(0.0f, ROW_HEIGHT * scale);
        float pitch = this.rowPitch(scale);
        float radius = Math.max(0.0f, CARD_RADIUS * scale);
        FontRenderer nameFont = FontPresets.epsilonDefault(16.0f * scale);
        FontRenderer subtitleFont = FontPresets.epsilonDefault(12.0f * scale);
        FontRenderer keybindFont = FontPresets.epsilonDefault(9.0f * scale);
        float titleHeight = Math.max(0.0f, GlHelper.getFontAscent(nameFont));
        float subtitleHeight = Math.max(0.0f, GlHelper.getFontAscent(subtitleFont));
        float textBlock = titleHeight + LINE_GAP * scale + subtitleHeight;

        for (int i = 0; i < this.visibleModules.size(); i++) {
            Module module = this.visibleModules.get(i);
            float rowY = vy + i * pitch - this.scrollOffset;
            if (rowY + rowHeight < vy || rowY > vy + vh) {
                continue;
            }

            float hover = LerpUtil.lerp(this.hoverAnimations.getOrDefault(module, 0.0f),
                    isPointInRect(mouseX, mouseY, vx, rowY, rowWidth, rowHeight) ? 1.0f : 0.0f, 0.12f);
            this.hoverAnimations.put(module, hover);
            float selected = LerpUtil.lerp(this.selectedAnimations.getOrDefault(module, 0.0f),
                    module == this.hoveredModule ? 1.0f : 0.0f, 0.16f);
            this.selectedAnimations.put(module, selected);
            float toggle = LerpUtil.lerp(this.toggleAnimations.getOrDefault(module, module.isEnabled() ? 1.0f : 0.0f),
                    module.isEnabled() ? 1.0f : 0.0f, 0.18f);
            this.toggleAnimations.put(module, toggle);

            float switchX = vx + rowWidth - ROW_TRAILING_INSET * scale - SWITCH_WIDTH * scale;
            float switchY = rowY + (rowHeight - SWITCH_HEIGHT * scale) / 2.0f;
            float switchHover = LerpUtil.lerp(this.switchHoverAnimations.getOrDefault(module, 0.0f),
                    isPointInRect(mouseX, mouseY, switchX - 2.0f * scale, switchY - 2.0f * scale,
                            SWITCH_WIDTH * scale + 4.0f * scale, SWITCH_HEIGHT * scale + 4.0f * scale)
                            ? 1.0f : 0.0f, 0.16f);
            this.switchHoverAnimations.put(module, switchHover);

            int surface = lerpArgb(EpsilonGuiTheme.SURFACE_CONTAINER.getRGB(),
                    EpsilonGuiTheme.SURFACE_CONTAINER_HIGH.getRGB(), hover);
            RenderUtil.drawRoundedRect(guiGraphics.pose(), vx, rowY, rowWidth, rowHeight, radius,
                    applyAlpha(surface, alpha));
            if (selected > 0.01f) {
                RenderUtil.drawRoundedRect(guiGraphics.pose(), vx, rowY, rowWidth, rowHeight, radius,
                        withAlphaInt(EpsilonGuiTheme.PRIMARY.getRGB(), (int) (42.0f * selected * alpha)));
            }

            float titleY = rowY + Math.max(0.0f, (rowHeight - textBlock) / 2.0f);
            float subtitleY = titleY + titleHeight + LINE_GAP * scale;
            int titleColor = lerpArgb(EpsilonGuiTheme.TEXT_PRIMARY.getRGB(),
                    EpsilonGuiTheme.ON_PRIMARY_CONTAINER.getRGB(), selected);
            int subtitleColor = lerpArgb(EpsilonGuiTheme.TEXT_SECONDARY.getRGB(),
                    withAlphaInt(EpsilonGuiTheme.ON_PRIMARY_CONTAINER.getRGB(), 180), selected);
            GlHelper.drawText(module.getName(), vx + ROW_LABEL_INSET * scale, titleY, nameFont,
                    applyAlpha(titleColor, alpha));
            GlHelper.drawText(module.getCategory().displayName, vx + ROW_LABEL_INSET * scale,
                    subtitleY, subtitleFont, applyAlpha(subtitleColor, alpha));

            String bindName = module.getBind().getName();
            if (bindName != null && !bindName.isEmpty() && !bindName.equalsIgnoreCase("None")) {
                String upperName = bindName.toUpperCase(Locale.ROOT);
                float availableWidth = Math.max(0.0f, KEYBIND_CLIP_WIDTH * scale);
                float keyRight = switchX - KEYBIND_TOGGLE_GAP * scale;
                float keyWidth = Math.max(0.0f, GlHelper.getStringWidth(upperName, keybindFont));
                int keyColor = applyAlpha(EpsilonGuiTheme.TEXT_MUTED.getRGB(), alpha);
                if (keyWidth <= availableWidth + 0.5f) {
                    GlHelper.drawText(upperName, keyRight - keyWidth, subtitleY, keybindFont, keyColor);
                } else if (availableWidth > 0.0f) {
                    float overflow = Math.max(0.0f, keyWidth - availableWidth);
                    float offset = Math.max(0.0f, Math.min(overflow, overflow * marqueePhase()));
                    GlHelper.drawText(visibleSlice(keybindFont, upperName, availableWidth, offset),
                            keyRight - availableWidth, subtitleY, keybindFont, keyColor);
                }
            }

            this.drawSwitch(switchX, switchY, toggle, switchHover, scale, alpha);
        }
    }

    private void drawSwitch(float x, float y, float toggle, float hover,
                            float scale, float alpha) {
        float w = Math.max(0.0f, SWITCH_WIDTH * scale);
        float h = Math.max(0.0f, SWITCH_HEIGHT * scale);
        float radius = Math.max(0.0f, h / 2.0f);
        int trackColor = lerpArgb(EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST.getRGB(),
                EpsilonGuiTheme.PRIMARY.getRGB(), toggle);

        float knobSize = Math.max(0.0f, (8.0f + 4.0f * toggle) * scale);
        float stretch = Math.max(0.0f, 4.0f * toggle * (1.0f - toggle) * scale);
        float knobWidth = Math.max(0.0f, knobSize + 3.5f * stretch);
        float inset = (4.0f - 2.0f * toggle) * scale;
        float knobMinX = x + inset + knobWidth / 2.0f;
        float knobMaxX = Math.max(knobMinX, x + w - inset - knobWidth / 2.0f);
        float knobCenterX = knobMinX + (knobMaxX - knobMinX) * toggle;
        float knobCenterY = y + h / 2.0f;

        if (hover > 0.01f) {
            float halo = Math.max(0.0f, SWITCH_STATE_LAYER_SIZE * scale);
            GlHelper.drawRoundedRect(knobCenterX - halo / 2.0f, knobCenterY - halo / 2.0f,
                    halo, halo, Math.max(0.0f, halo / 2.0f),
                    GlHelper.toPaint(withAlphaInt(EpsilonGuiTheme.TEXT_PRIMARY.getRGB(),
                            (int) (18.0f * hover * alpha))));
        }

        if (toggle < 0.99f) {
            float outline = Math.max(0.0f, scale);
            int edgeColor = lerpArgb(EpsilonGuiTheme.OUTLINE.getRGB(),
                    EpsilonGuiTheme.TEXT_PRIMARY.getRGB(), Math.min(1.0f, hover * 0.35f));
            GlHelper.drawRoundedRect(x - outline, y - outline,
                    Math.max(0.0f, w + 2.0f * outline), Math.max(0.0f, h + 2.0f * outline),
                    Math.max(0.0f, radius + outline),
                    GlHelper.toPaint(withAlphaInt(edgeColor, (int) (168.0f * (1.0f - toggle) * alpha))));
            GlHelper.drawRoundedRect(x + outline, y + outline,
                    Math.max(0.0f, w - 2.0f * outline), Math.max(0.0f, h - 2.0f * outline),
                    Math.max(0.0f, radius - outline), GlHelper.toPaint(applyAlpha(trackColor, alpha)));
        } else {
            GlHelper.drawRoundedRect(x, y, w, h, radius, GlHelper.toPaint(applyAlpha(trackColor, alpha)));
        }

        int knobColor = lerpArgb(EpsilonGuiTheme.OUTLINE.getRGB(), EpsilonGuiTheme.ON_PRIMARY.getRGB(), toggle);
        GlHelper.drawRoundedRect(knobCenterX - knobWidth / 2.0f, knobCenterY - knobSize / 2.0f,
                knobWidth, knobSize, Math.max(0.0f, knobSize / 2.0f),
                GlHelper.toPaint(applyAlpha(knobColor, alpha)));
    }

    private void updateScrollbarGeometry(float vx, float vy, float vw, float vh, float scale) {
        this.scrollTrackX = vx + Math.max(0.0f, vw - SCROLL_TRACK_WIDTH * scale);
        this.scrollTrackY = vy;
        this.scrollTrackHeight = Math.max(0.0f, vh);
        this.scrollMaxScroll = Math.max(0.0f, this.totalContentHeight - this.scrollTrackHeight);
        float ratio = this.totalContentHeight > 0.0f
                ? this.scrollTrackHeight / this.totalContentHeight : 0.0f;
        this.scrollThumbHeight = Math.min(Math.max(SCROLL_MIN_THUMB * scale, ratio * this.scrollTrackHeight),
                this.scrollTrackHeight);
    }

    private void drawScrollbar(int mouseX, int mouseY, float scale, float alpha) {
        if (this.scrollMaxScroll <= 0.0f) {
            this.scrollbarHover = 0.0f;
            return;
        }
        boolean hovered = isPointInRect(mouseX, mouseY, this.scrollTrackX, this.scrollTrackY,
                Math.max(0.0f, SCROLL_TRACK_WIDTH * scale), this.scrollTrackHeight);
        float target = this.isDraggingScrollbar || hovered ? 1.0f : 0.0f;
        this.scrollbarHover = LerpUtil.smoothLerp(this.scrollbarHover, target, 0.2f);

        float width = Math.max(0.0f, (SCROLL_IDLE_WIDTH
                + (SCROLL_HOVER_WIDTH - SCROLL_IDLE_WIDTH) * this.scrollbarHover) * scale);
        float x = this.scrollTrackX + Math.max(0.0f, SCROLL_TRACK_WIDTH * scale)
                - SCROLL_RIGHT_INSET * scale - width;
        float travel = Math.max(0.0f, this.scrollTrackHeight - this.scrollThumbHeight);
        float ratio = Math.max(0.0f, Math.min(1.0f, this.scrollOffset / this.scrollMaxScroll));
        float thumbY = this.scrollTrackY + ratio * travel;
        int color = lerpArgb(applyAlpha(EpsilonGuiTheme.OUTLINE.getRGB(), 0.35f),
                EpsilonGuiTheme.PRIMARY.getRGB(), this.scrollbarHover);
        GlHelper.drawRoundedRect(x, thumbY, width, Math.max(0.0f, this.scrollThumbHeight),
                Math.max(0.0f, width / 2.0f),
                GlHelper.toPaint(applyAlpha(color, alpha)));
    }

    public boolean onMouseClick(int mouseX, int mouseY, Category category, int button, float scale) {
        float safeScale = Math.max(0.01f, scale);
        if (category != this.currentCategory) {
            this.updateCategory(category);
        }
        this.scrollVelocity = 0.0f;
        float vx = this.viewportX(safeScale);
        float vy = this.viewportY(safeScale);
        float vw = this.viewportWidth(safeScale);
        float vh = this.viewportHeight(safeScale);

        if (button == 0 && isPointInRect(mouseX, mouseY, this.searchX(safeScale), this.searchY(safeScale),
                Math.max(0.0f, SEARCH_WIDTH * safeScale), Math.max(0.0f, SEARCH_HEIGHT * safeScale))) {
            return true;
        }

        this.updateScrollbarGeometry(vx, vy, vw, vh, safeScale);
        if (this.scrollMaxScroll > 0.0f
                && isPointInRect(mouseX, mouseY, this.scrollTrackX, this.scrollTrackY,
                        Math.max(0.0f, SCROLL_TRACK_WIDTH * safeScale), this.scrollTrackHeight)) {
            float travel = Math.max(0.0f, this.scrollTrackHeight - this.scrollThumbHeight);
            float ratio = this.scrollOffset / this.scrollMaxScroll;
            float thumbY = this.scrollTrackY + Math.max(0.0f, Math.min(1.0f, ratio)) * travel;
            this.isDraggingScrollbar = true;
            this.scrollbarDragOffset = mouseY >= thumbY && mouseY <= thumbY + this.scrollThumbHeight
                    ? (float) mouseY - thumbY : this.scrollThumbHeight / 2.0f;
            return true;
        }

        if (!this.isMouseOverPanel(mouseX, mouseY) || button != 0 && button != 1 && button != 2) {
            return false;
        }
        float rowWidth = Math.max(0.0f, vw - (this.scrollMaxScroll > 0.0f
                ? SCROLL_TRACK_WIDTH * safeScale : 0.0f));
        for (int i = 0; i < this.visibleModules.size(); i++) {
            Module module = this.visibleModules.get(i);
            float rowY = vy + i * this.rowPitch(safeScale) - this.scrollOffset;
            if (!isPointInRect(mouseX, mouseY, vx, rowY, rowWidth, ROW_HEIGHT * safeScale)) {
                continue;
            }
            float switchX = vx + rowWidth - ROW_TRAILING_INSET * safeScale - SWITCH_WIDTH * safeScale;
            float switchY = rowY + (ROW_HEIGHT * safeScale - SWITCH_HEIGHT * safeScale) / 2.0f;
            if (button == 0 && isPointInRect(mouseX, mouseY, switchX, switchY,
                    Math.max(0.0f, SWITCH_WIDTH * safeScale), Math.max(0.0f, SWITCH_HEIGHT * safeScale))) {
                module.toggle();
                EpsilonNotificationManager.moduleToggled(module);
                PanelClickGui.panelClickGui.addToast(module.getName() + " Module "
                        + (module.isEnabled() ? "On" : "Off"));
                return true;
            }
            if (button == 0) {
                this.hoveredModule = module;
            } else if (button == 1) {
                this.hoveredModule = module;
                PanelClickGui.panelClickGui.addToast("Editing " + module.getName());
            } else {
                PanelClickGui.panelClickGui.selectModule(module);
            }
            return true;
        }
        return false;
    }

    public void onScroll(double scrollDelta, float scale) {
        float visibleHeight = this.viewportHeight(Math.max(0.01f, scale));
        if (this.totalContentHeight > visibleHeight) {
            this.scrollVelocity -= (float) scrollDelta * 24.0f * Math.max(0.01f, scale);
        }
    }

    public void onMouseDrag(double mouseX, double mouseY, float scale) {
        if (!this.isDraggingScrollbar || this.scrollMaxScroll <= 0.0f) {
            return;
        }
        float travel = Math.max(0.0f, this.scrollTrackHeight - this.scrollThumbHeight);
        if (travel <= 0.0f) {
            return;
        }
        float ratio = ((float) mouseY - this.scrollbarDragOffset - this.scrollTrackY) / travel;
        this.scrollOffset = this.scrollTarget = Math.max(0.0f, Math.min(1.0f, ratio)) * this.scrollMaxScroll;
        this.scrollVelocity = 0.0f;
    }

    public void onMouseRelease() {
        this.isDraggingScrollbar = false;
    }

    public boolean isMouseOverPanel(int mouseX, int mouseY) {
        return isPointInRect(mouseX, mouseY, this.panelX, this.panelY,
                Math.max(0, this.panelWidth), Math.max(0, this.panelHeight));
    }

    public Module getHoveredModule() {
        return this.hoveredModule;
    }

    public void setHoveredModule(Module module) {
        this.hoveredModule = module;
    }

    private float viewportX(float scale) {
        return this.panelX + VIEWPORT_INSET * scale;
    }

    private float viewportY(float scale) {
        return this.panelY + HEADER_HEIGHT * scale;
    }

    private float viewportWidth(float scale) {
        return Math.max(0.0f, this.panelWidth - 2.0f * VIEWPORT_INSET * scale);
    }

    private float viewportHeight(float scale) {
        return Math.max(0.0f, this.panelHeight - HEADER_HEIGHT * scale - VIEWPORT_BOTTOM_GAP * scale);
    }

    private float rowPitch(float scale) {
        return Math.max(0.0f, (ROW_HEIGHT + ROW_GAP) * scale);
    }

    private float searchX(float scale) {
        return this.panelX + this.panelWidth - (TITLE_INSET + SEARCH_WIDTH) * scale;
    }

    private float searchY(float scale) {
        return this.panelY + SEARCH_TOP * scale;
    }

    private void clampScroll(float scale) {
        float maxScroll = Math.max(0.0f, this.totalContentHeight - this.viewportHeight(scale));
        this.scrollOffset = Math.max(0.0f, Math.min(maxScroll, this.scrollOffset));
        this.scrollTarget = Math.max(0.0f, Math.min(maxScroll, this.scrollTarget));
    }

    private void rescaleScroll(float scale) {
        if (this.lastScale <= 0.0f) {
            return;
        }
        float ratio = scale / this.lastScale;
        this.scrollVelocity = 0.0f;
        this.scrollOffset *= ratio;
        this.scrollTarget *= ratio;
        this.totalContentHeight = this.visibleModules.size() * this.rowPitch(scale);
        this.clampScroll(scale);
    }

    private String clipText(String text, FontRenderer font, float maxWidth) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (GlHelper.getStringWidth(text, font) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        String candidate = text;
        while (!candidate.isEmpty() && GlHelper.getStringWidth(candidate + ellipsis, font) > maxWidth) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        return candidate + ellipsis;
    }

    /** 源 ModuleRow 的 5000ms 跑马灯：两端各停 800ms，单程 1700ms。 */
    private static float marqueePhase() {
        long elapsed = Math.floorMod(System.nanoTime() / 1_000_000L, MARQUEE_PERIOD_MS);
        long travel = (MARQUEE_PERIOD_MS - 2L * MARQUEE_PAUSE_MS) / 2L;
        if (elapsed < MARQUEE_PAUSE_MS) {
            return 0.0f;
        }
        if (elapsed < MARQUEE_PAUSE_MS + travel) {
            return (elapsed - MARQUEE_PAUSE_MS) / (float) travel;
        }
        if (elapsed < 2L * MARQUEE_PAUSE_MS + travel) {
            return 1.0f;
        }
        return Math.max(0.0f, 1.0f - (elapsed - 2L * MARQUEE_PAUSE_MS - travel) / (float) travel);
    }

    /** 按像素宽度裁切文本；超宽时用滚动偏移模拟源工程的 marqueeText 剪裁区。 */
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

    private static boolean isPointInRect(double x, double y, float rx, float ry, float rw, float rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    private static float clamp01(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    private int applyAlpha(int color, float alpha) {
        int origAlpha = color >> 24 & 0xFF;
        int newAlpha = Math.max(0, Math.min(255, (int) (origAlpha * clamp01(alpha))));
        return newAlpha << 24 | color & 0xFFFFFF;
    }

    private static int withAlphaInt(int color, int alpha) {
        return Math.max(0, Math.min(255, alpha)) << 24 | color & 0xFFFFFF;
    }

    private static int lerpArgb(int fromColor, int toColor, float t) {
        float factor = clamp01(t);
        float inv = 1.0f - factor;
        int a = (int) (((fromColor >> 24 & 0xFF) * inv) + ((toColor >> 24 & 0xFF) * factor));
        int r = (int) (((fromColor >> 16 & 0xFF) * inv) + ((toColor >> 16 & 0xFF) * factor));
        int g = (int) (((fromColor >> 8 & 0xFF) * inv) + ((toColor >> 8 & 0xFF) * factor));
        int b = (int) (((fromColor & 0xFF) * inv) + ((toColor & 0xFF) * factor));
        return a << 24 | r << 16 | g << 8 | b;
    }
}
