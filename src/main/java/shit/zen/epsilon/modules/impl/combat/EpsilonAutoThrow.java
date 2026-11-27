package shit.zen.epsilon.modules.impl.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.SprintEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.epsilon.modules.impl.combat.EpsilonAntiBot;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.game.PlayerUtil;
import shit.zen.utils.game.RayTraceUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Auto Throw rewritten against the OpenZen 1.20.1 / Forge 47 APIs.
 * Keeps the original settings, target selection, projectile leading and throwing flow.
 */
public class EpsilonAutoThrow extends Module {

    public static EpsilonAutoThrow INSTANCE;

    private final NumberSetting minRange = new NumberSetting("Min Range", 3.0, 0.0, 10.0, 0.1);
    private final NumberSetting maxRange = new NumberSetting("Max Range", 8.0, 2.0, 16.0, 0.1);
    private final NumberSetting fov = new NumberSetting("Fov", 90, 1, 360, 1);
    private final NumberSetting delay = new NumberSetting("Delay", 500, 0, 2000, 10);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 180, 1, 180, 10);
    private final ModeSetting rotationPriority = new ModeSetting("Rotation Priority",
            "Lowest", "Low", "Medium", "High", "Highest").withDefault("Lowest");

    private final Timer timer = new Timer();
    private boolean shouldThrow;
    private int lastSlot = -1;
    private LivingEntity currentTarget;
    private Rot2f currentRotation;
    // Tracks the exact Rotation instance we handed to the central handler so we
    // never clear a rotation that was installed by a higher-priority module.
    private boolean ownedRotation;
    private Rotation appliedRotation;
    private static final float ROTATION_MATCH_TOLERANCE = 2.0F;

    public EpsilonAutoThrow() {
        super("Auto Throw", Category.COMBAT);
        INSTANCE = this;
    }

    public String getInfo() {
        return currentTarget == null ? null : currentTarget.getName().getString();
    }

    @Override
    public void onEnable() {
        super.onEnable();
        timer.reset();
        shouldThrow = false;
        lastSlot = -1;
        currentTarget = null;
        currentRotation = null;
        ownedRotation = false;
        appliedRotation = null;
    }

    @Override
    public void onDisable() {
        shouldThrow = false;
        currentTarget = null;
        releaseRotation();
        if (mc.player != null && mc.level != null && lastSlot != -1) {
            restoreSlot();
        }
        super.onDisable();
    }

    /**
     * Epsilon ClientTickEvent.Pre -> OpenZen client tick. Runs at LOWEST so it is
     * applied after RotationHandler's own LOWEST rotation arbitration tick.
     */
    @EventTarget(value = EventPriority.LOWEST)
    public void onClientTick(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }

        int slot = getThrowSlot();
        if (!isThrowable(mc.player.getMainHandItem())
                && !isThrowable(mc.player.getOffhandItem())
                && slot == -1) {
            return;
        }

        if (!timer.hasPassed(delay.getValue().longValue()) || !canWork()) {
            currentTarget = null;
            releaseRotation();
            return;
        }

        double maxRange = this.maxRange.getValue().doubleValue();
        double maxRangeSq = maxRange * maxRange;
        double minRange = this.minRange.getValue().doubleValue();

        List<LivingEntity> candidates = acquireTargets(maxRange, fov.getValue().floatValue());
        LivingEntity best = null;
        double minDstSq = Double.MAX_VALUE;
        for (LivingEntity entity : candidates) {
            double distSq = mc.player.distanceToSqr(entity);
            if (distSq > maxRangeSq) {
                continue;
            }
            double dx = entity.getX() - mc.player.getX();
            double dz = entity.getZ() - mc.player.getZ();
            if (Math.sqrt(dx * dx + dz * dz) < minRange) {
                continue;
            }
            if (distSq < minDstSq) {
                minDstSq = distSq;
                best = entity;
            }
        }

        currentTarget = best;
        if (currentTarget == null) {
            releaseRotation();
            return;
        }

        Vec3 aimPoint = getAimVec(currentTarget);
        Rot2f aim = RotationUtils.calculate(aimPoint);
        Rotation targetRotation = new Rotation(aim.getYaw(), Mth.clamp(aim.getPitch(), -90.0F, 90.0F));

        if (!applyRotation(targetRotation)) {
            // A higher-priority module owns RotationHandler: the aim we computed
            // is not the rotation the game will actually use, so do not throw.
            shouldThrow = false;
            return;
        }

        // Validate the speed-limited rotation actually installed in
        // RotationHandler, not the raw aim: with a low Rotation Speed the two
        // can differ, and throwing on the raw angle would fire at a direction
        // that was never checked (or never applied at all).
        Rotation effectiveRotation = new Rotation(currentRotation.getYaw(), currentRotation.getPitch());
        if (effectiveRotation.distanceTo(targetRotation) > ROTATION_MATCH_TOLERANCE) {
            shouldThrow = false;
            return;
        }
        HitResult hit = RayTraceUtil.rayTraceForEntity(effectiveRotation, maxRange,
                currentTarget.getPickRadius(), mc.player, currentTarget, false);
        if (hit == null || hit.getType() != HitResult.Type.ENTITY) {
            shouldThrow = false;
            return;
        }

        ItemStack off = mc.player.getOffhandItem();
        ItemStack main = mc.player.getMainHandItem();
        if (!isThrowable(off) && !isThrowable(main)) {
            lastSlot = mc.player.getInventory().selected;
            mc.player.getInventory().selected = slot;
            PlayerUtil.sendCarriedItem();
        }

        shouldThrow = true;
        timer.reset();
    }

    /**
     * Epsilon PlayerTickEvent.Pre -> OpenZen LocalPlayer.tick (before super.tick).
     */
    @EventTarget
    public void onPlayerTick(SprintEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }

        if (shouldThrow && canWork()) {
            boolean used = false;
            ItemStack off = mc.player.getOffhandItem();
            ItemStack main = mc.player.getMainHandItem();
            if (isThrowable(off)) {
                mc.gameMode.useItem(mc.player, InteractionHand.OFF_HAND);
                used = true;
            } else if (isThrowable(main)) {
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                used = true;
            }
            if (used) {
                if (lastSlot != -1) {
                    restoreSlot();
                }
                resetThrowState();
            }
        } else {
            if (lastSlot != -1) {
                restoreSlot();
            }
            shouldThrow = false;
        }
    }

    private void resetThrowState() {
        shouldThrow = false;
        currentTarget = null;
        currentRotation = null;
        timer.reset();
    }

    private void restoreSlot() {
        mc.player.getInventory().selected = lastSlot;
        PlayerUtil.sendCarriedItem();
        lastSlot = -1;
    }

    private boolean isThrowable(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.SNOWBALL) || stack.is(Items.EGG));
    }

    private int getThrowSlot() {
        for (int i = 0; i < 9; i++) {
            if (isThrowable(mc.player.getInventory().getItem(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean canWork() {
        if (mc.player.isUsingItem() || mc.screen != null) {
            return false;
        }

        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        if (scaffold != null && scaffold.isEnabled() && !mc.player.onGround()) {
            return false;
        }

        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        if (killAura != null && killAura.isEnabled() && killAura.target != null
                && eyeDistanceToEntity(killAura.target) > killAura.aimRange.getValue().doubleValue()) {
            return false;
        }

        return mc.options.keyUse.isDown() || !mc.options.keyAttack.isDown();
    }

    /**
     * TargetRequest.of(maxRange, fov, player=true, mob/animal/...=false,
     * invisible=true, allowFriends=false, maxTargets=64).
     */
    private List<LivingEntity> acquireTargets(double range, float fovDegrees) {
        List<LivingEntity> result = new ArrayList<>();
        if (mc.player == null || mc.level == null) {
            return result;
        }

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !(entity instanceof Player)) {
                continue;
            }
            if (living == mc.player || !living.isAlive() || living.isDeadOrDying() || living.isSpectator()) {
                continue;
            }
            EpsilonAntiBot antiBots = EpsilonAntiBot.INSTANCE;
            if (antiBots != null && antiBots.isEnabled() && antiBots.isBot(entity)) {
                continue;
            }
            if (entity instanceof Player player && EpsilonClientSetting.INSTANCE != null
                    && EpsilonClientSetting.INSTANCE.isFriendly(player)) {
                continue;
            }
            if (eyeDistanceToEntity(living) > range) {
                continue;
            }
            if (!RotationUtils.isInFov(entity, fovDegrees)) {
                continue;
            }
            // allowFriends=false: allies (friends/teammates) are filtered above via EpsilonClientSetting.
            result.add(living);
        }

        result.sort(Comparator.comparingDouble(EpsilonAutoThrow::eyeDistanceToEntity));
        if (result.size() > 64) {
            return new ArrayList<>(result.subList(0, 64));
        }
        return result;
    }

    private static double eyeDistanceToEntity(Entity entity) {
        Vec3 eye = mc.player.getEyePosition();
        AABB box = entity.getBoundingBox();
        double dx = Math.max(box.minX - eye.x, Math.max(0.0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0.0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0.0, eye.z - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Epsilon's rotation manager used speed limiting plus a per-module priority.
     * OpenZen owns rotation centrally in RotationHandler; we step towards the aim
     * angle per tick and only take over an active rotation at Medium or above.
     */
    private boolean applyRotation(Rotation target) {
        if (!Float.isFinite(target.getYaw()) || !Float.isFinite(target.getPitch())) {
            return false;
        }

        float speed = rotationSpeed.getValue().floatValue();
        float fromYaw;
        float fromPitch;
        if (currentRotation == null) {
            Rotation base = RotationHandler.prevRotation;
            if (base != null) {
                fromYaw = base.getYaw();
                fromPitch = base.getPitch();
            } else {
                fromYaw = mc.player.getYRot();
                fromPitch = mc.player.getXRot();
            }
        } else {
            fromYaw = currentRotation.getYaw();
            fromPitch = currentRotation.getPitch();
        }

        float yaw = Rotation.moveTowards(fromYaw, target.getYaw(), speed);
        float pitch = Rotation.moveTowards(fromPitch, Mth.clamp(target.getPitch(), -90.0F, 90.0F), speed);
        currentRotation = new Rot2f(yaw, pitch);

        boolean canOwn = !RotationHandler.isRotating || priorityLevel() >= 50;
        if (canOwn) {
            Rotation effective = new Rotation(yaw, pitch);
            RotationHandler.setTargetRotation(effective);
            RotationHandler.isRotating = true;
            this.appliedRotation = effective;
            this.ownedRotation = true;
        } else {
            this.appliedRotation = null;
            this.ownedRotation = false;
        }
        return this.ownedRotation;
    }

    private void releaseRotation() {
        // Only clear the global rotation if it is still the instance we wrote;
        // another module may have replaced it in the meantime.
        if (this.ownedRotation && RotationHandler.targetRotation == this.appliedRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        this.ownedRotation = false;
        this.appliedRotation = null;
        this.currentRotation = null;
    }

    private int priorityLevel() {
        if (rotationPriority.is("Highest")) {
            return 1000;
        }
        if (rotationPriority.is("High")) {
            return 100;
        }
        if (rotationPriority.is("Medium")) {
            return 50;
        }
        if (rotationPriority.is("Low")) {
            return 10;
        }
        return 0;
    }

    /**
     * Discrete parabola search for a throw direction that hits the target AABB.
     * Ported from the Epsilon implementation and adapted to 1.20.1 Vec3.
     */
    private Vec3 getAimVec(LivingEntity livingEntity) {
        if (mc.player == null) {
            return livingEntity.getEyePosition();
        }

        Vec3 shooterPosNow = mc.player.getEyePosition();
        Vec3 shooterVelNow = mc.player.getDeltaMovement();

        Vec3 targetPosNow = livingEntity.getBoundingBox().getCenter();
        Vec3 targetVelNow = livingEntity.getDeltaMovement();

        // Target AABB half sizes, including ~0.15 projectile radius slack.
        AABB bb = livingEntity.getBoundingBox();
        double hx = (bb.maxX - bb.minX) * 0.5 + 0.15;
        double hy = (bb.maxY - bb.minY) * 0.5 + 0.15;
        double hz = (bb.maxZ - bb.minZ) * 0.5 + 0.15;

        // Snowball / egg projectile parameters.
        double s = 1.5;
        double g = 0.03;
        double k = 0.99;

        boolean hasInHand = isThrowable(mc.player.getMainHandItem()) || isThrowable(mc.player.getOffhandItem());
        int fireDelay = hasInHand ? 2 : 3;

        // Extrapolate XZ only to the firing tick; keep current height.
        Vec3 shooterPosFire = new Vec3(
                shooterPosNow.x + shooterVelNow.x * fireDelay,
                shooterPosNow.y,
                shooterPosNow.z + shooterVelNow.z * fireDelay
        );
        Vec3 targetPosFire = new Vec3(
                targetPosNow.x + targetVelNow.x * fireDelay,
                targetPosNow.y,
                targetPosNow.z + targetVelNow.z * fireDelay
        );

        Vec3 r = targetPosFire.subtract(shooterPosFire);
        Vec3 targetVelXZ = new Vec3(targetVelNow.x, 0.0, targetVelNow.z);

        Vec3 bestDir = null;
        double bestScore = Double.POSITIVE_INFINITY;

        int nMax = 80;
        for (int n = 2; n <= nMax; n++) {
            Vec3 rh = new Vec3(r.x + targetVelXZ.x * n, 0.0, r.z + targetVelXZ.z * n);
            double rhLen = Math.sqrt(rh.x * rh.x + rh.z * rh.z);
            if (rhLen < 1e-6) {
                continue;
            }

            double dirHx = rh.x / rhLen;
            double dirHz = rh.z / rhLen;

            double sn = geomSum(k, n);
            double tn = triGeomSum(k, n);

            double cosTheta = (rhLen / sn) / s;
            double sinTheta = (r.y + g * tn) / (s * sn);

            if (!Double.isFinite(cosTheta) || !Double.isFinite(sinTheta)) {
                continue;
            }
            if (cosTheta < -1 || cosTheta > 1 || sinTheta < -1 || sinTheta > 1) {
                continue;
            }
            double norm2 = cosTheta * cosTheta + sinTheta * sinTheta;
            if (norm2 > 1.0005) {
                continue;
            }

            Vec3 dir = new Vec3(dirHx * cosTheta, sinTheta, dirHz * cosTheta);
            double l = Math.sqrt(dir.x * dir.x + dir.y * dir.y + dir.z * dir.z);
            if (l < 1e-6) {
                continue;
            }
            dir = new Vec3(dir.x / l, dir.y / l, dir.z / l);

            double err = simulatePathAABBError(
                    shooterPosFire,
                    Vec3.ZERO,
                    dir,
                    targetPosFire,
                    targetVelXZ,
                    n, s, g, k,
                    hx, hy, hz,
                    false
            );

            double score = err + n * 0.002;
            if (score < bestScore) {
                bestScore = score;
                bestDir = dir;
            }
        }

        if (bestDir != null) {
            return shooterPosNow.add(bestDir);
        }

        double d = shooterPosNow.distanceTo(targetPosNow);
        double t = Math.max(d / Math.max(s, 1e-3), 0.05);
        Vec3 lead = targetPosNow.add(targetVelXZ.scale(t));
        return new Vec3(lead.x, lead.y + 0.5 * g * t * t, lead.z);
    }

    private static double simulatePathAABBError(Vec3 shooterPos, Vec3 shooterVel, Vec3 dirUnit,
                                                 Vec3 targetPos0, Vec3 targetVel0, int n,
                                                 double speed, double gProj, double kProj,
                                                 double hx, double hy, double hz, boolean dampedY) {
        Vec3 p = shooterPos;
        Vec3 v = new Vec3(
                dirUnit.x * speed + shooterVel.x,
                dirUnit.y * speed + shooterVel.y,
                dirUnit.z * speed + shooterVel.z
        );

        Vec3 t = targetPos0;
        double tvx = targetVel0.x;
        double tvy = targetVel0.y;
        double tvz = targetVel0.z;

        double minDist = Double.POSITIVE_INFINITY;

        for (int i = 0; i < n; i++) {
            p = p.add(v);
            v = new Vec3(v.x * kProj, v.y * kProj - gProj, v.z * kProj);

            if (dampedY) {
                tvy = tvy * 0.85 - 0.08;
            }
            t = new Vec3(t.x + tvx, t.y + tvy, t.z + tvz);

            double d = distancePointToAABB(p, t, hx, hy, hz);
            if (d < minDist) {
                minDist = d;
            }
        }

        return minDist;
    }

    private static double distancePointToAABB(Vec3 point, Vec3 center, double hx, double hy, double hz) {
        double dx = Math.max(0.0, Math.abs(point.x - center.x) - hx);
        double dy = Math.max(0.0, Math.abs(point.y - center.y) - hy);
        double dz = Math.max(0.0, Math.abs(point.z - center.z) - hz);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double geomSum(double k, int n) {
        if (n <= 0) {
            return 0.0;
        }
        if (Math.abs(1.0 - k) < 1e-9) {
            return n;
        }
        return (1.0 - Math.pow(k, n)) / (1.0 - k);
    }

    private static double triGeomSum(double k, int n) {
        if (n <= 1) {
            return 0.0;
        }
        if (Math.abs(1.0 - k) < 1e-9) {
            return (n - 1) * (n) / 2.0;
        }
        double oneMinusK = 1.0 - k;
        return ((n - 1) / oneMinusK) - (k * (1.0 - Math.pow(k, n - 1)) / (oneMinusK * oneMinusK));
    }
}
