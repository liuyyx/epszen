package shit.zen.epsilon.modules.impl.movement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.epsilon.modules.impl.combat.EpsilonAntiBot;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.RayTraceUtil;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.utils.rotation.RotationHandler;
import shit.zen.utils.rotation.Rotation;

/**
 * Port of Epsilon's Velocity module to Minecraft 1.20.1 / OpenZen.
 *
 * <p>The 26.2 version hooks raw {@code PacketEvent.Receive} on Netty and uses
 * record accessors ({@code id()}, {@code movement()}). On 1.20.1 packets reach
 * {@link ReceivePacketEvent} on the client thread and motion is exposed as raw
 * integers ({@code getXa()}, {@code getYa()}, {@code getZa()}, scaled by 8000),
 * so delays no longer need a cross-thread lock and the knockback maths operates
 * on those integers. Replayed packets are guarded against being captured again,
 * because OpenZen re-dispatches ReceivePacketEvent for direct packet handling.</p>
 */
public class EpsilonVelocity extends Module {

    public static EpsilonVelocity INSTANCE;

    public enum Mode {
        Cancel("Cancel"),
        Reduce("Reduce"),
        Delay("Delay"),
        JumpReset("Jump Reset");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        public String getLabel() {
            return this.label;
        }
    }

    public final ModeSetting mode;
    public final BooleanSetting serverMotion;
    public final BooleanSetting explosion;
    public final BooleanSetting explosionOnlyBlock;
    public final BooleanSetting waterPush;
    public final BooleanSetting entityPush;
    public final BooleanSetting blockPush;
    public final BooleanSetting swingHand;
    public final BooleanSetting jumpReset;
    public final NumberSetting attackCounts;
    public final NumberSetting sprintTicks;
    public final NumberSetting maxDelay;
    public final NumberSetting delayTicks;
    public final NumberSetting jumpResetChance;
    public final BooleanSetting jumpByReceivedHits;
    public final NumberSetting hitsUntilJumpMin;
    public final NumberSetting hitsUntilJumpMax;
    public final BooleanSetting jumpByDelay;
    public final NumberSetting untilJumpMin;
    public final NumberSetting untilJumpMax;

    private volatile long lag;
    private volatile long delayLag;
    private volatile long startDelay;
    public volatile int attackQueue;
    private volatile int sprintQueue;
    public volatile float yaw;
    public volatile boolean delay;
    private volatile boolean jump;
    private volatile int delayTicksRemaining;

    private int jumpResetLimit;
    private int jumpResetHitsNeeded;
    private int jumpResetTicksNeeded;
    private boolean jumpResetFallDamage;

    private boolean redelivering;

    /** Exact rotation instance handed to RotationHandler, for ownership checks. */
    private Rotation submittedRotation;

    private final Queue<Packet<ClientGamePacketListener>> packets = new ArrayDeque<>();
    private final Queue<Packet<ClientGamePacketListener>> delayPackets = new ArrayDeque<>();

    public EpsilonVelocity() {
        super("Velocity", Category.MOVEMENT);
        INSTANCE = this;

        this.mode = new ModeSetting("Mode", "Cancel", "Reduce", "Delay", "Jump Reset") {
            @Override
            public void onChanged(String oldValue, String newValue) {
                if (!Mode.Reduce.label.equals(newValue)) {
                    flush();
                    resetReduceState();
                }
                if (!Mode.Delay.label.equals(newValue)) {
                    flushDelay();
                    resetDelayState();
                }
                if (!Mode.JumpReset.label.equals(newValue)) {
                    resetJumpResetState();
                }
            }
        };

        this.serverMotion = new BooleanSetting("Server Motion", true, () -> is(Mode.Cancel));
        this.explosion = new BooleanSetting("Explosion", true, () -> is(Mode.Cancel));
        this.explosionOnlyBlock = new BooleanSetting("Explosion Only Block", false,
                () -> is(Mode.Cancel) && this.explosion.getValue());
        this.waterPush = new BooleanSetting("No Water Push", true, () -> is(Mode.Cancel));
        this.entityPush = new BooleanSetting("No Entity Push", true, () -> is(Mode.Cancel));
        this.blockPush = new BooleanSetting("No Block Push", true, () -> is(Mode.Cancel));
        this.attackCounts = new NumberSetting("Attack Counts", 1, 1, 5, 1, () -> is(Mode.Reduce));
        this.sprintTicks = new NumberSetting("Sprint Ticks", 3, 1, 5, 1, () -> is(Mode.Reduce));
        this.maxDelay = new NumberSetting("Max Delay", 1000, 0, 1000, 50, () -> is(Mode.Reduce));
        this.swingHand = new BooleanSetting("Swing Hand", false, () -> is(Mode.Reduce));
        this.delayTicks = new NumberSetting("Delay Ticks", 3, 1, 5, 1, () -> is(Mode.Delay));
        this.jumpReset = new BooleanSetting("Jump Reset", false, () -> is(Mode.Delay));

        this.jumpResetChance = new NumberSetting("Jump Reset Chance", 100, 0, 100, 1, () -> is(Mode.JumpReset));
        this.jumpByReceivedHits = new BooleanSetting("Jump By Received Hits", false, () -> is(Mode.JumpReset));
        this.hitsUntilJumpMin = new NumberSetting("Hits Until Jump Min", 2, 0, 10, 1, () -> is(Mode.JumpReset));
        this.hitsUntilJumpMax = new NumberSetting("Hits Until Jump Max", 2, 0, 10, 1, () -> is(Mode.JumpReset));
        this.jumpByDelay = new BooleanSetting("Jump By Delay", true, () -> is(Mode.JumpReset));
        this.untilJumpMin = new NumberSetting("Until Jump Min", 0, 0, 20, 1, () -> is(Mode.JumpReset));
        this.untilJumpMax = new NumberSetting("Until Jump Max", 0, 0, 20, 1, () -> is(Mode.JumpReset));
        this.mode.withDefault("Cancel");
    }

    private boolean is(Mode target) {
        return this.mode.is(target.label);
    }

    public boolean ownsIncomingDelayQueue() {
        return isEnabled() && (is(Mode.Reduce) && this.delay
                || is(Mode.Delay) && this.delayTicksRemaining > 0);
    }

    public boolean blocksBacktrack() {
        return isEnabled() && (is(Mode.Reduce) && (this.delay || this.attackQueue > 0)
                || is(Mode.Delay) && this.delayTicksRemaining > 0);
    }

    public String getInfo() {
        if (is(Mode.Cancel)) {
            return Mode.Cancel.getLabel();
        }
        if (is(Mode.Reduce)) {
            return Mode.Reduce.getLabel()
                    + (this.delay ? " " + (System.currentTimeMillis() - this.startDelay) + "ms" : "");
        }
        if (is(Mode.Delay)) {
            return Mode.Delay.getLabel() + " " + this.delayTicksRemaining + "t";
        }
        // Jump Reset exposes its cooldown counter here; resetting it on a jump is the
        // visible feedback that the knockback-cancelling jump actually fired.
        return Mode.JumpReset.getLabel() + " " + this.jumpResetLimit;
    }

    @Override
    public void onEnable() {
        resetJumpResetState();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        flush();
        flushDelay();
        resetReduceState();
        resetDelayState();
        resetJumpResetState();
        super.onDisable();
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (this.redelivering || !isEnabled() || mc.player == null || mc.level == null) {
            return;
        }

        if (is(Mode.Cancel)) {
            cancelPacket(event);
        } else if (is(Mode.Reduce)) {
            reducePacket(event);
        } else if (is(Mode.Delay)) {
            delayPacket(event);
        }
    }

    private void cancelPacket(ReceivePacketEvent event) {
        Packet<ClientGamePacketListener> packet = event.getPacket();

        if (this.serverMotion.getValue() && packet instanceof ClientboundSetEntityMotionPacket motion
                && motion.getId() == mc.player.getId()) {
            event.setCancelled(true);
            return;
        }

        if (this.explosion.getValue() && packet instanceof ClientboundExplodePacket blast
                && (!this.explosionOnlyBlock.getValue() || isInBlock())) {
            // 1.20.1 has no packet setter on ReceivePacketEvent: drop the original
            // explosion and re-deliver an equivalent one with zero knockback while
            // retaining the block list (getToBlow) for the visual break effect.
            event.setCancelled(true);
            if (mc.getConnection() != null) {
                ClientboundExplodePacket safe = new ClientboundExplodePacket(
                        blast.getX(), blast.getY(), blast.getZ(), blast.getPower(),
                        blast.getToBlow(), null);
                this.redelivering = true;
                try {
                    mc.getConnection().handleExplosion(safe);
                } finally {
                    this.redelivering = false;
                }
            }
        }
    }

    private void reducePacket(ReceivePacketEvent event) {
        Packet<ClientGamePacketListener> packet = event.getPacket();

        if (packet instanceof ClientboundDisconnectPacket) {
            resetReduceState();
            return;
        }

        if (this.delay && (packet instanceof ClientboundSetEntityMotionPacket
                || packet instanceof ClientboundMoveEntityPacket
                || packet instanceof ClientboundTeleportEntityPacket
                || packet instanceof ClientboundPingPacket
                || packet instanceof ClientboundPlayerLookAtPacket
                || packet instanceof ClientboundPlayerPositionPacket)) {
            event.setCancelled(true);
            this.packets.add(packet);
        }

        if (packet instanceof ClientboundPlayerPositionPacket || packet instanceof ClientboundExplodePacket) {
            this.lag = System.currentTimeMillis();
        }

        if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.getId() == mc.player.getId()) {
            long now = System.currentTimeMillis();
            if (now - this.lag >= 100L) {
                boolean knockback = motion.getYa() > 0 && (motion.getXa() != 0 || motion.getZa() != 0);
                if (knockback && !this.delay) {
                    this.delay = true;
                    event.setCancelled(true);
                    this.packets.add(packet);
                    this.startDelay = now;
                }
            }
            this.yaw = Mth.wrapDegrees((float) (Math.toDegrees(
                    Math.atan2(motion.getZa(), motion.getXa())) + 90.0));
        }
    }

    private void delayPacket(ReceivePacketEvent event) {
        Packet<ClientGamePacketListener> packet = event.getPacket();

        if (packet instanceof ClientboundDisconnectPacket) {
            resetDelayState();
            return;
        }

        if (packet instanceof ClientboundPlayerPositionPacket || packet instanceof ClientboundExplodePacket) {
            this.delayLag = System.currentTimeMillis();
        }

        if (this.delayTicksRemaining > 0) {
            event.setCancelled(true);
            this.delayPackets.add(packet);
            return;
        }

        if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.getId() == mc.player.getId()
                && System.currentTimeMillis() - this.delayLag >= 100L) {
            boolean knockback = motion.getYa() > 0 && (motion.getXa() != 0 || motion.getZa() != 0);
            if (knockback) {
                this.delayTicksRemaining = this.delayTicks.getValue().intValue();
            }
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null || !is(Mode.Reduce)) {
            return;
        }

        long now = System.currentTimeMillis();
        if (this.delay && (mc.player.onGround() || now - this.lag < 100L
                || now - this.startDelay >= this.maxDelay.getValue().longValue()) && flush()) {
            if (now - this.lag >= 100L) {
                this.attackQueue = this.attackCounts.getValue().intValue();
                this.sprintQueue = this.sprintTicks.getValue().intValue();
            }
        }
    }

    /** Mirrors Epsilon's highest-priority managed rotation: submit the knockback
     *  yaw to the same RotationHandler that drives SilentAim's server view. */
    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null || !is(Mode.Reduce)) {
            return;
        }
        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        if (this.sprintQueue >= 1 && (killAura == null || killAura.target == null)
                && (scaffold == null || !scaffold.isEnabled())) {
            Rotation rotation = new Rotation(this.yaw, RotationManager.INSTANCE.getPitch());
            RotationHandler.setTargetRotation(rotation);
            RotationHandler.isRotating = true;
            this.submittedRotation = rotation;
        } else {
            releaseSubmittedRotation();
        }
    }

    @EventTarget(value = EventPriority.LOW)
    public void onGameTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        if (is(Mode.Delay) && this.delayTicksRemaining > 0 && --this.delayTicksRemaining == 0) {
            handlePackets(drain(this.delayPackets));
        }

        if (!is(Mode.Reduce) || this.attackQueue < 1) {
            return;
        }

        Player attacker = getAttacker();
        if (attacker != null) {
            mc.gameMode.attack(mc.player, attacker);
            if (this.swingHand.getValue()) {
                mc.player.swing(InteractionHand.MAIN_HAND);
            } else if (mc.getConnection() != null) {
                mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
            }
        }
        this.attackQueue--;
    }

    @EventTarget(value = EventPriority.LOW)
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        if (is(Mode.Delay) && this.jumpReset.getValue() && mc.player.onGround() && mc.player.hurtTime == 9) {
            // KeyboardInputPatch maps StrafeEvent.sprinting onto Input.jumping.
            event.setSprinting(true);
        }

        if (!is(Mode.Reduce)) {
            return;
        }

        long now = System.currentTimeMillis();
        if (this.delay && mc.player.fallDistance == 0 && getAttacker() != null && now - this.lag >= 100L) {
            event.setForward(1.0f);
            event.setStrafe(0.0f);
        }

        if (this.jump && mc.player.onGround()) {
            if (now - this.lag >= 100L) {
                event.setSprinting(true);
                event.setForward(1.0f);
                event.setStrafe(0.0f);
            }
            this.jump = false;
        }

        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        if (this.sprintQueue-- >= 1 && (killAura == null || killAura.target == null)
                && (scaffold == null || !scaffold.isEnabled()) && now - this.lag >= 100L) {
            event.setForward(1.0f);
            event.setStrafe(0.0f);
        }
    }

    /**
     * Purely vertical downward motion is fall damage: jumping on that tick cannot
     * reduce knockback, so remember it until the next motion update.
     */
    @EventTarget(value = EventPriority.HIGH)
    public void onJumpResetPacket(ReceivePacketEvent event) {
        if (!isEnabled() || !is(Mode.JumpReset) || mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundSetEntityMotionPacket motion
                && motion.getId() == mc.player.getId()) {
            this.jumpResetFallDamage = motion.getXa() == 0 && motion.getZa() == 0 && motion.getYa() < 0;
        }
    }

    /** JumpReset: jump on the hurt tick to cancel part of the server knockback. */
    @EventTarget
    public void onJumpResetStrafe(StrafeEvent event) {
        if (!is(Mode.JumpReset) || mc.player == null || mc.level == null) {
            return;
        }

        if (mc.player.hurtTime != 9 || !mc.player.onGround() || !mc.player.isSprinting()
                || this.jumpResetFallDamage || !jumpResetCooldownOver()
                || ThreadLocalRandom.current().nextInt(100) >= this.jumpResetChance.getValue().intValue()) {
            jumpResetUpdateLimit();
            return;
        }

        event.setSprinting(true);
        this.jumpResetLimit = 0;
        jumpResetRollNeeds();
    }

    private boolean flush() {
        if (!this.delay) {
            return false;
        }
        this.delay = false;
        handlePackets(drain(this.packets));
        this.jump = true;
        return true;
    }

    private void flushDelay() {
        this.delayTicksRemaining = 0;
        handlePackets(drain(this.delayPackets));
    }

    private void resetReduceState() {
        this.delay = false;
        this.packets.clear();
        this.lag = 0L;
        this.startDelay = 0L;
        this.attackQueue = 0;
        this.sprintQueue = 0;
        this.jump = false;
        this.yaw = 0.0f;
        releaseSubmittedRotation();
    }

    private void resetDelayState() {
        this.delayTicksRemaining = 0;
        this.delayPackets.clear();
        this.delayLag = 0L;
    }

    private void resetJumpResetState() {
        this.jumpResetLimit = 0;
        this.jumpResetFallDamage = false;
        jumpResetRollNeeds();
    }

    private void jumpResetRollNeeds() {
        this.jumpResetHitsNeeded = randomBetween(this.hitsUntilJumpMin.getValue().intValue(),
                this.hitsUntilJumpMax.getValue().intValue());
        this.jumpResetTicksNeeded = randomBetween(this.untilJumpMin.getValue().intValue(),
                this.untilJumpMax.getValue().intValue());
    }

    private boolean jumpResetCooldownOver() {
        if (this.jumpByReceivedHits.getValue()) {
            return this.jumpResetLimit >= this.jumpResetHitsNeeded;
        }
        if (this.jumpByDelay.getValue()) {
            return this.jumpResetLimit >= this.jumpResetTicksNeeded;
        }
        return true;
    }

    private void jumpResetUpdateLimit() {
        if (this.jumpByReceivedHits.getValue()) {
            if (mc.player.hurtTime == 9) {
                this.jumpResetLimit++;
            }
            return;
        }
        this.jumpResetLimit++;
    }

    private static int randomBetween(int first, int second) {
        int min = Math.min(first, second);
        int max = Math.max(first, second);
        return min == max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private static <T> List<T> drain(Queue<T> queue) {
        List<T> drained = new ArrayList<>(queue.size());
        T entry;
        while ((entry = queue.poll()) != null) {
            drained.add(entry);
        }
        return drained;
    }

    private void handlePackets(List<Packet<ClientGamePacketListener>> pending) {
        if (pending.isEmpty() || mc.getConnection() == null) {
            return;
        }
        this.redelivering = true;
        try {
            for (Packet<ClientGamePacketListener> packet : pending) {
                packet.handle(mc.getConnection());
            }
        } catch (RuntimeException exception) {
            logger.error("Failed to deliver delayed Velocity packet", exception);
        } finally {
            this.redelivering = false;
        }
    }

    /** Epsilon's RotationManager.getHitResult() is expressed with the same
     *  server-view rotation RayTraceUtil uses for SilentAim's redirected attack. */
    private Player getAttacker() {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        double range = mc.gameMode != null ? mc.gameMode.getPickRange() : 3.0;
        Rotation view = ownsSubmittedRotation()
                ? new Rotation(RotationManager.INSTANCE.getYaw(), RotationManager.INSTANCE.getPitch())
                : new Rotation(this.yaw, RotationManager.INSTANCE.getPitch());
        HitResult result = RayTraceUtil.rayTraceForEntity(view, range, 0.0f, mc.player, null, false);
        Player attacker = asPlayer(result);
        if (attacker != null) {
            return attacker;
        }
        return asPlayer(mc.hitResult);
    }

    private boolean ownsSubmittedRotation() {
        return this.submittedRotation != null && RotationHandler.targetRotation == this.submittedRotation;
    }

    private void releaseSubmittedRotation() {
        if (ownsSubmittedRotation()) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        this.submittedRotation = null;
    }

    private Player asPlayer(HitResult result) {
        if (result instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof Player player
                && player != mc.player && player.isAlive()
                && (EpsilonAntiBot.INSTANCE == null || !EpsilonAntiBot.INSTANCE.isBot(player))) {
            return player;
        }
        return null;
    }

    /** {@code PlayerUtils.isInBlock()} rewritten for the 1.20.1 block-state API. */
    private boolean isInBlock() {
        if (mc.player == null || mc.level == null) {
            return false;
        }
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
                    if (mc.level.getBlockState(pos).isSolidRender(mc.level, pos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
