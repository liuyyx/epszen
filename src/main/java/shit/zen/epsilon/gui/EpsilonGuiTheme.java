package shit.zen.epsilon.gui;

import java.awt.Color;
import shit.zen.epsilon.gui.theme.EpsilonThemePalette;
import shit.zen.epsilon.gui.theme.EpsilonThemePalette.ThemeMode;
import shit.zen.epsilon.gui.theme.EpsilonThemePalette.ThemePreset;

/**
 * Epsilon 26.2 GUI 视觉常量的 1.20.1 移植版。
 *
 * <p>所有数值逐项抄录自 Epsilon 26.2 的 MD3Theme（默认暗色调色板）与
 * DropdownTheme。仅依赖本工程的 {@link EpsilonThemePalette} 与 JDK 类型，
 * 不依赖任何 26.2 专属主题 API（Mth 等）。
 *
 * <p>每个颜色同时提供 {@link Color} 与打包 ARGB（{@code 0xAARRGGBB}）两种形式，
 * 均可由 {@link #applyPreset(ThemePreset, ThemeMode)} 全局替换。
 */
public final class EpsilonGuiTheme {

    private EpsilonGuiTheme() {
    }

    // ---------------------------------------------------------------------
    // MD3 调色板（默认暗色）—— Color 形式
    // 逐项对应 MD3Theme 顶部的 static Color 字段
    // ---------------------------------------------------------------------

    public static Color SHADOW = new Color(0, 0, 0, 96);

    public static Color SURFACE = new Color(20, 18, 24, 238);
    public static Color SURFACE_DIM = new Color(15, 13, 19, 232);
    public static Color SURFACE_CONTAINER_LOW = new Color(29, 27, 32, 240);
    public static Color SURFACE_CONTAINER = new Color(33, 31, 38, 244);
    public static Color SURFACE_CONTAINER_HIGH = new Color(43, 41, 48, 248);
    public static Color SURFACE_CONTAINER_HIGHEST = new Color(54, 52, 59, 252);

    public static Color OUTLINE = new Color(147, 143, 153, 180);
    public static Color OUTLINE_SOFT = new Color(147, 143, 153, 96);

    public static Color PRIMARY = new Color(208, 188, 255);
    public static Color ON_PRIMARY = new Color(56, 30, 114);
    public static Color PRIMARY_CONTAINER = new Color(79, 55, 139, 236);
    public static Color ON_PRIMARY_CONTAINER = new Color(234, 221, 255);

    public static Color SECONDARY = new Color(204, 194, 220);
    public static Color ON_SECONDARY = new Color(51, 45, 65);
    public static Color SECONDARY_CONTAINER = new Color(74, 68, 88, 236);
    public static Color ON_SECONDARY_CONTAINER = new Color(232, 222, 248);

    public static Color TERTIARY = new Color(239, 184, 200);
    public static Color ON_TERTIARY = new Color(73, 37, 50);
    public static Color TERTIARY_CONTAINER = new Color(99, 59, 72, 236);
    public static Color ON_TERTIARY_CONTAINER = new Color(255, 216, 228);

    public static Color INVERSE_SURFACE = new Color(230, 224, 233);
    public static Color INVERSE_ON_SURFACE = new Color(49, 48, 51);

    public static Color TEXT_PRIMARY = new Color(230, 224, 233);
    public static Color TEXT_SECONDARY = new Color(202, 196, 208);
    public static Color TEXT_MUTED = new Color(147, 143, 153);

    public static Color SUCCESS = new Color(204, 194, 220);
    public static Color ERROR = new Color(242, 184, 181);

    // ---------------------------------------------------------------------
    // MD3 调色板 —— 打包 ARGB 形式（0xAARRGGBB）
    // ---------------------------------------------------------------------

    public static int SHADOW_ARGB = SHADOW.getRGB();

    public static int SURFACE_ARGB = SURFACE.getRGB();
    public static int SURFACE_DIM_ARGB = SURFACE_DIM.getRGB();
    public static int SURFACE_CONTAINER_LOW_ARGB = SURFACE_CONTAINER_LOW.getRGB();
    public static int SURFACE_CONTAINER_ARGB = SURFACE_CONTAINER.getRGB();
    public static int SURFACE_CONTAINER_HIGH_ARGB = SURFACE_CONTAINER_HIGH.getRGB();
    public static int SURFACE_CONTAINER_HIGHEST_ARGB = SURFACE_CONTAINER_HIGHEST.getRGB();

    public static int OUTLINE_ARGB = OUTLINE.getRGB();
    public static int OUTLINE_SOFT_ARGB = OUTLINE_SOFT.getRGB();

    public static int PRIMARY_ARGB = PRIMARY.getRGB();
    public static int ON_PRIMARY_ARGB = ON_PRIMARY.getRGB();
    public static int PRIMARY_CONTAINER_ARGB = PRIMARY_CONTAINER.getRGB();
    public static int ON_PRIMARY_CONTAINER_ARGB = ON_PRIMARY_CONTAINER.getRGB();

    public static int SECONDARY_ARGB = SECONDARY.getRGB();
    public static int ON_SECONDARY_ARGB = ON_SECONDARY.getRGB();
    public static int SECONDARY_CONTAINER_ARGB = SECONDARY_CONTAINER.getRGB();
    public static int ON_SECONDARY_CONTAINER_ARGB = ON_SECONDARY_CONTAINER.getRGB();

    public static int TERTIARY_ARGB = TERTIARY.getRGB();
    public static int ON_TERTIARY_ARGB = ON_TERTIARY.getRGB();
    public static int TERTIARY_CONTAINER_ARGB = TERTIARY_CONTAINER.getRGB();
    public static int ON_TERTIARY_CONTAINER_ARGB = ON_TERTIARY_CONTAINER.getRGB();

    public static int INVERSE_SURFACE_ARGB = INVERSE_SURFACE.getRGB();
    public static int INVERSE_ON_SURFACE_ARGB = INVERSE_ON_SURFACE.getRGB();

    public static int TEXT_PRIMARY_ARGB = TEXT_PRIMARY.getRGB();
    public static int TEXT_SECONDARY_ARGB = TEXT_SECONDARY.getRGB();
    public static int TEXT_MUTED_ARGB = TEXT_MUTED.getRGB();

    public static int SUCCESS_ARGB = SUCCESS.getRGB();
    public static int ERROR_ARGB = ERROR.getRGB();

    // ---------------------------------------------------------------------
    // MD3Theme：圆角 / 阴影模糊与透明度
    // ---------------------------------------------------------------------

    public static final int PANEL_RADIUS = 17;
    public static final int SECTION_RADIUS = 13;
    public static final int CARD_RADIUS = 9;
    public static final int CHIP_RADIUS = 999;

    public static final int PANEL_SHADOW_BLUR = 24;          // 源值 24.0f
    public static final int PANEL_SHADOW_ALPHA = 96;
    public static final int POPUP_SHADOW_BLUR = 14;          // 源值 14.0f
    public static final int POPUP_SHADOW_ALPHA = 112;

    public static final float FLOATING_LABEL_SHADOW_BLUR = 12.0f;
    public static final int FLOATING_LABEL_SHADOW_ALPHA = 96;

    // ---------------------------------------------------------------------
    // MD3Theme：间距与控件尺寸
    // ---------------------------------------------------------------------

    public static final int OUTER_PADDING = 5;               // 源值 5.0f
    public static final int SECTION_GAP = 3;                 // 源值 3.0f
    public static final int INNER_PADDING = 5;               // 源值 5.0f
    public static final int ROW_GAP = 3;                     // 源值 3.0f
    public static final float PANEL_TITLE_INSET = 6.0f;
    public static final float PANEL_VIEWPORT_INSET = 3.0f;
    public static final float ROW_CONTENT_INSET = 5.0f;
    public static final float ROW_TRAILING_INSET = 5.0f;

    public static final float RAIL_COLLAPSED_WIDTH = 42.0f;
    public static final float RAIL_EXPANDED_WIDTH = 120.0f;

    public static final float CONTROL_HEIGHT = 18.0f;
    public static final float CONTROL_RADIUS = 7.0f;
    public static final float COMPACT_CHIP_HEIGHT = 16.0f;

    public static final int SWITCH_WIDTH = 26;               // 源值 26.0f
    public static final int SWITCH_HEIGHT = 16;              // 源值 16.0f

    // 源 MD3Theme 的四个尺寸常量
    public static final float SWITCH_HANDLE_SIZE_OFF = 8.0f;
    public static final float SWITCH_HANDLE_SIZE_ON = 12.0f;
    public static final float SWITCH_HANDLE_INSET_OFF = 4.0f;
    public static final float SWITCH_HANDLE_INSET_ON = 2.0f;
    public static final float SWITCH_STATE_LAYER_SIZE = 20.0f;

    // 移植代码沿用的旧名称，数值与源常量一致
    public static final int SWITCH_HANDLE_OFF = 8;
    public static final int SWITCH_HANDLE_ON = 12;

    // ---------------------------------------------------------------------
    // DropdownTheme：面板 / 行尺寸
    // 已有名称保持原有 int 类型以兼容调用方，数值与源 float 常量一致
    // ---------------------------------------------------------------------

    public static final int PANEL_WIDTH = 130;               // 源值 130.0f
    public static final int PANEL_GAP = 14;                  // 源值 14.0f
    public static final int MODULE_HEIGHT = 19;              // 源值 19.0f
    public static final int SETTING_HEIGHT = 16;             // 源值 16.0f
    public static final int SETTING_GAP = 3;                 // 源值 3.0f

    public static Color SCRIM = new Color(0, 0, 0, 50);
    public static int SCRIM_ARGB = SCRIM.getRGB();

    // DropdownTheme 与 MD3Theme 同名但取值不同的常量，使用 DROPDOWN_ 前缀区分
    public static final float DROPDOWN_PANEL_RADIUS = 10.0f;
    public static final float DROPDOWN_PANEL_SHADOW_BLUR = 20.0f;
    public static final int DROPDOWN_PANEL_SHADOW_ALPHA = 96;

    // DropdownTheme 其余尺寸常量（保持源名称与取值）
    public static final float PANEL_HEADER_HEIGHT = 28.0f;
    public static final float PANEL_MARGIN_X = 20.0f;
    public static final float PANEL_MARGIN_Y = 20.0f;

    public static final float GROUP_HEADER_HEIGHT = 18.0f;
    public static final float GROUP_INSET = 4.0f;
    public static final float GROUP_NEST_INSET = 4.0f;
    public static final float GROUP_CARD_RADIUS = 8.0f;
    public static final float GROUP_CARD_MIN_WIDTH = 42.0f;
    public static final int GROUP_DEPTH_LIMIT = 3;
    public static final float GROUP_HEADER_TEXT_SCALE = 0.52f;
    public static final float GROUP_COUNT_CHIP_HEIGHT = 11.0f;
    public static final float GROUP_COUNT_CHIP_PADDING = 6.0f;
    public static final float GROUP_COUNT_TEXT_SCALE = 0.42f;

    public static final float MODULE_PADDING_X = 7.0f;
    public static final float MODULE_TEXT_SCALE = 0.7f;

    public static final float SETTING_PADDING_X = 6.0f;
    public static final float SETTING_TEXT_SCALE = 0.65f;
    public static final float SETTING_INDENT = 5.0f;

    public static final float SLIDER_HEIGHT = 3.0f;
    public static final float SLIDER_RADIUS = 1.5f;
    public static final float SLIDER_KNOB_RADIUS = 3.5f;

    public static final float COLOR_PREVIEW_SIZE = 12.0f;

    public static final float KEYBIND_WIDTH = 34.0f;
    public static final float KEYBIND_HEIGHT = 14.0f;
    public static final float KEYBIND_RADIUS = 5.0f;

    public static final float INPUT_HEIGHT = 16.0f;
    public static final float INPUT_RADIUS = 5.0f;

    public static final float BUTTON_HEIGHT = 16.0f;
    public static final float BUTTON_RADIUS = 5.0f;

    public static final float SCROLL_SPEED = 28.0f;
    public static final float PANEL_BOTTOM_PADDING = 8.0f;

    public static final long ANIM_OPEN = 200L;
    public static final long ANIM_TOGGLE = 180L;
    public static final long ANIM_HOVER = 120L;
    public static final long ANIM_EXPAND = 220L;
    public static final long ANIM_GROUP = 180L;

    public static final float HEADER_TEXT_SCALE = 0.82f;
    public static final float HEADER_ICON_SCALE = 0.86f;

    // ---------------------------------------------------------------------
    // Theme application (source MD3Theme.syncFromSettings equivalent)
    // ---------------------------------------------------------------------

    private static ThemePreset activePreset = ThemePreset.DEFAULT;
    private static ThemeMode activeMode = ThemeMode.DARK;

    /**
     * Applies a palette globally. Every colour field above is replaced, so all
     * GUI code that reads these fields during rendering picks up the new theme
     * immediately. Null arguments fall back to DEFAULT / DARK in the palette.
     */
    public static void applyPreset(ThemePreset preset, ThemeMode mode) {
        EpsilonThemePalette palette = EpsilonThemePalette.forPreset(preset, mode);
        activePreset = palette.preset();
        activeMode = palette.mode();

        SHADOW = palette.SHADOW;
        SURFACE = palette.SURFACE;
        SURFACE_DIM = palette.SURFACE_DIM;
        SURFACE_CONTAINER_LOW = palette.SURFACE_CONTAINER_LOW;
        SURFACE_CONTAINER = palette.SURFACE_CONTAINER;
        SURFACE_CONTAINER_HIGH = palette.SURFACE_CONTAINER_HIGH;
        SURFACE_CONTAINER_HIGHEST = palette.SURFACE_CONTAINER_HIGHEST;
        OUTLINE = palette.OUTLINE;
        OUTLINE_SOFT = palette.OUTLINE_SOFT;
        PRIMARY = palette.PRIMARY;
        ON_PRIMARY = palette.ON_PRIMARY;
        PRIMARY_CONTAINER = palette.PRIMARY_CONTAINER;
        ON_PRIMARY_CONTAINER = palette.ON_PRIMARY_CONTAINER;
        SECONDARY = palette.SECONDARY;
        ON_SECONDARY = palette.ON_SECONDARY;
        SECONDARY_CONTAINER = palette.SECONDARY_CONTAINER;
        ON_SECONDARY_CONTAINER = palette.ON_SECONDARY_CONTAINER;
        TERTIARY = palette.TERTIARY;
        ON_TERTIARY = palette.ON_TERTIARY;
        TERTIARY_CONTAINER = palette.TERTIARY_CONTAINER;
        ON_TERTIARY_CONTAINER = palette.ON_TERTIARY_CONTAINER;
        INVERSE_SURFACE = palette.INVERSE_SURFACE;
        INVERSE_ON_SURFACE = palette.INVERSE_ON_SURFACE;
        TEXT_PRIMARY = palette.TEXT_PRIMARY;
        TEXT_SECONDARY = palette.TEXT_SECONDARY;
        TEXT_MUTED = palette.TEXT_MUTED;
        SUCCESS = palette.SUCCESS;
        ERROR = palette.ERROR;
        SCRIM = palette.SCRIM;

        SHADOW_ARGB = palette.SHADOW_ARGB;
        SURFACE_ARGB = palette.SURFACE_ARGB;
        SURFACE_DIM_ARGB = palette.SURFACE_DIM_ARGB;
        SURFACE_CONTAINER_LOW_ARGB = palette.SURFACE_CONTAINER_LOW_ARGB;
        SURFACE_CONTAINER_ARGB = palette.SURFACE_CONTAINER_ARGB;
        SURFACE_CONTAINER_HIGH_ARGB = palette.SURFACE_CONTAINER_HIGH_ARGB;
        SURFACE_CONTAINER_HIGHEST_ARGB = palette.SURFACE_CONTAINER_HIGHEST_ARGB;
        OUTLINE_ARGB = palette.OUTLINE_ARGB;
        OUTLINE_SOFT_ARGB = palette.OUTLINE_SOFT_ARGB;
        PRIMARY_ARGB = palette.PRIMARY_ARGB;
        ON_PRIMARY_ARGB = palette.ON_PRIMARY_ARGB;
        PRIMARY_CONTAINER_ARGB = palette.PRIMARY_CONTAINER_ARGB;
        ON_PRIMARY_CONTAINER_ARGB = palette.ON_PRIMARY_CONTAINER_ARGB;
        SECONDARY_ARGB = palette.SECONDARY_ARGB;
        ON_SECONDARY_ARGB = palette.ON_SECONDARY_ARGB;
        SECONDARY_CONTAINER_ARGB = palette.SECONDARY_CONTAINER_ARGB;
        ON_SECONDARY_CONTAINER_ARGB = palette.ON_SECONDARY_CONTAINER_ARGB;
        TERTIARY_ARGB = palette.TERTIARY_ARGB;
        ON_TERTIARY_ARGB = palette.ON_TERTIARY_ARGB;
        TERTIARY_CONTAINER_ARGB = palette.TERTIARY_CONTAINER_ARGB;
        ON_TERTIARY_CONTAINER_ARGB = palette.ON_TERTIARY_CONTAINER_ARGB;
        INVERSE_SURFACE_ARGB = palette.INVERSE_SURFACE_ARGB;
        INVERSE_ON_SURFACE_ARGB = palette.INVERSE_ON_SURFACE_ARGB;
        TEXT_PRIMARY_ARGB = palette.TEXT_PRIMARY_ARGB;
        TEXT_SECONDARY_ARGB = palette.TEXT_SECONDARY_ARGB;
        TEXT_MUTED_ARGB = palette.TEXT_MUTED_ARGB;
        SUCCESS_ARGB = palette.SUCCESS_ARGB;
        ERROR_ARGB = palette.ERROR_ARGB;
        SCRIM_ARGB = palette.SCRIM_ARGB;
    }

    /** Re-applies the last preset/mode, e.g. after a config reload. */
    public static void refresh() {
        applyPreset(activePreset, activeMode);
    }

    public static ThemePreset activePreset() {
        return activePreset;
    }

    public static ThemeMode activeMode() {
        return activeMode;
    }

    // ---------------------------------------------------------------------
    // 工具
    // ---------------------------------------------------------------------

    /**
     * 返回带有指定 alpha 通道的颜色副本，alpha 被裁剪到 0-255。
     */
    public static Color withAlpha(Color color, int alpha) {
        int clamped = Math.max(0, Math.min(255, alpha));
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), clamped);
    }
}
