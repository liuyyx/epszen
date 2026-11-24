package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * Renders End Crystals as a translucent, wireframe "chams" overlay.
 *
 * <p>The original module captured the crystal model through Epsilon's 26.2 submit-node storage and
 * replayed its quads with ALWAYS_PASS pipelines. On 1.20.1 the entity renderer is driven with a
 * capturing {@link VertexConsumer} instead: every four captured model vertices form one quad, which
 * is drawn as a translucent side and as four glowing edges.
 */
public class EpsilonCrystalChams extends Module {

    public static EpsilonCrystalChams INSTANCE;

    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(160, 120, 255, 70));
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(230, 220, 255, 220));
    private final NumberSetting scale = new NumberSetting("Scale", 1.0, 0.1, 3.0, 0.05);
    private final NumberSetting lineWidth = new NumberSetting("Line Width", 2.0, 0.5, 5.0, 0.5);

    private final List<float[]> capturedQuads = new ArrayList<>();
    private final QuadCaptureConsumer captureConsumer = new QuadCaptureConsumer(this.capturedQuads);
    private final MultiBufferSource captureSource = renderType -> this.captureConsumer;

    public EpsilonCrystalChams() {
        super("Crystal Chams", Category.RENDER);
        INSTANCE = this;
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null || mc.getEntityRenderDispatcher().camera == null) {
            return;
        }

        this.capturedQuads.clear();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof EndCrystal crystal)) {
                continue;
            }
            this.captureCrystal(crystal, event.partialTick());
        }
        if (this.capturedQuads.isEmpty()) {
            return;
        }
        this.drawQuads(event.poseStack().last().pose());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void captureCrystal(EndCrystal crystal, float partialTick) {
        EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(crystal);
        if (renderer == null) {
            return;
        }

        Vec3 camera = mc.getEntityRenderDispatcher().camera.getPosition();
        Vec3 renderOffset = renderer.getRenderOffset(crystal, partialTick);
        double x = Mth.lerp((double) partialTick, crystal.xOld, crystal.getX()) + renderOffset.x - camera.x;
        double y = Mth.lerp((double) partialTick, crystal.yOld, crystal.getY()) + renderOffset.y - camera.y;
        double z = Mth.lerp((double) partialTick, crystal.zOld, crystal.getZ()) + renderOffset.z - camera.z;

        PoseStack modelStack = new PoseStack();
        modelStack.translate(x, y, z);
        float modelScale = this.scale.getValue().floatValue();
        modelStack.scale(modelScale, modelScale, modelScale);

        this.captureConsumer.reset();
        renderer.render(crystal, crystal.getYRot(), partialTick, modelStack, this.captureSource,
                renderer.getPackedLightCoords(crystal, partialTick));
    }

    private void drawQuads(Matrix4f drawMatrix) {
        Color side = this.sideColor.getValue();
        Color line = this.lineColor.getValue();

        // Snapshot every state this pass mutates so a mid-frame failure cannot
        // leave the renderer in a broken state for subsequent frames.
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float prevShaderLineWidth = RenderSystem.getShaderLineWidth();
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (float[] quad : this.capturedQuads) {
                for (int vertex = 0; vertex < 4; vertex++) {
                    int offset = vertex * 3;
                    builder.vertex(drawMatrix, quad[offset], quad[offset + 1], quad[offset + 2])
                            .color(side.getRed(), side.getGreen(), side.getBlue(), side.getAlpha())
                            .endVertex();
                }
            }
            BufferUploader.drawWithShader(builder.end());

            RenderSystem.lineWidth(this.lineWidth.getValue().floatValue());
            builder.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR);
            for (float[] quad : this.capturedQuads) {
                for (int edge = 0; edge < 4; edge++) {
                    int from = edge * 3;
                    int to = ((edge + 1) % 4) * 3;
                    builder.vertex(drawMatrix, quad[from], quad[from + 1], quad[from + 2])
                            .color(line.getRed(), line.getGreen(), line.getBlue(), line.getAlpha())
                            .endVertex();
                    builder.vertex(drawMatrix, quad[to], quad[to + 1], quad[to + 2])
                            .color(line.getRed(), line.getGreen(), line.getBlue(), line.getAlpha())
                            .endVertex();
                }
            }
            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            if (prevDepthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            RenderSystem.setShaderColor(
                    prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.lineWidth(prevShaderLineWidth);
        }
    }

    /** Collects the four corners of every model quad emitted by the crystal renderer. */
    private static final class QuadCaptureConsumer implements VertexConsumer {

        private final List<float[]> quads;
        private final float[] xs = new float[4];
        private final float[] ys = new float[4];
        private final float[] zs = new float[4];
        private int index;

        private QuadCaptureConsumer(List<float[]> quads) {
            this.quads = quads;
        }

        private void reset() {
            this.index = 0;
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            this.xs[this.index] = (float) x;
            this.ys[this.index] = (float) y;
            this.zs[this.index] = (float) z;
            this.index++;
            if (this.index == 4) {
                this.quads.add(new float[]{
                        this.xs[0], this.ys[0], this.zs[0],
                        this.xs[1], this.ys[1], this.zs[1],
                        this.xs[2], this.ys[2], this.zs[2],
                        this.xs[3], this.ys[3], this.zs[3]
                });
                this.index = 0;
            }
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        @Override
        public void endVertex() {
            // Vertices are grouped by vertex() calls; the model's own endVertex() adds nothing.
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            // The capture ignores source colours and uses the module's settings instead.
        }

        @Override
        public void unsetDefaultColor() {
            // The capture ignores source colours and uses the module's settings instead.
        }
    }
}
