package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.PacketUtil;

/**
 * 1.20.1 port of Epsilon's Elytra Grim Accelerate.
 *
 * <p>During gliding the real movement packet for the current tick is dropped,
 * the local position is rolled back to the tick start and an impossible packet
 * (Y offset or out-of-world-border X/Z) forces Grim to set the player back.
 * The set-back teleport carries the accumulated velocity while the rollback
 * keeps the player in place, so speed builds up each round.</p>
 *
 * <p>API mapping: Epsilon's SendPositionEvent maps to the pre phase of
 * {@link MotionEvent}, which OpenZen fires from {@code LocalPlayer.sendPosition};
 * its fields are written straight into the outgoing packet. AfterSendPositionEvent
 * maps to the post phase of the same event. Outgoing packets are cancelled via
 * {@link PacketEvent} (outgoing is reported by {@link PacketEvent#isIncomingRaw()})
 * because MotionEvent cancellation is not honoured on 1.20.1. The fake packet
 * goes out through {@link PacketUtil#sendQueued}, the equivalent of Epsilon's
 * no-event packet send. 1.20.1's PosRot packet has no horizontalCollision field,
 * so that value is not transmitted.</p>
 */
public class EpsilonElytraGrimAccelerate extends Module {

    private static final String MODE_SIMULATION = "Simulation";
    private static final String MODE_CRASH_PACKETS = "CrashPackets";

    /** Y offsets used in rotation to avoid a constant position drift. */
    private static final double[] SIMULATION_Y_OFFSETS = {2.5D, 5.0D, 7.5D};

    /** Grim clamps coordinates above 3.0E7, so a larger value reliably triggers a setback. */
    private static final double BORDER_COORDINATE = 3.9999999E7D;

    /** Older servers amplify local speed through their velocity packets. */
    private static final double LEGACY_VELOCITY_THRESHOLD = 3.8D;

    /** Minimum squared distance for a sent position to count as real movement. */
    private static final double POSITION_EPSILON = 1.0E-7D;

    public static EpsilonElytraGrimAccelerate INSTANCE;

    private final ModeSetting mode = new ModeSetting(
            "Mode", MODE_SIMULATION, MODE_CRASH_PACKETS).withDefault(MODE_SIMULATION);
    private final NumberSetting maxAccelerateVelocity = new NumberSetting(
            "Max Accelerate Velocity", 6.0D, 0.0D, 100.0D, 0.5D);
    private final NumberSetting setbackWait = new NumberSetting(
            "Setback Wait", 20.0D, 1.0D, 100.0D, 1.0D);
    private final BooleanSetting fixOldVersionVelocity = new BooleanSetting(
            "Fix Old Version Velocity", false);
    private final BooleanSetting fixKickFromLag = new BooleanSetting(
            "Fix Kick From Lag", true);

    private double tickStartX;
    private double tickStartY;
    private double tickStartZ;

    private double lastSentX;
    private double lastSentY;
    private double lastSentZ;
    private boolean hasSentPosition;

    /** Movement last sent to the server, used as the server-side speed estimate. */
    private Vec3 lastKnownMovementSpeed = Vec3.ZERO;

    private boolean currentTryWorking;
    private boolean suppressPositionPacket;

    private ServerboundMovePlayerPacket pendingSetBackPacket;

    /** Tick of the last fake packet; a teleport acknowledgement resets it. */
    private int lastSetBackPacketTick;

    public EpsilonElytraGrimAccelerate() {
        super("Elytra Grim Acc", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        pendingSetBackPacket = null;
        currentTryWorking = false;
        suppressPositionPacket = false;
        lastSetBackPacketTick = 0;
        lastKnownMovementSpeed = Vec3.ZERO;
        hasSentPosition = false;
        if (!nullCheck()) {
            hasSentPosition = true;
            lastSentX = mc.player.getX();
            lastSentY = mc.player.getY();
            lastSentZ = mc.player.getZ();
        }
    }

    @Override
    public void onDisable() {
        pendingSetBackPacket = null;
        currentTryWorking = false;
        suppressPositionPacket = false;
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (nullCheck()) {
            return;
        }
        suppressPositionPacket = false;
        tickStartX = mc.player.getX();
        tickStartY = mc.player.getY();
        tickStartZ = mc.player.getZ();

        // With an amplified legacy velocity, taking over movement would keep growing it.
        boolean legacyVelocity = fixOldVersionVelocity.getValue()
                && isLegacyVelocity(lastKnownMovementSpeed);
        currentTryWorking = isEnabled()
                && !legacyVelocity
                && mc.player.isFallFlying()
                && !mc.player.onGround()
                && !isFireworkBoosted();
    }

    @EventTarget(value = EventPriority.LOW)
    public void onMotion(MotionEvent event) {
        if (nullCheck()) {
            return;
        }
        if (event.isPre()) {
            if (!currentTryWorking || !isSpeedAllowed()) {
                trackSentPosition(event.getX(), event.getY(), event.getZ());
                return;
            }

            double moveX = mc.player.getX() - tickStartX;
            double moveZ = mc.player.getZ() - tickStartZ;
            // The local position stays at the server's last accepted position so the
            // setback does not drag the player; velocity is preserved.
            mc.player.setPos(tickStartX, tickStartY, tickStartZ);
            event.setX(tickStartX);
            event.setY(tickStartY);
            event.setZ(tickStartZ);
            suppressPositionPacket = true;

            if (pendingSetBackPacket != null) {
                // Never emit two fake packets for the same position update.
                pendingSetBackPacket = null;
            } else {
                pendingSetBackPacket = createSetBackPacket(moveX, moveZ);
            }
            return;
        }

        ServerboundMovePlayerPacket packet = pendingSetBackPacket;
        pendingSetBackPacket = null;
        suppressPositionPacket = false;
        if (packet == null || nullCheck()) {
            return;
        }
        PacketUtil.sendQueued(packet);
        lastSetBackPacketTick = mc.player.tickCount;
    }

    @EventTarget(value = EventPriority.LOW)
    public void onPacket(PacketEvent event) {
        if (nullCheck()) {
            return;
        }
        if (event.isIncomingRaw()) {
            if (event.getPacket() instanceof ServerboundAcceptTeleportationPacket) {
                // The client accepted the setback, prediction checks are active again.
                lastSetBackPacketTick = 0;
            }
            if (suppressPositionPacket && event.getPacket() instanceof ServerboundMovePlayerPacket) {
                event.setCancelled(true);
            }
            return;
        }
        if (event.getPacket() instanceof ClientboundPlayerPositionPacket) {
            // A server teleport rewrites the client position; the next delta is not speed.
            hasSentPosition = false;
        }
    }

    private boolean isSpeedAllowed() {
        return lastKnownMovementSpeed.length() <= maxAccelerateVelocity.getValue().doubleValue();
    }

    /** Records positions actually sent to the server as the server-side speed. */
    private void trackSentPosition(double x, double y, double z) {
        if (!hasSentPosition) {
            hasSentPosition = true;
            lastSentX = x;
            lastSentY = y;
            lastSentZ = z;
            return;
        }

        Vec3 delta = new Vec3(x - lastSentX, y - lastSentY, z - lastSentZ);
        lastSentX = x;
        lastSentY = y;
        lastSentZ = z;
        if (delta.lengthSqr() > POSITION_EPSILON) {
            lastKnownMovementSpeed = delta;
        }
    }

    /** Builds the fake packet from the rolled-back local position. */
    private ServerboundMovePlayerPacket createSetBackPacket(double moveX, double moveZ) {
        if (fixKickFromLag.getValue()) {
            // Unloaded chunks make the server ignore movement; a fake packet gets a kick.
            if (isFacingUnloadedChunk(moveX, moveZ)) {
                return null;
            }
            if (mc.player.tickCount < lastSetBackPacketTick + setbackWait.getValue().intValue()) {
                return null;
            }
        }

        int offsetIndex = Math.floorMod(mc.player.tickCount, SIMULATION_Y_OFFSETS.length);
        double y = mc.player.getY() + SIMULATION_Y_OFFSETS[offsetIndex];
        float yRot = mc.player.getYRot();
        float xRot = mc.player.getXRot();
        boolean onGround = mc.player.onGround();

        if (mode.is(MODE_CRASH_PACKETS)) {
            return new ServerboundMovePlayerPacket.PosRot(
                    BORDER_COORDINATE, y, BORDER_COORDINATE, yRot, xRot, onGround);
        }
        return new ServerboundMovePlayerPacket.PosRot(
                mc.player.getX(), y, mc.player.getZ(), yRot, xRot, onGround);
    }

    /** Whether the next chunks in the movement direction are loaded. */
    private boolean isFacingUnloadedChunk(double moveX, double moveZ) {
        double directionX = moveX;
        double directionZ = moveZ;
        if (Math.abs(directionX) < 1.0E-3D && Math.abs(directionZ) < 1.0E-3D) {
            Vec3 velocity = mc.player.getDeltaMovement();
            directionX = velocity.x;
            directionZ = velocity.z;
        }

        int signX = (int) Math.signum(directionX);
        int signZ = (int) Math.signum(directionZ);
        if (signX == 0 && signZ == 0) {
            return false;
        }

        int chunkX = SectionPos.blockToSectionCoord(mc.player.getX());
        int chunkZ = SectionPos.blockToSectionCoord(mc.player.getZ());
        for (int x = 0; x <= 1; x++) {
            for (int z = 0; z <= 1; z++) {
                if (!mc.level.hasChunk(chunkX + x * signX, chunkZ + z * signZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Firework propulsion produces legal movement, so another module owns that case. */
    private boolean isFireworkBoosted() {
        AABB box = mc.player.getBoundingBox().inflate(1.0D);
        for (FireworkRocketEntity rocket : mc.level.getEntitiesOfClass(FireworkRocketEntity.class, box)) {
            if (rocket.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private boolean isLegacyVelocity(Vec3 velocity) {
        return Math.abs(velocity.x) >= LEGACY_VELOCITY_THRESHOLD
                || Math.abs(velocity.z) >= LEGACY_VELOCITY_THRESHOLD;
    }

    private boolean nullCheck() {
        return mc == null || mc.player == null || mc.level == null;
    }
}
