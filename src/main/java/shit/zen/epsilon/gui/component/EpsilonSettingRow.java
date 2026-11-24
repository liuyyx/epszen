package shit.zen.epsilon.gui.component;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.settings.Setting;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 设置行的 1.20.1 实现（对应 26.2 源 {@code gui/panel/component/SettingRow} 的视觉职责）。
 *
 * <p>本类绘制 28px 高的圆角行卡片、hover 状态插值、左侧标签和统一的右侧控件区几何。
 * 开关、滑块、输入框等具体控件由调用方在 {@link #controlBounds} 或 {@link #switchBounds}
 * 返回的区域内绘制。配色全部取自 {@link EpsilonGuiTheme}，所有宽高与圆角均钳制为非负。</p>
 */
public class EpsilonSettingRow<T extends Setting<?>> {

    private static int surfaceContainer() {
        return EpsilonGuiTheme.SURFACE_CONTAINER.getRGB();
    }

    private static int surfaceContainerHigh() {
        return EpsilonGuiTheme.SURFACE_CONTAINER_HIGH.getRGB();
    }

    private static int textPrimary() {
        return EpsilonGuiTheme.TEXT_PRIMARY.getRGB();
    }

    private static int textMuted() {
        return EpsilonGuiTheme.TEXT_MUTED.getRGB();
    }

    private static int controlSurface() {
        return EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST.getRGB();
    }

    public static final float ROW_HEIGHT = 28.0f;
    public static final float CARD_RADIUS = EpsilonGuiTheme.CARD_RADIUS;
    public static final float ROW_CONTENT_INSET = EpsilonGuiTheme.ROW_CONTENT_INSET;
    public static final float ROW_TRAILING_INSET = EpsilonGuiTheme.ROW_TRAILING_INSET;
    public static final float ROW_LABEL_INSET = EpsilonGuiTheme.ROW_CONTENT_INSET + 4.0f;
    public static final float ROW_GAP = EpsilonGuiTheme.ROW_GAP;
    public static final float CONTROL_HEIGHT = EpsilonGuiTheme.CONTROL_HEIGHT;
    public static final float CONTROL_RADIUS = EpsilonGuiTheme.CONTROL_RADIUS;
    public static final float SWITCH_WIDTH = EpsilonGuiTheme.SWITCH_WIDTH;
    public static final float SWITCH_HEIGHT = EpsilonGuiTheme.SWITCH_HEIGHT;

    private final T setting;
    private final String label;
    private boolean hovered;
    private float hoverProgress;
    private boolean muted;

    public EpsilonSettingRow(T setting) {
        this(setting, setting != null ? setting.getName() : "");
    }

    public EpsilonSettingRow(T setting, String label) {
        this.setting = setting;
        this.label = label == null ? "" : label;
    }

    public T getSetting() {
        return setting;
    }

    public String getLabel() {
        return label;
    }

    /** 平台不支持等场景下标签显示为弱化色。 */
    public boolean isMuted() {
        return muted;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    public float getHoverProgress() {
        return hoverProgress;
    }

    public boolean hasActiveAnimation() {
        return Math.abs((hovered ? 1.0f : 0.0f) - hoverProgress) > 0.001f;
    }

    public int getHeight(float scale) {
        return Math.round(ROW_HEIGHT * Math.max(0.0f, scale));
    }

    /** 更新 hover 动画；render 内部会调用，单独调用可用于输入阶段提前求值。 */
    public void update(int x, int y, int width, int mouseX, int mouseY, float scale) {
        int rowHeight = getHeight(scale);
        this.hovered = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + rowHeight;
        float target = this.hovered ? 1.0f : 0.0f;
        this.hoverProgress = Math.abs(target - this.hoverProgress) <= 0.001f
                ? target
                : LerpUtil.smoothLerp(this.hoverProgress, target, 0.3f);
    }

    /** 绘制整行（底色 + 标签），返回行高，便于调用方累加滚动内容高度。 */
    public int render(GuiGraphics guiGraphics, int x, int y, int width, int mouseX, int mouseY,
                      float alpha, float scale) {
        int rowHeight = getHeight(scale);
        if (rowHeight <= 0 || width <= 0) {
            return rowHeight;
        }
        update(x, y, width, mouseX, mouseY, scale);

        int surface = ColorLerp.interpolate(surfaceContainer(), surfaceContainerHigh(), hoverProgress);
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, width, rowHeight,
                Math.max(0.0f, CARD_RADIUS * Math.max(0.0f, scale)), applyAlpha(surface, alpha));

        FontRenderer font = resolveFont(scale);
        float fontHeight = Math.max(1.0f, font.getMetrics().height());
        float labelY = y + (rowHeight - fontHeight) / 2.0f;
        GlHelper.drawText(label, labelX(x, scale), labelY, font,
                applyAlpha(muted ? textMuted() : textPrimary(), alpha));
        return rowHeight;
    }

    /** 标签起始 X（左侧内容间距）。 */
    public float labelX(int x, float scale) {
        return x + ROW_LABEL_INSET * Math.max(0.0f, scale);
    }

    /** 行尾控件区，垂直居中、右对齐；供开关/输入框/下拉等控件共用。 */
    public Bounds controlBounds(int x, int y, int width, float controlWidth, float controlHeight, float scale) {
        float s = Math.max(0.0f, scale);
        int controlW = Math.max(1, Math.round(Math.max(0.0f, controlWidth) * s));
        int controlH = Math.max(1, Math.round(Math.max(0.0f, controlHeight) * s));
        int right = x + width - Math.round(ROW_TRAILING_INSET * s);
        return new Bounds(right - controlW, y + (getHeight(scale) - controlH) / 2, controlW, controlH);
    }

    /** 标准开关控件区域（对应源 PanelElements.switchBounds）。 */
    public Bounds switchBounds(int x, int y, int width, float scale) {
        return controlBounds(x, y, width, SWITCH_WIDTH, SWITCH_HEIGHT, scale);
    }

    /** 可选：以 MD3 高分区色绘制控件槽底色（输入框、下拉框等使用）。 */
    public void drawControlSurface(GuiGraphics guiGraphics, Bounds bounds, float alpha, float scale) {
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            return;
        }
        RenderUtil.drawRoundedRect(guiGraphics.pose(), bounds.x(), bounds.y(), bounds.width(), bounds.height(),
                Math.max(0.0f, CONTROL_RADIUS * Math.max(0.0f, scale)), applyAlpha(controlSurface(), alpha));
    }

    private static FontRenderer resolveFont(float scale) {
        return FontPresets.epsilonDefault(Math.max(1.0f, 14.0f * Math.max(0.0f, scale)));
    }

    private static int applyAlpha(int color, float alpha) {
        int clamped = Math.round(Math.max(0.0f, Math.min(1.0f, alpha)) * 255.0f);
        int original = (color >>> 24) & 0xFF;
        return (Math.min(255, Math.round(original * clamped / 255.0f)) << 24) | (color & 0xFFFFFF);
    }

    /** 行内矩形，坐标为绝对屏幕坐标。 */
    public record Bounds(int x, int y, int width, int height) {
        public boolean contains(int mouseX, int mouseY) {
            return width > 0 && height > 0
                    && mouseX >= x && mouseX < x + width
                    && mouseY >= y && mouseY < y + height;
        }
    }

    /** 打包 ARGB 颜色插值，避免为每帧动画分配 Color。 */
    private static final class ColorLerp {
        private ColorLerp() {
        }

        private static int interpolate(int from, int to, float progress) {
            float t = Math.max(0.0f, Math.min(1.0f, progress));
            int a = lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, t);
            int r = lerp((from >>> 16) & 0xFF, (to >>> 16) & 0xFF, t);
            int g = lerp((from >>> 8) & 0xFF, (to >>> 8) & 0xFF, t);
            int b = lerp(from & 0xFF, to & 0xFF, t);
            return a << 24 | r << 16 | g << 8 | b;
        }

        private static int lerp(int from, int to, float t) {
            return (int) Math.round(from + (to - from) * t);
        }
    }
}
