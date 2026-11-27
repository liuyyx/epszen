package shit.zen.epsilon.modules.impl.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.ClientBase;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.modules.impl.combat.EpsilonAntiBot;
import shit.zen.epsilon.modules.impl.movement.EpsilonVelocity;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.EntityRemoveEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon Backtrack port. The incoming-packet queue and re-handling through
 * {@link Packet#handle(net.minecraft.network.PacketListener)} follow OpenZen's own Backtrack
 * mechanism; 26.2-only classes (position codec, entity position sync) do not exist on 1.20.1.
 */
public class EpsilonBacktrack extends Module {

    public static EpsilonBacktrack INSTANCE;

    private static final String MODE_ATTACK = "Attack";
    private static final String MODE_RANGE = "Range";

    private final NumberSetting minRange = new NumberSetting("Min Range", 2.5, 0.0, 10.0, 0.1);
    private final NumberSetting maxRange = new NumberSetting("Max Range", 5.0, 0.0, 10.0, 0.1);
    private final NumberSetting minDelay = new NumberSetting("Min Delay", 100, 0, 1000, 10);
    private final NumberSetting maxDelay = new NumberSetting("Max Delay", 150, 0, 1000, 10);
    private final NumberSetting nextBacktrackMin = new NumberSetting("Next Backtrack Min", 0, 0, 2000, 10);
    private final NumberSetting nextBacktrackMax = new NumberSetting("Next Backtrack Max", 10, 0, 2000, 10);
    private final NumberSetting trackingBuffer = new NumberSetting("Tracking Buffer", 500, 0, 2000, 10);
    private final NumberSetting chance = new NumberSetting("Chance", 50, 0, 100, 1);
    private final BooleanSetting pauseOnHurtTime = new BooleanSetting("Pause On Hurt Time", false);
    private final NumberSetting hurtTime = new NumberSetting("Hurt Time", 3, 0, 10, 1, this.pauseOnHurtTime::getValue);
    private final ModeSetting targetMode = new ModeSetting("Target Mode", MODE_ATTACK, MODE_RANGE).withDefault(MODE_ATTACK);
    private final NumberSetting lastAttackTime = new NumberSetting("Last Attack Time", 1000, 0, 5000, 50);
    private final BooleanSetting players = new BooleanSetting("Players", true, this::isRangeMode);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false, this::isRangeMode);
    private final BooleanSetting animals = new BooleanSetting("Animals", false, this::isRangeMode);
    private final BooleanSetting villagers = new BooleanSetting("Villagers", false, this::isRangeMode);
    private final BooleanSetting ambient = new BooleanSetting("Ambient", false, this::isRangeMode);
    private final BooleanSetting water = new BooleanSetting("Water", false, this::isRangeMode);
    private final BooleanSetting others = new BooleanSetting("Others", false, this::isRangeMode);
    private final BooleanSetting invisible = new BooleanSetting("Invisible", true, this::isRangeMode);
    private final BooleanSetting esp = new BooleanSetting("ESP", true);
    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(255, 255, 255, 35), this.esp::getValue);
    private final ColorSetting outlineColor = new ColorSetting("Outline Color", new Color(255, 255, 255, 190), this.esp::getValue);

    private final Object packetLock = new Object();
    private final Deque<QueuedPacket> packetQueue = new ArrayDeque<>();

    private LivingEntity target;
    private Vec3 trackedPosition = Vec3.ZERO;
    private volatile boolean backtracking;
    private boolean chancePassed;
    private long lastAttackAt = Long.MIN_VALUE;
    private long lastInRangeAt = Long.MIN_VALUE;
    private long nextAllowedAt;
    private int currentDelay;

    public EpsilonBacktrack() {
        super("Backtrack", Category.COMBAT);
        INSTANCE = this;
    }

    public String getInfo() {
        synchronized (this.packetLock) {
            return this.backtracking && !this.packetQueue.isEmpty()
                    ? this.currentDelay + "ms"
                    : this.targetMode.getValue();
        }
    }

    @Override
    public void onEnable() {
        super.onEnable();
        synchronized (this.packetLock) {
            this.resetStateLocked(true);
            this.chancePassed = this.rollChance();
            this.currentDelay = randomBetween(this.minDelay.getValue().intValue(), this.maxDelay.getValue().intValue());
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        List<Packet<ClientGamePacketListener>> pending;
        synchronized (this.packetLock) {
            pending = this.drainAllLocked();
            this.resetStateLocked(false);
        }
        this.handlePackets(pending);
    }

    /**
     * OpenZen fires EntityRemoveEvent(dead=false) at the head of Player.attack; this is the attack
     * signal Epsilon received through AttackEntityEvent.
     */
    @EventTarget
    public void onAttack(EntityRemoveEvent event) {
        if (event.dead()) {
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (this.packetLock) {
            this.lastAttackAt = now;
            this.chancePassed = this.rollChance();
        }
        if (this.isAttackMode() && event.entity() instanceof LivingEntity living) {
            this.processTarget(living, now);
        }
    }

    @EventTarget(value = EventPriority.HIGH)
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            this.clearWithoutReplay();
            return;
        }

        long now = System.currentTimeMillis();
        if (this.isRangeMode()) {
            LivingEntity rangeTarget = this.findRangeTarget();
            if (rangeTarget == null) {
                this.clearAndReplay(true);
            } else {
                this.processTarget(rangeTarget, now);
            }
        }

        List<Packet<ClientGamePacketListener>> pending;
        synchronized (this.packetLock) {
            if (this.isVelocityActive()) {
                this.backtracking = false;
                pending = this.drainAllLocked();
                this.clearTargetLocked(false);
            } else {
                this.backtracking = this.target != null && this.shouldBacktrackLocked(this.target, now);
                if (this.backtracking) {
                    pending = this.drainExpiredLocked(now - this.currentDelay);
                } else if (!this.packetQueue.isEmpty()) {
                    pending = this.drainAllLocked();
                    this.clearTargetLocked(true);
                } else {
                    pending = List.of();
                }
            }

            if (this.packetQueue.isEmpty()) {
                this.currentDelay = randomBetween(this.minDelay.getValue().intValue(), this.maxDelay.getValue().intValue());
            }
        }
        this.handlePackets(pending);
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onReceivePacket(ReceivePacketEvent event) {
        Packet<ClientGamePacketListener> packet = event.getPacket();
        List<Packet<ClientGamePacketListener>> pending = List.of();

        synchronized (this.packetLock) {
            if (packet instanceof ClientboundDisconnectPacket) {
                this.packetQueue.clear();
                this.resetStateLocked(false);
                return;
            }

            if (mc == null || mc.player == null || mc.level == null) {
                this.packetQueue.clear();
                this.resetStateLocked(false);
                return;
            }

            if (this.isVelocityActive()) {
                // Velocity desynchronises the real entity from trackedPosition. Drop the target
                // and replay the stale queue now; otherwise backtracking resumes with a P0 base.
                pending = this.drainAllLocked();
                this.clearTargetLocked(false);
            } else if (packet instanceof ClientboundPlayerPositionPacket
                    || packet instanceof ClientboundSetHealthPacket health && health.getHealth() <= 0.0f) {
                // Wire order: previously queued packets first, the current packet last. We take
                // over the current packet here, so keep the event cancelled to avoid a second
                // vanilla handle against an already advanced delta base.
                pending = this.drainAllIncludingLocked(packet);
                event.setCancelled(true);
                this.clearTargetLocked(true);
            } else if (packet instanceof ClientboundRemoveEntitiesPacket remove
                    && this.target != null && remove.getEntityIds().contains(this.target.getId())) {
                // Never queue the removal: the entity would survive as a ghost ESP/attack target
                // until the attack timer expires. Apply removal immediately, then drop the target.
                pending = this.drainAllIncludingLocked(packet);
                event.setCancelled(true);
                this.clearTargetLocked(false);
            } else if (this.isPassThrough(packet)) {
                return;
            } else if (this.backtracking || !this.packetQueue.isEmpty()) {
                Vec3 newTrackedPosition = this.trackTargetPosition(packet);
                if (newTrackedPosition != null && this.isServerPositionCloser(newTrackedPosition)) {
                    pending = this.drainAllIncludingLocked(packet);
                    event.setCancelled(true);
                } else {
                    event.setCancelled(true);
                    this.packetQueue.addLast(new QueuedPacket(packet, System.currentTimeMillis()));
                    return;
                }
            }
        }

        // Same call stack as onTick/processTarget: no mc.execute, which used to let vanilla
        // handle the current packet before the queued packets were replayed.
        this.handlePackets(pending);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        AABB box;
        synchronized (this.packetLock) {
            if (!this.esp.getValue() || this.target == null || !this.target.isAlive() || this.target.isRemoved()) {
                return;
            }
            box = this.target.getBoundingBox().move(this.trackedPosition.subtract(this.target.position()));
        }
        if (mc == null || mc.gameRenderer == null) {
            return;
        }

        PoseStack poseStack = event.poseStack();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        RenderUtil.drawFilledColoredBox(box, poseStack, this.sideColor.getValue(), this.sideColor.getValue());
        RenderUtil.drawColoredBox(box, poseStack, this.outlineColor.getValue(), this.outlineColor.getValue());
        poseStack.popPose();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        this.clearWithoutReplay();
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        this.clearWithoutReplay();
    }

    public boolean isLagging() {
        synchronized (this.packetLock) {
            return this.isEnabled() && !this.packetQueue.isEmpty();
        }
    }

    private boolean isAttackMode() {
        return this.targetMode.is(MODE_ATTACK);
    }

    private boolean isRangeMode() {
        return this.targetMode.is(MODE_RANGE);
    }

    private void processTarget(LivingEntity enemy, long now) {
        List<Packet<ClientGamePacketListener>> pending = List.of();
        synchronized (this.packetLock) {
            if (!this.shouldBacktrackLocked(enemy, now)) {
                return;
            }
            if (enemy != this.target) {
                pending = this.drainAllLocked();
                this.target = enemy;
                this.trackedPosition = enemy.position();
            }
            this.backtracking = true;
        }
        this.handlePackets(pending);
    }

    private boolean shouldBacktrackLocked(LivingEntity candidate, long now) {
        if (!this.isValidTarget(candidate)) {
            return false;
        }

        double distance = candidate.getBoundingBox().distanceToSqr(mc.player.getEyePosition());
        double min = Math.min(this.minRange.getValue().doubleValue(), this.maxRange.getValue().doubleValue());
        double max = Math.max(this.minRange.getValue().doubleValue(), this.maxRange.getValue().doubleValue());
        boolean inRange = distance >= min * min && distance <= max * max;
        if (inRange) {
            this.lastInRangeAt = now;
        }

        boolean withinTrackingBuffer = this.lastInRangeAt != Long.MIN_VALUE
                && now - this.lastInRangeAt <= this.trackingBuffer.getValue().longValue();
        boolean attackedRecently = this.lastAttackAt != Long.MIN_VALUE
                && now - this.lastAttackAt <= this.lastAttackTime.getValue().longValue();

        return (inRange || withinTrackingBuffer)
                && mc.player.tickCount > 10
                && this.chancePassed
                && now >= this.nextAllowedAt
                && attackedRecently
                && !this.isVelocityActive()
                && (!this.pauseOnHurtTime.getValue()
                        || candidate.hurtTime < this.hurtTime.getValue().intValue());
    }

    private boolean isValidTarget(LivingEntity candidate) {
        if (candidate == mc.player || !candidate.isAlive() || candidate.isDeadOrDying() || candidate.isRemoved()) {
            return false;
        }
        if (candidate.level() != mc.level || (EpsilonAntiBot.INSTANCE != null
                && EpsilonAntiBot.INSTANCE.isBot(candidate))) {
            return false;
        }
        if (candidate instanceof Player player && EpsilonClientSetting.INSTANCE != null
                && EpsilonClientSetting.INSTANCE.isFriendly(player)) {
            return false;
        }
        return true;
    }

    private LivingEntity findRangeTarget() {
        double min = Math.min(this.minRange.getValue().doubleValue(), this.maxRange.getValue().doubleValue());
        double max = Math.max(this.minRange.getValue().doubleValue(), this.maxRange.getValue().doubleValue());
        double minSquared = min * min;
        double maxSquared = max * max;
        Vec3 eyePosition = mc.player.getEyePosition();
        LivingEntity nearest = null;
        double nearestDistance = Double.MAX_VALUE;

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand) {
                continue;
            }
            if (!this.isValidTarget(living) || !this.isEnabledRangeTarget(living)) {
                continue;
            }

            double distance = living.getBoundingBox().distanceToSqr(eyePosition);
            if (distance < minSquared || distance > maxSquared || distance >= nearestDistance) {
                continue;
            }
            nearest = living;
            nearestDistance = distance;
        }
        return nearest;
    }

    private boolean isEnabledRangeTarget(LivingEntity entity) {
        if (entity instanceof Player) {
            return this.players.getValue() && (this.invisible.getValue() || !entity.isInvisible());
        }
        if (entity instanceof Villager) {
            return this.villagers.getValue();
        }
        if (entity instanceof Monster) {
            return this.mobs.getValue();
        }
        if (entity instanceof Animal) {
            return this.animals.getValue();
        }

        MobCategory category = entity.getType().getCategory();
        return switch (category) {
            case AMBIENT, WATER_AMBIENT -> this.ambient.getValue();
            case WATER_CREATURE, AXOLOTLS, UNDERGROUND_WATER_CREATURE -> this.water.getValue();
            default -> this.others.getValue();
        };
    }

    private boolean isPassThrough(Packet<?> packet) {
        if (packet instanceof ClientboundSystemChatPacket || packet instanceof ClientboundPlayerChatPacket) {
            return true;
        }
        return packet instanceof ClientboundSoundPacket sound && sound.getSound().value() == SoundEvents.PLAYER_HURT;
    }

    private Vec3 trackTargetPosition(Packet<?> packet) {
        if (this.target == null) {
            return null;
        }
        Vec3 position = this.trackSinglePacket(packet);

        if (packet instanceof BundlePacket<?> bundle) {
            for (Packet<?> subPacket : bundle.subPackets()) {
                Vec3 subPosition = this.trackSinglePacket(subPacket);
                if (subPosition != null) {
                    position = subPosition;
                }
            }
        }
        return position;
    }

    private Vec3 trackSinglePacket(Packet<?> packet) {
        Vec3 position;
        if (packet instanceof ClientboundMoveEntityPacket movement
                && movement.hasPosition() && movement.getEntity(mc.level) == this.target) {
            position = decodeRelative(this.trackedPosition, movement.getXa(), movement.getYa(), movement.getZa());
        } else if (packet instanceof ClientboundTeleportEntityPacket teleport
                && teleport.getId() == this.target.getId()) {
            position = new Vec3(teleport.getX(), teleport.getY(), teleport.getZ());
        } else {
            return null;
        }

        this.trackedPosition = position;
        return position;
    }

    private boolean isServerPositionCloser(Vec3 serverPosition) {
        if (this.target == null) {
            return false;
        }
        Vec3 eyePosition = mc.player.getEyePosition();
        AABB currentBox = this.target.getBoundingBox();
        AABB serverBox = currentBox.move(serverPosition.subtract(this.target.position()));
        return serverBox.distanceToSqr(eyePosition) < currentBox.distanceToSqr(eyePosition);
    }

    private void clearAndReplay(boolean applyCooldown) {
        List<Packet<ClientGamePacketListener>> pending;
        synchronized (this.packetLock) {
            pending = this.drainAllLocked();
            this.clearTargetLocked(applyCooldown);
        }
        this.handlePackets(pending);
    }

    private void clearWithoutReplay() {
        synchronized (this.packetLock) {
            this.packetQueue.clear();
            this.resetStateLocked(false);
        }
    }

    private void resetStateLocked(boolean resetTimers) {
        this.target = null;
        this.trackedPosition = Vec3.ZERO;
        this.backtracking = false;
        this.lastInRangeAt = Long.MIN_VALUE;
        if (resetTimers) {
            this.lastAttackAt = Long.MIN_VALUE;
            this.nextAllowedAt = 0L;
        }
    }

    private void clearTargetLocked(boolean applyCooldown) {
        if (this.target != null && applyCooldown) {
            this.nextAllowedAt = System.currentTimeMillis()
                    + randomBetween(this.nextBacktrackMin.getValue().intValue(), this.nextBacktrackMax.getValue().intValue());
        }
        this.target = null;
        this.trackedPosition = Vec3.ZERO;
        this.backtracking = false;
        this.lastInRangeAt = Long.MIN_VALUE;
    }

    private List<Packet<ClientGamePacketListener>> drainExpiredLocked(long timestamp) {
        if (this.packetQueue.isEmpty() || this.packetQueue.peekFirst().timestamp() > timestamp) {
            return List.of();
        }

        List<Packet<ClientGamePacketListener>> pending = new ArrayList<>();
        while (!this.packetQueue.isEmpty() && this.packetQueue.peekFirst().timestamp() <= timestamp) {
            pending.add(this.packetQueue.removeFirst().packet());
        }
        return pending;
    }

    private List<Packet<ClientGamePacketListener>> drainAllLocked() {
        if (this.packetQueue.isEmpty()) {
            return List.of();
        }

        List<Packet<ClientGamePacketListener>> pending = new ArrayList<>(this.packetQueue.size());
        while (!this.packetQueue.isEmpty()) {
            pending.add(this.packetQueue.removeFirst().packet());
        }
        return pending;
    }

    private List<Packet<ClientGamePacketListener>> drainAllIncludingLocked(Packet<ClientGamePacketListener> packet) {
        List<Packet<ClientGamePacketListener>> pending = new ArrayList<>(this.packetQueue.size() + 1);
        while (!this.packetQueue.isEmpty()) {
            pending.add(this.packetQueue.removeFirst().packet());
        }
        pending.add(packet);
        return pending;
    }

    private void handlePackets(List<Packet<ClientGamePacketListener>> packets) {
        ClientPacketListener listener = mc.getConnection();
        if (listener == null) {
            return;
        }
        for (Packet<ClientGamePacketListener> packet : packets) {
            packet.handle(listener);
        }
    }

    private boolean isVelocityActive() {
        if (!ClientBase.delayPackets.isEmpty()) {
            return true;
        }
        EpsilonVelocity velocity = EpsilonVelocity.INSTANCE;
        return velocity != null && velocity.blocksBacktrack();
    }

    private boolean rollChance() {
        return ThreadLocalRandom.current().nextInt(100) < this.chance.getValue().intValue();
    }

    private static int randomBetween(int first, int second) {
        int min = Math.min(first, second);
        int max = Math.max(first, second);
        return min == max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private static Vec3 decodeRelative(Vec3 base, short x, short y, short z) {
        double decodedX = x == 0 ? base.x : (Math.round(base.x * 4096.0) + x) / 4096.0;
        double decodedY = y == 0 ? base.y : (Math.round(base.y * 4096.0) + y) / 4096.0;
        double decodedZ = z == 0 ? base.z : (Math.round(base.z * 4096.0) + z) / 4096.0;
        return new Vec3(decodedX, decodedY, decodedZ);
    }

    private record QueuedPacket(Packet<ClientGamePacketListener> packet, long timestamp) {
    }
}
