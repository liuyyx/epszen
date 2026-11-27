package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.Color;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL33;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.AfterRender3DEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;
import shit.zen.settings.impl.ModeSetting;

/**
 * Port of Epsilon's Filter module to MC 1.20.1 / OpenZen.
 *
 * <p>The original renders {@code filter.fsh} into the main render target: it
 * samples the scene and outputs {@code mix(scene.rgb, tint.rgb, tint.a)}. A
 * translucent full-screen quad with the same ARGB tint and the same
 * {@code SRC_ALPHA / ONE_MINUS_SRC_ALPHA} blending produces the identical
 * result without the WebGPU/Lumin shader pipeline absent in 1.20.1.</p>
 *
 * <p>Upstream applies the tint in {@code AfterRender3D}, before the HUD. The
 * port posts {@link AfterRender3DEvent} at the GUI-projection boundary in
 * {@code GameRenderer.render}, so the HUD is drawn afterwards and is no longer
 * tinted. All GL state changed by the quad draw is restored before that HUD
 * pass begins.</p>
 *
 * <p>The LightMap mode of the original only published state consumed by a
 * dedicated {@code Lightmap} mixin. OpenZen has no such patch/event, so the
 * mode and its accessors are preserved but no lightmap texture write is
 * performed.</p>
 */
public class EpsilonFilter extends Module {

    public static EpsilonFilter INSTANCE;

    private static final String MODE_SHADER = "Shader";
    private static final String MODE_LIGHTMAP = "LightMap";

    public final ModeSetting mode = new ModeSetting("Mode", MODE_SHADER, MODE_LIGHTMAP)
            .withDefault(MODE_SHADER);

    /**
     * Epsilon's {@code colorSetting("Base Color", new Color(70, 70, 150, 50), true)}.
     * The shared adapter persists the packed ARGB value in ValuesConfig.
     */
    public final ColorSetting baseColor = new ColorSetting("Base Color", new Color(70, 70, 150, 50));

    public EpsilonFilter() {
        super("Filter", Category.RENDER);
        INSTANCE = this;
    }

    /** Mirrors the original accessor used by the lightmap hook. */
    public boolean isLightMapMode() {
        return this.isEnabled() && this.mode.is(MODE_LIGHTMAP);
    }

    /** Mirrors the original accessor used by the lightmap hook. */
    public Color getLightMapColor() {
        Color color = this.baseColor.getValue();
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), 255);
    }

    @EventTarget(EventPriority.LOW)
    public void onAfterRender3D(AfterRender3DEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!this.mode.is(MODE_SHADER)) {
            return;
        }
        Color color = this.baseColor.getValue();
        if (color == null) {
            return;
        }
        int alpha = Math.max(0, Math.min(255, color.getAlpha()));
        if (alpha == 0) {
            return;
        }
        // Preserve the setting's exact ARGB: mix(scene.rgb, tint.rgb, tint.a).
        int argb = alpha << 24 | color.getRed() << 16 | color.getGreen() << 8 | color.getBlue();
        float width = Math.max(0.0f, (float) mc.getWindow().getGuiScaledWidth());
        float height = Math.max(0.0f, (float) mc.getWindow().getGuiScaledHeight());

        GlState state = GlState.capture();
        try {
            Renderer.render(event.guiGraphics(), drawContext -> {
                try (Paint paint = new Paint()) {
                    paint.setColor(argb);
                    drawContext.drawRectXYWH(0.0f, 0.0f, width, height, paint);
                }
            });
        } finally {
            state.restore();
        }
    }

    /** Snapshot of every GL state the quad draw can touch, restored in finally. */
    private record GlState(boolean blend, boolean depthTest, boolean cull, boolean scissor,
                           int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                           int equationRgb, int equationAlpha, boolean depthMask,
                           boolean redMask, boolean greenMask, boolean blueMask, boolean alphaMask,
                           int activeTexture, int samplerBinding, int[] scissorBox, ShaderInstance shader) {
        static GlState capture() {
            ByteBuffer colorMask = ByteBuffer.allocate(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
            int[] scissorBox = new int[4];
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissorBox);
            return new GlState(
                    GL11.glIsEnabled(GL11.GL_BLEND),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    GL11.glIsEnabled(GL11.GL_CULL_FACE),
                    GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                    GL14.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL14.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL14.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL14.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL20.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                    GL20.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                    GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0,
                    colorMask.get(0) != 0, colorMask.get(1) != 0,
                    colorMask.get(2) != 0, colorMask.get(3) != 0,
                    GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE),
                    GL11.glGetInteger(GL33.GL_SAMPLER_BINDING),
                    scissorBox,
                    RenderSystem.getShader());
        }

        void restore() {
            RenderSystem.blendFuncSeparate(this.srcRgb, this.dstRgb, this.srcAlpha, this.dstAlpha);
            GL20.glBlendEquationSeparate(this.equationRgb, this.equationAlpha);
            RenderSystem.depthMask(this.depthMask);
            RenderSystem.colorMask(this.redMask, this.greenMask, this.blueMask, this.alphaMask);
            RenderSystem.activeTexture(this.activeTexture);
            GL33.glBindSampler(0, this.samplerBinding);
            if (this.blend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            if (this.depthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (this.cull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            if (this.scissor) {
                RenderSystem.enableScissor(this.scissorBox[0], this.scissorBox[1],
                        this.scissorBox[2], this.scissorBox[3]);
            } else {
                RenderSystem.disableScissor();
            }
            ShaderInstance previous = this.shader;
            if (previous != null) {
                RenderSystem.setShader(() -> previous);
            }
        }
    }
}
