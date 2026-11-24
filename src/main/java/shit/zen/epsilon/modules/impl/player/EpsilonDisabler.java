package shit.zen.epsilon.modules.impl.player;

import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.misc.PacketUtil;

/**
 * Port of Epsilon's Disabler: the ACA duplicate-slot and fast-switch checks on
 * outbound {@link ServerboundSetCarriedItemPacket}s.
 *
 * <p>Epsilon's {@code PacketEvent.Send} was send-only; OpenZen's
 * {@link PacketEvent} carries both directions ({@code isIncomingRaw()} is true
 * for outbound per {@code ConnectionPatch}), so the handler filters explicitly.
 * Epsilon's {@code NetworkUtils.sendPacketNoEvent} is replaced by
 * {@link PacketUtil#sendQueued}, whose queued-packet marker makes
 * {@code ConnectionPatch.onPacketSend} skip event dispatch.</p>
 */
public class EpsilonDisabler extends Module {

    public static EpsilonDisabler INSTANCE;

    private final BooleanSetting duplicateSlot = new BooleanSetting("ACA Duplicate Slot", true);
    private final BooleanSetting fastSwitch = new BooleanSetting("ACA Fast Switch", true);

    private int lastSlot = -1;

    public EpsilonDisabler() {
        super("Disabler", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.lastSlot = -1;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.lastSlot = -1;
        super.onDisable();
    }

    @EventTarget
    public void onPacketSend(PacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (!event.isIncomingRaw() || event.isCancelled()) {
            return;
        }
        if (!this.duplicateSlot.getValue()
                || !(event.getPacket() instanceof ServerboundSetCarriedItemPacket packet)) {
            return;
        }

        int nextSlot = packet.getSlot();
        if (nextSlot < 0 || nextSlot > 8
                || (nextSlot == this.lastSlot && !this.fastSwitch.getValue())) {
            event.setCancelled(true);
            return;
        }
        if (this.fastSwitch.getValue() && this.lastSlot >= 0 && nextSlot != this.lastSlot
                && !((this.lastSlot == 0 && nextSlot == 8) || (this.lastSlot == 8 && nextSlot == 0))) {
            event.setCancelled(true);
            int step = this.lastSlot < nextSlot ? 1 : -1;
            for (int slot = this.lastSlot + step; slot != nextSlot; slot += step) {
                sendNoEvent(new ServerboundSetCarriedItemPacket(slot));
            }
            sendNoEvent(packet);
        }
        this.lastSlot = nextSlot;
    }

    /** {@link PacketUtil#sendQueued} sends through the connection without re-firing packet events. */
    private static void sendNoEvent(ServerboundSetCarriedItemPacket packet) {
        PacketUtil.sendQueued(packet);
    }
}
