package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.EntityRemoveEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.SettingVisibility;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.settings.impl.StringListSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon Mas Effects ported to OpenZen / Minecraft 1.20.1.
 *
 * <p>The original used 26.2 render pipelines, Gizmos and PNG sequence-frame asset textures; this
 * port loads the shipped Epsilon textures through their epsilon {@link ResourceLocation}s and
 * draws one textured-coloured quad batch per frame through {@link RenderEvent}. The modded-only
 * mace and Breach are detected by registry/NBT name because their constants do not exist in
 * 1.20.1, and the level-event hook is fed by {@link ClientboundLevelEventPacket} instead of a
 * mixin.</p>
 */
public class EpsilonMasEffects extends Module {

    public static EpsilonMasEffects INSTANCE;

    /** EntityEvent.PROTECTED_FROM_DEATH (TOTEM) is byte 35; the 1.20.1 class has no named field. */
    private static final byte PROTECTED_FROM_DEATH_EVENT = 35;
    /** LevelEvent.PARTICLES_SMASH_ATTACK was introduced after 1.20.1 with this stable id. */
    private static final int SMASH_ATTACK_EVENT = 2013;

    private static final int MAX_PARTICLES = 8192;
    private static final Set<Item> DIAMOND_ARMOR = Set.of(
            Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE,
            Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
    private static final Set<Item> NETHERITE_ARMOR = Set.of(
            Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE,
            Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS);

    private final BooleanSetting windParticles = new BooleanSetting("Wind Particles", true);
    private final BooleanSetting customTotemEffect = new BooleanSetting("Custom Totem Effect", true);
    private final NumberSetting totemEffectOpacity = new NumberSetting(
            "Totem Effect Opacity", 1.0, 0.0, 1.0, 0.05, customTotemEffect::getValue);
    private final BooleanSetting playerDeathEffect = new BooleanSetting("Player Death Effect", true);
    private final BooleanSetting pearlTrailParticles = new BooleanSetting("Pearl Trail Particles", true);
    private final NumberSetting pearlTrailOpacity = new NumberSetting(
            "Pearl Trail Opacity", 0.5, 0.0, 1.0, 0.05, pearlTrailParticles::getValue);
    private final BooleanSetting glideIcon = new BooleanSetting("Glide Icon", true);

    private final BooleanSetting maceShockwave = new BooleanSetting("Mace Shockwave", true);
    private final NumberSetting maceShockwaveSize = new NumberSetting(
            "Mace Shockwave Size", 1.0, 0.1, 3.0, 0.05, maceShockwave::getValue);
    private final NumberSetting maceShockwaveOpacity = new NumberSetting(
            "Mace Shockwave Opacity", 1.0, 0.0, 1.0, 0.05);
    private final BooleanSetting maceSpark = new BooleanSetting("Mace Spark", true);
    private final BooleanSetting maceFlash = new BooleanSetting("Mace Flash", true);
    private final BooleanSetting shieldEffect = new BooleanSetting("Shield Effect", true);
    private final BooleanSetting armorParticles = new BooleanSetting("Armor Particles", true);
    private final BooleanSetting legacyMaceShockwave = new BooleanSetting(
            "Legacy Mace Shockwave", false, maceShockwave::getValue);

    private final BooleanSetting customHitbox = new BooleanSetting("Custom Hitbox", true);
    private final BooleanSetting pearlHitboxColors = new BooleanSetting(
            "Pearl Hitbox Colors", true, customHitbox::getValue);
    private final SettingVisibility hitboxColorsVisible =
            () -> customHitbox.getValue() && pearlHitboxColors.getValue();
    private final StringListSetting pearlAllies = new StringListSetting("Pearl Allies", List.of(), hitboxColorsVisible);
    private final ColorSetting selfPearlColor = new ColorSetting(
            "Self Pearl Color", new Color(255, 255, 0, 179), hitboxColorsVisible);
    private final ColorSetting allyPearlColor = new ColorSetting(
            "Ally Pearl Color", new Color(0, 0, 255, 179), hitboxColorsVisible);
    private final ColorSetting otherPearlColor = new ColorSetting(
            "Other Pearl Color", new Color(255, 0, 0, 179), hitboxColorsVisible);
    private final NumberSetting mobHitboxOpacity = new NumberSetting(
            "Mob Hitbox Opacity", 0.3, 0.0, 1.0, 0.05, customHitbox::getValue);
    private final NumberSetting playerHitboxOpacity = new NumberSetting(
            "Player Hitbox Opacity", 1.0, 0.0, 1.0, 0.05, customHitbox::getValue);
    private final NumberSetting hitboxFadeDistance = new NumberSetting(
            "Hitbox Fade Distance", 15.0, 0.0, 64.0, 0.5, customHitbox::getValue);
    private final NumberSetting projectileFadeDistance = new NumberSetting(
            "Projectile Fade Distance", 5.0, 0.0, 64.0, 0.5, customHitbox::getValue);

    private final ParticleRenderer particleRenderer = new ParticleRenderer();

    public EpsilonMasEffects() {
        super("Mas Effects", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        this.particleRenderer.clear();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        this.particleRenderer.tick();

        if (this.playerDeathEffect.getValue()) {
            for (Player player : mc.level.players()) {
                if (player.deathTime == 1) {
                    this.particleRenderer.spawnDeath(player.position());
                }
            }
        }

        if (this.pearlTrailParticles.getValue()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity instanceof ThrownEnderpearl pearl) {
                    this.particleRenderer.spawnPearlTrail(pearl);
                }
            }
        }
    }

    /** OpenZen dispatches EntityRemoveEvent(dead=false) at the head of Player.attack. */
    @EventTarget
    public void onAttack(EntityRemoveEvent event) {
        if (event.dead() || mc == null || mc.player == null || mc.level == null) {
            return;
        }
        ItemStack held = mc.player.getMainHandItem();
        if (!isMace(held)) {
            return;
        }

        Entity victim = event.entity();
        boolean shielding = victim instanceof Player player
                && mc.player.fallDistance >= 1.5F
                && isShielding(mc.player, player);

        if (shielding && this.shieldEffect.getValue()) {
            this.particleRenderer.spawnShieldWave((Player) victim);
        } else if (victim instanceof LivingEntity living
                && this.armorParticles.getValue()
                && mc.player.fallDistance > 1.5F
                && hasBreach(held)) {
            this.particleRenderer.spawnArmorParticles(living);
        }
    }

    @EventTarget
    public void onPacket(ReceivePacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundEntityEventPacket packet
                && packet.getEventId() == PROTECTED_FROM_DEATH_EVENT
                && this.customTotemEffect.getValue()) {
            mc.execute(() -> {
                if (!isEnabled() || !this.customTotemEffect.getValue() || mc.level == null) {
                    return;
                }
                Entity entity = packet.getEntity(mc.level);
                if (entity != null) {
                    this.particleRenderer.spawnTotem(entity);
                }
            });
        } else if (event.getPacket() instanceof ClientboundLevelEventPacket packet) {
            BlockPos pos = packet.getPos();
            onLevelEvent(packet.getType(), Vec3.atCenterOf(pos).add(0.0, 0.5, 0.0));
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        PoseStack poseStack = event.poseStack();
        this.particleRenderer.render(poseStack, event.partialTick());
        if (this.customHitbox.getValue()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                renderCustomHitbox(entity, event.partialTick(), poseStack);
            }
        }
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (mc == null || mc.player == null || !this.glideIcon.getValue() || !mc.player.isFallFlying()) {
            return;
        }
        int size = 9;
        int x = event.guiGraphics().guiWidth() / 2 - 5;
        int y = event.guiGraphics().guiHeight() / 2 + 7;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            RenderUtil.drawTexture(Tex.ELYTRA_ICON.frame(0), event.poseStack(),
                    x, y, size, size, 1.0F, 0xFFFFFFFF);
        } finally {
            RenderSystem.disableBlend();
        }
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        this.particleRenderer.clear();
    }

    /** Fed from ClientboundLevelEventPacket; the original received this from a ClientLevel mixin. */
    public void onLevelEvent(int type, Vec3 position) {
        if (!isEnabled() || type != SMASH_ATTACK_EVENT) {
            return;
        }
        this.particleRenderer.spawnSlam(position, 5.0);
    }

    /** The 1.20.1 client has no gust-seed particle or OpenZen event that dispatches this hook. */
    public void onWindSeed(double x, double y, double z) {
        if (isEnabled() && this.windParticles.getValue()) {
            this.particleRenderer.spawnWindWave(new Vec3(x, y, z), 0.3F, 1.0F, 5.0F);
        }
    }

    /** Drawn from RenderEvent; the Epsilon mixin called this once per entity hitbox pass. */
    public boolean renderCustomHitbox(Entity entity, float partialTicks, PoseStack poseStack) {
        if (!isEnabled() || !this.customHitbox.getValue() || mc == null || mc.player == null) {
            return false;
        }
        if (entity instanceof Player) {
            float fade = distanceFade(entity, this.hitboxFadeDistance.getValue().floatValue());
            int color = argbFromFloat((1.0F - fade) * this.playerHitboxOpacity.getValue().floatValue(),
                    1.0F, 1.0F, 1.0F);
            drawHitbox(entity, partialTicks, color, poseStack);
            return true;
        }
        if (entity instanceof ThrownEnderpearl pearl) {
            float fade = distanceFade(entity, this.projectileFadeDistance.getValue().floatValue());
            Color selected = this.pearlHitboxColors.getValue() ? pearlColor(pearl) : new Color(255, 255, 0);
            int alpha = Math.round(fade * selected.getAlpha());
            drawHitbox(entity, partialTicks, argb(alpha, selected.getRed(), selected.getGreen(),
                    selected.getBlue()), poseStack);
            return true;
        }
        if (isWindCharge(entity)) {
            float fade = distanceFade(entity, this.projectileFadeDistance.getValue().floatValue());
            drawHitbox(entity, partialTicks, argbFromFloat(fade, 0.9F, 0.9F, 1.0F), poseStack);
            return true;
        }
        if (entity instanceof LivingEntity) {
            float fade = distanceFade(entity, this.hitboxFadeDistance.getValue().floatValue());
            int color = argbFromFloat((1.0F - fade) * this.mobHitboxOpacity.getValue().floatValue(),
                    1.0F, 1.0F, 1.0F);
            drawHitbox(entity, partialTicks, color, poseStack);
            return true;
        }
        return false;
    }

    /**
     * Consumed by ScreenEffectRendererPatch's shared totem predicate, which is
     * applied at 1.20.1's real vanilla totem hook in GameRendererPatch.
     */
    public boolean shouldHideVanillaTotemParticles() {
        return isEnabled() && this.customTotemEffect.getValue();
    }

    public float getMaceShockwaveOpacity() {
        return this.maceShockwaveOpacity.getValue().floatValue();
    }

    public float getTotemEffectOpacity() {
        return this.totemEffectOpacity.getValue().floatValue();
    }

    public float getPearlTrailOpacity() {
        return this.pearlTrailOpacity.getValue().floatValue();
    }

    public boolean isMaceShockwaveEnabled() {
        return this.maceShockwave.getValue();
    }

    public float getMaceShockwaveSize() {
        return this.maceShockwaveSize.getValue().floatValue();
    }

    public boolean isLegacyMaceShockwave() {
        return this.legacyMaceShockwave.getValue();
    }

    public boolean isMaceSparkEnabled() {
        return this.maceSpark.getValue();
    }

    public boolean isMaceFlashEnabled() {
        return this.maceFlash.getValue();
    }

    private boolean isShielding(Player attacker, Player victim) {
        if (!victim.isBlocking()) {
            return false;
        }
        Vec3 toAttacker = attacker.position().subtract(victim.position());
        toAttacker = new Vec3(toAttacker.x, 0.0, toAttacker.z).normalize();
        float yaw = victim.getYHeadRot() * Mth.DEG_TO_RAD;
        Vec3 shieldDirection = new Vec3(-Mth.sin(yaw), 0.0, Mth.cos(yaw));
        return toAttacker.dot(shieldDirection) > 0.0;
    }

    private float distanceFade(Entity entity, float startDistance) {
        return Mth.clamp((mc.player.distanceTo(entity) - startDistance) / 20.0F, 0.0F, 1.0F);
    }

    private Color pearlColor(ThrownEnderpearl pearl) {
        Entity owner = pearl.getOwner();
        if (owner != null && owner.getUUID().equals(mc.player.getUUID())) {
            return this.selfPearlColor.getValue();
        }
        if (owner != null && this.pearlAllies.getValue().contains(owner.getScoreboardName())) {
            return this.allyPearlColor.getValue();
        }
        return this.otherPearlColor.getValue();
    }

    private void drawHitbox(Entity entity, float partialTicks, int color, PoseStack poseStack) {
        Vec3 offset = entity.getPosition(partialTicks).subtract(entity.position());
        AABB box = entity.getBoundingBox().move(offset);
        Color outline = new Color(color, true);
        RenderUtil.drawColoredBox(box, poseStack, outline, outline);
    }

    /** 1.20.1 has no Items.MACE / WindCharge; name checks keep modded variants working. */
    private static boolean isMace(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getPath().contains("mace");
    }

    private static boolean isWindCharge(Entity entity) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id.getPath().contains("wind_charge");
    }

    private static boolean hasBreach(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return false;
        }
        ListTag enchantments = tag.getList("Enchantments", Tag.TAG_COMPOUND);
        for (int i = 0; i < enchantments.size(); i++) {
            CompoundTag enchantment = enchantments.getCompound(i);
            if (enchantment.getString("id").contains("breach")) {
                return true;
            }
        }
        return false;
    }

    private static int argb(int alpha, int red, int green, int blue) {
        return (clampByte(alpha) << 24) | (clampByte(red) << 16)
                | (clampByte(green) << 8) | clampByte(blue);
    }

    private static int argbFromFloat(float alpha, float red, float green, float blue) {
        return argb((int) (alpha * 255.0F), (int) (red * 255.0F),
                (int) (green * 255.0F), (int) (blue * 255.0F));
    }

    private static int clampByte(int value) {
        return Math.max(0, Math.min(255, value));
    }

    /** Directory holding the original Epsilon particle sequence frames. */
    private static final String PARTICLE_TEXTURE_PATH = "textures/maseffects/particle/";

    private static ResourceLocation particleFrame(String name, int frame) {
        return new ResourceLocation("epsilon", PARTICLE_TEXTURE_PATH + name + "_" + frame + ".png");
    }

    private static ResourceLocation particleTexture(String name) {
        return new ResourceLocation("epsilon", PARTICLE_TEXTURE_PATH + name + ".png");
    }

    private static ResourceLocation[] particleFrames(String name, int count) {
        ResourceLocation[] frames = new ResourceLocation[count];
        for (int i = 0; i < count; i++) {
            frames[i] = particleFrame(name, i);
        }
        return frames;
    }

    /** The original Epsilon textures, addressed by their epsilon resource locations. */
    private enum Tex {
        SHOCKWAVE(particleFrames("shockwave", 5)),
        WINDWAVE(particleFrames("windwave", 3)),
        REVIVE(particleFrames("revive", 3)),
        REVIVE_SPARK(particleFrames("revive_spark", 5)),
        DEATH_SKULL(particleFrames("skull", 6)),
        DEATH_SPARK(particleFrames("vapor", 4)),
        PEARL_TRAIL(particleFrames("trail", 4)),
        DIAMOND_SCRAP(particleTexture("diamond_scrap_0")),
        NETHERITE_SCRAP(particleTexture("netherite_scrap_0")),
        SHIELD_WAVE(particleTexture("shockwave")),
        FLICK(particleTexture("spark_0")),
        FLASH(particleTexture("flash")),
        ELYTRA_ICON(new ResourceLocation("epsilon", "textures/maseffects/hud/elytra_icon.png"));

        public final int frames;
        private final ResourceLocation[] locations;
        private final AbstractTexture[] textures;

        Tex(ResourceLocation... locations) {
            this.locations = locations;
            this.frames = locations.length;
            this.textures = new AbstractTexture[locations.length];
        }

        ResourceLocation frame(int index) {
            int safeIndex = Mth.clamp(index, 0, this.locations.length - 1);
            AbstractTexture texture = mc.getTextureManager().getTexture(this.locations[safeIndex]);
            if (this.textures[safeIndex] != texture) {
                texture.setFilter(true, false);
                this.textures[safeIndex] = texture;
            }
            return this.locations[safeIndex];
        }
    }

    private final class ParticleRenderer {
        private final List<EffectParticle> particles = new ArrayList<>();
        private final ConcurrentLinkedQueue<EffectParticle> pendingParticles = new ConcurrentLinkedQueue<>();
        private final RandomSource random = RandomSource.create();

        void tick() {
            drainPending();
            this.particles.removeIf(EffectParticle::tick);
        }

        void render(PoseStack poseStack, float partialTick) {
            drainPending();
            if (this.particles.isEmpty()) {
                return;
            }
            Camera camera = mc.gameRenderer.getMainCamera();
            Quaternionf cameraRotation = camera.rotation();
            Vec3 cameraPosition = camera.getPosition();

            Map<ResourceLocation, List<EffectParticle>> batches = new LinkedHashMap<>();
            for (EffectParticle particle : this.particles) {
                if (!particle.shouldRender()) {
                    continue;
                }
                batches.computeIfAbsent(particle.currentTexture(), ignored -> new ArrayList<>()).add(particle);
            }
            if (batches.isEmpty()) {
                return;
            }

            // Snapshot every state this pass mutates so a mid-frame failure cannot
            // leave the renderer in a broken state for subsequent frames.
            boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
            int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean prevDepthMask = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0;
            boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            float[] prevShaderColor = RenderSystem.getShaderColor().clone();
            ShaderInstance prevShader = RenderSystem.getShader();

            BufferBuilder builder = Tesselator.getInstance().getBuilder();
            try {
                RenderSystem.enableBlend();
                RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                RenderSystem.depthMask(false);
                RenderSystem.disableDepthTest();
                RenderSystem.disableCull();
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                for (Map.Entry<ResourceLocation, List<EffectParticle>> entry : batches.entrySet()) {
                    RenderSystem.setShaderTexture(0, entry.getKey());
                    builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                    for (EffectParticle particle : entry.getValue()) {
                        particle.render(poseStack, builder, partialTick, cameraRotation, cameraPosition);
                    }
                    BufferUploader.drawWithShader(builder.end());
                }
            } finally {
                if (builder.building()) {
                    builder.end().release();
                }
                RenderSystem.depthMask(prevDepthMask);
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
                if (prevCull) {
                    RenderSystem.enableCull();
                } else {
                    RenderSystem.disableCull();
                }
                RenderSystem.setShaderColor(
                        prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
                RenderSystem.setShader(() -> prevShader);
            }
        }

        void clear() {
            this.particles.clear();
            this.pendingParticles.clear();
        }

        void spawnSlam(Vec3 position, double size) {
            float clampedSize = Mth.clamp((float) size, 1.0F, 10.0F);
            if (isMaceShockwaveEnabled()) {
                add(new ShockwaveParticle(position, Tex.SHOCKWAVE, 0.8F, 0.8F,
                        1.5F * getMaceShockwaveSize() * clampedSize, false));
                add(new ShockwaveParticle(position, Tex.SHOCKWAVE, 0.4F, 1.0F,
                        0.35F * getMaceShockwaveSize() * clampedSize, false));
                if (!isLegacyMaceShockwave()) {
                    spawnWindWave(position, 0.8F, 0.8F, 1.75F * getMaceShockwaveSize() * clampedSize);
                }
            }

            Vec3 offset = new Vec3(ParticleRenderer.this.random(-0.6F, 0.6F),
                    ParticleRenderer.this.random(-1.2F, 1.2F),
                    ParticleRenderer.this.random(-0.6F, 0.6F));
            if (isMaceSparkEnabled()) {
                add(new FlickParticle(position.add(offset.x, offset.y + 0.9F, offset.z), 0.5F));
                add(new FlickParticle(position.add(offset.x, offset.y + 0.9F, offset.z), 0.2F));
            }
            if (isMaceFlashEnabled()) {
                add(new FlashParticle(position));
            }
        }

        void spawnWindWave(Vec3 position, float scaler, float opacity, float size) {
            add(new ShockwaveParticle(position, Tex.WINDWAVE, scaler, opacity, size, true));
        }

        void spawnShieldWave(Player shielder) {
            EntityDimensions dimensions = shielder.getDimensions(shielder.getPose());
            Vec3 height = new Vec3(0.0, dimensions.height * 0.6F, 0.0);
            Vec3 position = shielder.position().add(height).add(shielder.getLookAngle().scale(0.5));
            add(new ShieldWaveParticle(position));
        }

        void spawnArmorParticles(LivingEntity entity) {
            Map<EquipmentSlot, ItemStack> armor = new EnumMap<>(EquipmentSlot.class);
            armor.put(EquipmentSlot.HEAD, entity.getItemBySlot(EquipmentSlot.HEAD));
            armor.put(EquipmentSlot.CHEST, entity.getItemBySlot(EquipmentSlot.CHEST));
            armor.put(EquipmentSlot.LEGS, entity.getItemBySlot(EquipmentSlot.LEGS));
            armor.put(EquipmentSlot.FEET, entity.getItemBySlot(EquipmentSlot.FEET));

            EntityDimensions dimensions = entity.getDimensions(entity.getPose());
            Vec3 size = new Vec3(dimensions.width, dimensions.height / 4.0F, dimensions.width);
            for (Map.Entry<EquipmentSlot, ItemStack> entry : armor.entrySet()) {
                Tex texture = armorTexture(entry.getValue());
                if (texture == null) {
                    continue;
                }
                double yOffset = switch (entry.getKey()) {
                    case HEAD, LEGS -> size.y * 3.0;
                    case CHEST -> size.y * 2.0;
                    default -> 0.0;
                };
                spawnScraps(entity.position().add(0.0, yOffset, 0.0), size, texture, random.nextInt(3));
            }
        }

        void spawnTotem(Entity entity) {
            Vec3 position = entity.position().add(0.0,
                    entity.getDimensions(entity.getPose()).height / 2.0F, 0.0);
            for (int i = 1; i < 18; i++) {
                add(new ReviveParticle(position, entity.getId(), 2.5F));
            }
            for (int i = 1; i < 100; i++) {
                add(new ReviveSparkParticle(position, entity.getId()));
            }
        }

        void spawnDeath(Vec3 position) {
            add(new DeathSkullParticle(position));
            for (int i = 0; i < 30; i++) {
                add(new DeathSparkParticle(position));
            }
        }

        void spawnPearlTrail(ThrownEnderpearl pearl) {
            Vec3 motion = pearl.getDeltaMovement().normalize().scale(0.05F);
            Vec3 position = pearl.position();
            for (int i = 0; i < 3; i++) {
                add(new PearlTrailParticle(position, motion));
            }
        }

        private void spawnScraps(Vec3 position, Vec3 size, Tex texture, int count) {
            for (int i = 0; i <= count; i++) {
                Vec3 offset = new Vec3(
                        random((float) -size.x / 2.0F, (float) size.x / 2.0F),
                        random(0.0F, (float) size.y),
                        random((float) -size.x / 2.0F, (float) size.x / 2.0F));
                Vec3 motion = new Vec3(random(-0.08F, 0.08F), random(0.04F, 0.15F),
                        random(-0.08F, 0.08F));
                add(new ScrapParticle(position.add(offset), motion, texture));
            }
        }

        private Tex armorTexture(ItemStack stack) {
            Item item = stack.getItem();
            if (DIAMOND_ARMOR.contains(item)) {
                return Tex.DIAMOND_SCRAP;
            }
            if (NETHERITE_ARMOR.contains(item)) {
                return Tex.NETHERITE_SCRAP;
            }
            return null;
        }

        private void add(EffectParticle particle) {
            this.pendingParticles.add(particle);
        }

        private void drainPending() {
            EffectParticle particle;
            while ((particle = this.pendingParticles.poll()) != null) {
                if (this.particles.size() >= MAX_PARTICLES) {
                    this.particles.remove(0);
                }
                this.particles.add(particle);
            }
        }

        private float random(float min, float max) {
            return min + this.random.nextFloat() * (max - min);
        }

        private int randomInclusive(int min, int max) {
            return min + this.random.nextInt(max - min + 1);
        }

        private abstract class EffectParticle {
            protected double xo;
            protected double yo;
            protected double zo;
            protected double x;
            protected double y;
            protected double z;
            protected double xd;
            protected double yd;
            protected double zd;
            protected int age;
            protected final int lifetime;
            protected float gravity;
            protected float friction = 0.98F;
            protected float size = 0.1F;
            protected float alpha = 1.0F;
            protected float red = 1.0F;
            protected float green = 1.0F;
            protected float blue = 1.0F;
            protected boolean physics;
            protected boolean removed;
            private boolean stoppedByCollision;
            protected final Tex tex;

            protected EffectParticle(Vec3 position, int lifetime, Tex tex) {
                this.x = position.x;
                this.y = position.y;
                this.z = position.z;
                this.xo = x;
                this.yo = y;
                this.zo = z;
                this.lifetime = lifetime;
                this.tex = tex;
            }

            boolean tick() {
                this.xo = this.x;
                this.yo = this.y;
                this.zo = this.z;
                if (this.age++ >= this.lifetime) {
                    return true;
                }
                this.yd -= 0.04 * this.gravity;
                move();
                this.xd *= this.friction;
                this.yd *= this.friction;
                this.zd *= this.friction;
                afterTick();
                return this.removed;
            }

            protected void afterTick() {
            }

            boolean shouldRender() {
                return this.alpha > 0.0F && this.size > 0.0F;
            }

            ResourceLocation currentTexture() {
                return this.tex.frame(frameIndex());
            }

            protected int frameAge() {
                return this.age;
            }

            protected int frameIndex() {
                if (this.tex.frames == 1) {
                    return 0;
                }
                int max = Math.max(1, frameDuration());
                return Mth.clamp(frameAge(), 0, max) * (this.tex.frames - 1) / max;
            }

            protected int frameDuration() {
                return this.lifetime;
            }

            void render(PoseStack poseStack, BufferBuilder builder, float partialTick,
                        Quaternionf cameraRotation, Vec3 cameraPosition) {
                renderPlane(poseStack, builder, partialTick, cameraRotation, cameraPosition);
            }

            final void renderPlane(PoseStack poseStack, BufferBuilder builder, float partialTick,
                                   Quaternionf rotation, Vec3 cameraPosition) {
                double renderX = Mth.lerp(partialTick, this.xo, this.x) - cameraPosition.x;
                double renderY = Mth.lerp(partialTick, this.yo, this.y) - cameraPosition.y;
                double renderZ = Mth.lerp(partialTick, this.zo, this.z) - cameraPosition.z;

                poseStack.pushPose();
                try {
                    poseStack.translate(renderX, renderY, renderZ);
                    poseStack.mulPose(rotation);
                    Matrix4f matrix = poseStack.last().pose();
                    float halfSize = this.size;
                    int color = argbFromFloat(
                            Mth.clamp(this.alpha, 0.0F, 1.0F),
                            Mth.clamp(this.red, 0.0F, 1.0F),
                            Mth.clamp(this.green, 0.0F, 1.0F),
                            Mth.clamp(this.blue, 0.0F, 1.0F));
                    builder.vertex(matrix, -halfSize, -halfSize, 0.0F).uv(0.0F, 1.0F).color(color).endVertex();
                    builder.vertex(matrix, halfSize, -halfSize, 0.0F).uv(1.0F, 1.0F).color(color).endVertex();
                    builder.vertex(matrix, halfSize, halfSize, 0.0F).uv(1.0F, 0.0F).color(color).endVertex();
                    builder.vertex(matrix, -halfSize, halfSize, 0.0F).uv(0.0F, 0.0F).color(color).endVertex();
                } finally {
                    poseStack.popPose();
                }
            }

            protected Entity target(int entityId) {
                return mc.level == null ? null : mc.level.getEntity(entityId);
            }

            private void move() {
                if (this.stoppedByCollision) {
                    return;
                }
                Vec3 movement = new Vec3(this.xd, this.yd, this.zd);
                if (!this.physics || mc.level == null || movement.lengthSqr() >= 10000.0) {
                    this.x += this.xd;
                    this.y += this.yd;
                    this.z += this.zd;
                    return;
                }
                AABB box = new AABB(this.x - 0.1, this.y, this.z - 0.1,
                        this.x + 0.1, this.y + 0.2, this.z + 0.1);
                Vec3 adjusted = Entity.collideBoundingBox(null, movement, box, mc.level, List.<VoxelShape>of());
                this.x += adjusted.x;
                this.y += adjusted.y;
                this.z += adjusted.z;
                if (Math.abs(movement.y) >= 1.0E-5F && Math.abs(adjusted.y) < 1.0E-5F) {
                    this.stoppedByCollision = true;
                }
                if (movement.x != adjusted.x) {
                    this.xd = 0.0;
                }
                if (movement.z != adjusted.z) {
                    this.zd = 0.0;
                }
            }
        }

        private final class ShockwaveParticle extends EffectParticle {
            private final boolean crossed;
            private float scaler;
            private final float sizer;
            private float alphaControl;

            private ShockwaveParticle(Vec3 position, Tex tex, float scaler, float opacity,
                                      float size, boolean crossed) {
                super(position, 40, tex);
                this.scaler = scaler;
                this.alphaControl = opacity;
                this.alpha = Mth.clamp(opacity * getMaceShockwaveOpacity(), 0.0F, 1.0F);
                this.size = 0.5F;
                this.friction = 0.0F;
                this.sizer = size * 0.1F;
                this.crossed = crossed;
            }

            @Override
            protected void afterTick() {
                this.size += this.scaler * this.sizer;
                this.scaler = Mth.clamp(this.scaler - 1.0F / this.lifetime, 0.0F, 1.0F);
                this.alphaControl -= 1.0F / this.lifetime;
                this.alpha = Mth.clamp(this.alphaControl * getMaceShockwaveOpacity(), 0.0F, 1.0F);
            }

            @Override
            protected int frameAge() {
                return Math.min(this.age, this.lifetime / 2);
            }

            @Override
            protected int frameDuration() {
                return this.lifetime / 2;
            }

            @Override
            void render(PoseStack poseStack, BufferBuilder builder, float partialTick,
                        Quaternionf cameraRotation, Vec3 cameraPosition) {
                renderPlane(poseStack, builder, partialTick,
                        new Quaternionf().rotateX((float) Math.PI / 2.0F), cameraPosition);
                if (this.crossed) {
                    renderPlane(poseStack, builder, partialTick,
                            new Quaternionf().rotateY((float) Math.PI / 4.0F)
                                    .rotateX((float) Math.PI / 2.0F), cameraPosition);
                }
            }
        }

        private final class ShieldWaveParticle extends EffectParticle {
            private float scaler = 1.0F;

            private ShieldWaveParticle(Vec3 position) {
                super(position, 30, Tex.SHIELD_WAVE);
                this.size = 0.3F;
                this.friction = 0.0F;
            }

            @Override
            protected void afterTick() {
                this.size += this.scaler * 0.2F;
                this.scaler = Mth.clamp(this.scaler - 1.0F / this.lifetime, 0.0F, 1.0F);
                this.alpha = Mth.clamp(this.alpha - 1.0F / this.lifetime, 0.0F, 1.0F);
            }
        }

        private final class FlickParticle extends EffectParticle {
            private final float scale;
            private float time;

            private FlickParticle(Vec3 position, float scale) {
                super(position, 20, Tex.FLICK);
                this.scale = scale;
                this.friction = 0.0F;
                this.xd = random(-0.04F, 0.04F);
                this.yd = random(0.02F, 0.1F);
                this.zd = random(-0.04F, 0.04F);
            }

            @Override
            protected void afterTick() {
                this.alpha = Mth.clamp((1.0F - this.time) * 1.5F, 0.2F, 1.0F) - 0.2F;
                this.time += 1.0F / this.lifetime;
                this.size = this.alpha * this.scale;
            }
        }

        private final class FlashParticle extends EffectParticle {
            private FlashParticle(Vec3 position) {
                super(position, 48 + ParticleRenderer.this.random.nextInt(12), Tex.FLASH);
                this.size = 0.12F;
                this.alpha = 0.99F;
                this.gravity = 0.1F;
                this.friction = 0.91F;
            }

            @Override
            protected void afterTick() {
                if (this.age > this.lifetime / 2) {
                    this.alpha = 1.0F - ((float) this.age - this.lifetime / 2.0F) / this.lifetime;
                }
            }
        }

        private final class ScrapParticle extends EffectParticle {
            private ScrapParticle(Vec3 position, Vec3 motion, Tex tex) {
                super(position, 20, tex);
                this.gravity = 1.0F;
                this.physics = true;
                this.friction = 1.0F;
                this.xd = motion.x;
                this.yd = motion.y;
                this.zd = motion.z;
            }

            @Override
            protected void afterTick() {
                this.size = (1.0F - (float) this.age / this.lifetime) * 0.35F;
            }
        }

        private final class ReviveParticle extends EffectParticle {
            private final int targetId;
            private final float scale;
            private final float rotX;
            private final float rotZ;
            private float rotY;

            private ReviveParticle(Vec3 position, int targetId, float scale) {
                super(position, 40, Tex.REVIVE);
                this.targetId = targetId;
                this.scale = scale;
                this.alpha = 0.0F;
                this.size = 0.2F;
                this.friction = 0.0F;
                this.rotX = randomInclusive(-180, 180);
                this.rotY = randomInclusive(-180, 180);
                this.rotZ = randomInclusive(-180, 180);
                if (ParticleRenderer.this.random.nextBoolean()) {
                    this.red = 0.0F;
                    this.green = 1.0F;
                    this.blue = 0.0F;
                } else {
                    this.red = 1.0F;
                    this.green = 1.0F;
                    this.blue = 0.0F;
                }
            }

            @Override
            protected void afterTick() {
                Entity target = target(this.targetId);
                if (target != null) {
                    this.x = target.getX();
                    this.y = target.getY() + target.getDimensions(target.getPose()).height / 2.0F;
                    this.z = target.getZ();
                }
                float opacity = getTotemEffectOpacity();
                if (opacity <= 0.0F) {
                    this.alpha = 0.0F;
                    this.size = 0.0F;
                    return;
                }
                this.rotY += 20.0F;
                this.alpha = Mth.clamp((float) Math.sqrt(Math.sin((double) this.age / this.lifetime * Math.PI))
                        / 1.2F, 0.0F, 1.0F) * opacity;
                this.size = this.alpha / opacity * this.scale;
            }

            @Override
            void render(PoseStack poseStack, BufferBuilder builder, float partialTick,
                        Quaternionf cameraRotation, Vec3 cameraPosition) {
                Quaternionf rotation = euler(this.rotZ, this.rotX, -this.rotZ)
                        .mul(euler(0.0F, 0.0F, this.rotY));
                renderPlane(poseStack, builder, partialTick, rotation, cameraPosition);
            }
        }

        private final class ReviveSparkParticle extends EffectParticle {
            private final ResourceLocation frameTexture;
            private final int targetId;

            private ReviveSparkParticle(Vec3 position, int targetId) {
                super(position, randomInclusive(30, 48), Tex.REVIVE_SPARK);
                this.frameTexture = Tex.REVIVE_SPARK.frame(ParticleRenderer.this.random.nextInt(Tex.REVIVE_SPARK.frames));
                this.targetId = targetId;
                this.alpha = getTotemEffectOpacity();
                this.size = 0.1F;
                this.xd = randomInclusive(-10, 10) / 25.0F;
                this.yd = randomInclusive(-10, 10) / 25.0F;
                this.zd = randomInclusive(-10, 10) / 25.0F;
                this.friction = 1.0F;
                this.physics = true;
                if (ParticleRenderer.this.random.nextBoolean()) {
                    this.red = 0.0F;
                    this.green = 1.0F;
                    this.blue = 0.0F;
                } else {
                    this.red = 1.0F;
                    this.green = 1.0F;
                    this.blue = 0.0F;
                }
            }

            @Override
            ResourceLocation currentTexture() {
                return this.frameTexture;
            }

            @Override
            protected void afterTick() {
                Entity target = target(this.targetId);
                if (!(target instanceof LivingEntity living)) {
                    this.alpha = getTotemEffectOpacity();
                    return;
                }
                Vec3 targetDirection = new Vec3(
                        living.getX() - this.x,
                        living.getY() + living.getDimensions(living.getPose()).height / 2.0F - this.y,
                        living.getZ() - this.z).normalize();
                if (this.age >= this.lifetime / 5.0F && this.age < this.lifetime / 4.0F) {
                    this.friction = 0.0F;
                }
                if (this.age >= this.lifetime / 4.0F
                        && living.position().distanceTo(new Vec3(this.x, this.y, this.z)) < 20.0) {
                    this.alpha = Mth.clamp(1.0F - (this.age - this.lifetime / 1.5F) / 20.0F,
                            0.0F, 1.0F) * getTotemEffectOpacity();
                    this.friction = 1.0F;
                    double speed = (this.age - 15) * 0.05F;
                    this.xd = targetDirection.x * speed;
                    this.yd = targetDirection.y * speed;
                    this.zd = targetDirection.z * speed;
                    if (living.position().distanceTo(new Vec3(this.x, this.y, this.z)) < 2.0) {
                        this.removed = true;
                    }
                }
            }
        }

        private final class DeathSkullParticle extends EffectParticle {
            private DeathSkullParticle(Vec3 position) {
                super(position, 58, Tex.DEATH_SKULL);
                this.yd = 0.2;
                this.size = 1.0F;
                this.friction = 1.0F;
            }

            @Override
            protected void afterTick() {
                if (this.age > 30) {
                    this.alpha -= 1.0F / 30.0F;
                }
                this.yd *= 0.95F;
            }

            @Override
            protected int frameAge() {
                return Math.min(this.age, 30);
            }

            @Override
            protected int frameDuration() {
                return 30;
            }
        }

        private final class DeathSparkParticle extends EffectParticle {
            private DeathSparkParticle(Vec3 position) {
                super(position, 20, Tex.DEATH_SPARK);
                this.gravity = -0.1F;
                this.friction = 1.0F;
                this.size = randomInclusive(5, 10) * 0.06F;
                this.xd = randomInclusive(-10, 10) * 0.02F;
                this.zd = randomInclusive(-10, 10) * 0.02F;
            }

            @Override
            protected void afterTick() {
                this.alpha = (1.0F - (float) this.age / this.lifetime) * 0.45F;
                this.xd *= 0.9F;
                this.zd *= 0.9F;
            }
        }

        private final class PearlTrailParticle extends EffectParticle {
            private float alphaControl = 1.0F;

            private PearlTrailParticle(Vec3 position, Vec3 motion) {
                super(position, 10, Tex.PEARL_TRAIL);
                this.xd = motion.x + randomInclusive(-10, 10) * 0.005F;
                this.yd = motion.y + randomInclusive(-10, 10) * 0.005F;
                this.zd = motion.z + randomInclusive(-10, 10) * 0.005F;
                this.friction = 0.98F;
                if (mc.player != null && mc.player.position().distanceTo(position) < 6.0) {
                    this.alphaControl -= 0.8F;
                }
                this.alpha = Mth.clamp(this.alphaControl * getPearlTrailOpacity(), 0.0F, 1.0F);
            }

            @Override
            protected void afterTick() {
                this.size = (1.0F - (float) this.age / this.lifetime) * 0.15F;
                this.alphaControl -= 0.1F;
                if (mc.player != null && mc.player.position().distanceTo(new Vec3(this.x, this.y, this.z)) < 6.0) {
                    this.alphaControl -= 0.8F;
                }
                this.alpha = Mth.clamp(this.alphaControl * getPearlTrailOpacity(), 0.0F, 1.0F);
            }
        }
    }


    private static Quaternionf euler(float x, float y, float z) {
        Quaternionf qx = new Quaternionf().fromAxisAngleDeg(new Vector3f(1.0F, 0.0F, 0.0F), x);
        Quaternionf qy = new Quaternionf().fromAxisAngleDeg(new Vector3f(0.0F, 1.0F, 0.0F), y);
        Quaternionf qz = new Quaternionf().fromAxisAngleDeg(new Vector3f(0.0F, 0.0F, 1.0F), z);
        return qx.mul(qy).mul(qz);
    }
}
