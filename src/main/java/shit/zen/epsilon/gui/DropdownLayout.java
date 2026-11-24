package shit.zen.epsilon.gui;

/**
 * 下拉式（Dropdown）多列面板布局计算工具（纯逻辑，不依赖渲染 API，也不引用 26.2 专有类）。
 *
 * <p>对齐 Epsilon 26.2 的 {@code DropdownScreen.buildPanels()} /
 * {@code DropdownTheme}：主面板从屏幕左边缘的 {@code PANEL_MARGIN_X} 起排，
 * 后续列以 {@code panelWidth + PANEL_GAP} 为步进向右摆放，最后一列右边缘
 * 必须仍落在屏幕内（右侧同样保留边距）。{@code clampToScreen} 复刻拖拽面板
 * 时用 {@code Mth.clamp} 把面板左上角限制在屏内的做法，另额外容忍非有限坐标。
 * 仅使用 int / float 运算。</p>
 */
public final class DropdownLayout {

    private DropdownLayout() {
    }

    /** 列布局结果：可容纳列数与每列左上角的 x 坐标（按从左到右顺序）。 */
    public record Columns(int count, int[] xs) {
        /** 第 index 列的 x 坐标。 */
        public int x(int index) {
            return xs[index];
        }
    }

    /** 面板在屏幕坐标系中的轻量矩形。 */
    public record Rect(float x, float y, float width, float height) {
    }

    /**
     * 计算给定屏幕宽度内可容纳多少列面板，并返回每列的 x 坐标。
     *
     * <p>第 i 列 x = margin + i * (panelWidth + gap)，从左到右排布，
     * 最后一列右边缘不得超过 screenWidth - margin。n 列总宽为
     * n * panelWidth + (n - 1) * gap = n * (panelWidth + gap) - gap，
     * 因此列数为 {@code floor((screenWidth - 2 * margin + gap) / (panelWidth + gap))}。
     * 计算全程用 long 中间值，避免大屏宽或极端参数下溢出。</p>
     *
     * @param screenWidth 屏幕宽度
     * @param panelWidth  单列面板宽度（小于等于 0 时返回空结果）
     * @param gap         相邻两列水平间隙（负值按 0 处理）
     * @param margin      屏幕左右两侧保留边距（负值按 0 处理，超过屏宽时无有效列）
     * @return 列数与每列 x 坐标；无有效列时 count 为 0、xs 为空数组
     */
    public static Columns computeColumns(int screenWidth, int panelWidth, int gap, int margin) {
        if (panelWidth <= 0 || screenWidth <= 0) {
            return new Columns(0, new int[0]);
        }
        int safeGap = Math.max(0, gap);
        int safeMargin = Math.max(0, Math.min(margin, screenWidth));
        long pitch = (long) panelWidth + safeGap;
        long usable = (long) screenWidth - 2L * safeMargin;
        long count = usable > 0L ? (usable + safeGap) / pitch : 0L;
        if (count < 0L) {
            count = 0L;
        }
        int columns = (int) Math.min(count, screenWidth);
        int[] xs = new int[columns];
        for (int i = 0; i < columns; i++) {
            xs[i] = (int) Math.min(safeMargin + (long) i * pitch, screenWidth);
        }
        return new Columns(columns, xs);
    }

    /** 把面板矩形钳制在屏幕范围内（不留额外边距）。 */
    public static Rect clampToScreen(int screenWidth, int screenHeight, Rect rect) {
        return clampToScreen(screenWidth, screenHeight, rect.x(), rect.y(), rect.width(), rect.height(), 0);
    }

    /** 把面板矩形钳制在屏幕范围内，四周额外保留 margin 边距。 */
    public static Rect clampToScreen(int screenWidth, int screenHeight, Rect rect, int margin) {
        return clampToScreen(screenWidth, screenHeight, rect.x(), rect.y(), rect.width(), rect.height(), margin);
    }

    /** 把面板矩形钳制在屏幕范围内（不留额外边距）。 */
    public static Rect clampToScreen(int screenWidth, int screenHeight,
                                     float x, float y, float width, float height) {
        return clampToScreen(screenWidth, screenHeight, x, y, width, height, 0);
    }

    /**
     * 把面板矩形钳制在屏幕范围内，四周额外保留 margin 边距。
     * 面板比可用区域大时贴到边距内侧，不会被推出屏幕；非有限的坐标 / 尺寸
     * 按 0 / 0 处理，避免把 NaN 或 Infinity 传给渲染层。
     */
    public static Rect clampToScreen(int screenWidth, int screenHeight,
                                     float x, float y, float width, float height, int margin) {
        int m = Math.max(0, Math.min(margin, Math.min(screenWidth, screenHeight) / 2));
        float safeX = Float.isFinite(x) ? x : 0.0f;
        float safeY = Float.isFinite(y) ? y : 0.0f;
        float safeWidth = Float.isFinite(width) ? Math.max(0.0f, width) : 0.0f;
        float safeHeight = Float.isFinite(height) ? Math.max(0.0f, height) : 0.0f;
        float minX = m;
        float minY = m;
        float maxX = Math.max(minX, screenWidth - safeWidth - m);
        float maxY = Math.max(minY, screenHeight - safeHeight - m);
        return new Rect(clamp(safeX, minX, maxX), clamp(safeY, minY, maxY), safeWidth, safeHeight);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }
}
