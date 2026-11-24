package shit.zen.epsilon.manager;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.utils.misc.PacketUtil;

/**
 * Epsilon 的出站/入站包管理器适配层。
 *
 * <p>出站包在 PacketEvent 阶段扣下，flush 时经 {@link PacketUtil#queuedPackets}
 * 的放行标记重新发给服务端；入站包被扣下后经 {@link ClientBase#delayPackets}
 * 每刻投递一个，从而复刻 ClientboundPacketManager 的跟踪/延迟行为。</p>
 */
public final class NetworkManager {

    public static final NetworkManager INSTANCE = new NetworkManager();

    private final Queue<Packet<ServerGamePacketListener>> outboundPackets = new ConcurrentLinkedQueue<>();
    private final Queue<Packet<?>> inboundPackets = new ConcurrentLinkedQueue<>();
    private volatile boolean blinking;
    private volatile boolean tracking;
    private final AtomicBoolean flushing = new AtomicBoolean(false);
    private final AtomicLong inboundGeneration = new AtomicLong();
    private final Object inboundTaskLock = new Object();
    private volatile boolean registered;

    private NetworkManager() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Packet<ServerGamePacketListener> asServerPacket(Packet<?> packet) {
        // 出站事件中的包必然发往服务端；1.20.1 的 Packet 泛型参数在运行时不可判定。
        return (Packet) packet;
    }

    public void startBlinking() {
        ensureRegistered();
        blinking = true;
    }

    public void stopBlinking() {
        blinking = false;
        flush();
    }

    public boolean isBlinking() {
        return blinking;
    }

    public void startTracking() {
        ensureRegistered();
        tracking = true;
    }

    public void stopTracking() {
        tracking = false;
        flush();
    }

    public boolean isTracking() {
        return tracking;
    }

    /** 立即释放所有被扣下的出站与入站包。 */
    public void flush() {
        if (!flushing.compareAndSet(false, true)) {
            return;
        }
        invalidateInboundTasks();
        try {
            Packet<ServerGamePacketListener> outbound;
            while ((outbound = outboundPackets.poll()) != null) {
                if (ClientBase.mc != null && ClientBase.mc.getConnection() != null && ClientBase.mc.player != null) {
                    // sendQueued 会先把包放进 queuedPackets，ConnectionPatch 的 shouldBypass
                    // 随即移除该标记并放行，避免被本管理器再次拦截。
                    PacketUtil.sendQueued(outbound);
                }
            }
            Packet<?> inbound;
            while ((inbound = inboundPackets.poll()) != null) {
                deliver(inbound);
            }
        } finally {
            flushing.set(false);
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.isCancelled() || flushing.get() || ClientBase.mc == null
                || ClientBase.mc.player == null || ClientBase.mc.level == null) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (packet == null) {
            return;
        }
        if (event.isIncomingRaw()) {
            if (!blinking) {
                return;
            }
            outboundPackets.add(asServerPacket(packet));
            event.setCancelled(true);
        } else {
            if (!tracking || !isDelayable(packet)) {
                return;
            }
            inboundPackets.add(packet);
            event.setCancelled(true);
            // ClientLevelPatch consumes one delayPackets task per player tick.
            // The task carries a generation so flush/world change can invalidate
            // and remove it instead of leaving stale tasks that skip ticks.
            synchronized (inboundTaskLock) {
                ClientBase.delayPackets.add(new InboundReleaseTask(inboundGeneration.get()));
            }
        }
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        invalidateInboundTasks();
        outboundPackets.clear();
        inboundPackets.clear();
        blinking = false;
        tracking = false;
    }

    /** Invalidate every queued inbound release task and remove it from delayPackets. */
    private void invalidateInboundTasks() {
        synchronized (inboundTaskLock) {
            long nextGeneration = inboundGeneration.incrementAndGet();
            ClientBase.delayPackets.removeIf(task -> task instanceof InboundReleaseTask
                    && ((InboundReleaseTask) task).token < nextGeneration);
        }
    }

    private final class InboundReleaseTask implements Runnable {
        private final long token;

        private InboundReleaseTask(long token) {
            this.token = token;
        }

        @Override
        public void run() {
            if (token == inboundGeneration.get()) {
                releaseNextInbound();
            }
        }
    }

    private void releaseNextInbound() {
        Packet<?> packet = inboundPackets.poll();
        if (packet != null) {
            deliver(packet);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void deliver(Packet<?> packet) {
        if (ClientBase.mc == null || ClientBase.mc.getConnection() == null
                || ClientBase.mc.getConnection().getConnection() == null) {
            return;
        }
        try {
            ((Packet) packet).handle(ClientBase.mc.getConnection().getConnection().getPacketListener());
        } catch (Exception exception) {
            ClientBase.logger.error("Failed to deliver tracked clientbound packet", exception);
        }
    }

    /** 连接握手/断开/保活包不能延迟，否则会掉线或卡在登录流程。 */
    private boolean isDelayable(Packet<?> packet) {
        return !(packet instanceof ClientboundDisconnectPacket)
                && !(packet instanceof ClientboundLoginPacket)
                && !(packet instanceof ClientboundKeepAlivePacket);
    }

    private void ensureRegistered() {
        if (registered) {
            return;
        }
        ZenClient client = ZenClient.getInstance();
        if (client == null || client.getEventBus() == null) {
            return;
        }
        client.getEventBus().register(this);
        registered = true;
    }
}
