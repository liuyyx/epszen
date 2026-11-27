package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.RotationAnimationEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.UseItemRayTraceEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Aim Bot, rewritten against the OpenZen / Minecraft 1.20.1 APIs.
 *
 * PlayerTickEvent.Pre -> TickEvent; SendPositionEvent -> MotionEvent;
 * UseItemEvent -> UseItemRayTraceEvent; Render3DEvent -> RenderEvent.
 * Rotations are handed to RotationHandler.setTargetRotation and forced on the
 * post-motion event so the yaw/pitch reaches the outgoing movement packet.
 */
public class EpsilonAimBot extends Module {

    public static EpsilonAimBot INSTANCE;

    private static final String MODE_AIM_ASSIST = "AimAssist";
    private static final String MODE_BOW_AIM = "BowAim";
    private static final String ROTATION_CLIENT = "Client";
    private static final String ROTATION_SILENT = "Silent";

    private final ModeSetting mode = new ModeSetting("Mode", MODE_AIM_ASSIST, MODE_BOW_AIM)
            .withDefault(MODE_AIM_ASSIST);
    private final ModeSetting rotation = new ModeSetting("Rotation", ROTATION_CLIENT, ROTATION_SILENT)
            .withDefault(ROTATION_SILENT)
            .withVisibility(() -> !mode.is(MODE_AIM_ASSIST));
    private final NumberSetting aimStrength = new NumberSetting(
            "Aim Strength", 30, 1, 100, 1, () -> mode.is(MODE_AIM_ASSIST));
    private final NumberSetting aimSmooth = new NumberSetting(
            "Aim Smooth", 45, 1, 180, 1, () -> mode.is(MODE_AIM_ASSIST));
    private final NumberSetting aimTime = new NumberSetting(
            "Aim Time", 2, 1, 10, 1, () -> mode.is(MODE_AIM_ASSIST));
    private final BooleanSetting onlyWeapon = new BooleanSetting(
            "Only Weapon", false, () -> mode.is(MODE_AIM_ASSIST));
    private final BooleanSetting lmbActivation = new BooleanSetting(
            "LMB Activation", false, () -> mode.is(MODE_AIM_ASSIST));
    private final BooleanSetting ignoreWalls = new BooleanSetting(
            "Ignore Walls", true, () -> mode.is(MODE_AIM_ASSIST));
    private final NumberSetting reactionTime = new NumberSetting(
            "Reaction Time", 80, 1, 500, 1,
            () -> mode.is(MODE_AIM_ASSIST) && !ignoreWalls.getValue());
    private final BooleanSetting ignoreInvisible = new BooleanSetting(
            "Ignore Invis", false, () -> mode.is(MODE_AIM_ASSIST));
    private final NumberSetting predictTicks = new NumberSetting(
            "Predict Ticks", 2, 0, 20, 1, () -> mode.is(MODE_BOW_AIM));

    private Entity target;
    private float rotationYaw;
    private float rotationPitch;
    private float assistAcceleration;
    private int aimTicks;
    private final Timer visibleTime = new Timer();
    private boolean appliedRotation;
    private float appliedRotationYaw = Float.NaN;
    private float appliedRotationPitch = Float.NaN;

    public EpsilonAimBot() {
        super("Aim Bot", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (mc.player == null) return;
        target = null;
        rotationYaw = mc.player.getYRot();
        rotationPitch = mc.player.getXRot();
        assistAcceleration = 0.0f;
        aimTicks = 0;
        visibleTime.reset();
        appliedRotation = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        target = null;
        rotationYaw = Float.NaN;
        rotationPitch = Float.NaN;
        clearRotationIfOwned();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mode.is(MODE_AIM_ASSIST)) {
            updateAimAssist();
        } else {
            updateBowAim();
        }
    }

    /**
     * SendPositionEvent equivalent. RotationHandler writes the target rotation
     * into the packet on post-motion; make sure it is armed at that point.
     */
    @EventTarget(0)
    public void onMotion(MotionEvent event) {
        if (!event.isPost()) return;
        if (mc.player == null || mc.level == null) return;

        if (!mode.is(MODE_BOW_AIM) || !isUsingBow()
                || Float.isNaN(rotationYaw) || Float.isNaN(rotationPitch)) return;
        RotationHandler.setTargetRotation(new Rotation(rotationYaw, rotationPitch));
        RotationHandler.isRotating = true;
        appliedRotation = true;
        if (RotationHandler.targetRotation != null) {
            appliedRotationYaw = RotationHandler.targetRotation.getYaw();
            appliedRotationPitch = RotationHandler.targetRotation.getPitch();
        }
    }

    /** UseItemEvent equivalent: bow shots must use the computed aim direction. */
    @EventTarget(0)
    public void onUseItemRayTrace(UseItemRayTraceEvent event) {
        if (!mode.is(MODE_BOW_AIM) || !isUsingBow()) return;
        if (Float.isNaN(rotationYaw) || Float.isNaN(rotationPitch)) return;
        event.setYaw(rotationYaw);
        event.setPitch(rotationPitch);
    }

    /** Silent mode must not drag the client-side head rotation along. */
    @EventTarget(0)
    public void onRotationAnimation(RotationAnimationEvent event) {
        if (mode.is(MODE_BOW_AIM) && rotation.is(ROTATION_SILENT) && isUsingBow()) {
            RotationHandler.isRotating = false;
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null) return;

        if (mode.is(MODE_AIM_ASSIST)) {
            if (!Float.isNaN(rotationYaw)) {
                mc.player.setYRot(Mth.lerp(assistAcceleration, mc.player.getYRot(), rotationYaw));
            }
            return;
        }

        if (!rotation.is(ROTATION_CLIENT) || !isUsingBow()) return;
        if (Float.isNaN(rotationYaw) || Float.isNaN(rotationPitch)) return;
        float tickDelta = event.partialTick();
        mc.player.setYRot(Mth.lerp(tickDelta, mc.player.yRotO, rotationYaw));
        mc.player.setXRot(Mth.lerp(tickDelta, mc.player.xRotO, rotationPitch));
    }

    private void updateBowAim() {
        if (!isUsingBow()) return;

        Player nearestTarget = getTargetByFOV(128.0f);
        target = nearestTarget;
        if (nearestTarget == null) return;

        float currentDuration = BowItem.getPowerForTime(mc.player.getTicksUsingItem());
        float pitch = (float) -Math.toDegrees(calculateArc(nearestTarget, currentDuration * 3.0f));
        if (Float.isNaN(pitch)) return;

        Vec3 predicted = predictPosition(nearestTarget, predictTicks.getValue().intValue());
        double iX = predicted.x - nearestTarget.xOld;
        double iZ = predicted.z - nearestTarget.zOld;
        double distance = mc.player.distanceTo(nearestTarget);
        distance -= distance % 2.0;
        iX = distance / 2.0 * iX * (mc.player.isSprinting() ? 1.3 : 1.1);
        iZ = distance / 2.0 * iZ * (mc.player.isSprinting() ? 1.3 : 1.1);
        rotationYaw = (float) Math.toDegrees(Math.atan2(
                predicted.z + iZ - mc.player.getZ(), predicted.x + iX - mc.player.getX())) - 90.0f;
        rotationPitch = pitch;
    }

    private void updateAimAssist() {
        if (lmbActivation.getValue() && !mc.options.keyAttack.isDown()) {
            resetAimAssist();
            return;
        }

        if (onlyWeapon.getValue() && !isWeapon(mc.player.getMainHandItem())) {
            resetAimAssist();
            return;
        }

        HitResult hitResult = mc.hitResult;
        if (hitResult != null && hitResult.getType() == HitResult.Type.ENTITY) {
            aimTicks++;
        } else {
            aimTicks = 0;
        }

        if (aimTicks >= aimTime.getValue().intValue()) {
            // Aim time elapsed: drop the stale yaw so post-motion stops forcing it.
            resetAimAssist();
            return;
        }

        Player nearestTarget = getNearestTarget(5.0f);
        assistAcceleration = Mth.clamp(
                assistAcceleration + aimStrength.getValue().floatValue() / 10000.0f, 0.0f, 1.0f);

        if (nearestTarget != null) {
            if (!mc.player.hasLineOfSight(nearestTarget) && !ignoreWalls.getValue()) {
                visibleTime.reset();
            }

            if (!visibleTime.hasPassedOrEqual(reactionTime.getValue().longValue())) {
                rotationYaw = Float.NaN;
                return;
            }

            if (Float.isNaN(rotationYaw)) {
                rotationYaw = mc.player.getYRot();
            }

            float deltaYaw = Mth.wrapDegrees((float) Mth.wrapDegrees(
                    Math.toDegrees(Math.atan2(
                            nearestTarget.getEyePosition().z - mc.player.getZ(),
                            nearestTarget.getEyePosition().x - mc.player.getX())) - 90.0)
                    - rotationYaw);
            if (deltaYaw > 180.0f) {
                deltaYaw -= 180.0f;
            }
            float yawStep = Mth.clamp(Mth.abs(deltaYaw),
                    -aimSmooth.getValue().floatValue(), aimSmooth.getValue().floatValue());
            float newYaw = rotationYaw + (deltaYaw > 0.0f ? yawStep : -yawStep);
            double gcdFix = Math.pow(mc.options.sensitivity().get() * 0.6 + 0.2, 3.0) * 1.2;
            rotationYaw = (float) (newYaw - (newYaw - rotationYaw) % gcdFix);
        } else {
            resetAimAssist();
        }
    }

    private void resetAimAssist() {
        clearRotationIfOwned();
        rotationYaw = Float.NaN;
        assistAcceleration = 0.0f;
        aimTicks = 0;
    }

    /** Only release a target rotation that is still the one this module wrote. */
    private void clearRotationIfOwned() {
        if (!appliedRotation || RotationHandler.targetRotation == null) return;
        Rotation target = RotationHandler.targetRotation;
        if (Math.abs(target.getYaw() - appliedRotationYaw) < 1.0E-3F
                && Math.abs(target.getPitch() - appliedRotationPitch) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        appliedRotation = false;
        appliedRotationYaw = Float.NaN;
        appliedRotationPitch = Float.NaN;
    }

    private float calculateArc(Player target, double duration) {
        double yArc = target.getY() + target.getEyeHeight(target.getPose())
                - (mc.player.getY() + mc.player.getEyeHeight(mc.player.getPose()));
        double dX = target.getX() - mc.player.getX();
        double dZ = target.getZ() - mc.player.getZ();
        double dirRoot = Math.sqrt(dX * dX + dZ * dZ);
        return calculateArc(duration, dirRoot, yArc);
    }

    private float calculateArc(double d, double dr, double y) {
        y = 2.0 * y * d * d;
        y = 0.05000000074505806 * (0.05000000074505806 * dr * dr + y);
        y = Math.sqrt(d * d * d * d - y);
        d = d * d - y;
        y = Math.atan2(d * d + y, 0.05000000074505806 * dr);
        d = Math.atan2(d, 0.05000000074505806 * dr);
        return (float) Math.min(y, d);
    }

    private Player getTargetByFOV(float maxFov) {
        Player best = null;
        float bestFov = maxFov;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Player player) || shouldSkipPlayer(player)) continue;
            float yawDiff = Math.abs(Mth.wrapDegrees(getYawBetween(mc.player.getYRot(),
                    mc.player.getX(), mc.player.getZ(), player.getX(), player.getZ())
                    - mc.player.getYRot()));
            if (yawDiff < bestFov) {
                best = player;
                bestFov = yawDiff;
            }
        }
        return best;
    }

    private Player getNearestTarget(float range) {
        Player nearest = null;
        double bestDistance = range * range;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Player player) || shouldSkipPlayer(player)) continue;
            if (entity.isInvisible() && ignoreInvisible.getValue()) continue;
            if (!ignoreWalls.getValue() && !mc.player.hasLineOfSight(player)) continue;
            double distance = mc.player.distanceToSqr(player);
            if (distance < bestDistance) {
                nearest = player;
                bestDistance = distance;
            }
        }
        return nearest;
    }

    private boolean shouldSkipPlayer(Player player) {
        if (player == mc.player || !player.isAlive() || player.isDeadOrDying()) return true;
        if (EpsilonClientSetting.INSTANCE != null
                && EpsilonClientSetting.INSTANCE.isFriendly(player)) return true;
        if (EpsilonAntiBot.INSTANCE != null && EpsilonAntiBot.INSTANCE.isBot(player)) return true;
        return false;
    }

    private float getYawBetween(float yaw, double srcX, double srcZ, double destX, double destZ) {
        double xDist = destX - srcX;
        double zDist = destZ - srcZ;
        float yaw1 = (float) (StrictMath.atan2(zDist, xDist) * 180.0 / Math.PI) - 90.0f;
        return yaw + Mth.wrapDegrees(yaw1 - yaw);
    }

    private Vec3 predictPosition(Entity entity, int ticks) {
        double motionX = entity.getX() - entity.xo;
        double motionY = entity.getY() - entity.yo;
        double motionZ = entity.getZ() - entity.zo;
        return entity.position().add(motionX * ticks, motionY * ticks, motionZ * ticks);
    }

    private boolean isUsingBow() {
        return mc.player.getUseItem().getItem() instanceof BowItem;
    }

    /**
     * 1.20.1 has no DataComponents.WEAPON; an attack-damage modifier is the
     * equivalent way to tell a weapon from a non-weapon item.
     */
    private static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getAttributeModifiers(EquipmentSlot.MAINHAND).containsKey(Attributes.ATTACK_DAMAGE);
    }
}
