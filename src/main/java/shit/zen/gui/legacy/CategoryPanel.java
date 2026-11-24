package shit.zen.gui.legacy;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon Dropdown 风格的分类面板：28px 表头（分类图标 + 名称 + 模块数）、19px 模块行、
 * 16px/3px 设置行、滚轮滚动与拖拽表头。
 *
 * <p>布局常量对齐 Epsilon 26.2 的 DropdownTheme，配色与字体来自本工程的
 * {@link EpsilonGuiTheme} 与 {@link FontPresets}。内容区按面板和屏幕双重裁剪，
 * 所有尺寸和圆角均为非负，避免 scissor 产生 GL_INVALID_VALUE。</p>
 */
public class CategoryPanel {
    /** 每格滚轮移动 28px，对应 DropdownTheme.SCROLL_SPEED。 */
    public static final int SCROLL_SPEED = 28;
    public static final int PANEL_WIDTH = EpsilonGuiTheme.PANEL_WIDTH;
    /** 源 DropdownTheme.PANEL_HEADER_HEIGHT。 */
    public static final int HEADER_HEIGHT = 28;
    /** 源 DropdownTheme.MODULE_HEIGHT / SETTING_HEIGHT / SETTING_GAP。 */
    public static final int MODULE_HEIGHT = EpsilonGuiTheme.MODULE_HEIGHT;
    public static final int SETTING_HEIGHT = EpsilonGuiTheme.SETTING_HEIGHT;
    public static final int SETTING_GAP = EpsilonGuiTheme.SETTING_GAP;

    private static final int PANEL_RADIUS = 10;
    private static final int CARD_RADIUS = EpsilonGuiTheme.CARD_RADIUS;
    private static final int MAX_PANEL_HEIGHT = 300;
    private static final int PANEL_BOTTOM_PADDING = 8;
    private static final float HEADER_ICON_SIZE = 16.0f;
    private static final float HEADER_TITLE_SIZE = 11.0f;
    private static final float HEADER_COUNT_SIZE = 9.0f;
    private static final float COUNT_CHIP_HEIGHT = 15.0f;
    private static final float LAYOUT_LERP = 0.2f;
    private static final float LAYOUT_SNAP = 0.5f;

    public int x;
    public int y;
    public int dragOffsetX;
    public int dragOffsetY;
    public int width;
    /** 单个模块行的高度（19px）；表头高度由 {@link #HEADER_HEIGHT} 单独给出。 */
    public int rowHeight;
    public Category category;
    public boolean dragging;
    public boolean expanded;
    public List<ModuleButton> moduleButtons;

    private float[] targetOffsets;
    private float[] currentOffsets;
    private long lastTime = System.currentTimeMillis();
    private boolean needsLayout = false;
    private final int initialX;
    private final int initialY;
    private int scrollAmount;

    public CategoryPanel(int x, int y, int width, int rowHeight, Category category) {
        this.x = Math.max(0, x);
        this.y = Math.max(0, y);
        this.initialX = this.x;
        this.initialY = this.y;
        this.width = Math.max(0, width);
        this.rowHeight = Math.max(1, rowHeight);
        this.category = category;
        this.dragging = false;
        this.expanded = false;
        this.moduleButtons = new ArrayList<>();
        ZenClient client = ZenClient.getInstance();
        if (category != null && client != null && client.getModuleManager() != null) {
            int buttonY = HEADER_HEIGHT;
            for (Module module : client.getModuleManager().getModulesByCategory(category)) {
                if (module == null) {
                    continue;
                }
                this.moduleButtons.add(new ModuleButton(module, this, buttonY));
                buttonY += this.rowHeight;
            }
        }
        this.initOffsets();
    }

    private void initOffsets() {
        this.targetOffsets = new float[this.moduleButtons.size()];
        this.currentOffsets = new float[this.moduleButtons.size()];
        for (int i = 0; i < this.moduleButtons.size(); ++i) {
            float target = (float) HEADER_HEIGHT + (float) i * (float) this.rowHeight;
            this.targetOffsets[i] = target;
            this.currentOffsets[i] = target;
            this.moduleButtons.get(i).yOffset = (int) target - this.scrollAmount;
        }
    }

    /** 逐帧推进交错布局；单帧步长有上限，长帧不会让模块行突然跳位。 */
    public void tick() {
        if (!this.needsLayout) {
            return;
        }
        long now = System.currentTimeMillis();
        float deltaSeconds = Math.max(0.0f, Math.min(0.1f, (now - this.lastTime) / 1000.0f));
        this.lastTime = now;
        float step = Math.min(1.0f, LAYOUT_LERP * deltaSeconds * 60.0f);

        boolean stillAnimating = false;
        for (ModuleButton moduleButton : this.moduleButtons) {
            if (moduleButton.isAnimating()) {
                stillAnimating = true;
            }
        }
        for (int i = 0; i < this.moduleButtons.size(); ++i) {
            float diff = this.targetOffsets[i] - this.currentOffsets[i];
            if (Math.abs(diff) > LAYOUT_SNAP) {
                this.currentOffsets[i] += diff * step;
                stillAnimating = true;
            } else {
                this.currentOffsets[i] = this.targetOffsets[i];
            }
            this.moduleButtons.get(i).yOffset = (int) this.currentOffsets[i] - this.scrollAmount;
        }
        this.needsLayout = stillAnimating;
    }

    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        this.tick();
        int screenWidth = screenWidth();
        int screenHeight = screenHeight();
        int panelX = Math.max(0, this.x);
        int panelY = Math.max(0, this.y);
        int panelWidth = Math.max(0, Math.min(this.width, screenWidth - panelX));
        int visibleHeight = this.computeVisibleHeight();
        int panelHeight = HEADER_HEIGHT + visibleHeight + PANEL_BOTTOM_PADDING;
        if (panelWidth <= 0 || panelHeight <= 0) {
            return;
        }

        float px = (float) panelX;
        float py = (float) panelY;
        float pw = (float) panelWidth;
        float ph = (float) panelHeight;
        float radius = Math.max(0.0f, Math.min(PANEL_RADIUS, Math.min(pw, ph) / 2.0f));
        float headerRadius = Math.max(0.0f, Math.min(radius, (float) HEADER_HEIGHT / 2.0f));

        Renderer.render(guiGraphics, ignored -> {
            GlHelper.drawRoundedRect(px, py, pw, ph, radius,
                    paint(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, 226)));
            GlHelper.drawRoundedRectCorners(px, py, pw, HEADER_HEIGHT,
                    headerRadius, headerRadius, 0.0f, 0.0f,
                    paint(this.isHovered(mouseX, mouseY)
                            ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB
                            : EpsilonGuiTheme.SURFACE_CONTAINER_ARGB));
            GlHelper.drawRect(px + 2.0f, py + HEADER_HEIGHT - 0.7f,
                    Math.max(0.0f, pw - 4.0f), 0.7f,
                    paint(withAlpha(EpsilonGuiTheme.OUTLINE_ARGB, 70)));

            FontRenderer iconFont = FontPresets.epsilonIcons(HEADER_ICON_SIZE);
            FontRenderer titleFont = FontPresets.epsilonDefault(HEADER_TITLE_SIZE);
            FontRenderer countFont = FontPresets.epsilonDefault(HEADER_COUNT_SIZE);
            String icon = categoryIcon(this.category);
            float iconY = py + ((float) HEADER_HEIGHT - iconFont.getMetrics().height()) * 0.5f;
            GlHelper.drawText(icon, px + 5.0f, iconY, iconFont, EpsilonGuiTheme.PRIMARY_ARGB);

            String count = Integer.toString(this.moduleButtons.size());
            float countWidth = GlHelper.getStringWidth(count, countFont);
            float chipWidth = Math.max(0.0f, Math.min(countWidth + 10.0f, pw - 8.0f));
            float chipX = px + Math.max(0.0f, pw - chipWidth - 4.0f);
            float chipY = py + ((float) HEADER_HEIGHT - COUNT_CHIP_HEIGHT) * 0.5f;
            if (chipWidth > countWidth + 1.0f) {
                float chipRadius = Math.max(0.0f,
                        Math.min(CARD_RADIUS, Math.min(chipWidth, COUNT_CHIP_HEIGHT) / 2.0f));
                GlHelper.drawRoundedRect(chipX, chipY, chipWidth, COUNT_CHIP_HEIGHT, chipRadius,
                        paint(withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_LOW_ARGB, 220)));
                GlHelper.drawText(count, chipX + 5.0f,
                        chipY + (COUNT_CHIP_HEIGHT - countFont.getMetrics().height()) * 0.5f,
                        countFont, EpsilonGuiTheme.PRIMARY_ARGB);
            }

            float titleX = px + 24.0f;
            float titleY = py + ((float) HEADER_HEIGHT - titleFont.getMetrics().height()) * 0.5f;
            float titleWidth = Math.max(0.0f, chipX - titleX - 4.0f);
            String title = fitText(categoryName(this.category), titleFont, titleWidth);
            GlHelper.drawText(title, titleX, titleY, titleFont, EpsilonGuiTheme.TEXT_PRIMARY_ARGB);
        });

        // scissor 同时钳到面板和屏幕：负尺寸会触发 GL_INVALID_VALUE。
        int clipX = Math.max(0, panelX);
        int clipY = Math.max(0, panelY + HEADER_HEIGHT);
        int clipWidth = Math.max(0, Math.min(screenWidth, panelX + panelWidth) - clipX);
        int clipHeight = Math.max(0,
                Math.min(screenHeight, panelY + HEADER_HEIGHT + visibleHeight) - clipY);
        if (clipWidth <= 0 || clipHeight <= 0) {
            return;
        }
        RenderUtil.pushScissor(clipX, clipY, clipWidth, clipHeight);
        try {
            PoseStack pose = guiGraphics.pose();
            for (ModuleButton moduleButton : this.moduleButtons) {
                int rowY = panelY + moduleButton.yOffset;
                int rowHeight = Math.max(0, moduleButton.getTotalHeight());
                if (rowY + rowHeight < clipY || rowY > clipY + clipHeight) {
                    continue;
                }
                moduleButton.render(pose, mouseX, mouseY, partialTicks);
            }
        } finally {
            RenderUtil.popScissor();
        }
    }

    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (this.isHovered(mouseX, mouseY)) {
            if (button == 0) {
                this.dragging = true;
                this.dragOffsetX = (int) (mouseX - (double) this.x);
                this.dragOffsetY = (int) (mouseY - (double) this.y);
            } else if (button == 1) {
                this.expanded = !this.expanded;
                this.recalcLayout();
            }
        }
        for (ModuleButton moduleButton : this.moduleButtons) {
            moduleButton.mouseClicked(mouseX, mouseY, button);
        }
    }

    public void mouseReleased(double mouseX, double mouseY, int button) {
        for (ModuleButton moduleButton : this.moduleButtons) {
            moduleButton.mouseReleased(mouseX, mouseY, button);
        }
        if (button == 0 && this.dragging) {
            this.dragging = false;
        }
    }

    public void mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        this.applyScroll(mouseX, mouseY, scrollDelta);
    }

    private boolean isPanelHovered(double mouseX, double mouseY) {
        if (mouseX < (double) this.x
                || mouseX > (double) (this.x + Math.max(0, this.width))) {
            return false;
        }
        double top = Math.max((double) this.y, 0.0);
        double bottom = top + (double) HEADER_HEIGHT + (double) this.computeVisibleHeight();
        return mouseY >= top && mouseY <= bottom;
    }

    /** 与源 AbstractDropdownPanel 一致：滚轮调整目标滚动量并钳制在 [0, maxScroll]。 */
    public void applyScroll(double mouseX, double mouseY, double scrollDelta) {
        if (!this.isPanelHovered(mouseX, mouseY)) {
            return;
        }
        int maxScroll = this.computeMaxScroll();
        int previous = this.scrollAmount;
        double next = (double) previous - scrollDelta * (double) SCROLL_SPEED;
        this.scrollAmount = (int) Math.round(Math.max(0.0, Math.min(next, (double) maxScroll)));
        if (this.scrollAmount != previous) {
            this.needsLayout = true;
            this.lastTime = System.currentTimeMillis();
        }
    }

    private int computeContentHeight() {
        int height = HEADER_HEIGHT + PANEL_BOTTOM_PADDING;
        for (ModuleButton moduleButton : this.moduleButtons) {
            height += Math.max(0, moduleButton.getTotalHeight());
        }
        return height;
    }

    private int computeVisibleHeight() {
        int contentHeight = Math.max(0, this.computeContentHeight() - HEADER_HEIGHT - PANEL_BOTTOM_PADDING);
        int themeLimit = Math.max(0, MAX_PANEL_HEIGHT - HEADER_HEIGHT - PANEL_BOTTOM_PADDING);
        int screenLimit = Math.max(0, screenHeight() - Math.max(0, this.y) - HEADER_HEIGHT - PANEL_BOTTOM_PADDING);
        return Math.max(0, Math.min(contentHeight, Math.min(themeLimit, screenLimit)));
    }

    private int computeMaxScroll() {
        int contentHeight = Math.max(0, this.computeContentHeight() - HEADER_HEIGHT - PANEL_BOTTOM_PADDING);
        return Math.max(0, contentHeight - this.computeVisibleHeight());
    }

    /** 重新打开 GUI 时恢复拖拽前的位置和滚动偏移。 */
    public void resetPanelState() {
        this.x = this.initialX;
        this.y = this.initialY;
        this.dragging = false;
        this.scrollAmount = 0;
        this.recalcLayout();
    }

    public boolean isHovered(double mouseX, double mouseY) {
        return mouseX > (double) this.x && mouseX < (double) (this.x + Math.max(0, this.width))
                && mouseY > (double) this.y
                && mouseY < (double) (this.y + HEADER_HEIGHT);
    }

    public void mouseDragged(double mouseX, double mouseY) {
        if (!this.dragging) {
            return;
        }
        int maxX = Math.max(0, screenWidth() - Math.max(0, this.width));
        int maxY = Math.max(0, screenHeight() - HEADER_HEIGHT);
        this.x = clamp((int) Math.round(mouseX - (double) this.dragOffsetX), 0, maxX);
        this.y = clamp((int) Math.round(mouseY - (double) this.dragOffsetY), 0, maxY);
    }

    public void recalcLayout() {
        int currentY = HEADER_HEIGHT;
        for (int i = 0; i < this.moduleButtons.size(); ++i) {
            ModuleButton moduleButton = this.moduleButtons.get(i);
            this.targetOffsets[i] = (float) currentY;
            currentY += Math.max(0, moduleButton.getTotalHeight());
        }
        this.needsLayout = true;
        this.lastTime = System.currentTimeMillis();
    }

    private static int screenWidth() {
        return Math.max(0, Minecraft.getInstance().getWindow().getGuiScaledWidth());
    }

    private static int screenHeight() {
        return Math.max(0, Minecraft.getInstance().getWindow().getGuiScaledHeight());
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }

    private static int withAlpha(int argb, int alpha) {
        return argb & 0x00FFFFFF | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    private static Paint paint(int argb) {
        return new Paint().setColor(argb);
    }

    private static String categoryIcon(Category category) {
        if (category == null) {
            return "\uE074";
        }
        return switch (category) {
            case COMBAT -> "\uE074";
            case MOVEMENT -> "\uE511";
            case PLAYER -> "\uE7FD";
            case RENDER -> "\uE8F4";
            case EXPLOIT -> "\uE894";
            case WORLD -> "\uE5D3";
            case MISC -> "\uE24D";
        };
    }

    private static String categoryName(Category category) {
        if (category == null) {
            return "Category";
        }
        return category.displayName == null ? category.name() : category.displayName;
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
}
