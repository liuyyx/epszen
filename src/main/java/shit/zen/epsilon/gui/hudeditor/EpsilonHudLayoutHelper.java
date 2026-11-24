package shit.zen.epsilon.gui.hudeditor;

/**
 * HUD 布局锚点推导工具（纯逻辑，不依赖渲染 API）。
 *
 * <p>从元素的渲染位置与尺寸，按屏幕三分区规则推导水平/垂直锚点，
 * 并提供锚点偏移、渲染坐标与锚点坐标之间的相互转换。
 * 尺寸与屏幕边界统一钳制为非负，非法浮点值按 0 处理。</p>
 */
public final class EpsilonHudLayoutHelper {

    /** 水平锚点。 */
    public enum HorizontalAnchor {
        Left,
        Center,
        Right
    }

    /** 垂直锚点。 */
    public enum VerticalAnchor {
        Top,
        Center,
        Bottom
    }

    private EpsilonHudLayoutHelper() {
    }

    public static float getHorizontalAnchorOffset(HorizontalAnchor anchor, float width) {
        float w = nonNegative(width);
        return switch (anchor) {
            case Left -> 0.0f;
            case Center -> w / 2.0f;
            case Right -> w;
        };
    }

    public static float getVerticalAnchorOffset(VerticalAnchor anchor, float height) {
        float h = nonNegative(height);
        return switch (anchor) {
            case Top -> 0.0f;
            case Center -> h / 2.0f;
            case Bottom -> h;
        };
    }

    public static float getRenderX(HorizontalAnchor anchor, float anchorX, float width, int screenWidth) {
        float w = nonNegative(width);
        float screen = Math.max(0, screenWidth);
        return switch (anchor) {
            case Left -> anchorX;
            case Center -> screen / 2.0f - w / 2.0f + anchorX;
            case Right -> screen - w + anchorX;
        };
    }

    public static float getRenderY(VerticalAnchor anchor, float anchorY, float height, int screenHeight) {
        float h = nonNegative(height);
        float screen = Math.max(0, screenHeight);
        return switch (anchor) {
            case Top -> anchorY;
            case Center -> screen / 2.0f - h / 2.0f + anchorY;
            case Bottom -> screen - h + anchorY;
        };
    }

    public static float toAnchorX(HorizontalAnchor anchor, float renderX, float width, int screenWidth) {
        float w = nonNegative(width);
        float screen = Math.max(0, screenWidth);
        return switch (anchor) {
            case Left -> renderX;
            case Center -> renderX + w / 2.0f - screen / 2.0f;
            case Right -> renderX + w - screen;
        };
    }

    public static float toAnchorY(VerticalAnchor anchor, float renderY, float height, int screenHeight) {
        float h = nonNegative(height);
        float screen = Math.max(0, screenHeight);
        return switch (anchor) {
            case Top -> renderY;
            case Center -> renderY + h / 2.0f - screen / 2.0f;
            case Bottom -> renderY + h - screen;
        };
    }

    /**
     * 按屏幕水平三分区推导锚点：左侧 1/3 归 Left，右侧 1/3 归 Right，
     * 其余（或同时贴两边）归 Center。
     */
    public static HorizontalAnchor resolveHorizontalAnchor(float renderX, float width, int screenWidth) {
        float w = nonNegative(width);
        float splitLeft = Math.max(0, screenWidth) / 3.0f;
        float splitRight = splitLeft * 2.0f;

        boolean left = renderX <= splitLeft;
        boolean right = renderX + w >= splitRight;

        if ((left && right) || (!left && !right)) {
            return HorizontalAnchor.Center;
        }

        return left ? HorizontalAnchor.Left : HorizontalAnchor.Right;
    }

    /**
     * 按屏幕垂直三分区推导锚点：顶部 1/3 归 Top，底部 1/3 归 Bottom，
     * 其余（或同时贴两边）归 Center。
     */
    public static VerticalAnchor resolveVerticalAnchor(float renderY, float height, int screenHeight) {
        float h = nonNegative(height);
        float splitTop = Math.max(0, screenHeight) / 3.0f;
        float splitBottom = splitTop * 2.0f;

        boolean top = renderY <= splitTop;
        boolean bottom = renderY + h >= splitBottom;

        if ((top && bottom) || (!top && !bottom)) {
            return VerticalAnchor.Center;
        }

        return top ? VerticalAnchor.Top : VerticalAnchor.Bottom;
    }

    public static float getAnchorPointX(HorizontalAnchor anchor, float renderX, float width) {
        return renderX + getHorizontalAnchorOffset(anchor, width);
    }

    public static float getAnchorPointY(VerticalAnchor anchor, float renderY, float height) {
        return renderY + getVerticalAnchorOffset(anchor, height);
    }

    private static float nonNegative(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
    }
}
