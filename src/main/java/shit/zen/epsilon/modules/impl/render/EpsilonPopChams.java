package shit.zen.epsilon.modules.impl.render;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.WalkAnimationState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Pop Chams module.
 *
 * <p>The source spawned a detached {@code RemotePlayer} for every totem pop and replayed its
 * model through a Lumin pipeline with ALWAYS_PASS depth and no culling. 1.20.1 has no submit-node
 * API, so the model is drawn through a capturing {@link VertexConsumer} instead (the same approach
 * as {@link EpsilonCrystalChams}); every four captured vertices form one quad, drawn as a
 * translucent side plus four glowing edges with depth testing and culling disabled.</p>
 */
public class EpsilonPopChams extends Module {

    public static EpsilonPopChams INSTANCE;

    /** 1.20.1's EntityEvent has no PROTECTED_FROM_DEATH constant; 35 is its protocol id. */
    private static final int PROTECTED_FROM_DEATH_EVENT = 35;

    private static final Field WALK_SPEED_OLD = walkField("speedOld");
    private static final Field WALK_SPEED = walkField("speed");
    private static final Field WALK_POSITION = walkField("position");

    private final BooleanSetting ignoreSelf = new BooleanSetting("Ignore Self", true);
    private final NumberSetting renderTime = new NumberSetting("Render Time", 1.0, 0.1, 6.0, 0.1);
    private final NumberSetting yModifier = new NumberSetting("Y Modifier", 0.75, -4.0, 4.0, 0.05);
    private final ModeSetting yEasing = new ModeSetting("Y Easing", EasingMode.names())
            .withDefault(EasingMode.EASE_IN_OUT_EXPO.name());
    private final NumberSetting scaleModifier = new NumberSetting("Scale Modifier", -0.25, -4.0, 4.0, 0.05);
    private final BooleanSetting fadeOut = new BooleanSetting("Fade Out", true);
    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(255, 255, 255, 25));
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(255, 255, 255, 127));

    private final List<GhostPlayer> ghosts = new ArrayList<>();
    private final List<Quad> capturedQuads = new ArrayList<>();
    private final QuadCaptureConsumer captureConsumer = new QuadCaptureConsumer(this.capturedQuads);
    private final MultiBufferSource captureSource = renderType -> this.captureConsumer;
    private int nextEntityId = Integer.MIN_VALUE;
    private Float lastPartialTick;

    public EpsilonPopChams() {
        super("Pop Chams", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        synchronized (this.ghosts) {
            this.ghosts.clear();
        }
        this.capturedQuads.clear();
        this.lastPartialTick = null;
        super.onDisable();
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (!mc.isSameThread()) {
            mc.execute(() -> this.handlePacket(packet));
            return;
        }
        this.handlePacket(packet);
    }

    private void handlePacket(Packet<?> packet) {
        if (!(packet instanceof ClientboundEntityEventPacket message)
                || message.getEventId() != PROTECTED_FROM_DEATH_EVENT) {
            return;
        }
        Entity entity = message.getEntity(mc.level);
        if (!(entity instanceof Player player)) {
            return;
        }
        if (this.ignoreSelf.getValue() && player == mc.player) {
            return;
        }
        synchronized (this.ghosts) {
            this.ghosts.add(new GhostPlayer(player));
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        synchronized (this.ghosts) {
            if (this.ghosts.isEmpty()) {
                this.lastPartialTick = event.partialTick();
                return;
            }
            float partialTick = event.partialTick();
            // The source used getGameTimeDeltaTicks() / 20: game-time elapsed since the last frame.
            // One game tick corresponds to a partial-tick span of 1.0, divided by 20 ticks/second.
            float frameTime = this.lastPartialTick == null ? 0.0f
                    : ((partialTick - this.lastPartialTick + 1.0f) % 1.0f) / 20.0f;
            this.lastPartialTick = partialTick;

            Vec3 camera = mc.getEntityRenderDispatcher().camera.getPosition();
            this.capturedQuads.clear();
            Iterator<GhostPlayer> iterator = this.ghosts.iterator();
            while (iterator.hasNext()) {
                GhostPlayer ghost = iterator.next();
                if (ghost.render(frameTime, partialTick, camera)) {
                    iterator.remove();
                }
            }
            if (this.capturedQuads.isEmpty()) {
                return;
            }
            drawQuads(event.poseStack().last().pose());
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void captureGhost(GhostPlayer ghost, double scale, float partialTick, Vec3 camera,
                              int sideArgb, int lineArgb) {
        EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(ghost);
        if (renderer == null) {
            return;
        }
        Vec3 renderOffset = renderer.getRenderOffset(ghost, partialTick);
        PoseStack modelStack = new PoseStack();
        modelStack.translate(
                Mth.lerp(partialTick, ghost.xOld, ghost.getX()) + renderOffset.x - camera.x,
                Mth.lerp(partialTick, ghost.yOld, ghost.getY()) + renderOffset.y - camera.y,
                Mth.lerp(partialTick, ghost.zOld, ghost.getZ()) + renderOffset.z - camera.z);
        modelStack.scale((float) scale, (float) scale, (float) scale);

        this.captureConsumer.setColors(sideArgb, lineArgb);
        this.captureConsumer.reset();
        renderer.render(ghost, ghost.getYRot(), partialTick, modelStack,
                this.captureSource, renderer.getPackedLightCoords(ghost, partialTick));
    }

    private void drawQuads(Matrix4f drawMatrix) {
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
            for (Quad quad : this.capturedQuads) {
                float[] vertices = quad.vertices();
                int argb = quad.side();
                int red = (argb >>> 16) & 0xFF;
                int green = (argb >>> 8) & 0xFF;
                int blue = argb & 0xFF;
                int alpha = (argb >>> 24) & 0xFF;
                for (int vertex = 0; vertex < 4; vertex++) {
                    int offset = vertex * 3;
                    builder.vertex(drawMatrix, vertices[offset], vertices[offset + 1], vertices[offset + 2])
                            .color(red, green, blue, alpha)
                            .endVertex();
                }
            }
            BufferUploader.drawWithShader(builder.end());

            RenderSystem.lineWidth(2.0f);
            builder.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR);
            for (Quad quad : this.capturedQuads) {
                float[] vertices = quad.vertices();
                int argb = quad.line();
                int red = (argb >>> 16) & 0xFF;
                int green = (argb >>> 8) & 0xFF;
                int blue = argb & 0xFF;
                int alpha = (argb >>> 24) & 0xFF;
                for (int edge = 0; edge < 4; edge++) {
                    int from = edge * 3;
                    int to = ((edge + 1) % 4) * 3;
                    builder.vertex(drawMatrix, vertices[from], vertices[from + 1], vertices[from + 2])
                            .color(red, green, blue, alpha)
                            .endVertex();
                    builder.vertex(drawMatrix, vertices[to], vertices[to + 1], vertices[to + 2])
                            .color(red, green, blue, alpha)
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

    private static Field walkField(String name) {
        try {
            Field field = WalkAnimationState.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Missing WalkAnimationState field " + name, exception);
        }
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), Mth.clamp(alpha, 0, 255));
    }

    /** Frozen snapshot of a player that popped a totem; never ticked by the level. */
    private final class GhostPlayer extends RemotePlayer {
        private double timer;
        private final float walkPosition;
        private final float walkSpeed;
        private final float attackAnimation;
        private final double startY;

        private GhostPlayer(Player player) {
            super(mc.level, new GameProfile(player.getGameProfile().getId(), player.getGameProfile().getName()));
            setId(nextEntityId++);
            float partialTick = mc.getPartialTick();
            this.walkPosition = player.walkAnimation.position(partialTick);
            this.walkSpeed = player.walkAnimation.speed(partialTick);
            this.attackAnimation = player.getAttackAnim(partialTick);
            this.startY = player.getY();

            copyPosition(player);
            setOldPosAndRot();
            yHeadRot = player.yHeadRot;
            yHeadRotO = yHeadRot;
            yBodyRot = player.yBodyRot;
            yBodyRotO = yBodyRot;
            getAttributes().assignValues(player.getAttributes());
            setPose(player.getPose());
            swingingArm = player.swingingArm;
        }

        /** Returns true when the ghost has expired and should be removed. */
        private boolean render(float frameTime, float partialTick, Vec3 camera) {
            double renderTimeValue = EpsilonPopChams.this.renderTime.getValue().doubleValue();
            this.timer += frameTime;
            if (this.timer > renderTimeValue) {
                return true;
            }

            tickCount = (int) (this.timer * 20.0);

            float progress = Mth.clamp((float) (this.timer / renderTimeValue), 0.0f, 1.0f);
            EasingMode easing = EasingMode.valueOf(EpsilonPopChams.this.yEasing.getValue());
            double y = this.startY + EpsilonPopChams.this.yModifier.getValue().doubleValue()
                    * renderTimeValue * easing.apply(progress);
            setPos(getX(), y, getZ());
            setOldPosAndRot();
            yHeadRotO = yHeadRot;
            yBodyRotO = yBodyRot;
            oAttackAnim = this.attackAnimation;
            attackAnim = this.attackAnimation;

            double scale = 1.0 + EpsilonPopChams.this.scaleModifier.getValue().doubleValue() * this.timer;
            if (scale <= 0.0) {
                return true;
            }

            freezeWalk(partialTick);
            float fade = EpsilonPopChams.this.fadeOut.getValue()
                    ? (float) Math.max(0.0, 1.0 - this.timer / renderTimeValue) : 1.0f;
            Color side = withAlpha(EpsilonPopChams.this.sideColor.getValue(),
                    Math.round(EpsilonPopChams.this.sideColor.getValue().getAlpha() * fade));
            Color line = withAlpha(EpsilonPopChams.this.lineColor.getValue(),
                    Math.round(EpsilonPopChams.this.lineColor.getValue().getAlpha() * fade));

            captureGhost(this, scale, partialTick, camera, side.getRGB(), line.getRGB());
            return false;
        }

        /**
         * 1.20.1 has no walk-animation mixin/accessor and no positionScale field. Setting the
         * three existing fields reproduces Epsilon's freeze: speed(partial) becomes the captured
         * speed and position(partial) = position - speed * (1 - partial) becomes the captured pose.
         */
        private void freezeWalk(float partialTick) {
            try {
                WALK_SPEED_OLD.setFloat(this.walkAnimation, this.walkSpeed);
                WALK_SPEED.setFloat(this.walkAnimation, this.walkSpeed);
                WALK_POSITION.setFloat(this.walkAnimation,
                        this.walkPosition + this.walkSpeed * (1.0f - partialTick));
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException("Cannot freeze walk animation", exception);
            }
        }

        @Override
        public boolean shouldShowName() {
            return false;
        }
    }

    /** Groups the four corners of every model quad emitted by the renderer. */
    private static final class QuadCaptureConsumer implements VertexConsumer {
        private final List<Quad> quads;
        private int sideArgb;
        private int lineArgb;
        private final float[] xs = new float[4];
        private final float[] ys = new float[4];
        private final float[] zs = new float[4];
        private int index;

        private QuadCaptureConsumer(List<Quad> quads) {
            this.quads = quads;
        }

        private void setColors(int sideArgb, int lineArgb) {
            this.sideArgb = sideArgb;
            this.lineArgb = lineArgb;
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
                this.quads.add(new Quad(new float[]{
                        this.xs[0], this.ys[0], this.zs[0],
                        this.xs[1], this.ys[1], this.zs[1],
                        this.xs[2], this.ys[2], this.zs[2],
                        this.xs[3], this.ys[3], this.zs[3]
                }, this.sideArgb, this.lineArgb));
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
            // The capture ignores source colours and uses the module settings instead.
        }

        @Override
        public void unsetDefaultColor() {
            // The capture ignores source colours and uses the module settings instead.
        }
    }

    /** One captured model quad with the per-ghost tinted colours baked in. */
    private record Quad(float[] vertices, int side, int line) {
    }

    /** All Epsilon easing modes, with their original float maths. */
    private enum EasingMode {
        LINEAR(x -> x),
        DECELERATE(x -> 1 - ((x - 1) * (x - 1))),
        SMOOTH_STEP(x -> (float) (-2 * Math.pow(x, 3) + (3 * Math.pow(x, 2)))),
        EASE_IN_QUAD(x -> x * x),
        EASE_OUT_QUAD(x -> x * (2 - x)),
        EASE_IN_OUT_QUAD(x -> x < 0.5 ? 2 * x * x : -1 + (4 - 2 * x) * x),
        EASE_IN_CUBIC(x -> x * x * x),
        EASE_OUT_CUBIC(x -> {
            float t = x - 1;
            return t * t * t + 1;
        }),
        EASE_IN_OUT_CUBIC(x -> x < 0.5 ? 4 * x * x * x : 4 * (float) Math.pow(x - 1, 3) + 1),
        EASE_IN_QUART(x -> x * x * x * x),
        EASE_OUT_QUART(x -> {
            float t = x - 1;
            return 1 - t * t * t * t;
        }),
        EASE_IN_OUT_QUART(x -> x < 0.5 ? 8 * x * x * x * x : 1 - 8 * (float) Math.pow(x - 1, 4)),
        EASE_IN_QUINT(x -> x * x * x * x * x),
        EASE_OUT_QUINT(x -> {
            float t = x - 1;
            return 1 + t * t * t * t * t;
        }),
        EASE_IN_OUT_QUINT(x -> x < 0.5 ? 16 * x * x * x * x * x : 1 + 16 * (float) Math.pow(x - 1, 5)),
        EASE_IN_SINE(x -> 1 - Mth.cos((float) (x * Math.PI * 0.5D))),
        EASE_OUT_SINE(x -> Mth.sin((float) (x * Math.PI * 0.5D))),
        EASE_IN_OUT_SINE(x -> 1 - Mth.cos((float) (Math.PI * x * 0.5D))),
        EASE_IN_EXPO(x -> x == 0 ? 0 : (float) Math.pow(2, 10 * x - 10)),
        EASE_OUT_EXPO(x -> x == 1 ? 1 : 1 - (float) Math.pow(2, -10 * x)),
        EASE_IN_OUT_EXPO(x -> x == 0 ? 0 : x == 1 ? 1 : x < 0.5
                ? (float) Math.pow(2, 20 * x - 10) * 0.5F
                : (2 - (float) Math.pow(2, -20 * x + 10)) * 0.5F),
        EASE_IN_CIRC(x -> 1 - (float) Math.sqrt(1 - x * x)),
        EASE_OUT_CIRC(x -> {
            float t = x - 1;
            return (float) Math.sqrt(1 - t * t);
        }),
        EASE_IN_OUT_CIRC(x -> x < 0.5
                ? (1 - (float) Math.sqrt(1 - 4 * x * x)) * 0.5F
                : ((float) Math.sqrt(1 - 4 * (x - 1) * x) + 1) * 0.5F),
        SIGMOID(x -> 1 / (1 + (float) Math.exp(-x))),
        EASE_OUT_ELASTIC(x -> x == 0 ? 0 : x == 1 ? 1
                : (float) (Math.pow(2, -10 * x) * Math.sin((x * 10 - 0.75) * ((2 * Math.PI) / 3)) * 0.5F + 1)),
        EASE_IN_BACK(x -> (1.70158F + 1.0F) * x * x * x - 1.70158F * x * x),
        EASE_OUT_BACK(x -> {
            float t = x - 1;
            return 1 + t * t * (2.70158F * t + 1.70158F);
        }),
        DYNAMIC_ISLAND(x -> (float) (1 - Math.cos(x * Math.PI * (0.2 + 2.5 * Math.pow(x, 3))) * Math.exp(-x * 5)));

        private final Function<Float, Float> function;

        EasingMode(Function<Float, Float> function) {
            this.function = function;
        }

        private float apply(float value) {
            return this.function.apply(value);
        }

        private static String[] names() {
            EasingMode[] modes = values();
            String[] names = new String[modes.length];
            for (int index = 0; index < modes.length; index++) {
                names[index] = modes[index].name();
            }
            return names;
        }
    }
}
