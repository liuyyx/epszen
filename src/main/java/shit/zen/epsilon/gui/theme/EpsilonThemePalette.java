package shit.zen.epsilon.gui.theme;

import java.awt.Color;

/**
 * Port of the source {@code MD3Theme.ThemePalette}: nine presets (TonalSpot,
 * Neutral, Vibrant, Expressive, Fidelity, Content, Rainbow, FruitSalad,
 * Monochrome) in dark and light mode, with the source scheme colours and
 * per-scheme alpha values reproduced verbatim.
 *
 * <p>The 26.2 enums {@code ClientSetting.ThemePreset} /
 * {@code ClientSetting.ThemeMode} do not exist here; this class supplies their
 * equivalents. Legacy constants ({@code DEFAULT}, {@code VIOLET},
 * {@code AZURE}, {@code JADE}) are retained as aliases. {@code DEFAULT} maps to
 * TonalSpot, and in dark mode deliberately reproduces the fixed colours that
 * the source {@code MD3Theme} / ported {@code EpsilonGuiTheme} use by default;
 * {@link ThemePreset#TONAL_SPOT} uses the source {@code ThemePalette} scheme
 * directly. Scrim and outline-soft are ported GUI additions, not palette
 * fields.
 *
 * <p>Every colour is exposed twice: as a named {@link Color} constant and as a
 * packed ARGB {@code int}, matching the style of {@code EpsilonGuiTheme}.
 */
public final class EpsilonThemePalette {

    /** The nine source presets, followed by legacy aliases kept for compatibility. */
    public enum ThemePreset {
        TONAL_SPOT,
        NEUTRAL,
        VIBRANT,
        EXPRESSIVE,
        FIDELITY,
        CONTENT,
        RAINBOW,
        FRUIT_SALAD,
        MONOCHROME,

        /** Legacy alias of {@link #TONAL_SPOT}; dark mode pins the original fixed colours. */
        DEFAULT,
        /** Legacy alias of {@link #VIBRANT}. */
        VIOLET,
        /** Legacy alias of {@link #FIDELITY}. */
        AZURE,
        /** Legacy alias of {@link #FRUIT_SALAD}. */
        JADE;

        /** Returns the canonical source preset represented by this constant. */
        public ThemePreset sourcePreset() {
            return switch (this) {
                case DEFAULT -> TONAL_SPOT;
                case VIOLET -> VIBRANT;
                case AZURE -> FIDELITY;
                case JADE -> FRUIT_SALAD;
                default -> this;
            };
        }
    }

    public enum ThemeMode {
        DARK,
        LIGHT
    }

    // ---------------------------------------------------------------------
    // Layout constants (preset independent, see EpsilonGuiTheme)
    // ---------------------------------------------------------------------

    public static final int PANEL_RADIUS = 17;
    public static final int SECTION_RADIUS = 13;
    public static final int CARD_RADIUS = 9;
    public static final int CHIP_RADIUS = 999;

    public static final int SWITCH_WIDTH = 26;
    public static final int SWITCH_HEIGHT = 16;
    public static final int SWITCH_HANDLE_OFF = 8;
    public static final int SWITCH_HANDLE_ON = 12;

    public static final int OUTER_PADDING = 5;
    public static final int SECTION_GAP = 3;
    public static final int INNER_PADDING = 5;
    public static final int ROW_GAP = 3;

    public static final int PANEL_SHADOW_BLUR = 24;
    public static final int POPUP_SHADOW_BLUR = 14;

    public static final int PANEL_WIDTH = 130;
    public static final int PANEL_GAP = 14;
    public static final int MODULE_HEIGHT = 19;
    public static final int SETTING_HEIGHT = 16;
    public static final int SETTING_GAP = 3;

    // ---------------------------------------------------------------------
    // Colours - java.awt.Color form
    // ---------------------------------------------------------------------

    public final Color SHADOW;
    public final Color SURFACE;
    public final Color SURFACE_DIM;
    public final Color SURFACE_CONTAINER_LOW;
    public final Color SURFACE_CONTAINER;
    public final Color SURFACE_CONTAINER_HIGH;
    public final Color SURFACE_CONTAINER_HIGHEST;
    public final Color OUTLINE;
    public final Color OUTLINE_SOFT;
    public final Color PRIMARY;
    public final Color ON_PRIMARY;
    public final Color PRIMARY_CONTAINER;
    public final Color ON_PRIMARY_CONTAINER;
    public final Color SECONDARY;
    public final Color ON_SECONDARY;
    public final Color SECONDARY_CONTAINER;
    public final Color ON_SECONDARY_CONTAINER;
    public final Color TERTIARY;
    public final Color ON_TERTIARY;
    public final Color TERTIARY_CONTAINER;
    public final Color ON_TERTIARY_CONTAINER;
    public final Color INVERSE_SURFACE;
    public final Color INVERSE_ON_SURFACE;
    public final Color TEXT_PRIMARY;
    public final Color TEXT_SECONDARY;
    public final Color TEXT_MUTED;
    public final Color SUCCESS;
    public final Color ERROR;
    public final Color SCRIM;

    // ---------------------------------------------------------------------
    // Colours - packed int ARGB form (0xAARRGGBB)
    // ---------------------------------------------------------------------

    public final int SHADOW_ARGB;
    public final int SURFACE_ARGB;
    public final int SURFACE_DIM_ARGB;
    public final int SURFACE_CONTAINER_LOW_ARGB;
    public final int SURFACE_CONTAINER_ARGB;
    public final int SURFACE_CONTAINER_HIGH_ARGB;
    public final int SURFACE_CONTAINER_HIGHEST_ARGB;
    public final int OUTLINE_ARGB;
    public final int OUTLINE_SOFT_ARGB;
    public final int PRIMARY_ARGB;
    public final int ON_PRIMARY_ARGB;
    public final int PRIMARY_CONTAINER_ARGB;
    public final int ON_PRIMARY_CONTAINER_ARGB;
    public final int SECONDARY_ARGB;
    public final int ON_SECONDARY_ARGB;
    public final int SECONDARY_CONTAINER_ARGB;
    public final int ON_SECONDARY_CONTAINER_ARGB;
    public final int TERTIARY_ARGB;
    public final int ON_TERTIARY_ARGB;
    public final int TERTIARY_CONTAINER_ARGB;
    public final int ON_TERTIARY_CONTAINER_ARGB;
    public final int INVERSE_SURFACE_ARGB;
    public final int INVERSE_ON_SURFACE_ARGB;
    public final int TEXT_PRIMARY_ARGB;
    public final int TEXT_SECONDARY_ARGB;
    public final int TEXT_MUTED_ARGB;
    public final int SUCCESS_ARGB;
    public final int ERROR_ARGB;
    public final int SCRIM_ARGB;

    private final ThemePreset preset;
    private final ThemePreset sourcePreset;
    private final ThemeMode mode;

    private EpsilonThemePalette(ThemePreset preset, ThemePreset sourcePreset, ThemeMode mode, Colors c) {
        this.preset = preset;
        this.sourcePreset = sourcePreset;
        this.mode = mode;

        this.SHADOW = c.shadow;
        this.SURFACE = c.surface;
        this.SURFACE_DIM = c.surfaceDim;
        this.SURFACE_CONTAINER_LOW = c.surfaceContainerLow;
        this.SURFACE_CONTAINER = c.surfaceContainer;
        this.SURFACE_CONTAINER_HIGH = c.surfaceContainerHigh;
        this.SURFACE_CONTAINER_HIGHEST = c.surfaceContainerHighest;
        this.OUTLINE = c.outline;
        this.OUTLINE_SOFT = c.outlineSoft;
        this.PRIMARY = c.primary;
        this.ON_PRIMARY = c.onPrimary;
        this.PRIMARY_CONTAINER = c.primaryContainer;
        this.ON_PRIMARY_CONTAINER = c.onPrimaryContainer;
        this.SECONDARY = c.secondary;
        this.ON_SECONDARY = c.onSecondary;
        this.SECONDARY_CONTAINER = c.secondaryContainer;
        this.ON_SECONDARY_CONTAINER = c.onSecondaryContainer;
        this.TERTIARY = c.tertiary;
        this.ON_TERTIARY = c.onTertiary;
        this.TERTIARY_CONTAINER = c.tertiaryContainer;
        this.ON_TERTIARY_CONTAINER = c.onTertiaryContainer;
        this.INVERSE_SURFACE = c.inverseSurface;
        this.INVERSE_ON_SURFACE = c.inverseOnSurface;
        this.TEXT_PRIMARY = c.textPrimary;
        this.TEXT_SECONDARY = c.textSecondary;
        this.TEXT_MUTED = c.textMuted;
        this.SUCCESS = c.success;
        this.ERROR = c.error;
        this.SCRIM = c.scrim;

        this.SHADOW_ARGB = c.shadow.getRGB();
        this.SURFACE_ARGB = c.surface.getRGB();
        this.SURFACE_DIM_ARGB = c.surfaceDim.getRGB();
        this.SURFACE_CONTAINER_LOW_ARGB = c.surfaceContainerLow.getRGB();
        this.SURFACE_CONTAINER_ARGB = c.surfaceContainer.getRGB();
        this.SURFACE_CONTAINER_HIGH_ARGB = c.surfaceContainerHigh.getRGB();
        this.SURFACE_CONTAINER_HIGHEST_ARGB = c.surfaceContainerHighest.getRGB();
        this.OUTLINE_ARGB = c.outline.getRGB();
        this.OUTLINE_SOFT_ARGB = c.outlineSoft.getRGB();
        this.PRIMARY_ARGB = c.primary.getRGB();
        this.ON_PRIMARY_ARGB = c.onPrimary.getRGB();
        this.PRIMARY_CONTAINER_ARGB = c.primaryContainer.getRGB();
        this.ON_PRIMARY_CONTAINER_ARGB = c.onPrimaryContainer.getRGB();
        this.SECONDARY_ARGB = c.secondary.getRGB();
        this.ON_SECONDARY_ARGB = c.onSecondary.getRGB();
        this.SECONDARY_CONTAINER_ARGB = c.secondaryContainer.getRGB();
        this.ON_SECONDARY_CONTAINER_ARGB = c.onSecondaryContainer.getRGB();
        this.TERTIARY_ARGB = c.tertiary.getRGB();
        this.ON_TERTIARY_ARGB = c.onTertiary.getRGB();
        this.TERTIARY_CONTAINER_ARGB = c.tertiaryContainer.getRGB();
        this.ON_TERTIARY_CONTAINER_ARGB = c.onTertiaryContainer.getRGB();
        this.INVERSE_SURFACE_ARGB = c.inverseSurface.getRGB();
        this.INVERSE_ON_SURFACE_ARGB = c.inverseOnSurface.getRGB();
        this.TEXT_PRIMARY_ARGB = c.textPrimary.getRGB();
        this.TEXT_SECONDARY_ARGB = c.textSecondary.getRGB();
        this.TEXT_MUTED_ARGB = c.textMuted.getRGB();
        this.SUCCESS_ARGB = c.success.getRGB();
        this.ERROR_ARGB = c.error.getRGB();
        this.SCRIM_ARGB = c.scrim.getRGB();
    }

    /**
     * Builds the palette for the given preset and mode. Null arguments fall
     * back to {@link ThemePreset#DEFAULT} / {@link ThemeMode#DARK}. Legacy
     * aliases are resolved to their canonical source preset; {@code DEFAULT}
     * in dark mode keeps the original fixed MD3 colours.
     */
    public static EpsilonThemePalette forPreset(ThemePreset preset, ThemeMode mode) {
        ThemePreset selectedPreset = preset == null ? ThemePreset.DEFAULT : preset;
        ThemeMode selectedMode = mode == null ? ThemeMode.DARK : mode;

        if (selectedPreset == ThemePreset.DEFAULT && selectedMode == ThemeMode.DARK) {
            return defaultDark();
        }

        ThemePreset source = selectedPreset.sourcePreset();
        Scheme scheme = schemeFor(source, selectedMode);
        return selectedMode == ThemeMode.DARK
                ? darkPalette(selectedPreset, source, scheme)
                : lightPalette(selectedPreset, source, scheme);
    }

    /** Palette for a preset in dark mode. */
    public static EpsilonThemePalette forPreset(ThemePreset preset) {
        return forPreset(preset, ThemeMode.DARK);
    }

    /** The source default palette (dark mode). */
    public static EpsilonThemePalette defaults() {
        return forPreset(ThemePreset.DEFAULT, ThemeMode.DARK);
    }

    public ThemePreset preset() {
        return preset;
    }

    /** Returns the canonical source preset behind this palette (aliases resolved). */
    public ThemePreset sourcePreset() {
        return sourcePreset;
    }

    public ThemeMode mode() {
        return mode;
    }

    public boolean isLight() {
        return mode == ThemeMode.LIGHT;
    }

    public Color shadow() {
        return SHADOW;
    }

    public Color surface() {
        return SURFACE;
    }

    public Color surfaceDim() {
        return SURFACE_DIM;
    }

    public Color surfaceContainerLow() {
        return SURFACE_CONTAINER_LOW;
    }

    public Color surfaceContainer() {
        return SURFACE_CONTAINER;
    }

    public Color surfaceContainerHigh() {
        return SURFACE_CONTAINER_HIGH;
    }

    public Color surfaceContainerHighest() {
        return SURFACE_CONTAINER_HIGHEST;
    }

    public Color outline() {
        return OUTLINE;
    }

    public Color outlineSoft() {
        return OUTLINE_SOFT;
    }

    public Color primary() {
        return PRIMARY;
    }

    public Color onPrimary() {
        return ON_PRIMARY;
    }

    public Color primaryContainer() {
        return PRIMARY_CONTAINER;
    }

    public Color onPrimaryContainer() {
        return ON_PRIMARY_CONTAINER;
    }

    public Color secondary() {
        return SECONDARY;
    }

    public Color onSecondary() {
        return ON_SECONDARY;
    }

    public Color secondaryContainer() {
        return SECONDARY_CONTAINER;
    }

    public Color onSecondaryContainer() {
        return ON_SECONDARY_CONTAINER;
    }

    public Color tertiary() {
        return TERTIARY;
    }

    public Color onTertiary() {
        return ON_TERTIARY;
    }

    public Color tertiaryContainer() {
        return TERTIARY_CONTAINER;
    }

    public Color onTertiaryContainer() {
        return ON_TERTIARY_CONTAINER;
    }

    public Color inverseSurface() {
        return INVERSE_SURFACE;
    }

    public Color inverseOnSurface() {
        return INVERSE_ON_SURFACE;
    }

    public Color textPrimary() {
        return TEXT_PRIMARY;
    }

    public Color textSecondary() {
        return TEXT_SECONDARY;
    }

    public Color textMuted() {
        return TEXT_MUTED;
    }

    public Color success() {
        return SUCCESS;
    }

    public Color error() {
        return ERROR;
    }

    public Color scrim() {
        return SCRIM;
    }

    /** Returns a copy of {@code colour} with the given alpha, clamped to 0-255. */
    public static Color withAlpha(Color colour, int alpha) {
        int clamped = Math.max(0, Math.min(255, alpha));
        return new Color(colour.getRed(), colour.getGreen(), colour.getBlue(), clamped);
    }

    /** Linearly interpolates two colours, clamping the delta to 0-1. */
    public static Color lerp(Color start, Color end, float delta) {
        float t = Math.max(0.0f, Math.min(1.0f, delta));
        int r = (int) (start.getRed() + (end.getRed() - start.getRed()) * t);
        int g = (int) (start.getGreen() + (end.getGreen() - start.getGreen()) * t);
        int b = (int) (start.getBlue() + (end.getBlue() - start.getBlue()) * t);
        int a = (int) (start.getAlpha() + (end.getAlpha() - start.getAlpha()) * t);
        return new Color(r, g, b, a);
    }

    // ---------------------------------------------------------------------
    // Source palette data: MD3Theme.ThemePalette.forPreset, 9 presets x 2 modes
    // ---------------------------------------------------------------------

    private record Scheme(
            String surface, String low, String container, String high, String highest,
            String primary, String onPrimary, String primaryContainer, String onPrimaryContainer,
            String secondary, String onSecondary, String secondaryContainer, String onSecondaryContainer,
            String tertiary, String onTertiary, String tertiaryContainer, String onTertiaryContainer) {
    }

    private record Colors(
            Color shadow, Color surface, Color surfaceDim, Color surfaceContainerLow,
            Color surfaceContainer, Color surfaceContainerHigh, Color surfaceContainerHighest,
            Color outline, Color outlineSoft, Color primary, Color onPrimary, Color primaryContainer,
            Color onPrimaryContainer, Color secondary, Color onSecondary, Color secondaryContainer,
            Color onSecondaryContainer, Color tertiary, Color onTertiary, Color tertiaryContainer,
            Color onTertiaryContainer, Color inverseSurface, Color inverseOnSurface,
            Color textPrimary, Color textSecondary, Color textMuted, Color success, Color error,
            Color scrim) {
    }

    private static final Color SCRIM_COLOR = new Color(0, 0, 0, 50);

    private static final Scheme TONAL_SPOT_DARK = new Scheme(
            "#141218", "#1B1820", "#211F26", "#2B2930", "#35333B",
            "#D0BCFF", "#381E72", "#4F378B", "#EADDFF",
            "#CCC2DC", "#332D41", "#4A4458", "#E8DEF8",
            "#EFB8C8", "#492532", "#633B48", "#FFD8E4");

    private static final Scheme TONAL_SPOT_LIGHT = new Scheme(
            "#FFFBFE", "#F7F2FA", "#F3EDF7", "#ECE6F0", "#E6E0E9",
            "#6750A4", "#FFFFFF", "#EADDFF", "#21005D",
            "#625B71", "#FFFFFF", "#E8DEF8", "#1D192B",
            "#7D5260", "#FFFFFF", "#FFD8E4", "#31111D");

    private static final Scheme NEUTRAL_DARK = new Scheme(
            "#141314", "#1C1B1C", "#211F21", "#2C2A2C", "#363436",
            "#CFC3D9", "#362B3E", "#4B4153", "#E9DDEC",
            "#CCC2CF", "#342F38", "#4B4450", "#E8DDEB",
            "#D8C2C7", "#3C2B2F", "#544247", "#F4DCE1");

    private static final Scheme NEUTRAL_LIGHT = new Scheme(
            "#FEF7FF", "#F7EEF8", "#F1E8F2", "#EBE1EB", "#E4DBE5",
            "#6C4F75", "#FFFFFF", "#F2DAFF", "#261430",
            "#665A69", "#FFFFFF", "#EBDDDF", "#201A21",
            "#81525D", "#FFFFFF", "#FFD9E0", "#33111A");

    private static final Scheme VIBRANT_DARK = new Scheme(
            "#16111C", "#1D1725", "#241D2D", "#2F2639", "#3A3044",
            "#E3B7FF", "#4A1F63", "#663282", "#F5D9FF",
            "#D7BEE4", "#3D2D48", "#564260", "#F2DAFF",
            "#FFB4AB", "#690005", "#93000A", "#FFDAD6");

    private static final Scheme VIBRANT_LIGHT = new Scheme(
            "#FFF7FD", "#F8EDF8", "#F3E7F4", "#EDE0EE", "#E6D9E7",
            "#7A2F9A", "#FFFFFF", "#FFD7F6", "#320046",
            "#6A586F", "#FFFFFF", "#EEDCF4", "#231727",
            "#80535E", "#FFFFFF", "#FFD9E0", "#33111A");

    private static final Scheme EXPRESSIVE_DARK = new Scheme(
            "#14141B", "#1C1C24", "#22222A", "#2D2D36", "#373740",
            "#FFB1C8", "#561D33", "#73324B", "#FFD9E2",
            "#D9C2CB", "#3F2A33", "#574049", "#F4DDE6",
            "#C4D7FF", "#1E3A6B", "#35528A", "#DBE1FF");

    private static final Scheme EXPRESSIVE_LIGHT = new Scheme(
            "#FFF8F8", "#F8EFEF", "#F3E8E8", "#EDE1E1", "#E7DADB",
            "#904A61", "#FFFFFF", "#FFD9E2", "#3B071D",
            "#6F5862", "#FFFFFF", "#F7D9E3", "#29141D",
            "#48648F", "#FFFFFF", "#DBE1FF", "#001D36");

    private static final Scheme FIDELITY_DARK = new Scheme(
            "#10141A", "#161B22", "#1C2128", "#252B33", "#2E353E",
            "#7CC6FF", "#00344F", "#0E4A69", "#CEE5FF",
            "#B8CADB", "#203845", "#374E5B", "#D4E5F8",
            "#9AD0B8", "#103826", "#28503B", "#B6EFD0");

    private static final Scheme FIDELITY_LIGHT = new Scheme(
            "#F6FAFF", "#EEF3F9", "#E8EDF3", "#E1E8EF", "#DAE2EA",
            "#00658A", "#FFFFFF", "#CDEFFD", "#001E2C",
            "#50606E", "#FFFFFF", "#D3E5F5", "#0C1D28",
            "#3C6651", "#FFFFFF", "#BEECD1", "#072012");

    private static final Scheme CONTENT_DARK = new Scheme(
            "#11151A", "#181D23", "#1E232A", "#282E36", "#313841",
            "#91C9FF", "#11314B", "#294964", "#D1E5FF",
            "#C1C9D6", "#28333D", "#3F4B56", "#DEE4F2",
            "#D7C29F", "#41311A", "#59472E", "#F5DEB8");

    private static final Scheme CONTENT_LIGHT = new Scheme(
            "#F8FAFC", "#F0F3F7", "#E9EDF2", "#E2E7EC", "#DBE1E7",
            "#355F8D", "#FFFFFF", "#D1E4FF", "#001D36",
            "#5A616C", "#FFFFFF", "#DEE3F2", "#171C25",
            "#735B3E", "#FFFFFF", "#F5DEB8", "#291805");

    private static final Scheme RAINBOW_DARK = new Scheme(
            "#141318", "#1B1A20", "#211F26", "#2B2831", "#35323B",
            "#C8C1FF", "#2E2A67", "#454287", "#E4DFFF",
            "#D7C2E6", "#3A3047", "#53485F", "#F2DBFF",
            "#FFB59D", "#5E2F1C", "#7D4732", "#FFDCCF");

    private static final Scheme RAINBOW_LIGHT = new Scheme(
            "#FCF8FF", "#F4EEF8", "#EEE8F3", "#E7E1EC", "#E0DAE6",
            "#5B5BD6", "#FFFFFF", "#E0DFFF", "#191962",
            "#675A70", "#FFFFFF", "#ECDCF5", "#21182A",
            "#8A4F3A", "#FFFFFF", "#FFDCCF", "#351100");

    private static final Scheme FRUIT_SALAD_DARK = new Scheme(
            "#121415", "#181B1C", "#1E2122", "#282C2D", "#313637",
            "#8FD665", "#173807", "#2D5218", "#C2F19A",
            "#C8D0C0", "#2F372B", "#475041", "#E4F0D9",
            "#FFB77B", "#5A2E00", "#7D4300", "#FFDCC2");

    private static final Scheme FRUIT_SALAD_LIGHT = new Scheme(
            "#FAFFF4", "#F2F8EB", "#EAF0E3", "#E3EAD9", "#DCE3D2",
            "#466A1F", "#FFFFFF", "#C7F089", "#102000",
            "#5E6657", "#FFFFFF", "#E0E9D5", "#1B1F17",
            "#965100", "#FFFFFF", "#FFDCC2", "#301400");

    private static final Scheme MONOCHROME_DARK = new Scheme(
            "#121212", "#1A1A1A", "#202020", "#2A2A2A", "#333333",
            "#E6E1E5", "#1B1B1B", "#383838", "#F3EEF2",
            "#D1CCD0", "#2C2C2C", "#434343", "#EFE9ED",
            "#CFC8CD", "#2B2B2B", "#444444", "#F0E9EE");

    private static final Scheme MONOCHROME_LIGHT = new Scheme(
            "#FCFCFC", "#F3F3F3", "#ECECEC", "#E5E5E5", "#DEDEDE",
            "#5F5E61", "#FFFFFF", "#E4E1E4", "#1C1B1E",
            "#605D62", "#FFFFFF", "#E5E1E6", "#1C1B1F",
            "#625D61", "#FFFFFF", "#E7E0E5", "#201A1E");

    private static Scheme schemeFor(ThemePreset source, ThemeMode mode) {
        boolean dark = mode == ThemeMode.DARK;
        return switch (source) {
            case TONAL_SPOT -> dark ? TONAL_SPOT_DARK : TONAL_SPOT_LIGHT;
            case NEUTRAL -> dark ? NEUTRAL_DARK : NEUTRAL_LIGHT;
            case VIBRANT -> dark ? VIBRANT_DARK : VIBRANT_LIGHT;
            case EXPRESSIVE -> dark ? EXPRESSIVE_DARK : EXPRESSIVE_LIGHT;
            case FIDELITY -> dark ? FIDELITY_DARK : FIDELITY_LIGHT;
            case CONTENT -> dark ? CONTENT_DARK : CONTENT_LIGHT;
            case RAINBOW -> dark ? RAINBOW_DARK : RAINBOW_LIGHT;
            case FRUIT_SALAD -> dark ? FRUIT_SALAD_DARK : FRUIT_SALAD_LIGHT;
            case MONOCHROME -> dark ? MONOCHROME_DARK : MONOCHROME_LIGHT;
            case DEFAULT -> dark ? TONAL_SPOT_DARK : TONAL_SPOT_LIGHT;
            case VIOLET -> dark ? VIBRANT_DARK : VIBRANT_LIGHT;
            case AZURE -> dark ? FIDELITY_DARK : FIDELITY_LIGHT;
            case JADE -> dark ? FRUIT_SALAD_DARK : FRUIT_SALAD_LIGHT;
        };
    }

    private static Color color(String hex, int alpha) {
        Color base = Color.decode(hex);
        return new Color(base.getRed(), base.getGreen(), base.getBlue(), alpha);
    }

    /** Exact source default (dark) palette, matching the fixed MD3Theme colours. */
    private static EpsilonThemePalette defaultDark() {
        Color outline = new Color(147, 143, 153, 180);
        Color secondary = new Color(204, 194, 220, 255);
        Colors colors = new Colors(
                new Color(0, 0, 0, 96),
                new Color(20, 18, 24, 238),
                new Color(15, 13, 19, 232),
                new Color(29, 27, 32, 240),
                new Color(33, 31, 38, 244),
                new Color(43, 41, 48, 248),
                new Color(54, 52, 59, 252),
                outline,
                withAlpha(outline, 96),
                new Color(208, 188, 255, 255),
                new Color(56, 30, 114, 255),
                new Color(79, 55, 139, 236),
                new Color(234, 221, 255, 255),
                secondary,
                new Color(51, 45, 65, 255),
                new Color(74, 68, 88, 236),
                new Color(232, 222, 248, 255),
                new Color(239, 184, 200, 255),
                new Color(73, 37, 50, 255),
                new Color(99, 59, 72, 236),
                new Color(255, 216, 228, 255),
                new Color(230, 224, 233, 255),
                new Color(49, 48, 51, 255),
                new Color(230, 224, 233, 255),
                new Color(202, 196, 208, 255),
                new Color(147, 143, 153, 255),
                secondary,
                new Color(242, 184, 181, 255),
                SCRIM_COLOR);
        return new EpsilonThemePalette(ThemePreset.DEFAULT, ThemePreset.TONAL_SPOT, ThemeMode.DARK, colors);
    }

    /** Source {@code paletteDark}: alpha values and fixed tones are preset independent. */
    private static EpsilonThemePalette darkPalette(ThemePreset preset, ThemePreset source, Scheme s) {
        Color outline = color("#938F99", 180);
        Color secondary = color(s.secondary, 255);
        Colors colors = new Colors(
                new Color(0, 0, 0, 96),
                color(s.surface, 238),
                color(s.low, 232),
                color(s.low, 240),
                color(s.container, 244),
                color(s.high, 248),
                color(s.highest, 252),
                outline,
                withAlpha(outline, 96),
                color(s.primary, 255),
                color(s.onPrimary, 255),
                color(s.primaryContainer, 236),
                color(s.onPrimaryContainer, 255),
                secondary,
                color(s.onSecondary, 255),
                color(s.secondaryContainer, 236),
                color(s.onSecondaryContainer, 255),
                color(s.tertiary, 255),
                color(s.onTertiary, 255),
                color(s.tertiaryContainer, 236),
                color(s.onTertiaryContainer, 255),
                color("#E6E0E9", 255),
                color("#313033", 255),
                color("#ECE6F0", 255),
                color("#CAC4D0", 255),
                color("#938F99", 255),
                secondary,
                color("#F2B8B5", 255),
                SCRIM_COLOR);
        return new EpsilonThemePalette(preset, source, ThemeMode.DARK, colors);
    }

    /** Source {@code paletteLight}: alpha values and fixed tones are preset independent. */
    private static EpsilonThemePalette lightPalette(ThemePreset preset, ThemePreset source, Scheme s) {
        Color outline = color("#79747E", 180);
        Color secondary = color(s.secondary, 255);
        Colors colors = new Colors(
                new Color(0, 0, 0, 80),
                color(s.surface, 242),
                color(s.low, 238),
                color(s.low, 242),
                color(s.container, 246),
                color(s.high, 250),
                color(s.highest, 252),
                outline,
                withAlpha(outline, 96),
                color(s.primary, 255),
                color(s.onPrimary, 255),
                color(s.primaryContainer, 236),
                color(s.onPrimaryContainer, 255),
                secondary,
                color(s.onSecondary, 255),
                color(s.secondaryContainer, 236),
                color(s.onSecondaryContainer, 255),
                color(s.tertiary, 255),
                color(s.onTertiary, 255),
                color(s.tertiaryContainer, 236),
                color(s.onTertiaryContainer, 255),
                color("#313033", 255),
                color("#F4EFF4", 255),
                color("#1C1B1F", 255),
                color("#49454F", 255),
                color("#79747E", 255),
                secondary,
                color("#BA1A1A", 255),
                SCRIM_COLOR);
        return new EpsilonThemePalette(preset, source, ThemeMode.LIGHT, colors);
    }
}
