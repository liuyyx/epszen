package shit.zen.epsilon.hud;

import java.awt.Color;

import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontPresets;
import shit.zen.render.Paint;
import shit.zen.render.Rectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.settings.impl.StringSetting;

/**
 * Port of Epsilon's Watermark HUD element to MC 1.20.1 / OpenZen.
 *
 * <p>The Epsilon original batches glyphs with the 26.2 Lumin renderer, an OS-loaded TTF
 * ("Osaka Chips") and a GPU glitch shader. Those APIs do not exist here, so the three styles are
 * expressed with OpenZen's {@link DrawContext} and cached TTF {@link FontRenderer}s: the glitch
 * style uses clipped slices plus chromatic/glow/noise passes, the Sakura style keeps the original
 * per-character shadow, glow and animated two-colour gradient. Setting names, defaults, ranges and
 * visibility rules are kept from the source module.</p>
 */
public final class EpsilonWatermark extends HudElement {

    public static EpsilonWatermark INSTANCE;

    private static final String STYLE_TRADITION = "Tradition";
    private static final String STYLE_GLITCH = "Glitch";
    private static final String STYLE_SAKURA = "Sakura";
    private static final String FONT_DEFAULT = "Default";
    private static final String FONT_OSAKA = "OsakaChips";
    private static final String COLOR_SINGLE = "Single";
    private static final String COLOR_DOUBLE = "Double";

    private static final float BASE_FONT_SIZE = 28.0f;

    private final StringSetting text = new StringSetting("Text", "Epsilon");
    private final ModeSetting mode = new ModeSetting("Style", STYLE_TRADITION, STYLE_GLITCH, STYLE_SAKURA)
            .withDefault(STYLE_TRADITION);
    private final ModeSetting fontMode = new ModeSetting("Font Mode", FONT_DEFAULT, FONT_OSAKA)
            .withDefault(FONT_OSAKA);
    private final NumberSetting scale = new NumberSetting("Scale", 1.0, 0.5, 2.0, 0.1);
    private final ColorSetting textColor = new ColorSetting("Text Color", new Color(255, 255, 255, 235),
            () -> this.mode.is(STYLE_TRADITION));
    private final ModeSetting colorMode = new ModeSetting("Color Mode", COLOR_SINGLE, COLOR_DOUBLE)
            .withDefault(COLOR_SINGLE)
            .withVisibility(() -> this.mode.is(STYLE_SAKURA));
    private final ColorSetting singleColor = new ColorSetting("Color", Color.WHITE,
            () -> this.mode.is(STYLE_SAKURA) && this.colorMode.is(COLOR_SINGLE));
    private final ColorSetting doubleColor1 = new ColorSetting("Color 1", Color.WHITE,
            () -> this.mode.is(STYLE_SAKURA) && this.colorMode.is(COLOR_DOUBLE));
    private final ColorSetting doubleColor2 = new ColorSetting("Color 2", Color.RED,
            () -> this.mode.is(STYLE_SAKURA) && this.colorMode.is(COLOR_DOUBLE));
    private final BooleanSetting glow = new BooleanSetting("Glow", true,
            () -> this.mode.is(STYLE_SAKURA));
    private final NumberSetting glowRadius = new NumberSetting("Glow Radius", 3.0, 0.1, 6.0, 0.1,
            () -> this.mode.is(STYLE_SAKURA) && this.glow.getValue());
    private final NumberSetting glowIntensity = new NumberSetting("Glow Intensity", 2, 1, 5, 1,
            () -> this.mode.is(STYLE_SAKURA) && this.glow.getValue());
    private final ColorSetting glitchColor = new ColorSetting("Glitch Color", Color.WHITE,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting chromaticX = new NumberSetting("Chromatic X", 1.5, 0.0, 6.0, 0.1,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting chromaticY = new NumberSetting("Chromatic Y", 0.0, 0.0, 6.0, 0.1,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting glitchGlowRadius = new NumberSetting("Glitch Glow Radius", 2.5, 0.0, 10.0, 0.1,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting glitchGlowIntensity = new NumberSetting("Glitch Glow Intensity", 1.6, 0.0, 3.0, 0.1,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting sliceHeight = new NumberSetting("Slice Height", 4.0, 1.0, 32.0, 0.5,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting sliceAmount = new NumberSetting("Slice Amount", 2.5, 0.0, 10.0, 0.1,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting glitchStrength = new NumberSetting("Glitch Strength", 0.65, 0.0, 1.0, 0.05,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting scanlineStrength = new NumberSetting("Scanline Strength", 0.45, 0.0, 1.0, 0.05,
            () -> this.mode.is(STYLE_GLITCH));
    private final NumberSetting noiseStrength = new NumberSetting("Noise Strength", 0.25, 0.0, 1.0, 0.05,
            () -> this.mode.is(STYLE_GLITCH));

    private final Paint paint = new Paint();

    public EpsilonWatermark() {
        super("Epsilon Watermark");
        this.setWidth(200.0f);
        this.setHeight(28.0f);
        // Source HudModule uses setDefaultEnabled(true); without a saved config a HUD must still render.
        setEnabled(true);
        INSTANCE = this;
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        this.updateBounds();
    }

    public void onSettings() {
        this.updateBounds();
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        DrawContext context = event.drawContext();
        if (context == null) {
            return;
        }
        float scaled = Math.max(0.0f, this.scale.getValue().floatValue() * 2.0f);
        FontRenderer font = this.font(scaled);
        String style = this.mode.getValue();
        if (STYLE_GLITCH.equals(style)) {
            this.renderGlitch(context, font, scaled, x, y);
        } else if (STYLE_SAKURA.equals(style)) {
            this.renderSakura(context, font, scaled, x, y);
        } else {
            this.renderTradition(context, font, x, y);
        }
    }

    private void renderTradition(DrawContext context, FontRenderer font, float x, float y) {
        String content = this.text.getValue();
        this.paint.setColor(this.textColor.getValue().getRGB());
        context.drawString(content, x, y, font, this.paint);
        this.applyBounds(font, content);
    }

    private void renderSakura(DrawContext context, FontRenderer font, float scaled, float x, float y) {
        String content = this.text.getValue();
        float totalWidth = Math.max(0.0f, font.getWidth(content));
        boolean single = this.colorMode.is(COLOR_SINGLE);
        float textX = x;
        for (int index = 0; index < content.length(); index++) {
            String character = String.valueOf(content.charAt(index));
            float characterWidth = Math.max(0.0f, font.getWidth(character));
            Color color = single ? this.singleColor.getValue() : this.animateColor(
                    this.doubleColor1.getValue(),
                    this.doubleColor2.getValue(),
                    this.getWidth() <= 0.0f ? index * 100L
                            : (long) ((textX - x) / Math.max(totalWidth, 0.0001f) * 1600.0));
            Color shadow = new Color(
                    (int) (color.getRed() * 0.7f),
                    (int) (color.getGreen() * 0.7f),
                    (int) (color.getBlue() * 0.7f),
                    160);
            this.paint.setColor(shadow.getRGB());
            context.drawString(character, textX + 1.0f, y + 1.0f, font, this.paint);
            if (this.glow.getValue()) {
                this.drawGlow(context, character, textX, y, font, color,
                        Math.max(0.0f, this.glowRadius.getValue().floatValue()) * scaled,
                        Math.max(0, this.glowIntensity.getValue().intValue()));
            }
            this.paint.setColor(color.getRGB());
            context.drawString(character, textX, y, font, this.paint);
            textX += characterWidth;
        }
        this.applyBounds(font, content);
    }

    private void renderGlitch(DrawContext context, FontRenderer font, float scaled, float x, float y) {
        String content = this.text.getValue();
        float width = Math.max(0.0f, font.getWidth(content));
        float height = Math.max(0.0f, font.getBounds(content).getHeight());
        if (width <= 0.0f || height <= 0.0f) {
            this.applyBounds(font, content);
            return;
        }

        long now = System.currentTimeMillis();
        // The source glitch shader quantises time to 60 fps frames for band jitter and flicker.
        long frame = now * 60L / 1000L;
        float strength = Math.max(0.0f, Math.min(1.0f, this.glitchStrength.getValue().floatValue()));
        Color neonColor = this.glitchColor.getValue();
        int neonRgb = neonColor.getRGB() & 0x00FFFFFF;

        float chromaticX = Math.max(0.0f, this.chromaticX.getValue().floatValue());
        float chromaticY = Math.max(0.0f, this.chromaticY.getValue().floatValue());
        float sliceAmount = Math.max(0.0f, this.sliceAmount.getValue().floatValue());
        float glowSetting = Math.max(0.0f, this.glitchGlowRadius.getValue().floatValue());
        float padding = Math.max(glowSetting,
                Math.max(Math.max(chromaticX, chromaticY) * 1.5f, sliceAmount * strength)) * scaled + 2.0f;

        float glowRadius = glowSetting * scaled;
        int glowPasses = Math.max(0, Math.round(this.glitchGlowIntensity.getValue().floatValue()));
        if (glowRadius > 0.0f && glowPasses > 0) {
            this.drawGlow(context, content, x, y, font, neonColor, glowRadius, glowPasses);
        }

        // screenPixelOffset applies the (0.75 + 0.25 * glitch) factor to both chromatic axes.
        float chromaScale = 0.75f + 0.25f * strength;
        float offsetX = chromaticX * scaled * chromaScale;
        float offsetY = chromaticY * scaled * chromaScale;
        // The shader multiplies each sampled channel by the neon colour, so a fringe
        // survives only in the channel that matches the neon component.
        int redFringe = neonColor.getRed() << 16;
        int blueFringe = neonColor.getBlue();
        this.paint.setColor((0x50 << 24) | redFringe);
        context.drawString(content, x - offsetX, y - offsetY, font, this.paint);
        this.paint.setColor((0x50 << 24) | blueFringe);
        context.drawString(content, x + offsetX, y + offsetY, font, this.paint);

        float bandHeight = Math.max(1.0f, this.sliceHeight.getValue().floatValue() * scaled);
        int slices = Math.max(1, (int) Math.ceil(height / bandHeight));
        float jitterLimit = sliceAmount * strength * scaled;
        // Shader: jumpPx = (rand(band + 17, frame + 11) - 0.5) * 2 * sliceAmount * 0.18 * glitch.
        float jumpLimit = sliceAmount * 0.18f * strength * scaled;
        for (int index = 0; index < slices; index++) {
            float sliceY = y + index * bandHeight;
            float sliceEnd = Math.min(sliceY + bandHeight, y + height);
            if (sliceEnd <= sliceY) {
                break;
            }
            context.save();
            context.clipRect(Rectangle.ofXYWH(x - padding, sliceY,
                    width + padding * 2.0f, sliceEnd - sliceY), true);

            // Source: flicker = 0.92 + 0.08 * rand(frame, band); every band differs.
            float flicker = 0.92f + 0.08f * glitchHash(frame, index + 37L);
            this.paint.setColor(((int) (255.0f * flicker) << 24) | neonRgb);
            context.drawString(content, x, y, font, this.paint);

            float jitter = (glitchHash(frame, index) * 2.0f - 1.0f) * jitterLimit;
            float jump = (glitchHash(frame + 11L, index + 17L) * 2.0f - 1.0f) * jumpLimit;
            if (Math.abs(jitter) >= 0.05f || Math.abs(jump) >= 0.05f) {
                this.paint.setColor(0xC0000000 | neonRgb);
                // uv = texcoord + pixelOffset(shiftPx, jumpPx): content shifts opposite to the sample offset.
                context.drawString(content, x - jitter, y - jump, font, this.paint);
            }
            context.restore();
        }

        // Source: scanline = 1 - strength * 0.10 * (0.5 + 0.5 * sin(gl_FragCoord.y * 2.4 + time * 24)).
        // Draw only the darkening pass; the shader's peak reduction is 10% of the neon core.
        float scanlineStrength = Math.max(0.0f, Math.min(1.0f, this.scanlineStrength.getValue().floatValue()));
        if (scanlineStrength > 0.0f) {
            int maxAlpha = (int) (255.0f * scanlineStrength * 0.10f);
            double phase = now / 1000.0 * 24.0;
            // gl_FragCoord is in framebuffer pixels; x/y are GUI-space coordinates.
            float pixelScale = mc.getWindow() == null ? 1.0f : Math.max(1.0f, (float) mc.getWindow().getGuiScale());
            float lineStep = 1.0f / pixelScale;
            float lineHeight = Math.max(0.5f / pixelScale, lineStep);
            for (float lineY = y; lineY < y + height; lineY += lineStep) {
                double wave = 0.5 + 0.5 * Math.sin(lineY * pixelScale * 2.4 + phase);
                int alpha = (int) (maxAlpha * wave);
                if (alpha <= 0) {
                    continue;
                }
                this.paint.setColor(alpha << 24);
                context.drawRectXYWH(x, lineY, width, lineHeight, this.paint);
            }
        }

        // Shader: noise = (rand(...) - 0.5) * noiseStrength * 0.06, added as max(noise, 0) * coverage.
        // A white speck with alpha a brightens by a/255, so the peak must match 0.03 * noiseStrength.
        float noise = Math.max(0.0f, Math.min(1.0f, this.noiseStrength.getValue().floatValue()));
        if (noise > 0.0f) {
            int count = Math.max(1, (int) (width * height * 0.01f * noise / Math.max(0.5f, scaled)));
            int alpha = Math.max(1, (int) (255.0f * noise * 0.03f));
            float speckSize = Math.max(0.75f, scaled * 0.25f);
            for (int index = 0; index < count; index++) {
                float speckX = x + glitchHash(frame, index + 101L) * width;
                float speckY = y + glitchHash(frame, index + 1001L) * height;
                int speckColor = 0xFFFFFF;
                this.paint.setColor((alpha << 24) | speckColor);
                context.drawRectXYWH(speckX, speckY, speckSize, speckSize, this.paint);
            }
        }
        this.applyBounds(font, content);
    }

    /** Deterministic 60 fps hash matching the source shader's rand(band, frame) animation. */
    private static float glitchHash(long frame, long salt) {
        long value = frame ^ (salt * 0x9E3779B97F4A7C15L);
        value ^= value >>> 30;
        value *= 0xBF58476D1CE4E5B9L;
        value ^= value >>> 27;
        value *= 0x94D049BB133111EBL;
        value ^= value >>> 31;
        return (value >>> 0) / 4294967296.0f;
    }

    private void drawGlow(DrawContext context, String content, float x, float y, FontRenderer font,
                          Color color, float radius, int intensity) {
        float safeRadius = Math.max(0.0f, radius);
        if (safeRadius <= 0.0f || intensity <= 0) {
            return;
        }
        int rings = Math.min(4, Math.max(1, intensity));
        int samples = 8;
        int alpha = (int) (color.getAlpha() * 0.30f / rings);
        if (alpha <= 0) {
            return;
        }
        this.paint.setColor((alpha << 24) | (color.getRGB() & 0x00FFFFFF));
        for (int ring = 1; ring <= rings; ring++) {
            float ringRadius = safeRadius * ring / rings;
            for (int sample = 0; sample < samples; sample++) {
                double angle = Math.PI * 2.0 * sample / samples;
                context.drawString(content,
                        x + (float) (Math.cos(angle) * ringRadius),
                        y + (float) (Math.sin(angle) * ringRadius),
                        font, this.paint);
            }
        }
    }

    private static Color animateColor(Color start, Color end, long offset) {
        double progress = ((System.currentTimeMillis() + offset) % 4000L) / 2000.0;
        if (progress > 1.0) {
            progress = 1.0 - progress % 1.0;
        }
        float fraction = (float) Math.max(0.0, Math.min(1.0, progress));
        return new Color(
                lerpInt(fraction, start.getRed(), end.getRed()),
                lerpInt(fraction, start.getGreen(), end.getGreen()),
                lerpInt(fraction, start.getBlue(), end.getBlue()),
                lerpInt(fraction, start.getAlpha(), end.getAlpha()));
    }

    /** Mth.lerpInt semantics from the source project: start + floor((end - start) * delta). */
    private static int lerpInt(float fraction, int start, int end) {
        return start + (int) Math.floor((end - start) * fraction);
    }

    private FontRenderer font(float scaled) {
        float size = Math.max(1.0f, BASE_FONT_SIZE * Math.max(0.0f, scaled));
        return this.fontMode.is(FONT_OSAKA) ? FontPresets.epsilonOsaka(size) : FontPresets.epsilonDefault(size);
    }

    private void updateBounds() {
        this.applyBounds(this.font(Math.max(0.0f, this.scale.getValue().floatValue() * 2.0f)), this.text.getValue());
    }

    private void applyBounds(FontRenderer font, String content) {
        this.setWidth(Math.max(0.0f, font.getWidth(content)));
        this.setHeight(Math.max(0.0f, font.getBounds(content).getHeight()));
    }

}
