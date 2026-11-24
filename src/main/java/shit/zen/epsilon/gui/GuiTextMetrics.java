package shit.zen.epsilon.gui;

import java.util.ArrayList;
import java.util.List;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlyphMetrics;

/**
 * Text measurement helpers used by the ported Epsilon GUI.
 *
 * <p>This is the 1.20.1 replacement for the 26.2 {@code UiTextMetrics}
 * interface: no renderer or font-loader object is passed in, measurements go
 * through {@link FontRenderer} instances obtained from
 * {@code shit.zen.render.Fonts} / {@link FontPresets}. The four original
 * operations are available as {@link #textWidth(String, float)},
 * {@link #textWidth(String, float, FontRenderer)}, {@link #textHeight(float)}
 * and {@link #textHeight(float, FontRenderer)}; {@link #measure},
 * {@link #wrap} and {@link #lineHeight} are the shorter layout-facing names.
 *
 * <p>Scale-taking overloads follow the original semantics: the value is a
 * multiplier applied to the metrics of the supplied font (or of the default
 * GUI font when no font is supplied). Overloads taking only a
 * {@link FontRenderer} work in that font's native pixel units.</p>
 *
 * <p><b>26.2 → 1.20.1 换算：</b>源的 {@code TtfFontLoader} 以 40px 字形栅格采样
 * （每边再留 16px SDF padding，STBTT 按 40px 计算 scale），{@code TtfTextRenderer}
 * 再乘 {@code DEFAULT_SCALE = 0.35}，得到约 14px 的基准字形高度；空格宽 3px、字距 0。
 * 目标的 {@code shit.zen.render.Fonts} 通过 {@code deriveFont(size / 2)} 加载 TTF，
 * 即 {@link FontRenderer} 的 {@code size} 是 AWT 字号的 2 倍，所以基准 size 取
 * 40 × 0.35 × 2 = 28，使 {@code epsilonDefault} 的 AWT 字号落在 14px。
 * {@code scale} 仍是源 {@code UiTextMetrics} 的 UI 缩放，继续乘在这个基准之上；
 * 宽高全部取自实际字形的 {@link FontRenderer#getWidth(String)} 与
 * {@link FontRenderer#getMetrics()}，不再使用任何近似倍数。</p>
 */
public final class GuiTextMetrics {

    // 源 TtfFontLoader：40px 像素栅格 + 每边 16px SDF padding（atlas 单元 72px）。
    private static final float SOURCE_PIXEL_HEIGHT = 40.0f;
    private static final float SOURCE_DEFAULT_SCALE = 0.35f;
    // 目标 Fonts.getCustomFont：deriveFont(size / 2)，故 AWT 字号 = FontRenderer.size / 2。
    private static final float AWT_SIZE_DIVISOR = 2.0f;

    /** Base FontRenderer size matching the source 40 px raster at scale 0.35. */
    public static final float BASE_FONT_SIZE =
            SOURCE_PIXEL_HEIGHT * SOURCE_DEFAULT_SCALE * AWT_SIZE_DIVISOR;

    private static final String ELLIPSIS = "...";

    private GuiTextMetrics() {
    }

    /**
     * Returns the shared default font used by all scale-only measurements.
     */
    public static FontRenderer defaultFont() {
        return FontPresets.epsilonDefault(BASE_FONT_SIZE);
    }

    // ---------------------------------------------------------------------
    // Width / height
    // ---------------------------------------------------------------------

    /** Measures text using the default font at the given scale. */
    public static float measure(String text, float scale) {
        return measure(text, defaultFont(), scale);
    }

    /** Measures text in the native units of {@code font}. */
    public static float measure(String text, FontRenderer font) {
        if (text == null || text.isEmpty() || font == null) {
            return 0.0f;
        }
        return nonNegative(font.getWidth(text));
    }

    /** Measures text with {@code font}, scaled by {@code scale}. */
    public static float measure(String text, FontRenderer font, float scale) {
        return measure(text, font) * sanitizeScale(scale);
    }

    /** Measures text with {@code font}, scaled by {@code scale}. */
    public static float measure(String text, float scale, FontRenderer font) {
        return measure(text, font, scale);
    }

    /** Alias of {@link #measure(String, float)} for source compatibility. */
    public static float textWidth(String text, float scale) {
        return measure(text, scale);
    }

    /** Alias of {@link #measure(String, FontRenderer, float)}. */
    public static float textWidth(String text, float scale, FontRenderer font) {
        return measure(text, font, scale);
    }

    /** Line height of the default font at the given scale. */
    public static float lineHeight(float scale) {
        return lineHeight(defaultFont(), scale);
    }

    /** Line height of {@code font} in its native pixel units. */
    public static float lineHeight(FontRenderer font) {
        if (font == null) {
            return 0.0f;
        }
        GlyphMetrics metrics = font.getMetrics();
        if (metrics == null) {
            return 0.0f;
        }
        // 源的 fontHeight 含 ascent/descent/leading，FontRenderer 把行距单独暴露为 lineGap。
        float fullHeight = nonNegative(metrics.getLineHeight()) + nonNegative(metrics.getLineGap());
        return Math.max(1.0f, fullHeight);
    }

    /** Line height of {@code font}, scaled by {@code scale}. */
    public static float lineHeight(FontRenderer font, float scale) {
        return lineHeight(font) * sanitizeScale(scale);
    }

    /** Line height of {@code font}, scaled by {@code scale}. */
    public static float lineHeight(float scale, FontRenderer font) {
        return lineHeight(font, scale);
    }

    /** Alias of {@link #lineHeight(float)} for source compatibility. */
    public static float textHeight(float scale) {
        return lineHeight(scale);
    }

    /** Alias of {@link #lineHeight(FontRenderer, float)}. */
    public static float textHeight(float scale, FontRenderer font) {
        return lineHeight(font, scale);
    }

    // ---------------------------------------------------------------------
    // Wrapping / trimming
    // ---------------------------------------------------------------------

    /** Wraps text to {@code maxWidth} using the default font at {@code scale}. */
    public static List<String> wrap(String text, float maxWidth, float scale) {
        return wrap(text, nonNegative(maxWidth) / sanitizeScale(scale), defaultFont());
    }

    /** Wraps text to {@code maxWidth} in the native units of {@code font}. */
    public static List<String> wrap(String text, float maxWidth, FontRenderer font) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            lines.add("");
            return lines;
        }
        float limit = nonNegative(maxWidth);
        if (limit <= 0.0f || font == null) {
            lines.add(text);
            return lines;
        }

        StringBuilder line = new StringBuilder();
        int index = 0;
        while (index < text.length()) {
            char ch = text.charAt(index);
            if (ch == '\n') {
                lines.add(line.toString());
                line.setLength(0);
                index++;
                continue;
            }
            if (ch == ' ' || ch == '\t') {
                int end = index;
                while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
                    end++;
                }
                String spaces = text.substring(index, end);
                if (line.length() > 0 && measure(line.toString(), font) + measure(spaces, font) <= limit) {
                    line.append(spaces);
                } else if (line.length() > 0) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                index = end;
                continue;
            }

            int end = index;
            while (end < text.length() && text.charAt(end) != '\n'
                    && text.charAt(end) != ' ' && text.charAt(end) != '\t') {
                end++;
            }
            String word = text.substring(index, end);
            float wordWidth = measure(word, font);
            if (line.length() > 0 && measure(line.toString(), font) + wordWidth > limit) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (wordWidth <= limit) {
                line.append(word);
            } else {
                for (int i = 0; i < word.length(); i++) {
                    String glyph = word.substring(i, i + 1);
                    if (line.length() > 0 && measure(line.toString(), font) + measure(glyph, font) > limit) {
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    line.append(glyph);
                }
            }
            index = end;
        }
        if (line.length() > 0 || lines.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    /** Wraps text with {@code font} scaled by {@code scale}. */
    public static List<String> wrap(String text, float maxWidth, float scale, FontRenderer font) {
        return wrap(text, nonNegative(maxWidth) / sanitizeScale(scale), font);
    }

    /** Trims {@code value} with an ellipsis so it fits {@code maxWidth}. */
    public static String trimToWidth(String value, float maxWidth, FontRenderer font) {
        if (value == null || value.isEmpty() || font == null) {
            return value == null ? "" : value;
        }
        float limit = nonNegative(maxWidth);
        if (limit <= 0.0f) {
            return "";
        }
        if (measure(value, font) <= limit) {
            return value;
        }
        float ellipsisWidth = measure(ELLIPSIS, font);
        if (ellipsisWidth > limit) {
            return "";
        }
        int length = value.length();
        while (length > 0 && measure(value.substring(0, length), font) + ellipsisWidth > limit) {
            length--;
        }
        return value.substring(0, length) + ELLIPSIS;
    }

    /** Trims text to {@code maxWidth} using the default font at {@code scale}. */
    public static String trimToWidth(String value, float maxWidth, float scale) {
        return trimToWidth(value, nonNegative(maxWidth) / sanitizeScale(scale), defaultFont());
    }

    /** Trims text to {@code maxWidth} with {@code font} scaled by {@code scale}. */
    public static String trimToWidth(String value, float maxWidth, float scale, FontRenderer font) {
        return trimToWidth(value, nonNegative(maxWidth) / sanitizeScale(scale), font);
    }

    /** Clamps renderer-derived widths and metrics to a non-negative value. */
    private static float nonNegative(float value) {
        return Float.isNaN(value) || value < 0.0f ? 0.0f : value;
    }

    private static float sanitizeScale(float scale) {
        return Float.isFinite(scale) && scale > 0.0f ? scale : 1.0f;
    }
}
