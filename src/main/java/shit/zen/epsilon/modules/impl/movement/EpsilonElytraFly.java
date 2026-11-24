package shit.zen.epsilon.modules.impl.movement;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.combat.EpsilonElytraCombat;
import shit.zen.epsilon.util.ClickSlotUtils;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.FallFlyingEvent;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * 1.20.1 port of Epsilon's Elytra Fly module. The 26.2 original delegates to a
 * separate elytrafly package; both flight modes are kept here as inner classes
 * so the port stays a single new file.
 *
 * <p>OpenZen has no TravelEvent, KeyboardInputEvent or FireworkRotationEvent:
 * their behaviour is expressed through GameTickEvent / StrafeEvent / MotionEvent
 * and RotationManager. OpenZen's FallFlyingEvent carries pitch only, so the
 * yaw is applied through the rotation handler instead.</p>
 */
public class EpsilonElytraFly extends Module {

    private static final String MODE_CONTROL = "Control";
    private static final String MODE_PITCH40 = "Pitch40";

    public static EpsilonElytraFly INSTANCE;

    private final Map<String, FlightMode> modes = new HashMap<>();
    private String activeMode;
    private Float pitch40YawOverride;
    private boolean selfUsingFirework;
    private boolean rotationOwned;
    private float appliedYaw = Float.NaN;
    private float appliedPitch = Float.NaN;

    private final ModeSetting mode = new ModeSetting("Mode", MODE_CONTROL, MODE_PITCH40) {
        @Override
        public void onChanged(String oldValue, String newValue) {
            onModeChanged(newValue);
        }
    }.withDefault(MODE_CONTROL);
    private final ModeSetting swapMode = new ModeSetting("Swap Mode", "Silent", "InvSwitch").withDefault("InvSwitch");

    private final BooleanSetting armored = new BooleanSetting("Armored", false);
    private final BooleanSetting unbreaking = new BooleanSetting("Unbreaking", true);
    private final NumberSetting unbreakingDelay = new NumberSetting(
            "Unbreaking Delay", 800, 100, 2000, 50, () -> unbreaking.getValue());
    private final BooleanSetting noSprint = new BooleanSetting(
            "No Sprint", true, () -> mode.is(MODE_CONTROL) && armored.getValue());
    private final BooleanSetting useFireworks = new BooleanSetting(
            "Use Fireworks", true, () -> mode.is(MODE_CONTROL));
    private final NumberSetting boostDelay = new NumberSetting(
            "Boost Delay", 20, 2, 50, 1, () -> mode.is(MODE_CONTROL) && useFireworks.getValue());

    private final NumberSetting pitch40lowerBounds = new NumberSetting(
            "Pitch40 Lower Bounds", 180.0, -128.0, 1024.0, 1.0, () -> mode.is(MODE_PITCH40));
    private final NumberSetting pitch40rotationSpeedUp = new NumberSetting(
            "Pitch40 Rotate Speed Up", 5.45, 1.0, 20.0, 0.05, () -> mode.is(MODE_PITCH40));
    private final NumberSetting pitch40rotationSpeedDown = new NumberSetting(
            "Pitch40 Rotate Speed Down", 0.90, 0.5, 2.0, 0.05, () -> mode.is(MODE_PITCH40));
    private final NumberSetting pitch40PacketDelay = new NumberSetting(
            "Pitch40 Packet Delay", 3, 1, 20, 1, () -> mode.is(MODE_PITCH40) && armored.getValue());
    private final BooleanSetting pitch40AutoTakeoff = new BooleanSetting(
            "Pitch40 Auto Takeoff", true, () -> mode.is(MODE_PITCH40));
    private final NumberSetting pitch40TakeoffTargetHeight = new NumberSetting(
            "Pitch40 Takeoff Target Height", 300.0, -128.0, 1024.0, 1.0,
            () -> mode.is(MODE_PITCH40) && pitch40AutoTakeoff.getValue());
    private final BooleanSetting pitch40AutoFirework = new BooleanSetting(
            "Pitch40 Auto Firework", true, () -> mode.is(MODE_PITCH40) && pitch40AutoTakeoff.getValue());
    private final NumberSetting pitch40FireworkCooldown = new NumberSetting(
            "Pitch40 Firework Cooldown", 10, 0, 100, 1,
            () -> mode.is(MODE_PITCH40) && pitch40AutoTakeoff.getValue() && pitch40AutoFirework.getValue());

    public record Pitch40ControlState(boolean enabled, String mode, double lowerBounds, boolean autoTakeoff,
                                      double takeoffTargetHeight, boolean autoFirework, Float yawOverride) {
    }

    public EpsilonElytraFly() {
        super("Elytra Fly", Category.MOVEMENT);
        INSTANCE = this;
        modes.put(MODE_CONTROL, new ControlMode());
        modes.put(MODE_PITCH40, new Pitch40Mode());
    }

    @Override
    public void onEnable() {
        super.onEnable();
        activeMode = mode.getValue();
        FlightMode flightMode = getActiveMode();
        flightMode.armUnbreakingTimer();
        flightMode.onEnable();
    }

    @Override
    public void onDisable() {
        getMode(activeMode).onDisable();
        clearManagedRotationIfOwned();
        super.onDisable();
    }

    public String getInfo() {
        return mode.getValue();
    }

    public boolean isArmorMode() {
        return isEnabled() && mode.is(MODE_CONTROL) && armored.getValue();
    }

    public Pitch40ControlState capturePitch40ControlState() {
        return new Pitch40ControlState(
                isEnabled(),
                mode.getValue(),
                pitch40lowerBounds.getValue().doubleValue(),
                pitch40AutoTakeoff.getValue(),
                pitch40TakeoffTargetHeight.getValue().doubleValue(),
                pitch40AutoFirework.getValue(),
                pitch40YawOverride);
    }

    public void applyPitch40Control(boolean autoTakeoff, boolean autoFirework, double lowerBounds,
                                    double takeoffTargetHeight) {
        applyPitch40Control(autoTakeoff, autoFirework, lowerBounds, takeoffTargetHeight, null);
    }

    public void applyPitch40Control(boolean autoTakeoff, boolean autoFirework, double lowerBounds,
                                    double takeoffTargetHeight, Float yawOverride) {
        pitch40AutoTakeoff.setValue(autoTakeoff);
        pitch40AutoFirework.setValue(autoFirework);
        pitch40lowerBounds.setValue(lowerBounds);
        pitch40TakeoffTargetHeight.setValue(takeoffTargetHeight);
        pitch40YawOverride = yawOverride;

        if (!mode.is(MODE_PITCH40)) {
            mode.setValue(MODE_PITCH40);
        }
        if (!isEnabled()) {
            setEnabled(true);
        }
    }

    public void restorePitch40Control(Pitch40ControlState state) {
        if (state == null) return;

        pitch40lowerBounds.setValue(state.lowerBounds());
        pitch40AutoTakeoff.setValue(state.autoTakeoff());
        pitch40TakeoffTargetHeight.setValue(state.takeoffTargetHeight());
        pitch40AutoFirework.setValue(state.autoFirework());
        pitch40YawOverride = state.yawOverride();
        mode.setValue(state.mode());

        if (!state.enabled() && isEnabled()) {
            setEnabled(false);
        }
    }

    public float getPitch40Yaw(float fallback) {
        return pitch40YawOverride != null ? pitch40YawOverride : fallback;
    }

    private FlightMode getActiveMode() {
        return getMode(mode.getValue());
    }

    private FlightMode getMode(String value) {
        FlightMode flightMode = modes.get(value);
        return flightMode != null ? flightMode : modes.get(MODE_CONTROL);
    }

    /** Remember the exact angle RotationManager stored so we only release our own. */
    private void recordManagedRotation() {
        Rotation target = RotationHandler.targetRotation;
        if (target == null) {
            rotationOwned = false;
            return;
        }
        appliedYaw = target.getYaw();
        appliedPitch = target.getPitch();
        rotationOwned = true;
    }

    private void clearManagedRotationIfOwned() {
        if (!rotationOwned || RotationHandler.targetRotation == null) return;
        Rotation target = RotationHandler.targetRotation;
        if (Math.abs(target.getYaw() - appliedYaw) < 1.0E-3F
                && Math.abs(target.getPitch() - appliedPitch) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        rotationOwned = false;
        appliedYaw = Float.NaN;
        appliedPitch = Float.NaN;
    }

    private void onModeChanged(String newMode) {
        if (activeMode == null || !isEnabled()) {
            activeMode = newMode;
            return;
        }
        getMode(activeMode).onDisable();
        clearManagedRotationIfOwned();
        activeMode = newMode;
        getActiveMode().onEnable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        FlightMode flightMode = getActiveMode();
        flightMode.onPlayerTick();
        flightMode.handleUnbreaking();
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null) return;
        FlightMode flightMode = getActiveMode();
        if (flightMode instanceof ControlMode control) {
            control.onTravel();
        }
    }

    @EventTarget
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null) return;
        getActiveMode().onKeyboardInput(event);
    }

    @EventTarget
    public void onFallFlying(FallFlyingEvent event) {
        if (mc.player == null || mc.level == null) return;
        getActiveMode().onFallFlying(event);
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.level == null || !event.isPost()) return;
        event.setYaw(RotationManager.INSTANCE.getYaw());
        event.setPitch(RotationManager.INSTANCE.getPitch());
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.isCancelled() || event.isIncoming() || selfUsingFirework) return;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (!(event.getPacket() instanceof ServerboundUseItemPacket)) return;
        if (getActiveMode().shouldCancelRightClick()) {
            event.setCancelled(true);
        }
    }

    private abstract class FlightMode {

        private final Timer unbreakingTimer = new Timer();

        abstract void onEnable();

        abstract void onDisable();

        abstract void onPlayerTick();

        abstract void onKeyboardInput(StrafeEvent event);

        abstract void onFallFlying(FallFlyingEvent event);


        boolean shouldCancelRightClick() {
            return true;
        }

        void armUnbreakingTimer() {
            unbreakingTimer.setTimeMs(System.currentTimeMillis() - 917813L);
        }

        void handleUnbreaking() {
            if (!unbreaking.getValue() || mc.screen != null) return;
            if (!mc.player.isFallFlying() || mc.player.onGround()) return;
            if (!unbreakingTimer.hasPassed(unbreakingDelay.getValue().longValue())) return;

            ItemStack chestStack = mc.player.getItemBySlot(EquipmentSlot.CHEST);
            if (!canGlideUsing(chestStack, EquipmentSlot.CHEST)) return;

            int containerId = mc.player.containerMenu.containerId;
            ClickSlotUtils.click(containerId, 6);
            ClickSlotUtils.click(containerId, 6);
            mc.getConnection().send(new ServerboundPlayerCommandPacket(
                    mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            mc.player.startFallFlying();
            unbreakingTimer.reset();
        }

        protected boolean canStartFallFlying() {
            return !mc.player.isFallFlying() && !mc.player.isInWater();
        }

        protected boolean startFallFlying() {
            if (mc.player.tryToStartFallFlying()) {
                mc.getConnection().send(new ServerboundPlayerCommandPacket(
                        mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
                return true;
            }
            return false;
        }

        protected void restartFallFlying() {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(
                    mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            mc.player.startFallFlying();
        }

        /** 1.20.1 has no LivingEntity.canGlideUsing; only an undamaged chest elytra glides. */
        protected boolean canGlideUsing(ItemStack stack, EquipmentSlot slot) {
            return slot == EquipmentSlot.CHEST && stack.is(Items.ELYTRA) && ElytraItem.isFlyEnabled(stack);
        }

        protected boolean canGlide(boolean hasElytraInInventory) {
            if (armored.getValue() && hasElytraInInventory) {
                return true;
            }
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (canGlideUsing(mc.player.getItemBySlot(slot), slot)) {
                    return true;
                }
            }
            return false;
        }

        protected boolean useFirework() {
            boolean silent = swapMode.is("Silent");
            FindItemResult rocket = silent
                    ? InvUtils.findInHotbar(Items.FIREWORK_ROCKET)
                    : InvUtils.find(Items.FIREWORK_ROCKET);
            if (!rocket.found()) return false;

            InteractionHand hand = rocket.getHand();
            if (silent) {
                InvUtils.swap(rocket.slot(), true);
            } else {
                InvUtils.invSwap(rocket.slot());
            }

            InteractionResult result;
            selfUsingFirework = true;
            try {
                result = mc.gameMode.useItem(mc.player, hand);
                if (result.consumesAction()) {
                    mc.player.swing(hand);
                }
            } finally {
                selfUsingFirework = false;
            }

            if (silent) {
                InvUtils.swapBack();
            } else {
                InvUtils.invSwapBack();
            }
            return result.consumesAction();
        }

        protected void swapArmor(int containerSlot) {
            int containerId = mc.player.containerMenu.containerId;
            ClickSlotUtils.click(containerId, containerSlot);
            ClickSlotUtils.click(containerId, 6);
            ClickSlotUtils.click(containerId, containerSlot);
        }
    }

    private final class ControlMode extends FlightMode {

        private static final double CEILING_PROBE_DISTANCE = 0.75;
        private static final double CEILING_PROBE_EPSILON = 1.0E-4;
        private static final float CEILING_ESCAPE_PITCH = 5.0f;

        private boolean hasFirstFirework;
        private boolean shouldJump;
        private final Timer timer = new Timer();

        @Override
        void onEnable() {
            hasFirstFirework = false;
            shouldJump = false;
            timer.setTimeMs(System.currentTimeMillis() - 917813L);
        }

        @Override
        void onDisable() {
            shouldJump = false;
        }

        @Override
        void onPlayerTick() {
            if (noSprint.getValue()) {
                mc.player.setSprinting(false);
            }
            redirectRotation();
            updateControl();
        }

        void onTravel() {
            boolean avoidCeilingLift = shouldAvoidCeilingLift();
            Vec3 motion = mc.player.getDeltaMovement();
            if (avoidCeilingLift && motion.y > 0.0) {
                mc.player.setDeltaMovement(motion.x, 0.0, motion.z);
            }
            if (!avoidCeilingLift && !hasMoveInput() && (!useFireworks.getValue() || hasFirstFirework)) {
                mc.player.setDeltaMovement(0.0, 0.02, 0.0);
            }
        }

        @Override
        void onKeyboardInput(StrafeEvent event) {
            if (noSprint.getValue()) {
                mc.player.setSprinting(false);
            }
            if (shouldJump) {
                // In 1.20.1 the StrafeEvent "sprinting" field maps to input.jumping.
                event.setSprinting(true);
                shouldJump = false;
            }
        }

        @Override
        void onFallFlying(FallFlyingEvent event) {
            event.setPitch(calcPitch());
        }

        private void updateControl() {
            if (noSprint.getValue() && mc.player.isSprinting()) return;

            FindItemResult elytra = InvUtils.find(Items.ELYTRA);
            if (!canGlide(elytra.found()) || mc.player.onGround()) {
                shouldJump = true;
                hasFirstFirework = false;
                return;
            }

            if (armored.getValue()) {
                if (canStartFallFlying()) {
                    jiaFei(elytra.slot());
                }
            } else {
                if (canStartFallFlying() && startFallFlying()) {
                    shouldJump = true;
                }
                useTimedFirework();
            }
        }

        private void useTimedFirework() {
            EpsilonElytraCombat combat = EpsilonElytraCombat.INSTANCE;
            if (combat != null && combat.isEnabled() && !combat.shouldUseFirework()) return;
            if (!useFireworks.getValue() || !timer.hasPassed(boostDelay.getValue().longValue() * 50L)) return;
            if (useFirework()) {
                hasFirstFirework = true;
                timer.reset();
            }
        }

        private void redirectRotation() {
            RotationManager.INSTANCE.setTargetRotation(calcYaw(), calcPitch());
            recordManagedRotation();
        }

        private float calcYaw() {
            float yaw = mc.player.getYRot();

            boolean forward = mc.options.keyUp.isDown();
            boolean back = mc.options.keyDown.isDown();
            boolean left = mc.options.keyLeft.isDown();
            boolean right = mc.options.keyRight.isDown();

            if (forward && !back) {
                if (left && !right) {
                    yaw -= 45.0f;
                } else if (right && !left) {
                    yaw += 45.0f;
                }
            } else if (back && !forward) {
                yaw += 180.0f;
                if (left && !right) {
                    yaw += 45.0f;
                } else if (right && !left) {
                    yaw -= 45.0f;
                }
            } else if (left && !right) {
                yaw -= 90.0f;
            } else if (right && !left) {
                yaw += 90.0f;
            }
            return Mth.wrapDegrees(yaw);
        }

        private float calcPitch() {
            float pitch = mc.player.getXRot();

            boolean jump = mc.options.keyJump.isDown();
            boolean sneak = mc.options.keyShift.isDown();
            boolean moving = isMoving();

            if (sneak && jump) {
                pitch = -3.0f;
            } else if (jump) {
                pitch = moving ? -45.0f : -90.0f;
            } else if (sneak) {
                pitch = moving ? 45.0f : 90.0f;
            } else if (moving) {
                pitch = -1.9f;
            }
            return applyCeilingPitchGuard(pitch);
        }

        private float applyCeilingPitchGuard(float pitch) {
            if (shouldAvoidCeilingLift()) {
                return Math.max(pitch, CEILING_ESCAPE_PITCH);
            }
            return Mth.clamp(pitch, -90.0f, 90.0f);
        }

        private boolean shouldAvoidCeilingLift() {
            if (!mc.player.isFallFlying()) return false;

            AABB box = mc.player.getBoundingBox();
            double probeDistance = CEILING_PROBE_DISTANCE + Math.max(0.0, mc.player.getDeltaMovement().y);
            AABB probe = new AABB(
                    box.minX + CEILING_PROBE_EPSILON,
                    box.maxY - CEILING_PROBE_EPSILON,
                    box.minZ + CEILING_PROBE_EPSILON,
                    box.maxX - CEILING_PROBE_EPSILON,
                    box.maxY + probeDistance,
                    box.maxZ - CEILING_PROBE_EPSILON);
            return !noBlockCollision(probe);
        }

        private boolean noBlockCollision(AABB probe) {
            int minX = Mth.floor(probe.minX);
            int maxX = Mth.floor(probe.maxX);
            int minY = Mth.floor(probe.minY);
            int maxY = Mth.floor(probe.maxY);
            int minZ = Mth.floor(probe.minZ);
            int maxZ = Mth.floor(probe.maxZ);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        pos.set(x, y, z);
                        if (mc.level.getBlockState(pos).isAir()) continue;
                        var shape = mc.level.getBlockState(pos).getCollisionShape(mc.level, pos);
                        if (shape.isEmpty()) continue;
                        for (AABB box : shape.move(x, y, z).toAabbs()) {
                            if (box.intersects(probe)) return false;
                        }
                    }
                }
            }
            return true;
        }

        private boolean isMoving() {
            Vec2 move = mc.player.input.getMoveVector();
            return Math.abs(move.x) > 0.0f || Math.abs(move.y) > 0.0f;
        }

        private boolean hasMoveInput() {
            return mc.options.keyUp.isDown()
                    || mc.options.keyDown.isDown()
                    || mc.options.keyLeft.isDown()
                    || mc.options.keyRight.isDown()
                    || mc.options.keyJump.isDown()
                    || mc.options.keyShift.isDown();
        }

        private void jiaFei(int elytraSlot) {
            if (mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                if (startFallFlying()) {
                    shouldJump = true;
                }
                useTimedFirework();
                return;
            }
            int elytra = InvUtils.toContainerSlot(elytraSlot);
            swapArmor(elytra);
            if (startFallFlying()) {
                shouldJump = true;
            }
            useTimedFirework();
            swapArmor(elytra);
        }
    }

    private final class Pitch40Mode extends FlightMode {

        private static final float DESCEND_PITCH = 37.72F;
        private static final float ASCEND_PITCH = -54.77F;
        private static final float TAKEOFF_PITCH = ASCEND_PITCH;
        private static final double TARGET_REACH_MARGIN = 4.0;

        private boolean pitchingDown = true;
        private boolean pendingActivationCheck;
        private boolean takingOff;
        private boolean shouldJump;
        private int packetDelayTicks;
        private double completedTakeoffTarget = Double.NaN;
        private float pitch = DESCEND_PITCH;
        private final Timer fireworkTimer = new Timer();

        @Override
        void onEnable() {
            resetState();

            if (mc.player == null || mc.level == null) {
                pendingActivationCheck = true;
                return;
            }
            initializeInWorld();
        }

        private void resetState() {
            pitchingDown = true;
            pendingActivationCheck = false;
            takingOff = false;
            shouldJump = false;
            packetDelayTicks = 0;
            completedTakeoffTarget = Double.NaN;
            pitch = DESCEND_PITCH;
            fireworkTimer.setTimeMs(System.currentTimeMillis() - 917813L);
        }

        private void initializeInWorld() {
            double targetHeight = getTakeoffTargetHeight();
            if (shouldStartTakeoff(targetHeight)) {
                startTakeoff();
                return;
            }
            if (pitch40AutoTakeoff.getValue()) {
                completedTakeoffTarget = targetHeight;
            }

            if (mc.player.getY() - 40.0 < pitch40lowerBounds.getValue().doubleValue()) {
                fail("Player must be at least 40 blocks above the lower bounds!");
            }
        }

        @Override
        void onDisable() {
            pendingActivationCheck = false;
            takingOff = false;
            shouldJump = false;
            packetDelayTicks = 0;
            completedTakeoffTarget = Double.NaN;
        }

        @Override
        void onPlayerTick() {
            if (pendingActivationCheck) {
                pendingActivationCheck = false;
                initializeInWorld();
                if (!isEnabled()) return;
            }

            if (takingOff) {
                updateTakeoff();
                if (isEnabled()) {
                    redirectRotation();
                }
                return;
            }

            if (mc.player.onGround()) {
                completedTakeoffTarget = Double.NaN;
            }

            if (shouldStartTakeoff(getTakeoffTargetHeight())) {
                startTakeoff();
                updateTakeoff();
                if (isEnabled()) {
                    redirectRotation();
                }
                return;
            }

            maintainFallFlying();
            updatePitch();
            redirectRotation();
        }

        @Override
        void onKeyboardInput(StrafeEvent event) {
            if (shouldJump) {
                event.setSprinting(true);
                shouldJump = false;
            }
        }

        @Override
        boolean shouldCancelRightClick() {
            return false;
        }

        @Override
        void onFallFlying(FallFlyingEvent event) {
            event.setPitch(pitch);
        }

        private void updateTakeoff() {
            pitch = TAKEOFF_PITCH;

            if (mc.player.getY() >= getTakeoffTargetHeight()) {
                finishTakeoff();
                return;
            }

            FindItemResult elytra = InvUtils.find(Items.ELYTRA);
            if (!canGlide(elytra.found())) {
                fail("No usable elytra found for takeoff!");
                return;
            }

            redirectRotation();

            if (mc.player.onGround()) {
                shouldJump = true;
                return;
            }

            if (armored.getValue()) {
                refreshArmoredFallFlying(elytra.slot(), false);
            } else if (canStartFallFlying() && startFallFlying()) {
                shouldJump = true;
            }

            if (pitch40AutoFirework.getValue() && mc.player.isFallFlying()
                    && fireworkTimer.hasPassed(pitch40FireworkCooldown.getValue().longValue() * 50L) && useFirework()) {
                fireworkTimer.reset();
            }
        }

        private void maintainFallFlying() {
            if (mc.player.onGround() || mc.player.isInWater()) return;

            FindItemResult elytra = InvUtils.find(Items.ELYTRA);
            if (!canGlide(elytra.found())) return;

            if (armored.getValue()) {
                refreshArmoredFallFlying(elytra.slot(), true);
            } else if (startFallFlying()) {
                shouldJump = true;
            }
        }

        private void redirectRotation() {
            RotationManager.INSTANCE.setTargetRotation(getPitch40Yaw(mc.player.getYRot()), pitch);
            recordManagedRotation();
        }

        private void finishTakeoff() {
            takingOff = false;
            pitchingDown = true;
            packetDelayTicks = 0;
            completedTakeoffTarget = getTakeoffTargetHeight();
            pitch = DESCEND_PITCH;
            maintainFallFlying();
            EpsilonNotificationManager.INSTANCE.success(getName(), "Pitch40 takeoff complete");
        }

        private void refreshArmoredFallFlying(int elytraSlot, boolean respectDelay) {
            if (respectDelay && ++packetDelayTicks <= pitch40PacketDelay.getValue().intValue()) {
                return;
            }
            packetDelayTicks = 0;

            if (mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                if (!mc.player.isFallFlying() && startFallFlying()) {
                    shouldJump = true;
                } else if (mc.player.isFallFlying()) {
                    restartFallFlying();
                }
                return;
            }
            int elytra = InvUtils.toContainerSlot(elytraSlot);
            swapArmor(elytra);
            if (!mc.player.isFallFlying() && startFallFlying()) {
                shouldJump = true;
            } else if (mc.player.isFallFlying()) {
                restartFallFlying();
            }
            swapArmor(elytra);
        }

        private void updatePitch() {
            if (pitchingDown && mc.player.getY() <= pitch40lowerBounds.getValue().doubleValue()) {
                pitchingDown = false;
            }

            if (!pitchingDown) {
                pitch -= randPitch(pitch40rotationSpeedUp.getValue().floatValue(), 1.0F);
                if (pitch < ASCEND_PITCH) {
                    pitch = ASCEND_PITCH;
                    pitchingDown = true;
                }
            } else if (pitch < DESCEND_PITCH) {
                pitch += randPitch(pitch40rotationSpeedDown.getValue().floatValue(), 0.50F);
            }
        }

        private double getTakeoffTargetHeight() {
            return pitch40TakeoffTargetHeight.getValue().doubleValue();
        }

        private void startTakeoff() {
            takingOff = true;
            pitch = TAKEOFF_PITCH;
        }

        private boolean shouldStartTakeoff(double targetHeight) {
            return pitch40AutoTakeoff.getValue()
                    && mc.player.getY() < targetHeight - TARGET_REACH_MARGIN
                    && (Double.isNaN(completedTakeoffTarget) || targetHeight > completedTakeoffTarget + TARGET_REACH_MARGIN);
        }

        private void fail(String message) {
            EpsilonNotificationManager.INSTANCE.error(getName(), message);
            setEnabled(false);
        }

        private float randPitch(float value, float bound) {
            return (float) (value + bound * (Math.random() - 0.5));
        }
    }
}
