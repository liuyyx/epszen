package shit.zen.epsilon.modules.impl.player;

import net.minecraft.client.player.Input;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.utils.misc.PacketUtil;

/**
 * Port of Epsilon's Input Disabler module.
 *
 * <p>Epsilon temporarily replaced {@code player.input.keyPresses} with
 * {@code Input.EMPTY}, sent an empty {@code ServerboundPlayerInputPacket},
 * updated {@code lastSentInput}, then re-sent the container packet through a
 * no-event send path and restored the input. In 1.20.1 that API does not exist:
 * {@code net.minecraft.world.entity.player.Input} is absent, the client input
 * is the mutable {@link Input} object, and the last sent input values are the
 * {@code xxa}/{@code zza} fields on the player. This port snapshots and zeroes
 * those fields instead, sends the equivalent four-argument input packet, and
 * forwards the container packet via {@link PacketUtil#sendQueued}, which is
 * OpenZen's event-bypassing send path.</p>
 */
public class EpsilonInputDisabler extends Module {

    public static EpsilonInputDisabler INSTANCE;

    private float oldLeftImpulse;
    private float oldForwardImpulse;
    private boolean oldUp;
    private boolean oldDown;
    private boolean oldLeft;
    private boolean oldRight;
    private boolean oldJumping;
    private boolean oldShiftKeyDown;
    private float oldXxa;
    private float oldZza;
    private boolean shouldRestore;

    public EpsilonInputDisabler() {
        super("Input Disabler", Category.PLAYER);
        INSTANCE = this;
    }

    @EventTarget
    public void onPacketSend(PacketEvent event) {
        if (event.isIncoming() || mc == null || mc.player == null || mc.level == null
                || mc.getConnection() == null) {
            return;
        }

        Packet<?> packet = event.getPacket();
        if (!(packet instanceof ServerboundContainerClickPacket)
                && !(packet instanceof ServerboundContainerClosePacket)) {
            return;
        }

        event.setCancelled(true);
        this.spoofInput();
        PacketUtil.sendQueued(this.asGamePacket(packet));
        this.restoreInput();
    }

    @SuppressWarnings("unchecked")
    private Packet<ServerGamePacketListener> asGamePacket(Packet<?> packet) {
        return (Packet<ServerGamePacketListener>) packet;
    }

    private void spoofInput() {
        if (this.shouldRestore || mc.player.input == null) {
            return;
        }

        Input input = mc.player.input;
        this.oldLeftImpulse = input.leftImpulse;
        this.oldForwardImpulse = input.forwardImpulse;
        this.oldUp = input.up;
        this.oldDown = input.down;
        this.oldLeft = input.left;
        this.oldRight = input.right;
        this.oldJumping = input.jumping;
        this.oldShiftKeyDown = input.shiftKeyDown;
        this.oldXxa = mc.player.xxa;
        this.oldZza = mc.player.zza;

        input.leftImpulse = 0.0F;
        input.forwardImpulse = 0.0F;
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.jumping = false;
        input.shiftKeyDown = false;
        mc.player.xxa = 0.0F;
        mc.player.zza = 0.0F;

        PacketUtil.sendQueued(new ServerboundPlayerInputPacket(0.0F, 0.0F, false, false));
        this.shouldRestore = true;
    }

    private void restoreInput() {
        if (!this.shouldRestore || mc.player == null || mc.player.input == null) {
            return;
        }

        Input input = mc.player.input;
        input.leftImpulse = this.oldLeftImpulse;
        input.forwardImpulse = this.oldForwardImpulse;
        input.up = this.oldUp;
        input.down = this.oldDown;
        input.left = this.oldLeft;
        input.right = this.oldRight;
        input.jumping = this.oldJumping;
        input.shiftKeyDown = this.oldShiftKeyDown;
        mc.player.xxa = this.oldXxa;
        mc.player.zza = this.oldZza;
        this.shouldRestore = false;
    }
}
