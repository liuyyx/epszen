package shit.zen.epsilon.modules.impl.movement;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.utils.misc.PacketUtil;

public class EpsilonStuck extends Module {

    public static EpsilonStuck INSTANCE;

    private int ticks;
    private int stage;
    private final Queue<Packet<?>> packets = new ConcurrentLinkedQueue<>();

    public EpsilonStuck() {
        super("Stuck", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        ticks = 20;
        stage = 0;
        packets.clear();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        flushPackets();
        packets.clear();
    }

    @EventTarget(value = 1)
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (event.isIncoming()) return;
        if (stage != 0) return;

        Packet<?> packet = event.getPacket();
        if (packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundUseItemOnPacket) {
            packets.add(packet);
            event.setCancelled(true);
            stage = 1;
        } else if (packet instanceof ServerboundMovePlayerPacket && ticks > 0) {
            // Epsilon cancels the whole player tick here; OpenZen has no cancellable
            // player-tick hook, so suppressing the movement packets is the equivalent.
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.player.onGround()) {
            setEnabled(false);
            return;
        }

        switch (stage) {
            case 0 -> {
                if (ticks > 0) {
                    if (ticks == 10) {
                        sendPacketNoEvent(new ServerboundMovePlayerPacket.StatusOnly(mc.player.onGround()));
                    }
                    ticks--;
                } else {
                    ticks = 20;
                }
            }
            case 1 -> stage = 2;
            case 2 -> {
                flushPackets();
                stage = 0;
            }
            default -> { }
        }
    }

    @SuppressWarnings("unchecked")
    private static void sendPacketNoEvent(Packet<?> packet) {
        if (packet != null) {
            PacketUtil.sendQueued((Packet<ServerGamePacketListener>) packet);
        }
    }

    private void flushPackets() {
        Packet<?> packet;
        while ((packet = packets.poll()) != null) {
            sendPacketNoEvent(packet);
        }
    }
}
