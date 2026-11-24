package shit.zen.epsilon.modules.impl.movement;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.gui.screens.worldselection.OptimizeWorldScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.world.entity.Entity;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.PacketUtil;

/**
 * Port of Epsilon's Blink module.
 *
 * <p>Outgoing packets are captured through {@link PacketEvent} (outgoing on
 * 1.20.1 is reported via {@link PacketEvent#isIncomingRaw()} == {@code true})
 * and held in our own queue. They are released through
 * {@link PacketUtil#sendQueued(Packet)}, which registers the packet in
 * {@code PacketUtil.queuedPackets} so {@code PacketUtil.shouldBypass} lets it
 * out without the event firing a second time and re-queuing it.
 *
 * <p>Epsilon's {@code SendPositionEvent} maps to the pre phase of
 * {@link MotionEvent}, which OpenZen fires from {@code LocalPlayer.sendPosition}.
 * Epsilon's {@code Render3DEvent} maps to {@link RenderEvent}, whose
 * {@code partialTick()} replaces {@code Minecraft.getDeltaTracker()}, a method
 * that does not exist on 1.20.1.
 */
public class EpsilonBlink extends Module {

    public static EpsilonBlink INSTANCE;

    private final NumberSetting tick = new NumberSetting("Tick", 30.0, 5.0, 200.0, 1.0);
    private final BooleanSetting slowRelease = new BooleanSetting("Slow Release", true);
    private final BooleanSetting slowMove = new BooleanSetting("Slow Move", false);
    private final NumberSetting slowMoveTick = new NumberSetting(
            "Slow Move Tick", 5.0, 2.0, 5.0, 1.0, slowMove::getValue);
    private final BooleanSetting fakePlayer = new BooleanSetting("Fake Player", false);

    private final ConcurrentLinkedQueue<Packet<?>> packets = new ConcurrentLinkedQueue<>();
    public RemotePlayer localPlayer;

    private double serverX, serverY, serverZ;
    private double prevServerX, prevServerY, prevServerZ;
    private float serverYRot, serverXRot, serverYHeadRot;
    private float prevServerYRot, prevServerXRot, prevServerYHeadRot;
    private double lastLerpX, lastLerpY, lastLerpZ;

    public EpsilonBlink() {
        super("Blink", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (mc.player == null || mc.level == null) {
            return;
        }
        this.serverX = this.prevServerX = mc.player.getX();
        this.serverY = this.prevServerY = mc.player.getY();
        this.serverZ = this.prevServerZ = mc.player.getZ();
        this.serverYRot = this.prevServerYRot = mc.player.getYRot();
        this.serverXRot = this.prevServerXRot = mc.player.getXRot();
        this.serverYHeadRot = this.prevServerYHeadRot = mc.player.getYHeadRot();
        if (this.fakePlayer.getValue()) {
            this.localPlayer = new RemotePlayer(mc.level, new GameProfile(
                    UUID.nameUUIDFromBytes("".getBytes(StandardCharsets.UTF_8)), ""));
            this.localPlayer.setId(-1337);
            this.localPlayer.copyPosition(mc.player);
            this.localPlayer.setYRot(mc.player.getYRot());
            this.localPlayer.setXRot(mc.player.getXRot());
            this.localPlayer.setYHeadRot(mc.player.getYHeadRot());
            this.localPlayer.setHealth(mc.player.getHealth());
            this.localPlayer.setAbsorptionAmount(mc.player.getAbsorptionAmount());
            // Level.addEntity was removed on 1.20.1; ClientLevel exposes entity
            // insertion through putNonPlayerEntity(int, Entity).
            mc.level.putNonPlayerEntity(this.localPlayer.getId(), this.localPlayer);
        }
    }

    @Override
    public void onDisable() {
        if (mc.level != null && this.localPlayer != null && this.fakePlayer.getValue()) {
            mc.level.removeEntity(this.localPlayer.getId(), Entity.RemovalReason.DISCARDED);
        }
        this.localPlayer = null;
        this.releaseAll();
        this.packets.clear();
        super.onDisable();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!this.isEnabled() || !event.isIncomingRaw() || event.isCancelled()
                || mc.player == null || mc.level == null) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (packet instanceof ServerboundHelloPacket || packet instanceof ClientIntentionPacket) {
            return;
        }
        event.setCancelled(true);
        this.packets.add(packet);
    }

    private void handlePlayerMove(ServerboundMovePlayerPacket packet) {
        this.prevServerX = this.serverX;
        this.prevServerY = this.serverY;
        this.prevServerZ = this.serverZ;
        this.serverX = packet.getX(this.serverX);
        this.serverY = packet.getY(this.serverY);
        this.serverZ = packet.getZ(this.serverZ);

        this.prevServerYRot = this.serverYRot;
        this.prevServerXRot = this.serverXRot;
        this.prevServerYHeadRot = this.serverYHeadRot;
        this.serverYRot = packet.getYRot(this.serverYRot);
        this.serverXRot = packet.getXRot(this.serverXRot);
        if (packet.hasRotation()) {
            this.serverYHeadRot = packet.getYRot(this.serverYHeadRot);
        }
    }

    private int getBlinkTicks() {
        int count = 0;
        for (Packet<?> packet : this.packets) {
            if (packet instanceof ServerboundMovePlayerPacket) {
                ++count;
            }
        }
        return count;
    }

    private boolean canSend() {
        return mc.player != null && mc.player.connection != null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void sendQueued(Packet<?> packet) {
        if (packet != null) {
            PacketUtil.sendQueued((Packet) packet);
        }
    }

    private void releaseTick() {
        if (!this.canSend()) {
            this.packets.clear();
            return;
        }
        while (!this.packets.isEmpty()) {
            Packet<?> packet = this.packets.poll();
            sendQueued(packet);
            if (packet instanceof ServerboundMovePlayerPacket move) {
                this.handlePlayerMove(move);
                break;
            }
        }
    }

    private void releaseAll() {
        if (!this.canSend()) {
            this.packets.clear();
            return;
        }
        Packet<?> packet;
        while ((packet = this.packets.poll()) != null) {
            sendQueued(packet);
            if (packet instanceof ServerboundMovePlayerPacket move) {
                this.handlePlayerMove(move);
            }
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (this.localPlayer == null || !this.fakePlayer.getValue()) {
            return;
        }
        float pt = event.partialTick();
        double lerpX = this.prevServerX + (this.serverX - this.prevServerX) * pt;
        double lerpY = this.prevServerY + (this.serverY - this.prevServerY) * pt;
        double lerpZ = this.prevServerZ + (this.serverZ - this.prevServerZ) * pt;
        this.localPlayer.xOld = this.lastLerpX;
        this.localPlayer.yOld = this.lastLerpY;
        this.localPlayer.zOld = this.lastLerpZ;
        this.localPlayer.setPos(lerpX, lerpY, lerpZ);
        this.lastLerpX = lerpX;
        this.lastLerpY = lerpY;
        this.lastLerpZ = lerpZ;

        float lerpYRot = this.prevServerYRot + (this.serverYRot - this.prevServerYRot) * pt;
        float lerpXRot = this.prevServerXRot + (this.serverXRot - this.prevServerXRot) * pt;
        float lerpYHeadRot = this.prevServerYHeadRot + (this.serverYHeadRot - this.prevServerYHeadRot) * pt;
        this.localPlayer.setYRot(lerpYRot);
        this.localPlayer.setXRot(lerpXRot);
        this.localPlayer.setYHeadRot(lerpYHeadRot);
        this.localPlayer.setYBodyRot(lerpYRot);
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        // RecoverWorldDataScreen does not exist on 1.20.1; OptimizeWorldScreen
        // is the equivalent world-data-fixup screen on this version.
        if (mc.screen instanceof OptimizeWorldScreen && this.isEnabled()) {
            this.setEnabled(false);
        }
        if (!event.isPre() || mc.player == null || mc.level == null) {
            return;
        }
        int limit = this.tick.getValue().intValue();
        if (this.getBlinkTicks() > limit) {
            if (this.slowRelease.getValue()) {
                this.releaseTick();
            } else {
                this.releaseAll();
            }
        }
        if (this.slowMove.getValue()
                && mc.player.tickCount % this.slowMoveTick.getValue().intValue() == 0) {
            this.releaseTick();
        }
    }
}
