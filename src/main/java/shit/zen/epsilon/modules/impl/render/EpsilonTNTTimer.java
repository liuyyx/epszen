package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.FontRenderer;
import shit.zen.render.Fonts;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.Vector2f;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.ProjectionUtil;

/**
 * Port of Epsilon's TNT Timer module.
 *
 * <p>Epsilon drew the danger/lethal rings and the translucent spheres with its
 * 26.2 {@code LuminImmediateRenderer} and custom render pipelines. Those do not
 * exist on 1.20.1, so the geometry is emitted here with the ordinary
 * {@code POSITION_COLOR} quad pipeline of the level renderer: rings and wire
 * lines become thin world-space bands, and the filled shells stay quadruple
 * patches. Depth testing is disabled to preserve Epsilon's always-on-top look.
 * The fuse label is projected during the world render (where the matrices are
 * valid) and drawn as a 2D HUD label on the following render pass.</p>
 */
public class EpsilonTNTTimer extends Module {

    public static EpsilonTNTTimer INSTANCE;

    public final NumberSetting dangerRadius = new NumberSetting("Danger Radius", 7.0, 0.5, 12.0, 0.1);
    public final NumberSetting lethalRadius = new NumberSetting("Lethal Radius", 4.0, 0.5, 12.0, 0.1);
    public final NumberSetting outerThickness = new NumberSetting("Outer Thickness", 0.12, 0.01, 1.0, 0.01);
    public final NumberSetting innerThickness = new NumberSetting("Inner Thickness", 0.16, 0.01, 1.0, 0.01);
    public final NumberSetting alpha = new NumberSetting("Alpha", 16, 16, 255, 1);
    public final NumberSetting segments = new NumberSetting("Segments", 360, 16, 360, 1);
    public final NumberSetting rings = new NumberSetting("Sphere Rings", 10, 2, 64, 1);
    public final BooleanSetting filledSphere = new BooleanSetting("Filled Sphere", true);
    public final BooleanSetting wireframeSphere = new BooleanSetting("Wireframe Sphere", false);
    public final BooleanSetting pulse = new BooleanSetting("Pulse Near Explosion", true);
    public final NumberSetting pulseThreshold = new NumberSetting("Pulse Threshold (s)", 2.0, 0.2, 10.0, 0.1);
    public final NumberSetting pulseAmplitude = new NumberSetting("Pulse Amplitude", 0.12, 0.0, 0.5, 0.01);
    public final NumberSetting pulseSpeed = new NumberSetting("Pulse Speed (Hz)", 2.0, 0.2, 8.0, 0.1);

    private static final int REFERENCE_PIXELS_PER_WORLD_UNIT = 20;

    private final FontRenderer font = Fonts.getRenderer("pingfang_sc_regular.ttf", 16.0f);
    private final List<TimerLabel> labels = new ArrayList<>();

    private record TimerLabel(String text, float x, float y, float scale) {
    }

    public EpsilonTNTTimer() {
        super("TNT Timer", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        this.labels.clear();
        super.onDisable();
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        ProjectionUtil.updateMatrices();
        this.labels.clear();

        float partial = event.partialTick();
        PoseStack poseStack = event.poseStack();
        Matrix4f matrix = poseStack.last().pose();
        var camera = mc.gameRenderer.getMainCamera().getPosition();
        int segmentCount = Mth.clamp(this.segments.getValue().intValue(), 16, 360);
        int ringCount = Mth.clamp(this.rings.getValue().intValue(), 2, 64);
        int alphaValue = Mth.clamp(this.alpha.getValue().intValue(), 0, 255);
        float lethalRadiusValue = Math.max(0.0f, this.lethalRadius.getValue().floatValue());
        float dangerRadiusValue = Math.max(0.0f, this.dangerRadius.getValue().floatValue());
        float innerThicknessValue = this.innerThickness.getValue().floatValue();
        float outerThicknessValue = this.outerThickness.getValue().floatValue();
        boolean drawFilled = this.filledSphere.getValue();
        boolean drawWire = this.wireframeSphere.getValue();

        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0;
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        ShaderInstance prevShader = RenderSystem.getShader();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

            for (Entity entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof PrimedTnt tnt)) {
                    continue;
                }
                int fuse = tnt.getFuse();
                float norm = Mth.clamp(fuse / 80.0f, 0.0f, 1.0f);
                int color = fuseColor(norm, alphaValue);
                float radius = Math.max(0.0f, dangerRadiusValue * pulseScale(fuse, partial));

                double worldX = Mth.lerp(partial, tnt.xOld, tnt.getX());
                double worldY = Mth.lerp(partial, tnt.yOld, tnt.getY());
                double worldZ = Mth.lerp(partial, tnt.zOld, tnt.getZ());
                double x = worldX - camera.x;
                double y = worldY - camera.y;
                double z = worldZ - camera.z;

                drawRing(builder, matrix, x, y + 0.01, z, lethalRadiusValue,
                        innerThicknessValue, segmentCount, components((alphaValue << 24) | 0xFF301F));
                drawRing(builder, matrix, x, y + 0.01, z, radius,
                        outerThicknessValue, segmentCount, components(color));

                double centerY = y + tnt.getBbHeight() * 0.5;
                if (drawFilled) {
                    drawSphere(builder, matrix, x, centerY, z, radius, ringCount, segmentCount, components(color));
                    drawSphere(builder, matrix, x, centerY, z, radius * 0.96f, ringCount, segmentCount,
                            components(withAlpha(color, Mth.clamp((int) (alphaValue * 0.6f), 0, 255))));
                    drawSphere(builder, matrix, x, centerY, z, radius * 0.92f, ringCount, segmentCount,
                            components(withAlpha(color, Mth.clamp((int) (alphaValue * 0.35f), 0, 255))));
                }
                if (drawWire) {
                    drawWireSphere(builder, matrix, x, centerY, z, radius, ringCount, segmentCount, components(color));
                }

                Vec3 anchor = new Vec3(worldX, worldY + tnt.getBbHeight() + 0.4, worldZ);
                Vector2f screen = ProjectionUtil.project(anchor.x, anchor.y, anchor.z);
                if (screen != null && Float.isFinite(screen.x) && Float.isFinite(screen.y)) {
                    String text = String.format(Locale.US, "%.1fs", Math.max(0, fuse) / 20.0f);
                    this.labels.add(new TimerLabel(text, screen.x, screen.y, labelScale(anchor, partial)));
                }
            }

            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            if (prevDepthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            RenderSystem.depthMask(prevDepthMask);
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            RenderSystem.setShader(() -> prevShader);
        }
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (this.labels.isEmpty()) {
            return;
        }
        Renderer.render(event.guiGraphics(), ctx -> {
            try (Paint paint = new Paint()) {
                paint.setColor(0xFFFFFFFF);
                for (TimerLabel label : this.labels) {
                    float width = this.font.getBounds(label.text()).getWidth();
                    float ascent = this.font.getMetrics().ascent();
                    ctx.save();
                    ctx.translate(label.x(), label.y());
                    ctx.scale(label.scale(), label.scale());
                    ctx.drawString(label.text(), -width * 0.5f, -ascent, this.font, paint);
                    ctx.restore();
                }
            }
        });
    }

    private float pulseScale(int fuse, float partial) {
        if (!this.pulse.getValue()) {
            return 1.0f;
        }
        float threshold = Math.max(this.pulseThreshold.getValue().floatValue(), 0.05f);
        float fade = Mth.clamp(1.0f - (fuse / 20.0f) / threshold, 0.0f, 1.0f);
        double phase = ((double) mc.level.getGameTime() + (double) partial) / 20.0
                * this.pulseSpeed.getValue().doubleValue() * Math.PI * 2.0;
        return 1.0f + (float) (Math.sin(phase) * this.pulseAmplitude.getValue().doubleValue() * (double) fade);
    }

    private static float labelScale(Vec3 anchor, float partialTick) {
        // Epsilon uses the camera's live FOV and view-space depth (WorldToScreen.calcScale).
        // The 1.20.1 camera exposes its orientation quaternion instead of a view matrix,
        // so rotate the camera-relative vector into view space the same way.
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        Vector3f viewSpace = new Vector3f(
                (float) (cameraPos.x - anchor.x),
                (float) (cameraPos.y - anchor.y),
                (float) (cameraPos.z - anchor.z));
        viewSpace.rotate(new Quaternionf(camera.rotation()).conjugate());
        float depth = viewSpace.z();
        if (!Float.isFinite(depth) || depth < GameRenderer.PROJECTION_Z_NEAR) {
            return 0.45f;
        }
        // m11 of a perspective projection is cot(fovY / 2), i.e. the live FOV scale.
        float projectionYScale = mc.gameRenderer.getProjectionMatrix(partialTick).m11();
        if (!Float.isFinite(projectionYScale) || projectionYScale <= 0.0f) {
            return 0.45f;
        }
        float perspective = mc.getWindow().getGuiScaledHeight() * projectionYScale
                / (2.0f * depth * REFERENCE_PIXELS_PER_WORLD_UNIT);
        return Float.isFinite(perspective) ? Math.max(0.45f, perspective * 0.7f) : 0.45f;
    }

    private static int fuseColor(float norm, int alpha) {
        int red = (alpha << 24) | 0xFF3B1F;
        int yellow = (alpha << 24) | 0xFFD400;
        int green = (alpha << 24) | 0x42FF66;
        return norm < 0.5f
                ? ColorUtil.interpolateColor(red, yellow, norm * 2.0)
                : ColorUtil.interpolateColor(yellow, green, (norm - 0.5) * 2.0);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Mth.clamp(alpha, 0, 255) << 24);
    }

    private static float[] components(int argb) {
        return new float[]{
                ColorUtil.getRed(argb) / 255.0f,
                ColorUtil.getGreen(argb) / 255.0f,
                ColorUtil.getBlue(argb) / 255.0f,
                ColorUtil.getAlpha(argb) / 255.0f
        };
    }

    private static void vertex(BufferBuilder out, Matrix4f matrix, float x, float y, float z, float[] color) {
        out.vertex(matrix, x, y, z).color(color[0], color[1], color[2], color[3]).endVertex();
    }

    private static void drawRing(BufferBuilder out, Matrix4f matrix, double x, double y, double z,
                                 float radius, float thickness, int segments, float[] color) {
        float half = Math.max(thickness, 0.001f) * 0.5f;
        float inner = Math.max(0.0f, radius - half);
        float outer = radius + half;
        for (int i = 0; i < segments; i++) {
            double a0 = i * Math.PI * 2.0 / segments;
            double a1 = (i + 1) * Math.PI * 2.0 / segments;
            float c0 = (float) Math.cos(a0);
            float s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1);
            float s1 = (float) Math.sin(a1);
            vertex(out, matrix, (float) (x + c0 * inner), (float) y, (float) (z + s0 * inner), color);
            vertex(out, matrix, (float) (x + c0 * outer), (float) y, (float) (z + s0 * outer), color);
            vertex(out, matrix, (float) (x + c1 * outer), (float) y, (float) (z + s1 * outer), color);
            vertex(out, matrix, (float) (x + c1 * inner), (float) y, (float) (z + s1 * inner), color);
        }
    }

    private static void drawSphere(BufferBuilder out, Matrix4f matrix, double x, double y, double z,
                                   float radius, int rings, int segments, float[] color) {
        for (int r = 0; r < rings; r++) {
            double p0 = Math.PI * r / rings - Math.PI / 2.0;
            double p1 = Math.PI * (r + 1) / rings - Math.PI / 2.0;
            float cp0 = (float) Math.cos(p0);
            float cp1 = (float) Math.cos(p1);
            float y0 = (float) (y + radius * Math.sin(p0));
            float y1 = (float) (y + radius * Math.sin(p1));
            for (int s = 0; s < segments; s++) {
                double a0 = Math.PI * 2.0 * s / segments;
                double a1 = Math.PI * 2.0 * (s + 1) / segments;
                float c0 = (float) Math.cos(a0);
                float s0 = (float) Math.sin(a0);
                float c1 = (float) Math.cos(a1);
                float s1 = (float) Math.sin(a1);
                vertex(out, matrix, (float) (x + radius * cp0 * c0), y0, (float) (z + radius * cp0 * s0), color);
                vertex(out, matrix, (float) (x + radius * cp0 * c1), y0, (float) (z + radius * cp0 * s1), color);
                vertex(out, matrix, (float) (x + radius * cp1 * c1), y1, (float) (z + radius * cp1 * s1), color);
                vertex(out, matrix, (float) (x + radius * cp1 * c0), y1, (float) (z + radius * cp1 * s0), color);
            }
        }
    }

    private static void drawWireSphere(BufferBuilder out, Matrix4f matrix, double x, double y, double z,
                                       float radius, int rings, int segments, float[] color) {
        for (int r = 1; r < rings; r++) {
            double p = Math.PI * r / rings - Math.PI / 2.0;
            float latitudeRadius = (float) (Math.cos(p) * radius);
            drawRing(out, matrix, x, y + Math.sin(p) * radius, z, latitudeRadius, 0.02f, segments, color);
        }
        float halfWidth = 0.01f;
        for (int s = 0; s < segments; s++) {
            double a = Math.PI * 2.0 * s / segments;
            float c = (float) Math.cos(a);
            float sn = (float) Math.sin(a);
            float px = -sn * halfWidth;
            float pz = c * halfWidth;
            float bx = (float) x + c * radius;
            float bz = (float) z + sn * radius;
            vertex(out, matrix, bx + px, (float) (y - radius), bz + pz, color);
            vertex(out, matrix, bx - px, (float) (y - radius), bz - pz, color);
            vertex(out, matrix, bx - px, (float) (y + radius), bz - pz, color);
            vertex(out, matrix, bx + px, (float) (y + radius), bz + pz, color);
        }
    }
}
