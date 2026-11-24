package shit.zen.epsilon.gui;

/**
 * Pure scrollbar geometry and interaction helper for the ported Epsilon GUI.
 *
 * <p>是对 Epsilon 26.2 {@code UiScrollBar} / {@code ScrollBarUtils} /
 * {@code ScrollBarDragState} 的 1.20.1 纯逻辑重写：轨道与滑块几何、最小
 * 10 px 滑块、按下时的抓取偏移、点击 / 拖拽位置到 scroll target 的换算，
 * 以及滚动惯性使用的 0.86 衰减。只使用基本类型与局部值对象，不引用
 * Minecraft、26.2 或渲染类。</p>
 */
public final class GuiScrollBarUtils {

    /** Visual thumb width ({@code UiScrollBar.WIDTH}). */
    public static final float WIDTH = 3.5f;
    /** Distance of the thumb from the viewport's right edge. */
    public static final float RIGHT_INSET = 2.5f;
    /** Smallest allowed thumb height in pixels. */
    public static final float MIN_THUMB_HEIGHT = 10.0f;
    /** Width of the interactive track area. */
    public static final float HIT_WIDTH = 10.0f;
    /** Thumb width while hovered. */
    public static final float HOVER_WIDTH = 2.5f;
    /** Total horizontal space reserved for the scrollbar. */
    public static final float TOTAL_WIDTH = HIT_WIDTH;
    /** Per-frame velocity damping applied to inertial scrolling. */
    public static final float SCROLL_DECAY = 0.86f;
    /** Inertia only advances while |velocity| is above this source gate. */
    public static final float SCROLL_START_VELOCITY = 0.01f;
    /** Below this velocity inertial scrolling stops (source MIN_SCROLL_VELOCITY). */
    public static final float DEFAULT_STOP_VELOCITY = 0.30f;

    private GuiScrollBarUtils() {
    }

    /** Simple rectangle value object used to describe the scroll viewport. */
    public record Rect(float x, float y, float width, float height) {
        public Rect {
            width = Math.max(0.0f, width);
            height = Math.max(0.0f, height);
        }

        public float right() {
            return x + width;
        }

        public float bottom() {
            return y + height;
        }
    }

    /**
     * Geometry of the thumb and its hit-test track area. Mirrors
     * {@code UiScrollBar.Geometry}: both thumb and track hit tests use the
     * full {@code HIT_WIDTH} strip; only their vertical ranges differ.
     */
    public record Geometry(float thumbX, float thumbY, float thumbWidth, float thumbHeight,
                           float trackX, float trackY, float trackWidth, float trackHeight) {

        /** {@code true} when the pointer is on the thumb's full-width grab strip. */
        public boolean thumbContains(double px, double py) {
            return px >= trackX && px <= trackX + trackWidth
                    && py >= thumbY && py <= thumbY + thumbHeight;
        }

        /** {@code true} when the pointer is anywhere on the interactive track. */
        public boolean trackContains(double px, double py) {
            return px >= trackX && px <= trackX + trackWidth
                    && py >= trackY && py <= trackY + trackHeight;
        }

        /** Distance the thumb can travel inside the track. */
        public float thumbTravel() {
            return Math.max(0.0f, trackHeight - thumbHeight);
        }
    }

    /** {@code ScrollBarDragState}: content height implied by viewport + max scroll. */
    public static float contentHeight(float viewportHeight, float maxScroll) {
        return Math.max(0.0f, viewportHeight) + Math.max(0.0f, maxScroll);
    }

    public static float clamp(float value, float min, float max) {
        if (max < min) {
            return min;
        }
        return value < min ? min : (value > max ? max : value);
    }

    public static float clamp01(float value) {
        return clamp(value, 0.0f, 1.0f);
    }

    /** Current scroll position as a 0..1 ratio, or 0 when unscrollable. */
    public static float scrollRatio(float scroll, float maxScroll) {
        return maxScroll > 0.0f ? clamp01(scroll / maxScroll) : 0.0f;
    }

    /** Thumb height for the given viewport/content heights, min 10 px. */
    public static float thumbHeight(float viewportHeight, float contentHeight) {
        return thumbHeight(viewportHeight, contentHeight, MIN_THUMB_HEIGHT);
    }

    /**
     * Thumb height with an explicit minimum (e.g. {@code 10.0f * scale}
     * for scaled GUIs). Never larger than the viewport; when the requested
     * minimum exceeds the track it is clamped down to the track height, as the
     * source's {@code Mth.clamp(raw, 10, trackHeight)} relies on a valid range.
     */
    public static float thumbHeight(float viewportHeight, float contentHeight, float minThumbHeight) {
        if (viewportHeight <= 0.0f || contentHeight <= viewportHeight) {
            return Math.max(0.0f, viewportHeight);
        }
        float raw = viewportHeight / contentHeight * viewportHeight;
        float lower = Math.max(0.0f, Math.min(minThumbHeight, viewportHeight));
        return clamp(raw, lower, viewportHeight);
    }

    /**
     * Compute the thumb/track geometry for hit testing. Returns null when
     * there is no scrollbar (nothing to scroll or a degenerate viewport).
     */
    public static Geometry computeGeometry(Rect viewport, float scroll, float maxScroll, float contentHeight) {
        return computeGeometry(viewport.x(), viewport.y(), viewport.width(), viewport.height(),
                scroll, maxScroll, contentHeight);
    }

    public static Geometry computeGeometry(int viewportX, int viewportY, int viewportWidth, int viewportHeight,
                                           float scroll, float maxScroll, float contentHeight) {
        return computeGeometry((float) viewportX, (float) viewportY, (float) viewportWidth, (float) viewportHeight,
                scroll, maxScroll, contentHeight);
    }

    public static Geometry computeGeometry(float viewportX, float viewportY, float viewportWidth, float viewportHeight,
                                           float scroll, float maxScroll, float contentHeight) {
        if (maxScroll <= 0.0f || contentHeight <= viewportHeight || viewportHeight <= 0.5f) {
            return null;
        }
        float trackHeight = viewportHeight;
        float thumbHeight = thumbHeight(viewportHeight, contentHeight, MIN_THUMB_HEIGHT);
        float thumbY = viewportY + (trackHeight - thumbHeight) * scrollRatio(scroll, maxScroll);
        float right = viewportX + viewportWidth;
        return new Geometry(right - RIGHT_INSET, thumbY, WIDTH, thumbHeight,
                right - HIT_WIDTH, viewportY, HIT_WIDTH, trackHeight);
    }

    /**
     * Grab offset on mouse press: the exact grip point when the thumb was
     * hit, otherwise half the thumb height so clicking the track centres the
     * thumb under the cursor for the following drag.
     */
    public static float grabOffset(double mouseY, float thumbY, float thumbHeight) {
        return mouseY >= thumbY && mouseY <= thumbY + thumbHeight
                ? (float) mouseY - thumbY
                : thumbHeight / 2.0f;
    }

    /** Convert a thumb-top Y coordinate back to a clamped absolute scroll value. */
    public static float scrollFromThumbTopY(float thumbTopY, float trackY, float thumbTravel, float maxScroll) {
        if (thumbTravel <= 0.0f || maxScroll <= 0.0f) {
            return 0.0f;
        }
        return clamp01((thumbTopY - trackY) / thumbTravel) * Math.max(0.0f, maxScroll);
    }

    /** Convert a dragged mouse position into the new scroll target. */
    public static float scrollTargetFromMouseY(float mouseY, float grabOffset, float trackY,
                                               float thumbTravel, float maxScroll) {
        return scrollFromThumbTopY(mouseY - grabOffset, trackY, thumbTravel, maxScroll);
    }

    public static float scrollTargetFromMouseY(double mouseY, float grabOffset, Geometry geometry, float maxScroll) {
        if (geometry == null) {
            return 0.0f;
        }
        return scrollTargetFromMouseY((float) mouseY, grabOffset, geometry.trackY(),
                geometry.thumbTravel(), maxScroll);
    }

    /**
     * Click-to-jump: convert the clicked track position directly into a
     * scroll target (ratio of the thumb travel, clamped to 0..maxScroll).
     */
    public static float scrollTargetFromClick(float clickY, float trackY, float thumbTravel, float maxScroll) {
        return scrollFromThumbTopY(clickY, trackY, thumbTravel, maxScroll);
    }

    public static float scrollTargetFromClick(double clickY, Geometry geometry, float maxScroll) {
        if (geometry == null) {
            return 0.0f;
        }
        return scrollTargetFromClick((float) clickY, geometry.trackY(), geometry.thumbTravel(), maxScroll);
    }

    /** Accumulate a wheel delta into the inertial velocity. */
    public static float wheelVelocity(float velocity, double scrollY, float step) {
        return velocity - (float) scrollY * step;
    }

    /** Apply the 0.86 damping, zeroing velocities below the source stop threshold. */
    public static float decayVelocity(float velocity) {
        return decayVelocity(velocity, DEFAULT_STOP_VELOCITY);
    }

    public static float decayVelocity(float velocity, float stopThreshold) {
        float next = velocity * SCROLL_DECAY;
        return Math.abs(next) < Math.max(0.0f, stopThreshold) ? 0.0f : next;
    }

    /**
     * Advance a scroll target by {@code velocity * partialTick}, clamped to
     * {@code [0, maxScroll]}. Mirrors the source's {@code updateSmoothScroll}:
     * a zero frame delta or a sub-threshold velocity leaves the target alone,
     * and an unscrollable viewport resets it to 0.
     */
    public static float advanceScroll(float scrollTarget, float velocity, float partialTick, float maxScroll) {
        if (maxScroll <= 0.0f) {
            return 0.0f;
        }
        if (Math.abs(velocity) <= SCROLL_START_VELOCITY || partialTick <= 0.0f) {
            return clamp(scrollTarget, 0.0f, maxScroll);
        }
        return clamp(scrollTarget + velocity * partialTick, 0.0f, maxScroll);
    }

    /**
     * Advance both scroll target and velocity in one call. {@code out[0]}
     * receives the new target, {@code out[1]} the new velocity. As in the
     * source's {@code updateSmoothScroll}, a clamp boundary consumes the
     * velocity, a frame that did not advance leaves it untouched, and an
     * advancing frame applies the decay before checking the stop threshold.
     */
    public static void advanceScroll(float scrollTarget, float velocity, float partialTick, float maxScroll,
                                     float stopThreshold, float[] out) {
        if (maxScroll <= 0.0f) {
            out[0] = 0.0f;
            out[1] = 0.0f;
            return;
        }
        if (Math.abs(velocity) <= SCROLL_START_VELOCITY || partialTick <= 0.0f) {
            out[0] = clamp(scrollTarget, 0.0f, maxScroll);
            out[1] = velocity;
            return;
        }
        float nextTarget = clamp(scrollTarget + velocity * partialTick, 0.0f, maxScroll);
        out[0] = nextTarget;
        out[1] = Float.compare(nextTarget, scrollTarget) == 0
                ? 0.0f
                : decayVelocity(velocity, stopThreshold);
    }
}
