package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.awt.Color;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Hat module to MC 1.20.1.
 *
 * <p>Epsilon built two custom 26.2 {@code RenderPipeline}s (a triangle fan cone
 * and a thick-line outline) through {@code LuminImmediateRenderer}. Those APIs
 * do not exist here, so the same geometry is emitted with the 1.20.1 immediate
 * mode ({@link Tesselator} / {@link BufferUploader}) using the position-colour
 * shader, in the camera-relative pose stack supplied by {@link RenderEvent}.
 * Depth testing is disabled to reproduce Epsilon's always-visible depth
 * comparison, and blending keeps the translucent cone.</p>
 *
 * <p>The two Epsilon {@code ColorSetting}s use the shared adapter, keeping their
 * original names, defaults and Fade-mode visibility while persisting packed ARGB
 * values through ValuesConfig.</p>
 */
public class EpsilonHat extends Module {

    public static EpsilonHat INSTANCE;

    public final ModeSetting mode = new ModeSetting("Mode", "Astolfo", "Sexy", "Fade").withDefault("Sexy");
    public final NumberSetting points = new NumberSetting("Points", 30, 3, 180, 1);
    public final NumberSetting size = new NumberSetting("Size", 0.5, 0.1, 3.0, 0.1);
    public final NumberSetting offset = new NumberSetting("Offset", 2000.0, 0.0, 5000.0, 100.0);
    public final ColorSetting color = new ColorSetting("Color", new Color(255, 255, 255), () -> mode.is("Fade"));
    public final ColorSetting secondColor = new ColorSetting("Second Color", new Color(0, 0, 0), () -> mode.is("Fade"));
    public final BooleanSetting onlyThirdPerson = new BooleanSetting("Only Third Person", true);

    private final double[][] positions = new double[181][2];
    private int lastPoints;
    private double lastSize;

    public EpsilonHat() {
        super("Hat", Category.RENDER);
        INSTANCE = this;
    }

    @EventTarget
    public void onRender3D(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (this.lastSize != this.size.getValue().doubleValue() || this.lastPoints != this.points.getValue().intValue()) {
            this.lastSize = this.size.getValue().doubleValue();
            this.lastPoints = this.points.getValue().intValue();
            this.computeChineseHatPoints(this.lastPoints, this.lastSize);
        }
        this.drawHat(event.poseStack(), mc.player, event.partialTick());
    }

    private void computeChineseHatPoints(int points, double radius) {
        for (int i = 0; i <= points; i++) {
            this.positions[i][0] = radius * StrictMath.cos(i * Math.PI * 2 / points);
            this.positions[i][1] = radius * StrictMath.sin(i * Math.PI * 2 / points);
        }
    }

    public void drawHat(PoseStack stack, Player player, float partialTick) {
        if (player == mc.player && mc.options.getCameraType().isFirstPerson() && this.onlyThirdPerson.getValue()) {
            return;
        }

        int pointCount = this.points.getValue().intValue();
        double radius = Math.max(0.0, this.size.getValue().doubleValue());
        double offsetValue = this.offset.getValue().doubleValue();

        Color[] colors = new Color[181];
        Color[] colorMode = this.getColorMode();
        for (int i = 0; i < colors.length; ++i) {
            colors[i] = this.fadeBetween(colorMode, offsetValue, (double) i * (offsetValue / pointCount));
        }

        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        double x = Mth.lerp(partialTick, player.xOld, player.getX()) - camera.x;
        double y = Mth.lerp(partialTick, player.yOld, player.getY()) - camera.y;
        double z = Mth.lerp(partialTick, player.zOld, player.getZ()) - camera.z;

        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0;
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        stack.pushPose();
        try {
            stack.translate(x, y + 1.9, z);

            if (player.isCrouching()) {
                stack.translate(0, -0.2, 0);
            }

            float yaw = Mth.lerp(partialTick, player.yHeadRotO, player.yHeadRot);
            stack.mulPose(Axis.YN.rotationDegrees(yaw));

            float pitch = Mth.lerp(partialTick, player.xRotO, player.getXRot());
            stack.mulPose(Axis.XP.rotationDegrees(pitch / 3.0f));
            stack.translate(0, 0, pitch / 270.0);

            Matrix4f matrix = stack.last().pose();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);

            float[] outlineSegments = new float[pointCount * 6];
            Color[] endpointColors = new Color[pointCount * 2];
            for (int i = 0; i < pointCount; i++) {
                int next = (i + 1) % pointCount;
                double[] p1 = this.positions[i];
                double[] p2 = this.positions[next];
                int offset = i * 6;
                outlineSegments[offset] = (float) p1[0];
                outlineSegments[offset + 1] = 0.0f;
                outlineSegments[offset + 2] = (float) p1[1];
                outlineSegments[offset + 3] = (float) p2[0];
                outlineSegments[offset + 4] = 0.0f;
                outlineSegments[offset + 5] = (float) p2[1];
                endpointColors[i * 2] = this.withAlpha(colors[i], 255);
                endpointColors[i * 2 + 1] = this.withAlpha(colors[next], 255);
            }
            EpsilonRenderLines.gradientSegments(stack, outlineSegments, endpointColors, 2.0f);

            builder.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
            builder.vertex(matrix, 0.0f, (float) Math.max(0.0, radius / 2), 0.0f)
                    .color(new Color(255, 255, 255, 128).getRGB()).endVertex();
            for (int i = 0; i <= pointCount; i++) {
                double[] pos = this.positions[i % pointCount];
                Color clr = colors[i % colors.length];
                builder.vertex(matrix, (float) pos[0], 0.0f, (float) pos[1])
                        .color(this.withAlpha(clr, 128).getRGB()).endVertex();
            }
            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.depthMask(prevDepthMask);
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
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            stack.popPose();
        }
    }

    private Color withAlpha(Color source, int alpha) {
        return new Color(source.getRed(), source.getGreen(), source.getBlue(), Mth.clamp(alpha, 0, 255));
    }

    private Color[] getColorMode() {
        if (this.mode.is("Astolfo")) {
            return new Color[]{
                    new Color(252, 106, 140), new Color(252, 106, 213),
                    new Color(218, 106, 252), new Color(145, 106, 252),
                    new Color(106, 140, 252), new Color(106, 213, 252),
                    new Color(106, 213, 252), new Color(106, 140, 252),
                    new Color(145, 106, 252), new Color(218, 106, 252),
                    new Color(252, 106, 213), new Color(252, 106, 140)
            };
        }
        if (this.mode.is("Fade")) {
            Color first = this.color.getValue();
            Color second = this.secondColor.getValue();
            return new Color[]{first, second, first};
        }
        return new Color[]{
                new Color(255, 150, 255), new Color(255, 132, 199),
                new Color(211, 101, 187), new Color(160, 80, 158),
                new Color(120, 63, 160), new Color(123, 65, 168),
                new Color(104, 52, 152), new Color(142, 74, 175),
                new Color(160, 83, 179), new Color(255, 110, 189),
                new Color(255, 150, 255)
        };
    }

    public Color fadeBetween(Color[] table, double speed, double offset) {
        return this.fadeBetween(table, (System.currentTimeMillis() + offset) % speed / speed);
    }

    public Color fadeBetween(Color[] table, double progress) {
        int i = table.length;
        if (progress == 1.0) {
            return table[0];
        }
        if (progress == 0.0) {
            return table[i - 1];
        }
        double max = Math.max(0.0, (1.0 - progress) * (i - 1));
        int min = (int) max;
        return this.fadeBetween(table[min], table[min + 1], max - min);
    }

    public Color fadeBetween(Color start, Color end, double progress) {
        if (progress > 1.0) {
            progress = 1.0 - progress % 1.0;
        }
        return this.gradient(start, end, progress);
    }

    public Color gradient(Color start, Color end, double progress) {
        double invert = 1.0 - progress;
        return new Color(
                (int) (start.getRed() * invert + end.getRed() * progress),
                (int) (start.getGreen() * invert + end.getGreen() * progress),
                (int) (start.getBlue() * invert + end.getBlue() * progress),
                (int) (start.getAlpha() * invert + end.getAlpha() * progress)
        );
    }
}
