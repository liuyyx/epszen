package shit.zen.epsilon.modules.impl.combat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.modules.impl.movement.EpsilonElytraFly;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.EntityHurtEvent;
import shit.zen.event.impl.EntityRemoveEvent;
import shit.zen.event.impl.FallFlyingEvent;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.PreMotionEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.SettingVisibility;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.rotation.Rotation;

/**
 * Epsilon Elytra Combat, rewritten against OpenZen / Minecraft 1.20.1.
 *
 * <p>The 26.2 source splits this module into twenty-plus classes (behaviours,
 * predictors, a background voxel A* navigator and an input solver). All core
 * combat logic is kept in this single file: target lifecycle, three behaviour
 * state machines (Follow / Mace / Spear), motion prediction, bounded flight
 * planning with local avoidance and a main-thread 26-direction A*, the
 * velocity-to-rotation solver, weapon control and the vector overlay.</p>
 *
 * <p>1.20.1 differences are handled explicitly: spears are detected through
 * the SPEAR use animation, mace swings use the currently held item, and the
 * 1.20.5+ damage / kinetic-hit packets are replaced with local hurt/attack
 * events. See PORT_RULES.md "未移植项" for the full list.</p>
 */
public class EpsilonElytraCombat extends Module {

    public static EpsilonElytraCombat INSTANCE;

    private static final String MODE_FOLLOW = "Follow";
    private static final String MODE_MACE = "Mace";
    private static final String MODE_SPEAR = "Spear";
    private static final String CONTROL_INPUT = "Input";
    private static final String CONTROL_DIRECT = "DirectVelocity";
    private static final String PREDICT_LINEAR = "Linear";
    private static final String PREDICT_QUADRATIC = "Quadratic";
    private static final String PREDICT_NV = "NV";

    // ---------------------------------------------------------------- settings
    private final ModeSetting mode = new ModeSetting("Mode", MODE_FOLLOW, MODE_MACE, MODE_SPEAR) {
        @Override
        public void onChanged(String oldValue, String newValue) {
            onModeChanged();
        }
    }.withDefault(MODE_FOLLOW);
    private final NumberSetting switchModeKey =
            new NumberSetting("Switch Mode Key", KeybindUtils.NONE, -8, 348, 1);
    private final NumberSetting targetRange = new NumberSetting("Target Range", 80, 8, 256, 1);
    private final BooleanSetting dynamicTarget = new BooleanSetting("Dynamic Target", false);
    private final BooleanSetting onlyWhenNoWASD = new BooleanSetting("Only When No WASD", false);
    private final BooleanSetting autoControlElytra = new BooleanSetting("Auto Control Elytra", true);

    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false);
    private final BooleanSetting animals = new BooleanSetting("Animals", false);
    private final BooleanSetting villagers = new BooleanSetting("Villagers", false);
    private final BooleanSetting ambient = new BooleanSetting("Ambient", false);
    private final BooleanSetting water = new BooleanSetting("Water", false);
    private final BooleanSetting others = new BooleanSetting("Others", false);
    private final BooleanSetting invisible = new BooleanSetting("Invisible", false);
    private final BooleanSetting followFriend = new BooleanSetting("Follow Friend", false);
    private final ModeSetting predictorMode = new ModeSetting(
            "Predictor", PREDICT_NV, PREDICT_LINEAR, PREDICT_QUADRATIC).withDefault(PREDICT_NV);
    private final NumberSetting predictTicks = new NumberSetting("Predict Ticks", 2, 0, 20, 1);
    private final NumberSetting predictionHistory = new NumberSetting("Prediction History", 5, 2, 20, 1);

    private final NumberSetting stopDistance = new NumberSetting("Stop Distance", 6.0, 1.0, 32.0, 0.5);
    private final NumberSetting followGroundHeight =
            new NumberSetting("Follow Ground Height", 2.0, 0.0, 12.0, 0.5);
    private final BooleanSetting pathfinding = new BooleanSetting("Pathfinding", true);
    private final SettingVisibility pathVisible = pathfinding::getValue;
    private final NumberSetting searchRadius = new NumberSetting("Search Radius", 24, 6, 64, 1, pathVisible);
    private final NumberSetting maxNodes = new NumberSetting("Max Nodes", 1200, 100, 6000, 100, pathVisible);
    private final NumberSetting dataSize = new NumberSetting("Data Size", 50, 25, 100, 5, pathVisible);

    private final NumberSetting maceEngageRange =
            new NumberSetting("Mace Range", 10.0, 2.0, 16.0, 0.5);
    private final NumberSetting maceHeight = new NumberSetting("Mace Height", 10.0, 2.0, 32.0, 0.5);
    private final NumberSetting maceGroundHeight =
            new NumberSetting("Mace Ground Height", 10.0, 2.0, 32.0, 0.5);
    private final NumberSetting maceFollowMinHeight =
            new NumberSetting("Mace Min Follow Height", 1.5, 0.0, 12.0, 0.5);
    private final NumberSetting maceYBias = new NumberSetting("Mace Y Bias", 3.0, -10.0, 10.0, 0.5);
    private final NumberSetting macePullUpTicks =
            new NumberSetting("Mace Pull Up Max Ticks", 20, 1, 100, 1);
    private final BooleanSetting maceUsePredictor = new BooleanSetting("Mace Use Predictor", true);
    private final NumberSetting maceAttackThreshold =
            new NumberSetting("Mace Attack Threshold", 0.75, 0.1, 1.0, 0.05);
    private final BooleanSetting maceSwingHand = new BooleanSetting("Mace Swing Hand", true);
    private final BooleanSetting maceAntiShield = new BooleanSetting("Mace Anti Shield", true);
    private final BooleanSetting maceSmoothFlight = new BooleanSetting("Mace Smooth Flight", true);
    private final BooleanSetting maceAngleOptimize = new BooleanSetting("Mace Angle Optimize", false);
    private final NumberSetting maceDownAngle = new NumberSetting(
            "Mace Down Angle", 30.5, 5.0, 80.0, 0.5, maceAngleOptimize::getValue);

    private final NumberSetting spearEngageRange = new NumberSetting("Spear Range", 8.0, 2.0, 24.0, 0.5);
    private final NumberSetting spearMinRange = new NumberSetting("Spear Min Range", 1.0, 0.0, 8.0, 0.5);
    private final NumberSetting spearLungeStrength =
            new NumberSetting("Spear Lunge Strength", 3.7, 0.5, 15.0, 0.1);
    private final NumberSetting spearPullOverTicks =
            new NumberSetting("Spear Pull Over Ticks", 6, 1, 40, 1);
    private final BooleanSetting spearUsePredictor = new BooleanSetting("Spear Use Predictor", true);
    private final BooleanSetting spearAntiSpear = new BooleanSetting("Spear Anti Spear", true);
    private final SettingVisibility spearAntiVisible = spearAntiSpear::getValue;
    private final NumberSetting spearAntiSpearExtra = new NumberSetting(
            "Spear Anti Extra Distance", 1.0, 0.0, 8.0, 0.5, spearAntiVisible);
    private final BooleanSetting logSpearHit = new BooleanSetting("Log Spear Hit", false);

    private final ModeSetting controlMode =
            new ModeSetting("Control Mode", CONTROL_INPUT, CONTROL_DIRECT).withDefault(CONTROL_INPUT);
    private final NumberSetting maxFlightSpeed = new NumberSetting("Max Flight Speed", 2.0, 0.5, 10.0, 0.1);
    private final BooleanSetting allowFirework = new BooleanSetting("Allow Firework", true);

    private final BooleanSetting render = new BooleanSetting("Render Vector", true);
    private final ColorSetting renderColor = new ColorSetting(
            "Render Color", new Color(255, 133, 161, 210), render::getValue);
    private final NumberSetting renderWidth =
            new NumberSetting("Render Width", 2.0, 0.5, 8.0, 0.5, render::getValue);

    // ------------------------------------------------------------- data types
    private enum TargetAction { AFK, SLOW_SPEED, TOWARDS, ESCAPING, CIRCLING }

    private enum HitType { MACE, SPEAR }

    private enum MaceState { NONE, PULL_UP, FOLLOW, WAIT_ATTACK }

    private enum SpearState { NONE, FOLLOW, NEAR_FOLLOW, PULL_OVER }

    private record FlightIntent(Vec3 desiredVelocity, Vec3 lookDirection,
                                boolean directVelocity, boolean useFirework) {
        static FlightIntent idle(Vec3 lookDirection) {
            return new FlightIntent(Vec3.ZERO, lookDirection, false, false);
        }
    }

    private record CombatInput(boolean forward, boolean back, boolean left, boolean right,
                               boolean jump, boolean sneak, float yaw, float pitch, Vec3 directVelocity) {
        float forwardImpulse() {
            return forward == back ? 0.0f : (forward ? 1.0f : -1.0f);
        }

        float strafeImpulse() {
            return left == right ? 0.0f : (left ? 1.0f : -1.0f);
        }

        boolean hasMoveInput() {
            return forward || back || left || right || jump || sneak;
        }
    }

    private record DirectionInput(boolean forward, boolean back, boolean left, boolean right) {
    }

    private record TargetSnapshot(LivingEntity entity, Vec3 position, Vec3 velocity,
                                  Vec3 predictedPosition, TargetAction action, boolean onGround,
                                  boolean supported, boolean usingSpear) {
    }

    private record Sample(Vec3 position, int tick) {
    }

    /** Bounded main-thread A* result: raw block-centre waypoints. */
    private record PathPlan(Vec3 nextPoint, List<Vec3> points) {
    }

    // ------------------------------------------------------------------ state
    private final MotionTracker motionTracker = new MotionTracker();
    private final HitTracker hitTracker = new HitTracker();
    private final FollowBehavior followBehavior = new FollowBehavior();
    private final MaceBehavior maceBehavior = new MaceBehavior();
    private final SpearBehavior spearBehavior = new SpearBehavior();
    private final Planner planner = new Planner();
    private final Navigator navigator = new Navigator();

    private Behavior currentBehavior;
    private LivingEntity target;
    private CombatInput controlInput;
    private FlightIntent latestIntent = FlightIntent.idle(Vec3.ZERO);
    private EpsilonElytraFly.Pitch40ControlState capturedElytraState;
    private boolean changedElytraControl;
    private int savedSpearSlot = -1;
    private boolean spearInventorySwapped;
    private boolean switchKeyWasDown;
    private int pathAge;
    private Vec3 pathGoal;

    public double lastFallDistance;

    public EpsilonElytraCombat() {
        super("Elytra Combat", Category.COMBAT);
        INSTANCE = this;
        this.currentBehavior = this.followBehavior;
    }

    @Override
    public void onEnable() {
        this.currentBehavior = behaviorFor(this.mode.getValue());
        EpsilonElytraFly fly = EpsilonElytraFly.INSTANCE;
        this.capturedElytraState = fly == null ? null : fly.capturePitch40ControlState();
        this.changedElytraControl = false;
        if (this.autoControlElytra.getValue() && fly != null && this.capturedElytraState != null
                && (!this.capturedElytraState.enabled()
                        || !"Control".equals(this.capturedElytraState.mode()))) {
            // ElytraFly exposes mode control through restorePitch40Control; use it so
            // Auto Control Elytra actually forces Control mode, not just enables the
            // module. All other pitch40 fields are copied from the captured state.
            fly.restorePitch40Control(new EpsilonElytraFly.Pitch40ControlState(
                    true, "Control",
                    this.capturedElytraState.lowerBounds(),
                    this.capturedElytraState.autoTakeoff(),
                    this.capturedElytraState.takeoffTargetHeight(),
                    this.capturedElytraState.autoFirework(),
                    this.capturedElytraState.yawOverride()));
            this.changedElytraControl = true;
        }
        resetState();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        stopSpearUse();
        this.navigator.reset();
        this.planner.reset();
        this.controlInput = null;
        this.target = null;
        this.latestIntent = FlightIntent.idle(Vec3.ZERO);
        EpsilonElytraFly fly = EpsilonElytraFly.INSTANCE;
        if (this.changedElytraControl && fly != null && this.capturedElytraState != null) {
            fly.restorePitch40Control(this.capturedElytraState);
        }
        super.onDisable();
    }

    // --------------------------------------------------------------- events
    @EventTarget(EventPriority.HIGH)
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null || !canControlFlight()) {
            clearControl();
            pollSwitchKey();
            return;
        }
        if (this.onlyWhenNoWASD.getValue() && hasMovementControl()) {
            clearControl();
            pollSwitchKey();
            return;
        }

        this.navigator.tick();
        refreshTarget();
        if (this.target == null) {
            clearControl();
            pollSwitchKey();
            return;
        }

        TargetSnapshot snapshot = this.motionTracker.update(
                this.target,
                mc.player.tickCount,
                this.predictorMode.getValue(),
                this.predictTicks.getValue().intValue(),
                this.predictionHistory.getValue().intValue()
        );
        this.hitTracker.setContext(mc.player, this.target);
        processHits();

        FlightIntent intent = this.currentBehavior.tick(snapshot);
        this.latestIntent = clampIntent(intent);
        this.controlInput = toInput(mc.player, this.latestIntent);
        this.lastFallDistance = mc.player.fallDistance;
        pollSwitchKey();
    }

    /** Applies the planned rotation after ElytraFly's tick-time rotation update. */
    @EventTarget(EventPriority.LOWEST)
    public void onPreMotion(PreMotionEvent event) {
        if (this.controlInput == null || !isEnabled() || mc.player == null) {
            return;
        }
        RotationManager.INSTANCE.setTargetRotation(this.controlInput.yaw(), this.controlInput.pitch());
    }

    /** Fall-flying physics reads getXRot(); the planned pitch must win over ElytraFly. */
    @EventTarget(EventPriority.LOWEST)
    public void onFallFlying(FallFlyingEvent event) {
        if (this.controlInput == null || !isEnabled()) {
            return;
        }
        event.setPitch(this.controlInput.pitch());
    }

    /** WASD sectors from the direction solver replace real keyboard input. */
    @EventTarget(EventPriority.LOWEST)
    public void onStrafe(StrafeEvent event) {
        if (this.controlInput == null || !isEnabled() || !canControlFlight()) {
            return;
        }
        event.setForward(this.controlInput.forwardImpulse());
        event.setStrafe(this.controlInput.strafeImpulse());
        // In OpenZen the StrafeEvent "sprinting" field is wired to input.jumping.
        event.setSprinting(this.controlInput.jump());
    }

    /** DirectVelocity: seed the travel velocity with the planned vector. */
    @EventTarget(EventPriority.HIGH)
    public void onGameTick(GameTickEvent event) {
        if (!isEnabled() || this.controlInput == null || mc.player == null || mc.level == null) {
            return;
        }
        Vec3 direct = this.controlInput.directVelocity();
        if (direct == null) {
            return;
        }
        if (isSegmentClear(mc.player, mc.player.position(), mc.player.position().add(direct))) {
            mc.player.setDeltaMovement(direct);
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!isEnabled() || !event.isIncoming() || mc.player == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundTeleportEntityPacket teleport) {
            this.motionTracker.noteTeleport(teleport.getId());
        } else if (event.getPacket() instanceof ClientboundEntityEventPacket status) {
            // 1.20.1 has no KINETIC_HIT status; any status on a spear-using target
            // that coincides with a recent local attack is treated as a hit.
            Entity eventEntity = status.getEntity(mc.level);
            if (this.target != null && eventEntity != null && eventEntity.getId() == this.target.getId()
                    && this.hitTracker.attackedTargetRecently(mc.player.tickCount, 3)
                    && isUsingSpear(this.target)) {
                this.hitTracker.offer(HitType.SPEAR);
            }
        }
    }

    /** Player.attack HEAD fires this before the entity is damaged. */
    @EventTarget
    public void onAttack(EntityRemoveEvent event) {
        if (!isEnabled() || event.dead() || mc.player == null || this.target == null) {
            return;
        }
        if (event.entity() == this.target) {
            this.hitTracker.markAttack(this.target, mc.player.tickCount);
            this.hitTracker.offer(HitType.SPEAR);
            this.currentBehavior.onAttack();
        }
    }

    /** 1.20.1 replacement for the 1.20.5+ MACE_SMASH damage packet. */
    @EventTarget
    public void onEntityHurt(EntityHurtEvent event) {
        if (!isEnabled() || mc.player == null || this.target == null) {
            return;
        }
        if (event.entity() == this.target && isFromLocalPlayer(event.damageSource())) {
            this.hitTracker.offer(HitType.MACE);
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (!this.render.getValue() || this.controlInput == null || mc.player == null) {
            return;
        }
        Vec3 velocity = this.latestIntent.desiredVelocity();
        if (velocity.lengthSqr() < 1.0E-8) {
            return;
        }
        Vec3 start = mc.player.position().add(0.0, mc.player.getBbHeight() * 0.5, 0.0);
        Vec3 end = start.add(velocity.normalize().scale(4.0));
        drawLine(event.poseStack(), start, end,
                this.renderColor.getValue(), this.renderWidth.getValue().floatValue());
    }

    public String getInfo() {
        String state = this.currentBehavior == null ? "Idle" : this.currentBehavior.stateName();
        return this.target == null
                ? this.mode.getValue() + " " + state
                : this.target.getName().getString() + " " + state;
    }

    public CombatInput getControlInput() {
        return this.controlInput;
    }

    public boolean isControllingCombat() {
        return isEnabled() && this.currentBehavior != null;
    }

    public boolean shouldUseFirework() {
        return this.allowFirework.getValue() && this.latestIntent.useFirework();
    }

    public net.minecraft.client.player.LocalPlayer player() {
        return mc.player;
    }

    public Vec3 playerLook() {
        return mc.player == null ? Vec3.ZERO : mc.player.getLookAngle();
    }

    // -------------------------------------------------------------- targeting
    private void refreshTarget() {
        if (this.target != null
                && (!this.target.isAlive()
                || this.target.level() != mc.level
                || mc.player.distanceTo(this.target) > this.targetRange.getValue().doubleValue())) {
            this.target = null;
        }
        if (this.target == null || this.dynamicTarget.getValue()) {
            this.target = acquireTarget();
        }
    }

    private LivingEntity acquireTarget() {
        double range = this.targetRange.getValue().doubleValue();
        Vec3 eye = mc.player.getEyePosition();
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living, eye, range)) {
                continue;
            }
            double distance = eye.distanceTo(RotationUtilClosest.closest(eye, living.getBoundingBox()));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = living;
            }
        }
        return best;
    }

    private boolean isValidTarget(LivingEntity living, Vec3 eye, double range) {
        if (living == mc.player || !living.isAlive() || living.isDeadOrDying() || living.isSpectator()) {
            return false;
        }
        if (!living.isInvisible() || this.invisible.getValue()) {
            // fall through to type filtering
        } else {
            return false;
        }
        if (RotationUtilClosest.closest(eye, living.getBoundingBox()).distanceTo(eye) > range) {
            return false;
        }
        if (living instanceof Player player) {
            if (EpsilonClientSetting.INSTANCE != null && EpsilonClientSetting.INSTANCE.isFriendly(player)) {
                return this.followFriend.getValue();
            }
            return this.players.getValue();
        }
        if (living instanceof Villager) {
            return this.villagers.getValue();
        }
        if (living instanceof AmbientCreature) {
            return this.ambient.getValue();
        }
        if (living instanceof WaterAnimal) {
            return this.water.getValue();
        }
        if (living instanceof Monster) {
            return this.mobs.getValue();
        }
        if (living instanceof Animal) {
            return this.animals.getValue();
        }
        return this.others.getValue();
    }

    private boolean canControlFlight() {
        EpsilonElytraFly fly = EpsilonElytraFly.INSTANCE;
        if (fly == null || !fly.isEnabled()) {
            return false;
        }
        // Auto Control Elytra forces Control mode on enable; read the active
        // mode back from ElytraFly so manual Pitch40 sessions are left alone.
        String active = fly.capturePitch40ControlState().mode();
        return active == null || "Control".equals(active);
    }

    private boolean hasMovementControl() {
        return mc.options.keyUp.isDown() || mc.options.keyDown.isDown()
                || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown()
                || mc.options.keyJump.isDown() || mc.options.keyShift.isDown();
    }

    private void pollSwitchKey() {
        int key = this.switchModeKey.getValue().intValue();
        if (key == KeybindUtils.NONE) {
            this.switchKeyWasDown = false;
            return;
        }
        boolean down = KeybindUtils.isPressed(key);
        if (down && !this.switchKeyWasDown) {
            cycleMode();
        }
        this.switchKeyWasDown = down;
    }

    private void cycleMode() {
        String[] modes = this.mode.getModes();
        int index = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(this.mode.getValue())) {
                index = i;
                break;
            }
        }
        String next = modes[Math.floorMod(index + 1, modes.length)];
        switchBehavior(next);
        this.mode.setValue(next);
        resetState();
    }

    private void onModeChanged() {
        // ModeSetting.withDefault fires during field initialization, before the
        // trackers and behaviours exist; skip that synthetic callback.
        if (this.motionTracker == null || this.currentBehavior == null) {
            return;
        }
        switchBehavior(this.mode.getValue());
        resetState();
    }

    /** Resets the outgoing behaviour before handing control to the new mode. */
    private void switchBehavior(String value) {
        Behavior next = behaviorFor(value);
        if (next == this.currentBehavior) {
            return;
        }
        Behavior previous = this.currentBehavior;
        if (previous == this.spearBehavior) {
            stopSpearUse();
        }
        if (previous != null) {
            previous.reset();
        }
        this.currentBehavior = next;
    }

    private Behavior behaviorFor(String value) {
        if (MODE_MACE.equals(value)) {
            return this.maceBehavior;
        }
        if (MODE_SPEAR.equals(value)) {
            return this.spearBehavior;
        }
        return this.followBehavior;
    }

    private void resetState() {
        this.motionTracker.reset();
        this.hitTracker.clear();
        this.navigator.reset();
        this.planner.reset();
        this.controlInput = null;
        this.latestIntent = FlightIntent.idle(Vec3.ZERO);
        this.currentBehavior.reset();
    }

    private void clearControl() {
        this.controlInput = null;
        this.latestIntent = FlightIntent.idle(Vec3.ZERO);
        this.target = null;
        this.navigator.reset();
        this.planner.reset();
        this.currentBehavior.reset();
    }

    // ------------------------------------------------------------ flight I/O
    private FlightIntent clampIntent(FlightIntent intent) {
        Vec3 velocity = intent.desiredVelocity();
        double length = velocity.length();
        if (length < 1.0E-8) {
            return new FlightIntent(Vec3.ZERO, intent.lookDirection(), intent.directVelocity(), false);
        }
        double max = this.maxFlightSpeed.getValue().doubleValue();
        Vec3 clamped = length > max ? velocity.scale(max / length) : velocity;
        return new FlightIntent(clamped, clamped.normalize(), intent.directVelocity(), intent.useFirework());
    }

    private CombatInput toInput(net.minecraft.client.player.LocalPlayer player, FlightIntent intent) {
        Vec3 velocity = intent.desiredVelocity();
        if (velocity.lengthSqr() < 1.0E-8) {
            return null;
        }
        Rot2f rotations = DirectionSolver.solveSafe(player, velocity);
        DirectionInput direction = directionInput(Mth.wrapDegrees(rotations.getYaw() - player.getYRot()));
        Vec3 direct = this.controlMode.is(CONTROL_DIRECT) ? velocity : null;
        return new CombatInput(
                direction.forward(), direction.back(), direction.left(), direction.right(),
                velocity.y > 0.0, velocity.y < 0.0,
                rotations.getYaw(), rotations.getPitch(), direct
        );
    }

    private static DirectionInput directionInput(float yawDelta) {
        int sector = Math.floorMod(Math.round(yawDelta / 45.0f), 8);
        return switch (sector) {
            case 0 -> new DirectionInput(true, false, false, false);
            case 1 -> new DirectionInput(true, false, false, true);
            case 2 -> new DirectionInput(false, false, false, true);
            case 3 -> new DirectionInput(false, true, false, true);
            case 4 -> new DirectionInput(false, true, false, false);
            case 5 -> new DirectionInput(false, true, true, false);
            case 6 -> new DirectionInput(false, false, true, false);
            default -> new DirectionInput(true, false, true, false);
        };
    }

    private void processHits() {
        HitType hit;
        while ((hit = this.hitTracker.poll()) != null) {
            this.currentBehavior.onHit(hit);
            if (hit == HitType.SPEAR && this.logSpearHit.getValue()) {
                System.out.println("ElytraCombat spear kinetic hit registered");
            }
        }
    }

    // ------------------------------------------------------------- behaviours
    private abstract class Behavior {
        void reset() {
        }

        abstract FlightIntent tick(TargetSnapshot target);

        void onAttack() {
        }

        void onHit(HitType hitType) {
        }

        String stateName() {
            return "Idle";
        }
    }

    private final class FollowBehavior extends Behavior {
        @Override
        public FlightIntent tick(TargetSnapshot target) {
            if (target == null) {
                return FlightIntent.idle(playerLook());
            }
            Vec3 targetPoint = target.predictedPosition();
            if (target.onGround() || target.supported()) {
                targetPoint = targetPoint.add(0.0, followGroundHeight.getValue().doubleValue(), 0.0);
            }
            Vec3 desired = targetPoint.subtract(mc.player.position());
            if (desired.lengthSqr() < 1.0E-8) {
                return FlightIntent.idle(playerLook());
            }
            FlightIntent raw = new FlightIntent(
                    desired, desired.normalize(), controlMode.is(CONTROL_DIRECT), true);
            return planner.plan(mc.player, raw, target.predictedPosition());
        }
    }

    private final class MaceBehavior extends Behavior {
        private MaceState state = MaceState.NONE;
        private int pullUpStartTick;
        private int waitAttackTicks;

        @Override
        void reset() {
            this.state = MaceState.NONE;
            this.pullUpStartTick = 0;
            this.waitAttackTicks = 0;
        }

        @Override
        FlightIntent tick(TargetSnapshot target) {
            if (target == null) {
                reset();
                return FlightIntent.idle(playerLook());
            }
            int tick = mc.player.tickCount;
            Vec3 targetPos = maceUsePredictor.getValue() ? target.predictedPosition() : target.position();
            Vec3 desired;
            switch (this.state) {
                case NONE -> {
                    if (mc.player.fallDistance > 4.0
                            && mc.player.getY() > target.entity().getY() + 4.0) {
                        this.state = MaceState.FOLLOW;
                    } else {
                        enterPullUp(tick);
                    }
                    desired = pullUpDirection(targetPos, target);
                }
                case PULL_UP -> {
                    if (this.pullUpStartTick <= 0) {
                        this.pullUpStartTick = tick;
                    }
                    if (headBlocked()) {
                        this.state = MaceState.FOLLOW;
                        desired = followDirection(targetPos, target);
                        break;
                    }
                    boolean mayFollow = mc.player.getY() >= target.entity().getY()
                            + maceHeight.getValue().doubleValue()
                            || (mc.player.getY() > target.entity().getY()
                            && tick - this.pullUpStartTick > macePullUpTicks.getValue().intValue()
                            + maceHeight.getValue().intValue());
                    if (mayFollow) {
                        this.state = MaceState.FOLLOW;
                        desired = target.supported()
                                ? groundApproach(target) : followDirection(targetPos, target);
                    } else {
                        desired = pullUpDirection(targetPos, target);
                    }
                }
                case FOLLOW -> {
                    if (target.supported()) {
                        desired = groundApproach(target);
                    } else if (mc.player.fallDistance < 1.0E-6 && lastFallDistance > 1.0E-6) {
                        enterPullUp(tick);
                        desired = pullUpDirection(targetPos, target);
                    } else {
                        desired = followDirection(targetPos, target);
                    }
                    if (canAttack(target.entity())) {
                        attackMace(target.entity());
                        this.state = MaceState.WAIT_ATTACK;
                        this.waitAttackTicks = 0;
                    }
                }
                case WAIT_ATTACK -> {
                    this.waitAttackTicks++;
                    desired = target.supported()
                            ? groundApproach(target) : pullUpDirection(targetPos, target);
                    if (this.waitAttackTicks > 2) {
                        this.state = target.supported() ? MaceState.NONE : MaceState.FOLLOW;
                    }
                }
                default -> desired = Vec3.ZERO;
            }
            lastFallDistance = mc.player.fallDistance;
            if (desired.lengthSqr() < 1.0E-8) {
                return FlightIntent.idle(playerLook());
            }
            FlightIntent raw = new FlightIntent(
                    desired, desired.normalize(), controlMode.is(CONTROL_DIRECT), true);
            return planner.plan(mc.player, raw, target.predictedPosition());
        }

        @Override
        void onAttack() {
            this.state = MaceState.WAIT_ATTACK;
            this.waitAttackTicks = 0;
        }

        @Override
        void onHit(HitType hitType) {
            if (hitType == HitType.MACE) {
                this.state = MaceState.PULL_UP;
                this.pullUpStartTick = -1;
            }
        }

        @Override
        String stateName() {
            return this.state.name();
        }

        private void enterPullUp(int tick) {
            this.state = MaceState.PULL_UP;
            this.pullUpStartTick = tick;
        }

        private Vec3 pullUpDirection(Vec3 targetPos, TargetSnapshot target) {
            double height = target.supported()
                    ? maceGroundHeight.getValue().doubleValue()
                    : maceHeight.getValue().doubleValue();
            Vec3 movement = new Vec3(targetPos.x, targetPos.y + height, targetPos.z)
                    .subtract(mc.player.position());
            return ensureMinimumLength(movement, 5.0);
        }

        private Vec3 followDirection(Vec3 targetPos, TargetSnapshot target) {
            Vec3 movement = targetPos.subtract(mc.player.position());
            if (maceYBias.getValue().doubleValue() != 0.0 && !target.supported()) {
                movement = movement.add(0.0, maceYBias.getValue().doubleValue(), 0.0);
            }
            if (maceSmoothFlight.getValue() && movement.y < 0.0
                    && mc.player.getY() > target.entity().getY()
                    + maceFollowMinHeight.getValue().doubleValue()) {
                double horizontal = Math.max(0.001, movement.horizontalDistance());
                double downAngle = maceAngleOptimize.getValue()
                        ? maceDownAngle.getValue().doubleValue() : 30.5;
                movement = new Vec3(movement.x, -horizontal * Math.tan(Math.toRadians(downAngle)), movement.z);
            }
            return ensureMinimumLength(movement, 5.0);
        }

        private boolean canAttack(LivingEntity target) {
            if (!isWithinReach(target, 0.25)) {
                return false;
            }
            if (mc.player.getAttackStrengthScale(0.5f)
                    < maceAttackThreshold.getValue().doubleValue()) {
                return false;
            }
            return mc.player.fallDistance > 1.5;
        }

        private boolean headBlocked() {
            Vec3 position = mc.player.position();
            return !isSegmentClear(mc.player, position, position.add(0.0, 0.1, 0.0));
        }

        private Vec3 groundApproach(TargetSnapshot target) {
            Vec3 playerPos = mc.player.position();
            Vec3 targetEye = target.entity().getEyePosition();
            BlockHitResult hit = mc.level.clip(new ClipContext(
                    mc.player.getEyePosition(), targetEye,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.MISS) {
                return ensureMinimumLength(targetEye.subtract(playerPos), 5.0);
            }
            int radius = Math.min(4, Math.max(1, (int) Math.ceil(maceEngageRange.getValue().doubleValue())));
            BlockPos hitPos = hit.getBlockPos();
            List<BlockPos> candidates = new ArrayList<>();
            for (int x = hitPos.getX() - radius; x <= hitPos.getX() + radius; x++) {
                for (int y = hitPos.getY() - radius; y <= hitPos.getY() + radius; y++) {
                    for (int z = hitPos.getZ() - radius; z <= hitPos.getZ() + radius; z++) {
                        candidates.add(new BlockPos(x, y, z));
                    }
                }
            }
            candidates.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(targetEye)));
            for (BlockPos candidatePos : candidates) {
                Vec3 center = Vec3.atCenterOf(candidatePos);
                double engage = maceEngageRange.getValue().doubleValue();
                if (!isWithinReach(target.entity(), 0.5) && center.distanceToSqr(targetEye) > engage * engage) {
                    continue;
                }
                BlockHitResult blockHit = mc.level.clip(new ClipContext(
                        playerPos, center,
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
                if (blockHit.getType() != HitResult.Type.MISS) {
                    continue;
                }
                AABB box = mc.player.getDimensions(mc.player.getPose()).makeBoundingBox(center);
                if (!mc.level.noCollision(mc.player, box)) {
                    continue;
                }
                return ensureMinimumLength(center.subtract(playerPos), 5.0);
            }
            return ensureMinimumLength(targetEye.subtract(playerPos), 5.0);
        }
    }

    private final class SpearBehavior extends Behavior {
        private SpearState state = SpearState.NONE;
        private int pullOverTicks;

        @Override
        void reset() {
            this.state = SpearState.NONE;
            this.pullOverTicks = 0;
        }

        @Override
        FlightIntent tick(TargetSnapshot target) {
            if (target == null) {
                reset();
                stopSpearUse();
                return FlightIntent.idle(playerLook());
            }
            Vec3 targetPoint = spearUsePredictor.getValue()
                    ? target.predictedPosition().add(0.0,
                    target.entity().getEyeHeight(target.entity().getPose()), 0.0)
                    : target.entity().getBoundingBox().getCenter();
            double distance = mc.player.getEyePosition().distanceTo(targetPoint);
            Vec3 desired;
            switch (this.state) {
                case NONE -> {
                    if (ensureSpearUse()) {
                        this.state = SpearState.FOLLOW;
                    }
                    desired = followDirection(targetPoint);
                }
                case FOLLOW -> {
                    if (distance <= spearEngageRange.getValue().doubleValue()) {
                        this.state = SpearState.NEAR_FOLLOW;
                        desired = nearFollowDirection(target, targetPoint);
                    } else {
                        desired = followDirection(targetPoint);
                    }
                }
                case NEAR_FOLLOW -> {
                    if (distance > spearEngageRange.getValue().doubleValue()) {
                        this.state = SpearState.FOLLOW;
                        desired = followDirection(targetPoint);
                    } else {
                        desired = nearFollowDirection(target, targetPoint);
                    }
                }
                case PULL_OVER -> {
                    this.pullOverTicks++;
                    if (this.pullOverTicks > spearPullOverTicks.getValue().intValue()) {
                        this.state = SpearState.FOLLOW;
                        this.pullOverTicks = 0;
                        desired = followDirection(targetPoint);
                    } else {
                        Vec3 delta = targetPoint.subtract(mc.player.position());
                        desired = new Vec3(-delta.x, Math.abs(delta.y), -delta.z);
                    }
                }
                default -> desired = Vec3.ZERO;
            }
            if (desired.lengthSqr() < 1.0E-8) {
                return FlightIntent.idle(playerLook());
            }
            FlightIntent raw = new FlightIntent(
                    desired, desired.normalize(), controlMode.is(CONTROL_DIRECT), false);
            return planner.plan(mc.player, raw, target.predictedPosition());
        }

        @Override
        void onHit(HitType hitType) {
            if (hitType == HitType.SPEAR) {
                stopSpearUse();
                this.state = SpearState.PULL_OVER;
                this.pullOverTicks = 0;
            }
        }

        @Override
        String stateName() {
            return this.state.name();
        }

        private Vec3 followDirection(Vec3 targetPoint) {
            ensureSpearUse();
            return ensureMinimumLength(targetPoint.subtract(mc.player.getEyePosition()), 6.0);
        }

        private Vec3 nearFollowDirection(TargetSnapshot target, Vec3 targetPoint) {
            ensureSpearUse();
            if (spearAntiSpear.getValue() && target.usingSpear()) {
                Vec3 antiSpear = antiSpearDirection(target);
                if (antiSpear != null) {
                    return antiSpear;
                }
            }
            Vec3 look = targetPoint.subtract(mc.player.getEyePosition());
            if (look.lengthSqr() < 1.0E-8) {
                return Vec3.ZERO;
            }
            look = ensureMinimumLength(look, 6.0);
            boolean aggressive = target.action() != TargetAction.AFK
                    && target.action() != TargetAction.SLOW_SPEED;
            if (canUseSpearAttack() && aggressive
                    && mc.player.getEyePosition().distanceTo(targetPoint)
                    <= spearEngageRange.getValue().doubleValue() + 2.0) {
                return look.normalize().scale(spearLungeStrength.getValue().doubleValue());
            }
            return look;
        }

        private Vec3 antiSpearDirection(TargetSnapshot target) {
            LivingEntity entity = target.entity();
            if (!(entity instanceof Player player) || !isUsingSpear(player)) {
                return null;
            }
            double distance = player.distanceTo(mc.player);
            if (distance > spearEngageRange.getValue().doubleValue() * 2.0
                    + spearAntiSpearExtra.getValue().doubleValue()) {
                return null;
            }
            Vec3 predicted = target.predictedPosition();
            Vec3 eye = predicted.add(0.0, player.getEyeHeight(player.getPose()), 0.0);
            Vec3 facing = player.getLookAngle().normalize();
            double reach = target.velocity().dot(facing);
            Vec3 start = eye.add(facing.scale(spearMinRange.getValue().doubleValue()));
            Vec3 end = eye.add(facing.scale(spearEngageRange.getValue().doubleValue()
                    + Math.max(0.0, reach) + spearAntiSpearExtra.getValue().doubleValue()));
            if (mc.player.getBoundingBox().clip(start, end).isEmpty()) {
                return null;
            }
            Vec3 delta = target.position().subtract(mc.player.position());
            Vec3 horizontal = new Vec3(delta.x, 0.0, delta.z);
            if (horizontal.lengthSqr() < 1.0E-8) {
                horizontal = new Vec3(1.0, 0.0, 0.0);
            }
            Vec3 side = new Vec3(-horizontal.z, 0.0, horizontal.x).normalize();
            Vec3 playerPos = mc.player.position();
            for (Vec3 candidate : new Vec3[]{
                    side.scale(spearLungeStrength.getValue().doubleValue()),
                    side.scale(-spearLungeStrength.getValue().doubleValue())}) {
                if (isSegmentClear(mc.player, playerPos, playerPos.add(candidate))) {
                    return candidate;
                }
            }
            return null;
        }
    }

    private static Vec3 ensureMinimumLength(Vec3 vector, double minimum) {
        if (vector.lengthSqr() < 1.0E-8) {
            return Vec3.ZERO;
        }
        return vector.length() < minimum ? vector.normalize().scale(minimum) : vector;
    }

    // ------------------------------------------------------- weapon control
    private static boolean isSpearStack(ItemStack stack) {
        return !stack.isEmpty() && stack.getUseAnimation() == UseAnim.SPEAR;
    }

    private static boolean isUsingSpear(LivingEntity entity) {
        return entity != null && entity.isUsingItem() && isSpearStack(entity.getUseItem());
    }

    private int spearReadyTicks(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        int value;
        if (path.contains("wooden_spear")) {
            value = 14;
        } else if (path.contains("stone_spear") || path.contains("golden_spear")) {
            value = 13;
        } else if (path.contains("copper_spear")) {
            value = 12;
        } else if (path.contains("iron_spear")) {
            value = 11;
        } else if (path.contains("diamond_spear")) {
            value = 9;
        } else if (path.contains("netherite_spear")) {
            value = 7;
        } else {
            value = 10;
        }
        return Math.max(1, value);
    }

    private boolean canUseSpearAttack() {
        if (!isUsingSpear(mc.player)) {
            return false;
        }
        int ticksUsed = mc.player.getTicksUsingItem();
        return ticksUsed >= spearReadyTicks(mc.player.getUseItem());
    }

    private boolean ensureSpearUse() {
        if (mc.player == null) {
            return false;
        }
        if (isUsingSpear(mc.player)) {
            return true;
        }
        FindItemResult spear = InvUtils.find(EpsilonElytraCombat::isSpearStack);
        if (!spear.found()) {
            return false;
        }
        if (spear.slot() == 40) {
            // offhand needs no slot switch
        } else if (spear.slot() < 9) {
            if (spear.slot() != mc.player.getInventory().selected) {
                this.savedSpearSlot = mc.player.getInventory().selected;
                InvUtils.swap(spear.slot(), false);
            }
        } else {
            InvUtils.invSwap(spear.slot());
            this.spearInventorySwapped = true;
        }
        InteractionResult result = mc.gameMode.useItem(mc.player, spear.getHand());
        return result.consumesAction() || isUsingSpear(mc.player);
    }

    private void stopSpearUse() {
        if (mc.player != null && isUsingSpear(mc.player)) {
            mc.gameMode.releaseUsingItem(mc.player);
        }
        if (this.spearInventorySwapped) {
            InvUtils.invSwapBack();
            this.spearInventorySwapped = false;
        }
        if (this.savedSpearSlot >= 0) {
            InvUtils.swap(this.savedSpearSlot, false);
            this.savedSpearSlot = -1;
        }
    }

    private void attackMace(LivingEntity target) {
        if (!isWithinReach(target, 0.5)) {
            return;
        }
        if (mc.gameMode == null || mc.player == null) {
            return;
        }

        // Epsilon swaps to an axe when a blocking player would soak the mace hit.
        // Axes still disable a raised shield in 1.20.1; restore the previous
        // main-hand item afterwards so flight control keeps its expected weapon.
        boolean shieldSwap = maceAntiShield.getValue()
                && target instanceof Player targetPlayer
                && targetPlayer.isBlocking()
                && targetPlayer.isUsingItem();
        boolean hotbarSwap = false;
        boolean inventorySwap = false;
        if (shieldSwap && !InvUtils.testInMainHand(stack -> stack.getItem() instanceof AxeItem)) {
            FindItemResult hotbarAxe = InvUtils.find(stack -> stack.getItem() instanceof AxeItem, 0, 8);
            if (hotbarAxe.found()) {
                InvUtils.swap(hotbarAxe.slot(), true);
                hotbarSwap = true;
            } else {
                FindItemResult inventoryAxe = InvUtils.find(stack -> stack.getItem() instanceof AxeItem, 9, 35);
                if (inventoryAxe.found()) {
                    InvUtils.invSwap(inventoryAxe.slot());
                    inventorySwap = true;
                }
            }
        }

        try {
            mc.gameMode.attack(mc.player, target);
            if (maceSwingHand.getValue()) {
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
        } finally {
            if (hotbarSwap) {
                InvUtils.swapBack();
            } else if (inventorySwap) {
                InvUtils.invSwapBack();
            }
        }
    }

    private static boolean isWithinReach(LivingEntity target, double buffer) {
        if (mc.player == null || target == null) {
            return false;
        }
        return mc.player.distanceTo(target) <= 3.0 + buffer
                || mc.player.getEyePosition().distanceTo(target.getEyePosition()) <= 3.0 + buffer;
    }

    private static boolean isFromLocalPlayer(DamageSource source) {
        if (source == null || mc.player == null) {
            return false;
        }
        Entity attacker = source.getEntity();
        return attacker == mc.player;
    }

    // ------------------------------------------------------------ hit queue
    private final class HitTracker {
        private final ConcurrentLinkedQueue<HitType> pendingHits = new ConcurrentLinkedQueue<>();
        private volatile int localPlayerId = -1;
        private volatile int targetId = -1;
        private volatile int lastAttackTick = Integer.MIN_VALUE;

        void setContext(Entity localPlayer, LivingEntity target) {
            this.localPlayerId = localPlayer != null ? localPlayer.getId() : -1;
            this.targetId = target != null ? target.getId() : -1;
        }

        void markAttack(LivingEntity target, int tick) {
            if (target != null && target.getId() == this.targetId) {
                this.lastAttackTick = tick;
            }
        }

        void offer(HitType type) {
            this.pendingHits.offer(type);
        }

        HitType poll() {
            return this.pendingHits.poll();
        }

        boolean attackedTargetRecently(int currentTick, int ticks) {
            // Integer.MIN_VALUE is the "never attacked" sentinel; subtracting it
            // overflows and makes every tick look like a recent attack.
            return this.lastAttackTick != Integer.MIN_VALUE
                    && currentTick >= this.lastAttackTick
                    && currentTick - this.lastAttackTick <= ticks;
        }

        void clear() {
            this.pendingHits.clear();
            this.localPlayerId = -1;
            this.targetId = -1;
            this.lastAttackTick = Integer.MIN_VALUE;
        }
    }

    // -------------------------------------------------------- motion tracking
    private final class MotionTracker {
        private static final int MAX_HISTORY = 30;
        private static final int AFK_TICKS = 20;
        private static final double SLOW_DISTANCE = 0.75;

        private final ArrayDeque<Sample> samples = new ArrayDeque<>();
        private LivingEntity trackedTarget;
        private int trackedTargetId = -1;
        private boolean teleportPending;

        void reset() {
            this.trackedTarget = null;
            this.trackedTargetId = -1;
            this.teleportPending = false;
            this.samples.clear();
        }

        void noteTeleport(int entityId) {
            if (entityId == this.trackedTargetId) {
                this.teleportPending = true;
            }
        }

        TargetSnapshot update(LivingEntity target, int tick, String mode, int ticksLater, int historyTicks) {
            if (target != this.trackedTarget || this.teleportPending) {
                this.trackedTarget = target;
                this.trackedTargetId = target.getId();
                this.teleportPending = false;
                this.samples.clear();
            }
            Vec3 position = target.position();
            Sample newest = this.samples.peekLast();
            if (newest == null || newest.tick() != tick) {
                this.samples.addLast(new Sample(position, tick));
            } else {
                this.samples.removeLast();
                this.samples.addLast(new Sample(position, tick));
            }
            while (this.samples.size() > MAX_HISTORY) {
                this.samples.removeFirst();
            }
            return new TargetSnapshot(
                    target,
                    position,
                    knownDeltaMovement(),
                    predict(ticksLater, mode, historyTicks),
                    classify(tick),
                    target.onGround(),
                    target.onGround()
                            || !target.level().noCollision(
                            target, target.getBoundingBox().move(0.0, -0.04, 0.0)),
                    isUsingSpear(target)
            );
        }

        private Vec3 knownDeltaMovement() {
            if (this.samples.size() < 2) {
                return Vec3.ZERO;
            }
            Sample newest = this.samples.peekLast();
            Sample second = null;
            Sample previous = null;
            for (Sample sample : this.samples) {
                if (sample == newest) {
                    second = previous;
                    break;
                }
                previous = sample;
            }
            if (second == null || newest.tick() <= second.tick()) {
                return Vec3.ZERO;
            }
            return newest.position().subtract(second.position())
                    .scale(1.0 / (newest.tick() - second.tick()));
        }

        private Vec3 predict(int ticksLater, String mode, int historyTicks) {
            if (this.samples.isEmpty()) {
                return Vec3.ZERO;
            }
            List<Sample> window = recentSamples(historyTicks);
            if (window.size() < 2 || ticksLater <= 0) {
                return window.get(window.size() - 1).position();
            }
            if (PREDICT_QUADRATIC.equals(mode)) {
                return quadraticPrediction(window, ticksLater);
            }
            if (PREDICT_LINEAR.equals(mode)) {
                return linearPrediction(window, ticksLater);
            }
            return nvPrediction(window, ticksLater);
        }

        private TargetAction classify(int currentTick) {
            if (this.samples.size() < 2) {
                return TargetAction.CIRCLING;
            }
            List<Sample> window = recentSamples(3);
            Sample oldest = window.get(0);
            if (currentTick - oldest.tick() > AFK_TICKS) {
                return TargetAction.AFK;
            }
            if (window.size() < 3) {
                return TargetAction.TOWARDS;
            }
            Vec3 pos0 = window.get(0).position();
            Vec3 pos1 = window.get(1).position();
            Vec3 pos2 = window.get(2).position();
            double dist01 = pos0.distanceTo(pos1);
            double dist12 = pos1.distanceTo(pos2);
            if (dist01 < 1.0E-6 && dist12 < 1.0E-6) {
                return TargetAction.AFK;
            }
            if (dist01 < SLOW_DISTANCE && dist12 < SLOW_DISTANCE) {
                return TargetAction.SLOW_SPEED;
            }
            Vec3 ab = pos1.subtract(pos0);
            Vec3 bc = pos2.subtract(pos1);
            double denominator = ab.length() * bc.length();
            if (denominator < 1.0E-6) {
                return TargetAction.SLOW_SPEED;
            }
            double dot = ab.dot(bc) / denominator;
            double angle = Math.toDegrees(Math.acos(Mth.clamp((float) dot, -1.0f, 1.0f)));
            if (angle >= 60.0) {
                return TargetAction.CIRCLING;
            }
            if (mc.player == null) {
                return TargetAction.TOWARDS;
            }
            Vec3 toPlayer = mc.player.position().subtract(pos2);
            return bc.normalize().dot(toPlayer.normalize()) > 0.0
                    ? TargetAction.TOWARDS : TargetAction.ESCAPING;
        }

        private List<Sample> recentSamples(int count) {
            int size = Math.min(Math.max(1, count), this.samples.size());
            ArrayList<Sample> result = new ArrayList<>(size);
            int skip = this.samples.size() - size;
            int index = 0;
            for (Sample sample : this.samples) {
                if (index++ >= skip) {
                    result.add(sample);
                }
            }
            return result;
        }

        private static Vec3 linearPrediction(List<Sample> samples, int ticksLater) {
            Sample newest = samples.get(samples.size() - 1);
            double meanTick = 0.0;
            Vec3 meanPos = Vec3.ZERO;
            for (Sample sample : samples) {
                meanTick += sample.tick();
                meanPos = meanPos.add(sample.position());
            }
            meanTick /= samples.size();
            meanPos = meanPos.scale(1.0 / samples.size());

            double variance = 0.0;
            Vec3 covariance = Vec3.ZERO;
            for (Sample sample : samples) {
                double dt = sample.tick() - meanTick;
                variance += dt * dt;
                covariance = covariance.add(sample.position().subtract(meanPos).scale(dt));
            }
            if (variance < 1.0E-6) {
                return newest.position();
            }
            Vec3 slope = covariance.scale(1.0 / variance);
            double futureTick = newest.tick() + ticksLater;
            return meanPos.add(slope.scale(futureTick - meanTick));
        }

        private static Vec3 quadraticPrediction(List<Sample> samples, int ticksLater) {
            if (samples.size() < 3) {
                return linearPrediction(samples, ticksLater);
            }
            Sample newest = samples.get(samples.size() - 1);
            double[] t = new double[samples.size()];
            double[] sx = new double[samples.size()];
            double[] sy = new double[samples.size()];
            double[] sz = new double[samples.size()];
            for (int i = 0; i < samples.size(); i++) {
                Sample sample = samples.get(i);
                t[i] = sample.tick() - newest.tick();
                sx[i] = sample.position().x;
                sy[i] = sample.position().y;
                sz[i] = sample.position().z;
            }
            double[] x = polynomial2(t, sx);
            double[] y = polynomial2(t, sy);
            double[] z = polynomial2(t, sz);
            double future = ticksLater;
            return new Vec3(
                    x[0] * future * future + x[1] * future + x[2],
                    y[0] * future * future + y[1] * future + y[2],
                    z[0] * future * future + z[1] * future + z[2]
            );
        }

        private static Vec3 nvPrediction(List<Sample> samples, int ticksLater) {
            Vec3 weighted = Vec3.ZERO;
            Vec3 previous = null;
            for (Sample sample : samples) {
                if (previous != null) {
                    weighted = weighted.add(sample.position().subtract(previous)).scale(0.5);
                }
                previous = sample.position();
            }
            return samples.get(samples.size() - 1).position().add(weighted.scale(ticksLater));
        }

        private static double[] polynomial2(double[] t, double[] values) {
            double st0 = t.length;
            double st1 = 0.0, st2 = 0.0, st3 = 0.0, st4 = 0.0;
            double sv0 = 0.0, sv1 = 0.0, sv2 = 0.0;
            for (int i = 0; i < t.length; i++) {
                double ti = t[i];
                double ti2 = ti * ti;
                st1 += ti;
                st2 += ti2;
                st3 += ti2 * ti;
                st4 += ti2 * ti2;
                sv0 += values[i];
                sv1 += ti * values[i];
                sv2 += ti2 * values[i];
            }
            double[][] matrix = {
                    {st4, st3, st2, sv2},
                    {st3, st2, st1, sv1},
                    {st2, st1, st0, sv0}
            };
            for (int column = 0; column < 3; column++) {
                int pivot = column;
                for (int row = column + 1; row < 3; row++) {
                    if (Math.abs(matrix[row][column]) > Math.abs(matrix[pivot][column])) {
                        pivot = row;
                    }
                }
                double[] swap = matrix[column];
                matrix[column] = matrix[pivot];
                matrix[pivot] = swap;
                double divisor = matrix[column][column];
                if (Math.abs(divisor) < 1.0E-9) {
                    return new double[]{0.0, 0.0, values[values.length - 1]};
                }
                for (int i = column; i < 4; i++) {
                    matrix[column][i] /= divisor;
                }
                for (int row = 0; row < 3; row++) {
                    if (row == column) {
                        continue;
                    }
                    double factor = matrix[row][column];
                    for (int i = column; i < 4; i++) {
                        matrix[row][i] -= factor * matrix[column][i];
                    }
                }
            }
            return new double[]{matrix[0][3], matrix[1][3], matrix[2][3]};
        }
    }

    // ------------------------------------------------------- flight planning
    private final class Planner {
        private static final double LOCAL_PROBE_DISTANCE = 6.0;
        private Vec3 lastAvoidanceDirection;

        FlightIntent plan(net.minecraft.client.player.LocalPlayer player,
                          FlightIntent rawIntent, Vec3 targetPoint) {
            if (rawIntent.desiredVelocity().lengthSqr() < 1.0E-8) {
                return rawIntent;
            }
            Vec3 desired = rawIntent.desiredVelocity();
            double probe = Mth.clamp((float) (desired.length() * 4.0), 4.0f, 6.0f);
            Vec3 directEnd = player.position().add(desired.normalize().scale(probe));
            if (isSegmentClear(player, player.position(), directEnd)) {
                this.lastAvoidanceDirection = null;
                return new FlightIntent(desired, desired.normalize(),
                        rawIntent.directVelocity(), rawIntent.useFirework());
            }
            if (!pathfinding.getValue()) {
                return planAvoidance(player, desired, targetPoint, probe, rawIntent);
            }
            PathPlan path = navigator.getPath(player, targetPoint);
            Vec3 waypoint = selectPathWaypoint(player, path);
            if (waypoint != null) {
                this.lastAvoidanceDirection = null;
                Vec3 waypointVelocity = waypoint.subtract(player.position());
                if (waypointVelocity.lengthSqr() >= 1.0E-8) {
                    waypointVelocity = waypointVelocity.normalize().scale(desired.length());
                    return new FlightIntent(waypointVelocity, waypointVelocity.normalize(),
                            rawIntent.directVelocity(), false);
                }
            }
            return planAvoidance(player, desired, targetPoint, probe, rawIntent);
        }

        private FlightIntent planAvoidance(net.minecraft.client.player.LocalPlayer player,
                                           Vec3 desired, Vec3 targetPoint, double probe,
                                           FlightIntent rawIntent) {
            Vec3 avoidance = findAvoidance(player, desired, targetPoint, probe,
                    this.lastAvoidanceDirection);
            if (avoidance == null) {
                return FlightIntent.idle(player.getLookAngle());
            }
            this.lastAvoidanceDirection = avoidance.normalize();
            return new FlightIntent(avoidance, this.lastAvoidanceDirection,
                    rawIntent.directVelocity(), false);
        }

        private Vec3 selectPathWaypoint(net.minecraft.client.player.LocalPlayer player, PathPlan path) {
            if (path == null || path.points().size() < 2) {
                return null;
            }
            List<Vec3> points = path.points();
            Vec3 playerPos = player.position();
            int index = points.indexOf(path.nextPoint());
            if (index < 1) {
                index = 1;
            }
            for (int i = index; i >= 1; i--) {
                Vec3 candidate = points.get(i);
                if (playerPos.distanceToSqr(candidate) < 1.0E-4) {
                    continue;
                }
                if (isSegmentClear(player, playerPos, candidate)) {
                    return candidate;
                }
            }
            return null;
        }

        void reset() {
            this.lastAvoidanceDirection = null;
        }
    }

    /** Bounded main-thread 26-direction A* over lazily evaluated voxel occupancy. */
    private final class Navigator {
        private static final int[][] NEIGHBORS = createNeighbors();
        private PathPlan cached;

        PathPlan getPath(net.minecraft.client.player.LocalPlayer player, Vec3 targetPoint) {
            if (pathGoal != null && cached != null && pathAge < 10
                    && pathGoal.distanceToSqr(targetPoint) < 9.0) {
                return cached;
            }
            pathAge = 0;
            pathGoal = targetPoint;
            int radius = Math.min(searchRadius.getValue().intValue(),
                    dataSize.getValue().intValue() / 2);
            BlockPos start = BlockPos.containing(player.position());
            BlockPos goal = BlockPos.containing(targetPoint);
            if (Math.abs(goal.getX() - start.getX()) > radius
                    || Math.abs(goal.getY() - start.getY()) > radius
                    || Math.abs(goal.getZ() - start.getZ()) > radius) {
                goal = new BlockPos(
                        start.getX() + Mth.clamp(goal.getX() - start.getX(), -radius, radius),
                        start.getY() + Mth.clamp(goal.getY() - start.getY(), -radius, radius),
                        start.getZ() + Mth.clamp(goal.getZ() - start.getZ(), -radius, radius));
            }
            List<Vec3> points = search(player, start, goal, radius,
                    maxNodes.getValue().intValue(), stopDistance.getValue().doubleValue());
            cached = points.isEmpty() ? null : new PathPlan(points.get(points.size() - 1), points);
            return cached;
        }

        void tick() {
            pathAge++;
        }

        void reset() {
            cached = null;
            pathGoal = null;
            pathAge = 0;
        }

        private List<Vec3> search(net.minecraft.client.player.LocalPlayer player, BlockPos start,
                                  BlockPos goal, int radius, int maxNodesLimit, double stopDistanceValue) {
            PriorityQueue<SearchNode> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
            Map<BlockPos, Double> gScores = new HashMap<>();
            Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
            Set<BlockPos> closed = new HashSet<>();
            gScores.put(start, 0.0);
            open.add(new SearchNode(start, 0.0, heuristic(start, goal)));
            BlockPos best = start;
            double bestHeuristic = heuristic(start, goal);
            int visited = 0;
            while (!open.isEmpty() && visited < maxNodesLimit) {
                SearchNode current = open.poll();
                if (!closed.add(current.pos)) {
                    continue;
                }
                visited++;
                if (current.pos.equals(goal)
                        || Vec3.atCenterOf(current.pos).distanceTo(Vec3.atCenterOf(goal)) <= stopDistanceValue) {
                    return reconstruct(cameFrom, current.pos);
                }
                if (current.h < bestHeuristic) {
                    bestHeuristic = current.h;
                    best = current.pos;
                }
                for (int[] offset : NEIGHBORS) {
                    BlockPos next = current.pos.offset(offset[0], offset[1], offset[2]);
                    if (closed.contains(next) || !insideWindow(next, start, radius)
                            || !canOccupy(player, next) || !canStep(player, current.pos, next, offset)) {
                        continue;
                    }
                    double tentative = current.g + Math.sqrt(
                            offset[0] * offset[0] + offset[1] * offset[1] + offset[2] * offset[2]);
                    Double previous = gScores.get(next);
                    if (previous != null && tentative >= previous) {
                        continue;
                    }
                    cameFrom.put(next, current.pos);
                    gScores.put(next, tentative);
                    open.add(new SearchNode(next, tentative, heuristic(next, goal)));
                }
            }
            return best.equals(start) ? List.of() : reconstruct(cameFrom, best);
        }

        private boolean insideWindow(BlockPos pos, BlockPos center, int radius) {
            return Math.abs(pos.getX() - center.getX()) <= radius
                    && Math.abs(pos.getY() - center.getY()) <= radius
                    && Math.abs(pos.getZ() - center.getZ()) <= radius;
        }

        private boolean canOccupy(net.minecraft.client.player.LocalPlayer player, BlockPos pos) {
            AABB box = player.getDimensions(player.getPose())
                    .makeBoundingBox(Vec3.atCenterOf(pos));
            return mc.level.noCollision(player, box);
        }

        private boolean canStep(net.minecraft.client.player.LocalPlayer player,
                                BlockPos from, BlockPos to, int[] offset) {
            if (offset[0] != 0 && !canOccupy(player, from.offset(offset[0], 0, 0))) {
                return false;
            }
            if (offset[1] != 0 && !canOccupy(player, from.offset(0, offset[1], 0))) {
                return false;
            }
            return offset[2] == 0 || canOccupy(player, from.offset(0, 0, offset[2]));
        }

        private double heuristic(BlockPos pos, BlockPos goal) {
            int dx = Math.abs(pos.getX() - goal.getX());
            int dy = Math.abs(pos.getY() - goal.getY());
            int dz = Math.abs(pos.getZ() - goal.getZ());
            return Math.max(dx, Math.max(dy, dz))
                    + (Math.sqrt(2.0) - 1.0) * (Math.min(dx, Math.min(dy, dz)) + Math.min(dx, dz));
        }

        private List<Vec3> reconstruct(Map<BlockPos, BlockPos> cameFrom, BlockPos end) {
            ArrayList<BlockPos> reversed = new ArrayList<>();
            BlockPos current = end;
            while (current != null) {
                reversed.add(current);
                current = cameFrom.get(current);
            }
            ArrayList<Vec3> points = new ArrayList<>(reversed.size());
            for (int i = reversed.size() - 1; i >= 0; i--) {
                points.add(Vec3.atCenterOf(reversed.get(i)));
            }
            return points;
        }

        private static int[][] createNeighbors() {
            ArrayList<int[]> list = new ArrayList<>(26);
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        if (x != 0 || y != 0 || z != 0) {
                            list.add(new int[]{x, y, z});
                        }
                    }
                }
            }
            return list.toArray(new int[0][]);
        }

        private record SearchNode(BlockPos pos, double g, double h, double f) {
            SearchNode(BlockPos pos, double g, double h) {
                this(pos, g, h, g + h);
            }
        }
    }

    // --------------------------------------------------- direction + avoidance
    private static final class DirectionSolver {
        private static final double CEILING_PROBE_DISTANCE = 0.75;
        private static final double CEILING_PROBE_EPSILON = 1.0E-4;
        private static final float CEILING_ESCAPE_PITCH = 5.0f;
        private static final int TRAJECTORY_HORIZON_TICKS = 4;
        private static final float[] YAW_OFFSETS = {
                0.0f, 20.0f, -20.0f, 40.0f, -40.0f, 65.0f, -65.0f, 90.0f, -90.0f};
        private static final float[] PITCH_OFFSETS = {
                0.0f, 15.0f, -15.0f, 30.0f, -30.0f, 50.0f, -50.0f, 75.0f, -75.0f};

        static Rot2f solveSafe(net.minecraft.client.player.LocalPlayer player, Vec3 desiredVelocity) {
            if (desiredVelocity.lengthSqr() < 1.0E-8) {
                return new Rot2f(player.getYRot(), player.getXRot());
            }
            boolean ceilingEscape = shouldAvoidCeilingLift(player);
            Rot2f base = solve(player.getDeltaMovement(), effectiveGravity(player), desiredVelocity);
            if (ceilingEscape && base.getPitch() < CEILING_ESCAPE_PITCH) {
                base.setPitch(CEILING_ESCAPE_PITCH);
            }
            int baseSafe = trajectorySafeTicks(player, base.getYaw(), base.getPitch());
            if (baseSafe >= TRAJECTORY_HORIZON_TICKS) {
                return base;
            }
            float fallbackYaw = base.getYaw();
            float fallbackPitch = base.getPitch();
            int fallbackSafe = baseSafe;
            for (float yawOffset : YAW_OFFSETS) {
                for (float pitchOffset : PITCH_OFFSETS) {
                    if (yawOffset == 0.0f && pitchOffset == 0.0f) {
                        continue;
                    }
                    float yaw = Mth.wrapDegrees(base.getYaw() + yawOffset);
                    float pitch = Mth.clamp(base.getPitch() + pitchOffset, -89.0f, 89.0f);
                    if (ceilingEscape && pitch < CEILING_ESCAPE_PITCH) {
                        pitch = CEILING_ESCAPE_PITCH;
                    }
                    int safe = trajectorySafeTicks(player, yaw, pitch);
                    if (safe >= TRAJECTORY_HORIZON_TICKS) {
                        return new Rot2f(yaw, pitch);
                    }
                    if (safe > fallbackSafe) {
                        fallbackSafe = safe;
                        fallbackYaw = yaw;
                        fallbackPitch = pitch;
                    }
                }
            }
            return new Rot2f(fallbackYaw, fallbackPitch);
        }

        private static Rot2f solve(Vec3 movement, double gravity, Vec3 desiredVelocity) {
            Vec3 desiredDirection = desiredVelocity.normalize();
            float yaw = (float) Math.toDegrees(
                    Math.atan2(desiredDirection.z, desiredDirection.x)) - 90.0f;
            yaw = Mth.wrapDegrees(yaw);
            float bestPitch = Mth.clamp(pitchOf(desiredDirection), -89.0f, 89.0f);
            double bestDot = Double.NEGATIVE_INFINITY;
            for (float pitch = -80.0f; pitch <= 80.0f; pitch += 5.0f) {
                double dot = alignment(movement, gravity, desiredDirection, yaw, pitch);
                if (dot > bestDot) {
                    bestDot = dot;
                    bestPitch = pitch;
                }
            }
            float low = Math.max(-89.0f, bestPitch - 5.0f);
            float high = Math.min(89.0f, bestPitch + 5.0f);
            for (int i = 0; i < 20; i++) {
                float mid = (low + high) * 0.5f;
                if (alignment(movement, gravity, desiredDirection, yaw, mid - 0.001f)
                        > alignment(movement, gravity, desiredDirection, yaw, mid + 0.001f)) {
                    high = mid;
                } else {
                    low = mid;
                }
            }
            return new Rot2f(yaw, Mth.clamp((low + high) * 0.5f, -89.0f, 89.0f));
        }

        private static double alignment(Vec3 movement, double gravity, Vec3 desiredDirection,
                                        float yaw, float pitch) {
            Vec3 predicted = nextFallFlyingMovement(movement, yaw, pitch, gravity);
            return predicted.lengthSqr() < 1.0E-8
                    ? Double.NEGATIVE_INFINITY
                    : predicted.normalize().dot(desiredDirection);
        }

        private static int trajectorySafeTicks(net.minecraft.client.player.LocalPlayer player,
                                               float yaw, float pitch) {
            Vec3 position = player.position();
            Vec3 velocity = player.getDeltaMovement();
            double gravity = effectiveGravity(player);
            for (int tick = 0; tick < TRAJECTORY_HORIZON_TICKS; tick++) {
                Vec3 nextVelocity = nextFallFlyingMovement(velocity, yaw, pitch, gravity);
                Vec3 nextPosition = position.add(nextVelocity);
                if (!isSegmentClear(player, position, nextPosition)) {
                    return tick;
                }
                position = nextPosition;
                velocity = nextVelocity;
            }
            return TRAJECTORY_HORIZON_TICKS;
        }

        private static boolean shouldAvoidCeilingLift(net.minecraft.client.player.LocalPlayer player) {
            if (!player.isFallFlying()) {
                return false;
            }
            AABB box = player.getBoundingBox();
            double probeDistance = CEILING_PROBE_DISTANCE + Math.max(0.0, player.getDeltaMovement().y);
            AABB probe = new AABB(
                    box.minX + CEILING_PROBE_EPSILON,
                    box.maxY - CEILING_PROBE_EPSILON,
                    box.minZ + CEILING_PROBE_EPSILON,
                    box.maxX - CEILING_PROBE_EPSILON,
                    box.maxY + probeDistance,
                    box.maxZ - CEILING_PROBE_EPSILON);
            return !noBlockCollision(player, probe);
        }

        private static double effectiveGravity(net.minecraft.client.player.LocalPlayer player) {
            if (player.getDeltaMovement().y <= 0.0
                    && player.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING)) {
                return Math.min(net.minecraft.client.player.LocalPlayer.DEFAULT_BASE_GRAVITY, 0.01);
            }
            return net.minecraft.client.player.LocalPlayer.DEFAULT_BASE_GRAVITY;
        }

        private static float pitchOf(Vec3 direction) {
            double horizontal = Math.max(0.001, direction.horizontalDistance());
            return (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
        }

        /** 1.20.1 LivingEntity.updateFallFlyingMovement equation. */
        private static Vec3 nextFallFlyingMovement(Vec3 movement, float yaw, float pitch, double gravity) {
            Vec3 lookAngle = viewVector(pitch, yaw);
            double leanAngle = pitch * (Math.PI / 180.0);
            double lookHorizontalLength = Math.sqrt(lookAngle.x * lookAngle.x + lookAngle.z * lookAngle.z);
            double movementHorizontalLength = movement.horizontalDistance();
            double liftForce = Math.cos(leanAngle) * Math.cos(leanAngle);

            movement = movement.add(0.0, gravity * (-1.0 + liftForce * 0.75), 0.0);
            if (movement.y < 0.0 && lookHorizontalLength > 0.0) {
                double convert = movement.y * -0.1 * liftForce;
                movement = movement.add(
                        lookAngle.x * convert / lookHorizontalLength,
                        convert,
                        lookAngle.z * convert / lookHorizontalLength);
            }
            if (leanAngle < 0.0 && lookHorizontalLength > 0.0) {
                double convert = movementHorizontalLength * -Math.sin(leanAngle) * 0.04;
                movement = movement.add(
                        -lookAngle.x * convert / lookHorizontalLength,
                        convert * 3.2,
                        -lookAngle.z * convert / lookHorizontalLength);
            }
            if (lookHorizontalLength > 0.0) {
                movement = movement.add(
                        (lookAngle.x / lookHorizontalLength * movementHorizontalLength - movement.x) * 0.1,
                        0.0,
                        (lookAngle.z / lookHorizontalLength * movementHorizontalLength - movement.z) * 0.1);
            }
            return movement.multiply(0.99, 0.98, 0.99);
        }

        private static Vec3 viewVector(float pitch, float yaw) {
            float realPitch = pitch * (float) (Math.PI / 180.0);
            float realYaw = -yaw * (float) (Math.PI / 180.0);
            float yawCos = Mth.cos(realYaw);
            float yawSin = Mth.sin(realYaw);
            float pitchCos = Mth.cos(realPitch);
            float pitchSin = Mth.sin(realPitch);
            return new Vec3(yawSin * pitchCos, -pitchSin, yawCos * pitchCos);
        }
    }

    private static final float[] AVOID_YAW_OFFSETS = {-90.0f, -60.0f, -30.0f, 0.0f, 30.0f, 60.0f, 90.0f};
    private static final float[] AVOID_PITCH_OFFSETS = {-40.0f, -25.0f, -10.0f, 0.0f, 10.0f, 25.0f, 40.0f};

    private static Vec3 findAvoidance(net.minecraft.client.player.LocalPlayer player,
                                      Vec3 desiredVelocity, Vec3 targetPoint, double probeDistance,
                                      Vec3 preferredDirection) {
        if (desiredVelocity.lengthSqr() < 1.0E-8) {
            return null;
        }
        Vec3 targetDirection = targetPoint.subtract(player.position());
        if (targetDirection.lengthSqr() < 1.0E-8) {
            targetDirection = desiredVelocity;
        }
        targetDirection = targetDirection.normalize();
        Vec3 baseDirection = desiredVelocity.normalize();
        float baseYaw = Mth.wrapDegrees((float) Math.toDegrees(
                Math.atan2(baseDirection.z, baseDirection.x)) - 90.0f);
        float basePitch = (float) -Math.toDegrees(Math.atan2(
                baseDirection.y, Math.max(0.001, baseDirection.horizontalDistance())));
        Vec3 preferred = preferredDirection == null || preferredDirection.lengthSqr() < 1.0E-8
                ? null : preferredDirection.normalize();

        Vec3 best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (float yawOffset : AVOID_YAW_OFFSETS) {
            for (float pitchOffset : AVOID_PITCH_OFFSETS) {
                float yaw = Mth.wrapDegrees(baseYaw + yawOffset);
                float pitch = Mth.clamp(basePitch + pitchOffset, -89.0f, 89.0f);
                Vec3 direction = avoidanceDirection(yaw, pitch);
                Vec3 candidate = player.position().add(direction.scale(probeDistance));
                if (!isSegmentClear(player, player.position(), candidate)) {
                    continue;
                }
                double continuity = preferred == null ? 0.0 : direction.dot(preferred);
                double score = direction.dot(targetDirection) + continuity * 0.75
                        - Math.abs(yawOffset) * 0.002 - Math.abs(pitchOffset) * 0.001;
                if (score > bestScore) {
                    bestScore = score;
                    best = direction.scale(desiredVelocity.length());
                }
            }
        }
        return best;
    }

    private static Vec3 avoidanceDirection(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double horizontal = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * horizontal, -Math.sin(pitchRad),
                Math.cos(yawRad) * horizontal);
    }

    /** Swept player-box segment test through block collisions. */
    private static boolean isSegmentClear(net.minecraft.client.player.LocalPlayer player,
                                          Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        if (delta.lengthSqr() < 1.0E-8) {
            return true;
        }
        AABB playerBox = player.getBoundingBox().deflate(1.0E-4);
        AABB swept = playerBox.expandTowards(delta);
        if (!noBorderCollision(player, playerBox.move(delta))) {
            return false;
        }
        for (var shape : mc.level.getBlockCollisions(player, swept)) {
            if (shape.toAabbs().stream().anyMatch(swept::intersects)) {
                return false;
            }
        }
        return true;
    }

    private static boolean noBlockCollision(net.minecraft.client.player.LocalPlayer player, AABB box) {
        return mc.level.noCollision(player, box);
    }

    private static boolean noBorderCollision(net.minecraft.client.player.LocalPlayer player, AABB box) {
        return mc.level.getWorldBorder().isWithinBounds(box);
    }

    // --------------------------------------------------------------- overlay
    private static void drawLine(PoseStack poseStack, Vec3 from, Vec3 to, Color color, float width) {
        Matrix4f matrix = poseStack.last().pose();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        ShaderInstance previousShader = RenderSystem.getShader();
        float previousLineWidth = RenderSystem.getShaderLineWidth();
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.lineWidth(Math.max(width, 0.1f));
            builder.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            builder.vertex(matrix, (float) from.x, (float) from.y, (float) from.z)
                    .color(color.getRGB()).endVertex();
            builder.vertex(matrix, (float) to.x, (float) to.y, (float) to.z)
                    .color(color.getRGB()).endVertex();
            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                try {
                    BufferBuilder.RenderedBuffer partial = builder.end();
                    partial.release();
                } catch (RuntimeException ignored) {
                    // Never mask the original failure with a cleanup failure.
                }
            }
            RenderSystem.lineWidth(previousLineWidth);
            RenderSystem.setShader(() -> previousShader);
        }
    }

    /** Small helper for the closest point on an entity box (avoids a new adapter class). */
    private static final class RotationUtilClosest {
        static Vec3 closest(Vec3 eye, AABB box) {
            return new Vec3(
                    Mth.clamp((float) eye.x, (float) box.minX, (float) box.maxX),
                    Mth.clamp((float) eye.y, (float) box.minY, (float) box.maxY),
                    Mth.clamp((float) eye.z, (float) box.minZ, (float) box.maxZ));
        }
    }
}
