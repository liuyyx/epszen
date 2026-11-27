package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.PreTickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.game.MovementUtil;

public class EpsilonSpeed extends Module {

    public static EpsilonSpeed INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode", "Strafe", "StrafeStrict", "Grim").withDefault("Strafe");
    private final NumberSetting collideSpeed = new NumberSetting("CollideSpeed", 0.08, 0, 0.08, 0.01,
            () -> this.mode.is("Grim"));
    private final BooleanSetting strict = new BooleanSetting("Strict", true, () -> this.mode.is("Grim"));
    private final BooleanSetting boat = new BooleanSetting("BoatLongJump", true, () -> this.mode.is("Grim"));
    private final NumberSetting boatExpand = new NumberSetting("BoatExpand", 0.2, 0, 1, 0.01,
            () -> this.mode.is("Grim"));
    private final NumberSetting boatSpeed = new NumberSetting("BoatSpeed", 0.2, -2, 2, 0.01,
            () -> this.mode.is("Grim"));
    private final NumberSetting boatJump = new NumberSetting("BoatJump", 0.2, 0, 2, 0.01,
            () -> this.mode.is("Grim"));

    private final BooleanSetting inWater = new BooleanSetting("InWater", false, () -> !this.mode.is("Grim"));
    private final BooleanSetting inBlock = new BooleanSetting("InBlock", false, () -> !this.mode.is("Grim"));
    private final BooleanSetting airStop = new BooleanSetting("AirStop", true, () -> !this.mode.is("Grim"));
    private final NumberSetting lagTime = new NumberSetting("LagTime", 500, 0, 1000, 1,
            () -> !this.mode.is("Grim"));

    private final BooleanSetting jump = new BooleanSetting("Jump", true, () -> this.mode.is("Strafe"));
    private final NumberSetting strafeSpeed = new NumberSetting("Speed", 0.2873, 0, 1.0, 0.0001,
            () -> this.mode.is("Strafe"));
    private final BooleanSetting explosions = new BooleanSetting("ExplosionsBoost", false,
            () -> this.mode.is("Strafe"));
    private final BooleanSetting velocity = new BooleanSetting("VelocityBoost", true,
            () -> this.mode.is("Strafe"));
    private final NumberSetting multiplier = new NumberSetting("H-Factor", 1.0, 0.0, 5.0, 0.01,
            () -> this.mode.is("Strafe"));
    private final NumberSetting vertical = new NumberSetting("V-Factor", 1.0, 0.0, 5.0, 0.01,
            () -> this.mode.is("Strafe"));
    private final NumberSetting coolDown = new NumberSetting("Cooldown", 1000, 0, 5000, 1,
            () -> this.mode.is("Strafe"));
    private final BooleanSetting slow = new BooleanSetting("Slowness", false, () -> this.mode.is("Strafe"));

    private boolean stop;
    private double speed;
    private double distance;
    /** Single-tick acceleration from a velocity/explosion packet; consumed after the state machine recomputes speed. */
    private double pendingBoost;
    /** Raw horizontal speed of the last velocity/explosion packet, independent of computed deltas. */
    private double lastPacketSpeed;

    private int strictTicks;
    private int strafe = 4;
    private int stage;
    private double lastExp;
    private boolean boost;
    private int lastMovementTick = -1;

    private final Timer expTimer = new Timer();
    private final Timer lagTimer = new Timer();

    public EpsilonSpeed() {
        super("Speed", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (mc.player != null) {
            this.speed = getSpeed(false);
            this.distance = getDistance2D();
        }
        this.stage = 4;
    }

    @Override
    public void onDisable() {
        this.stop = false;
        this.speed = 0.0;
        this.distance = 0.0;
        this.pendingBoost = 0.0;
        this.lastPacketSpeed = 0.0;
        this.strictTicks = 0;
        this.strafe = 4;
        this.stage = 4;
        this.lastExp = 0.0;
        this.boost = false;
        this.lastMovementTick = -1;
        this.expTimer.reset();
        this.lagTimer.reset();
        super.onDisable();
    }

    @EventTarget(value = EventPriority.HIGH)
    public void onPacket(PacketEvent event) {
        if (!event.isIncoming() || mc.player == null || mc.level == null) return;
        // Packet callbacks may run on the netty thread; player motion and the state below are client-thread state.
        if (!mc.isSameThread()) {
            mc.execute(() -> {
                if (isEnabled()) {
                    handleIncomingPacket(event);
                }
            });
            return;
        }
        handleIncomingPacket(event);
    }

    private void handleIncomingPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) return;
        Packet<?> packet = event.getPacket();

        if (this.mode.is("Strafe")) {
            if (packet instanceof ClientboundSetEntityMotionPacket motion
                    && motion.getId() == mc.player.getId() && this.velocity.getValue()) {
                Vec3 packetMovement = new Vec3(motion.getXa() / 8000.0, motion.getYa() / 8000.0, motion.getZa() / 8000.0);
                applyPacketSpeed(Math.hypot(packetMovement.x, packetMovement.z));
            } else if (packet instanceof ClientboundExplodePacket explosion) {
                if (this.explosions.getValue()) {
                    Vec3 center = new Vec3(explosion.getX(), explosion.getY(), explosion.getZ());
                    if (mc.player.position().distanceTo(center) < 15) {
                        Vec3 knockback = new Vec3(explosion.getKnockbackX(), explosion.getKnockbackY(),
                                explosion.getKnockbackZ());
                        applyPacketSpeed(Math.hypot(knockback.x, knockback.z));
                    }
                }
            }
        }
        // 1.20.1 carries server-side rotation corrections inside the position packet.
        if (packet instanceof ClientboundPlayerPositionPacket) {
            this.lagTimer.reset();
            resetStrafe();
        }
    }

    /**
     * Applies a single velocity/explosion packet. lastPacketSpeed always stores the raw
     * observed speed, so a previously computed delta can never become the next baseline.
     */
    private void applyPacketSpeed(double packetSpeed) {
        if (!this.expTimer.hasPassedOrEqual(this.coolDown.getValue().longValue())) {
            // Inside the cooldown window: drop the packet without touching lastExp or
            // pendingBoost, otherwise the next packet is measured against a delta.
            return;
        }
        this.lastExp = packetSpeed - this.lastPacketSpeed;
        this.lastPacketSpeed = packetSpeed;
        if (this.lastExp > 0) {
            this.expTimer.reset();
            this.pendingBoost += this.lastExp * this.multiplier.getValue().doubleValue();
            if (mc.player.getDeltaMovement().y > 0 && this.vertical.getValue().doubleValue() != 0) {
                setMotionY(mc.player.getDeltaMovement().y * this.vertical.getValue().doubleValue());
            }
        }
    }

    /** PreTickEvent fires after vanilla input acceleration and before the player actually moves. */
    @EventTarget
    public void onPreTick(PreTickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (this.lastMovementTick == mc.player.tickCount) return;
        this.lastMovementTick = mc.player.tickCount;

        if (this.mode.is("Grim")) {
            applyGrimCollision();
            return;
        }
        applyStrafe();
    }

    /** Mirrors the source's post-player-tick distance sample. */
    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (mc.player != null && mc.level != null) {
            this.distance = getDistance2D();
        }
    }

    private void applyGrimCollision() {
        if (!MovementUtil.isInputActive()) return;

        int collisions = 0;
        AABB box = this.strict.getValue() ? mc.player.getBoundingBox()
                : mc.player.getBoundingBox().inflate(1.0);

        for (Entity entity : mc.level.entitiesForRendering()) {
            AABB entityBox = entity.getBoundingBox();
            if (this.boat.getValue() && mc.player.onGround() && entity instanceof Boat
                    && box.intersects(entityBox.inflate(this.boatExpand.getValue().doubleValue()))) {
                double yaw = Math.toRadians(getSprintYaw(RotationManager.INSTANCE.getYaw()));
                double boost = this.boatSpeed.getValue().doubleValue();
                mc.player.setDeltaMovement(-Math.sin(yaw) * boost, this.boatJump.getValue().doubleValue(),
                        Math.cos(yaw) * boost);
                return;
            } else if (entity != mc.player && entity instanceof LivingEntity && !(entity instanceof ArmorStand)
                    && box.intersects(entityBox)) {
                collisions++;
            }
        }

        double yaw = Math.toRadians(getSprintYaw(RotationManager.INSTANCE.getYaw()));
        double boost = this.collideSpeed.getValue().doubleValue() * collisions;
        mc.player.push(-Math.sin(yaw) * boost, 0.0, Math.cos(yaw) * boost);
    }

    private void applyStrafe() {
        boolean moving = MovementUtil.isInputActive();
        if (!moving && this.airStop.getValue() && !this.mode.is("Grim")) {
            mc.player.setDeltaMovement(0.0, mc.player.getDeltaMovement().y, 0.0);
        }
        if (!this.inWater.getValue() && (mc.player.isUnderWater() || mc.player.isInWater() || mc.player.isInLava())
                || mc.player.isPassenger()
                || mc.player.onClimbable()
                || !this.inBlock.getValue() && isInBlock()
                || mc.player.getAbilities().flying
                || mc.player.isFallFlying()
                || !moving) {
            resetStrafe();
            this.stop = true;
            return;
        }

        if (this.mode.is("Strafe")) {
            applyStrafeNormal();
            return;
        }
        applyStrafeStrict();
    }

    /** Overwriting the delta movement here is 1.20.1's equivalent of cancelling the source MoveEvent. */
    private void applyStrafeNormal() {
        if (this.stop) {
            this.stop = false;
            return;
        }
        if (!this.lagTimer.hasPassedOrEqual(this.lagTime.getValue().longValue())) return;

        if (this.stage == 1) {
            this.speed = 1.35 * getSpeed(this.slow.getValue(), this.strafeSpeed.getValue().doubleValue()) - 0.01;
        } else if (this.stage == 2 && mc.player.onGround()
                && (mc.options.keyJump.isDown() || this.jump.getValue())) {
            double yMotion = 0.3999 + getJumpSpeed();
            setMotionY(yMotion);
            this.speed = this.speed * (this.boost ? 1.6835 : 1.395);
        } else if (this.stage == 3) {
            this.speed = this.distance - 0.66
                    * (this.distance - getSpeed(this.slow.getValue(), this.strafeSpeed.getValue().doubleValue()));
            this.boost = !this.boost;
        } else {
            if ((canCollide(null, mc.player.getBoundingBox().move(0.0, mc.player.getDeltaMovement().y, 0.0))
                    || mc.player.minorHorizontalCollision) && this.stage > 0) {
                this.stage = 1;
            }
            this.speed = this.distance - this.distance / 159.0;
        }

        this.speed = Math.min(this.speed, 10);
        this.speed = Math.max(this.speed, getSpeed(this.slow.getValue(), this.strafeSpeed.getValue().doubleValue()));
        this.speed += this.pendingBoost;
        this.pendingBoost = 0;

        Vec2 moveVector = mc.player.input.getMoveVector();
        double forward = moveVector.y;
        double strafe = moveVector.x;
        double moveYaw = yaw;
        double motionX = (forward * this.speed * -Math.sin(Math.toRadians(moveYaw))
                + strafe * this.speed * Math.cos(Math.toRadians(moveYaw))) * 0.99;
        double motionZ = (forward * this.speed * Math.cos(Math.toRadians(moveYaw))
                - strafe * this.speed * -Math.sin(Math.toRadians(moveYaw))) * 0.99;
        if (forward == 0.0 && strafe == 0.0) {
            motionX = 0.0;
            motionZ = 0.0;
        }
        mc.player.setDeltaMovement(motionX, mc.player.getDeltaMovement().y, motionZ);

        this.stage++;
    }

    private void applyStrafeStrict() {
        if (!this.lagTimer.hasPassedOrEqual(this.lagTime.getValue().longValue())) return;

        MobEffectInstance speedEffectInstance = mc.player.getEffect(MobEffects.MOVEMENT_SPEED);
        double speedEffect = 1.0;
        if (speedEffectInstance != null) {
            speedEffect = 1 + (0.2 * (speedEffectInstance.getAmplifier() + 1));
        }
        MobEffectInstance slowEffectInstance = mc.player.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        double slowEffect = 1.0;
        if (slowEffectInstance != null) {
            // Vanilla slowness subtracts 0.15 per amplifier instead of using the speed effect formula.
            slowEffect = Math.max(1.0E-3, 1.0 - 0.15 * (slowEffectInstance.getAmplifier() + 1));
        }
        final double base = 0.2873 * speedEffect / slowEffect;

        float jumpEffect = 0.0f;
        MobEffectInstance jumpEffectInstance = mc.player.getEffect(MobEffects.JUMP);
        if (jumpEffectInstance != null) {
            jumpEffect += (jumpEffectInstance.getAmplifier() + 1) * 0.1f;
        }

        if (this.strafe == 1) {
            this.speed = 1.35 * base - 0.01;
        } else if (this.strafe == 2) {
            if (mc.player.input.jumping || !mc.player.onGround()) return;
            float jump = 0.3999999463558197f + jumpEffect;
            setMotionY(jump);
            this.speed *= 2.149;
        } else if (this.strafe == 3) {
            double moveSpeed = 0.66 * (this.distance - base);
            this.speed = this.distance - moveSpeed;
        } else {
            if ((!mc.level.noCollision(mc.player,
                    mc.player.getBoundingBox().move(0.0, mc.player.getDeltaMovement().y, 0.0))
                    || mc.player.verticalCollision) && this.strafe > 0) {
                this.strafe = 1;
            }
            this.speed = this.distance - this.distance / 159.0;
        }

        this.strictTicks++;
        this.speed = Math.max(this.speed, base);
        double baseMax = 0.465 * speedEffect / slowEffect;
        double baseMin = 0.44 * speedEffect / slowEffect;
        this.speed = Math.min(this.speed, this.strictTicks > 25 ? baseMax : baseMin);
        if (this.strictTicks > 50) {
            this.strictTicks = 0;
        }
        this.speed += this.pendingBoost;
        this.pendingBoost = 0;

        Vec2 motion = handleStrafeMotion((float) this.speed);
        mc.player.setDeltaMovement(motion.x, mc.player.getDeltaMovement().y, motion.y);
        this.strafe++;
    }

    private Vec2 handleStrafeMotion(final float speed) {
        Vec2 moveVector = mc.player.input.getMoveVector();
        float forward = moveVector.y;
        float strafe = moveVector.x;
        // Fixed-tick physics: use the server/aim yaw directly, without render interpolation.
        float moveYaw = yaw;
        if (forward == 0.0f && strafe == 0.0f) {
            return Vec2.ZERO;
        }
        float rx = (float) Math.cos(Math.toRadians(moveYaw));
        float rz = (float) -Math.sin(Math.toRadians(moveYaw));
        return new Vec2((forward * speed * rz) + (strafe * speed * rx),
                (forward * speed * rx) - (strafe * speed * rz));
    }

    private double getSpeed(boolean slowness) {
        return getSpeed(slowness, 0.2873);
    }

    private double getSpeed(boolean slowness, double defaultSpeed) {
        if (mc.player.hasEffect(MobEffects.MOVEMENT_SPEED)) {
            int amplifier = mc.player.getEffect(MobEffects.MOVEMENT_SPEED).getAmplifier();
            defaultSpeed *= 1.0 + 0.2 * (amplifier + 1);
        }

        if (slowness && mc.player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) {
            int amplifier = mc.player.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier();
            defaultSpeed *= Math.max(0.0, 1.0 - 0.15 * (amplifier + 1));
        }

        if (mc.player.isCrouching()) {
            defaultSpeed /= 5;
        }
        return defaultSpeed;
    }

    private double getJumpSpeed() {
        double defaultSpeed = 0.0;
        MobEffectInstance jumpEffect = mc.player.getEffect(MobEffects.JUMP);
        if (jumpEffect != null) {
            defaultSpeed += (jumpEffect.getAmplifier() + 1) * 0.1;
        }
        return defaultSpeed;
    }

    private boolean canCollide(Entity entity, AABB box) {
        return mc.level.getBlockCollisions(entity, box).iterator().hasNext();
    }

    private void setMotionY(double y) {
        Vec3 movement = mc.player.getDeltaMovement();
        mc.player.setDeltaMovement(movement.x, y, movement.z);
    }

    private double getDistance2D() {
        double xDist = mc.player.getX() - mc.player.xo;
        double zDist = mc.player.getZ() - mc.player.zo;
        return Math.sqrt(xDist * xDist + zDist * zDist);
    }

    private boolean isInBlock() {
        AABB box = mc.player.getBoundingBox().deflate(1.0E-6);
        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY);
        int minZ = Mth.floor(box.minZ);
        int maxX = Mth.floor(box.maxX);
        int maxY = Mth.floor(box.maxY);
        int maxZ = Mth.floor(box.maxZ);

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    pos.set(x, y, z);
                    if (mc.level.getBlockState(pos).isSolidRender(mc.level, pos)) return true;
                }
            }
        }
        return false;
    }

    private float getSprintYaw(float playerYaw) {
        float yaw = playerYaw;
        if (mc.options.keyUp.isDown() && !mc.options.keyDown.isDown()) {
            if (mc.options.keyLeft.isDown() && !mc.options.keyRight.isDown()) {
                yaw -= 45f;
            } else if (mc.options.keyRight.isDown() && !mc.options.keyLeft.isDown()) {
                yaw += 45f;
            }
        } else if (mc.options.keyDown.isDown() && !mc.options.keyUp.isDown()) {
            yaw += 180f;
            if (mc.options.keyLeft.isDown() && !mc.options.keyRight.isDown()) {
                yaw += 45f;
            } else if (mc.options.keyRight.isDown() && !mc.options.keyLeft.isDown()) {
                yaw -= 45f;
            }
        } else if (mc.options.keyLeft.isDown() && !mc.options.keyRight.isDown()) {
            yaw -= 90f;
        } else if (mc.options.keyRight.isDown() && !mc.options.keyLeft.isDown()) {
            yaw += 90f;
        }
        return Mth.wrapDegrees(yaw);
    }

    private void resetStrafe() {
        this.stage = 4;
        this.strafe = 4;
        this.strictTicks = 0;
        this.speed = 0.0;
        this.distance = 0.0;
        this.boost = false;
        this.pendingBoost = 0.0;
        this.lastExp = 0.0;
        this.stop = false;
        this.expTimer.reset();
    }
}
