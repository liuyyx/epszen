package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.misc.Assets;

/**
 * Epsilon Jump Circle port. The circle/bubble shapes are read from the shipped Epsilon PNG
 * textures and drawn as camera-facing, color-tinted additive billboards inside {@link RenderEvent}.
 */
public class EpsilonJumpCircle extends Module {

    public static EpsilonJumpCircle INSTANCE;

    private static final Logger LOGGER = LogManager.getLogger(EpsilonJumpCircle.class);

    private static final ResourceLocation CIRCLE_TEXTURE =
            new ResourceLocation("epsilon", "textures/particles/circle.png");
    private static final ResourceLocation BUBBLE_TEXTURE =
            new ResourceLocation("epsilon", "textures/particles/hitbubble.png");

    private final ModeSetting mode = new ModeSetting("Mode", "Default", "Portal").withDefault("Default");
    private final BooleanSetting easeOut = new BooleanSetting("Ease Out", true);
    private final NumberSetting rotateSpeed = new NumberSetting("Rotate Speed", 2.0, 0.5, 5.0, 0.1);
    private final NumberSetting circleScale = new NumberSetting("Circle Scale", 1.0, 0.5, 5.0, 0.1);
    private final BooleanSetting onlySelf = new BooleanSetting("Only Self", false);

    private final List<Circle> circles = new ArrayList<>();
    private final List<UUID> groundedCache = new ArrayList<>();

    private DynamicTexture circleTexture;
    private DynamicTexture bubbleTexture;

    public EpsilonJumpCircle() {
        super("Jump Circle", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.circles.clear();
        this.groundedCache.clear();
        if (this.circleTexture != null) {
            this.circleTexture.close();
            this.circleTexture = null;
        }
        if (this.bubbleTexture != null) {
            this.bubbleTexture.close();
            this.bubbleTexture = null;
        }
    }

    @EventTarget
    public void onTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        for (Player player : mc.level.players()) {
            if (!shouldTrack(player)) {
                this.groundedCache.remove(player.getUUID());
                continue;
            }

            UUID id = player.getUUID();
            if (player.onGround()) {
                if (!this.groundedCache.contains(id)) {
                    this.groundedCache.add(id);
                }
            } else if (this.groundedCache.remove(id)) {
                this.circles.add(new Circle(new Vec3(player.getX(), Math.floor(player.getY()) + 0.001, player.getZ()), new Timer()));
            }
        }

        this.circles.removeIf(circle -> circle.timer().hasPassedOrEqual(this.easeOut.getValue() ? 5000L : 6000L));
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (this.circles.isEmpty() || mc.player == null || mc.level == null) {
            return;
        }

        this.ensureTextures();
        PoseStack poseStack = event.poseStack();
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        DynamicTexture texture = this.mode.is("Portal") ? this.bubbleTexture : this.circleTexture;

        // Snapshot every state this pass mutates so a mid-frame failure cannot
        // leave the renderer in a broken state for subsequent frames.
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        // Source LIGHTNING blend: additive SRC_ALPHA/ONE with ALWAYS_PASS depth.
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.depthFunc(GL11.GL_ALWAYS);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture.getId());
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuilder();
        try {
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            // Same order as the source: newest circle last, list itself untouched.
            for (int index = this.circles.size() - 1; index >= 0; index--) {
                this.addCircleVertices(buffer, poseStack, cameraPos, this.circles.get(index));
            }
            tesselator.end();
        } finally {
            if (buffer.building()) {
                buffer.end().release();
            }
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            RenderSystem.setShaderColor(
                    prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.depthFunc(prevDepthFunc);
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
        }
    }

    private boolean shouldTrack(Player player) {
        return player != null && player.isAlive() && (!this.onlySelf.getValue() || player == mc.player);
    }

    private void addCircleVertices(BufferBuilder buffer, PoseStack poseStack, Vec3 cameraPos, Circle circle) {
        float elapsed = circle.timer().getElapsed();
        float colorAnim = Mth.clamp(elapsed / 6000.0f, 0.0f, 1.0f);
        float growth = 1.0f - ((elapsed * (this.easeOut.getValue() ? 2.0f : 1.0f)) / 5000.0f);
        float sizeAnim = Math.max(0.0f, this.circleScale.getValue().floatValue() - (float) Math.pow(growth, 4));
        float opacity = Mth.clamp(1.0f - colorAnim, 0.0f, 1.0f);
        float scale = Math.max(0.0f, sizeAnim * 2.0f);
        Vec3 pos = circle.pos();

        poseStack.pushPose();
        try {
            poseStack.translate(pos.x - cameraPos.x, pos.y - cameraPos.y, pos.z - cameraPos.z);
            poseStack.mulPose(Axis.XP.rotationDegrees(90.0f));
            poseStack.mulPose(Axis.ZP.rotationDegrees(sizeAnim * this.rotateSpeed.getValue().floatValue() * 1000.0f));
            Matrix4f matrix = poseStack.last().pose();

            buffer.vertex(matrix, -sizeAnim, -sizeAnim + scale, 0.0f).uv(0.0f, 1.0f).color(this.syncColor(270, opacity)).endVertex();
            buffer.vertex(matrix, -sizeAnim + scale, -sizeAnim + scale, 0.0f).uv(1.0f, 1.0f).color(this.syncColor(0, opacity)).endVertex();
            buffer.vertex(matrix, -sizeAnim + scale, -sizeAnim, 0.0f).uv(1.0f, 0.0f).color(this.syncColor(180, opacity)).endVertex();
            buffer.vertex(matrix, -sizeAnim, -sizeAnim, 0.0f).uv(0.0f, 0.0f).color(this.syncColor(90, opacity)).endVertex();
        } finally {
            poseStack.popPose();
        }
    }

    private int syncColor(int offset, float opacity) {
        float hue = Mth.frac((float) (System.currentTimeMillis() + offset * 20L) / 4500.0f);
        int rgb = Color.HSBtoRGB(hue, 0.65f, 1.0f) & 0xFFFFFF;
        int alpha = Mth.clamp(Math.round(255.0f * Mth.clamp(opacity, 0.0f, 1.0f)), 0, 255);
        return alpha << 24 | rgb;
    }

    private void ensureTextures() {
        if (this.circleTexture == null) {
            this.circleTexture = loadTexture(CIRCLE_TEXTURE);
        }
        if (this.bubbleTexture == null) {
            this.bubbleTexture = loadTexture(BUBBLE_TEXTURE);
        }
    }

    private static DynamicTexture loadTexture(ResourceLocation location) {
        try (InputStream stream = openTexture(location)) {
            NativeImage image = NativeImage.read(stream);
            DynamicTexture texture = new DynamicTexture(image);
            texture.upload();
            RenderSystem.bindTexture(texture.getId());
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            return texture;
        } catch (IOException exception) {
            LOGGER.error("Failed to load jump circle texture {}", location, exception);
            return missingTexture();
        }
    }

    private static InputStream openTexture(ResourceLocation location) throws IOException {
        InputStream stream = Assets.open("/" + location.getNamespace() + "/" + location.getPath());
        if (stream != null) {
            return stream;
        }
        if (mc != null) {
            return mc.getResourceManager().getResource(location)
                    .orElseThrow(() -> new IOException("Jump circle texture not found: " + location)).open();
        }
        throw new IOException("Jump circle texture not found: " + location);
    }

    private static DynamicTexture missingTexture() {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, 2, 2, false);
        image.setPixelRGBA(0, 0, 0xFFFF00FF);
        image.setPixelRGBA(1, 0, 0xFF000000);
        image.setPixelRGBA(0, 1, 0xFF000000);
        image.setPixelRGBA(1, 1, 0xFFFF00FF);
        DynamicTexture texture = new DynamicTexture(image);
        texture.upload();
        return texture;
    }

    private record Circle(Vec3 pos, Timer timer) {
    }
}
