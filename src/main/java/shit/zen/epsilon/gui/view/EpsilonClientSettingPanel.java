package shit.zen.epsilon.gui.view;

import java.awt.Color;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.theme.EpsilonThemePalette;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.gui.panel.setting.SettingRenderer;
import shit.zen.gui.panel.setting.SettingRendererRegistry;
import shit.zen.manager.ConfigManager;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.settings.Setting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 {@code gui/panel/view/ClientSettingPanel} 与
 * {@code gui/panel/view/settings/*} 的 1.20.1 实现。
 *
 * <p>一个自包含的客户端设置面板：标题栏 + 标签栏（Theme / GUI / Friends /
 * Config），标签栏带 hover 状态层与弹性滑动指示器；内容区随标签切换，分别为
 * MD3 色板与 9 套主题预设、{@link EpsilonClientSetting} 的 Gui Keybind / Gui
 * Mode / Teams 设置（带搜索过滤）、{@link EpsilonFriendManager} 好友列表（带
 * 搜索、增删）、以及 {@link ConfigManager} 保存/重载按钮。</p>
 *
 * <p>字体统一使用 {@link FontPresets#epsilonDefault(float)}；结构色、圆角与
 * 默认强调色取自 {@link EpsilonGuiTheme}（其默认值与源 MD3Theme 暗色主题一致），
 * 主题预设的颜色来自 {@link EpsilonThemePalette}，点击预设或切换明暗会调用
 * {@link EpsilonGuiTheme#applyPreset(EpsilonThemePalette.ThemePreset, EpsilonThemePalette.ThemeMode)}
 * 同步全局配色（源 MD3Theme.syncFromSettings 语义）。所有宽高在使用前均钳制为非负值。</p>
 */
public final class EpsilonClientSettingPanel {

    public enum Tab {
        THEME,
        GUI,
        FRIENDS,
        CONFIG
    }

    private record Swatch(String name, Supplier<Color> color) {
    }

    private record Preset(String label, EpsilonThemePalette.ThemePreset value) {
    }

    private static final String TITLE = "Client Settings";
    private static final String[] TAB_LABELS = {"Theme", "GUI", "Friends", "Config"};
    private static final String FRIEND_PLACEHOLDER = "Type a name, press Enter to add";
    private static final String SEARCH_GUI_PLACEHOLDER = "Search settings...";
    private static final String SEARCH_FRIENDS_PLACEHOLDER = "Search friends...";
    private static final int INPUT_MAX_LENGTH = 32;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final float TITLE_HEIGHT = 34.0f;
    private static final float TAB_BAR_HEIGHT = 26.0f;
    private static final float TAB_INDICATOR_HEIGHT = 2.5f;
    private static final float VIEWPORT_INSET = 6.0f;
    private static final float ROW_HEIGHT = 26.0f;
    private static final float INPUT_HEIGHT = 24.0f;
    private static final float SEARCH_TOP_INSET = 2.0f;
    private static final float SEARCH_BOX_HEIGHT = 22.0f;
    private static final float SEARCH_GAP = 4.0f;
    private static final float PRESET_CARD_HEIGHT = 40.0f;
    private static final float PRESET_GAP = 6.0f;
    private static final float PALETTE_CARD_HEIGHT = 44.0f;
    private static final float PALETTE_GAP = 6.0f;
    private static final int PALETTE_COLUMNS = 2;

    private static final List<Preset> PRESETS = List.of(
            new Preset("Tonal Spot", EpsilonThemePalette.ThemePreset.TONAL_SPOT),
            new Preset("Neutral", EpsilonThemePalette.ThemePreset.NEUTRAL),
            new Preset("Vibrant", EpsilonThemePalette.ThemePreset.VIBRANT),
            new Preset("Expressive", EpsilonThemePalette.ThemePreset.EXPRESSIVE),
            new Preset("Fidelity", EpsilonThemePalette.ThemePreset.FIDELITY),
            new Preset("Content", EpsilonThemePalette.ThemePreset.CONTENT),
            new Preset("Rainbow", EpsilonThemePalette.ThemePreset.RAINBOW),
            new Preset("Fruit Salad", EpsilonThemePalette.ThemePreset.FRUIT_SALAD),
            new Preset("Monochrome", EpsilonThemePalette.ThemePreset.MONOCHROME)
    );

    private static final List<Swatch> SWATCHES = List.of(
            new Swatch("Surface", () -> EpsilonGuiTheme.SURFACE),
            new Swatch("Surface Dim", () -> EpsilonGuiTheme.SURFACE_DIM),
            new Swatch("Container Low", () -> EpsilonGuiTheme.SURFACE_CONTAINER_LOW),
            new Swatch("Container", () -> EpsilonGuiTheme.SURFACE_CONTAINER),
            new Swatch("Container High", () -> EpsilonGuiTheme.SURFACE_CONTAINER_HIGH),
            new Swatch("Container Highest", () -> EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST),
            new Swatch("Primary", () -> EpsilonGuiTheme.PRIMARY),
            new Swatch("Primary Container", () -> EpsilonGuiTheme.PRIMARY_CONTAINER),
            new Swatch("Secondary", () -> EpsilonGuiTheme.SECONDARY),
            new Swatch("Tertiary", () -> EpsilonGuiTheme.TERTIARY),
            new Swatch("Text Primary", () -> EpsilonGuiTheme.TEXT_PRIMARY),
            new Swatch("Text Secondary", () -> EpsilonGuiTheme.TEXT_SECONDARY),
            new Swatch("Text Muted", () -> EpsilonGuiTheme.TEXT_MUTED),
            new Swatch("Outline", () -> EpsilonGuiTheme.OUTLINE),
            new Swatch("Error", () -> EpsilonGuiTheme.ERROR)
    );

    private Tab activeTab = Tab.GUI;

    private boolean hasLayout;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int tabBarX;
    private int tabBarY;
    private int tabBarWidth;
    private int viewportX;
    private int viewportY;
    private int viewportWidth;
    private int viewportHeight;

    private float scale = 1.0f;
    private float alpha = 1.0f;

    private final float[] tabHover = new float[Tab.values().length];
    private float indicatorProgress = Tab.GUI.ordinal();

    private final float[] scrollOffset = new float[Tab.values().length];
    private final float[] scrollTarget = new float[Tab.values().length];
    private final float[] scrollVelocity = new float[Tab.values().length];
    private final float[] maxScroll = new float[Tab.values().length];
    private boolean draggingScrollbar;
    private float dragOffset;

    private EpsilonThemePalette.ThemePreset themePreset = EpsilonThemePalette.ThemePreset.TONAL_SPOT;
    private EpsilonThemePalette.ThemeMode themeMode = EpsilonThemePalette.ThemeMode.DARK;
    private boolean darkChipHover;
    private boolean lightChipHover;

    private final StringBuilder searchInput = new StringBuilder();
    private boolean searchFocused;
    private long lastSearchTime;
    private int searchX;
    private int searchY;
    private int searchW;
    private int searchH;

    private final StringBuilder friendInput = new StringBuilder();
    private boolean inputFocused;
    private long lastInputTime;
    private List<String> friendCache = List.of();
    private boolean addButtonHover;
    private int addButtonX;
    private int addButtonY;
    private int addButtonW;
    private int addButtonH;

    private String configStatus = "";
    private boolean saveButtonHover;
    private boolean reloadButtonHover;
    private int saveButtonX;
    private int saveButtonY;
    private int saveButtonW;
    private int saveButtonH;
    private int reloadButtonX;
    private int reloadButtonY;
    private int reloadButtonW;
    private int reloadButtonH;

    public EpsilonClientSettingPanel() {
        syncFromSettings();
    }

    public Tab getActiveTab() {
        return this.activeTab;
    }

    public void setActiveTab(Tab tab) {
        this.activeTab = tab == null ? Tab.GUI : tab;
        this.inputFocused = false;
        this.searchFocused = false;
        this.searchInput.setLength(0);
        this.draggingScrollbar = false;
    }

    public void resetScroll() {
        for (int i = 0; i < Tab.values().length; i++) {
            this.scrollOffset[i] = 0.0f;
            this.scrollTarget[i] = 0.0f;
            this.scrollVelocity[i] = 0.0f;
        }
        this.draggingScrollbar = false;
    }

    /** Called by the host screen on close: drops transient input state. */
    public void close() {
        this.inputFocused = false;
        this.searchFocused = false;
        this.draggingScrollbar = false;
        this.friendInput.setLength(0);
        this.searchInput.setLength(0);
    }

    public boolean isMouseOver(int mouseX, int mouseY) {
        return this.hasLayout
                && mouseX >= this.panelX && mouseX <= this.panelX + this.panelWidth
                && mouseY >= this.panelY && mouseY <= this.panelY + this.panelHeight;
    }

    public void render(GuiGraphics guiGraphics, int x, int y, int width, int height,
                       int mouseX, int mouseY, float scale, float alpha) {
        syncFromSettings();
        this.scale = Math.max(0.25f, scale);
        this.alpha = clamp(alpha, 0.0f, 1.0f);
        this.panelX = x;
        this.panelY = y;
        this.panelWidth = Math.max(0, width);
        this.panelHeight = Math.max(0, height);
        this.hasLayout = true;

        float s = this.scale;
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.panelX, this.panelY,
                this.panelWidth, this.panelHeight,
                Math.max(0.0f, EpsilonGuiTheme.PANEL_RADIUS * s),
                applyAlpha(EpsilonGuiTheme.SURFACE, this.alpha));

        if (this.panelWidth <= 0 || this.panelHeight <= 0) {
            return;
        }

        RenderUtil.drawFilledRect(guiGraphics.pose(), this.panelX, this.panelY,
                this.panelWidth, Math.max(1.0f, TITLE_HEIGHT * s),
                applyAlpha(EpsilonGuiTheme.SURFACE_DIM, this.alpha));

        FontRenderer titleFont = FontPresets.epsilonDefault(15.0f * s);
        GlHelper.drawText(TITLE, this.panelX + 10.0f * s, this.panelY + 8.0f * s,
                titleFont, applyAlpha(EpsilonGuiTheme.PRIMARY, this.alpha));

        RenderUtil.drawFilledRect(guiGraphics.pose(), this.panelX,
                this.panelY + Math.max(1.0f, TITLE_HEIGHT * s) - Math.max(1.0f, s),
                this.panelWidth, Math.max(1.0f, s),
                applyAlpha(EpsilonGuiTheme.OUTLINE_SOFT, this.alpha));

        layoutViewport(s);
        renderTabs(guiGraphics, mouseX, mouseY, s);
        renderContent(guiGraphics, mouseX, mouseY, s);
    }

    private void layoutViewport(float s) {
        int inset = Math.round(VIEWPORT_INSET * s);
        int barY = this.panelY + Math.round(TITLE_HEIGHT * s) + Math.round(4.0f * s);
        this.tabBarX = this.panelX + inset;
        this.tabBarY = barY;
        this.tabBarWidth = Math.max(0, this.panelWidth - inset * 2);

        int contentTop = barY + Math.round(TAB_BAR_HEIGHT * s) + Math.round(4.0f * s);
        this.viewportX = this.panelX + inset;
        this.viewportY = contentTop;
        this.viewportWidth = Math.max(0, this.panelWidth - inset * 2);
        this.viewportHeight = Math.max(0, this.panelY + this.panelHeight - contentTop - inset);
    }

    private void renderTabs(GuiGraphics guiGraphics, int mouseX, int mouseY, float s) {
        int barHeight = Math.round(TAB_BAR_HEIGHT * s);
        int segment = this.tabBarWidth / TAB_LABELS.length;
        for (int i = 0; i < TAB_LABELS.length; i++) {
            int tabX = this.tabBarX + segment * i;
            int tabWidth = i == TAB_LABELS.length - 1
                    ? this.tabBarX + this.tabBarWidth - tabX : segment;
            boolean hovered = mouseX >= tabX && mouseX < tabX + tabWidth
                    && mouseY >= this.tabBarY && mouseY < this.tabBarY + barHeight;
            float target = hovered ? 1.0f : 0.0f;
            this.tabHover[i] = Math.abs(target - this.tabHover[i]) <= 0.001f
                    ? target : LerpUtil.smoothLerp(this.tabHover[i], target, 0.3f);
            if (this.tabHover[i] > 0.01f) {
                RenderUtil.drawRoundedRect(guiGraphics.pose(), tabX, this.tabBarY,
                        Math.max(0, tabWidth), Math.max(0, barHeight),
                        Math.max(0.0f, 6.0f * s),
                        applyAlpha(EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY,
                                (int) (8 * this.tabHover[i])), this.alpha));
            }

            FontRenderer font = FontPresets.epsilonDefault(11.0f * s);
            float labelWidth = GlHelper.getStringWidth(TAB_LABELS[i], font);
            float labelX = tabX + (tabWidth - labelWidth) / 2.0f;
            float labelY = this.tabBarY + (barHeight - TAB_INDICATOR_HEIGHT * s
                    - fontHeight(font)) / 2.0f;
            int color = this.activeTab.ordinal() == i
                    ? applyAlpha(accent(), this.alpha)
                    : applyAlpha(EpsilonGuiTheme.TEXT_MUTED, this.alpha);
            GlHelper.drawText(TAB_LABELS[i], labelX, labelY, font, color);
        }

        RenderUtil.drawFilledRect(guiGraphics.pose(), this.tabBarX,
                this.tabBarY + barHeight - Math.max(1.0f, s),
                this.tabBarWidth, Math.max(1.0f, s),
                applyAlpha(EpsilonGuiTheme.OUTLINE, this.alpha));

        this.indicatorProgress = Math.abs(this.activeTab.ordinal() - this.indicatorProgress) <= 0.001f
                ? this.activeTab.ordinal()
                : LerpUtil.smoothLerp(this.indicatorProgress, this.activeTab.ordinal(), 0.25f);
        float indicatorWidth = Math.min(56.0f * s, segment - 24.0f * s);
        float indicatorX = this.tabBarX + this.indicatorProgress * segment + (segment - indicatorWidth) / 2.0f;
        float indicatorHeight = Math.max(1.0f, TAB_INDICATOR_HEIGHT * s);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), indicatorX,
                this.tabBarY + barHeight - indicatorHeight,
                Math.max(0.0f, indicatorWidth), indicatorHeight,
                indicatorHeight / 2.0f, applyAlpha(accent(), this.alpha));
    }

    private void renderContent(GuiGraphics guiGraphics, int mouseX, int mouseY, float s) {
        if (this.viewportWidth <= 0 || this.viewportHeight <= 0) {
            return;
        }
        int index = this.activeTab.ordinal();
        if (hasSearch(this.activeTab)) {
            layoutSearchBox(s);
            renderSearchBox(guiGraphics, s);
        }

        float contentHeight = measureContentHeight(this.activeTab, s);
        this.maxScroll[index] = Math.max(0.0f, contentHeight - viewportHeightFor(this.activeTab, s));
        updateScroll(index);

        int clipTop = Math.round(contentTop(s));
        int clipBottom = this.viewportY + this.viewportHeight;
        if (clipBottom <= clipTop) {
            return;
        }
        guiGraphics.pose().pushPose();
        guiGraphics.enableScissor(this.viewportX, clipTop,
                this.viewportX + this.viewportWidth, clipBottom);
        try {
            switch (this.activeTab) {
                case THEME:
                    renderThemeTab(guiGraphics, mouseX, mouseY, s);
                    break;
                case GUI:
                    renderGuiTab(guiGraphics, mouseX, mouseY, s, index);
                    break;
                case FRIENDS:
                    renderFriendsTab(guiGraphics, mouseX, mouseY, s, index);
                    break;
                case CONFIG:
                    renderConfigTab(guiGraphics, mouseX, mouseY, s, index);
                    break;
                default:
                    break;
            }
        } finally {
            guiGraphics.disableScissor();
            guiGraphics.pose().popPose();
        }
        renderScrollbar(guiGraphics, index, s);
    }

    // ------------------------------------------------------------------
    // Search
    // ------------------------------------------------------------------

    private static boolean hasSearch(Tab tab) {
        return tab == Tab.GUI || tab == Tab.FRIENDS;
    }

    private void layoutSearchBox(float s) {
        int top = Math.round(SEARCH_TOP_INSET * s);
        this.searchX = this.viewportX + top;
        this.searchY = this.viewportY + top;
        this.searchW = Math.max(0, this.viewportWidth - top * 2);
        this.searchH = Math.max(1, Math.round(SEARCH_BOX_HEIGHT * s));
    }

    private void renderSearchBox(GuiGraphics guiGraphics, float s) {
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.searchX, this.searchY,
                this.searchW, this.searchH,
                Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                applyAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, this.alpha));
        RenderUtil.drawFilledRect(guiGraphics.pose(), this.searchX + 2.0f * s,
                this.searchY + this.searchH - Math.max(1.0f, s),
                Math.max(0.0f, this.searchW - 4.0f * s), Math.max(1.0f, s),
                applyAlpha(this.searchFocused ? accent() : EpsilonGuiTheme.OUTLINE_SOFT,
                        this.alpha));

        FontRenderer font = FontPresets.epsilonDefault(10.5f * s);
        String value = this.searchInput.toString();
        float textY = this.searchY + (this.searchH - fontHeight(font)) / 2.0f;
        if (value.isEmpty() && !this.searchFocused) {
            String placeholder = this.activeTab == Tab.FRIENDS
                    ? SEARCH_FRIENDS_PLACEHOLDER : SEARCH_GUI_PLACEHOLDER;
            GlHelper.drawText(ellipsize(placeholder, font, this.searchW - 16.0f * s),
                    this.searchX + 8.0f * s, textY, font,
                    applyAlpha(EpsilonGuiTheme.TEXT_MUTED, this.alpha));
        } else {
            GlHelper.drawText(ellipsize(value, font, this.searchW - 16.0f * s),
                    this.searchX + 8.0f * s, textY, font,
                    applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
        }
        if (this.searchFocused && (System.currentTimeMillis() - this.lastSearchTime) % 1000L < 500L) {
            float caretX = this.searchX + 8.0f * s
                    + Math.min(GlHelper.getStringWidth(value, font), this.searchW - 16.0f * s);
            GlHelper.drawText("|", caretX, textY, font, applyAlpha(accent(), this.alpha));
        }
    }

    // ------------------------------------------------------------------
    // Tab bodies
    // ------------------------------------------------------------------

    private void renderThemeTab(GuiGraphics guiGraphics, int mouseX, int mouseY, float s) {
        FontRenderer caption = FontPresets.epsilonDefault(11.0f * s);
        float top = contentTop(s);
        float scroll = this.scrollOffset[Tab.THEME.ordinal()];

        GlHelper.drawText("Theme Preset", this.viewportX + 2.0f * s,
                top + 2.0f * s - scroll, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY, this.alpha));

        int columns = presetColumns(s);
        float gap = PRESET_GAP * s;
        float cardWidth = (this.viewportWidth - gap * (columns - 1)) / columns;
        float cardHeight = PRESET_CARD_HEIGHT * s;
        FontRenderer labelFont = FontPresets.epsilonDefault(9.5f * s);
        for (int i = 0; i < PRESETS.size(); i++) {
            int column = i % columns;
            int row = i / columns;
            float x = this.viewportX + column * (cardWidth + gap);
            float y = presetGridTop(s) + row * (cardHeight + gap) - scroll;
            if (y + cardHeight < top || y > top + viewportHeightFor(Tab.THEME, s)) {
                continue;
            }
            boolean selected = PRESETS.get(i).value() == this.themePreset;
            boolean hovered = mouseX >= x && mouseX <= x + cardWidth
                    && mouseY >= y && mouseY <= y + cardHeight;
            Color cardColor = selected ? EpsilonGuiTheme.PRIMARY_CONTAINER
                    : hovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH
                    : EpsilonGuiTheme.SURFACE_CONTAINER;
            RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y,
                    Math.max(0.0f, cardWidth), Math.max(0.0f, cardHeight),
                    Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                    applyAlpha(cardColor, this.alpha));

            EpsilonThemePalette preview = EpsilonThemePalette.forPreset(
                    PRESETS.get(i).value(), this.themeMode);
            Color[] chips = {preview.PRIMARY, preview.PRIMARY_CONTAINER,
                    preview.SECONDARY, preview.TERTIARY};
            float chipWidth = Math.max(0.0f, cardWidth / chips.length);
            for (int c = 0; c < chips.length; c++) {
                RenderUtil.drawFilledRect(guiGraphics.pose(), x + c * chipWidth, y + 5.0f * s,
                        chipWidth, Math.max(1.0f, 8.0f * s), applyAlpha(chips[c], this.alpha));
            }
            GlHelper.drawText(ellipsize(PRESETS.get(i).label(), labelFont, cardWidth - 12.0f * s),
                    x + 6.0f * s, y + 19.0f * s, labelFont,
                    applyAlpha(selected ? EpsilonGuiTheme.ON_PRIMARY_CONTAINER
                            : EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
        }

        float modeY = modeRowTop(s) - scroll;
        if (modeY + 22.0f * s >= top && modeY <= top + viewportHeightFor(Tab.THEME, s)) {
            float chipWidth = (this.viewportWidth - gap) / 2.0f;
            this.darkChipHover = mouseX >= this.viewportX && mouseX <= this.viewportX + chipWidth
                    && mouseY >= modeY && mouseY <= modeY + 22.0f * s;
            this.lightChipHover = mouseX >= this.viewportX + chipWidth + gap
                    && mouseX <= this.viewportX + this.viewportWidth
                    && mouseY >= modeY && mouseY <= modeY + 22.0f * s;
            drawChip(guiGraphics, this.viewportX, modeY, chipWidth, 22.0f * s,
                    "Dark", this.themeMode == EpsilonThemePalette.ThemeMode.DARK,
                    this.darkChipHover, s);
            drawChip(guiGraphics, this.viewportX + chipWidth + gap, modeY, chipWidth, 22.0f * s,
                    "Light", this.themeMode == EpsilonThemePalette.ThemeMode.LIGHT,
                    this.lightChipHover, s);
        } else {
            this.darkChipHover = false;
            this.lightChipHover = false;
        }

        GlHelper.drawText("MD3 Palette", this.viewportX + 2.0f * s,
                swatchCaptionTop(s) - scroll, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY, this.alpha));

        gap = PALETTE_GAP * s;
        cardWidth = (this.viewportWidth - gap * (PALETTE_COLUMNS - 1)) / PALETTE_COLUMNS;
        cardHeight = PALETTE_CARD_HEIGHT * s;
        for (int i = 0; i < SWATCHES.size(); i++) {
            int column = i % PALETTE_COLUMNS;
            int row = i / PALETTE_COLUMNS;
            float x = this.viewportX + column * (cardWidth + gap);
            float y = swatchGridTop(s) + row * (cardHeight + gap) - scroll;
            if (y + cardHeight < top || y > top + viewportHeightFor(Tab.THEME, s)) {
                continue;
            }
            RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y,
                    Math.max(0.0f, cardWidth), Math.max(0.0f, cardHeight),
                    Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                    applyAlpha(EpsilonGuiTheme.SURFACE_CONTAINER, this.alpha));
            RenderUtil.drawRoundedRect(guiGraphics.pose(), x + 5.0f * s, y + 5.0f * s,
                    Math.max(0.0f, cardWidth - 10.0f * s), Math.max(0.0f, 22.0f * s),
                    Math.max(0.0f, 5.0f * s), SWATCHES.get(i).color().get().getRGB());
            GlHelper.drawText(SWATCHES.get(i).name(), x + 6.0f * s, y + 30.0f * s,
                    labelFont, applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
        }
    }

    private void drawChip(GuiGraphics guiGraphics, float x, float y, float width, float height,
                          String label, boolean selected, boolean hovered, float s) {
        Color background = selected ? EpsilonGuiTheme.PRIMARY_CONTAINER
                : hovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH
                : EpsilonGuiTheme.SURFACE_CONTAINER;
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y,
                Math.max(0.0f, width), Math.max(0.0f, height),
                Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                applyAlpha(background, this.alpha));
        FontRenderer font = FontPresets.epsilonDefault(11.0f * s);
        float textWidth = GlHelper.getStringWidth(label, font);
        GlHelper.drawText(label, x + (width - textWidth) / 2.0f,
                y + (height - fontHeight(font)) / 2.0f, font,
                applyAlpha(selected ? EpsilonGuiTheme.ON_PRIMARY_CONTAINER
                        : hovered ? EpsilonGuiTheme.TEXT_PRIMARY
                        : EpsilonGuiTheme.TEXT_MUTED, this.alpha));
    }

    private void renderGuiTab(GuiGraphics guiGraphics, int mouseX, int mouseY, float s, int index) {
        FontRenderer caption = FontPresets.epsilonDefault(11.0f * s);
        float top = contentTop(s);
        float y = top + 2.0f * s - this.scrollOffset[index];

        GlHelper.drawText("Client", this.viewportX + 2.0f * s, y, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY, this.alpha));
        y += 16.0f * s;

        List<Setting<?>> settings = clientSettings();
        if (settings.isEmpty()) {
            GlHelper.drawText("No matching client settings", this.viewportX + 2.0f * s, y,
                    caption, applyAlpha(EpsilonGuiTheme.TEXT_MUTED, this.alpha));
            return;
        }
        int width = scrollbarVisible(index, s)
                ? this.viewportWidth - Math.round(8.0f * s) : this.viewportWidth;
        SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
        for (Setting<?> setting : settings) {
            int height = Math.max(0, registry.getHeightForScroll(setting, s));
            if (y + height >= top && y <= top + viewportHeightFor(Tab.GUI, s)) {
                registry.render(guiGraphics, setting, this.viewportX, Math.round(y), width,
                        mouseX, mouseY, this.alpha, s);
            }
            y += height;
        }
    }

    private void renderFriendsTab(GuiGraphics guiGraphics, int mouseX, int mouseY, float s, int index) {
        this.friendCache = friends();
        FontRenderer caption = FontPresets.epsilonDefault(11.0f * s);
        float top = contentTop(s);
        float listBottom = top + viewportHeightFor(Tab.FRIENDS, s);
        float scroll = this.scrollOffset[index];

        GlHelper.drawText("Friends (" + this.friendCache.size() + ")", this.viewportX + 2.0f * s,
                top + 2.0f * s - scroll, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY, this.alpha));

        int listWidth = scrollbarVisible(index, s)
                ? this.viewportWidth - Math.round(8.0f * s) : this.viewportWidth;
        FontRenderer nameFont = FontPresets.epsilonDefault(12.0f * s);
        float rowHeight = ROW_HEIGHT * s;
        float y = top + 18.0f * s - scroll;

        for (String name : this.friendCache) {
            if (y + rowHeight < top || y > listBottom) {
                y += rowHeight;
                continue;
            }
            RenderUtil.drawRoundedRect(guiGraphics.pose(), this.viewportX, y,
                    Math.max(0.0f, listWidth), Math.max(0.0f, rowHeight),
                    Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                    applyAlpha(EpsilonGuiTheme.SURFACE_CONTAINER, this.alpha));
            GlHelper.drawText(name, this.viewportX + 8.0f * s,
                    y + (rowHeight - fontHeight(nameFont)) / 2.0f, nameFont,
                    applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
            RenderUtil.drawFilledRect(guiGraphics.pose(),
                    this.viewportX + listWidth - 26.0f * s, y + 6.0f * s,
                    Math.max(1.0f, 16.0f * s), Math.max(1.0f, 16.0f * s),
                    applyAlpha(removeButtonHover(mouseX, mouseY, y, s)
                            ? EpsilonGuiTheme.ERROR : EpsilonGuiTheme.TEXT_MUTED, this.alpha));
            y += rowHeight;
        }

        int addWidth = Math.round(46.0f * s);
        int gap = Math.round(4.0f * s);
        int inputWidth = Math.max(0, this.viewportWidth - addWidth - gap);
        int inputY = Math.round(friendInputY(s));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), this.viewportX, inputY,
                inputWidth, Math.max(0, Math.round(INPUT_HEIGHT * s)),
                Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                applyAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, this.alpha));
        RenderUtil.drawFilledRect(guiGraphics.pose(), this.viewportX + 2.0f * s,
                inputY + INPUT_HEIGHT * s - Math.max(1.0f, s),
                Math.max(0.0f, inputWidth - 4.0f * s), Math.max(1.0f, s),
                applyAlpha(this.inputFocused ? accent() : EpsilonGuiTheme.OUTLINE_SOFT,
                        this.alpha));

        this.addButtonX = this.viewportX + inputWidth + gap;
        this.addButtonY = inputY;
        this.addButtonW = addWidth;
        this.addButtonH = Math.round(INPUT_HEIGHT * s);
        this.addButtonHover = mouseX >= this.addButtonX && mouseX < this.addButtonX + addWidth
                && mouseY >= this.addButtonY && mouseY < this.addButtonY + this.addButtonH;
        drawButton(guiGraphics, this.addButtonX, this.addButtonY, addWidth, this.addButtonH,
                "Add", this.addButtonHover, s);

        String value = this.friendInput.toString();
        float textY = inputY + (INPUT_HEIGHT * s - fontHeight(caption)) / 2.0f;
        if (value.isEmpty() && !this.inputFocused) {
            GlHelper.drawText(ellipsize(FRIEND_PLACEHOLDER, caption, inputWidth - 16.0f * s),
                    this.viewportX + 8.0f * s, textY, caption,
                    applyAlpha(EpsilonGuiTheme.TEXT_MUTED, this.alpha));
        } else {
            GlHelper.drawText(ellipsize(value, caption, inputWidth - 16.0f * s),
                    this.viewportX + 8.0f * s, textY, caption,
                    applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
        }
        if (this.inputFocused && (System.currentTimeMillis() - this.lastInputTime) % 1000L < 500L) {
            float caretX = this.viewportX + 8.0f * s
                    + Math.min(GlHelper.getStringWidth(value, caption), inputWidth - 16.0f * s);
            GlHelper.drawText("|", caretX, textY, caption, applyAlpha(accent(), this.alpha));
        }
    }

    private void renderConfigTab(GuiGraphics guiGraphics, int mouseX, int mouseY, float s, int index) {
        FontRenderer caption = FontPresets.epsilonDefault(11.0f * s);
        float top = contentTop(s);
        float scroll = this.scrollOffset[index];
        float y = top + 2.0f * s - scroll;
        String directory = ConfigManager.CONFIG_DIR == null
                ? "" : ConfigManager.CONFIG_DIR.getAbsolutePath();

        GlHelper.drawText("Configuration", this.viewportX + 2.0f * s, y, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY, this.alpha));
        y += 18.0f * s;
        GlHelper.drawText("Directory", this.viewportX + 2.0f * s, y, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_MUTED, this.alpha));
        y += 13.0f * s;
        GlHelper.drawText(ellipsize(directory, caption, this.viewportWidth - 4.0f * s),
                this.viewportX + 2.0f * s, y, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
        y += 20.0f * s;
        GlHelper.drawText("Files: modules.cfg, values.cfg, friends.json",
                this.viewportX + 2.0f * s, y, caption,
                applyAlpha(EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
        y += 14.0f * s;

        int buttonHeight = Math.max(1, Math.round(24.0f * s));
        int buttonWidth = Math.max(0, (this.viewportWidth - Math.round(6.0f * s)) / 2);
        this.saveButtonX = this.viewportX;
        this.saveButtonY = Math.round(y);
        this.saveButtonW = buttonWidth;
        this.saveButtonH = buttonHeight;
        this.reloadButtonX = this.viewportX + buttonWidth + Math.round(6.0f * s);
        this.reloadButtonY = this.saveButtonY;
        this.reloadButtonW = buttonWidth;
        this.reloadButtonH = buttonHeight;
        this.saveButtonHover = mouseX >= this.saveButtonX && mouseX < this.saveButtonX + buttonWidth
                && mouseY >= this.saveButtonY && mouseY < this.saveButtonY + buttonHeight;
        this.reloadButtonHover = mouseX >= this.reloadButtonX && mouseX < this.reloadButtonX + buttonWidth
                && mouseY >= this.reloadButtonY && mouseY < this.reloadButtonY + buttonHeight;
        drawButton(guiGraphics, this.saveButtonX, this.saveButtonY, buttonWidth, buttonHeight,
                "Save Config", this.saveButtonHover, s);
        drawButton(guiGraphics, this.reloadButtonX, this.reloadButtonY, buttonWidth, buttonHeight,
                "Reload Config", this.reloadButtonHover, s);

        if (!this.configStatus.isEmpty()) {
            GlHelper.drawText(this.configStatus, this.viewportX + 2.0f * s,
                    this.saveButtonY + buttonHeight + 10.0f * s, caption,
                    applyAlpha(EpsilonGuiTheme.TEXT_SECONDARY, this.alpha));
        }
    }

    private void drawButton(GuiGraphics guiGraphics, int x, int y, int width, int height,
                            String label, boolean hovered, float s) {
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y,
                Math.max(0, width), Math.max(0, height),
                Math.max(0.0f, EpsilonGuiTheme.CARD_RADIUS * s),
                applyAlpha(hovered ? EpsilonGuiTheme.PRIMARY_CONTAINER
                        : EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, this.alpha));
        FontRenderer font = FontPresets.epsilonDefault(11.0f * s);
        float textWidth = GlHelper.getStringWidth(label, font);
        GlHelper.drawText(label, x + (width - textWidth) / 2.0f,
                y + (height - fontHeight(font)) / 2.0f, font,
                applyAlpha(hovered ? accent() : EpsilonGuiTheme.TEXT_PRIMARY, this.alpha));
    }

    // ------------------------------------------------------------------
    // Layout helpers
    // ------------------------------------------------------------------

    private float contentTop(float s) {
        return hasSearch(this.activeTab)
                ? this.viewportY + Math.round((SEARCH_TOP_INSET + SEARCH_BOX_HEIGHT + SEARCH_GAP) * s)
                : this.viewportY;
    }

    private float friendInputY(float s) {
        return this.viewportY + this.viewportHeight
                - INPUT_HEIGHT * s - Math.round(2.0f * s);
    }

    private int presetColumns(float s) {
        return this.viewportWidth >= Math.round(230.0f * s) ? 3 : 2;
    }

    private int presetRows(float s) {
        int columns = presetColumns(s);
        return (PRESETS.size() + columns - 1) / columns;
    }

    private float presetGridTop(float s) {
        return contentTop(s) + 16.0f * s;
    }

    private float modeRowTop(float s) {
        return presetGridTop(s) + presetRows(s) * (PRESET_CARD_HEIGHT + PRESET_GAP) * s
                + 6.0f * s;
    }

    private float swatchCaptionTop(float s) {
        return modeRowTop(s) + 32.0f * s;
    }

    private float swatchGridTop(float s) {
        return swatchCaptionTop(s) + 14.0f * s;
    }

    private float viewportHeightFor(Tab tab, float s) {
        float top = hasSearch(tab)
                ? this.viewportY + Math.round((SEARCH_TOP_INSET + SEARCH_BOX_HEIGHT + SEARCH_GAP) * s)
                : this.viewportY;
        float bottom = this.viewportY + this.viewportHeight;
        if (tab == Tab.FRIENDS) {
            bottom = friendInputY(s) - 4.0f * s;
        }
        return Math.max(0.0f, bottom - top);
    }

    private float measureContentHeight(Tab tab, float s) {
        switch (tab) {
            case THEME:
                int paletteRows = (SWATCHES.size() + PALETTE_COLUMNS - 1) / PALETTE_COLUMNS;
                return swatchGridTop(s) - this.viewportY
                        + paletteRows * (PALETTE_CARD_HEIGHT + PALETTE_GAP) * s + 6.0f * s;
            case GUI:
                float total = 22.0f * s;
                SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
                for (Setting<?> setting : clientSettings()) {
                    total += Math.max(0, registry.getHeightForScroll(setting, s));
                }
                return total;
            case FRIENDS:
                return 18.0f * s + friends().size() * ROW_HEIGHT * s + 6.0f * s;
            case CONFIG:
                return 125.0f * s;
            default:
                return 0.0f;
        }
    }

    private List<Setting<?>> clientSettings() {
        EpsilonClientSetting module = EpsilonClientSetting.INSTANCE;
        List<Setting<?>> raw = module == null ? null : module.getSettings();
        List<Setting<?>> result = new ArrayList<>();
        if (raw == null) {
            return result;
        }
        String query = this.searchInput.toString().trim().toLowerCase(Locale.ROOT);
        for (Setting<?> setting : raw) {
            if (setting == null
                    || (setting.getVisibility() != null && !setting.getVisibility().displayable())) {
                continue;
            }
            if (!query.isEmpty() && (setting.getName() == null
                    || !setting.getName().toLowerCase(Locale.ROOT).contains(query))) {
                continue;
            }
            result.add(setting);
        }
        return result;
    }

    private List<String> friends() {
        List<String> all = new ArrayList<>(EpsilonFriendManager.names());
        all.sort(String.CASE_INSENSITIVE_ORDER);
        String query = this.searchInput.toString().trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return all;
        }
        List<String> result = new ArrayList<>();
        for (String name : all) {
            if (name != null && name.toLowerCase(Locale.ROOT).contains(query)) {
                result.add(name);
            }
        }
        return result;
    }

    private boolean scrollbarVisible(int index, float s) {
        return this.maxScroll[index] > 0.0f && viewportHeightFor(this.activeTab, s) > 0.0f;
    }

    private float scrollbarX(float s) {
        return this.viewportX + this.viewportWidth - 5.0f * s;
    }

    private float scrollbarY(float s) {
        return contentTop(s);
    }

    private float scrollbarHeight(float s) {
        return viewportHeightFor(this.activeTab, s);
    }

    private float scrollbarThumbHeight(int index, float s) {
        float trackHeight = scrollbarHeight(s);
        float thumb = Math.max(20.0f * s, trackHeight * trackHeight
                / Math.max(1.0f, measureContentHeight(this.activeTab, s)));
        return Math.min(thumb, trackHeight);
    }

    private void renderScrollbar(GuiGraphics guiGraphics, int index, float s) {
        if (!scrollbarVisible(index, s)) {
            return;
        }
        float trackX = scrollbarX(s);
        float trackY = scrollbarY(s);
        float trackHeight = scrollbarHeight(s);
        float thumbHeight = scrollbarThumbHeight(index, s);
        float travel = Math.max(0.0f, trackHeight - thumbHeight);
        float progress = this.maxScroll[index] > 0.0f
                ? clamp(this.scrollOffset[index] / this.maxScroll[index], 0.0f, 1.0f) : 0.0f;
        float thumbY = trackY + progress * travel;
        RenderUtil.drawRoundedRect(guiGraphics.pose(), trackX, trackY,
                Math.max(0.0f, 4.0f * s), Math.max(0.0f, trackHeight),
                Math.max(0.0f, 2.0f * s),
                applyAlpha(EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.TEXT_MUTED, 64), this.alpha));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), trackX, thumbY,
                Math.max(0.0f, 4.0f * s), Math.max(0.0f, thumbHeight),
                Math.max(0.0f, 2.0f * s), applyAlpha(EpsilonGuiTheme.withAlpha(accent(), 190), this.alpha));
    }

    private void updateScroll(int index) {
        if (Math.abs(this.scrollVelocity[index]) > 0.01f) {
            this.scrollTarget[index] += this.scrollVelocity[index] * 0.5f;
            this.scrollVelocity[index] *= 0.86f;
            if (Math.abs(this.scrollVelocity[index]) < 0.3f) {
                this.scrollVelocity[index] = 0.0f;
            }
        }
        this.scrollTarget[index] = clamp(this.scrollTarget[index], 0.0f, this.maxScroll[index]);
        this.scrollOffset[index] = Math.abs(this.scrollOffset[index] - this.scrollTarget[index]) > 0.01f
                ? LerpUtil.smoothLerp(this.scrollOffset[index], this.scrollTarget[index], 0.35f)
                : this.scrollTarget[index];
        this.scrollOffset[index] = clamp(this.scrollOffset[index], 0.0f, this.maxScroll[index]);
    }

    // ------------------------------------------------------------------
    // Input
    // ------------------------------------------------------------------

    public boolean mouseClicked(int mouseX, int mouseY, int button) {
        if (!isMouseOver(mouseX, mouseY)) {
            return false;
        }
        if (button != 0) {
            return true;
        }
        float s = this.scale;
        int barHeight = Math.round(TAB_BAR_HEIGHT * s);
        if (mouseY >= this.tabBarY && mouseY < this.tabBarY + barHeight) {
            int segment = this.tabBarWidth / TAB_LABELS.length;
            if (segment > 0 && mouseX >= this.tabBarX && mouseX < this.tabBarX + this.tabBarWidth) {
                int clicked = clamp((mouseX - this.tabBarX) / segment, 0, TAB_LABELS.length - 1);
                setActiveTab(Tab.values()[clicked]);
                return true;
            }
        }
        if (mouseY < this.viewportY || mouseY > this.viewportY + this.viewportHeight) {
            this.searchFocused = false;
            this.inputFocused = false;
            return true;
        }

        if (hasSearch(this.activeTab) && mouseX >= this.searchX && mouseX < this.searchX + this.searchW
                && mouseY >= this.searchY && mouseY < this.searchY + this.searchH) {
            this.searchFocused = true;
            this.inputFocused = false;
            this.lastSearchTime = System.currentTimeMillis();
            return true;
        }
        this.searchFocused = false;

        int index = this.activeTab.ordinal();
        if (scrollbarVisible(index, s) && mouseX >= scrollbarX(s) - 4.0f * s) {
            this.draggingScrollbar = true;
            float trackY = scrollbarY(s);
            float trackHeight = scrollbarHeight(s);
            float thumbHeight = scrollbarThumbHeight(index, s);
            float travel = Math.max(0.0f, trackHeight - thumbHeight);
            float progress = this.maxScroll[index] > 0.0f
                    ? clamp(this.scrollOffset[index] / this.maxScroll[index], 0.0f, 1.0f) : 0.0f;
            float thumbY = trackY + progress * travel;
            this.dragOffset = mouseY >= thumbY && mouseY <= thumbY + thumbHeight
                    ? mouseY - thumbY : thumbHeight / 2.0f;
            if (mouseY < thumbY || mouseY > thumbY + thumbHeight) {
                scrollToThumbTop(index, mouseY - this.dragOffset, trackY, travel, thumbHeight);
            }
            return true;
        }

        switch (this.activeTab) {
            case THEME:
                return clickTheme(mouseX, mouseY, s, index);
            case GUI:
                return clickGuiSetting(mouseX, mouseY, s, index);
            case FRIENDS:
                return clickFriends(mouseX, mouseY, s, index);
            case CONFIG:
                return clickConfig(mouseX, mouseY, s);
            default:
                return true;
        }
    }

    private boolean clickTheme(int mouseX, int mouseY, float s, int index) {
        float scroll = this.scrollOffset[index];
        int columns = presetColumns(s);
        float gap = PRESET_GAP * s;
        float cardWidth = (this.viewportWidth - gap * (columns - 1)) / columns;
        float cardHeight = PRESET_CARD_HEIGHT * s;
        for (int i = 0; i < PRESETS.size(); i++) {
            float x = this.viewportX + (i % columns) * (cardWidth + gap);
            float y = presetGridTop(s) + (i / columns) * (cardHeight + gap) - scroll;
            if (mouseX >= x && mouseX <= x + cardWidth && mouseY >= y && mouseY <= y + cardHeight) {
                this.themePreset = PRESETS.get(i).value();
                applyTheme();
                return true;
            }
        }
        float modeY = modeRowTop(s) - scroll;
        float chipWidth = (this.viewportWidth - gap) / 2.0f;
        if (mouseX >= this.viewportX && mouseX <= this.viewportX + chipWidth
                && mouseY >= modeY && mouseY <= modeY + 22.0f * s) {
            this.themeMode = EpsilonThemePalette.ThemeMode.DARK;
            applyTheme();
            return true;
        }
        if (mouseX >= this.viewportX + chipWidth + gap && mouseX <= this.viewportX + this.viewportWidth
                && mouseY >= modeY && mouseY <= modeY + 22.0f * s) {
            this.themeMode = EpsilonThemePalette.ThemeMode.LIGHT;
            applyTheme();
            return true;
        }
        return true;
    }

    private boolean clickGuiSetting(int mouseX, int mouseY, float s, int index) {
        int width = scrollbarVisible(index, s)
                ? this.viewportWidth - Math.round(8.0f * s) : this.viewportWidth;
        float y = contentTop(s) + 18.0f * s - this.scrollOffset[index];
        SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
        for (Setting<?> setting : clientSettings()) {
            int height = Math.max(0, registry.getHeightForScroll(setting, s));
            if (mouseY >= y && mouseY < y + height
                    && registry.onClick(setting, this.viewportX, Math.round(y), width,
                    mouseX, mouseY, 0, s)) {
                return true;
            }
            y += height;
        }
        return true;
    }

    private boolean clickFriends(int mouseX, int mouseY, float s, int index) {
        int inputY = Math.round(friendInputY(s));
        if (mouseX >= this.addButtonX && mouseX < this.addButtonX + this.addButtonW
                && mouseY >= this.addButtonY && mouseY < this.addButtonY + this.addButtonH) {
            commitFriend();
            this.inputFocused = true;
            this.lastInputTime = System.currentTimeMillis();
            return true;
        }
        int inputWidth = Math.max(0, this.addButtonX - this.viewportX
                - Math.round(4.0f * s));
        if (mouseX >= this.viewportX && mouseX <= this.viewportX + inputWidth
                && mouseY >= inputY && mouseY <= inputY + INPUT_HEIGHT * s) {
            this.inputFocused = true;
            this.lastInputTime = System.currentTimeMillis();
            return true;
        }
        this.inputFocused = false;

        float rowHeight = ROW_HEIGHT * s;
        float y = contentTop(s) + 18.0f * s - this.scrollOffset[index];
        for (String name : this.friendCache) {
            if (removeButtonHover(mouseX, mouseY, y, s)) {
                EpsilonFriendManager.remove(name);
                this.friendCache = friends();
                return true;
            }
            y += rowHeight;
        }
        return true;
    }

    private boolean removeButtonHover(int mouseX, int mouseY, float rowY, float s) {
        int listWidth = scrollbarVisible(this.activeTab.ordinal(), s)
                ? this.viewportWidth - Math.round(8.0f * s) : this.viewportWidth;
        float x = this.viewportX + listWidth - 26.0f * s;
        return mouseX >= x && mouseX <= x + 16.0f * s
                && mouseY >= rowY + 6.0f * s && mouseY <= rowY + 22.0f * s;
    }

    private boolean clickConfig(int mouseX, int mouseY, float s) {
        if (mouseX >= this.saveButtonX && mouseX < this.saveButtonX + this.saveButtonW
                && mouseY >= this.saveButtonY && mouseY < this.saveButtonY + this.saveButtonH) {
            ZenClient.getInstance().getConfigManager().saveAll();
            this.configStatus = "Saved at " + LocalTime.now().format(TIME_FORMAT);
            return true;
        }
        if (mouseX >= this.reloadButtonX && mouseX < this.reloadButtonX + this.reloadButtonW
                && mouseY >= this.reloadButtonY && mouseY < this.reloadButtonY + this.reloadButtonH) {
            ZenClient.getInstance().getConfigManager().loadAll();
            this.configStatus = "Loaded at " + LocalTime.now().format(TIME_FORMAT);
            return true;
        }
        return true;
    }

    public boolean mouseReleased(int mouseX, int mouseY, int button) {
        boolean consumed = this.draggingScrollbar;
        this.draggingScrollbar = false;
        if (this.activeTab == Tab.GUI) {
            List<Setting<?>> settings = clientSettings();
            SettingRendererRegistry registry = SettingRendererRegistry.getInstance();
            for (Setting<?> setting : settings) {
                SettingRenderer renderer = registry.findRenderer(setting);
                if (renderer != null) {
                    renderer.onMouseRelease(mouseX, mouseY, button);
                }
            }
        }
        return consumed;
    }

    public boolean mouseDragged(int mouseX, int mouseY, int button) {
        if (!this.draggingScrollbar) {
            return false;
        }
        int index = this.activeTab.ordinal();
        float trackY = scrollbarY(s());
        float trackHeight = scrollbarHeight(s());
        float thumbHeight = scrollbarThumbHeight(index, s());
        float travel = Math.max(0.0f, trackHeight - thumbHeight);
        scrollToThumbTop(index, mouseY - this.dragOffset, trackY, travel, thumbHeight);
        this.scrollVelocity[index] = 0.0f;
        return true;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!isMouseOver((int) mouseX, (int) mouseY)) {
            return false;
        }
        int index = this.activeTab.ordinal();
        if (this.maxScroll[index] <= 0.0f) {
            return false;
        }
        this.scrollVelocity[index] -= (float) scrollY * 24.0f * this.scale;
        return true;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                    || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                this.searchFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (this.searchInput.length() > 0) {
                    this.searchInput.deleteCharAt(this.searchInput.length() - 1);
                    this.lastSearchTime = System.currentTimeMillis();
                }
                return true;
            }
            return false;
        }
        if (!this.inputFocused || this.activeTab != Tab.FRIENDS) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            commitFriend();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (this.friendInput.length() > 0) {
                this.friendInput.deleteCharAt(this.friendInput.length() - 1);
                this.lastInputTime = System.currentTimeMillis();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.inputFocused = false;
            return true;
        }
        return false;
    }

    public boolean charTyped(char chr, int modifiers) {
        if (this.searchFocused) {
            if (chr < 32 || this.searchInput.length() >= INPUT_MAX_LENGTH) {
                return false;
            }
            this.searchInput.append(chr);
            this.lastSearchTime = System.currentTimeMillis();
            return true;
        }
        if (!this.inputFocused || this.activeTab != Tab.FRIENDS) {
            return false;
        }
        if (chr < 32 || this.friendInput.length() >= INPUT_MAX_LENGTH) {
            return false;
        }
        this.friendInput.append(chr);
        this.lastInputTime = System.currentTimeMillis();
        return true;
    }

    private void commitFriend() {
        String name = this.friendInput.toString().trim();
        if (!name.isEmpty()) {
            EpsilonFriendManager.add(name);
            this.friendCache = friends();
        }
        this.friendInput.setLength(0);
        this.lastInputTime = System.currentTimeMillis();
    }

    private void scrollToThumbTop(int index, float thumbTopY, float trackY, float travel, float thumbHeight) {
        if (travel <= 0.0f) {
            this.scrollOffset[index] = 0.0f;
            this.scrollTarget[index] = 0.0f;
            return;
        }
        float progress = clamp((thumbTopY - trackY) / travel, 0.0f, 1.0f);
        this.scrollOffset[index] = progress * this.maxScroll[index];
        this.scrollTarget[index] = this.scrollOffset[index];
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private float s() {
        return this.scale;
    }

    /** Mirrors source MD3Theme.syncFromSettings: apply the selection globally. */
    private void applyTheme() {
        EpsilonGuiTheme.applyPreset(this.themePreset, this.themeMode);
        EpsilonClientSetting settings = EpsilonClientSetting.INSTANCE;
        if (settings != null) {
            settings.themePreset.setValue(presetSettingValue(this.themePreset));
            settings.themeMode.setValue(this.themeMode == EpsilonThemePalette.ThemeMode.LIGHT
                    ? "Light" : "Dark");
        }
    }

    /** Picks up preset/mode changes made through the GUI tab's ModeSetting rows. */
    private void syncFromSettings() {
        EpsilonClientSetting settings = EpsilonClientSetting.INSTANCE;
        if (settings == null) {
            return;
        }
        EpsilonThemePalette.ThemePreset preset = presetFromSetting(settings.themePreset.getValue());
        EpsilonThemePalette.ThemeMode mode = "Light".equalsIgnoreCase(settings.themeMode.getValue())
                ? EpsilonThemePalette.ThemeMode.LIGHT : EpsilonThemePalette.ThemeMode.DARK;
        if (preset != this.themePreset || mode != this.themeMode) {
            this.themePreset = preset;
            this.themeMode = mode;
            EpsilonGuiTheme.applyPreset(preset, mode);
        }
    }

    private static EpsilonThemePalette.ThemePreset presetFromSetting(String value) {
        if (value != null) {
            for (EpsilonThemePalette.ThemePreset preset : EpsilonThemePalette.ThemePreset.values()) {
                if (preset.name().replace("_", "").equalsIgnoreCase(value)) {
                    return preset;
                }
            }
        }
        return EpsilonThemePalette.ThemePreset.TONAL_SPOT;
    }

    private static String presetSettingValue(EpsilonThemePalette.ThemePreset preset) {
        return switch (preset) {
            case TONAL_SPOT -> "TonalSpot";
            case NEUTRAL -> "Neutral";
            case VIBRANT -> "Vibrant";
            case EXPRESSIVE -> "Expressive";
            case FIDELITY -> "Fidelity";
            case CONTENT -> "Content";
            case RAINBOW -> "Rainbow";
            case FRUIT_SALAD -> "FruitSalad";
            case MONOCHROME -> "Monochrome";
            default -> preset.name();
        };
    }

    private Color accent() {
        return EpsilonThemePalette.forPreset(this.themePreset, this.themeMode).PRIMARY;
    }

    private static String ellipsize(String text, FontRenderer font, float maxWidth) {
        if (text == null) {
            return "";
        }
        String candidate = text;
        while (candidate.length() > 1 && GlHelper.getStringWidth(candidate + "...", font) > maxWidth) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        return candidate.equals(text) ? candidate : candidate + "...";
    }

    private static int applyAlpha(Color color, float alpha) {
        int a = (int) (color.getAlpha() * clamp(alpha, 0.0f, 1.0f));
        return (a << 24) | (color.getRGB() & 0xFFFFFF);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float fontHeight(FontRenderer font) {
        CustomFont custom = font.getFont();
        return custom != null ? custom.getFontHeight() : font.getSize();
    }
}
