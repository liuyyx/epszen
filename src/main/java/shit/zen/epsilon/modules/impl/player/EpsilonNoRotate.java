package shit.zen.epsilon.modules.impl.player;

import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.PostMotionEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Port of Epsilon's No Rotate module.
 *
 * <p>Epsilon injected into the HEAD and RETURN of
 * {@code ClientPacketListener.handleMovePlayer}: it saved the player rotation
 * before a {@code ClientboundPlayerPositionPacket} was applied and restored it
 * afterwards (with a tiny offset to force a server-side update). OpenZen has
 * no post-handle packet event, so this port saves the rotation in
 * {@link ReceivePacketEvent}, which is fired immediately before the packet is
 * handled, and restores it at the first following tick hook. The exact
 * HEAD/RETURN timing is not expressible with the available events.</p>
 */
public class EpsilonNoRotate extends Module {
    public static EpsilonNoRotate INSTANCE;

    /** Matches Epsilon's offset used to force the server to refresh rotation. */
    private static final float ROTATION_EPSILON = 0.000001f;

    private boolean pending;
    private float savedYaw;
    private float savedPitch;

    public EpsilonNoRotate() {
        super("No Rotate", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.pending = false;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.pending = false;
        super.onDisable();
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (!this.isEnabled() || mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (!(event.getPacket() instanceof ClientboundPlayerPositionPacket)) {
            return;
        }
        this.savedYaw = mc.player.getYRot();
        this.savedPitch = mc.player.getXRot();
        this.pending = true;
    }

    /** Earliest event after packet handling in the normal tick order. */
    @EventTarget(EventPriority.HIGHEST)
    public void onGameTick(GameTickEvent event) {
        this.restore();
    }

    /** Fallback for a position packet handled after the player's aiStep. */
    @EventTarget
    public void onPostMotion(PostMotionEvent event) {
        this.restore();
    }

    private void restore() {
        if (!this.pending || mc == null || mc.player == null) {
            return;
        }
        this.pending = false;
        mc.player.setYRot(this.savedYaw + ROTATION_EPSILON);
        mc.player.setXRot(this.savedPitch + ROTATION_EPSILON);
        mc.player.yHeadRot = this.savedYaw;
        mc.player.yBodyRot = this.savedYaw;
    }
}
