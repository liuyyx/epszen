package shit.zen.epsilon.hud;

import java.awt.Color;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.Mth;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.EpsilonI18n;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.manager.ModuleManager;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontPresets;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's ModuleList HUD element to OpenZen 1.20.1.
 *
 * <p>Epsilon drew this element through its own {@code UiTree.Scope} with dedicated gradient text,
 * blurred text and shadow shaders. OpenZen exposes all of those effects through
 * {@link DrawContext} (delivered by {@link GlRenderEvent}), so this port renders there instead.
 * Text is measured and drawn with OpenZen's {@link FontPresets} renderer; colors are packed ARGB ints
 * handled by {@link ColorUtil}. The element is a {@link HudElement}, so the existing HudManager
 * supplies the draggable position, enable state and render dispatch.</p>
 */
public class EpsilonModuleList extends HudElement {

    public static EpsilonModuleList INSTANCE;

    private static final String MODE_SIMPLE = "Simple";
    private static final String MODE_NORMAL = "Normal";
    private static final String COLOR_SINGLE = "Single";
    private static final String COLOR_DOUBLE = "Double";
    private static final String COLOR_RAINBOW = "Rainbow";
    private static final String COLOR_FADE = "Fade";

    private static final float MIN_BOUNDS = 20.0f;
    private static final int MODULE_ANIMATION_DURATION_MS = 200;

    /** OpenZen's Fonts derives its AWT font at half the requested size; double it to match Epsilon's pixel size. */
    private static final float FONT_SIZE_SCALE = 2.0f;

    private final ModeSetting mode = new ModeSetting("Mode", MODE_SIMPLE, MODE_NORMAL).withDefault(MODE_NORMAL);
    private final NumberSetting horizontalPadding = new NumberSetting("Horizontal Padding", 3.0, 0.0, 20.0, 0.5, () -> mode.is(MODE_NORMAL));
    private final NumberSetting verticalPadding = new NumberSetting("Vertical Padding", 2.0, 0.0, 20.0, 0.5, () -> mode.is(MODE_NORMAL));
    private final NumberSetting lineWidth = new NumberSetting("Line Width", 2.0, 0.0, 5.0, 0.5, () -> mode.is(MODE_NORMAL));
    private final BooleanSetting showSuffix = new BooleanSetting("Show Suffix", true);
    private final NumberSetting fontSize = new NumberSetting("Font Size", 13.0, 8.0, 32.0, 1.0);
    private final BooleanSetting textGlow = new BooleanSetting("Text Glow", true);
    private final NumberSetting glowRadius = new NumberSetting("Glow Radius", 3.0, 0.1, 6.0, 0.1, textGlow::getValue);
    private final NumberSetting glowIntensity = new NumberSetting("Glow Intensity", 2.0, 1.0, 5.0, 1.0, textGlow::getValue);
    private final NumberSetting sliderSpeed = new NumberSetting("Slider Speed", 0.2, 0.01, 1.0, 0.01);
    private final BooleanSetting background = new BooleanSetting("Background", true, () -> mode.is(MODE_NORMAL));
    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(0, 0, 0, 50), () -> mode.is(MODE_NORMAL) && background.getValue());
    private final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true, () -> mode.is(MODE_NORMAL));
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 9.0, 2.0, 32.0, 1.0, () -> mode.is(MODE_NORMAL) && drawShadow.getValue());
    private final ModeSetting shadowColorMode = new ModeSetting("Shadow Color Mode", COLOR_SINGLE, COLOR_DOUBLE, COLOR_RAINBOW, COLOR_FADE)
            .withDefault(COLOR_SINGLE)
            .withVisibility(() -> mode.is(MODE_NORMAL) && drawShadow.getValue());
    private final NumberSetting shadowGradientLength = new NumberSetting("Shadow Gradient Length", 100.0, 10.0, 1000.0, 10.0,
            () -> mode.is(MODE_NORMAL) && drawShadow.getValue() && (shadowColorMode.is(COLOR_DOUBLE) || shadowColorMode.is(COLOR_FADE)));
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 90),
            () -> mode.is(MODE_NORMAL) && drawShadow.getValue() && !shadowColorMode.is(COLOR_RAINBOW));
    private final ColorSetting shadowColor2 = new ColorSetting("Shadow Color 2", new Color(255, 0, 0, 90),
            () -> mode.is(MODE_NORMAL) && drawShadow.getValue() && shadowColorMode.is(COLOR_DOUBLE));
    private final ModeSetting colorMode = new ModeSetting("Color Mode", COLOR_SINGLE, COLOR_DOUBLE, COLOR_RAINBOW, COLOR_FADE)
            .withDefault(COLOR_SINGLE);
    private final NumberSetting doubleGradientLength = new NumberSetting("Double Gradient Length", 100.0, 10.0, 1000.0, 10.0,
            () -> mode.is(MODE_NORMAL) && (colorMode.is(COLOR_DOUBLE) || colorMode.is(COLOR_FADE)));
    private final NumberSetting rainbowSpeed = new NumberSetting("Rainbow Speed", 1.0, 0.1, 5.0, 0.1, this::usesRainbow);
    private final NumberSetting rainbowSpread = new NumberSetting("Rainbow Spread", 8.0, 0.0, 60.0, 1.0, this::usesRainbow);
    private final NumberSetting rainbowHueOffset = new NumberSetting("Rainbow Hue Offset", 0.0, 0.0, 360.0, 1.0, this::usesRainbow);
    private final NumberSetting rainbowSaturation = new NumberSetting("Rainbow Saturation", 0.5, 0.0, 1.0, 0.05, this::usesRainbow);
    private final NumberSetting rainbowBrightness = new NumberSetting("Rainbow Brightness", 1.0, 0.1, 1.0, 0.05, this::usesRainbow);
    private final NumberSetting rainbowAlpha = new NumberSetting("Rainbow Alpha", 255.0, 0.0, 255.0, 1.0, () -> colorMode.is(COLOR_RAINBOW));
    private final NumberSetting shadowRainbowAlpha = new NumberSetting("Shadow Rainbow Alpha", 90.0, 0.0, 255.0, 1.0,
            () -> mode.is(MODE_NORMAL) && drawShadow.getValue() && shadowColorMode.is(COLOR_RAINBOW));
    private final BooleanSetting blur = new BooleanSetting("Blur", true, () -> mode.is(MODE_NORMAL));
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 8.0, 1.0, 20.0, 1.0, () -> mode.is(MODE_NORMAL) && blur.getValue());
    private final ColorSetting themeColor1 = new ColorSetting("Theme Color 1", Color.WHITE, () -> !colorMode.is(COLOR_RAINBOW));
    private final ColorSetting themeColor2 = new ColorSetting("Theme Color 2", Color.RED, () -> colorMode.is(COLOR_DOUBLE));

    private final Map<Module, ToggleAnimation> moduleAnimations = new HashMap<>();
    private final Map<Module, Float> moduleYPositions = new HashMap<>();
    private static final Map<Class<?>, Method> INFO_METHODS = new HashMap<>();
    private List<Module> lastSortedModules = new ArrayList<>();

    public EpsilonModuleList() {
        super("Module List");
        INSTANCE = this;
        setEnabled(true);
        setX(4.0f);
        setY(16.0f);
        setWidth(96.0f);
        setHeight(20.0f);
    }

    /** Rendering happens in {@link #onGlRender} where OpenZen supplies a DrawContext. */
    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
    }

    /** This element has no custom editor beyond the settings registered by Module.registerSettings(). */
    public void onSettings() {
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        DrawContext drawContext = event.drawContext();
        if (drawContext == null) {
            return;
        }

        ModuleManager moduleManager = ZenClient.getInstance().getModuleManager();
        List<Module> modules = moduleManager.getModules();
        Set<Module> liveModules = new HashSet<>(modules);
        moduleAnimations.keySet().removeIf(module -> !liveModules.contains(module));
        moduleYPositions.keySet().removeIf(module -> !liveModules.contains(module));

        long now = System.currentTimeMillis();
        for (Module module : modules) {
            if (!isVisible(module)) {
                continue;
            }
            moduleAnimations.computeIfAbsent(module, ignored -> new ToggleAnimation(now)).update(true, now);
        }

        var iterator = moduleAnimations.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Module, ToggleAnimation> entry = iterator.next();
            if (isVisible(entry.getKey())) {
                continue;
            }
            float progress = entry.getValue().update(false, now);
            if (progress <= 0.0f) {
                iterator.remove();
                moduleYPositions.remove(entry.getKey());
            }
        }

        FontRenderer font = FontPresets.epsilonDefault(fontSize.getValue().floatValue() * FONT_SIZE_SCALE);
        if (mode.is(MODE_SIMPLE)) {
            renderSimple(drawContext, event, font, x, y);
        } else {
            renderNormal(drawContext, event, font, x, y);
        }
    }

    private void renderSimple(DrawContext drawContext, GlRenderEvent event, FontRenderer font, float x, float y) {
        float textHeight = fontSize.getValue().floatValue();
        List<RenderEntry> entries = collectRenderEntries(font);
        LayoutState layout = updateLayout(entries, textHeight + 3.0f);

        float boundsWidth = Math.max(MIN_BOUNDS, maxDisplayWidth(entries));
        setWidth(boundsWidth);
        setHeight(Math.max(MIN_BOUNDS, layout.height()));
        if (entries.isEmpty()) {
            return;
        }

        boolean rightSide = x + getWidth() * 0.5f > screenWidth(event) * 0.5f;
        for (int i = 0; i < entries.size(); i++) {
            RenderEntry entry = entries.get(i);
            float animation = entry.animation();
            if (animation <= 0.01f) {
                continue;
            }
            float slideOffset = entry.displayWidth() * (1.0f - animation);
            float textX = rightSide ? x + boundsWidth - entry.displayWidth() + slideOffset : x - slideOffset;
            float textY = y + layout.renderY()[i];
            int color = scaledAlpha(resolveColor(i, 100L), animation);
            drawModuleText(drawContext, font, entry, textX, textY, color, color, animation);
        }
    }

    private void renderNormal(DrawContext drawContext, GlRenderEvent event, FontRenderer font, float x, float y) {
        float textHeight = fontSize.getValue().floatValue();
        float horizontalPadding = horizontalPadding();
        float lineHeight = textHeight + verticalPadding() * 2.0f;

        List<RenderEntry> entries = collectRenderEntries(font);
        LayoutState layout = updateLayout(entries, lineHeight);
        float maxTextWidth = maxDisplayWidth(entries);
        float boundsWidth = Math.max(MIN_BOUNDS, maxTextWidth + horizontalPadding * 2.0f);
        setWidth(boundsWidth);
        setHeight(Math.max(MIN_BOUNDS, layout.height()));
        if (entries.isEmpty()) {
            return;
        }

        boolean rightSide = x + getWidth() * 0.5f > screenWidth(event) * 0.5f;
        float baseTextX = x + horizontalPadding;
        long gradientStep = doubleGradientLength.getValue().longValue();
        List<NormalRow> rows = new ArrayList<>();
        int colorIndex = 0;

        for (int i = 0; i < entries.size(); i++) {
            RenderEntry entry = entries.get(i);
            float animation = entry.animation();
            if (animation <= 0.01f) {
                continue;
            }
            float backgroundWidth = Math.max(0.0f, entry.displayWidth() + horizontalPadding * 2.0f);
            float slideOffset = backgroundWidth * (1.0f - animation);
            float textX = rightSide ? baseTextX + maxTextWidth - entry.displayWidth() + slideOffset : baseTextX - slideOffset;
            float backgroundX = textX - horizontalPadding;
            float backgroundY = y + layout.renderY()[i];
            float backgroundHeight = Math.max(0.0f, lineHeight * animation);
            int startColor = rows.isEmpty() ? resolveColor(colorIndex, gradientStep) : rows.get(rows.size() - 1).endColor();
            int endColor = resolveColor(++colorIndex, gradientStep);
            rows.add(new NormalRow(rows.size(), entry, textX, backgroundX, backgroundY, backgroundWidth, backgroundHeight, startColor, endColor));
        }

        if (rows.isEmpty()) {
            return;
        }

        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (NormalRow row : rows) {
            minX = Math.min(minX, row.backgroundX());
            minY = Math.min(minY, row.backgroundY());
            maxX = Math.max(maxX, row.backgroundX() + row.backgroundWidth());
            maxY = Math.max(maxY, row.backgroundY() + row.backgroundHeight());
        }

        if (blur.getValue()) {
            float blurWidth = Math.max(0.0f, maxX - minX);
            float blurHeight = Math.max(0.0f, maxY - minY);
            if (blurWidth > 0.0f && blurHeight > 0.0f) {
                RenderUtil.drawBlurredRect(drawContext.getPoseStack(), minX, minY, blurWidth, blurHeight,
                        0.0f, Math.max(0.0f, blurStrength.getValue().floatValue()), 1.0f, 0);
            }
        }

        if (drawShadow.getValue()) {
            long shadowStep = shadowGradientLength.getValue().longValue();
            float shadowRadius = Math.max(0.0f, shadowBlur.getValue().floatValue());
            for (NormalRow row : rows) {
                RoundedRectangle rect = RoundedRectangle.ofXYWHR(row.backgroundX(), row.backgroundY(),
                        Math.max(0.0f, row.backgroundWidth()), Math.max(0.0f, row.backgroundHeight()), 0.0f);
                drawContext.drawBlurredRoundedRect(rect, 0.0f, 0.0f, shadowRadius, 1.0f, resolveShadowColor(row.index(), shadowStep));
            }
        }

        for (NormalRow row : rows) {
            float animation = row.entry().animation();
            if (background.getValue()) {
                drawContext.drawRectXYWH(row.backgroundX(), row.backgroundY(), row.backgroundWidth(), row.backgroundHeight(),
                        new Paint().setColor(ColorUtil.withAlphaColor(backgroundColor.getValue(), animation).getRGB()));
            }
            float textY = row.backgroundY() + (row.backgroundHeight() - textHeight) * 0.5f;
            drawModuleText(drawContext, font, row.entry(), row.textX(), textY,
                    scaledAlpha(row.startColor(), animation), scaledAlpha(row.endColor(), animation), animation);
        }

        float lineWidthValue = Math.max(0.0f, lineWidth()) * Math.max(0.1f, fontSize.getValue().floatValue() / 16.0f);
        for (int i = 0; i < rows.size(); i++) {
            NormalRow row = rows.get(i);
            float lineX = rightSide ? row.backgroundX() + row.backgroundWidth() : row.backgroundX() - lineWidthValue;
            float lineBottom = row.backgroundY() + row.backgroundHeight();
            float bottomAnimation = row.entry().animation();
            if (i + 1 < rows.size()) {
                NormalRow next = rows.get(i + 1);
                lineBottom = Math.max(lineBottom, next.backgroundY());
                bottomAnimation = next.entry().animation();
            }
            Paint linePaint = new Paint().setGradCoords(new Paint.GradientCoords(lineX, row.backgroundY(), lineX, lineBottom,
                    scaledAlpha(row.startColor(), row.entry().animation()), scaledAlpha(row.endColor(), bottomAnimation)));
            drawContext.drawRectXYWH(lineX, row.backgroundY(), lineWidthValue, Math.max(0.0f, lineBottom - row.backgroundY()), linePaint);
        }
    }

    private List<RenderEntry> collectRenderEntries(FontRenderer font) {
        List<RenderEntry> entries = new ArrayList<>();
        for (Map.Entry<Module, ToggleAnimation> animationEntry : moduleAnimations.entrySet()) {
            float animation = animationEntry.getValue().progress();
            if (animation <= 0.001f) {
                continue;
            }
            Module module = animationEntry.getKey();
            String name = EpsilonI18n.moduleName(module);
            String info = showSuffix.getValue() ? infoOf(module) : "";
            float nameWidth = font.getWidth(name);
            float suffixWidth = info.isEmpty() ? 0.0f : font.getWidth(" " + info);
            entries.add(new RenderEntry(module, name, info, nameWidth, nameWidth + suffixWidth, animation));
        }

        entries.sort(Comparator.comparingDouble(RenderEntry::displayWidth).reversed()
                .thenComparing(RenderEntry::name));

        List<Module> sortedModules = new ArrayList<>(entries.size());
        for (RenderEntry entry : entries) {
            sortedModules.add(entry.module());
        }
        if (!sortedModules.equals(lastSortedModules)) {
            moduleYPositions.clear();
            lastSortedModules = sortedModules;
        }
        return entries;
    }

    private LayoutState updateLayout(List<RenderEntry> entries, float lineHeight) {
        float[] renderY = new float[entries.size()];
        float accumulatedY = 0.0f;
        float speed = sliderSpeed.getValue().floatValue();

        for (int i = 0; i < entries.size(); i++) {
            RenderEntry entry = entries.get(i);
            float targetY = accumulatedY;
            float currentY = moduleYPositions.getOrDefault(entry.module(), targetY);
            float difference = targetY - currentY;
            currentY = Math.abs(difference) > 0.1f ? currentY + difference * speed : targetY;
            moduleYPositions.put(entry.module(), currentY);
            renderY[i] = currentY;

            if (entry.animation() > 0.01f) {
                accumulatedY += lineHeight * entry.animation();
            }
        }
        return new LayoutState(renderY, accumulatedY);
    }

    private boolean isVisible(Module module) {
        return module.isEnabled()
                && !(module instanceof HudElement)
                && !module.getName().isEmpty();
    }

    private void drawModuleText(DrawContext drawContext, FontRenderer font, RenderEntry entry, float x, float y,
                                int nameStartColor, int nameEndColor, float animation) {
        int passes = Math.max(1, this.glowIntensity.getValue().intValue());
        if (textGlow.getValue()) {
            float radius = Math.max(0.0f, this.glowRadius.getValue().floatValue()) * textScale();
            int glowColor = scaledAlpha(ColorUtil.interpolateColor(nameStartColor, nameEndColor, 0.5f), 1.0f / passes);
            for (int i = 0; i < passes; i++) {
                drawGlow(drawContext, font, entry.name, x, y, glowColor, radius);
            }
        }
        drawGradientText(drawContext, font, entry.name, x, y, nameStartColor, nameEndColor);

        if (!entry.info.isEmpty()) {
            String text = " " + entry.info;
            float textX = x + entry.nameWidth;
            int color = ColorUtil.withAlpha(0xFFAAAAAA, animation);
            if (textGlow.getValue()) {
                float suffixRadius = Math.max(0.0f, this.glowRadius.getValue().floatValue()) * textScale();
                int suffixGlow = scaledAlpha(color, 1.0f / passes);
                for (int i = 0; i < passes; i++) {
                    drawGlow(drawContext, font, text, textX, y, suffixGlow, suffixRadius);
                }
            }
            drawContext.drawString(text, textX, y, font, new Paint().setColor(color));
        }
    }

    /** DrawContext has no dedicated blurred-text call; OpenZen's blur pass over the glyphs is the equivalent. */
    private void drawGlow(DrawContext drawContext, FontRenderer font, String text, float x, float y, int color, float radius) {
        float width = Math.max(0.0f, font.getWidth(text));
        float height = Math.max(0.0f, fontSize.getValue().floatValue());
        float blurRadius = Math.max(0.01f, radius);
        drawContext.drawBlur(x, y - height, width, height * 2.0f, blurRadius,
                () -> drawContext.drawString(text, x, y, font, new Paint().setColor(color)));
    }

    /** DrawContext only takes flat Paint colors, so a two-stop text gradient is drawn glyph by glyph. */
    private void drawGradientText(DrawContext drawContext, FontRenderer font, String text, float x, float y,
                                  int startColor, int endColor) {
        if (text.isEmpty()) {
            return;
        }
        if (startColor == endColor) {
            drawContext.drawString(text, x, y, font, new Paint().setColor(startColor));
            return;
        }
        int length = text.length();
        float cursor = x;
        for (int i = 0; i < length; i++) {
            String glyph = String.valueOf(text.charAt(i));
            int color = ColorUtil.interpolateColor(startColor, endColor, length == 1 ? 0.0 : (double) i / (length - 1));
            drawContext.drawString(glyph, cursor, y, font, new Paint().setColor(color));
            cursor += font.getWidth(glyph);
        }
    }

    private int resolveColor(int index, long offsetStep) {
        if (colorMode.is(COLOR_RAINBOW)) {
            return argb(rainbowColor(index, rainbowAlpha.getValue().intValue()));
        }
        if (colorMode.is(COLOR_DOUBLE)) {
            return ColorUtil.animateColorOffset(argb(themeColor1.getValue()), argb(themeColor2.getValue()), index * offsetStep);
        }
        if (colorMode.is(COLOR_FADE)) {
            return ColorUtil.animateColorOffset(argb(themeColor1.getValue()), argb(darker(themeColor1.getValue())), index * offsetStep);
        }
        return argb(themeColor1.getValue());
    }

    private int resolveShadowColor(int index, long offsetStep) {
        if (shadowColorMode.is(COLOR_RAINBOW)) {
            return argb(rainbowColor(index, shadowRainbowAlpha.getValue().intValue()));
        }
        if (shadowColorMode.is(COLOR_DOUBLE)) {
            return ColorUtil.animateColorOffset(argb(shadowColor.getValue()), argb(shadowColor2.getValue()), index * offsetStep);
        }
        if (shadowColorMode.is(COLOR_FADE)) {
            return ColorUtil.animateColorOffset(argb(shadowColor.getValue()), argb(darker(shadowColor.getValue())), index * offsetStep);
        }
        return argb(shadowColor.getValue());
    }

    public Color getThemeColor(int index, long offsetStep) {
        return new Color(resolveColor(index, offsetStep), true);
    }

    private boolean usesRainbow() {
        return colorMode.is(COLOR_RAINBOW)
                || mode.is(MODE_NORMAL) && drawShadow.getValue() && shadowColorMode.is(COLOR_RAINBOW);
    }

    private Color rainbowColor(int index, int alpha) {
        double hueDegrees = System.currentTimeMillis() * 0.1 * rainbowSpeed.getValue().doubleValue()
                + rainbowHueOffset.getValue().doubleValue() + index * rainbowSpread.getValue().doubleValue();
        int rgb = Color.HSBtoRGB((float) ((hueDegrees % 360.0) / 360.0),
                rainbowSaturation.getValue().floatValue(), rainbowBrightness.getValue().floatValue());
        return new Color(rgb >>> 16 & 0xFF, rgb >>> 8 & 0xFF, rgb & 0xFF, Mth.clamp(alpha, 0, 255));
    }

    private Color darker(Color color) {
        float[] hsb = Color.RGBtoHSB(color.getRed(), color.getGreen(), color.getBlue(), null);
        return new Color(Color.HSBtoRGB(hsb[0], hsb[1], hsb[2] * 0.6f));
    }

    /** Epsilon scales all font-relative sizes by fontSize / 16. */
    private float textScale() {
        return Math.max(0.1f, fontSize.getValue().floatValue() / 16.0f);
    }

    private float horizontalPadding() {
        return horizontalPadding.getValue().floatValue();
    }

    private float verticalPadding() {
        return verticalPadding.getValue().floatValue();
    }

    private float lineWidth() {
        return lineWidth.getValue().floatValue();
    }

    private float screenWidth(GlRenderEvent event) {
        return event.guiGraphics() != null ? event.guiGraphics().guiWidth() : mc.getWindow().getGuiScaledWidth();
    }

    private static int argb(Color color) {
        return color.getRGB();
    }

    /** ColorUtil.withAlpha(int, float) drops the source alpha; scale the source alpha instead. */
    private static int scaledAlpha(int color, float alphaScale) {
        return ColorUtil.withAlphaColor(new Color(color, true), alphaScale).getRGB();
    }

    private float maxDisplayWidth(List<RenderEntry> entries) {
        float width = 0.0f;
        for (RenderEntry entry : entries) {
            width = Math.max(width, entry.displayWidth());
        }
        return width;
    }

    /** Ported Epsilon modules expose their suffix through a public no-arg getInfo() method. */
    private static String infoOf(Module module) {
        Class<?> type = module.getClass();
        if (!INFO_METHODS.containsKey(type)) {
            Method found = null;
            for (Method candidate : type.getMethods()) {
                if (candidate.getName().equals("getInfo") && candidate.getParameterCount() == 0
                        && candidate.getReturnType() == String.class) {
                    found = candidate;
                    break;
                }
            }
            INFO_METHODS.put(type, found);
        }
        Method method = INFO_METHODS.get(type);
        if (method == null) {
            return "";
        }
        try {
            Object value = method.invoke(module);
            return normalizeInfo(value instanceof String ? (String) value : "");
        } catch (ReflectiveOperationException exception) {
            ClientBase.logger.debug("Could not read getInfo() from " + type.getSimpleName(), exception);
            return "";
        }
    }

    private static String normalizeInfo(String info) {
        return info == null || info.isBlank() ? "" : info;
    }

    private static class ToggleAnimation {
        private boolean target;
        private float progress;
        private long startedAt;

        private ToggleAnimation(long now) {
            target = true;
            startedAt = now;
        }

        private float update(boolean target, long now) {
            if (this.target != target) {
                long elapsed = Math.max(0L, Math.min(now - startedAt, (long) MODULE_ANIMATION_DURATION_MS));
                this.target = target;
                this.startedAt = now - (MODULE_ANIMATION_DURATION_MS - elapsed);
            }
            float elapsed = Mth.clamp((now - startedAt) / (float) MODULE_ANIMATION_DURATION_MS, 0.0f, 1.0f);
            float eased = (float) Easings.easeInOut(2).ease(elapsed);
            progress = target ? eased : 1.0f - eased;
            return progress;
        }

        private float progress() {
            return progress;
        }
    }

    private record RenderEntry(
            Module module, String name, String info, float nameWidth, float displayWidth, float animation
    ) {
    }

    private record LayoutState(float[] renderY, float height) {
    }

    private record NormalRow(
            int index, RenderEntry entry, float textX, float backgroundX, float backgroundY,
            float backgroundWidth, float backgroundHeight, int startColor, int endColor
    ) {
    }

}
