package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.ClientBase;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Block Highlight to MC 1.20.1 / OpenZen.
 * <p>The original queued draw commands into the 26.2 Render3DScheduler; here the targeted block is
 * drawn directly in {@link RenderEvent} with camera-relative coordinates, as in the other ported
 * render modules. All six modes, their visibility rules, colours, line width and blur strength are
 * kept. The scheduler's world-space Gaussian blur does not exist in 1.20.1, so Blur is expressed as
 * four nested translucent shells (see the port report).</p>
 */
public class EpsilonBlockHighlight extends Module {

    public static EpsilonBlockHighlight INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode",
            "Both", "BothSide", "Fill", "FilledSide", "Outline", "OutlinedSide")
            .withDefault("Outline");
    private final ColorSetting sideColor = new ColorSetting("Color", new Color(255, 255, 255, 100),
            () -> this.modeIs("Both", "BothSide", "Fill", "FilledSide"));
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(255, 255, 255, 255),
            () -> this.modeIs("Both", "BothSide", "Outline", "OutlinedSide"));
    private final NumberSetting lineWidth = new NumberSetting("Line Width", 2.0, 0.0, 5.0, 0.5);
    private final BooleanSetting blur = new BooleanSetting("Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5.0, 0.0, 16.0, 0.5,
            () -> this.blur.getValue() && this.modeIs("Both", "BothSide", "Fill"));

    public EpsilonBlockHighlight() {
        super("Block Highlight", Category.RENDER);
        INSTANCE = this;
    }

    private boolean modeIs(String... modes) {
        for (String candidate : modes) {
            if (this.mode.is(candidate)) {
                return true;
            }
        }
        return false;
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null || mc.gameRenderer == null || mc.hitResult == null) {
            return;
        }
        HitResult hitResult = mc.hitResult;
        if (hitResult.getType() != HitResult.Type.BLOCK || !(hitResult instanceof BlockHitResult blockHit)) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera == null) {
            return;
        }

        Vec3 cameraPos = camera.getPosition();
        AABB box = new AABB(blockHit.getBlockPos()).move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        Direction side = blockHit.getDirection();
        float thickness = this.lineWidth.getValue().floatValue();
        PoseStack poseStack = event.poseStack();

        // Snapshot every state this pass mutates so a mid-frame failure cannot
        // leave the renderer in a broken state for subsequent frames.
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        try {
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            if (this.mode.is("Both")) {
                this.drawBlur(poseStack, box);
                drawFilled(poseStack, box, this.sideColor.getValue());
                drawOutline(poseStack, box, this.lineColor.getValue(), thickness);
            } else if (this.mode.is("BothSide")) {
                this.drawBlur(poseStack, box);
                drawFilledSide(poseStack, box, side, this.sideColor.getValue());
                drawOutlineSide(poseStack, box, side, this.lineColor.getValue(), thickness);
            } else if (this.mode.is("Fill")) {
                this.drawBlur(poseStack, box);
                drawFilled(poseStack, box, this.sideColor.getValue());
            } else if (this.mode.is("FilledSide")) {
                drawFilledSide(poseStack, box, side, this.sideColor.getValue());
            } else if (this.mode.is("Outline")) {
                drawOutline(poseStack, box, this.lineColor.getValue(), thickness);
            } else if (this.mode.is("OutlinedSide")) {
                drawOutlineSide(poseStack, box, side, this.lineColor.getValue(), thickness);
            }
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            RenderSystem.setShaderColor(
                    prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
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
        }
    }

    private void drawBlur(PoseStack poseStack, AABB box) {
        if (!this.blur.getValue()) {
            return;
        }
        Color side = this.sideColor.getValue();
        double radius = Math.max(0.0, this.blurStrength.getValue().doubleValue() * 0.015);
        if (radius <= 0.0) {
            return;
        }
        for (int layer = 0; layer < EpsilonHalo.LAYERS; layer++) {
            double expand = radius * EpsilonHalo.radiusFactor(layer);
            if (expand <= 0.0) {
                continue;
            }
            drawFilled(poseStack, box.expandTowards(expand, expand, expand),
                    EpsilonHalo.color(side, layer));
        }
    }

    private static void drawFilled(PoseStack poseStack, AABB box, Color color) {
        RenderUtil.drawFilledColoredBox(box, poseStack, color, color);
    }

    private static void drawOutline(PoseStack poseStack, AABB box, Color color, float thickness) {
        EpsilonRenderLines.boxOutline(poseStack, box, color, thickness);
    }

    private static void drawFilledSide(PoseStack poseStack, AABB box, Direction side, Color color) {
        EpsilonRenderLines.faceFill(poseStack, box, side, color);
    }

    private static void drawOutlineSide(PoseStack poseStack, AABB box, Direction side, Color color,
                                        float thickness) {
        EpsilonRenderLines.faceOutline(poseStack, box, side, color, thickness);
    }
}

/**
 * 1.20.1 clamps {@code glLineWidth} to one pixel on core profiles. Epsilon's line pipeline
 * expands each segment in screen space by its pixel width, so the same is done here with
 * camera-facing quads. Segments arrive in the supplied pose's local coordinates and are expanded
 * in view space, which also works for poses carrying extra model transforms.
 */
final class EpsilonRenderLines {
    private static final int[][] BOX_EDGES = {
            {0, 1}, {1, 2}, {2, 3}, {3, 0},
            {4, 5}, {5, 6}, {6, 7}, {7, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };
    private static final int[][] FACE_EDGES = {{0, 1}, {1, 2}, {2, 3}, {3, 0}};
    private static final Matrix4f IDENTITY = new Matrix4f();

    private EpsilonRenderLines() {
    }

    static void boxOutline(PoseStack poseStack, AABB box, Color color, float width) {
        if (box == null || !Float.isFinite(width) || width <= 0.0f) {
            return;
        }
        float[] corners = corners(box);
        float[] segments = new float[BOX_EDGES.length * 6];
        int index = 0;
        for (int[] edge : BOX_EDGES) {
            index = copyPoint(segments, index, corners, edge[0] * 3);
            index = copyPoint(segments, index, corners, edge[1] * 3);
        }
        drawSegments(poseStack, segments, color, width);
    }

    static void faceOutline(PoseStack poseStack, AABB box, Direction side, Color color, float width) {
        if (box == null || side == null || !Float.isFinite(width) || width <= 0.0f) {
            return;
        }
        float[] corners = faceCorners(box, side);
        float[] segments = new float[FACE_EDGES.length * 6];
        int index = 0;
        for (int[] edge : FACE_EDGES) {
            index = copyPoint(segments, index, corners, edge[0] * 3);
            index = copyPoint(segments, index, corners, edge[1] * 3);
        }
        drawSegments(poseStack, segments, color, width);
    }

    static void faceFill(PoseStack poseStack, AABB box, Direction side, Color color) {
        if (box != null && side != null) {
            drawQuads(poseStack, faceCorners(box, side), 12, color);
        }
    }

    static void path(PoseStack poseStack, List<Vec3> points, int start, Color color, float width) {
        if (points == null || !Float.isFinite(width) || width <= 0.0f) {
            return;
        }
        int count = points.size() - start - 1;
        if (count <= 0) {
            return;
        }
        float[] segments = new float[count * 6];
        int index = 0;
        for (int i = start + 1; i < points.size(); i++) {
            Vec3 from = points.get(i - 1);
            Vec3 to = points.get(i);
            segments[index++] = (float) from.x;
            segments[index++] = (float) from.y;
            segments[index++] = (float) from.z;
            segments[index++] = (float) to.x;
            segments[index++] = (float) to.y;
            segments[index++] = (float) to.z;
        }
        drawSegments(poseStack, segments, color, width);
    }

    private static int copyPoint(float[] target, int index, float[] source, int from) {
        target[index] = source[from];
        target[index + 1] = source[from + 1];
        target[index + 2] = source[from + 2];
        return index + 3;
    }

    private static void drawSegments(PoseStack poseStack, float[] segments, Color color, float width) {
        drawSegments(poseStack, segments, color, null, width);
    }

    /** Arbitrary segments in pose-local coordinates, expanded to the requested screen-space width. */
    static void segments(PoseStack poseStack, float[] points, Color color, float width) {
        if (points == null || points.length < 6 || color == null || color.getAlpha() == 0
                || !Float.isFinite(width) || width <= 0.0f) {
            return;
        }
        drawSegments(poseStack, points, color, null, width);
    }

    /** As above, with one colour per segment endpoint (two colours per six-point segment). */
    static void gradientSegments(PoseStack poseStack, float[] points, Color[] endpointColors, float width) {
        if (points == null || points.length < 6 || endpointColors == null
                || endpointColors.length * 3 < points.length
                || !Float.isFinite(width) || width <= 0.0f) {
            return;
        }
        drawSegments(poseStack, points, null, endpointColors, width);
    }

    private static void drawSegments(PoseStack poseStack, float[] segments, Color color,
                                     Color[] endpointColors, float width) {
        if (poseStack == null || ClientBase.mc == null || ClientBase.mc.gameRenderer == null) {
            return;
        }
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        if (projection == null) {
            return;
        }
        float m11 = projection.m11();
        if (!Float.isFinite(m11) || m11 <= 0.0f) {
            m11 = 1.0f;
        }
        float scale = Math.max(0.0f, width) / (m11 * Math.max(1, ClientBase.mc.getWindow().getScreenHeight()));
        float[] quads = new float[(segments.length / 6) * 12];
        Color[] quadColors = endpointColors == null ? null : new Color[(segments.length / 6) * 4];
        Matrix4f view = poseStack.last().pose();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        int written = 0;
        int colorIndex = 0;
        for (int i = 0; i + 5 < segments.length; i += 6) {
            Color start = null;
            Color end = null;
            if (endpointColors != null) {
                int colorOffset = (i / 6) * 2;
                start = endpointColors[colorOffset];
                end = endpointColors[colorOffset + 1];
                if (start == null || end == null) {
                    continue;
                }
            }
            view.transformPosition(segments[i], segments[i + 1], segments[i + 2], from);
            view.transformPosition(segments[i + 3], segments[i + 4], segments[i + 5], to);
            float dx = to.x - from.x;
            float dy = to.y - from.y;
            float lengthSquared = dx * dx + dy * dy;
            if (lengthSquared < 1.0E-10f) {
                continue;
            }
            float inverse = 1.0f / (float) Math.sqrt(lengthSquared);
            float px = -dy * inverse;
            float py = dx * inverse;
            float halfA = scale * Math.max(0.05f, -from.z);
            float halfB = scale * Math.max(0.05f, -to.z);
            quads[written++] = from.x + px * halfA;
            quads[written++] = from.y + py * halfA;
            quads[written++] = from.z;
            quads[written++] = to.x + px * halfB;
            quads[written++] = to.y + py * halfB;
            quads[written++] = to.z;
            quads[written++] = to.x - px * halfB;
            quads[written++] = to.y - py * halfB;
            quads[written++] = to.z;
            quads[written++] = from.x - px * halfA;
            quads[written++] = from.y - py * halfA;
            quads[written++] = from.z;
            if (quadColors != null) {
                quadColors[colorIndex++] = start;
                quadColors[colorIndex++] = end;
                quadColors[colorIndex++] = end;
                quadColors[colorIndex++] = start;
            }
        }
        if (written > 0) {
            drawQuads(IDENTITY, quads, written, color, quadColors);
        }
    }

    private static void drawQuads(PoseStack poseStack, float[] vertices, int count, Color color) {
        drawQuads(poseStack.last().pose(), vertices, count, color, null);
    }

    private static void drawQuads(Matrix4f matrix, float[] vertices, int count, Color color,
                                  Color[] colors) {
        if (count < 12 || (color == null && colors == null)) {
            return;
        }
        if (colors == null) {
            if (color.getAlpha() == 0) {
                return;
            }
        } else {
            boolean visible = false;
            for (int quad = 0; quad < count / 12 && !visible; quad++) {
                for (int vertex = 0; vertex < 4; vertex++) {
                    Color vertexColor = colors[quad * 4 + vertex];
                    if (vertexColor != null && vertexColor.getAlpha() > 0) {
                        visible = true;
                        break;
                    }
                }
            }
            if (!visible) {
                return;
            }
        }
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();
        try {
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            for (int quad = 0; quad < count / 12; quad++) {
                int offset = quad * 12;
                if (colors == null) {
                    emit(builder, matrix, vertices, offset, color);
                    emit(builder, matrix, vertices, offset + 3, color);
                    emit(builder, matrix, vertices, offset + 6, color);
                    emit(builder, matrix, vertices, offset + 9, color);
                } else {
                    emit(builder, matrix, vertices, offset, colors[quad * 4]);
                    emit(builder, matrix, vertices, offset + 3, colors[quad * 4 + 1]);
                    emit(builder, matrix, vertices, offset + 6, colors[quad * 4 + 2]);
                    emit(builder, matrix, vertices, offset + 9, colors[quad * 4 + 3]);
                }
            }
            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1],
                    prevShaderColor[2], prevShaderColor[3]);
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
        }
    }

    private static void emit(BufferBuilder builder, Matrix4f matrix, float[] vertices, int offset,
                             Color color) {
        builder.vertex(matrix, vertices[offset], vertices[offset + 1], vertices[offset + 2])
                .color(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha()).endVertex();
    }

    private static float[] corners(AABB box) {
        float minX = (float) box.minX;
        float minY = (float) box.minY;
        float minZ = (float) box.minZ;
        float maxX = (float) box.maxX;
        float maxY = (float) box.maxY;
        float maxZ = (float) box.maxZ;
        return new float[]{
                minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ,
                minX, maxY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, minX, maxY, maxZ
        };
    }

    private static float[] faceCorners(AABB box, Direction side) {
        float minX = (float) box.minX;
        float minY = (float) box.minY;
        float minZ = (float) box.minZ;
        float maxX = (float) box.maxX;
        float maxY = (float) box.maxY;
        float maxZ = (float) box.maxZ;
        boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        return switch (side.getAxis()) {
            case X -> {
                float x = positive ? maxX : minX;
                yield new float[]{x, minY, minZ, x, minY, maxZ, x, maxY, maxZ, x, maxY, minZ};
            }
            case Y -> {
                float y = positive ? maxY : minY;
                yield new float[]{minX, y, minZ, maxX, y, minZ, maxX, y, maxZ, minX, y, maxZ};
            }
            case Z -> {
                float z = positive ? maxZ : minZ;
                yield new float[]{minX, minY, z, maxX, minY, z, maxX, maxY, z, minX, maxY, z};
            }
        };
    }
}

/** Approximates the 26.2 world-space Gaussian blur with nested translucent shells. */
final class EpsilonHalo {
    static final int LAYERS = 4;
    private static final double[] RADIUS_FACTORS = {1.0, 0.72, 0.44, 0.18};
    private static final double[] ALPHA_FACTORS = {0.15, 0.22, 0.28, 0.35};

    private EpsilonHalo() {
    }

    static double radiusFactor(int layer) {
        return RADIUS_FACTORS[Mth.clamp(layer, 0, LAYERS - 1)];
    }

    static Color color(Color side, int layer) {
        int alpha = (int) Math.round(side.getAlpha() / 3.0
                * ALPHA_FACTORS[Mth.clamp(layer, 0, LAYERS - 1)]);
        return new Color(side.getRed(), side.getGreen(), side.getBlue(), Mth.clamp(alpha, 1, 255));
    }
}
