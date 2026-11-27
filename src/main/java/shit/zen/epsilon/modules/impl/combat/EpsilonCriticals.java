package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.modules.impl.movement.EpsilonVelocity;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.utils.misc.PacketUtil;

/**
 * Port of Epsilon's Criticals module.
 *
 * <p>Epsilon kept the player in a fall-like state by counting fall ticks and
 * cancelling sprint in the keyboard input handler. On 1.20.1 that cannot force
 * a critical hit reliably, so the equivalent behaviour is produced with the
 * position written by {@link MotionEvent}: MotionEvent is dispatched from
 * {@code LocalPlayer.sendPosition} and its x/y/z fields are redirected into the
 * outgoing {@code ServerboundMovePlayerPacket}. The attack signal is the
 * outgoing attack interact packet (the AttackEntity equivalent), observed at
 * the head of {@code Connection.sendPacket}, so the injected position packets
 * reach the server before the attack packet and the server registers a fall.
 */
public class EpsilonCriticals extends Module {

    public static EpsilonCriticals INSTANCE;

    private static final double CRIT_OFFSET = 0.0625;

    private final ServerboundInteractPacket.Handler attackListener = new ServerboundInteractPacket.Handler() {
        @Override
        public void onInteraction(InteractionHand hand) {
        }

        @Override
        public void onInteraction(InteractionHand hand, Vec3 pos) {
        }

        @Override
        public void onAttack() {
            if (mc.player == null || mc.level == null || !canCrit() || !hasCritTarget()) {
                return;
            }
            sendCritPackets();
            forceAirborne = true;
        }
    };

    private boolean forceAirborne;
    private boolean hasPacketPosition;
    private double packetX;
    private double packetY;
    private double packetZ;

    public EpsilonCriticals() {
        super("Criticals", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.forceAirborne = false;
        this.hasPacketPosition = false;
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        // ConnectionPatch reports outgoing packets with isIncomingRaw() == true.
        if (event.isCancelled() || !event.isIncomingRaw()) {
            return;
        }
        if (event.getPacket() instanceof ServerboundInteractPacket interact) {
            interact.dispatch(this.attackListener);
        }
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!event.isPre()) {
            return;
        }
        // These fields are the exact coordinates written into the sent position
        // packet, so they are the "packet position" used for the critical.
        this.packetX = event.getX();
        this.packetY = event.getY();
        this.packetZ = event.getZ();
        this.hasPacketPosition = true;

        if (this.forceAirborne) {
            event.setOnGround(false);
            this.forceAirborne = false;
        }
    }

    private void sendCritPackets() {
        double x = this.hasPacketPosition ? this.packetX : mc.player.getX();
        double y = this.hasPacketPosition ? this.packetY : mc.player.getY();
        double z = this.hasPacketPosition ? this.packetZ : mc.player.getZ();

        // Up then down with onGround=false leaves the server's copy of the
        // player airborne with a positive fall distance when the attack lands.
        PacketUtil.send(new ServerboundMovePlayerPacket.Pos(x, y + CRIT_OFFSET, z, false));
        PacketUtil.send(new ServerboundMovePlayerPacket.Pos(x, y, z, false));
    }

    private boolean canCrit() {
        return mc.player.isAlive()
                && !mc.player.onClimbable()
                && !mc.player.isInWater()
                && !mc.player.hasEffect(MobEffects.BLINDNESS)
                && !mc.player.isPassenger();
    }

    /** Epsilon only injects a crit while Kill Aura holds a target and Velocity
     *  has no queued attacks of its own. */
    private boolean hasCritTarget() {
        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        EpsilonVelocity velocity = EpsilonVelocity.INSTANCE;
        return killAura != null && killAura.target != null
                && velocity != null && velocity.attackQueue == 0;
    }
}
