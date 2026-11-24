package shit.zen.epsilon.gui;

/**
 * GUI 鼠标 / 键盘事件的纯逻辑路由工具。
 *
 * <p>是 Epsilon 26.2 {@code PanelInputRouter} 与 {@code DropdownScreen} 输入
 * 循环的 1.20.1 重写：数组按优先级从最上层（索引 0）到最下层排列，
 * {@link #routeTopMost} 复刻"最上层优先命中、命中即停止传播"，
 * {@link #hitTest} 把面板自身边界与 scissor 裁剪区同时纳入判定
 * （源 {@code UiRect.contains} / {@code isPanelHovered} 使用闭区间），
 * {@link #routeWithPopup} 复刻 popup 激活时的独占事件语义。</p>
 *
 * <p>所有方法只操作 int / float / boolean 与基本类型数组，不引用 Minecraft、
 * 26.2 或具体面板类型。调用方负责把命中索引或 handled 值转成实际事件消费。</p>
 */
public final class GuiInputRouter {

    private GuiInputRouter() {
    }

    // ------------------------------------------------------------------
    // Scissor clamping primitives
    // ------------------------------------------------------------------

    /**
     * Clamp {@code value} into the inclusive range {@code [min, max]}.
     * A degenerate range ({@code max < min}) collapses to {@code min}, so an
     * empty scissor can never hand out coordinates outside its origin.
     */
    public static int clampInt(int value, int min, int max) {
        if (max < min) {
            return min;
        }
        return value < min ? min : (value > max ? max : value);
    }

    /**
     * Clamp {@code value} into the inclusive range {@code [min, max]}.
     * A degenerate range ({@code max < min}) collapses to {@code min}.
     */
    public static float clampFloat(float value, float min, float max) {
        if (max < min) {
            return min;
        }
        return value < min ? min : (value > max ? max : value);
    }

    /**
     * Clamp a point into a scissor rectangle, writing the result into
     * {@code out[0]} (x) and {@code out[1]} (y).
     *
     * <p>{@code out} must have length >= 2.
     */
    public static void clampPointToScissor(int x, int y,
                                           int sx, int sy, int sw, int sh,
                                           int[] out) {
        if (out == null || out.length < 2) {
            return;
        }
        out[0] = clampInt(x, sx, sx + sw);
        out[1] = clampInt(y, sy, sy + sh);
    }

    /**
     * Clamp a point into a scissor rectangle, writing the result into
     * {@code out[0]} (x) and {@code out[1]} (y).
     *
     * <p>{@code out} must have length >= 2.
     */
    public static void clampPointToScissor(float x, float y,
                                           float sx, float sy, float sw, float sh,
                                           float[] out) {
        if (out == null || out.length < 2) {
            return;
        }
        out[0] = clampFloat(x, sx, sx + sw);
        out[1] = clampFloat(y, sy, sy + sh);
    }

    // ------------------------------------------------------------------
    // Rect / scissor containment
    // ------------------------------------------------------------------

    /**
     * {@code true} when the point lies inside the closed rectangle
     * {@code [rx, rx + rw] x [ry, ry + rh]}, matching the source's
     * {@code UiRect.contains(double, double)} and panel hover checks.
     */
    public static boolean isInside(int x, int y, int rx, int ry, int rw, int rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    /**
     * {@code true} when the point lies inside the closed rectangle
     * {@code [rx, rx + rw] x [ry, ry + rh]}.
     */
    public static boolean isInside(float x, float y, float rx, float ry, float rw, float rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }

    /** Test a point against a scissor rectangle (same closed semantics as {@link #isInside}). */
    public static boolean isInsideScissor(int x, int y, int sx, int sy, int sw, int sh) {
        return isInside(x, y, sx, sy, sw, sh);
    }

    /** Float counterpart of {@link #isInsideScissor(int, int, int, int, int, int)}. */
    public static boolean isInsideScissor(float x, float y, float sx, float sy, float sw, float sh) {
        return isInside(x, y, sx, sy, sw, sh);
    }

    /**
     * A panel is hit only when the pointer is within its own bounds AND within
     * its scissor clip. This is the scissor boundary clamp: hits cannot escape
     * the clipped / visible region.
     */
    public static boolean hitTest(int mx, int my,
                                  int px, int py, int pw, int ph,
                                  int sx, int sy, int sw, int sh) {
        return isInside(mx, my, px, py, pw, ph)
                && isInside(mx, my, sx, sy, sw, sh);
    }

    /**
     * A panel is hit only when the pointer is within its own bounds AND within
     * its scissor clip. This is the scissor boundary clamp: hits cannot escape
     * the clipped / visible region.
     */
    public static boolean hitTest(float mx, float my,
                                  float px, float py, float pw, float ph,
                                  float sx, float sy, float sw, float sh) {
        return isInside(mx, my, px, py, pw, ph)
                && isInside(mx, my, sx, sy, sw, sh);
    }

    /**
     * Variant that first clamps the pointer into the scissor and then tests the
     * panel bounds. Useful for drag coordinates that must stay inside a clipped
     * region. The caller receives the clamped coordinates through {@code out}.
     */
    public static boolean clampedHitTest(int mx, int my,
                                         int px, int py, int pw, int ph,
                                         int sx, int sy, int sw, int sh,
                                         int[] out) {
        clampPointToScissor(mx, my, sx, sy, sw, sh, out);
        return isInside(out[0], out[1], px, py, pw, ph);
    }

    /**
     * Variant that first clamps the pointer into the scissor and then tests the
     * panel bounds. Useful for drag coordinates that must stay inside a clipped
     * region. The caller receives the clamped coordinates through {@code out}.
     */
    public static boolean clampedHitTest(float mx, float my,
                                         float px, float py, float pw, float ph,
                                         float sx, float sy, float sw, float sh,
                                         float[] out) {
        clampPointToScissor(mx, my, sx, sy, sw, sh, out);
        return isInside(out[0], out[1], px, py, pw, ph);
    }

    // ------------------------------------------------------------------
    // Stop-propagation helpers
    // ------------------------------------------------------------------

    /**
     * Return {@code true} on the first {@code true} handler result, in priority
     * order (short-circuit). Once a layer reports that it handled the event,
     * propagation stops and lower layers are ignored.
     */
    public static boolean firstHandled(boolean... handled) {
        for (boolean h : handled) {
            if (h) {
                return true;
            }
        }
        return false;
    }

    /**
     * Model the "active popup gate" used by the source router:
     * <ul>
     *   <li>while a popup is active it exclusively owns the event
     *       ({@code mouseReleased} / {@code mouseDragged} / {@code charTyped}
     *       only consult the popup in this state);</li>
     *   <li>when no popup is active the popup handler still gets the first
     *       chance (it may open a popup, as in {@code mouseClicked} /
     *       {@code keyPressed}), otherwise the background layers combine.
     *       Either way the first handled result stops propagation.</li>
     * </ul>
     */
    public static boolean routeWithPopup(boolean popupActive,
                                         boolean popupHandled,
                                         boolean backgroundHandled) {
        return popupActive ? popupHandled : (popupHandled || backgroundHandled);
    }

    // ------------------------------------------------------------------
    // Top-most-first routing
    // ------------------------------------------------------------------

    /**
     * Route a pointer event across panels ordered top-most first (index 0).
     * Returns the index of the first enabled panel whose scissored hit test
     * passes, or {@code -1} when nothing handled the event. Returning on the
     * first match is the "stop propagation" behaviour.
     *
     * <p>All array arguments must have the same length; {@code n} is taken from
     * {@code enabled.length}.
     */
    public static int routeTopMost(int mx, int my,
                                   boolean[] enabled,
                                   int[] px, int[] py, int[] pw, int[] ph,
                                   int[] sx, int[] sy, int[] sw, int[] sh) {
        int n = minLength(enabled, px, py, pw, ph, sx, sy, sw, sh);
        for (int i = 0; i < n; i++) {
            if (enabled[i] && pw[i] >= 0 && ph[i] >= 0 && sw[i] >= 0 && sh[i] >= 0
                    && hitTest(mx, my,
                    px[i], py[i], pw[i], ph[i],
                    sx[i], sy[i], sw[i], sh[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Route a pointer event across panels ordered top-most first (index 0).
     * Returns the index of the first enabled panel whose scissored hit test
     * passes, or {@code -1} when nothing handled the event. Returning on the
     * first match is the "stop propagation" behaviour.
     *
     * <p>All array arguments must have the same length; {@code n} is taken from
     * {@code enabled.length}.
     */
    public static int routeTopMost(float mx, float my,
                                   boolean[] enabled,
                                   float[] px, float[] py, float[] pw, float[] ph,
                                   float[] sx, float[] sy, float[] sw, float[] sh) {
        int n = minLength(enabled, px, py, pw, ph, sx, sy, sw, sh);
        for (int i = 0; i < n; i++) {
            if (enabled[i] && pw[i] >= 0.0f && ph[i] >= 0.0f
                    && sw[i] >= 0.0f && sh[i] >= 0.0f
                    && hitTest(mx, my,
                    px[i], py[i], pw[i], ph[i],
                    sx[i], sy[i], sw[i], sh[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Convenience overload without explicit scissor rectangles: a panel's own
     * bounds act as its scissor. Returns the top-most enabled hit index, or
     * {@code -1}.
     */
    public static int routeTopMost(int mx, int my,
                                   boolean[] enabled,
                                   int[] px, int[] py, int[] pw, int[] ph) {
        int n = minLength(enabled, px, py, pw, ph);
        for (int i = 0; i < n; i++) {
            if (enabled[i] && pw[i] >= 0 && ph[i] >= 0
                    && isInside(mx, my, px[i], py[i], pw[i], ph[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Convenience overload without explicit scissor rectangles: a panel's own
     * bounds act as its scissor. Returns the top-most enabled hit index, or
     * {@code -1}.
     */
    public static int routeTopMost(float mx, float my,
                                   boolean[] enabled,
                                   float[] px, float[] py, float[] pw, float[] ph) {
        int n = minLength(enabled, px, py, pw, ph);
        for (int i = 0; i < n; i++) {
            if (enabled[i] && pw[i] >= 0.0f && ph[i] >= 0.0f
                    && isInside(mx, my, px[i], py[i], pw[i], ph[i])) {
                return i;
            }
        }
        return -1;
    }

    private static int minLength(boolean[] enabled, int[]... arrays) {
        int n = enabled.length;
        for (int[] array : arrays) {
            n = Math.min(n, array.length);
        }
        return n;
    }

    private static int minLength(boolean[] enabled, float[]... arrays) {
        int n = enabled.length;
        for (float[] array : arrays) {
            n = Math.min(n, array.length);
        }
        return n;
    }
}
