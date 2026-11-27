package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.awt.Color;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.Util;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon 26.2's {@code CustomSky} module to MC 1.20.1.
 *
 * <p>The upstream module owns four settings and nothing else; the visible effect comes from
 * {@code CustomSkyShader}, which appends a frame-graph pass after the vanilla sky pass and runs
 * three GLSL 410 fragment shaders over the main colour target. Neither the
 * {@code FrameGraphBuilder} / {@code RenderPipeline} / std140 UBO API nor GLSL 410 exists in
 * 1.20.1, so the three shipped {@code custom_sky_*.fsh} resources cannot be copied verbatim:
 * they use {@code layout(std140)}, {@code layout(location = 0) out vec4}, and, for Local mode,
 * a full-framebuffer {@code InputSampler} that has no 1.20.1 frame-graph equivalent.</p>
 *
 * <p>{@code shit.zen.patch.LevelRendererPatch} therefore calls {@link #renderSkyOverlay(int, int)} at the tail of
 * {@code LevelRenderer.renderSky}: the same point in the frame where the upstream pass runs. A
 * screen-space vertex-colour grid reproduces each mode's palette, motion and tint semantics with
 * 1.20.1 primitives. Solid world geometry is drawn afterwards and overwrites the overlay, as it
 * does upstream. This is a deliberate approximation, not a shader port: per-pixel noise, the
 * Cine planet raymarch and Local's framebuffer sampling remain unported.</p>
 */
public class EpsilonCustomSky extends Module {

    private static final int GRID_X = 24;
    private static final int GRID_Y = 16;
    private static final float TAU = 6.28318530718f;

    public static EpsilonCustomSky INSTANCE;

    public final ModeSetting shader = new ModeSetting("Shader", "Cine", "Euabe", "Local")
            .withDefault("Cine");
    public final NumberSetting speed = new NumberSetting("Speed", 4.0, 0.0, 20.0, 0.1);
    public final ColorSetting color = new ColorSetting("Color", new Color(255, 255, 255, 200));
    public final ColorSetting backgroundColor = new ColorSetting(
            "Background Color (Local)", new Color(0, 0, 0, 255), () -> this.shader.is("Local"));

    public EpsilonCustomSky() {
        super("CustomSky", Category.RENDER);
        INSTANCE = this;
    }

    /**
     * Draws the approximated sky tint over the vanilla sky, before level geometry is submitted.
     * Width and height are clamped to non-negative values and zero-sized frames are skipped.
     */
    public static void renderSkyOverlay(int windowWidth, int windowHeight) {
        EpsilonCustomSky module = INSTANCE;
        if (module == null || !module.isEnabled()) {
            return;
        }
        int width = Math.max(0, windowWidth);
        int height = Math.max(0, windowHeight);
        if (width == 0 || height == 0) {
            return;
        }
        Color tint = module.color.getValue();
        Color background = module.backgroundColor.getValue();
        if (tint == null) {
            return;
        }

        // Upstream: (Util.getMillis() % 100_000L) * speed * 0.0008f.
        float time = (Util.getMillis() % 100_000L) * module.speed.getValue().floatValue() * 0.0008f;
        String mode = module.shader.getValue();
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float[] shaderColor = RenderSystem.getShaderColor().clone();
        float fogStart = RenderSystem.getShaderFogStart();
        float fogEnd = RenderSystem.getShaderFogEnd();
        float[] fogColor = RenderSystem.getShaderFogColor().clone();
        FogShape fogShape = RenderSystem.getShaderFogShape();
        ShaderInstance previousShader = RenderSystem.getShader();

        PoseStack poseStack = new PoseStack();
        Matrix4f matrix = poseStack.last().pose();
        PoseStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushPose();
        try {
            // The level's camera transform is still on the global model-view stack here.
            // Identity projection + identity model view make the quad coordinates clip space.
            modelViewStack.last().pose().identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.backupProjectionMatrix();
            RenderSystem.disableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.setShaderFogStart(1_000_000.0f);
            RenderSystem.setShaderFogEnd(1_000_001.0f);
            RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            BufferBuilder builder = Tesselator.getInstance().getBuilder();
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int gy = 0; gy < GRID_Y; gy++) {
                float y0 = -1.0f + 2.0f * gy / GRID_Y;
                float y1 = -1.0f + 2.0f * (gy + 1) / GRID_Y;
                float v0 = (float) gy / GRID_Y;
                float v1 = (float) (gy + 1) / GRID_Y;
                for (int gx = 0; gx < GRID_X; gx++) {
                    float x0 = -1.0f + 2.0f * gx / GRID_X;
                    float x1 = -1.0f + 2.0f * (gx + 1) / GRID_X;
                    float u0 = (float) gx / GRID_X;
                    float u1 = (float) (gx + 1) / GRID_X;
                    int c00 = sample(mode, u0, v0, time, width, height, tint, background);
                    int c01 = sample(mode, u0, v1, time, width, height, tint, background);
                    int c11 = sample(mode, u1, v1, time, width, height, tint, background);
                    int c10 = sample(mode, u1, v0, time, width, height, tint, background);
                    builder.vertex(matrix, x0, y0, 0.0f).color(c00).endVertex();
                    builder.vertex(matrix, x0, y1, 0.0f).color(c01).endVertex();
                    builder.vertex(matrix, x1, y1, 0.0f).color(c11).endVertex();
                    builder.vertex(matrix, x1, y0, 0.0f).color(c10).endVertex();
                }
            }
            BufferUploader.drawWithShader(builder.end());
        } finally {
            RenderSystem.restoreProjectionMatrix();
            modelViewStack.popPose();
            RenderSystem.applyModelViewMatrix();
            if (previousShader != null) {
                RenderSystem.setShader(() -> previousShader);
            }
            RenderSystem.setShaderColor(shaderColor[0], shaderColor[1], shaderColor[2], shaderColor[3]);
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.setShaderFogColor(fogColor[0], fogColor[1], fogColor[2], fogColor[3]);
            RenderSystem.setShaderFogShape(fogShape);
            if (cull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            RenderSystem.depthMask(depthWrite);
            if (depthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (blend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
        }
    }

    /** Returns an opaque ARGB colour: like the upstream shaders, the tint alpha is a mix factor. */
    private static int sample(String mode, float u, float v, float time, int width, int height,
                              Color tint, Color background) {
        float aspect = (float) width / Math.max(1, height);
        float[] rgb;
        switch (mode) {
            case "Euabe" -> rgb = sampleEuabe(u, v, time, aspect, tint);
            case "Local" -> rgb = sampleLocal(u, v, time, aspect, tint, background);
            default -> rgb = sampleCine(u, v, time, aspect, tint);
        }
        return pack(rgb[0], rgb[1], rgb[2]);
    }

    /** Cosine palettes and a moving horizon band, standing in for the Cine planet/noise pass. */
    private static float[] sampleCine(float u, float v, float time, float aspect, Color tint) {
        float t = u * 0.65f / Math.max(1.0f, aspect) + v * 0.8f + time * 0.02f;
        float[] offsetA = {0.0f, 0.8f, 1.1f};
        float[] offsetB = {0.3f, 0.4f, 0.1f};
        float[] offsetC = {0.1f, 0.7f, 1.1f};
        float horizon = (float) Math.exp(-28.0f * Math.pow(
                v - 0.5f - 0.05f * Math.sin(time * 0.48f), 2.0f));
        float band = 0.5f + 0.5f * (float) Math.cos(TAU * (v * 9.0f + u * 0.6f - time * 0.07f));
        float glow = horizon * (0.35f + 0.65f * band);
        float[] glowColor = {0.3f, 0.7f, 1.0f};
        float[] tintRgb = tintRgb(tint);
        float mixFactor = clamp01(tint.getAlpha() / 255.0f);
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            float palette = 0.3f
                    + 0.12f * (float) Math.cos(TAU * t + offsetA[i])
                    + 0.11f * (float) Math.cos(TAU * 3.1f * t + offsetB[i])
                    + 0.10f * (float) Math.cos(TAU * 5.1f * t + offsetC[i])
                    + 0.10f * (float) Math.cos(TAU * 17.1f * t + offsetB[i]);
            out[i] = clamp01((palette * (0.55f + 0.45f * glow) + glow * glow * glowColor[i])
                    * tintRgb[i] * mixFactor);
        }
        return out;
    }

    /** Pink-to-white gradient with streaks, shimmer, twinkle and a drifting sun. */
    private static float[] sampleEuabe(float u, float v, float time, float aspect, Color tint) {
        float x = (u - 0.5f) * aspect;
        float y = v - 0.5f;
        float streak = smoothstep(0.02f, 0.0f,
                Math.abs(fract(x * 20.0f + time * 0.1f) - 0.5f)) * 0.5f;
        float shimmer = smoothstep(0.85f, 1.0f,
                0.5f + 0.5f * (float) Math.sin((x + y) * 15.0f + time * 2.0f)) * 0.15f;
        float twinkle = (float) Math.pow(
                0.5f + 0.5f * (float) Math.sin((x * 10.0f + y * 12.0f) + time * 5.0f), 8.0f) * 0.25f;
        float sunX = 0.23f + 0.7f * fract(time * 0.05f) - 0.3f;
        float sunY = 0.83f - 0.2f;
        float sun = clamp01(1.0f - (float) Math.hypot(x - sunX, y - sunY) / 0.38f) * 0.85f;
        float fade = smoothstep(0.2f, -0.5f, y);
        float[] topColor = {1.0f, 0.35f, 0.6f};
        float[] bottomColor = {2.0f, 1.8f, 2.2f};
        float intensity = 0.35f + streak + shimmer + twinkle + sun;
        float[] tintRgb = tintRgb(tint);
        float mixFactor = clamp01(tint.getAlpha() / 255.0f);
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            out[i] = clamp01(mix(topColor[i], bottomColor[i], fade) * intensity
                    * tintRgb[i] * mixFactor);
        }
        return out;
    }

    /**
     * Swirling lines over the Background Color (Local) tint. The upstream shader samples the
     * previous framebuffer as its base colour; 1.20.1's main target has no readable colour
     * attachment at this injection point, so the opaque background setting supplies the base.
     */
    private static float[] sampleLocal(float u, float v, float time, float aspect,
                                       Color tint, Color background) {
        float x = (u - 0.5f) * aspect;
        float y = v - 0.5f;
        float radius = (float) Math.hypot(x, y);
        float angle = (float) Math.atan2(y, x);
        float swirl = (float) Math.sin(angle * 3.0f + radius * 18.0f - time * 3.0f);
        float line = (float) Math.pow(Math.max(0.0f, swirl), 10.0f);
        float luminance = clamp01(0.08f + 0.92f * line);
        float mixFactor = clamp01(tint.getAlpha() / 255.0f);
        float alpha = clamp01(luminance * mixFactor);
        float backgroundAlpha = background == null ? 1.0f : clamp01(background.getAlpha() / 255.0f);
        float baseRed = background == null ? 0.0f : background.getRed() / 255.0f * backgroundAlpha;
        float baseGreen = background == null ? 0.0f : background.getGreen() / 255.0f * backgroundAlpha;
        float baseBlue = background == null ? 0.0f : background.getBlue() / 255.0f * backgroundAlpha;
        float[] tintRgb = tintRgb(tint);
        float overlayRed = clamp01(tintRgb[0] * luminance * 1.4f);
        float overlayGreen = clamp01(tintRgb[1] * luminance * 1.4f + 0.12f * luminance);
        float overlayBlue = clamp01(tintRgb[2] * luminance * 1.4f + 0.2f * luminance);
        return new float[]{
                mix(baseRed, overlayRed, alpha),
                mix(baseGreen, overlayGreen, alpha),
                mix(baseBlue, overlayBlue, alpha)
        };
    }

    private static float[] tintRgb(Color tint) {
        return new float[]{tint.getRed() / 255.0f, tint.getGreen() / 255.0f, tint.getBlue() / 255.0f};
    }

    private static float clamp01(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    private static float fract(float value) {
        return value - (float) Math.floor(value);
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        if (edge0 == edge1) {
            return value >= edge1 ? 1.0f : 0.0f;
        }
        float t = clamp01((value - edge0) / (edge1 - edge0));
        return t * t * (3.0f - 2.0f * t);
    }

    private static int pack(float red, float green, float blue) {
        int r = Math.round(clamp01(red) * 255.0f);
        int g = Math.round(clamp01(green) * 255.0f);
        int b = Math.round(clamp01(blue) * 255.0f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
