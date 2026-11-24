package shit.zen.gui.legacy;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.modules.Module;
import shit.zen.render.CustomFont;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontStore;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.MultiSelectSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easing;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.RenderUtil;

/**
 * Old/Dropdown 风格的模块行，对应源 {@code gui.dropdown.component.ModuleButton}。
 *
 * <p>行高 19px：启用态用 PRIMARY_CONTAINER 铺底并显示左侧 PRIMARY 竖条，hover 提亮；
 * 中键展开设置区，展开动画 220ms（cubic in-out），设置区整体缩进 5px，
 * 每个可见设置占 16px 控件 + 3px 间隔的 19px 槽位。字体与配色均取自
 * {@link FontPresets} 与 {@link EpsilonGuiTheme}；所有宽高与圆角均非负。</p>
 */
public class ModuleButton {
    /** DropdownTheme.SETTING_HEIGHT / SETTING_GAP，合计一个 19px 设置槽位。 */
    public static final int SETTING_HEIGHT = EpsilonGuiTheme.SETTING_HEIGHT;
    public static final int SETTING_GAP = EpsilonGuiTheme.SETTING_GAP;
    public static final int SETTING_STEP = SETTING_HEIGHT + SETTING_GAP;

    /** 与源 DropdownTheme 对齐的常量。 */
    private static final int ROW_INSET = 2;
    private static final int ACCENT_WIDTH = 2;
    private static final int MODULE_PADDING_X = (int) EpsilonGuiTheme.MODULE_PADDING_X;
    private static final int SETTING_INDENT = (int) EpsilonGuiTheme.SETTING_INDENT;
    private static final float MODULE_TEXT_SIZE = 16.0f * EpsilonGuiTheme.MODULE_TEXT_SCALE;
    private static final float ICON_SIZE = 10.0f;
    private static final String ICON_EXPAND_MORE = "\uE5CF";
    private static final String ICON_EXPAND_LESS = "\uE5CE";
    private static final float EXPAND_DURATION = EpsilonGuiTheme.ANIM_EXPAND / 1000.0f;
    private static final float TOGGLE_DURATION = EpsilonGuiTheme.ANIM_TOGGLE / 1000.0f;
    private static final float HOVER_DURATION = EpsilonGuiTheme.ANIM_HOVER / 1000.0f;

    private static final FontRenderer NAME_RENDERER = FontPresets.epsilonDefault(MODULE_TEXT_SIZE);
    private static final FontRenderer ICON_RENDERER = FontPresets.epsilonIcons(ICON_SIZE);

    public Module module;
    public CategoryPanel panel;
    public int yOffset;
    public List<SettingComponent> settingComponents;
    public boolean expanded;

    private final SmoothAnimationTimer expandAnim = new SmoothAnimationTimer();
    private final SmoothAnimationTimer toggleAnim = new SmoothAnimationTimer();
    private final SmoothAnimationTimer hoverAnim = new SmoothAnimationTimer();

    public ModuleButton(Module module, CategoryPanel categoryPanel, int yOffset) {
        this.module = module;
        this.panel = categoryPanel;
        this.yOffset = yOffset;
        this.expanded = false;
        this.settingComponents = new ArrayList<>();
        for (Setting setting : module.getSettings()) {
            if (setting instanceof BooleanSetting) {
                this.settingComponents.add(new BooleanComponent(setting, this, 0));
            } else if (setting instanceof ModeSetting) {
                this.settingComponents.add(new ModeComponent(setting, this, 0));
            } else if (setting instanceof NumberSetting) {
                this.settingComponents.add(new NumberComponent(setting, this, 0));
            } else if (setting instanceof MultiSelectSetting) {
                this.settingComponents.add(new MultiSelectComponent(setting, this, 0));
            }
        }
    }

    // ------------------------------------------------------------------
    // 共享绘制辅助（同包设置组件复用，避免引入新的跨包依赖）
    // ------------------------------------------------------------------

    public static Color lerpColor(Color from, Color to, float progress) {
        float t = clamp01(progress);
        int r = (int) Math.round(from.getRed() + (to.getRed() - from.getRed()) * t);
        int g = (int) Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t);
        int b = (int) Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t);
        int a = (int) Math.round(from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t);
        return new Color(r, g, b, clamp255(a));
    }

    public static int alphaColor(Color color, float scale) {
        float s = clamp01(scale);
        return EpsilonGuiTheme.withAlpha(color, (int) Math.round(color.getAlpha() * s)).getRGB();
    }

    /** 非负值矩形；圆角被钳到较短边的一半，避免出现负尺寸或非法半径。 */
    public static void drawRounded(PoseStack pose, float x, float y, float width, float height,
                                   float radius, int color) {
        float w = Math.max(0.0f, width);
        float h = Math.max(0.0f, height);
        if (w <= 0.0f || h <= 0.0f) {
            return;
        }
        float r = Math.max(0.0f, Math.min(radius, Math.min(w, h) / 2.0f));
        if (r <= 0.5f) {
            RenderUtil.drawFilledRect(pose, x, y, w, h, color);
        } else {
            RenderUtil.drawRoundedRect(pose, x, y, w, h, r, color);
        }
    }

    private static float clamp01(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    private static int clamp255(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static CustomFont nameFont() {
        CustomFont font = NAME_RENDERER.getFont();
        return font != null ? font : FontStore.OPENSANS_16;
    }

    private static CustomFont iconFont() {
        CustomFont font = ICON_RENDERER.getFont();
        return font != null ? font : FontStore.ICON_18;
    }

    /** 与 CategoryPanel 相同的省略策略，保证名称不会压到右侧图标。 */
    private static String fitText(CustomFont font, String text, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0.0f) {
            return "";
        }
        if (font.getStringWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        if (font.getStringWidth(ellipsis) >= maxWidth) {
            return ellipsis;
        }
        for (int length = text.length() - 1; length > 0; --length) {
            String candidate = text.substring(0, length) + ellipsis;
            if (font.getStringWidth(candidate) <= maxWidth) {
                return candidate;
            }
        }
        return ellipsis;
    }

    /** 固定时长的状态动画；目标未变化时复用当前动画，不重置进度。 */
    private static void drive(SmoothAnimationTimer timer, boolean active, float duration, Easing easing) {
        double target = active ? 1.0 : 0.0;
        if (Math.abs(timer.getToValue() - target) < 0.001) {
            return;
        }
        restartAnimation(timer, target, duration, easing);
    }

    /**
     * 直接设置动画状态。SmoothAnimationTimer.animate 在目标等于旧起点时会拒绝反向动画，
     * 因此这里在目标改变时显式重启，保证 hover/展开能随时反向。
     */
    private static void restartAnimation(SmoothAnimationTimer timer, double target,
                                         float duration, Easing easing) {
        timer.setEasing(easing);
        timer.setDuration(duration * 1000.0);
        timer.setStartTime(System.currentTimeMillis());
        timer.setFromValue(timer.getValueF());
        timer.setToValue(target);
    }

    // ------------------------------------------------------------------
    // 设置区布局：每个可见设置占 19px，下拉列表的额外高度计入总高度
    // ------------------------------------------------------------------

    /** 第一个设置行的绝对 Y；紧跟在 19px 模块行之后。 */
    public int getSettingAreaY() {
        return this.panel.y + this.yOffset + this.panel.rowHeight;
    }

    /** 控件高度 16px；剩余 3px 是槽位间隔。 */
    public int getSettingRowHeight() {
        return SETTING_HEIGHT;
    }

    public int getSettingX() {
        return this.panel.x + SETTING_INDENT;
    }

    public int getSettingWidth() {
        return Math.max(0, this.panel.width - SETTING_INDENT * 2);
    }

    private List<SettingComponent> visibleComponents() {
        return this.settingComponents.stream()
                .filter(component -> component.setting.getVisibility().displayable())
                .collect(Collectors.toList());
    }

    private static int dropdownHeight(SettingComponent component) {
        if (component instanceof ModeComponent mode && mode.isDropdownOpen()) {
            return Math.max(0, mode.getDropdownHeight());
        }
        if (component instanceof MultiSelectComponent multi && multi.isDropdownOpen()) {
            return Math.max(0, multi.getDropdownHeight());
        }
        return 0;
    }

    /** 依序写入各设置相对设置区的偏移，再执行访问操作。 */
    private int layoutComponents(int offset, Consumer<SettingComponent> action) {
        for (SettingComponent component : visibleComponents()) {
            component.yOffset = offset;
            action.accept(component);
            offset += SETTING_STEP + dropdownHeight(component);
        }
        return offset;
    }

    public int getTotalHeight() {
        int row = Math.max(0, this.panel.rowHeight);
        return this.expanded ? row + getExpandedHeight() : row;
    }

    public int getExpandedHeight() {
        int total = 0;
        for (SettingComponent component : visibleComponents()) {
            total += SETTING_STEP + dropdownHeight(component);
        }
        return Math.max(0, total);
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    public void render(PoseStack poseStack, int mouseX, int mouseY, float partialTicks) {
        drive(this.hoverAnim, isHovered(mouseX, mouseY), HOVER_DURATION, Easings.EASE_OUT_POW3);
        drive(this.toggleAnim, this.module.isEnabled(), TOGGLE_DURATION, Easings.EASE_OUT_POW3);
        drive(this.expandAnim, this.expanded, EXPAND_DURATION, Easings.easeInOut(3));
        this.hoverAnim.tick();
        this.toggleAnim.tick();
        this.expandAnim.tick();

        float hover = clamp01(this.hoverAnim.getValueF());
        float toggle = clamp01(this.toggleAnim.getValueF());
        float expand = clamp01(this.expandAnim.getValueF());

        int rowHeight = Math.max(0, this.panel.rowHeight);
        int rowX = this.panel.x + ROW_INSET;
        int rowY = this.panel.y + this.yOffset;
        int rowWidth = Math.max(0, this.panel.width - ROW_INSET * 2);
        if (rowWidth <= 0 || rowHeight <= 0) {
            return;
        }

        Color disabled = lerpColor(EpsilonGuiTheme.SURFACE_CONTAINER,
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, hover);
        Color enabled = lerpColor(EpsilonGuiTheme.PRIMARY_CONTAINER,
                lerpColor(EpsilonGuiTheme.PRIMARY_CONTAINER, EpsilonGuiTheme.PRIMARY, 0.15f), hover);
        RenderUtil.drawFilledRect(poseStack, rowX, rowY, rowWidth, rowHeight,
                lerpColor(disabled, enabled, toggle).getRGB());

        // 启用态左侧紫色竖条；竖条随 toggle 动画淡入淡出。
        if (toggle > 0.01f) {
            Color accent = EpsilonGuiTheme.withAlpha(
                    EpsilonGuiTheme.PRIMARY, (int) Math.round(255.0f * toggle));
            RenderUtil.drawFilledRect(poseStack, rowX, rowY + 2.0f, ACCENT_WIDTH,
                    Math.max(0.0f, rowHeight - 4.0f), accent.getRGB());
        }

        // 源 moduleDivider 的细线，alpha 约为 24/255。
        RenderUtil.drawFilledRect(poseStack, rowX, rowY + rowHeight - 1, rowWidth, 1,
                alphaColor(EpsilonGuiTheme.OUTLINE, 0.12f));

        CustomFont nameFont = nameFont();
        String name = this.module.getName() == null ? "" : this.module.getName();
        Color textColor = lerpColor(
                lerpColor(EpsilonGuiTheme.TEXT_SECONDARY, EpsilonGuiTheme.TEXT_PRIMARY, hover),
                lerpColor(EpsilonGuiTheme.TEXT_PRIMARY, EpsilonGuiTheme.ON_PRIMARY_CONTAINER, 0.55f),
                toggle);
        float textY = (float) rowY + ((float) rowHeight - nameFont.getFontHeight()) * 0.5f;
        boolean hasSettings = !this.module.getSettings().isEmpty();
        float reserved = MODULE_PADDING_X + (hasSettings ? MODULE_PADDING_X + ICON_SIZE : 0.0f);
        float nameWidth = Math.max(0.0f, (float) rowWidth - MODULE_PADDING_X - reserved);
        nameFont.drawStringWithShadow(poseStack, fitText(nameFont, name, nameWidth),
                this.panel.x + MODULE_PADDING_X, textY, textColor.getRGB());

        if (hasSettings) {
            CustomFont icons = iconFont();
            String icon = expand > 0.5f ? ICON_EXPAND_LESS : ICON_EXPAND_MORE;
            float iconX = (float) this.panel.x + (float) this.panel.width
                    - MODULE_PADDING_X - icons.getStringWidth(icon);
            float iconY = (float) rowY + ((float) rowHeight - icons.getFontHeight()) * 0.5f;
            Color iconColor = lerpColor(EpsilonGuiTheme.TEXT_MUTED, EpsilonGuiTheme.TEXT_PRIMARY, hover);
            icons.drawString(poseStack, icon, iconX, iconY, alphaColor(iconColor, 0.9f));
        }

        if (expand <= 0.0f) {
            return;
        }

        int contentY = getSettingAreaY();
        int contentHeight = (int) Math.ceil((float) getExpandedHeight() * expand);
        if (contentHeight <= 0) {
            return;
        }
        float cardX = (float) this.panel.x + ROW_INSET;
        float cardWidth = Math.max(0.0f, (float) this.panel.width - ROW_INSET * 2.0f);
        float cardRadius = Math.max(0.0f,
                Math.min(EpsilonGuiTheme.CARD_RADIUS, Math.min(cardWidth, contentHeight) / 2.0f));
        if (cardWidth > 0.0f) {
            RenderUtil.drawBlurredRect(poseStack, cardX, contentY, cardWidth, contentHeight,
                    cardRadius, 6.0f, 0.9f, 0);
            drawRounded(poseStack, cardX, contentY, cardWidth, contentHeight, cardRadius,
                    alphaColor(EpsilonGuiTheme.SURFACE, 0.94f));
        }

        int screenWidth = Math.max(0, Minecraft.getInstance().getWindow().getGuiScaledWidth());
        int screenHeight = Math.max(0, Minecraft.getInstance().getWindow().getGuiScaledHeight());
        int clipX = Math.max(0, this.panel.x);
        int clipY = Math.max(0, Math.max(contentY, this.panel.y + rowHeight));
        int clipWidth = Math.max(0, Math.min(screenWidth, this.panel.x + this.panel.width) - clipX);
        int clipHeight = Math.max(0, Math.min(screenHeight, contentY + contentHeight) - clipY);
        if (clipWidth <= 0 || clipHeight <= 0) {
            return;
        }
        RenderUtil.pushScissor(clipX, clipY, clipWidth, clipHeight);
        try {
            this.layoutComponents(0, component ->
                    component.renderWithAlpha(poseStack, mouseX, mouseY, partialTicks, 1.0f));
        } finally {
            RenderUtil.popScissor();
        }
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isHovered(mouseX, mouseY)) {
            if (button == 0) {
                this.module.setEnabled(!this.module.isEnabled());
                EpsilonNotificationManager.moduleToggled(this.module);
                return;
            }
            if (button == 1 && !this.module.getSettings().isEmpty()) {
                setExpanded(!this.expanded);
                return;
            }
        }
        if (this.expanded && this.expandAnim.getValueF() > 0.5f) {
            this.layoutComponents(0, component -> {
                if (component.isHovered(mouseX, mouseY)) {
                    component.mouseClicked(mouseX, mouseY, button);
                }
            });
        }
    }

    /** 展开/收起时同步驱动动画与面板重排。 */
    public void setExpanded(boolean expanded) {
        if (this.expanded == expanded) {
            return;
        }
        this.expanded = expanded;
        restartAnimation(this.expandAnim, expanded ? 1.0 : 0.0, EXPAND_DURATION, Easings.easeInOut(3));
        this.panel.recalcLayout();
    }

    public void mouseReleased(double mouseX, double mouseY, int button) {
        if (this.expanded) {
            for (SettingComponent component : this.settingComponents) {
                component.mouseReleased(mouseX, mouseY, button);
            }
        }
    }

    public void mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        this.panel.applyScroll(mouseX, mouseY, scrollDelta);
    }

    public void reset() {
        resetTransientState();
        this.panel.resetPanelState();
    }

    public void resetTransientState() {
        this.expanded = false;
        resetTimer(this.expandAnim);
        resetTimer(this.toggleAnim);
        resetTimer(this.hoverAnim);
        for (SettingComponent component : this.settingComponents) {
            if (component instanceof NumberComponent number) {
                number.resetState();
            } else if (component instanceof ModeComponent mode) {
                mode.resetState();
            } else if (component instanceof MultiSelectComponent multi) {
                multi.resetState();
            }
        }
    }

    private static void resetTimer(SmoothAnimationTimer timer) {
        timer.setFromValue(0.0);
        timer.setToValue(0.0);
        timer.setCurrentValue(0.0);
        timer.setStartTime(0L);
        timer.setDuration(0.0);
    }

    public boolean isHovered(double mouseX, double mouseY) {
        return mouseX >= (double) this.panel.x
                && mouseX <= (double) (this.panel.x + Math.max(0, this.panel.width))
                && mouseY >= (double) (this.panel.y + this.yOffset)
                && mouseY <= (double) (this.panel.y + this.yOffset + Math.max(0, this.panel.rowHeight));
    }

    public boolean isAnimating() {
        return !this.expandAnim.isDone();
    }
}
