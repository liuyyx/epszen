package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Shaders module to MC 1.20.1 / OpenZen.
 *
 * <p>The source module selects targets and colours; {@code ShaderManager} submits them into an
 * outline RenderTarget and runs one of five fragment shaders (Default, Smoke, Gradient, Snow,
 * Fade) or a two-pass gaussian Glow over it. This port keeps every source setting and colour
 * rule and implements the same offscreen chain in {@link EpsilonShaderPipeline}: target geometry
 * is drawn into a depth-tested mask framebuffer, one fullscreen ShaderInstance pass reads
 * that texture, and the result is alpha-blended onto the main render target. GLSL is a plain
 * uniform version of the 26.2 std140 shaders; GLSL 150 has no std140 UBO syntax.</p>
 *
 * <p>Hands are captured by replaying 1.20.1's own first-person hand pass into a third
 * mask target from {@code ItemInHandRendererPatch}; the source instead redirects the
 * 26.2 outline submit target during that pass. Both keep the real hands on the main
 * target and composite a separate Hands settings bag afterwards. Each of the three
 * masks is composited with its own settings; outline colour is supplied per rendered
 * entity for the entity mask instead of through a 26.2 submit-node colour argument.</p>
 */
public class EpsilonShaders extends Module {

    public static EpsilonShaders INSTANCE;

    public enum OutlineMode {
        Outline,
        Glow
    }

    public enum GlowColorMode {
        Solid,
        Gradient
    }

    /** Local mirror of the 26.2 {@code ShaderManager.Shader} option names, kept for the settings. */
    public enum ShaderMode {
        Default,
        Smoke,
        Gradient,
        Snow,
        Fade
    }

    // Targets
    public final BooleanSetting hands = new BooleanSetting("Hands", true);
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting self = new BooleanSetting("Self", true, players::getValue);
    private final BooleanSetting friends = new BooleanSetting("Friends", true);
    private final BooleanSetting crystals = new BooleanSetting("Crystals", true);
    private final BooleanSetting chests = new BooleanSetting("Chests", true);
    private final BooleanSetting creatures = new BooleanSetting("Creatures", false);
    private final BooleanSetting monsters = new BooleanSetting("Monsters", false);
    private final BooleanSetting ambients = new BooleanSetting("Ambients", false);
    private final BooleanSetting others = new BooleanSetting("Others", false);
    public final NumberSetting maxRange = new NumberSetting("Max Range", 64, 16, 256, 1,
            () -> hasEntityTargets() || chests.getValue());

    // Entity Shader
    public final ShaderSettings entityShader = new ShaderSettings("", () -> hasEntityTargets());
    public final ColorSetting friendsColor = new ColorSetting("Friends Color", new Color(0x30FF00),
            friends::getValue);

    // Hands / Chest shaders
    public final ShaderSettings handsShader = new ShaderSettings("Hands ", hands::getValue);
    public final ShaderSettings chestShader = new ShaderSettings("Chest ", chests::getValue);

    public EpsilonShaders() {
        super("Shaders", Category.RENDER);
        INSTANCE = this;
        // Shaders live in ShaderSettings, which Module.registerSettings() cannot see.
        addShaderSettings(entityShader);
        addShaderSettings(handsShader);
        addShaderSettings(chestShader);
    }

    private void addShaderSettings(ShaderSettings settings) {
        for (Setting<?> setting : settings.ownSettings) {
            addSetting(setting);
        }
    }

    /** Distance + target filter for block-entity chest outlines. */
    public boolean shouldRenderChest(BlockPos blockPos) {
        if (mc.player == null || blockPos == null) {
            return false;
        }
        double range = maxRange.getValue().doubleValue();
        return chests.getValue() && mc.player.blockPosition().distSqr(blockPos) <= range * range;
    }

    /** The source module's entity target filter, unchanged. */
    public boolean shouldRender(Entity entity) {
        if (mc.player == null || entity == null) {
            return false;
        }
        if (mc.player.distanceToSqr(entity.position()) > maxRange.getValue().doubleValue()
                * maxRange.getValue().doubleValue()) {
            return false;
        }
        if (entity instanceof Player player) {
            if (player == mc.player && !self.getValue()) {
                return false;
            }
            if (isFriendly(player)) {
                return friends.getValue();
            }
            return players.getValue();
        }
        if (entity instanceof EndCrystal) {
            return crystals.getValue();
        }
        MobCategory category = entity.getType().getCategory();
        if (category == MobCategory.CREATURE || category == MobCategory.WATER_CREATURE) {
            return creatures.getValue();
        }
        if (category == MobCategory.MONSTER) {
            return monsters.getValue();
        }
        if (category == MobCategory.AMBIENT || category == MobCategory.WATER_AMBIENT) {
            return ambients.getValue();
        }
        return others.getValue();
    }

    public int getOutlineColor(ShaderSettings settings) {
        if (settings.outlineMode.is(OutlineMode.Glow.name())) {
            Color glowColor = settings.glowColorMode.is(GlowColorMode.Gradient.name())
                    ? settings.glowColor1.getValue()
                    : settings.glowColor.getValue();
            return glowColor.getRGB();
        }
        return settings.outlineColor.getValue().getRGB();
    }

    public int getOutlineColor(Entity entity, ShaderSettings settings) {
        if (settings == entityShader && isFriendly(entity)) {
            return friendsColor.getValue().getRGB();
        }
        return getOutlineColor(settings);
    }

    private boolean isFriendly(Entity entity) {
        return entity != mc.player && entity instanceof Player player
                && EpsilonClientSetting.INSTANCE != null
                && EpsilonClientSetting.INSTANCE.isFriendly(player);
    }

    private boolean hasEntityTargets() {
        return players.getValue() || friends.getValue() || crystals.getValue() || creatures.getValue()
                || monsters.getValue() || ambients.getValue() || others.getValue();
    }

    private EpsilonShaderPipeline pipeline;

    /** Set while the replayed hand pass draws into the mask, so its TAIL hook cannot recurse. */
    private boolean capturingHands;

    @Override
    protected void onDisable() {
        if (pipeline != null) {
            pipeline.close();
        }
    }

    /**
     * RenderEvent fires at the tail of LevelRenderer.renderLevel: the world is already in the main
     * target, so its depth can be copied into the mask target for correct occlusion. Target geometry
     * is drawn into that offscreen target and the fullscreen shader chain composites it back.
     */
    @EventTarget
    public void onRender(RenderEvent event) {
        if (!isEnabled() || INSTANCE == null) {
            return;
        }
        if (mc.player == null || mc.level == null || mc.gameRenderer == null
                || (!hasEntityTargets() && !chests.getValue())) {
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        Window window = mc.getWindow();
        if (main == null || window == null) {
            return;
        }
        EpsilonShaderPipeline chain = preparePipeline(window);
        if (chain == null) {
            return;
        }

        GlState state = saveGlState();
        PoseStack poseStack = event.poseStack();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        try {
            RenderSystem.disableBlend();
            if (hasEntityTargets()) {
                chain.beginCapture(chain.entityMask(), main);
                for (Entity entity : mc.level.entitiesForRendering()) {
                    if (!shouldRender(entity)) {
                        continue;
                    }
                    Color color = new Color(getOutlineColor(entity, entityShader), true);
                    if (entity instanceof LivingEntity living) {
                        RenderSystem.setShaderColor(color.getRed() / 255.0f,
                                color.getGreen() / 255.0f, color.getBlue() / 255.0f, 1.0f);
                        renderMaskLiving(living, event.partialTick(), camera, poseStack, buffer, color);
                    } else if (entity instanceof EndCrystal crystal) {
                        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
                        AABB box = crystal.getBoundingBox().move(-camera.x, -camera.y, -camera.z);
                        RenderUtil.drawFilledColoredBox(box, poseStack, color, color);
                    }
                }
                buffer.endBatch();
                chain.finishCapture(chain.entityMask(), main, params(entityShader, true));
            }
            if (chests.getValue()) {
                chain.beginCapture(chain.chestMask(), main);
                renderChestMasks(event.partialTick(), poseStack, camera, buffer);
                buffer.endBatch();
                chain.finishCapture(chain.chestMask(), main, params(chestShader, false));
            }
        } finally {
            main.bindWrite(true);
            RenderSystem.viewport(0, 0, main.width, main.height);
            restoreGlState(state);
        }
    }

    /**
     * 1.20.1 draws hands in immediate mode after the level's depth clear, while 26.2
     * reroutes its outline submit target. Replaying the identical vanilla call into a
     * third mask keeps the real hands on the main target and captures both arms, held
     * items and any replacement arm geometry with exactly the original pose.
     */
    public void onRenderHands(float partialTick, PoseStack poseStack,
                              MultiBufferSource.BufferSource buffer, LocalPlayer player,
                              int packedLight) {
        if (capturingHands || !isEnabled() || !hands.getValue()
                || mc == null || mc.player == null || mc.gameRenderer == null) {
            return;
        }
        RenderTarget main = mc.getMainRenderTarget();
        Window window = mc.getWindow();
        if (main == null || window == null) {
            return;
        }
        EpsilonShaderPipeline chain = preparePipeline(window);
        if (chain == null) {
            return;
        }
        // renderHandsWithItems applies two view rotations without popping them, so
        // replay through a copied pose and leave the game's stack untouched.
        PoseStack maskPose = new PoseStack();
        maskPose.last().pose().set(poseStack.last().pose());
        maskPose.last().normal().set(poseStack.last().normal());

        GlState state = saveGlState();
        capturingHands = true;
        try {
            chain.beginHandsCapture(chain.handsMask());
            mc.gameRenderer.itemInHandRenderer.renderHandsWithItems(
                    partialTick, maskPose, buffer, player, packedLight);
            buffer.endBatch();
            chain.finishHandsCapture(main, params(handsShader, false));
        } finally {
            capturingHands = false;
            main.bindWrite(true);
            RenderSystem.viewport(0, 0, main.width, main.height);
            restoreGlState(state);
        }
    }

    private EpsilonShaderPipeline preparePipeline(Window window) {
        if (pipeline == null) {
            pipeline = new EpsilonShaderPipeline();
        }
        return pipeline.prepare(window.getWidth(), window.getHeight()) ? pipeline : null;
    }

    private static GlState saveGlState() {
        GlState state = new GlState();
        state.blend = GL11.glIsEnabled(GL11.GL_BLEND);
        state.srcRgb = GL14.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        state.dstRgb = GL14.glGetInteger(GL14.GL_BLEND_DST_RGB);
        state.srcAlpha = GL14.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        state.dstAlpha = GL14.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        state.depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        state.depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        state.depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        state.cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        state.shader = RenderSystem.getShader();
        state.color = RenderSystem.getShaderColor().clone();
        state.texture = RenderSystem.getShaderTexture(0);
        return state;
    }

    private static void restoreGlState(GlState state) {
        RenderSystem.setShader(() -> state.shader);
        RenderSystem.setShaderColor(state.color[0], state.color[1], state.color[2], state.color[3]);
        RenderSystem.setShaderTexture(0, state.texture);
        if (state.blend) {
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(state.srcRgb, state.dstRgb, state.srcAlpha, state.dstAlpha);
        } else {
            RenderSystem.disableBlend();
        }
        if (state.depth) {
            RenderSystem.enableDepthTest();
        } else {
            RenderSystem.disableDepthTest();
        }
        RenderSystem.depthFunc(state.depthFunc);
        RenderSystem.depthMask(state.depthMask);
        if (state.cull) {
            RenderSystem.enableCull();
        } else {
            RenderSystem.disableCull();
        }
    }

    private static final class GlState {
        boolean blend;
        int srcRgb;
        int dstRgb;
        int srcAlpha;
        int dstAlpha;
        boolean depth;
        int depthFunc;
        boolean depthMask;
        boolean cull;
        ShaderInstance shader;
        float[] color;
        int texture;
    }

    /** Re-renders nearby chest models with their normal cutout render types into the chest mask. */
    private void renderChestMasks(float partialTick, PoseStack poseStack, Vec3 camera,
                                  MultiBufferSource.BufferSource buffer) {
        BlockPos center = mc.player.blockPosition();
        int radius = Mth.ceil(maxRange.getValue().doubleValue() / 16.0);
        for (int cx = (center.getX() >> 4) - radius; cx <= (center.getX() >> 4) + radius; cx++) {
            for (int cz = (center.getZ() >> 4) - radius; cz <= (center.getZ() >> 4) + radius; cz++) {
                ChunkAccess chunk = mc.level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (!(chunk instanceof LevelChunk levelChunk)) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> entry : levelChunk.getBlockEntities().entrySet()) {
                    if (!(entry.getValue() instanceof ChestBlockEntity chest)
                            || !shouldRenderChest(entry.getKey())) {
                        continue;
                    }
                    poseStack.pushPose();
                    poseStack.translate(-camera.x, -camera.y, -camera.z);
                    mc.getBlockEntityRenderDispatcher().render(chest, partialTick, poseStack, buffer);
                    poseStack.popPose();
                }
            }
        }
    }

    /** Maps the source setting bag onto the shader uniforms (including its -1 soft-alpha sentinel). */
    private EpsilonShaderPipeline.Params params(ShaderSettings settings, boolean useTargetColors) {
        EpsilonShaderPipeline.Params p = new EpsilonShaderPipeline.Params();
        if (settings.mode.is(ShaderMode.Smoke.name())) {
            p.mode = EpsilonShaderPipeline.MODE_SMOKE;
        } else if (settings.mode.is(ShaderMode.Gradient.name())) {
            p.mode = EpsilonShaderPipeline.MODE_GRADIENT;
        } else if (settings.mode.is(ShaderMode.Snow.name())) {
            p.mode = EpsilonShaderPipeline.MODE_SNOW;
        } else if (settings.mode.is(ShaderMode.Fade.name())) {
            p.mode = EpsilonShaderPipeline.MODE_FADE;
        }
        p.quality = settings.quality.getValue().intValue();
        p.lineWidth = settings.lineWidth.getValue().intValue();
        p.octaves = settings.octaves.getValue().intValue();
        p.useTargetColors = useTargetColors;
        p.glow = settings.outlineMode.is(OutlineMode.Glow.name());
        p.outlineAlpha = settings.glow.getValue() ? -1.0f
                : settings.outlineColor.getValue().getAlpha() / 255.0f;
        p.fillAlpha = settings.fillAlpha.getValue().intValue() / 255.0f;
        p.gradientAlpha = settings.gradientAlpha.getValue().intValue() / 255.0f;
        p.time = (Util.getMillis() % 100_000L) / 1000.0f;
        p.gradientFactor = settings.factor.getValue().floatValue();
        p.gradientScale = settings.gradient.getValue().floatValue();
        p.outline = rgba(settings.outlineColor.getValue());
        p.smokeOutline1 = rgba(settings.smokeOutlineColor1.getValue());
        p.smokeOutline2 = rgba(settings.smokeOutlineColor2.getValue());
        p.fill = rgba(settings.fillColor1.getValue());
        p.smokeFill1 = rgba(settings.fillColor2.getValue());
        p.smokeFill2 = rgba(settings.fillColor3.getValue());
        p.glowRadius = settings.glowRadius.getValue().floatValue();
        p.glowExposure = settings.glowExposure.getValue().floatValue();
        p.glowGradient = settings.glowColorMode.is(GlowColorMode.Gradient.name());
        p.glowGradientSpeed = settings.glowGradientSpeed.getValue().floatValue();
        p.glowColor = rgba(p.glowGradient ? settings.glowColor1.getValue() : settings.glowColor.getValue());
        p.glowColor1 = rgba(settings.glowColor1.getValue());
        p.glowColor2 = rgba(settings.glowColor2.getValue());
        return p;
    }

    private static float[] rgba(Color color) {
        return new float[]{color.getRed() / 255.0f, color.getGreen() / 255.0f,
                color.getBlue() / 255.0f, color.getAlpha() / 255.0f};
    }

    /** Draws the target's model into the mask with the source's exact pose/tint convention. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void renderMaskLiving(LivingEntity entity, float partialTick, Vec3 camera, PoseStack poseStack,
                                  MultiBufferSource.BufferSource buffer, Color color) {
        if (!(mc.getEntityRenderDispatcher().getRenderer(entity) instanceof LivingEntityRenderer renderer)) {
            return;
        }
        EntityModel model = renderer.getModel();
        RenderType type = pipeline.maskType(renderer.getTextureLocation(entity));
        VertexConsumer consumer = buffer.getBuffer(type);

        Vec3 position = entity.getPosition(partialTick);
        float bodyYaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float headYawDelta = Mth.rotLerp(partialTick, entity.yHeadRotO, entity.getYHeadRot()) - bodyYaw;
        float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        float limbSwing = entity.walkAnimation.position(partialTick);
        float limbSpeed = entity.walkAnimation.speed(partialTick);

        poseStack.pushPose();
        poseStack.translate(position.x - camera.x, position.y - camera.y, position.z - camera.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0f - bodyYaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.scale(-1.0f, -1.0f, 1.0f);
        poseStack.translate(0.0f, -1.501f, 0.0f);

        model.prepareMobModel(entity, limbSwing, limbSpeed, partialTick);
        model.attackTime = entity.getAttackAnim(partialTick);
        model.setupAnim(entity, limbSwing, limbSpeed, entity.tickCount + partialTick, headYawDelta, pitch);
        model.renderToBuffer(poseStack, consumer, 0xF000F0,
                LivingEntityRenderer.getOverlayCoords(entity, 0.0f),
                color.getRed() / 255.0f, color.getGreen() / 255.0f,
                color.getBlue() / 255.0f, color.getAlpha() / 255.0f);

        poseStack.popPose();
        buffer.endBatch(type);
    }

    /** The source's per-shader setting bag; 1.20.1 has no SettingGroup, so the group is dropped. */
    public final class ShaderSettings {
        private final List<Setting<?>> ownSettings = new ArrayList<>();

        public final ModeSetting mode;
        public final ModeSetting outlineMode;
        public final ModeSetting glowColorMode;
        public final NumberSetting glowRadius;
        public final NumberSetting glowExposure;
        public final ColorSetting glowColor;
        public final ColorSetting glowColor1;
        public final ColorSetting glowColor2;
        public final NumberSetting glowGradientSpeed;
        public final NumberSetting factor;
        public final NumberSetting gradient;
        public final NumberSetting gradientAlpha;
        public final NumberSetting lineWidth;
        public final NumberSetting quality;
        public final NumberSetting octaves;
        public final NumberSetting fillAlpha;
        public final BooleanSetting glow;
        public final ColorSetting outlineColor;
        public final ColorSetting smokeOutlineColor1;
        public final ColorSetting smokeOutlineColor2;
        public final ColorSetting fillColor1;
        public final ColorSetting fillColor2;
        public final ColorSetting fillColor3;

        private ShaderSettings(String prefix, SettingVisibility targetEnabled) {
            mode = track(new ModeSetting(prefix + "Mode", modeNames())
                    .withVisibility(targetEnabled).withDefault(ShaderMode.Default.name()));
            outlineMode = track(new ModeSetting(prefix + "Outline Mode",
                    OutlineMode.Outline.name(), OutlineMode.Glow.name())
                    .withVisibility(targetEnabled).withDefault(OutlineMode.Outline.name()));

            SettingVisibility outlineAvailable = () -> targetEnabled.displayable()
                    && outlineMode.is(OutlineMode.Outline.name());
            SettingVisibility glowAvailable = () -> targetEnabled.displayable()
                    && outlineMode.is(OutlineMode.Glow.name());

            glowColorMode = track(new ModeSetting(prefix + "Glow Color Mode",
                    GlowColorMode.Solid.name(), GlowColorMode.Gradient.name())
                    .withVisibility(glowAvailable).withDefault(GlowColorMode.Solid.name()));
            glowRadius = track(new NumberSetting(prefix + "Glow Radius", 4, 2, 30, 1, glowAvailable));
            glowExposure = track(new NumberSetting(prefix + "Glow Exposure", 2.2, 0.5, 3.5, 0.1, glowAvailable));
            glowColor = track(new ColorSetting(prefix + "Glow Color", new Color(255, 183, 197),
                    () -> glowAvailable.displayable() && glowColorMode.is(GlowColorMode.Solid.name())));
            glowColor1 = track(new ColorSetting(prefix + "Glow Color 1", new Color(255, 183, 197),
                    () -> glowAvailable.displayable() && glowColorMode.is(GlowColorMode.Gradient.name())));
            glowColor2 = track(new ColorSetting(prefix + "Glow Color 2", new Color(0, 255, 200),
                    () -> glowAvailable.displayable() && glowColorMode.is(GlowColorMode.Gradient.name())));
            glowGradientSpeed = track(new NumberSetting(prefix + "Glow Gradient Speed", 2.0, 0.1, 10.0, 0.1,
                    () -> glowAvailable.displayable() && glowColorMode.is(GlowColorMode.Gradient.name())));

            SettingVisibility gradientMode = () -> outlineAvailable.displayable()
                    && mode.is(ShaderMode.Gradient.name());
            factor = track(new NumberSetting(prefix + "Gradient Factor", 2.0, 0.0, 20.0, 0.1, gradientMode));
            gradient = track(new NumberSetting(prefix + "Gradient", 2.0, 0.0, 20.0, 0.1, gradientMode));
            gradientAlpha = track(new NumberSetting(prefix + "Gradient Alpha", 170, 0, 255, 1, gradientMode));
            lineWidth = track(new NumberSetting(prefix + "Line Width", 2, 0, 500, 1,
                    () -> outlineAvailable.displayable() && !mode.is(ShaderMode.Snow.name())));
            quality = track(new NumberSetting(prefix + "Quality", 3, 0, 6, 1, outlineAvailable));
            octaves = track(new NumberSetting(prefix + "Smoke Octaves", 10, 5, 30, 1,
                    () -> outlineAvailable.displayable()
                            && (mode.is(ShaderMode.Smoke.name()) || mode.is(ShaderMode.Gradient.name()))));
            fillAlpha = track(new NumberSetting(prefix + "Fill Alpha", 170, 0, 255, 1,
                    () -> outlineAvailable.displayable()
                            && (mode.is(ShaderMode.Smoke.name()) || mode.is(ShaderMode.Gradient.name())
                            || mode.is(ShaderMode.Fade.name()))));
            glow = track(new BooleanSetting(prefix + "Smoke Glow", true,
                    () -> outlineAvailable.displayable() && !mode.is(ShaderMode.Snow.name())));
            outlineColor = track(new ColorSetting(prefix + "Outline", new Color(255, 255, 255, 136),
                    () -> outlineAvailable.displayable() && !mode.is(ShaderMode.Gradient.name())
                            && !mode.is(ShaderMode.Snow.name())));
            smokeOutlineColor1 = track(new ColorSetting(prefix + "Smoke Outline",
                    new Color(255, 255, 255, 136),
                    () -> outlineAvailable.displayable() && mode.is(ShaderMode.Smoke.name())));
            smokeOutlineColor2 = track(new ColorSetting(prefix + "Smoke Outline 2",
                    new Color(250, 250, 250, 136),
                    () -> outlineAvailable.displayable() && mode.is(ShaderMode.Smoke.name())));
            fillColor1 = track(new ColorSetting(prefix + "Fill", new Color(255, 255, 255, 136),
                    () -> outlineAvailable.displayable() && !mode.is(ShaderMode.Gradient.name())));
            fillColor2 = track(new ColorSetting(prefix + "Smoke Fill", new Color(255, 255, 255, 136),
                    () -> outlineAvailable.displayable()
                            && (mode.is(ShaderMode.Smoke.name()) || mode.is(ShaderMode.Fade.name()))));
            fillColor3 = track(new ColorSetting(prefix + "Smoke Fill 2", new Color(255, 255, 255, 136),
                    () -> outlineAvailable.displayable() && mode.is(ShaderMode.Smoke.name())));
        }

        private <T extends Setting<?>> T track(T setting) {
            ownSettings.add(setting);
            return setting;
        }

        private static String[] modeNames() {
            ShaderMode[] modes = ShaderMode.values();
            String[] names = new String[modes.length];
            for (int i = 0; i < modes.length; i++) {
                names[i] = modes[i].name();
            }
            return names;
        }
    }
}
