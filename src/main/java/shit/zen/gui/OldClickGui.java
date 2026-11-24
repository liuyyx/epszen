package shit.zen.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.DropdownLayout;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.gui.legacy.CategoryPanel;
import shit.zen.gui.legacy.ModuleButton;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;

/**
 * Dropdown-style click GUI aligned with Epsilon 26.2 {@code DropdownScreen}.
 *
 * <p>布局复刻源文件：main 面板 160px 宽位于 (20,20)，四个分类面板 130px 宽、
 * 统一 x=194 并以源 PANEL_HEADER_HEIGHT=42 为步长竖排单列，Friend / Config
 * 面板继续向下列排。面板高度受 350px（CategoryPanel 自身绘制上限 300px）与
 * 屏高 72% 双重钳制；底部全局搜索框实时过滤当前显示的模块。</p>
 */
public class OldClickGui extends Screen {
    private static final String TITLE = "Click GUI";
    private static final String ICON_SEARCH = "\uE8B6";

    private static final int PANEL_MARGIN = 20;
    private static final int PANEL_WIDTH = CategoryPanel.PANEL_WIDTH;
    private static final int PANEL_GAP = 14;
    private static final int MAIN_PANEL_WIDTH = 160;
    private static final int CONFIG_PANEL_WIDTH = 220;
    /** 源 DropdownTheme.PANEL_HEADER_HEIGHT：分类面板的纵向步进。 */
    private static final int HEADER_STEP = 42;
    private static final int CATEGORY_X = PANEL_MARGIN + MAIN_PANEL_WIDTH + PANEL_GAP;

    private static final int MAX_PANEL_HEIGHT = 350;
    private static final float SCREEN_HEIGHT_FRACTION = 0.72f;
    /** CategoryPanel 内部把可见内容钳到 300px，命中区与绘制区保持一致。 */
    private static final int CATEGORY_DRAW_CAP = 300;
    private static final int MAX_MAIN_HEIGHT = 260;
    private static final int MAX_FRIEND_HEIGHT = 260;
    private static final int MAX_CONFIG_HEIGHT = 220;
    private static final int PANEL_BOTTOM_PADDING = 8;
    private static final int AUX_ROW_HEIGHT = 16;
    private static final int CONFIG_BUTTON_HEIGHT = 26;
    private static final int CONFIG_BUTTON_GAP = 6;
    private static final int SCRIM_COLOR = EpsilonGuiTheme.SCRIM_ARGB;

    private static final int SEARCH_BOTTOM_OFFSET = 40;
    private static final int SEARCH_HEIGHT = 20;
    private static final int SEARCH_MIN_WIDTH = 140;
    private static final int SEARCH_MAX_WIDTH = 200;
    private static final int SEARCH_MAX_LENGTH = 64;

    private final List<CategoryPanel> categoryPanels = new ArrayList<>();
    private final Map<Category, List<ModuleButton>> allButtons = new HashMap<>();
    /** 由下至上的绘制顺序，也是由上至下的输入路由顺序。 */
    private final List<Object> panels = new ArrayList<>();

    private final AuxPanel mainPanel = new AuxPanel("EPSILON", PANEL_MARGIN, PANEL_MARGIN,
            MAIN_PANEL_WIDTH, MAX_MAIN_HEIGHT);
    private final AuxPanel friendPanel = new AuxPanel("Friends", CATEGORY_X,
            PANEL_MARGIN + 4 * HEADER_STEP, PANEL_WIDTH, MAX_FRIEND_HEIGHT);
    private final AuxPanel configPanel = new AuxPanel("Config", CATEGORY_X,
            PANEL_MARGIN + 5 * HEADER_STEP, CONFIG_PANEL_WIDTH, MAX_CONFIG_HEIGHT);

    private String searchText = "";
    private boolean searchFocused = false;
    private long searchCursorTime = 0L;

    public OldClickGui() {
        super(Component.nullToEmpty(TITLE));
        int slot = 0;
        for (Category category : Category.epsilonValues()) {
            CategoryPanel panel = new CategoryPanel(CATEGORY_X, PANEL_MARGIN + slot * HEADER_STEP,
                    PANEL_WIDTH, CategoryPanel.MODULE_HEIGHT, category);
            this.categoryPanels.add(panel);
            this.allButtons.put(category, new ArrayList<>(panel.moduleButtons));
            slot++;
        }
        this.panels.add(this.mainPanel);
        this.panels.addAll(this.categoryPanels);
        this.panels.add(this.friendPanel);
        this.panels.add(this.configPanel);
        this.applyFilter();
    }

    @Override
    public void init() {
        super.init();
        for (CategoryPanel panel : this.categoryPanels) {
            for (ModuleButton button : this.allButtons.getOrDefault(panel.category, List.of())) {
                button.resetTransientState();
            }
            panel.resetPanelState();
        }
        int screenWidth = Math.max(0, this.width);
        int screenHeight = Math.max(0, this.height);
        int categoryWidth = Math.max(0, Math.min(PANEL_WIDTH, screenWidth));
        for (int i = 0; i < this.categoryPanels.size(); i++) {
            CategoryPanel panel = this.categoryPanels.get(i);
            panel.width = categoryWidth;
            DropdownLayout.Rect rect = DropdownLayout.clampToScreen(screenWidth, screenHeight,
                    CATEGORY_X, PANEL_MARGIN + i * HEADER_STEP, categoryWidth, panelHeight(panel));
            panel.x = (int) Math.floor(rect.x());
            panel.y = (int) Math.floor(rect.y());
        }
        layoutAux(this.mainPanel, PANEL_MARGIN, PANEL_MARGIN, MAIN_PANEL_WIDTH,
                CategoryPanel.HEADER_HEIGHT + 4 * AUX_ROW_HEIGHT + PANEL_BOTTOM_PADDING);
        layoutAux(this.friendPanel, CATEGORY_X, PANEL_MARGIN + 4 * HEADER_STEP, PANEL_WIDTH,
                CategoryPanel.HEADER_HEIGHT
                        + EpsilonFriendManager.names().size() * AUX_ROW_HEIGHT + PANEL_BOTTOM_PADDING);
        layoutAux(this.configPanel, CATEGORY_X, PANEL_MARGIN + 5 * HEADER_STEP, CONFIG_PANEL_WIDTH,
                CategoryPanel.HEADER_HEIGHT + 12 + 2 * CONFIG_BUTTON_HEIGHT
                        + CONFIG_BUTTON_GAP + PANEL_BOTTOM_PADDING);
        this.applyFilter();
    }

    private void layoutAux(AuxPanel panel, int x, int y, int width, int contentHeight) {
        int limit = Math.max(0, Math.min(panel.maxHeight, panelHeightLimit()));
        int height = Math.max(0, Math.min(contentHeight, limit));
        DropdownLayout.Rect rect = DropdownLayout.clampToScreen(
                Math.max(0, this.width), Math.max(0, this.height), x, y, width, height);
        panel.x = (int) Math.floor(rect.x());
        panel.y = (int) Math.floor(rect.y());
        panel.width = (int) Math.floor(rect.width());
        panel.height = (int) Math.floor(rect.height());
        panel.scroll = 0;
    }

    private static int maxClamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }

    /** 源 MAX_PANEL_HEIGHT=350，同时受屏高 72% 限制。 */
    private int panelHeightLimit() {
        return Math.max(0, Math.min(MAX_PANEL_HEIGHT,
                (int) Math.floor(Math.max(0, this.height) * SCREEN_HEIGHT_FRACTION)));
    }

    private int categoryContentLimit() {
        return Math.max(0, Math.min(CATEGORY_DRAW_CAP, panelHeightLimit())
                - CategoryPanel.HEADER_HEIGHT - PANEL_BOTTOM_PADDING);
    }

    /** 与 CategoryPanel 实际绘制高度一致的命中区高度。 */
    private int panelHeight(CategoryPanel panel) {
        int content = 0;
        for (ModuleButton button : panel.moduleButtons) {
            content += Math.max(0, button.getTotalHeight());
        }
        int visible = Math.max(0, Math.min(content, categoryContentLimit()));
        return CategoryPanel.HEADER_HEIGHT + visible + PANEL_BOTTOM_PADDING;
    }

    /** Panel height visible on screen; never larger than the viewport. */
    private int visiblePanelHeight(CategoryPanel panel) {
        int top = Math.max(0, panel.y);
        return Math.max(0, Math.min(panelHeight(panel), Math.max(0, this.height - top)));
    }

    private int panelBottom(CategoryPanel panel) {
        return Math.max(0, panel.y) + visiblePanelHeight(panel);
    }

    private boolean isOnScreen(CategoryPanel panel) {
        int width = Math.max(0, panel.width);
        int height = visiblePanelHeight(panel);
        return width > 0 && height > 0
                && panel.x + width > 0 && panel.x < this.width
                && panel.y + height > 0 && panel.y < this.height;
    }

    /** 按模块名过滤分类面板内容；保留全部按钮快照以便恢复。 */
    private void applyFilter() {
        String query = this.searchText.trim().toLowerCase(Locale.ROOT);
        for (CategoryPanel panel : this.categoryPanels) {
            List<ModuleButton> all = this.allButtons.get(panel.category);
            if (all == null) {
                continue;
            }
            List<ModuleButton> shown = new ArrayList<>(all.size());
            for (ModuleButton button : all) {
                Module module = button.module;
                String name = module == null || module.getName() == null ? "" : module.getName();
                if (query.isEmpty() || name.toLowerCase(Locale.ROOT).contains(query)) {
                    shown.add(button);
                }
            }
            if (!panel.moduleButtons.equals(shown)) {
                panel.moduleButtons.clear();
                panel.moduleButtons.addAll(shown);
                panel.recalcLayout();
            }
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        int screenWidth = Math.max(0, this.width);
        int screenHeight = Math.max(0, this.height);
        if (screenWidth > 0 && screenHeight > 0) {
            guiGraphics.fill(0, 0, screenWidth, screenHeight, SCRIM_COLOR);
        }
        for (Object panel : this.panels) {
            if (panel instanceof CategoryPanel categoryPanel) {
                if (isOnScreen(categoryPanel)) {
                    categoryPanel.render(guiGraphics, mouseX, mouseY, partialTicks);
                }
            } else if (panel instanceof AuxPanel auxPanel) {
                renderAux(guiGraphics, auxPanel, mouseX, mouseY);
            }
        }
        renderSearchField(guiGraphics);
        super.render(guiGraphics, mouseX, mouseY, partialTicks);
    }

    private void renderAux(GuiGraphics guiGraphics, AuxPanel panel, int mouseX, int mouseY) {
        int left = Math.max(0, panel.x);
        int top = Math.max(0, panel.y);
        int width = Math.max(0, Math.min(panel.width, Math.max(0, this.width) - left));
        int height = Math.max(0, Math.min(panel.height, Math.max(0, this.height) - top));
        if (width <= 0 || height <= 0) {
            return;
        }
        float px = (float) left;
        float py = (float) top;
        float pw = (float) width;
        float ph = (float) height;
        float radius = Math.max(0.0f, Math.min(10.0f, Math.min(pw, ph) / 2.0f));
        float headerHeight = Math.min((float) CategoryPanel.HEADER_HEIGHT, ph);
        float headerRadius = Math.max(0.0f, Math.min(radius, headerHeight / 2.0f));
        boolean hovered = panel.isHeaderHovered(mouseX, mouseY);
        Renderer.render(guiGraphics, ignored -> {
            GlHelper.drawRoundedRect(px, py, pw, ph, radius,
                    paint(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, 226)));
            GlHelper.drawRoundedRectCorners(px, py, pw, headerHeight,
                    headerRadius, headerRadius, 0.0f, 0.0f,
                    paint(withAlpha(hovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB
                            : EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, 255)));
            GlHelper.drawRect(px + 2.0f, py + headerHeight - 0.7f,
                    Math.max(0.0f, pw - 4.0f), 0.7f,
                    paint(withAlpha(EpsilonGuiTheme.OUTLINE_ARGB, 70)));
            FontRenderer titleFont = FontPresets.epsilonDefault(11.0f);
            GlHelper.drawText(fitText(panel.title, titleFont, pw - 16.0f), px + 8.0f,
                    py + (headerHeight - titleFont.getMetrics().height()) * 0.5f,
                    titleFont, EpsilonGuiTheme.TEXT_PRIMARY_ARGB);
            drawAuxBody(panel, px, py + headerHeight, pw, ph - headerHeight, mouseX, mouseY);
        });
    }

    private void drawAuxBody(AuxPanel panel, float x, float y, float width, float height,
                             int mouseX, int mouseY) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        FontRenderer font = FontPresets.epsilonDefault(9.0f);
        if (panel == this.mainPanel) {
            int total = 0;
            for (List<ModuleButton> buttons : this.allButtons.values()) {
                total += buttons.size();
            }
            drawBodyLine("v" + ZenClient.VERSION, x + 8.0f, y + 6.0f, width - 16.0f,
                    font, EpsilonGuiTheme.TEXT_SECONDARY_ARGB);
            drawBodyLine("Modules: " + total, x + 8.0f, y + 6.0f + AUX_ROW_HEIGHT,
                    width - 16.0f, font, EpsilonGuiTheme.TEXT_SECONDARY_ARGB);
            drawBodyLine("Right Shift: GUI", x + 8.0f, y + 6.0f + 2 * AUX_ROW_HEIGHT,
                    width - 16.0f, font, EpsilonGuiTheme.TEXT_MUTED_ARGB);
            return;
        }
        if (panel == this.friendPanel) {
            List<String> names = EpsilonFriendManager.names();
            if (names.isEmpty()) {
                drawBodyLine("No friends", x + 8.0f, y + 6.0f, width - 16.0f,
                        font, EpsilonGuiTheme.TEXT_MUTED_ARGB);
                return;
            }
            int rows = Math.max(0, (int) ((height - 6.0f) / AUX_ROW_HEIGHT));
            int maxFirst = Math.max(0, names.size() - rows);
            int first = maxClamp(panel.scroll, 0, maxFirst);
            for (int i = 0; i < rows && first + i < names.size(); i++) {
                drawBodyLine(names.get(first + i), x + 8.0f, y + 4.0f + i * AUX_ROW_HEIGHT,
                        width - 16.0f, font, EpsilonGuiTheme.TEXT_PRIMARY_ARGB);
            }
            return;
        }
        if (panel == this.configPanel) {
            drawConfigButton(x + 6.0f, y + 6.0f, width - 12.0f, CONFIG_BUTTON_HEIGHT,
                    "Save", mouseX, mouseY);
            drawConfigButton(x + 6.0f, y + 6.0f + CONFIG_BUTTON_HEIGHT + CONFIG_BUTTON_GAP,
                    width - 12.0f, CONFIG_BUTTON_HEIGHT, "Load", mouseX, mouseY);
        }
    }

    private void drawBodyLine(String text, float x, float y, float maxWidth,
                              FontRenderer font, int color) {
        if (maxWidth <= 0.0f) {
            return;
        }
        GlHelper.drawText(fitText(text, font, maxWidth), x, y, font, color);
    }

    private void drawConfigButton(float x, float y, float width, float height,
                                  String label, int mouseX, int mouseY) {
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        float radius = Math.max(0.0f, Math.min(7.0f, Math.min(width, height) / 2.0f));
        boolean hovered = mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        GlHelper.drawRoundedRect(x, y, width, height, radius, paint(withAlpha(
                hovered ? EpsilonGuiTheme.PRIMARY_CONTAINER_ARGB
                        : EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, 255)));
        GlHelper.drawRect(x, y, width, 1.0f, paint(withAlpha(EpsilonGuiTheme.OUTLINE_ARGB, 60)));
        FontRenderer font = FontPresets.epsilonDefault(10.0f);
        float textWidth = GlHelper.getStringWidth(label, font);
        GlHelper.drawText(label, x + (width - textWidth) * 0.5f,
                y + (height - font.getMetrics().height()) * 0.5f, font,
                EpsilonGuiTheme.TEXT_PRIMARY_ARGB);
    }

    private void renderSearchField(GuiGraphics guiGraphics) {
        int x = searchX();
        int y = searchY();
        int width = searchWidth();
        int height = Math.max(0, Math.min(SEARCH_HEIGHT, Math.max(0, this.height) - y));
        if (width <= 0 || height <= 0) {
            return;
        }
        Renderer.render(guiGraphics, ignored -> {
            GlHelper.drawRoundedRect(x, y, width, height, 7.0f,
                    paint(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, 235)));
            GlHelper.drawRect(x + 1.0f, y + height - 1.0f, Math.max(0, width - 2), 1.0f,
                    paint(withAlpha(this.searchFocused ? EpsilonGuiTheme.PRIMARY_ARGB
                            : EpsilonGuiTheme.OUTLINE_ARGB, this.searchFocused ? 220 : 70)));
            FontRenderer icons = FontPresets.epsilonIcons(11.0f);
            FontRenderer font = FontPresets.epsilonDefault(8.0f);
            GlHelper.drawText(ICON_SEARCH, x + 3.0f, y + (height - 11.0f) * 0.5f,
                    icons, EpsilonGuiTheme.TEXT_MUTED_ARGB);
            float textX = x + 16.0f;
            float textY = y + (height - font.getMetrics().height()) * 0.5f;
            float available = Math.max(0.0f, x + width - 4.0f - textX);
            String text = this.searchText.isEmpty() ? "Search" : this.searchText;
            while (!text.isEmpty() && GlHelper.getStringWidth(text, font) > available) {
                text = text.substring(1);
            }
            GlHelper.drawText(text, textX, textY, font, this.searchText.isEmpty()
                    ? EpsilonGuiTheme.TEXT_MUTED_ARGB : EpsilonGuiTheme.TEXT_PRIMARY_ARGB);
            if (this.searchFocused) {
                float blink = (float) (Math.sin(
                        (System.currentTimeMillis() - this.searchCursorTime) / 200.0) * 0.5 + 0.5);
                GlHelper.drawRect(textX + GlHelper.getStringWidth(text, font) + 2.0f,
                        y + 3.0f, 1.0f, Math.max(0.0f, height - 6.0f),
                        paint(withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, (int) (blink * 255))));
            }
        });
    }

    private int searchX() {
        return Math.max(0, Math.min(PANEL_MARGIN, Math.max(0, this.width)));
    }

    private int searchY() {
        return Math.max(0, Math.max(0, this.height) - SEARCH_BOTTOM_OFFSET);
    }

    private int searchWidth() {
        int width = maxClamp(this.width - PANEL_MARGIN * 2, SEARCH_MIN_WIDTH, SEARCH_MAX_WIDTH);
        return Math.max(0, Math.min(width, Math.max(0, this.width) - searchX()));
    }

    private boolean isOverSearch(double mouseX, double mouseY) {
        int x = searchX();
        int y = searchY();
        int width = searchWidth();
        int height = Math.max(0, Math.min(SEARCH_HEIGHT, Math.max(0, this.height) - y));
        return width > 0 && height > 0
                && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    private boolean configButtonHit(double mouseX, double mouseY, int index) {
        int left = Math.max(0, this.configPanel.x) + 6;
        int top = Math.max(0, this.configPanel.y) + CategoryPanel.HEADER_HEIGHT + 6
                + index * (CONFIG_BUTTON_HEIGHT + CONFIG_BUTTON_GAP);
        int right = Math.min(Math.max(0, this.width), left + Math.max(0, this.configPanel.width - 12));
        int bottom = Math.min(Math.max(0, this.height), top + CONFIG_BUTTON_HEIGHT);
        return right > left && bottom > top
                && mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
    }

    private static void saveConfig() {
        ZenClient client = ZenClient.getInstance();
        if (client != null && client.getConfigManager() != null) {
            client.getConfigManager().saveAll();
        }
    }

    private static void loadConfig() {
        ZenClient client = ZenClient.getInstance();
        if (client != null && client.getConfigManager() != null) {
            client.getConfigManager().loadAll();
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        for (Object panel : this.panels) {
            if (panel instanceof CategoryPanel categoryPanel) {
                categoryPanel.mouseReleased(mouseX, mouseY, button);
            } else {
                ((AuxPanel) panel).dragging = false;
            }
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (isOverSearch(mouseX, mouseY)) {
            this.searchFocused = true;
            this.searchCursorTime = System.currentTimeMillis();
            return true;
        }
        this.searchFocused = false;
        for (int i = this.panels.size() - 1; i >= 0; i--) {
            Object panel = this.panels.get(i);
            boolean handled;
            if (panel instanceof CategoryPanel categoryPanel) {
                if (!isOverPanel(categoryPanel, mouseX, mouseY)) {
                    continue;
                }
                categoryPanel.mouseClicked(mouseX, mouseY, button);
                handled = true;
            } else {
                handled = handleAuxClick((AuxPanel) panel, mouseX, mouseY, button);
                if (!handled) {
                    continue;
                }
            }
            if (i < this.panels.size() - 1) {
                this.panels.remove(i);
                this.panels.add(panel);
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean handleAuxClick(AuxPanel panel, double mouseX, double mouseY, int button) {
        if (!panel.contains(mouseX, mouseY)) {
            return false;
        }
        if (panel == this.configPanel && button == 0) {
            if (configButtonHit(mouseX, mouseY, 0)) {
                saveConfig();
                return true;
            }
            if (configButtonHit(mouseX, mouseY, 1)) {
                loadConfig();
                return true;
            }
        }
        if (button == 0 && panel.isHeaderHovered(mouseX, mouseY)) {
            panel.dragging = true;
            panel.dragOffsetX = (int) Math.round(mouseX - panel.x);
            panel.dragOffsetY = (int) Math.round(mouseY - panel.y);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button,
                                double dragX, double dragY) {
        for (int i = this.panels.size() - 1; i >= 0; i--) {
            Object panel = this.panels.get(i);
            if (panel instanceof CategoryPanel categoryPanel) {
                if (!categoryPanel.dragging) {
                    continue;
                }
                categoryPanel.mouseDragged(mouseX, mouseY);
                categoryPanel.x = maxClamp(categoryPanel.x, 0,
                        Math.max(0, this.width - Math.max(0, categoryPanel.width)));
                categoryPanel.y = maxClamp(categoryPanel.y, 0,
                        Math.max(0, this.height - visiblePanelHeight(categoryPanel)));
                return true;
            }
            AuxPanel auxPanel = (AuxPanel) panel;
            if (!auxPanel.dragging) {
                continue;
            }
            auxPanel.mouseDragged(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        for (int i = this.panels.size() - 1; i >= 0; i--) {
            Object panel = this.panels.get(i);
            if (panel instanceof CategoryPanel categoryPanel) {
                if (!isOverPanel(categoryPanel, mouseX, mouseY)) {
                    continue;
                }
                categoryPanel.mouseScrolled(mouseX, mouseY, scrollDelta);
                return true;
            }
            AuxPanel auxPanel = (AuxPanel) panel;
            if (!auxPanel.contains(mouseX, mouseY)) {
                continue;
            }
            auxPanel.mouseScrolled(scrollDelta);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollDelta);
    }

    private boolean isOverPanel(CategoryPanel panel, double mouseX, double mouseY) {
        int left = Math.max(0, panel.x);
        int right = Math.min(Math.max(0, this.width), panel.x + Math.max(0, panel.width));
        int top = Math.max(0, panel.y);
        int bottom = Math.min(Math.max(0, this.height), panelBottom(panel));
        return right > left && bottom > top
                && mouseX >= left && mouseX < right
                && mouseY >= top && mouseY < bottom;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        if (this.searchFocused) {
            this.searchCursorTime = System.currentTimeMillis();
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !this.searchText.isEmpty()) {
                this.searchText = this.searchText.substring(0, this.searchText.length() - 1);
                this.applyFilter();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                this.searchFocused = false;
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (this.searchFocused) {
            if (Character.isISOControl(codePoint) || this.searchText.length() >= SEARCH_MAX_LENGTH) {
                return true;
            }
            this.searchText += codePoint;
            this.applyFilter();
            this.searchCursorTime = System.currentTimeMillis();
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (ZenClient.isReady()) {
            ZenClient.instance.getConfigManager().saveAll();
        }
        super.onClose();
    }

    private static int withAlpha(int argb, int alpha) {
        return argb & 0x00FFFFFF | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    private static Paint paint(int argb) {
        return new Paint().setColor(argb);
    }

    private static String fitText(String text, FontRenderer font, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0.0f) {
            return "";
        }
        if (GlHelper.getStringWidth(text, font) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        if (GlHelper.getStringWidth(ellipsis, font) >= maxWidth) {
            return ellipsis;
        }
        for (int length = text.length() - 1; length > 0; --length) {
            String candidate = text.substring(0, length) + ellipsis;
            if (GlHelper.getStringWidth(candidate, font) <= maxWidth) {
                return candidate;
            }
        }
        return ellipsis;
    }

    /** 轻量辅助面板：标题、可拖拽表头、非负矩形与内容滚动偏移。 */
    private final class AuxPanel {
        final String title;
        final int maxHeight;
        int x;
        int y;
        int width;
        int height;
        boolean dragging;
        int dragOffsetX;
        int dragOffsetY;
        int scroll;

        AuxPanel(String title, int x, int y, int width, int maxHeight) {
            this.title = title;
            this.x = Math.max(0, x);
            this.y = Math.max(0, y);
            this.width = Math.max(0, width);
            this.height = 0;
            this.maxHeight = Math.max(0, maxHeight);
        }

        boolean contains(double mouseX, double mouseY) {
            int left = Math.max(0, this.x);
            int top = Math.max(0, this.y);
            int right = Math.min(Math.max(0, OldClickGui.this.width), left + Math.max(0, this.width));
            int bottom = Math.min(Math.max(0, OldClickGui.this.height), top + Math.max(0, this.height));
            return right > left && bottom > top
                    && mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
        }

        boolean isHeaderHovered(double mouseX, double mouseY) {
            int left = Math.max(0, this.x);
            int top = Math.max(0, this.y);
            int right = Math.min(Math.max(0, OldClickGui.this.width), left + Math.max(0, this.width));
            int bottom = Math.min(Math.max(0, OldClickGui.this.height),
                    top + Math.min(CategoryPanel.HEADER_HEIGHT, Math.max(0, this.height)));
            return right > left && bottom > top
                    && mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom;
        }

        void mouseDragged(double mouseX, double mouseY) {
            if (!this.dragging) {
                return;
            }
            int maxX = Math.max(0, OldClickGui.this.width - Math.max(0, this.width));
            int maxY = Math.max(0, OldClickGui.this.height - Math.max(0, this.height));
            this.x = maxClamp((int) Math.round(mouseX - this.dragOffsetX), 0, maxX);
            this.y = maxClamp((int) Math.round(mouseY - this.dragOffsetY), 0, maxY);
        }

        void mouseScrolled(double scrollDelta) {
            if (this != friendPanel) {
                return;
            }
            int body = Math.max(0, Math.max(0, this.height)
                    - CategoryPanel.HEADER_HEIGHT - 6);
            int rows = body / AUX_ROW_HEIGHT;
            int maxFirst = Math.max(0, EpsilonFriendManager.names().size() - rows);
            this.scroll = maxClamp(this.scroll - (int) Math.round(scrollDelta * 2), 0, maxFirst);
        }
    }
}
