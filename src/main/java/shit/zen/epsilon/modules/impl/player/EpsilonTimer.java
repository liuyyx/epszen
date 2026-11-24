package shit.zen.epsilon.modules.impl.player;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.ZenClient;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.KeyEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.PostMotionEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.KeybindSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.MovementUtil;

/**
 * Port of Epsilon's Timer module.
 *
 * <p>Epsilon multiplied its own delta tracker through TimerManager and a mixin.
 * OpenZen exposes the equivalent single multiplier as {@link ZenClient#serverTickRate},
 * consumed by the (currently unregistered) {@code shit.zen.patch.TimerPatch}.
 */
public class EpsilonTimer extends Module {
    public static EpsilonTimer INSTANCE;

    private static final String ALWAYS = "Always";
    private static final String BALANCE = "Balance";
    private static final String SLOW_BALANCE = "SlowBalance";
    private static final float MIN_RATE = 0.1f;

    private final ModeSetting mode = new ModeSetting("Mode", ALWAYS, BALANCE, SLOW_BALANCE).withDefault(ALWAYS);
    private final KeybindSetting activateKey = new KeybindSetting(
            "Activate Key", InputConstants.KEY_X, () -> !this.mode.is(ALWAYS));
    public final NumberSetting multiplier = new NumberSetting("Multiplier", 1.8, 0.1, 10.0, 0.1);
    private final NumberSetting maxBalance = new NumberSetting("Max Balance", 1000, 0, 10000, 1,
            () -> this.mode.is(BALANCE));
    public final NumberSetting ticks = new NumberSetting("Ticks", 13, 1, 20, 1,
            () -> this.mode.is(SLOW_BALANCE));

    private float balance;
    private long currentTime;
    private long balanceTime;
    private boolean onGround;
    private boolean attack;
    private boolean releasing;
    private boolean shouldRelease;
    public boolean lagging;
    private String lastMode;

    public static final Queue<Packet<ClientGamePacketListener>> packets = new ConcurrentLinkedQueue<>();

    private final ServerboundInteractPacket.Handler attackDetector = new ServerboundInteractPacket.Handler() {
        @Override
        public void onInteraction(InteractionHand hand) {
        }

        @Override
        public void onInteraction(InteractionHand hand, Vec3 pos) {
        }

        @Override
        public void onAttack() {
            if (EpsilonTimer.this.lagging && !packets.isEmpty()) {
                EpsilonTimer.this.attack = true;
            }
        }
    };

    public EpsilonTimer() {
        super("Timer", Category.MOVEMENT);
        INSTANCE = this;
    }

    public String getInfo() {
        if (this.mode.is(ALWAYS)) {
            return String.valueOf(this.multiplier.getValue());
        }
        if (this.mode.is(BALANCE)) {
            return this.balanceTime + "ms";
        }
        return String.format("%.1f", this.balance) + " Ticks";
    }

    @Override
    public void onEnable() {
        resetState();
        if (this.mode.is(BALANCE)) {
            this.currentTime = System.currentTimeMillis();
            updateTimerSpeed();
        }
        releaseAll();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.lagging = false;
        this.releasing = false;
        this.shouldRelease = false;
        setRate(1.0f);
        releaseAll();
        super.onDisable();
    }

    /** Baseline used by other modules when they borrow the tick-rate slot. */
    public float baselineFactor() {
        return this.mode.is(ALWAYS) ? this.multiplier.getValue().floatValue() : 1.0f;
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        int activateKeyValue = this.activateKey.intValue();
        if (KeybindUtils.isMouseButton(activateKeyValue)) {
            this.shouldRelease = KeybindUtils.isPressed(activateKeyValue);
        }
        String currentMode = this.mode.getValue();
        if (this.lastMode != null && !this.lastMode.equals(currentMode)) {
            // A mode switch must never strand queued keepalives: drop balance
            // state and flush everything before the new mode takes over.
            stopBalance();
            releaseAll();
        }
        this.lastMode = currentMode;
        if (!this.lagging) {
            releaseAll();
        }
        if (mc == null || mc.player == null || mc.level == null) {
            setRate(1.0f);
            return;
        }

        // TimerManager.tryReset(): drop temporary multipliers left by other modules first.
        if (ZenClient.serverTickRate != baselineFactor()) {
            setRate(baselineFactor());
        }

        if (this.mode.is(ALWAYS)) {
            setRate(this.multiplier.getValue().floatValue());
            return;
        }

        if (this.mode.is(SLOW_BALANCE)) {
            boolean moving = MovementUtil.isMoving();
            if (this.shouldRelease && this.balance > 0.1f) {
                float speed = this.multiplier.getValue().floatValue();
                if (this.balance >= speed - 1.0f) {
                    setRate(speed);
                    this.balance -= speed - 1.0f;
                } else {
                    setRate(1.0f);
                }
            } else if ((EpsilonKillAura.INSTANCE == null || EpsilonKillAura.INSTANCE.target == null)
                    && this.balance < this.ticks.getValue().floatValue()) {
                float speed = !moving && mc.player.onGround() ? 0.8f : 0.96f;
                setRate(speed);
                this.balance += 1.0f - speed;
            } else {
                setRate(1.0f);
            }
            this.balance = Mth.clamp(this.balance, 0.0f, this.ticks.getValue().floatValue());
            return;
        }

        if (this.releasing && this.balanceTime <= 10L) {
            updateTimerSpeed();
        }

        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        if (killAura != null && killAura.isEnabled() && killAura.target != null
                && mc.player.distanceTo(killAura.target) <= killAura.aimRange.getValue().floatValue()) {
            stopBalance();
            return;
        }

        if (!mc.player.isAlive() || mc.player.getHealth() <= 0.0f) {
            setEnabled(false);
            return;
        }

        if (!this.shouldRelease && !this.lagging && !this.releasing && !MovementUtil.isMoving()) {
            this.balanceTime = 0L;
            this.currentTime = System.currentTimeMillis();
            startBalance();
        } else if (this.lagging && !this.shouldRelease && !this.releasing
                && !MovementUtil.isMoving() && this.balanceTime < 0L) {
            this.balanceTime = 0L;
            this.currentTime = System.currentTimeMillis();
        }

        updateTimerSpeed();
    }

    @EventTarget
    public void onPostMotion(PostMotionEvent event) {
        if (this.mode.is(BALANCE) && this.releasing && this.balanceTime <= 10L) {
            stopBalance();
        }
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (this.mode.is(BALANCE) && this.attack) {
            if (this.lagging) {
                stopBalance();
            }
            this.attack = false;
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!this.mode.is(BALANCE)) {
            return;
        }

        if (event.isIncoming()) {
            if (mc == null || mc.player == null || mc.level == null) {
                return;
            }
            Packet<?> packet = event.getPacket();
            if (packet instanceof ClientboundPlayerPositionPacket) {
                stopBalance();
                return;
            }
            if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.getId() == mc.player.getId()) {
                stopBalance();
                return;
            }
            if (packet instanceof ClientboundPingPacket && this.lagging) {
                @SuppressWarnings("unchecked")
                Packet<ClientGamePacketListener> clientPacket = (Packet<ClientGamePacketListener>) packet;
                packets.add(clientPacket);
                event.setCancelled(true);
            }
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet instanceof ServerboundMovePlayerPacket movePacket) {
            if (this.lagging) {
                if (!movePacket.hasPosition() && !movePacket.hasRotation()
                        && movePacket.isOnGround() == this.onGround) {
                    event.setCancelled(true);
                } else {
                    this.balanceTime -= this.releasing ? 100L : 50L;
                    this.balanceTime = Math.max(-3000L, this.balanceTime);
                }

                long now = System.currentTimeMillis();
                long delta = Math.min(100L, Math.max(0L, now - this.currentTime));
                this.balanceTime = Math.min(this.maxBalance.getValue().longValue(), this.balanceTime + delta);
                this.currentTime = now;
            }
            this.onGround = movePacket.isOnGround();
        } else if (packet instanceof ServerboundInteractPacket interact && this.lagging && !packets.isEmpty()) {
            // 26.2 has a dedicated attack packet; 1.20.1 dispatches attacks through interact.
            interact.dispatch(this.attackDetector);
        }
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        packets.clear();
        if (this.mode.is(BALANCE)) {
            stopBalance();
        }
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        packets.clear();
        if (this.mode.is(BALANCE)) {
            stopBalance();
        }
    }

    @EventTarget
    public void onKey(KeyEvent event) {
        int key = this.activateKey.intValue();
        if (KeybindUtils.isMouseButton(key) || event.getKeyCode() != key) {
            return;
        }
        this.shouldRelease = event.isPressed();
    }

    public long getBalanceTime() {
        return this.mode.is(SLOW_BALANCE) ? (long) (this.balance * 50.0f) : this.balanceTime;
    }

    public long getMaxBalance() {
        return this.mode.is(SLOW_BALANCE) ? this.ticks.getValue().longValue() * 50L : this.maxBalance.getValue().longValue();
    }

    public boolean isReleasing() {
        return this.mode.is(SLOW_BALANCE) ? this.shouldRelease : this.releasing;
    }

    private void startBalance() {
        releaseAll();
        this.lagging = true;
        this.releasing = false;
    }

    private void stopBalance() {
        updateTimerSpeed();
        this.balanceTime = 0L;
        this.currentTime = System.currentTimeMillis();
        if (this.lagging) {
            this.lagging = false;
            releaseAll();
        }
        this.releasing = false;
    }

    private void updateTimerSpeed() {
        boolean shouldSpeedUp = this.shouldRelease && this.balanceTime > 10L;
        this.releasing = shouldSpeedUp;
        setRate(shouldSpeedUp ? this.multiplier.getValue().floatValue() : 1.0f);
    }

    private void releaseAll() {
        if (this.lagging || packets.isEmpty() || mc == null || mc.getConnection() == null) {
            return;
        }
        Packet<ClientGamePacketListener> packet;
        while ((packet = packets.poll()) != null && mc.getConnection() != null) {
            try {
                packet.handle(mc.getConnection());
            } catch (Exception e) {
                packets.clear();
                logger.error("Failed to release queued packet", e);
                return;
            }
        }
    }

    private void resetState() {
        this.balance = 0.0f;
        this.balanceTime = 0L;
        this.currentTime = System.currentTimeMillis();
        this.onGround = false;
        this.attack = false;
        this.lagging = false;
        this.releasing = false;
        this.shouldRelease = false;
        releaseAll();
        packets.clear();
    }

    private static void setRate(float factor) {
        ZenClient.serverTickRate = Math.max(MIN_RATE, factor);
    }
}
