package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.utils.game.MovementUtil;

/**
 * Port of Epsilon's Keep Sprint module.
 *
 * <p>Epsilon hooked {@code Player.causeExtraKnockback} (the newer-MC attack
 * slowdown) with a mixin. That method does not exist on 1.20.1, so the attack
 * signal here is the outgoing attack interact packet, dispatched through the
 * public {@link ServerboundInteractPacket.Handler} API. The re-sprint happens
 * on post-motion, matching Epsilon's AfterSendPositionEvent handler.
 */
public class EpsilonKeepSprint extends Module {

    public static EpsilonKeepSprint INSTANCE;

    private boolean shouldReSprint;

    private final ServerboundInteractPacket.Handler attackDetector = new ServerboundInteractPacket.Handler() {
        @Override
        public void onInteraction(InteractionHand hand) {
        }

        @Override
        public void onInteraction(InteractionHand hand, Vec3 pos) {
        }

        @Override
        public void onAttack() {
            if (mc.player != null && MovementUtil.isMoving()) {
                shouldReSprint = true;
            }
        }
    };

    public EpsilonKeepSprint() {
        super("Keep Sprint", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.shouldReSprint = false;
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        // ConnectionPatch reports outgoing packets with isIncomingRaw() == true.
        if (event.isCancelled() || !event.isIncomingRaw() || mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ServerboundInteractPacket interact) {
            interact.dispatch(this.attackDetector);
        }
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || mc.player == null || mc.level == null) {
            return;
        }
        if (this.shouldReSprint && MovementUtil.isMoving()
                && mc.player.getFoodData().getFoodLevel() > 6
                && !mc.player.isBlocking()) {
            this.shouldReSprint = false;
            mc.player.setSprinting(true);
        }
    }
}
