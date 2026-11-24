package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.EpsilonFriendManager;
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
 * <p>The source module is a configuration and filter holder: it owns the target settings and the
 * colour-selection algorithm, while {@code ShaderManager} (26.2 submit-node outline colour,
 * RenderPipelines, Std140 GPU uniforms and five fragment shaders) consumes them from engine mixins.
 * None of that pipeline exists on 1.20.1, so the module's own logic is kept verbatim here and the
 * visible result is reproduced through {@link RenderEvent}: target entities are re-submitted with a
 * translucent emissive overlay tinted by the very colour {@link #getOutlineColor(Entity,
 * ShaderSettings)} computes. See the port report for the effects that cannot be expressed.</p>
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
                && EpsilonFriendManager.isFriend(player);
    }

    private boolean hasEntityTargets() {
        return players.getValue() || friends.getValue() || crystals.getValue() || creatures.getValue()
                || monsters.getValue() || ambients.getValue() || others.getValue();
    }

    /**
     * Reproduces the source's outline-colour contribution on 1.20.1: re-submit every target entity
     * with a translucent emissive overlay tinted by the colour the source would have handed to its
     * shader pipeline. Living entities reuse their model; End Crystals use a coloured volume.
     */
    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        PoseStack poseStack = event.poseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!shouldRender(entity)) {
                continue;
            }
            Color color = new Color(getOutlineColor(entity, entityShader), true);
            if (entity instanceof LivingEntity living) {
                renderLiving(living, event.partialTick(), camera, poseStack, buffer, color);
            } else if (entity instanceof EndCrystal crystal) {
                AABB box = crystal.getBoundingBox().move(-camera.x, -camera.y, -camera.z);
                RenderUtil.drawFilledColoredBox(box, poseStack, color, color);
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void renderLiving(LivingEntity entity, float partialTick, Vec3 camera, PoseStack poseStack,
                              MultiBufferSource.BufferSource buffer, Color color) {
        if (!(mc.getEntityRenderDispatcher().getRenderer(entity) instanceof LivingEntityRenderer renderer)) {
            return;
        }
        EntityModel model = renderer.getModel();
        RenderType type = RenderType.entityTranslucentEmissive(renderer.getTextureLocation(entity));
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
