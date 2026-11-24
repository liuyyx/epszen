package shit.zen.gui;

import java.awt.Color;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;

import lombok.Getter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import shit.zen.ZenClient;
import shit.zen.gui.panel.CategoryBar;
import shit.zen.gui.panel.KeybindOverlay;
import shit.zen.gui.panel.ModuleListPanel;
import shit.zen.gui.panel.ProfileWidget;
import shit.zen.gui.panel.ScaleSwitchOverlay;
import shit.zen.gui.panel.SettingsPanel;
import shit.zen.gui.panel.setting.NumberSettingRenderer;
import shit.zen.gui.panel.setting.SettingRenderer;
import shit.zen.gui.panel.setting.SettingRendererRegistry;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Renderer;
import shit.zen.render.TextGlow;
import shit.zen.settings.Setting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Panel 风格 ClickGUI：对应 Epsilon 26.2 的 PanelScreen + PanelLayout。
 * 单窗口三栏（分类栏 / 模块列表 / 详情），MD3 配色，按屏幕尺寸计算面板大小。
 */
public class PanelClickGui extends Screen {

    // MD3Theme palette
    private static final Color SHADOW = new Color(0, 0, 0, 96);
    private static final Color SURFACE = new Color(20, 18, 24, 238);
    private static final Color SURFACE_DIM = new Color(15, 13, 19, 232);
    private static final Color SURFACE_CONTAINER = new Color(33, 31, 38, 244);
    private static final Color SURFACE_CONTAINER_HIGH = new Color(43, 41, 48, 248);
    private static final Color SECONDARY_CONTAINER = new Color(74, 68, 88, 236);
    private static final Color OUTLINE = new Color(147, 143, 153, 180);
    private static final Color OUTLINE_SOFT = new Color(147, 143, 153, 96);
    private static final Color PRIMARY = new Color(208, 188, 255);
    private static final Color ON_PRIMARY_CONTAINER = new Color(234, 221, 255);
    private static final Color TEXT_PRIMARY = new Color(230, 224, 233);
    private static final Color TEXT_SECONDARY = new Color(202, 196, 208);
    private static final Color TEXT_MUTED = new Color(147, 143, 153);

    // MD3Theme metrics
    private static final float PANEL_RADIUS = 17.0f;
    private static final float SECTION_RADIUS = 13.0f;
    private static final float CARD_RADIUS = 9.0f;
    private static final float OUTER_PADDING = 5.0f;
    private static final float SECTION_GAP = 3.0f;
    private static final float PANEL_TITLE_INSET = 6.0f;
    private static final float PANEL_SHADOW_BLUR = 24.0f;

    // PanelLayout
    private static final float PANEL_WIDTH_RATIO = 0.56f;
    private static final float PANEL_WIDTH_MAX = 584.0f;
    private static final float PANEL_WIDTH_MIN = 528.0f;
    private static final float PANEL_HEIGHT_RATIO = 0.56f;
    private static final float PANEL_HEIGHT_MAX = 324.0f;
    private static final float PANEL_HEIGHT_MIN = 300.0f;
    private static final float MODULE_WIDTH_MAX = 164.0f;
    private static final float MODULE_WIDTH_RATIO = 0.292f;

    // CategoryRailPanel
    private static final float RAIL_COLLAPSED_WIDTH = 42.0f;
    private static final float RAIL_EXPANDED_WIDTH = 120.0f;
    private static final long RAIL_ANIMATION_MS = 240L;
    private static final float RAIL_ITEM_HEIGHT = 34.0f;
    private static final float RAIL_ITEM_SPACING = 38.0f;
    private static final float RAIL_ITEM_TOP = 40.0f;
    private static final float RAIL_MENU_SIZE = 28.0f;
    private static final float RAIL_MENU_INSET = 6.0f;
    private static final float RAIL_ICON_OFFSET = 2.0f;

    // ModuleListPanel search field
    private static final float SEARCH_WIDTH = 76.0f;
    private static final float SEARCH_HEIGHT = 18.0f;
    private static final float SEARCH_TOP = 8.0f;
    private static final long OPEN_ANIMATION_MS = 180L;

    private static final String ICON_SETTINGS = "\uE8B8";
    private static final String ICON_SEARCH = "\uE8B6";

    private static final Map<Category, String> CATEGORY_ICONS = new HashMap<>();
    private static final Map<Category, Float> CATEGORY_HOVER = new HashMap<>();

    static {
        CATEGORY_ICONS.put(Category.COMBAT, "\uF889");
        CATEGORY_ICONS.put(Category.PLAYER, "\uF0D3");
        CATEGORY_ICONS.put(Category.MOVEMENT, "\uE566");
        CATEGORY_ICONS.put(Category.RENDER, "\uE3AE");
    }

    public enum OpenState {
        CLOSED, OPENING, OPEN, CLOSING
    }

    public enum ScaleSwitchState {
        IDLE, FADING_OUT, WAITING, FADING_IN
    }

    public static final class ToastEntry {
        final String message;
        final long createdAt;
        float currentY;
        float targetY;
        float alpha;

        public ToastEntry(String message) {
            this.message = message;
            this.createdAt = System.currentTimeMillis();
            this.currentY = 20.0f;
            this.targetY = 0.0f;
            this.alpha = 0.0f;
        }
    }

    public static PanelClickGui panelClickGui = new PanelClickGui();

    private boolean searchActive = false;
    private boolean searchFocused = false;
    private String searchQuery = "";
    private long searchCursorTime = 0L;
    private Setting<?> focusedSetting;
    private final List<ToastEntry> toasts = new CopyOnWriteArrayList<>();
    private OpenState currentScaleSwitchState = OpenState.CLOSED;
    private long openStart = 0L;
    private float openProgress = 0.0f;
    private float currentScale = 1.0f;
    private final ProfileWidget profileWidget;
    @Getter
    private final CategoryBar categoryBar;
    @Getter
    private final ModuleListPanel moduleListPanel;
    @Getter
    private final SettingsPanel settingsPanel;
    public final KeybindOverlay keybindOverlay = new KeybindOverlay();
    private final ScaleSwitchOverlay scaleSwitchOverlay = new ScaleSwitchOverlay();
    private ScaleSwitchState currentOpenState = ScaleSwitchState.IDLE;
    private long scaleWaitStart = 0L;
    private float targetScale = 1.0f;
    private float panelAlpha = 1.0f;

    private Category selectedCategory = Category.COMBAT;
    private boolean sidebarExpanded = false;
    private float railWidth = RAIL_COLLAPSED_WIDTH;
    private float railFromWidth = RAIL_COLLAPSED_WIDTH;
    private float railTargetWidth = RAIL_COLLAPSED_WIDTH;
    private long railAnimStart = 0L;
    private float hamburgerHover = 0.0f;
    private float settingsItemHover = 0.0f;

    private int panelWidth;
    private int panelHeight;
    private int panelX;
    private int panelY;
    private float railX;
    private float railY;
    private float railHeight;
    private float moduleX;
    private float moduleY;
    private float moduleWidth;
    private float moduleHeight;
    private float detailX;
    private float detailY;
    private float detailWidth;
    private float detailHeight;
    private float searchX;
    private float searchY;
    private float searchWidth;
    private float searchHeight;
    private float searchHover;

    protected PanelClickGui() {
        super(Component.nullToEmpty("PanelGui"));
        this.profileWidget = new ProfileWidget(this::setScale);
        this.categoryBar = new CategoryBar();
        this.moduleListPanel = new ModuleListPanel();
        this.settingsPanel = new SettingsPanel();
    }

    public void setScale(float newScale) {
        if (this.currentOpenState == ScaleSwitchState.IDLE && newScale != this.currentScale) {
            this.targetScale = newScale;
            this.currentOpenState = ScaleSwitchState.FADING_OUT;
            this.scaleSwitchOverlay.show(this.currentScale, newScale);
        }
    }

    public void init() {
        super.init();
        LerpUtil.reset();
        this.openStart = System.currentTimeMillis();
        if (this.currentScaleSwitchState == OpenState.CLOSED) {
            this.openProgress = 0.0f;
        }
        this.currentScaleSwitchState = OpenState.OPENING;
    }

    private void updateOpenState() {
        long elapsed = Math.max(0L, System.currentTimeMillis() - this.openStart);
        if (this.currentScaleSwitchState == OpenState.OPENING) {
            this.openProgress = easeOutCubic((float) elapsed / (float) OPEN_ANIMATION_MS);
            if (this.openProgress >= 1.0f) {
                this.openProgress = 1.0f;
                this.currentScaleSwitchState = OpenState.OPEN;
            }
        } else if (this.currentScaleSwitchState == OpenState.CLOSING) {
            this.openProgress = 1.0f - easeOutCubic((float) elapsed / (float) OPEN_ANIMATION_MS);
            if (this.openProgress <= 0.0f) {
                this.openProgress = 0.0f;
                this.currentScaleSwitchState = OpenState.CLOSED;
                if (ZenClient.isReady()) {
                    ZenClient.instance.getConfigManager().saveAll();
                }
                this.minecraft.setScreen(null);
            }
        }
    }

    private static float easeOutCubic(float t) {
        float clamped = Math.max(0.0f, Math.min(1.0f, t));
        return 1.0f - (float) Math.pow(1.0 - clamped, 3.0);
    }

    /** PanelLayout.compute(width, height, railWidth) with the GUI zoom applied. */
    private void updateLayout() {
        float zoom = Math.max(0.01f, this.currentScale);
        float baseWidth = Math.max(Math.min((float) this.width * PANEL_WIDTH_RATIO, PANEL_WIDTH_MAX), PANEL_WIDTH_MIN);
        float baseHeight = Math.max(Math.min((float) this.height * PANEL_HEIGHT_RATIO, PANEL_HEIGHT_MAX), PANEL_HEIGHT_MIN);

        this.panelWidth = Math.max(0, (int) (baseWidth * zoom));
        this.panelHeight = Math.max(0, (int) (baseHeight * zoom));
        this.panelX = this.width / 2 - this.panelWidth / 2;
        this.panelY = this.height / 2 - this.panelHeight / 2;

        float pad = OUTER_PADDING * zoom;
        float gap = SECTION_GAP * zoom;
        float columnHeight = Math.max(0.0f, this.panelHeight - pad * 2.0f);
        float contentRight = this.panelX + this.panelWidth - pad;

        this.railX = this.panelX + pad;
        this.railY = this.panelY + pad;
        this.railHeight = columnHeight;
        this.railWidth = Math.max(0.0f, this.railWidth);

        this.moduleX = this.railX + this.railWidth + gap;
        this.moduleY = this.railY;
        this.moduleHeight = columnHeight;
        this.moduleWidth = Math.max(0.0f, Math.min(MODULE_WIDTH_MAX, baseWidth * MODULE_WIDTH_RATIO) * zoom);

        this.detailX = this.moduleX + this.moduleWidth + gap;
        this.detailY = this.railY;
        this.detailHeight = columnHeight;
        this.detailWidth = Math.max(0.0f, contentRight - this.detailX);

        this.searchWidth = Math.max(0.0f, SEARCH_WIDTH * zoom);
        this.searchHeight = Math.max(0.0f, SEARCH_HEIGHT * zoom);
        this.searchX = this.moduleX + this.moduleWidth - PANEL_TITLE_INSET * zoom - this.searchWidth;
        this.searchY = this.railY + SEARCH_TOP * zoom;
    }

    private void updateRailAnimation() {
        float zoom = Math.max(0.01f, this.currentScale);
        float target = this.sidebarExpanded ? RAIL_EXPANDED_WIDTH : RAIL_COLLAPSED_WIDTH;
        if (target != this.railTargetWidth) {
            this.railTargetWidth = target;
            this.railFromWidth = this.railWidth / zoom;
            this.railAnimStart = System.currentTimeMillis();
        }
        float elapsed = Math.max(0L, System.currentTimeMillis() - this.railAnimStart);
        float progress = RAIL_ANIMATION_MS <= 0L ? 1.0f
                : Math.min(1.0f, (float) elapsed / (float) RAIL_ANIMATION_MS);
        float animated = this.railFromWidth + (this.railTargetWidth - this.railFromWidth) * easeOutCubic(progress);
        this.railWidth = Math.max(0.0f, animated * zoom);
    }

    private float railContentProgress() {
        float zoom = Math.max(0.01f, this.currentScale);
        float span = (RAIL_EXPANDED_WIDTH - RAIL_COLLAPSED_WIDTH) * zoom;
        if (span <= 0.0f) {
            return 0.0f;
        }
        float collapsed = RAIL_COLLAPSED_WIDTH * zoom;
        return Math.max(0.0f, Math.min(1.0f, (this.railWidth - collapsed) / span));
    }

    private boolean isPointInRect(double x, double y, float rx, float ry, float rw, float rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    private boolean isHamburgerHovered(double x, double y) {
        float zoom = Math.max(0.01f, this.currentScale);
        return isPointInRect(x, y, this.railX + RAIL_MENU_INSET * zoom,
                this.railY + 4.0f * zoom, RAIL_MENU_SIZE * zoom, RAIL_MENU_SIZE * zoom);
    }

    private int categoryIndexAt(double x, double y) {
        float zoom = Math.max(0.01f, this.currentScale);
        float itemWidth = Math.max(0.0f, this.railWidth - 10.0f * zoom);
        float firstY = this.railY + RAIL_ITEM_TOP * zoom;
        Category[] categories = Category.epsilonValues();
        for (int i = 0; i < categories.length; i++) {
            float itemY = firstY + i * RAIL_ITEM_SPACING * zoom;
            if (isPointInRect(x, y, this.railX + 5.0f * zoom, itemY,
                    itemWidth, RAIL_ITEM_HEIGHT * zoom)) {
                return i;
            }
        }
        return -1;
    }

    private boolean isSettingsItemHovered(double x, double y) {
        float zoom = Math.max(0.01f, this.currentScale);
        return isPointInRect(x, y, this.railX + 5.0f * zoom,
                this.railY + this.railHeight - (RAIL_ITEM_HEIGHT + 5.0f) * zoom,
                Math.max(0.0f, this.railWidth - 10.0f * zoom), RAIL_ITEM_HEIGHT * zoom);
    }

    private int profileOriginX() {
        return this.panelX - Math.round(4.0f * Math.max(0.01f, this.currentScale));
    }

    private int profileOriginY() {
        return this.panelY - Math.round(3.0f * Math.max(0.01f, this.currentScale));
    }

    private void openProfileSettings() {
        float zoom = Math.max(0.01f, this.currentScale);
        int avatarX = this.profileOriginX() + Math.round(24.0f * zoom);
        int avatarY = this.profileOriginY() + Math.round(22.0f * zoom);
        this.profileWidget.onMouseClick(this.profileOriginX(), this.profileOriginY(), avatarX, avatarY, zoom);
    }

    @Override
    public void render(@Nonnull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        LerpUtil.update();
        this.updateOpenState();
        if (this.currentScaleSwitchState == OpenState.CLOSED && this.openProgress <= 0.0f) {
            return;
        }
        float eased = easeOutCubic(this.openProgress);
        float scaleFactor = 0.98f + 0.02f * eased;
        this.updateScaleSwitchState();
        this.updateRailAnimation();
        this.updateLayout();

        int centerX = this.width / 2;
        int centerY = this.height / 2;
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate((float) centerX, (float) centerY, 0.0f);
        guiGraphics.pose().scale(scaleFactor, scaleFactor, 1.0f);
        guiGraphics.pose().translate((float) -centerX, (float) -centerY, 0.0f);
        float overlayScale = this.currentOpenState == ScaleSwitchState.FADING_OUT
                || this.currentOpenState == ScaleSwitchState.WAITING ? this.targetScale : this.currentScale;
        float alpha = this.panelAlpha * eased;
        if (alpha > 0.005f) {
            this.drawPanelShell(guiGraphics, alpha);
            this.drawRail(guiGraphics, mouseX, mouseY, alpha);
            this.moduleListPanel.render(guiGraphics, Math.round(this.moduleX), Math.round(this.moduleY),
                    Math.round(this.moduleWidth), Math.round(this.moduleHeight), mouseX, mouseY,
                    this.getSelectedCategory(), this.currentScale, alpha);
            this.settingsPanel.render(guiGraphics, Math.round(this.detailX), Math.round(this.detailY),
                    Math.round(this.detailWidth), Math.round(this.detailHeight), mouseX, mouseY,
                    this.moduleListPanel.getHoveredModule(), this.currentScale, alpha);
            this.drawSearchField(guiGraphics, mouseX, mouseY, alpha);
            if (this.profileWidget.isPopupOpen()) {
                this.profileWidget.render(guiGraphics, this.profileOriginX(), this.profileOriginY(),
                        mouseX, mouseY, this.currentScale, alpha);
            }
            this.drawToasts(guiGraphics, alpha);
        }
        super.render(guiGraphics, mouseX, mouseY, partialTicks);
        guiGraphics.pose().popPose();
        this.keybindOverlay.render(guiGraphics, this.width, this.height, overlayScale);
        this.scaleSwitchOverlay.render(guiGraphics, this.width, this.height, overlayScale);
    }

    private void drawPanelShell(GuiGraphics guiGraphics, float alpha) {
        float zoom = Math.max(0.01f, this.currentScale);
        int blur = Math.max(1, Math.round(PANEL_SHADOW_BLUR * zoom));
        RenderUtil.drawShadow(guiGraphics.pose(), this.panelX, this.panelY,
                Math.max(0, this.panelWidth), Math.max(0, this.panelHeight), blur, SHADOW.getRGB());
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.panelX, this.panelY,
                Math.max(0, this.panelWidth), Math.max(0, this.panelHeight),
                Math.max(0.0f, PANEL_RADIUS * zoom), withAlpha(SURFACE, alpha));
    }

    private void drawRail(GuiGraphics guiGraphics, int mouseX, int mouseY, float alpha) {
        float zoom = Math.max(0.01f, this.currentScale);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.railX, this.railY,
                Math.max(0.0f, this.railWidth), Math.max(0.0f, this.railHeight),
                Math.max(0.0f, SECTION_RADIUS * zoom), withAlpha(SURFACE_DIM, alpha));

        float menuX = this.railX + RAIL_MENU_INSET * zoom;
        float menuY = this.railY + 4.0f * zoom;
        float menuSize = Math.max(0.0f, RAIL_MENU_SIZE * zoom);
        float menuHoverTarget = this.isHamburgerHovered(mouseX, mouseY) ? 1.0f : 0.0f;
        this.hamburgerHover = LerpUtil.lerp(this.hamburgerHover, menuHoverTarget, 0.16f);
        if (this.hamburgerHover > 0.01f) {
            RenderUtil.drawRoundedRect(guiGraphics.pose(), menuX, menuY, menuSize, menuSize,
                    Math.max(0.0f, 12.0f * zoom),
                    withAlpha(SURFACE_CONTAINER_HIGH, this.hamburgerHover * alpha));
        }
        float barX = menuX + 8.0f * zoom;
        float barY = menuY + 9.0f * zoom;
        for (int i = 0; i < 3; i++) {
            RenderUtil.drawFilledRect(guiGraphics.pose(), barX, barY + i * 4.0f * zoom,
                    Math.max(0.0f, 12.0f * zoom), Math.max(0.0f, 1.6f * zoom),
                    withAlpha(TEXT_PRIMARY, alpha));
        }

        float content = this.railContentProgress();
        float itemWidth = Math.max(0.0f, this.railWidth - 10.0f * zoom);
        float firstY = this.railY + RAIL_ITEM_TOP * zoom;
        float settingsY = this.railY + this.railHeight - (RAIL_ITEM_HEIGHT + 5.0f) * zoom;
        Category[] categories = Category.epsilonValues();

        Renderer.renderConsumer(drawContext -> {
            FontRenderer titleFont = FontPresets.epsilonCinzel(11.0f * zoom);
            FontRenderer subFont = FontPresets.epsilonDefault(7.0f * zoom);
            FontRenderer iconFont = FontPresets.epsilonIcons(18.0f * zoom);
            FontRenderer labelFont = FontPresets.epsilonDefault(9.0f * zoom);
            FontRenderer countFont = FontPresets.epsilonDefault(8.0f * zoom);

            if (content > 0.02f) {
                float titleX = this.railX + 38.0f * zoom - (1.0f - content) * 8.0f * zoom;
                GlHelper.drawText("EPSILON", titleX, this.railY + 7.0f * zoom, titleFont,
                        withAlpha(TEXT_PRIMARY, content * alpha));
                GlHelper.drawText("26.2", titleX, this.railY + 20.0f * zoom, subFont,
                        withAlpha(TEXT_SECONDARY, 0.82f * content * alpha));
                float dividerY = this.railY + 31.0f * zoom;
                float dividerWidth = Math.max(0.0f, (this.railWidth - 14.0f * zoom) * content);
                RenderUtil.drawFilledRect(guiGraphics.pose(), this.railX + 7.0f * zoom, dividerY,
                        dividerWidth, Math.max(0.0f, zoom),
                        withAlpha(OUTLINE_SOFT, 0.8f * content * alpha));
                RenderUtil.drawFilledRect(guiGraphics.pose(), this.railX + 7.0f * zoom, dividerY,
                        Math.max(0.0f, Math.min(18.0f * zoom, dividerWidth)), Math.max(0.0f, zoom),
                        withAlpha(TEXT_SECONDARY, 0.32f * content * alpha));
            }

            for (int i = 0; i < categories.length; i++) {
                Category category = categories[i];
                float itemY = firstY + i * RAIL_ITEM_SPACING * zoom;
                float hover = CATEGORY_HOVER.getOrDefault(category, 0.0f);
                float target = this.categoryIndexAt(mouseX, mouseY) == i ? 1.0f : 0.0f;
                hover = LerpUtil.lerp(hover, target, 0.16f);
                CATEGORY_HOVER.put(category, hover);
                boolean selected = category == this.selectedCategory;

                if (selected || hover > 0.01f) {
                    RenderUtil.drawRoundedRect(guiGraphics.pose(), this.railX + 5.0f * zoom, itemY,
                            itemWidth, Math.max(0.0f, RAIL_ITEM_HEIGHT * zoom),
                            Math.max(0.0f, CARD_RADIUS * zoom),
                            selected ? withAlpha(SECONDARY_CONTAINER, alpha)
                                    : withAlpha(SURFACE_CONTAINER_HIGH, hover * alpha));
                }

                String icon = CATEGORY_ICONS.get(category);
                if (icon == null) {
                    continue;
                }
                float iconX = content > 0.4f ? this.railX + 11.0f * zoom
                        : this.railX + 5.0f * zoom + (itemWidth - 18.0f * zoom) / 2.0f;
                int iconColor = selected ? withAlpha(ON_PRIMARY_CONTAINER, alpha)
                        : withAlpha(TEXT_SECONDARY, alpha);
                if (selected || hover > 0.01f) {
                    TextGlow.drawGlowText(icon, iconX, itemY + 8.0f * zoom, iconFont, iconColor,
                            withAlpha(PRIMARY, 0.28f * alpha), 6.0f * zoom);
                } else {
                    GlHelper.drawText(icon, iconX, itemY + 8.0f * zoom, iconFont, iconColor);
                }
                if (content > 0.02f) {
                    float labelX = this.railX + 30.0f * zoom - (1.0f - content) * 5.0f * zoom;
                    GlHelper.drawText(category.displayName, labelX, itemY + 12.0f * zoom, labelFont,
                            withAlpha(selected ? ON_PRIMARY_CONTAINER : TEXT_PRIMARY, content * alpha));
                    String count = twoDigits(categoryCount(category));
                    float countWidth = GlHelper.getStringWidth(count, countFont);
                    GlHelper.drawText(count, this.railX + this.railWidth - 6.0f * zoom - countWidth,
                            itemY + 13.0f * zoom, countFont,
                            withAlpha(selected ? ON_PRIMARY_CONTAINER : TEXT_SECONDARY, 0.85f * content * alpha));
                }
            }

            float settingsHoverTarget = this.isSettingsItemHovered(mouseX, mouseY) ? 1.0f : 0.0f;
            this.settingsItemHover = LerpUtil.lerp(this.settingsItemHover, settingsHoverTarget, 0.16f);
            if (this.settingsItemHover > 0.01f) {
                RenderUtil.drawRoundedRect(guiGraphics.pose(), this.railX + 5.0f * zoom, settingsY,
                        itemWidth, Math.max(0.0f, RAIL_ITEM_HEIGHT * zoom),
                        Math.max(0.0f, CARD_RADIUS * zoom),
                        withAlpha(SURFACE_CONTAINER_HIGH, this.settingsItemHover * alpha));
            }
            float settingsIconX = content > 0.4f ? this.railX + 11.0f * zoom
                    : this.railX + 5.0f * zoom + (itemWidth - 18.0f * zoom) / 2.0f;
            GlHelper.drawText(ICON_SETTINGS, settingsIconX, settingsY + 8.0f * zoom, iconFont,
                    withAlpha(TEXT_SECONDARY, alpha));
            if (content > 0.02f) {
                float labelX = this.railX + 30.0f * zoom - (1.0f - content) * 5.0f * zoom;
                GlHelper.drawText("Settings", labelX, settingsY + 12.0f * zoom, labelFont,
                        withAlpha(TEXT_PRIMARY, content * alpha));
            }
        });
    }

    private static int categoryCount(Category category) {
        if (!ZenClient.isReady()) {
            return 0;
        }
        int count = 0;
        for (Module module : ZenClient.instance.getModuleManager().getModules()) {
            if (module.getCategory() == category) {
                count++;
            }
        }
        return count;
    }

    private static String twoDigits(int value) {
        return value < 10 ? "0" + value : Integer.toString(value);
    }

    private void drawSearchField(GuiGraphics guiGraphics, int mouseX, int mouseY, float alpha) {
        float zoom = Math.max(0.01f, this.currentScale);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.searchX, this.searchY,
                Math.max(0.0f, this.searchWidth), Math.max(0.0f, this.searchHeight),
                Math.max(0.0f, 7.0f * zoom), withAlpha(SURFACE_CONTAINER, alpha));
        float hoverTarget = this.isPointInRect(mouseX, mouseY, this.searchX, this.searchY,
                this.searchWidth, this.searchHeight) ? 1.0f : 0.0f;
        this.searchHover = LerpUtil.lerp(this.searchHover, hoverTarget, 0.16f);
        float indicator = this.searchFocused ? 1.0f : Math.max(this.searchHover * 0.6f, 0.0f);
        RenderUtil.drawFilledRect(guiGraphics.pose(), this.searchX + zoom,
                this.searchY + this.searchHeight - Math.max(0.0f, zoom),
                Math.max(0.0f, this.searchWidth - 2.0f * zoom), Math.max(0.0f, zoom),
                withAlpha(PRIMARY, (0.3f + 0.7f * indicator) * alpha));

        Renderer.renderConsumer(drawContext -> {
            FontRenderer iconFont = FontPresets.epsilonIcons(11.0f * zoom);
            FontRenderer font = FontPresets.epsilonDefault(8.0f * zoom);
            GlHelper.drawText(ICON_SEARCH, this.searchX + 3.0f * zoom,
                    this.searchY + (this.searchHeight - 11.0f * zoom) / 2.0f, iconFont,
                    withAlpha(TEXT_MUTED, alpha));
            float textX = this.searchX + 16.0f * zoom;
            float textY = this.searchY + (this.searchHeight - Math.max(0.0f, font.getMetrics().capHeight())) / 2.0f;
            float available = Math.max(0.0f, this.searchX + this.searchWidth - 4.0f * zoom - textX);
            String text = this.searchQuery.isEmpty() ? "Search" : this.searchQuery;
            while (!text.isEmpty() && GlHelper.getStringWidth(text, font) > available) {
                text = text.substring(1);
            }
            GlHelper.drawText(text, textX, textY, font,
                    withAlpha(this.searchQuery.isEmpty() ? TEXT_MUTED : TEXT_PRIMARY, alpha));
            if (this.searchFocused) {
                float blink = (float) (Math.sin((System.currentTimeMillis() - this.searchCursorTime) / 200.0) * 0.5 + 0.5);
                float cursorX = textX + GlHelper.getStringWidth(text, font) + 2.0f * zoom;
                RenderUtil.drawFilledRect(guiGraphics.pose(), cursorX, this.searchY + 3.0f * zoom,
                        Math.max(0.0f, zoom), Math.max(0.0f, this.searchHeight - 6.0f * zoom),
                        withAlpha(PRIMARY, blink * alpha));
            }
        });
    }

    private static int withAlpha(Color color, float alpha) {
        float clamped = Math.max(0.0f, Math.min(1.0f, alpha));
        int a = Math.max(0, Math.min(255, (int) (color.getAlpha() * clamped)));
        return (a << 24) | (color.getRGB() & 0x00FFFFFF);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        this.updateLayout();
        if (this.openProgress < 1.0f) {
            return true;
        }
        SettingRendererRegistry.getInstance().consumeClickedSetting();
        if (this.keybindOverlay.isVisible()) {
            if (button == 0) {
                this.keybindOverlay.cancel();
            }
            this.clearSettingFocus();
            return true;
        }
        if (this.profileWidget.isPopupOpen()
                && this.profileWidget.onMouseClick(this.profileOriginX(), this.profileOriginY(),
                        (int) mouseX, (int) mouseY, this.currentScale)) {
            this.clearSettingFocus();
            return true;
        }
        if (this.isPointInRect(mouseX, mouseY, this.searchX, this.searchY,
                this.searchWidth, this.searchHeight)) {
            if (!this.searchActive) {
                this.searchActive = true;
                this.searchQuery = "";
                this.moduleListPanel.setSearchQuery("");
            }
            this.searchFocused = true;
            this.searchCursorTime = System.currentTimeMillis();
            this.clearSettingFocus();
            return true;
        }
        this.searchFocused = false;
        if (button != 0 && button != 1 && button != 2) {
            this.clearSettingFocus();
            return super.mouseClicked(mouseX, mouseY, button);
        }
        boolean handled = false;
        if (button == 0 && this.isHamburgerHovered(mouseX, mouseY)) {
            this.sidebarExpanded = !this.sidebarExpanded;
            handled = true;
        }
        if (!handled) {
            int categoryIndex = this.categoryIndexAt(mouseX, mouseY);
            if (categoryIndex >= 0 && button == 0) {
                Category[] categories = Category.epsilonValues();
                this.selectedCategory = categories[categoryIndex];
                this.categoryBar.setSelectedCategory(this.selectedCategory);
                if (this.searchActive) {
                    this.searchActive = false;
                    this.searchQuery = "";
                    this.moduleListPanel.setSearchQuery(null);
                }
                handled = true;
            }
        }
        if (!handled && button == 0 && this.isSettingsItemHovered(mouseX, mouseY)) {
            this.openProfileSettings();
            handled = true;
        }
        if (!handled && this.moduleListPanel.onMouseClick((int) mouseX, (int) mouseY,
                this.getSelectedCategory(), button, this.currentScale)) {
            handled = true;
        }
        if (!handled && (button == 0 || button == 1)
                && this.settingsPanel.onMouseClick((int) mouseX, (int) mouseY, button, this.currentScale)) {
            handled = true;
        }
        if (!handled && this.profileWidget.onMouseClick(this.profileOriginX(), this.profileOriginY(),
                (int) mouseX, (int) mouseY, this.currentScale)) {
            handled = true;
        }
        Setting<?> clickedSetting = SettingRendererRegistry.getInstance().consumeClickedSetting();
        if (clickedSetting != null) {
            this.setFocusedSetting(clickedSetting);
        } else {
            this.clearSettingFocus();
        }
        return handled || super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.openProgress < 1.0f) {
            return true;
        }
        this.moduleListPanel.onMouseRelease();
        this.settingsPanel.onMouseRelease(mouseX, mouseY, button);
        this.profileWidget.onMouseRelease();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        if (this.openProgress < 1.0f) {
            return true;
        }
        if (this.moduleListPanel.isMouseOverPanel((int) mouseX, (int) mouseY)) {
            this.moduleListPanel.onScroll(scrollDelta, this.currentScale);
            return true;
        }
        if (this.settingsPanel.isMouseOverPanel((int) mouseX, (int) mouseY)) {
            this.settingsPanel.onScroll(scrollDelta, this.currentScale);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollDelta);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.openProgress < 1.0f) {
            return true;
        }
        this.moduleListPanel.onMouseDrag(mouseX, mouseY, this.currentScale);
        this.settingsPanel.onMouseDrag(mouseX, mouseY, this.currentScale);
        this.profileWidget.onMouseDrag((int) mouseX, (int) mouseY);
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.keybindOverlay.onKeyPress(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (this.searchActive) {
            if (keyCode == 256) {
                this.searchActive = false;
                this.searchFocused = false;
                this.searchQuery = "";
                this.moduleListPanel.setSearchQuery(null);
                return true;
            }
            if (this.searchFocused) {
                this.searchCursorTime = System.currentTimeMillis();
                if (keyCode == 259 && !this.searchQuery.isEmpty()) {
                    this.searchQuery = this.searchQuery.substring(0, this.searchQuery.length() - 1);
                    this.moduleListPanel.setSearchQuery(this.searchQuery);
                    return true;
                }
            }
        }
        SettingRenderer focusedRenderer = SettingRendererRegistry.getInstance().findRenderer(this.focusedSetting);
        if (focusedRenderer != null && focusedRenderer.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (NumberSettingRenderer.onKeyPress(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (keyCode == 256 && !this.keybindOverlay.isVisible() && !this.searchActive) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (this.searchActive && this.searchFocused) {
            this.searchCursorTime = System.currentTimeMillis();
            this.searchQuery = this.searchQuery + c;
            this.moduleListPanel.setSearchQuery(this.searchQuery);
            return true;
        }
        SettingRenderer focusedRenderer = SettingRendererRegistry.getInstance().findRenderer(this.focusedSetting);
        if (focusedRenderer != null && focusedRenderer.charTyped(c, modifiers)) {
            return true;
        }
        if (NumberSettingRenderer.onCharTyped(c)) {
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.clearSettingFocus();
        if (this.currentScaleSwitchState != OpenState.CLOSING) {
            this.openStart = System.currentTimeMillis();
            this.currentScaleSwitchState = OpenState.CLOSING;
        }
    }

    private void setFocusedSetting(Setting<?> setting) {
        if (this.focusedSetting == setting) {
            return;
        }
        SettingRenderer previous = SettingRendererRegistry.getInstance().findRenderer(this.focusedSetting);
        if (previous instanceof NumberSettingRenderer) {
            NumberSettingRenderer.clearEditing();
        }
        if (previous != null) {
            previous.onFocusLost();
        }
        this.focusedSetting = setting;
    }

    private void clearSettingFocus() {
        if (this.focusedSetting == null) {
            NumberSettingRenderer.clearEditing();
            return;
        }
        this.setFocusedSetting(null);
    }

    public Category getSelectedCategory() {
        return this.selectedCategory;
    }

    public void addToast(String message) {
        for (ToastEntry toast : this.toasts) {
            toast.targetY -= 20.0f * this.currentScale;
        }
        this.toasts.add(new ToastEntry(message));
    }

    public void selectModule(Module module) {
        this.keybindOverlay.startBinding(module);
    }

    private void drawToasts(GuiGraphics guiGraphics, float alpha) {
        if (this.toasts.isEmpty()) {
            return;
        }
        Renderer.renderConsumer(drawContext -> {
            float zoom = Math.max(0.01f, this.currentScale);
            FontRenderer toastFont = FontPresets.epsilonCinzel(13.0f * zoom);
            for (ToastEntry toast : this.toasts) {
                long elapsed = System.currentTimeMillis() - toast.createdAt;
                toast.currentY = LerpUtil.smoothLerp(toast.currentY, toast.targetY, 0.2f);
                float targetAlpha = 0.0f;
                if (elapsed < 2000L) {
                    targetAlpha = 1.0f;
                } else if (elapsed < 2500L) {
                    targetAlpha = 1.0f - (float) (elapsed - 2000L) / 500.0f;
                }
                toast.alpha = LerpUtil.smoothLerp(toast.alpha, targetAlpha, 0.25f);
                if (toast.alpha < 0.01f && elapsed > 2000L) {
                    this.toasts.remove(toast);
                    continue;
                }
                float toastWidth = GlHelper.getStringWidth(toast.message, toastFont);
                float toastX = this.panelX + (this.panelWidth - toastWidth) / 2.0f;
                float toastY = this.panelY - 25.0f * zoom + toast.currentY;
                int textAlpha = Math.max(0, Math.min(255, (int) (255.0f * toast.alpha * alpha)));
                int glowAlpha = Math.max(0, Math.min(255, (int) (120.0f * toast.alpha * alpha)));
                TextGlow.drawGlowText(toast.message, toastX, toastY + 6.0f * zoom, toastFont,
                        (textAlpha << 24) | 0xFFFFFF, (glowAlpha << 24) | 0xFFFFFF, 8.0f * zoom);
            }
        });
    }

    private void updateScaleSwitchState() {
        switch (this.currentOpenState) {
            case FADING_OUT -> {
                this.panelAlpha = LerpUtil.lerp(this.panelAlpha, 0.0f, 0.08f);
                if (this.panelAlpha <= 0.0f) {
                    this.currentOpenState = ScaleSwitchState.WAITING;
                    this.scaleWaitStart = System.currentTimeMillis();
                }
            }
            case WAITING -> {
                if (System.currentTimeMillis() - this.scaleWaitStart > 3000L) {
                    this.currentScale = this.targetScale;
                    this.currentOpenState = ScaleSwitchState.FADING_IN;
                    this.scaleSwitchOverlay.hide();
                }
            }
            case FADING_IN -> {
                this.panelAlpha = LerpUtil.lerp(this.panelAlpha, 1.0f, 0.08f);
                if (this.panelAlpha >= 1.0f && this.scaleSwitchOverlay.isFullyHidden()) {
                    this.currentOpenState = ScaleSwitchState.IDLE;
                }
            }
            default -> {
            }
        }
    }
}
