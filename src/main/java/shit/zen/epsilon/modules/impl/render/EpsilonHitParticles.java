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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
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
 * Epsilon Hit Particles port. The star/heart/firefly shapes come from the PNG textures shipped in
 * {@code assets/epsilon/textures/particles} under the {@code epsilon} namespace; they are uploaded
 * into {@link DynamicTexture}s and drawn as one textured-coloured quad batch in {@link RenderEvent}.
 * Hit detection follows Epsilon's client-side hurt-time poll over rendered living entities, so
 * remote entities are covered without extra events.
 */
public class EpsilonHitParticles extends Module {

    public static EpsilonHitParticles INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode", "Stars", "Hearts", "Bloom").withDefault("Stars");
    private final ModeSetting physics = new ModeSetting("Physics", "Fall", "Fly").withDefault("Fall");
    private final ModeSetting colorMode = new ModeSetting("Color Mode", "Custom", "Sync").withDefault("Sync");
    private final ColorSetting color = new ColorSetting("Color", new Color(255, 255, 255, 53),
            () -> this.colorMode.is("Custom"));
    private final BooleanSetting onlySelf = new BooleanSetting("Only Self", false);
    private final NumberSetting amount = new NumberSetting("Amount", 2, 1, 5, 1);
    private final NumberSetting lifeTime = new NumberSetting("Life Time", 2, 1, 10, 1);
    private final NumberSetting speed = new NumberSetting("Speed", 2, 1, 20, 1);
    private final NumberSetting scale = new NumberSetting("Scale", 3.0, 1.0, 10.0, 0.1);

    private static final Logger LOGGER = LogManager.getLogger(EpsilonHitParticles.class);

    private static final ResourceLocation STAR_TEXTURE = hitTexture("star");
    private static final ResourceLocation HEART_TEXTURE = hitTexture("heart");
    private static final ResourceLocation BLOOM_TEXTURE = hitTexture("firefly");

    private final List<Particle> particles = new CopyOnWriteArrayList<>();
    private final Map<ResourceLocation, DynamicTexture> textures = new ConcurrentHashMap<>();

    private static ResourceLocation hitTexture(String name) {
        return new ResourceLocation("epsilon", "textures/particles/" + name + ".png");
    }

    public EpsilonHitParticles() {
        super("Hit Particles", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.particles.clear();
        for (DynamicTexture texture : this.textures.values()) {
            texture.close();
        }
        this.textures.clear();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        this.particles.removeIf(Particle::tick);

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity livingEntity)) {
                continue;
            }
            if (this.onlySelf.getValue() && livingEntity != mc.player) {
                continue;
            }
            if (livingEntity.hurtTime <= 0) {
                continue;
            }
            this.spawnParticles(livingEntity);
        }
    }

    private void spawnParticles(LivingEntity entity) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (this.onlySelf.getValue() && entity != mc.player) {
            return;
        }

        Color particleColor = this.resolveColor((int) random(1.0f, 228.0f));
        int count = this.amount.getValue().intValue();
        for (int i = 0; i < count; i++) {
            this.particles.add(new Particle(
                    (float) entity.getX(),
                    random((float) entity.getY(), (float) (entity.getY() + entity.getBbHeight())),
                    (float) entity.getZ(),
                    particleColor,
                    random(0.0f, 180.0f),
                    random(10.0f, 60.0f)
            ));
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (this.particles.isEmpty() || mc.player == null || mc.level == null) {
            return;
        }

        PoseStack poseStack = event.poseStack();
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();

        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, this.textureForMode().getId());
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        try {
            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder buffer = tesselator.getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Particle particle : this.particles) {
                particle.render(poseStack, buffer, camera, cameraPos, event.partialTick());
            }
            tesselator.end();
        } finally {
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
        }
    }

    private Color resolveColor(int offset) {
        return this.colorMode.is("Sync") ? syncColor(offset) : this.color.getValue();
    }

    private static Color syncColor(int offset) {
        float hue = Mth.frac((System.currentTimeMillis() + offset * 20L) / 4500.0f);
        int rgb = Color.HSBtoRGB(hue, 0.65f, 1.0f);
        return new Color(rgb & 0xFFFFFF);
    }

    private static float random(float min, float max) {
        return min + (max - min) * ThreadLocalRandom.current().nextFloat();
    }

    private DynamicTexture textureForMode() {
        if (this.mode.is("Hearts")) {
            return this.getTexture(HEART_TEXTURE);
        }
        if (this.mode.is("Bloom")) {
            return this.getTexture(BLOOM_TEXTURE);
        }
        return this.getTexture(STAR_TEXTURE);
    }

    private DynamicTexture getTexture(ResourceLocation location) {
        return this.textures.computeIfAbsent(location, EpsilonHitParticles::loadTexture);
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
            LOGGER.error("Failed to load hit particle texture {}", location, exception);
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

    private class Particle {
        private float x;
        private float y;
        private float z;
        private float prevX;
        private float prevY;
        private float prevZ;
        private float motionX;
        private float motionY;
        private float motionZ;
        private float rotationAngle;
        private final float rotationSpeed;
        private final long spawnTime;
        private final Color particleColor;
        private long lastRenderTime;

        private Particle(float x, float y, float z, Color particleColor, float rotationAngle, float rotationSpeed) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.prevX = x;
            this.prevY = y;
            this.prevZ = z;
            float initialSpeed = EpsilonHitParticles.this.speed.getValue().floatValue() / 50.0f;
            this.motionX = random(-initialSpeed, initialSpeed);
            this.motionY = random(-initialSpeed, initialSpeed);
            this.motionZ = random(-initialSpeed, initialSpeed);
            this.rotationAngle = rotationAngle;
            this.rotationSpeed = rotationSpeed;
            this.spawnTime = System.currentTimeMillis();
            this.particleColor = particleColor;
            this.lastRenderTime = this.spawnTime;
        }

        private boolean tick() {
            double horizontalSpeed = Math.sqrt(this.motionX * this.motionX + this.motionZ * this.motionZ);

            this.prevX = this.x;
            this.prevY = this.y;
            this.prevZ = this.z;

            this.x += this.motionX;
            this.y += this.motionY;
            this.z += this.motionZ;

            float particleScale = EpsilonHitParticles.this.scale.getValue().floatValue();
            if (isSolidBlock(this.x, this.y - particleScale / 10.0f, this.z)) {
                this.motionY = -this.motionY / 1.1f;
                this.motionX /= 1.1f;
                this.motionZ /= 1.1f;
            } else if (isSolidBlock(this.x - horizontalSpeed, this.y, this.z - horizontalSpeed)
                    || isSolidBlock(this.x + horizontalSpeed, this.y, this.z + horizontalSpeed)
                    || isSolidBlock(this.x + horizontalSpeed, this.y, this.z - horizontalSpeed)
                    || isSolidBlock(this.x - horizontalSpeed, this.y, this.z + horizontalSpeed)
                    || isSolidBlock(this.x + horizontalSpeed, this.y, this.z)
                    || isSolidBlock(this.x - horizontalSpeed, this.y, this.z)
                    || isSolidBlock(this.x, this.y, this.z + horizontalSpeed)
                    || isSolidBlock(this.x, this.y, this.z - horizontalSpeed)) {
                this.motionX = -this.motionX;
                this.motionZ = -this.motionZ;
            }

            if (EpsilonHitParticles.this.physics.is("Fall")) {
                this.motionY -= 0.035f;
            }

            this.motionX /= 1.005f;
            this.motionY /= 1.005f;
            this.motionZ /= 1.005f;

            return System.currentTimeMillis() - this.spawnTime
                    > EpsilonHitParticles.this.lifeTime.getValue().intValue() * 1000L;
        }

        private void render(PoseStack poseStack, BufferBuilder buffer, Camera camera, Vec3 cameraPos, float partialTick) {
            float particleScale = 0.07f;
            float size = Math.max(0.0f, EpsilonHitParticles.this.scale.getValue().floatValue());
            double renderX = Mth.lerp(partialTick, this.prevX, this.x) - cameraPos.x;
            double renderY = Mth.lerp(partialTick, this.prevY, this.y) - cameraPos.y;
            double renderZ = Mth.lerp(partialTick, this.prevZ, this.z) - cameraPos.z;

            poseStack.pushPose();
            try {
                poseStack.translate(renderX, renderY + 0.1, renderZ);
                poseStack.scale(particleScale, particleScale, particleScale);
                poseStack.translate(size / 2.0f, size / 2.0f, size / 2.0f);
                poseStack.mulPose(Axis.YP.rotationDegrees(-camera.getYRot()));
                poseStack.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
                poseStack.mulPose(Axis.ZP.rotationDegrees(nextRotation()));
                poseStack.translate(-size / 2.0f, -size / 2.0f, -size / 2.0f);

                Matrix4f matrix = poseStack.last().pose();
                int argb = this.particleColor.getRGB();
                buffer.vertex(matrix, 0.0f, size, 0.0f).uv(0.0f, 1.0f).color(argb).endVertex();
                buffer.vertex(matrix, size, size, 0.0f).uv(1.0f, 1.0f).color(argb).endVertex();
                buffer.vertex(matrix, size, 0.0f, 0.0f).uv(1.0f, 0.0f).color(argb).endVertex();
                buffer.vertex(matrix, 0.0f, 0.0f, 0.0f).uv(0.0f, 0.0f).color(argb).endVertex();
            } finally {
                poseStack.popPose();
            }
        }

        private float nextRotation() {
            long now = System.currentTimeMillis();
            float delta = Math.max(0.0f, (now - this.lastRenderTime) / 1000.0f);
            this.lastRenderTime = now;
            this.rotationAngle += delta * this.rotationSpeed;
            return this.rotationAngle;
        }

        private boolean isSolidBlock(double blockX, double blockY, double blockZ) {
            BlockState state = mc.level.getBlockState(BlockPos.containing(blockX, blockY, blockZ));
            return !state.isAir() && !state.is(Blocks.WATER) && !state.is(Blocks.LAVA);
        }
    }
}
