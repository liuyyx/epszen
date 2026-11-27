package shit.zen.epsilon.modules.impl.combat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PreMotionEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.epsilon.modules.impl.movement.EpsilonNoSlowdown;
import shit.zen.epsilon.modules.impl.movement.EpsilonVelocity;
import shit.zen.epsilon.util.AiRotationModelManager;
import shit.zen.epsilon.util.EpsilonColorSetting;
import shit.zen.epsilon.util.RaycastUtility;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.game.EntityUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Kill Aura rewritten against the OpenZen / Minecraft 1.20.1 APIs.
 *
 * <p>Source event mapping: ClientTickEvent.Pre → {@link TickEvent},
 * PlayerTickEvent.Pre → {@link PreMotionEvent}, Render3DEvent → {@link RenderEvent},
 * RespawnEvent → {@link WorldChangeEvent}. The outgoing rotation is submitted
 * on post {@link MotionEvent} at highest priority so it wins over
 * {@code RotationHandler}'s own tick-time selection and reaches the packet.</p>
 *
 * <p>Target filtering, attack queueing and the Normal/Polar rotation algorithms
 * follow the source. The source's AI regression models are shipped as
 * {@code assets/epsilon/ai/*.bin}, which are absent from this project, so the
 * AI branch uses the source's documented null-prediction fallback (normal aim)</p>
 */
public class EpsilonKillAura extends Module {

    public static EpsilonKillAura INSTANCE;

    private static final String MODE_18 = "OnePointEight";
    private static final String MODE_19 = "OnePointNinePlus";
    private static final String TARGET_SINGLE = "Single";
    private static final String TARGET_SWITCH = "Switch";
    private static final String PRIORITY_NONE = "None";
    private static final String PRIORITY_HEALTH = "Health";
    private static final String PRIORITY_FOV = "Fov";
    private static final String PRIORITY_RANGE = "Range";
    private static final String AIM_NORMAL = "Normal";
    private static final String AIM_POLAR = "Polar";
    private static final String AIM_AI = "Ai";
    private static final String ESP_CAPTURE = "CaptureMark";
    private static final String ESP_CIRCLE = "Circle";
    private static final String ESP_FIREFLY = "Firefly";
    private static final String ESP_DEOBF = "Deobf";
    private static final String FIREFLY_BLEND = "Blend";
    private static final String FIREFLY_RAINBOW = "Rainbow";
    private static final String FIREFLY_SOLID = "Solid";
    private static final String AI_MODEL_21K = "Model21KC11KP";
    private static final String AI_MODEL_19K = "Model19KC8KP";
    private static final ResourceLocation DEOBF_TEXTURE_NIUREN =
            new ResourceLocation("epsilon", "textures/esp/niuren.png");
    private static final ResourceLocation DEOBF_TEXTURE_MENGCHA =
            new ResourceLocation("epsilon", "textures/esp/mengcha.png");
    private static final long DEOBF_INTRO_MS = 1600L;
    private static final long DEOBF_KILL_MS = 1800L;
    private static final ResourceLocation CAPTUREMARK_TEXTURE =
            new ResourceLocation("epsilon", "textures/particles/target.png");
    private static final ResourceLocation FIREFLY_TEXTURE =
            new ResourceLocation("epsilon", "textures/particles/firefly.png");

    // ---------------------------------------------------------------- settings

    private final BooleanSetting pauseOnEat = new BooleanSetting("Pause On Eat", true);
    private final BooleanSetting pauseOnScaffold = new BooleanSetting("Pause On Scaffold", true);
    private final BooleanSetting hitSelect = new BooleanSetting("Hit Select", true);
    private final ModeSetting mode = new ModeSetting("Mode", MODE_18, MODE_19).withDefault(MODE_18);
    private final ModeSetting targetMode = new ModeSetting("Target Mode", TARGET_SINGLE, TARGET_SWITCH)
            .withDefault(TARGET_SINGLE);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", 100, 0, 500, 1,
            () -> targetMode.is(TARGET_SWITCH));
    private final ModeSetting priorityMode = new ModeSetting("Priority Mode",
            PRIORITY_NONE, PRIORITY_HEALTH, PRIORITY_FOV, PRIORITY_RANGE).withDefault(PRIORITY_NONE);
    public final NumberSetting searchRange = new NumberSetting("Search Range", 4.0, 1.0, 6.0, 0.1);
    public final NumberSetting aimRange = new NumberSetting("Aim Range", 3.0, 1.0, 6.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", 360, 10, 360, 1);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 180, 10, 180, 10);
    private final ModeSetting rotationPriority = new ModeSetting("Rotation Priority",
            "Lowest", "Low", "Medium", "High", "Highest").withDefault("High");
    private final ModeSetting aimMode = new ModeSetting("Aim Mode", AIM_NORMAL, AIM_POLAR, AIM_AI)
            .withDefault(AIM_NORMAL);
    private final ModeSetting aiModel = new ModeSetting("AI Model", AI_MODEL_21K, AI_MODEL_19K)
            .withDefault(AI_MODEL_21K).withVisibility(() -> aimMode.is(AIM_AI));
    private final NumberSetting aiYawMultiplier = new NumberSetting("AI Yaw Multiplier", 1.5, 0.5, 2.0, 0.05,
            () -> aimMode.is(AIM_AI));
    private final NumberSetting aiPitchMultiplier = new NumberSetting("AI Pitch Multiplier", 1.0, 0.5, 2.0, 0.05,
            () -> aimMode.is(AIM_AI));
    private final NumberSetting aiMaxYawStep = new NumberSetting("AI Max Yaw Step", 15.0, 1.0, 180.0, 1.0,
            () -> aimMode.is(AIM_AI));
    private final NumberSetting aiMaxPitchStep = new NumberSetting("AI Max Pitch Step", 10.0, 1.0, 90.0, 1.0,
            () -> aimMode.is(AIM_AI));
    private final NumberSetting polarYawAccelerationMin = new NumberSetting("Polar Yaw Acceleration Min",
            22.0, 1.0, 180.0, 0.1, () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarYawAccelerationMax = new NumberSetting("Polar Yaw Acceleration Max",
            25.0, 1.0, 180.0, 0.1, () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarPitchAccelerationMin = new NumberSetting("Polar Pitch Acceleration Min",
            15.0, 1.0, 180.0, 0.1, () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarPitchAccelerationMax = new NumberSetting("Polar Pitch Acceleration Max",
            17.0, 1.0, 180.0, 0.1, () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarClickMinCps = new NumberSetting("Polar Click Min CPS", 9, 1, 60, 1,
            () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarClickMaxCps = new NumberSetting("Polar Click Max CPS", 11, 1, 60, 1,
            () -> aimMode.is(AIM_POLAR));
    private final BooleanSetting polarIgnoreAttackCooldown = new BooleanSetting("Polar Ignore Attack Cooldown",
            true, () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarCooldownMin = new NumberSetting("Polar Cooldown Min", 0.15, 0.0, 2.0, 0.01,
            () -> aimMode.is(AIM_POLAR));
    private final NumberSetting polarCooldownMax = new NumberSetting("Polar Cooldown Max", 0.36, 0.0, 2.0, 0.01,
            () -> aimMode.is(AIM_POLAR));
    private final NumberSetting cps = new NumberSetting("CPS", 12, 1, 20, 1, () -> mode.is(MODE_18));

    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", true);
    private final BooleanSetting animals = new BooleanSetting("Animals", true);
    private final BooleanSetting villagers = new BooleanSetting("Villagers", false);
    private final BooleanSetting ambient = new BooleanSetting("Ambient", false);
    private final BooleanSetting water = new BooleanSetting("Water", false);
    private final BooleanSetting others = new BooleanSetting("Others", false);
    private final BooleanSetting invisible = new BooleanSetting("Invisible", true);

    private final BooleanSetting swingHand = new BooleanSetting("SwingHand", true);
    private final BooleanSetting esp = new BooleanSetting("ESP", true);
    private final ModeSetting espMode = new ModeSetting("ESP Mode", ESP_CAPTURE, ESP_CIRCLE, ESP_FIREFLY, ESP_DEOBF)
            .withDefault(ESP_CIRCLE).withVisibility(() -> esp.getValue());
    public final ModeSetting deobfMode = new ModeSetting("Deobf Mode", "Niuren", "Mengcha")
            .withDefault("Mengcha")
            .withVisibility(() -> esp.getValue() && espMode.is(ESP_DEOBF));
    private final NumberSetting deobfSize = new NumberSetting("Deobf Size", 0.75, 0.25, 2.0, 0.05,
            () -> esp.getValue() && espMode.is(ESP_DEOBF));
    private final NumberSetting deobfSpins = new NumberSetting("Deobf Spins", 3.0, 0.5, 8.0, 0.25,
            () -> esp.getValue() && espMode.is(ESP_DEOBF));
    private final NumberSetting deobfWobble = new NumberSetting("Deobf Wobble", 1.0, 0.0, 2.0, 0.1,
            () -> esp.getValue() && espMode.is(ESP_DEOBF));
    private final NumberSetting deobfFlyHeight = new NumberSetting("Deobf Fly Height", 5.0, 1.0, 12.0, 0.5,
            () -> esp.getValue() && espMode.is(ESP_DEOBF));
    private final EpsilonColorSetting espColor1 = new EpsilonColorSetting("ESP Main", new Color(255, 183, 197),
            () -> esp.getValue() && espMode.is(ESP_CAPTURE));
    private final EpsilonColorSetting espColor2 = new EpsilonColorSetting("ESP Second", new Color(255, 133, 161),
            () -> esp.getValue() && espMode.is(ESP_CAPTURE));
    private final NumberSetting espSize = new NumberSetting("ESP Size", 1.2, 0.5, 3.0, 0.1,
            () -> esp.getValue() && espMode.is(ESP_CAPTURE));
    private final NumberSetting espRotSpeed = new NumberSetting("Rot Speed", 2.0, 0.5, 10.0, 0.1,
            () -> esp.getValue() && espMode.is(ESP_CAPTURE));
    private final NumberSetting waveSpeed = new NumberSetting("Wave Speed", 3.0, 0.5, 10.0, 0.1,
            () -> esp.getValue() && espMode.is(ESP_CAPTURE));
    private final EpsilonColorSetting sideColor = new EpsilonColorSetting("Side Color", Color.WHITE,
            () -> esp.getValue() && espMode.is(ESP_CIRCLE));
    private final EpsilonColorSetting lineColor = new EpsilonColorSetting("Line Color",
            new Color(255, 255, 255, 233), () -> esp.getValue() && espMode.is(ESP_CIRCLE));
    private final NumberSetting circleRadius = new NumberSetting("Circle Radius", 0.75, 0.1, 2.0, 0.05,
            () -> esp.getValue() && espMode.is(ESP_CIRCLE));
    private final NumberSetting circleAlphaFactor = new NumberSetting("Circle Alpha Factor", 1.0, 0.0, 2.0, 0.05,
            () -> esp.getValue() && espMode.is(ESP_CIRCLE));
    private final ModeSetting fireflyColorMode = new ModeSetting("Firefly Color Mode",
            FIREFLY_SOLID, FIREFLY_BLEND, FIREFLY_RAINBOW)
            .withDefault(FIREFLY_BLEND)
            .withVisibility(() -> esp.getValue() && espMode.is(ESP_FIREFLY));
    private final EpsilonColorSetting fireflyColor = new EpsilonColorSetting("Firefly Color",
            new Color(149, 149, 149, 255), () -> esp.getValue() && espMode.is(ESP_FIREFLY));
    private final EpsilonColorSetting fireflyColor2 = new EpsilonColorSetting("Firefly Color 2",
            new Color(255, 133, 161, 255),
            () -> esp.getValue() && espMode.is(ESP_FIREFLY) && fireflyColorMode.is(FIREFLY_BLEND));
    private final NumberSetting fireflyColorMix = new NumberSetting("Firefly Color Mix", 0.65, 0.0, 1.0, 0.05,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY) && fireflyColorMode.is(FIREFLY_BLEND));
    private final NumberSetting fireflyColorSpeed = new NumberSetting("Firefly Color Speed", 1.2, 0.1, 6.0, 0.1,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY) && fireflyColorMode.is(FIREFLY_BLEND));
    private final NumberSetting fireflyRainbowSpeed = new NumberSetting("Firefly Rainbow Speed", 1.0, 0.1, 6.0, 0.1,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY) && fireflyColorMode.is(FIREFLY_RAINBOW));
    private final NumberSetting fireflyRainbowSaturation = new NumberSetting("Firefly Rainbow Saturation",
            0.85, 0.1, 1.0, 0.05,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY) && fireflyColorMode.is(FIREFLY_RAINBOW));
    private final NumberSetting fireflyRainbowBrightness = new NumberSetting("Firefly Rainbow Brightness",
            1.0, 0.1, 1.0, 0.05,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY) && fireflyColorMode.is(FIREFLY_RAINBOW));
    private final NumberSetting fireflyLength = new NumberSetting("Firefly Length", 14, 8, 128, 1,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY));
    private final NumberSetting fireflyFactor = new NumberSetting("Firefly Factor", 8, 1, 10, 1,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY));
    private final NumberSetting fireflyShaking = new NumberSetting("Firefly Shaking", 1.8, 0.25, 10.0, 0.25,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY));
    private final NumberSetting fireflyAmplitude = new NumberSetting("Firefly Amplitude", 3.0, 0.0, 10.0, 0.25,
            () -> esp.getValue() && espMode.is(ESP_FIREFLY));

    // ------------------------------------------------------------------ state

    public LivingEntity target;
    private List<LivingEntity> targets;
    private int targetIndex;

    private boolean attackQueued;
    private long lastAttackTime;

    /** Managed (smoothed) rotation submitted to the OpenZen rotation pipeline. */
    private Rot2f managedRotation;
    /** Rotation the pipeline was based on when the previous step was submitted. */
    private Rot2f lastRotationBase;
    private boolean ownsRotation;
    private boolean targetThisTick;
    // AI rotation velocity features: only trustworthy across consecutive ticks.
    private float aiPreviousYaw;
    private float aiPreviousPitch;
    private int aiPreviousTick = Integer.MIN_VALUE;



    // Polar momentum: previous committed step, target and tick continuity.
    private float polarPrevYawDelta;
    private float polarPrevPitchDelta;
    private Entity polarLastTarget;
    private int polarLastTick = Integer.MIN_VALUE;
    private double polarClickAccumulator;

    private int fallTicks;
    private LivingEntity sharedTarget;
    private final Timer switchTimer = new Timer();
    private final Map<Integer, DeobfEffect> deobfEffects = new LinkedHashMap<>();

    public EpsilonKillAura() {
        super("Kill Aura", Category.COMBAT);
        INSTANCE = this;
    }

    public String getInfo() {
        return target == null ? null : target.getName().getString();
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        releaseManagedRotation();
        resetState();
    }

    // ------------------------------------------------------------------ events

    @EventTarget
    public void onTick(TickEvent event) {
        targetThisTick = false;
        // Source drops pending DeobfESP effects as soon as ESP or that mode is off.
        if (!esp.getValue() || !ESP_DEOBF.equals(espMode.getValue())) {
            deobfEffects.clear();
        }
        if (mc.player == null || mc.level == null) return;

        if (mc.player.fallDistance > 0.0f && !mc.player.onGround() && !mc.player.isInWater()) {
            fallTicks++;
        } else {
            fallTicks = 0;
        }

        if ((pauseOnEat.getValue() && isEating())
                || (pauseOnScaffold.getValue() && EpsilonScaffold.INSTANCE != null && EpsilonScaffold.INSTANCE.isEnabled())) {
            releaseManagedRotation();
            resetState();
            return;
        }

        targets = acquireTargets();

        EpsilonVelocity velocity = EpsilonVelocity.INSTANCE;
        if (velocity != null && velocity.delay && managedRotation != null) {
            targets.sort(Comparator.comparingDouble(o ->
                    (double) Math.abs(velocity.yaw - RotationUtils.getRotationsToEntity(o).getYaw())));
        }

        // Apply every ordering before rotating the Switch index; otherwise the index
        // selects a slot in the pre-sort list and the cycle lands on a different target.
        switch (priorityMode.getValue()) {
            case PRIORITY_RANGE -> targets.sort(Comparator.comparingDouble(o -> (double) o.distanceTo(mc.player)));
            case PRIORITY_FOV -> targets.sort(Comparator.comparingDouble(o -> (double) Math.abs(
                    Mth.wrapDegrees(mc.player.getYRot() - RotationUtils.getRotationsToEntity(o).getYaw()))));
            case PRIORITY_HEALTH -> targets.sort(Comparator.comparingDouble(o -> (double) o.getHealth()));
            default -> {
            }
        }

        if (targets.isEmpty()) {
            target = null;
            returnToPlayerView();
            return;
        }

        switch (targetMode.getValue()) {
            case TARGET_SINGLE -> targetIndex = 0;
            case TARGET_SWITCH -> {
                if (switchTimer.hasPassedOrEqual(switchDelay.getValue().longValue())) {
                    switchTimer.reset();
                    if (++targetIndex >= targets.size()) {
                        targetIndex = 0;
                    }
                }
            }
            default -> targetIndex = 0;
        }
        if (targetIndex >= targets.size()) {
            targetIndex = 0;
        }
        target = targets.get(targetIndex);

        if (aimMode.is(AIM_AI)) {
            if (!applyAiRotation(target)) {
                holdRotation();
                return;
            }
        } else if (aimMode.is(AIM_POLAR)) {
            if (!applyPolarRotation(target)) {
                holdRotation();
                return;
            }
        } else {
            Rot2f calculate = calculateAimRotation(target);
            if (calculate == null) {
                holdRotation();
                return;
            }
            submitRotation(calculate, rotationSpeed.getValue().doubleValue());
        }
        targetThisTick = true;

        if (aimMode.is(AIM_POLAR)) {
            advancePolarClicks();
        }

        if (!aimMode.is(AIM_POLAR) && hitSelect.getValue()
                && (velocity == null || velocity.attackQueue <= 0)) {
            queueAttackFromHitResult();
        }
    }

    /**
     * RotationHandler selects its own target at TickEvent priority 4; re-submit at
     * highest priority on post motion so this module owns the outgoing packet.
     */
    @EventTarget(0)
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || !targetThisTick || mc.player == null || mc.level == null || managedRotation == null) return;
        RotationManager.INSTANCE.setTargetRotation(
                new Rotation(managedRotation.getYaw(), managedRotation.getPitch()));
        RotationHandler.isRotating = true;
        ownsRotation = true;
    }

    /** PlayerTickEvent.Pre equivalent: one queued attack per tick. */
    @EventTarget
    public void onPreMotion(PreMotionEvent event) {
        if (mc.player == null || mc.level == null || !attackQueued) return;
        if ((pauseOnEat.getValue() && isEating())
                || (EpsilonNoSlowdown.INSTANCE != null && EpsilonNoSlowdown.INSTANCE.isWorking())) {
            attackQueued = false;
            return;
        }
        attackQueued = false;

        HitResult hitResult = currentHitResult();
        if (!(hitResult instanceof EntityHitResult entityHitResult)) return;
        Entity entity = entityHitResult.getEntity();
        if (!isAttackable(entity)) return;
        if (mc.gameMode != null) {
            mc.gameMode.attack(mc.player, entity);
        }
        if (entity instanceof LivingEntity living) {
            markDeobfHit(living);
        }
        if (swingHand.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.gameRenderer == null) return;
        EpsilonVelocity velocity = EpsilonVelocity.INSTANCE;
        if (target != null && hitSelect.getValue() && !aimMode.is(AIM_POLAR) && (velocity == null || velocity.attackQueue <= 0)) {
            // Hit Select must be on; the helper still requires a valid hit and ready attack state.
            queueAttackFromHitResult();
        }
        if (!esp.getValue()) return;
        // Source renders DeobfESP from its own listener, independent of the
        // current Kill Aura target, so the hit/kill animation can finish.
        if (ESP_DEOBF.equals(espMode.getValue())) {
            renderDeobfEffects(event.poseStack(), event.partialTick());
            return;
        }
        if (target == null) return;
        renderEsp(event.poseStack(), event.partialTick());
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {

        deobfEffects.clear();
        polarLastTarget = null;
        polarLastTick = Integer.MIN_VALUE;
        sharedTarget = null;
        managedRotation = null;
        lastRotationBase = null;
        ownsRotation = false;
        targetThisTick = false;
        aiPreviousYaw = 0.0f;
        aiPreviousPitch = 0.0f;
        aiPreviousTick = Integer.MIN_VALUE;
    }

    // ------------------------------------------------------------- targeting

    /** Reimplementation of Epsilon's TargetManager/TargetRequest filtering. */
    private List<LivingEntity> acquireTargets() {
        if (mc.player == null || mc.level == null) return new ArrayList<>();
        List<LivingEntity> candidates = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand) continue;
            if (living == mc.player || !living.isAlive() || living.isDeadOrDying()) continue;
            EpsilonAntiBot portedBot = EpsilonAntiBot.INSTANCE;
            if (portedBot != null && portedBot.isBot(living)) continue;
            if (living instanceof Player player && EpsilonClientSetting.INSTANCE != null
                    && EpsilonClientSetting.INSTANCE.isFriendly(player)) continue;

            if (eyeDistance(living) > searchRange.getValue().doubleValue()) continue;
            if (fov.getValue().floatValue() < 360.0f
                    && !RotationUtils.isInFov(living, fov.getValue().floatValue())) continue;

            boolean accepted;
            if (living instanceof Player) {
                accepted = players.getValue() && (!living.isInvisible() || invisible.getValue());
            } else if (living instanceof Villager) {
                accepted = villagers.getValue();
            } else if (living instanceof Monster) {
                accepted = mobs.getValue();
            } else if (living instanceof Animal) {
                accepted = animals.getValue();
            } else {
                MobCategory category = living.getType().getCategory();
                if (category == MobCategory.AMBIENT || category == MobCategory.WATER_AMBIENT) {
                    accepted = ambient.getValue();
                } else if (category == MobCategory.WATER_CREATURE || category == MobCategory.AXOLOTLS
                        || category == MobCategory.UNDERGROUND_WATER_CREATURE) {
                    accepted = water.getValue();
                } else {
                    accepted = others.getValue();
                }
            }
            if (accepted) {
                candidates.add(living);
            }
        }
        candidates.sort(Comparator.comparingDouble(EpsilonKillAura::eyeDistance));

        // Epsilon promotes the shared target to the front of the list.
        if (sharedTarget != null && !sharedTarget.isAlive()) {
            sharedTarget = null;
        }
        if (sharedTarget != null && candidates.remove(sharedTarget)) {
            candidates.add(0, sharedTarget);
        } else if (sharedTarget == null && !candidates.isEmpty()) {
            sharedTarget = candidates.get(0);
        }
        if (candidates.size() > 64) {
            return new ArrayList<>(candidates.subList(0, 64));
        }
        return candidates;
    }

    private static double eyeDistance(LivingEntity entity) {
        if (mc.player == null) return Double.MAX_VALUE;
        Vec3 eye = mc.player.getEyePosition();
        AABB box = entity.getBoundingBox();
        double dx = Math.max(box.minX - eye.x, Math.max(0.0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0.0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0.0, eye.z - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean isAttackable(Entity entity) {
        return entity != null && entity.isAlive() && targets != null && targets.contains(entity);
    }

    private boolean canQueueAttackOn(LivingEntity hitTarget) {
        ClientPacketListener connection = mc.getConnection();
        PlayerInfo localInfo = connection == null ? null : connection.getPlayerInfo(mc.player.getUUID());
        int latencyTicks = localInfo == null ? 0 : localInfo.getLatency() / 50;
        boolean criticalsActive = EpsilonCriticals.INSTANCE != null && EpsilonCriticals.INSTANCE.isEnabled();
        EpsilonVelocity velocity = EpsilonVelocity.INSTANCE;
        return hitTarget.hurtTime <= latencyTicks + 1
                || (mc.player.hurtTime >= 6 && (velocity == null || !velocity.isEnabled()))
                || (criticalsActive && fallTicks == 2);
    }

    private boolean isEating() {
        ItemStack mainHand = mc.player.getMainHandItem();
        ItemStack offHand = mc.player.getOffhandItem();
        return mc.player.isUsingItem()
                && ((!mainHand.isEmpty() && mainHand.isEdible()) || (!offHand.isEmpty() && offHand.isEdible()));
    }

    // -------------------------------------------------------------- attacking

    private void queueAttackFromHitResult() {
        HitResult hitResult = currentHitResult();
        if (!(hitResult instanceof EntityHitResult entityHitResult)) return;
        Entity entity = entityHitResult.getEntity();
        if (!isAttackable(entity) || !(entity instanceof LivingEntity living)) return;
        if (!canQueueAttackOn(living)) return;
        if (mode.is(MODE_19)) {
            if (!attackQueued && mc.player.getAttackStrengthScale(0.5f) >= 1.0f) {
                attackQueued = true;
            }
        } else {
            long time = System.currentTimeMillis();
            double effectiveCps = Math.max(1.0, cps.getValue().doubleValue());
            if (time - lastAttackTime >= (long) (1000.0 / effectiveCps)) {
                attackQueued = true;
                lastAttackTime = time;
            }
        }
    }

    private void advancePolarClicks() {
        if (target == null) return;
        EpsilonVelocity velocity = EpsilonVelocity.INSTANCE;
        if (velocity != null && velocity.attackQueue > 0) return;

        polarClickAccumulator += random(polarClickMinCps.getValue().doubleValue(),
                polarClickMaxCps.getValue().doubleValue()) / 20.0;
        while (polarClickAccumulator >= 1.0) {
            polarClickAccumulator -= 1.0;
            if (!attackQueued && (polarIgnoreAttackCooldown.getValue()
                    || mc.player.getAttackStrengthScale(0.0f) >= (float) random(
                            polarCooldownMin.getValue().doubleValue(), polarCooldownMax.getValue().doubleValue()))) {
                attackQueued = true;
            }
        }
    }

    // --------------------------------------------------------------- rotation

    /** Adaptive aim point + block occlusion check, shared by Normal and Polar. */
    private Rot2f calculateAimRotation(Entity aimTarget) {
        if (mc.player == null) return null;
        Rot2f normal = RotationUtils.calculate(aimTarget);
        HitResult hit = raycast(normal, aimRange.getValue().doubleValue());
        if (hit == null || hit.getType() == HitResult.Type.ENTITY) {
            return hit == null ? null : normal;
        }

        AABB box = aimTarget.getBoundingBox();
        Vec3 base = aimTarget.position();
        for (double yPercent = 1.0; yPercent >= 0.0; yPercent -= 0.25 + Math.random() * 0.1) {
            for (double xPercent = 1.0; xPercent >= -1.0; xPercent -= 0.5) {
                for (double zPercent = 1.0; zPercent >= -1.0; zPercent -= 0.5) {
                    Vec3 point = base.add(
                            (box.maxX - box.minX) * xPercent * 0.5,
                            (box.maxY - box.minY) * yPercent,
                            (box.maxZ - box.minZ) * zPercent * 0.5);
                    Rot2f candidate = RotationUtils.calculate(point);
                    HitResult candidateHit = raycast(candidate, aimRange.getValue().doubleValue());
                    if (candidateHit != null && candidateHit.getType() == HitResult.Type.ENTITY) {
                        return candidate;
                    }
                }
            }
        }
        return normal;
    }

    /**
     * AI aim: feed the six regression features to the bundled MLP and apply its
     * [yawDelta, pitchDelta] output as a bounded rotational step. A missing model
     * falls back to the ordinary aim path without changing the submitted target.
     *
     * @return {@code false} when the aim point is occluded (caller holds rotation)
     */
    private boolean applyAiRotation(LivingEntity aimTarget) {
        if (mc.player == null) return false;
        Rot2f current = managedRotation != null
                ? managedRotation : new Rot2f(mc.player.getYRot(), mc.player.getXRot());

        int nowTick = mc.player.tickCount;
        boolean fresh = aiPreviousTick != Integer.MIN_VALUE && nowTick - aiPreviousTick == 1;
        float velocityYaw = fresh ? Mth.wrapDegrees(current.getYaw() - aiPreviousYaw) : 0.0f;
        float velocityPitch = fresh ? current.getPitch() - aiPreviousPitch : 0.0f;
        aiPreviousYaw = current.getYaw();
        aiPreviousPitch = current.getPitch();
        aiPreviousTick = nowTick;

        Rot2f desired = calculateAimRotation(aimTarget);
        if (desired == null) return false;

        float deltaYaw = Mth.wrapDegrees(desired.getYaw() - current.getYaw());
        // Pitch does not wrap; wrapping ±180 would invert the model input.
        float deltaPitch = desired.getPitch() - current.getPitch();
        float speedFeature = (float) (Math.hypot(mc.player.getDeltaMovement().x, mc.player.getDeltaMovement().z)
                + Math.hypot(aimTarget.getDeltaMovement().x, aimTarget.getDeltaMovement().z));
        float distanceFeature = (float) mc.player.distanceTo(aimTarget);
        float[] input = {deltaYaw, deltaPitch, velocityYaw, velocityPitch, speedFeature, distanceFeature};

        String wantedModel = AI_MODEL_19K.equals(aiModel.getValue()) ? "19kc8kp" : "21kc11kp";
        if (!wantedModel.equalsIgnoreCase(AiRotationModelManager.INSTANCE.getActiveName())) {
            AiRotationModelManager.INSTANCE.ensureReady();
            AiRotationModelManager.INSTANCE.setActiveModel(wantedModel);
        }
        float[] output = AiRotationModelManager.INSTANCE.predictSafe(input);
        if (output == null || output.length < 2
                || !Float.isFinite(output[0]) || !Float.isFinite(output[1])) {
            submitRotation(desired, rotationSpeed.getValue().doubleValue());
            return true;
        }

        // Bound the model delta to a physically reachable per-tick step; out-of-distribution
        // inputs otherwise produce ±140~175° snaps and can wrap past 180° into reverse.
        float maxYawStep = Math.max(1.0f, aiMaxYawStep.getValue().floatValue());
        float maxPitchStep = Math.max(1.0f, aiMaxPitchStep.getValue().floatValue());
        float yawStep = Mth.clamp(output[0] * aiYawMultiplier.getValue().floatValue(), -maxYawStep, maxYawStep);
        float pitchStep = Mth.clamp(output[1] * aiPitchMultiplier.getValue().floatValue(), -maxPitchStep, maxPitchStep);
        Rot2f stepTarget = new Rot2f(current.getYaw() + yawStep,
                Mth.clamp(current.getPitch() + pitchStep, -90.0f, 90.0f));

        // Speed is measured against the same base the pipeline smooths from, so the
        // committed rotation equals the model's step instead of being damped twice.
        Rot2f base = rotationBase();
        double stepDistance = Math.hypot(
                Mth.wrapDegrees(stepTarget.getYaw() - base.getYaw()),
                stepTarget.getPitch() - base.getPitch());
        if (!(stepDistance > 1.0e-6)) {
            holdRotation();
            return true;
        }
        submitRotation(stepTarget, stepDistance);
        return true;
    }

    /** LiquidBounce AccelerationAngleSmooth with error injection disabled. */
    private boolean applyPolarRotation(Entity aimTarget) {
        Rot2f current = managedRotation != null
                ? managedRotation : new Rot2f(mc.player.getYRot(), mc.player.getXRot());
        Rot2f wanted = calculateAimRotation(aimTarget);
        if (wanted == null) return false;

        int nowTick = mc.player.tickCount;
        if (polarLastTarget != aimTarget || polarLastTick == Integer.MIN_VALUE || nowTick - polarLastTick != 1) {
            polarPrevYawDelta = 0.0f;
            polarPrevPitchDelta = 0.0f;
        }
        polarLastTarget = aimTarget;
        polarLastTick = nowTick;

        float diffYaw = Mth.wrapDegrees(wanted.getYaw() - current.getYaw());
        float diffPitch = wanted.getPitch() - current.getPitch();

        float maxYawAcceleration = (float) random(polarYawAccelerationMin.getValue().doubleValue(),
                polarYawAccelerationMax.getValue().doubleValue());
        float maxPitchAcceleration = (float) random(polarPitchAccelerationMin.getValue().doubleValue(),
                polarPitchAccelerationMax.getValue().doubleValue());

        float accelerationYaw = Mth.clamp(Mth.wrapDegrees(diffYaw - polarPrevYawDelta),
                -maxYawAcceleration, maxYawAcceleration);
        float accelerationPitch = Mth.clamp(diffPitch - polarPrevPitchDelta,
                -maxPitchAcceleration, maxPitchAcceleration);

        float nextYaw = current.getYaw() + polarPrevYawDelta + accelerationYaw;
        float nextPitch = Mth.clamp(current.getPitch() + polarPrevPitchDelta + accelerationPitch, -90.0f, 90.0f);

        if (!(polarSubmittedDelta(nextYaw, nextPitch) > 1.0e-6)) {
            nextYaw += Math.max(1.0e-3f, Math.ulp(nextYaw) * 4.0f);
        }
        polarPrevYawDelta = Mth.wrapDegrees(nextYaw - current.getYaw());
        polarPrevPitchDelta = nextPitch - current.getPitch();

        double polarStepSpeed = Math.max(0.5, polarSubmittedDelta(nextYaw, nextPitch) * 1.05);
        submitRotation(new Rot2f(nextYaw, nextPitch), polarStepSpeed);
        return true;
    }

    private double polarSubmittedDelta(float yaw, float pitch) {
        Rot2f base = rotationBase();
        return Math.hypot(Mth.wrapDegrees(yaw - base.getYaw()), pitch - base.getPitch());
    }

    /** Keep the managed angle still while another branch skips this tick. */
    private void holdRotation() {
        if (managedRotation == null) return;
        Rot2f base = rotationBase();
        float yaw = managedRotation.getYaw();
        float pitch = managedRotation.getPitch();
        double step = Math.hypot(Mth.wrapDegrees(yaw - base.getYaw()), pitch - base.getPitch());
        if (!(step > 1.0e-6)) {
            yaw += Math.max(1.0e-3f, Math.ulp(yaw) * 4.0f);
        }
        submitRotation(new Rot2f(yaw, pitch), Math.max(0.5, step * 1.05));
    }

    private void submitRotation(Rot2f desired, double speed) {
        if (desired == null) return;
        Rot2f base = rotationBase();
        Rot2f next = smoothRotation(base, desired, speed);
        if (next == null) return;
        lastRotationBase = new Rot2f(base.getYaw(), base.getPitch());
        managedRotation = next;
        RotationManager.INSTANCE.setTargetRotation(new Rotation(next.getYaw(), next.getPitch()));
        RotationHandler.isRotating = true;
        ownsRotation = true;
    }

    /** Speed-limited step with the same sensitivity quantisation as the 1.20.1 pipeline. */
    private Rot2f smoothRotation(Rot2f from, Rot2f to, double speed) {
        float yawDiff = Mth.wrapDegrees(to.getYaw() - from.getYaw());
        float pitchDiff = to.getPitch() - from.getPitch();
        double distance = Math.hypot(yawDiff, pitchDiff);
        if (!(distance > 1.0e-6)) {
            return new Rot2f(from.getYaw(), from.getPitch());
        }
        double step = Math.min(Math.max(0.0, speed), distance);
        if (!(step > 0.0)) {
            return new Rot2f(from.getYaw(), from.getPitch());
        }
        float ratio = (float) (step / distance);
        Rot2f stepped = new Rot2f(from.getYaw() + yawDiff * ratio,
                Mth.clamp(from.getPitch() + pitchDiff * ratio, -90.0f, 90.0f));
        return RotationUtils.applySensitivityPatch(stepped, from);
    }

    private Rot2f rotationBase() {
        if (lastRotationBase != null) return lastRotationBase;
        if (mc.player == null) return new Rot2f(0.0f, 0.0f);
        return new Rot2f(mc.player.getYRot(), mc.player.getXRot());
    }

    /** No target: hand the view back gradually, then stop owning rotation. */
    private void returnToPlayerView() {
        if (mc.player == null) return;
        Rot2f view = new Rot2f(mc.player.getYRot(), mc.player.getXRot());
        if (managedRotation == null) {
            releaseManagedRotation();
            return;
        }
        submitRotation(view, rotationSpeed.getValue().doubleValue());
        double remaining = Math.hypot(Mth.wrapDegrees(managedRotation.getYaw() - view.getYaw()),
                managedRotation.getPitch() - view.getPitch());
        if (remaining < 0.5) {
            RotationHandler.isRotating = false;
            ownsRotation = false;
        }
    }

    private void releaseManagedRotation() {
        if (mc.player == null) return;
        RotationManager.INSTANCE.setTargetRotation(new Rotation(mc.player.getYRot(), mc.player.getXRot()));
        if (ownsRotation) {
            RotationHandler.isRotating = false;
            ownsRotation = false;
        }
    }

    /** First entity/block along the managed rotation, matching the source hit result. */
    private HitResult currentHitResult() {
        if (mc.player == null || managedRotation == null) return null;
        return raycast(managedRotation, 3.0);
    }

    private HitResult raycast(Rot2f rotation, double range) {
        if (mc.player == null || mc.level == null || rotation == null) return null;
        Vec3 start = mc.player.getEyePosition(1.0f);
        HitResult blockHit = RaycastUtility.raycastBlock(range, 1.0f, false,
                rotation.getYaw(), rotation.getPitch());
        EntityHitResult entityHit = RaycastUtility.raycastEntity(range, start,
                rotation.getYaw(), rotation.getPitch(), entity -> entity != mc.player && entity.isAlive());
        double blockDistance = blockHit == null ? Double.MAX_VALUE : blockHit.getLocation().distanceTo(start);
        double entityDistance = entityHit == null ? Double.MAX_VALUE : entityHit.getLocation().distanceTo(start);
        return entityDistance < blockDistance ? entityHit : blockHit;
    }

    private static double random(double min, double max) {
        return min >= max ? min : ThreadLocalRandom.current().nextDouble(min, Math.nextUp(max));
    }

    // -------------------------------------------------------------------- ESP

    /**
     * 3D target marker. The source renders these through Epsilon's Lumin
     * RenderPipeline stack; the same geometry is expressed here with 1.20.1's
     * Tesselator while keeping the source textures, colours, animation phases
     * and all three Firefly colour modes. The RenderEvent pose stack is already
     * camera-translated, so every target position is made camera-relative.
     */
    private void renderEsp(PoseStack poseStack, float partialTick) {
        if (mc.gameRenderer == null || target == null) return;
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        AABB box = EntityUtil.getInterpolatedAABB(target, partialTick);

        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        poseStack.pushPose();
        try {
            // Source switches between depth-tested and always-pass pipelines per visibility.
            boolean depthDisabled = mc.player == null || !mc.player.hasLineOfSight(target);
            if (depthDisabled) RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.disableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

            String selected = espMode.getValue();
            if (ESP_CAPTURE.equals(selected)) {
                renderCaptureMark(poseStack, camera, cameraPos, box);
            } else if (ESP_CIRCLE.equals(selected)) {
                renderCircle(poseStack, cameraPos, box);
            } else if (ESP_FIREFLY.equals(selected)) {
                renderFirefly(poseStack, camera, cameraPos, box, partialTick);
            }
        } finally {
            RenderSystem.lineWidth(1.0f);
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            if (prevDepth) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            poseStack.popPose();
        }
    }

    /** Rotating textured four-corner wave marker (source CaptureMarkESP). */
    private void renderCaptureMark(PoseStack poseStack, Camera camera, Vec3 cameraPos, AABB box) {
        double timeSeconds = System.nanoTime() * 1.0E-9;
        float rotation = (float) -((timeSeconds * espRotSpeed.getValue().floatValue() * 60.0) % 360.0);
        float size = Math.max(0f, espSize.getValue().floatValue()) * 0.5f;
        float speed = waveSpeed.getValue().floatValue();
        Color first = espColor1.getValue();
        Color second = espColor2.getValue();
        Vec3 center = box.getCenter();

        poseStack.pushPose();
        try {
            poseStack.translate(center.x - cameraPos.x, center.y - cameraPos.y, center.z - cameraPos.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(-camera.getYRot()));
            poseStack.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rotation));
            Matrix4f matrix = poseStack.last().pose();
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, CAPTUREMARK_TEXTURE);
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            texQuadVertex(buffer, matrix, -size, -size, 0.0f, 0.0f,
                    waveColor(first, second, 0.0f, timeSeconds, speed));
            texQuadVertex(buffer, matrix, -size, size, 0.0f, 1.0f,
                    waveColor(first, second, 0.25f, timeSeconds, speed));
            texQuadVertex(buffer, matrix, size, size, 1.0f, 1.0f,
                    waveColor(first, second, 0.5f, timeSeconds, speed));
            texQuadVertex(buffer, matrix, size, -size, 1.0f, 0.0f,
                    waveColor(first, second, 0.75f, timeSeconds, speed));
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            poseStack.popPose();
        }
    }

    /** Pulsing horizontal ring with a gradient band (source CircleESP). */
    private void renderCircle(PoseStack poseStack, Vec3 cameraPos, AABB box) {
        float ticks = (float) (System.currentTimeMillis() % 1_000_000L) * 0.004f;
        float alpha = 0.35f + 0.65f * ((Mth.sin(ticks * 1.8f) + 1f) * 0.5f)
                * Math.max(0f, circleAlphaFactor.getValue().floatValue());
        float radius = Math.max(0f, circleRadius.getValue().floatValue());
        Vec3 center = box.getCenter();
        float cx = (float) (center.x - cameraPos.x);
        float cy = (float) (box.minY - cameraPos.y) + Mth.sin(ticks) + 1f;
        float cz = (float) (center.z - cameraPos.z);
        Color side = sideColor.getValue();
        Color line = lineColor.getValue();
        Matrix4f matrix = poseStack.last().pose();

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (float i = 0f; i <= (float) (Math.PI * 2.0); i += (float) (Math.PI * 2.0) / 64f) {
            float vx = (float) (radius * Math.cos(i));
            float vz = (float) (radius * Math.sin(i));
            buffer.vertex(matrix, cx + vx, cy - Mth.sin(ticks + 1f) / 2.7f, cz + vz)
                    .color(circleBandColor(side, 0.0f).getRGB()).endVertex();
            buffer.vertex(matrix, cx + vx, cy, cz + vz)
                    .color(circleBandColor(side, 0.52f * alpha).getRGB()).endVertex();
        }
        BufferUploader.drawWithShader(buffer.end());

        int lineAlpha = Mth.clamp(Math.round(line.getAlpha() * alpha), 0, 255);
        int lineArgb = new Color(line.getRed(), line.getGreen(), line.getBlue(), lineAlpha).getRGB();
        RenderSystem.lineWidth(2.0f);
        buffer.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= 180; i++) {
            float radAngle = (float) (i * Math.PI * 2 / 90);
            float nextAngle = (float) ((i + 1) * Math.PI * 2 / 90);
            colorVertex(buffer, matrix, cx - Mth.sin(radAngle) * radius, cy, cz + Mth.cos(radAngle) * radius, lineArgb);
            colorVertex(buffer, matrix, cx - Mth.sin(nextAngle) * radius, cy, cz + Mth.cos(nextAngle) * radius, lineArgb);
        }
        BufferUploader.drawWithShader(buffer.end());
    }

    /** Three rotating textured trails with the source's Solid/Blend/Rainbow colour rules. */
    private void renderFirefly(PoseStack poseStack, Camera camera, Vec3 cameraPos, AABB box, float partialTick) {
        int length = Math.max(0, fireflyLength.getValue().intValue());
        int factor = Math.max(1, fireflyFactor.getValue().intValue());
        float shaking = Math.max(0.001f, fireflyShaking.getValue().floatValue());
        float amplitude = fireflyAmplitude.getValue().floatValue();
        float width = target.getBbWidth();
        float height = target.getBbHeight();
        float age = (float) (target.tickCount - 1) + partialTick;
        Vec3 center = box.getCenter();
        float cx = (float) (center.x - cameraPos.x);
        float cy = (float) (box.minY - cameraPos.y);
        float cz = (float) (center.z - cameraPos.z);
        String mode = fireflyColorMode.getValue();
        Color primary = fireflyColor.getValue();
        Color secondary = fireflyColor2.getValue();
        float mix = Mth.clamp(fireflyColorMix.getValue().floatValue(), 0f, 1f);
        float colorSpeed = fireflyColorSpeed.getValue().floatValue();
        float rainbowSpeed = fireflyRainbowSpeed.getValue().floatValue();
        float rainbowSat = Mth.clamp(fireflyRainbowSaturation.getValue().floatValue(), 0f, 1f);
        float rainbowBright = Mth.clamp(fireflyRainbowBrightness.getValue().floatValue(), 0f, 1f);

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, FIREFLY_TEXTURE);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int ring = 0; ring < 3; ring++) {
            for (int i = 0; i <= length; i++) {
                double radians = Math.toRadians(((i / 1.5f + age) * factor + ring * 120) % (factor * 360));
                double sinQuad = Math.sin(Math.toRadians(age * 2.5f + i * (ring + 1)) * amplitude) / shaking;
                float offset = length <= 0 ? 0f : (float) i / length;
                float px = cx + (float) (Math.cos(radians) * width);
                float py = cy + height * 0.5f + (float) sinQuad;
                float pz = cz + (float) (Math.sin(radians) * width);
                float scale = Math.max(0.24f * offset, 0.2f);
                Color color = resolveFireflyColor(age, i, ring, length, mode, primary, secondary,
                        mix, colorSpeed, rainbowSpeed, rainbowSat, rainbowBright);

                poseStack.pushPose();
                try {
                    poseStack.translate(px, py, pz);
                    poseStack.mulPose(Axis.YP.rotationDegrees(-camera.getYRot()));
                    poseStack.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
                    Matrix4f matrix = poseStack.last().pose();
                    texQuadVertex(buffer, matrix, -scale, scale, 0.0f, 1.0f, color);
                    texQuadVertex(buffer, matrix, scale, scale, 1.0f, 1.0f, color);
                    texQuadVertex(buffer, matrix, scale, -scale, 1.0f, 0.0f, color);
                    texQuadVertex(buffer, matrix, -scale, -scale, 0.0f, 0.0f, color);
                } finally {
                    poseStack.popPose();
                }
            }
        }
        BufferUploader.drawWithShader(buffer.end());
    }

    private void markDeobfHit(LivingEntity entity) {
        if (!ESP_DEOBF.equals(espMode.getValue()) || entity.isDeadOrDying()) {
            return;
        }
        long now = System.currentTimeMillis();
        DeobfEffect effect = this.deobfEffects.get(entity.getId());
        if (effect == null || effect.target != entity || effect.killedAtMs >= 0L) {
            this.deobfEffects.put(entity.getId(), new DeobfEffect(entity, now));
        }
    }

    /**
     * Billboard quads textured from the source's DeobfESP TextureMode images.
     * The source pipeline is translucent, unculled and depth-independent; the
     * 1.20.1 equivalent is a POSITION_TEX_COLOR batch with the same timing,
     * aspect ratios, tint and fly-up death animation.
     */
    private void renderDeobfEffects(PoseStack poseStack, float partialTick) {
        if (this.deobfEffects.isEmpty() || mc.level == null || mc.gameRenderer == null) {
            return;
        }
        boolean niuren = deobfMode.is("Niuren");
        ResourceLocation texture = niuren ? DEOBF_TEXTURE_NIUREN : DEOBF_TEXTURE_MENGCHA;
        float baseWidth = Math.max(0.01f, deobfSize.getValue().floatValue());
        float baseHeight = baseWidth * (niuren ? 751.0f / 376.0f : 1280.0f / 1073.0f);
        float spins = Math.max(0f, deobfSpins.getValue().floatValue());
        float wobble = Math.max(0f, deobfWobble.getValue().floatValue());
        float flyHeight = deobfFlyHeight.getValue().floatValue();
        long now = System.currentTimeMillis();
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();

        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();

        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture);
        try {
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            Iterator<Map.Entry<Integer, DeobfEffect>> iterator = this.deobfEffects.entrySet().iterator();
            while (iterator.hasNext()) {
                DeobfEffect effect = iterator.next().getValue();
                LivingEntity target = effect.target;
                if (target.level() != mc.level) {
                    iterator.remove();
                    continue;
                }
                if (effect.killedAtMs < 0L && target.isDeadOrDying()) {
                    effect.beginKill(now, partialTick);
                } else if (effect.killedAtMs < 0L && target.isRemoved()) {
                    iterator.remove();
                    continue;
                }
                if (effect.killedAtMs >= 0L && now - effect.killedAtMs >= DEOBF_KILL_MS) {
                    iterator.remove();
                    continue;
                }

                float drawWidth;
                float drawHeight;
                float rotation;
                float offsetX;
                float offsetY;
                Color tint;
                Vec3 anchor;

                if (effect.killedAtMs < 0L) {
                    float introProgress = deobfProgress(now - effect.createdAtMs, DEOBF_INTRO_MS);
                    float reactionProgress = deobfProgress(now - effect.lastHitAtMs, DEOBF_INTRO_MS);
                    float pop = easeOutElastic(Mth.clamp(introProgress / 0.28f, 0f, 1f));
                    float damping = 1.0f - reactionProgress;
                    float squash = (float) Math.sin(reactionProgress * Math.PI * 10.0) * damping * 0.14f * wobble;

                    drawWidth = baseWidth * pop * (1.0f + squash);
                    drawHeight = baseHeight * pop * (1.0f - squash * 0.55f);
                    rotation = deobfAliveRotation(effect, now, spins, wobble);
                    offsetX = (float) Math.sin(reactionProgress * Math.PI * 24.0) * damping * baseWidth * 0.09f * wobble;
                    offsetY = -Math.abs((float) Math.sin(reactionProgress * Math.PI * 8.0)) * damping * baseWidth * 0.08f * wobble;
                    tint = deobfHitTint(reactionProgress, 255);
                    anchor = target.getEyePosition(partialTick);
                } else {
                    float killProgress = deobfProgress(now - effect.killedAtMs, DEOBF_KILL_MS);
                    float flyProgress = easeInCubic(killProgress);
                    float scale = 1.0f + easeOutCubic(killProgress) * 0.45f;
                    float squash = (float) Math.sin(killProgress * Math.PI * 10.0) * (1.0f - killProgress) * 0.18f * wobble;

                    drawWidth = baseWidth * scale * (1.0f + squash);
                    drawHeight = baseHeight * scale * (1.0f - squash * 0.55f);
                    rotation = deobfAliveRotation(effect, effect.killedAtMs, spins, wobble) + flyProgress * 1440.0f;
                    offsetX = (float) Math.sin(killProgress * Math.PI * 6.0) * killProgress * baseWidth * 0.35f * wobble;
                    offsetY = 0.0f;

                    float fadeProgress = Mth.clamp((killProgress - 0.58f) / 0.42f, 0f, 1f);
                    int alpha = Mth.clamp(Math.round(255.0f * (1.0f - easeInCubic(fadeProgress))), 0, 255);
                    tint = deobfRedTint(1.0f - easeOutCubic(killProgress), alpha);
                    anchor = effect.deathAnchor.add(0.0, drawHeight / 2.0 + flyProgress * flyHeight, 0.0);
                }

                Vec3 relative = anchor.subtract(cameraPos);
                poseStack.pushPose();
                try {
                    poseStack.translate(relative.x, relative.y, relative.z);
                    poseStack.mulPose(Axis.YP.rotationDegrees(-camera.getYRot()));
                    poseStack.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
                    poseStack.translate(offsetX, offsetY, 0.0f);
                    poseStack.mulPose(Axis.ZP.rotationDegrees(rotation));
                    Matrix4f matrix = poseStack.last().pose();
                    float halfWidth = drawWidth / 2.0f;
                    float halfHeight = drawHeight / 2.0f;
                    int argb = tint.getRGB();
                    buffer.vertex(matrix, -halfWidth, halfHeight, 0.0f).uv(0.0f, 1.0f).color(argb).endVertex();
                    buffer.vertex(matrix, halfWidth, halfHeight, 0.0f).uv(1.0f, 1.0f).color(argb).endVertex();
                    buffer.vertex(matrix, halfWidth, -halfHeight, 0.0f).uv(1.0f, 0.0f).color(argb).endVertex();
                    buffer.vertex(matrix, -halfWidth, -halfHeight, 0.0f).uv(0.0f, 0.0f).color(argb).endVertex();
                } finally {
                    poseStack.popPose();
                }
            }
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            if (buffer.building()) {
                buffer.end().release();
            }
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.defaultBlendFunc();
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            if (prevDepth) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
        }
    }

    private static float deobfAliveRotation(DeobfEffect effect, long now, float spins, float wobble) {
        long aliveElapsed = Math.max(0L, now - effect.createdAtMs);
        float introProgress = deobfProgress(aliveElapsed, DEOBF_INTRO_MS);
        float reactionProgress = deobfProgress(Math.max(0L, now - effect.lastHitAtMs), DEOBF_INTRO_MS);
        float introRotation = spins * 360.0f * easeOutExpo(introProgress);
        float continuousSeconds = Math.max(0L, aliveElapsed - DEOBF_INTRO_MS) / 1000.0f;
        float reactionWobble = (float) Math.sin(reactionProgress * Math.PI * 12.0)
                * (1.0f - reactionProgress) * 28.0f * wobble;
        return introRotation + continuousSeconds * 180.0f + reactionWobble;
    }

    private static Color deobfHitTint(float reactionProgress, int alpha) {
        float redProgress = Mth.clamp((float) Math.sin(
                Mth.clamp(reactionProgress / 0.72f, 0f, 1f) * Math.PI), 0f, 1f);
        return deobfRedTint(redProgress, alpha);
    }

    private static Color deobfRedTint(float redProgress, int alpha) {
        int greenBlue = Mth.clamp(Math.round(Mth.lerp(Mth.clamp(redProgress, 0f, 1f), 255f, 42f)), 0, 255);
        return new Color(255, greenBlue, greenBlue, Mth.clamp(alpha, 0, 255));
    }

    private static float deobfProgress(long elapsed, long duration) {
        return Mth.clamp(elapsed / (float) duration, 0f, 1f);
    }

    private static float easeOutElastic(float value) {
        if (value <= 0f || value >= 1f) {
            return value;
        }
        return (float) (Math.pow(2.0, -10.0 * value)
                * Math.sin((value * 10.0 - 0.75) * (2.0 * Math.PI / 3.0)) * 0.5f + 1.0);
    }

    private static float easeOutExpo(float value) {
        return value >= 1f ? 1f : 1f - (float) Math.pow(2.0, -10.0 * value);
    }

    private static float easeInCubic(float value) {
        return value * value * value;
    }

    private static float easeOutCubic(float value) {
        float inverse = 1f - value;
        return 1f - inverse * inverse * inverse;
    }

    private static final class DeobfEffect {
        private final LivingEntity target;
        private final long createdAtMs;
        private final long lastHitAtMs;
        private long killedAtMs = -1L;
        private Vec3 deathAnchor;

        private DeobfEffect(LivingEntity target, long now) {
            this.target = target;
            this.createdAtMs = now;
            this.lastHitAtMs = now;
        }

        private void beginKill(long now, float partialTick) {
            this.killedAtMs = now;
            this.deathAnchor = target.getEyePosition(partialTick);
        }
    }

    private static Color resolveFireflyColor(float age, int index, int ring, int length, String mode,
                                             Color primary, Color secondary, float mix, float colorSpeed,
                                             float rainbowSpeed, float rainbowSat, float rainbowBright) {
        float progress = length <= 0 ? 0f : (float) index / length;
        if (FIREFLY_BLEND.equals(mode)) {
            float wave = (Mth.sin(age * colorSpeed * 0.25f + progress * 6.2831855f + ring) + 1f) * 0.5f;
            return interpolate(primary, secondary, Mth.clamp(wave * mix, 0f, 1f));
        }
        if (FIREFLY_RAINBOW.equals(mode)) {
            float hue = Mth.frac(age * 0.01f * rainbowSpeed + progress + ring * 0.17f);
            Color rainbow = Color.getHSBColor(hue, rainbowSat, rainbowBright);
            return new Color(rainbow.getRed(), rainbow.getGreen(), rainbow.getBlue(), primary.getAlpha());
        }
        return primary;
    }

    private static Color waveColor(Color first, Color second, float progress, double timeSeconds, float speed) {
        float wave = (float) Math.sin(progress * (float) (Math.PI * 2.0) + timeSeconds * speed);
        return interpolate(first, second, (wave + 1f) * 0.5f);
    }

    private static Color interpolate(Color first, Color second, float amount) {
        float t = Mth.clamp(amount, 0f, 1f);
        return new Color(
                (int) Mth.lerp(t, first.getRed(), second.getRed()),
                (int) Mth.lerp(t, first.getGreen(), second.getGreen()),
                (int) Mth.lerp(t, first.getBlue(), second.getBlue()),
                (int) Mth.lerp(t, first.getAlpha(), second.getAlpha()));
    }

    /** Source CircleESP builds the band colour from alpha, green and blue channels. */
    private static Color circleBandColor(Color side, float alpha) {
        return new Color(side.getAlpha() / 255.0f, side.getGreen() / 255.0f,
                side.getBlue() / 255.0f, alpha);
    }

    private static void texQuadVertex(BufferBuilder buffer, Matrix4f matrix, float x, float y,
                                      float u, float v, Color color) {
        buffer.vertex(matrix, x, y, 0.0f).uv(u, v)
                .color(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha())
                .endVertex();
    }

    private static void colorVertex(BufferBuilder buffer, Matrix4f matrix, float x, float y, float z, int argb) {
        buffer.vertex(matrix, x, y, z).color(argb).endVertex();
    }

    private void resetState() {
        targets = null;
        target = null;
        attackQueued = false;
        lastAttackTime = 0L;
        managedRotation = null;
        lastRotationBase = null;
        ownsRotation = false;
        targetThisTick = false;
        aiPreviousYaw = 0.0f;
        aiPreviousPitch = 0.0f;
        aiPreviousTick = Integer.MIN_VALUE;
        polarClickAccumulator = 0.0;
        polarPrevYawDelta = 0.0f;
        polarPrevPitchDelta = 0.0f;
        polarLastTarget = null;
        polarLastTick = Integer.MIN_VALUE;
        fallTicks = 0;
        targetIndex = 0;
        switchTimer.reset();
        deobfEffects.clear();
    }
}
