package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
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
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.Assets;

/**
 * Epsilon Particles port.
 *
 * <p>The particle shapes are the PNG textures shipped in {@code assets/epsilon/textures/particles}
 * and addressed by {@link ResourceLocation}s in the {@code epsilon} namespace. They are read from
 * the bundled resources into {@link DynamicTexture}s and drawn as camera-facing, color-tinted
 * additive billboards through {@link RenderEvent}. Movement, lifetimes, trails and settings follow
 * the original.</p>
 */
public class EpsilonParticles extends Module {

    public static EpsilonParticles INSTANCE;

    private static final String MODE_OFF = "Off";
    private static final String MODE_SNOWFLAKE = "SnowFlake";
    private static final String MODE_STARS = "Stars";
    private static final String MODE_HEARTS = "Hearts";
    private static final String MODE_DOLLARS = "Dollars";
    private static final String MODE_BLOOM = "Bloom";
    private static final String COLOR_SYNC = "Sync";
    private static final String PHYSICS_FLY = "Fly";

    private final BooleanSetting fireFliesEnabled = new BooleanSetting("Fire Flies", true);
    private final NumberSetting ffCount = new NumberSetting("FF Count", 30, 20, 200, 1, fireFliesEnabled::getValue);
    private final NumberSetting ffSize = new NumberSetting("FF Size", 1.0, 0.1, 2.0, 0.1, fireFliesEnabled::getValue);
    private final ModeSetting mode = new ModeSetting("Mode", MODE_OFF, MODE_SNOWFLAKE, MODE_STARS,
            MODE_HEARTS, MODE_DOLLARS, MODE_BLOOM).withDefault(MODE_SNOWFLAKE);
    private final NumberSetting count = new NumberSetting("Count", 100, 20, 800, 1, () -> !this.mode.is(MODE_OFF));
    private final NumberSetting size = new NumberSetting("Size", 1.0, 0.1, 6.0, 0.1, () -> !this.mode.is(MODE_OFF));
    private final ModeSetting colorMode = new ModeSetting("Color Mode", "Custom", COLOR_SYNC).withDefault(COLOR_SYNC);
    private final ColorSetting color = new ColorSetting("Color", new Color(3649978),
            () -> this.colorMode.is("Custom"));
    private final ModeSetting physics = new ModeSetting("Physics", "Drop", PHYSICS_FLY)
            .withDefault(PHYSICS_FLY).withVisibility(() -> !this.mode.is(MODE_OFF));

    private final List<ParticleBase> fireFlies = new ArrayList<>();
    private final List<ParticleBase> particles = new ArrayList<>();

    private enum Shape {
        FIREFLY, SNOWFLAKE, STAR, HEART, DOLLAR
    }

    private static final Logger LOGGER = LogManager.getLogger(EpsilonParticles.class);

    private static final ResourceLocation FIREFLY_TEXTURE = particleTexture("firefly");
    private static final ResourceLocation SNOWFLAKE_TEXTURE = particleTexture("snowflake");
    private static final ResourceLocation STAR_TEXTURE = particleTexture("star");
    private static final ResourceLocation HEART_TEXTURE = particleTexture("heart");
    private static final ResourceLocation DOLLAR_TEXTURE = particleTexture("dollar");

    private final DynamicTexture[] textures = new DynamicTexture[Shape.values().length];

    private static ResourceLocation particleTexture(String name) {
        return new ResourceLocation("epsilon", "textures/particles/" + name + ".png");
    }

    public EpsilonParticles() {
        super("Particles", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onDisable() {
        this.fireFlies.clear();
        this.particles.clear();
        super.onDisable();
        for (int i = 0; i < this.textures.length; i++) {
            DynamicTexture texture = this.textures[i];
            if (texture != null) {
                texture.close();
                this.textures[i] = null;
            }
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        this.fireFlies.removeIf(ParticleBase::tick);
        this.particles.removeIf(ParticleBase::tick);

        int fireFlyTarget = this.fireFliesEnabled.getValue() ? this.ffCount.getValue().intValue() : 0;
        for (int i = this.fireFlies.size(); i < fireFlyTarget; i++) {
            this.fireFlies.add(new FireFly(
                    (float) (mc.player.getX() + random(-25.0f, 25.0f)),
                    (float) (mc.player.getY() + random(2.0f, 15.0f)),
                    (float) (mc.player.getZ() + random(-25.0f, 25.0f)),
                    random(-0.2f, 0.2f), random(-0.1f, 0.1f), random(-0.2f, 0.2f)));
        }

        if (!this.mode.is(MODE_OFF)) {
            boolean drop = !this.physics.is(PHYSICS_FLY);
            for (int i = this.particles.size(); i < this.count.getValue().intValue(); i++) {
                this.particles.add(new ParticleBase(
                        (float) (mc.player.getX() + random(-48.0f, 48.0f)),
                        (float) (mc.player.getY() + random(2.0f, 48.0f)),
                        (float) (mc.player.getZ() + random(-48.0f, 48.0f)),
                        drop ? 0.0f : random(-0.4f, 0.4f),
                        drop ? random(-0.2f, -0.05f) : random(-0.1f, 0.1f),
                        drop ? 0.0f : random(-0.4f, 0.4f)));
            }
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        PoseStack poseStack = event.poseStack();
        if (this.fireFliesEnabled.getValue() && !this.fireFlies.isEmpty()) {
            renderParticleList(poseStack, this.fireFlies, getTexture(Shape.FIREFLY), event.partialTick());
        }
        if (!this.mode.is(MODE_OFF) && !this.particles.isEmpty()) {
            renderParticleList(poseStack, this.particles, getTexture(shapeForMode()), event.partialTick());
        }
    }

    private void renderParticleList(PoseStack poseStack, List<ParticleBase> list, DynamicTexture texture,
                                    float partialTick) {
        // Snapshot every state this pass mutates so a mid-frame failure cannot
        // leave the renderer in a broken state for subsequent frames.
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        // 源管线：BlendFunction.LIGHTNING / depth GEQUAL + write=false / cull=false。
        // 26.2 为反向 Z，GEQUAL 对应本版本标准 Z 下的 LEQUAL，保证靠近摄像机的粒子通过测试。
        int prevDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture.getId());
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        try {
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (ParticleBase particle : list) {
                particle.render(poseStack, builder, partialTick);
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
            RenderSystem.setShaderColor(
                    prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            GL11.glDepthFunc(prevDepthFunc);
        }
    }

    private void drawBillboard(PoseStack poseStack, BufferBuilder builder, float x, float y, float z,
                               float particleSize, int argb) {
        float size = Math.max(0.0f, particleSize);
        Camera camera = mc.gameRenderer.getMainCamera();
        poseStack.pushPose();
        try {
            poseStack.translate(x, y, z);
            poseStack.mulPose(Axis.YP.rotationDegrees(-camera.getYRot()));
            poseStack.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
            Matrix4f matrix = poseStack.last().pose();
            builder.vertex(matrix, 0.0f, -size, 0.0f).uv(0.0f, 1.0f).color(argb).endVertex();
            builder.vertex(matrix, -size, -size, 0.0f).uv(1.0f, 1.0f).color(argb).endVertex();
            builder.vertex(matrix, -size, 0.0f, 0.0f).uv(1.0f, 0.0f).color(argb).endVertex();
            builder.vertex(matrix, 0.0f, 0.0f, 0.0f).uv(0.0f, 0.0f).color(argb).endVertex();
        } finally {
            poseStack.popPose();
        }
    }

    private Shape shapeForMode() {
        String value = this.mode.getValue();
        if (MODE_SNOWFLAKE.equals(value)) return Shape.SNOWFLAKE;
        if (MODE_STARS.equals(value)) return Shape.STAR;
        if (MODE_HEARTS.equals(value)) return Shape.HEART;
        if (MODE_DOLLARS.equals(value)) return Shape.DOLLAR;
        return Shape.FIREFLY;
    }

    private int resolveColor(int offset) {
        if (!this.colorMode.is(COLOR_SYNC)) {
            return this.color.getValue().getRGB();
        }
        float hue = Mth.frac((System.currentTimeMillis() + offset * 20L) / 4500.0f);
        return 0xFF000000 | (Color.HSBtoRGB(hue, 0.65f, 1.0f) & 0xFFFFFF);
    }

    private static int withAlpha(int source, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (source & 0xFFFFFF);
    }

    private static float random(float min, float max) {
        return ThreadLocalRandom.current().nextFloat(min, max);
    }

    private class ParticleBase {

        protected float prevPosX;
        protected float prevPosY;
        protected float prevPosZ;
        protected float posX;
        protected float posY;
        protected float posZ;
        protected float motionX;
        protected float motionY;
        protected float motionZ;
        protected int age;
        protected int maxAge;

        ParticleBase(float posX, float posY, float posZ, float motionX, float motionY, float motionZ) {
            this.posX = posX;
            this.posY = posY;
            this.posZ = posZ;
            this.prevPosX = posX;
            this.prevPosY = posY;
            this.prevPosZ = posZ;
            this.motionX = motionX;
            this.motionY = motionY;
            this.motionZ = motionZ;
            this.age = (int) random(100.0f, 300.0f);
            this.maxAge = this.age;
        }

        boolean tick() {
            if (mc.player.distanceToSqr(this.posX, this.posY, this.posZ) > 4096.0) {
                this.age -= 8;
            } else {
                this.age--;
            }
            if (this.age < 0) {
                return true;
            }

            this.prevPosX = this.posX;
            this.prevPosY = this.posY;
            this.prevPosZ = this.posZ;
            this.posX += this.motionX;
            this.posY += this.motionY;
            this.posZ += this.motionZ;
            this.motionX *= 0.9f;
            if (EpsilonParticles.this.physics.is(PHYSICS_FLY)) {
                this.motionY *= 0.9f;
            }
            this.motionZ *= 0.9f;
            this.motionY -= 0.001f;
            return false;
        }

        void render(PoseStack poseStack, BufferBuilder builder, float partialTick) {
            Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
            float x = (float) (Mth.lerp(partialTick, this.prevPosX, this.posX) - cameraPos.x);
            float y = (float) (Mth.lerp(partialTick, this.prevPosY, this.posY) - cameraPos.y);
            float z = (float) (Mth.lerp(partialTick, this.prevPosZ, this.posZ) - cameraPos.z);
            int alpha = (int) (255.0f * ((float) this.age / (float) this.maxAge));
            int particleColor = withAlpha(resolveColor(this.age * 2), alpha);
            drawBillboard(poseStack, builder, x, y, z, EpsilonParticles.this.size.getValue().floatValue(),
                    particleColor);
        }
    }

    private final class FireFly extends ParticleBase {

        private final List<Trail> trails = new ArrayList<>();

        private FireFly(float posX, float posY, float posZ, float motionX, float motionY, float motionZ) {
            super(posX, posY, posZ, motionX, motionY, motionZ);
        }

        @Override
        boolean tick() {
            if (mc.player.distanceToSqr(this.posX, this.posY, this.posZ) > 100.0) {
                this.age -= 4;
            } else if (!mc.level.getBlockState(new BlockPos((int) this.posX, (int) this.posY, (int) this.posZ)).isAir()) {
                this.age -= 8;
            } else {
                this.age--;
            }
            if (this.age < 0) {
                return true;
            }

            this.trails.removeIf(Trail::update);
            this.prevPosX = this.posX;
            this.prevPosY = this.posY;
            this.prevPosZ = this.posZ;
            this.posX += this.motionX;
            this.posY += this.motionY;
            this.posZ += this.motionZ;
            this.trails.add(new Trail(this.prevPosX, this.prevPosY, this.prevPosZ,
                    this.posX, this.posY, this.posZ, resolveColor(this.age * 10)));
            this.motionX *= 0.99f;
            this.motionY *= 0.99f;
            this.motionZ *= 0.99f;
            return false;
        }

        @Override
        void render(PoseStack poseStack, BufferBuilder builder, float partialTick) {
            if (this.trails.isEmpty()) {
                return;
            }
            Camera camera = mc.gameRenderer.getMainCamera();
            Vec3 cameraPos = camera.getPosition();
            float particleSize = EpsilonParticles.this.ffSize.getValue().floatValue();
            float lifetime = (float) this.age / (float) this.maxAge;
            for (Trail trail : this.trails) {
                float x = (float) (Mth.lerp(partialTick, trail.fromX, trail.toX) - cameraPos.x);
                float y = (float) (Mth.lerp(partialTick, trail.fromY, trail.toY) - cameraPos.y);
                float z = (float) (Mth.lerp(partialTick, trail.fromZ, trail.toZ) - cameraPos.z);
                int alpha = (int) (255.0f * lifetime * trail.animation(partialTick));
                drawBillboard(poseStack, builder, x, y, z, particleSize, withAlpha(trail.color, alpha));
            }
        }
    }

    private static final class Trail {

        private final float fromX;
        private final float fromY;
        private final float fromZ;
        private final float toX;
        private final float toY;
        private final float toZ;
        private final int color;
        private int ticks = 10;
        private int prevTicks = 10;

        private Trail(float fromX, float fromY, float fromZ, float toX, float toY, float toZ, int color) {
            this.fromX = fromX;
            this.fromY = fromY;
            this.fromZ = fromZ;
            this.toX = toX;
            this.toY = toY;
            this.toZ = toZ;
            this.color = color;
        }

        private float animation(float partialTick) {
            return (this.prevTicks + (this.ticks - this.prevTicks) * partialTick) / 10.0f;
        }

        private boolean update() {
            this.prevTicks = this.ticks;
            return this.ticks-- <= 0;
        }
    }

    private DynamicTexture getTexture(Shape shape) {
        int index = shape.ordinal();
        DynamicTexture texture = this.textures[index];
        if (texture == null) {
            texture = loadTexture(textureFor(shape));
            this.textures[index] = texture;
        }
        return texture;
    }

    private static ResourceLocation textureFor(Shape shape) {
        return switch (shape) {
            case FIREFLY -> FIREFLY_TEXTURE;
            case SNOWFLAKE -> SNOWFLAKE_TEXTURE;
            case STAR -> STAR_TEXTURE;
            case HEART -> HEART_TEXTURE;
            case DOLLAR -> DOLLAR_TEXTURE;
        };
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
            LOGGER.error("Failed to load particle texture {}", location, exception);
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
                    .orElseThrow(() -> new IOException("Particle texture not found: " + location)).open();
        }
        throw new IOException("Particle texture not found: " + location);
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

}
