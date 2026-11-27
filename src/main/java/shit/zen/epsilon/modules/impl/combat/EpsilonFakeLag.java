package shit.zen.epsilon.modules.impl.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MilkBucketItem;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.PacketUtil;
import shit.zen.utils.rotation.RotationHandler;

/**
 * 假延迟（FakeLag）：拦下自己发出的包，延迟 Delay Min~Delay Max 毫秒后成批补发。
 *
 * <p>命中 flush 条件时先补发旧包再放行当前包，保证补发不丢包、不乱序；
 * 因自身动作补发时额外补一发当前位置与朝向，消除服务端用旧位置判定造成的 reach / hitbox 窗口。</p>
 */
public class EpsilonFakeLag extends Module {

    public static EpsilonFakeLag INSTANCE;

    private enum Mode {
        Constant,
        Dynamic
    }

    private final NumberSetting rangeMin = new NumberSetting("Range Min", 3.0, 0.0, 10.0, 0.1);
    private final NumberSetting rangeMax = new NumberSetting("Range Max", 4.5, 0.0, 10.0, 0.1);
    private final NumberSetting delayMin = new NumberSetting("Delay Min", 50, 0, 1000, 5);
    private final NumberSetting delayMax = new NumberSetting("Delay Max", 155, 0, 1000, 5);
    private final NumberSetting recoilTime = new NumberSetting("Recoil Time", 39, 0, 1000, 5);
    private final ModeSetting mode = new ModeSetting("Mode", Mode.Constant.name(), Mode.Dynamic.name()).withDefault(Mode.Dynamic.name());
    private final BooleanSetting flushOnEntityInteract = new BooleanSetting("Flush On Entity Interact", true);
    private final BooleanSetting flushOnBlockInteract = new BooleanSetting("Flush On Block Interact", false);
    private final BooleanSetting flushOnAction = new BooleanSetting("Flush On Action", false);

    private final ConcurrentLinkedQueue<Packet<?>> packets = new ConcurrentLinkedQueue<>();

    private long holdStartAt;
    private int nextDelay;
    private boolean isEnemyNearby;
    private Vec3 heldPosition;

    public EpsilonFakeLag() {
        super("Fake Lag", Category.COMBAT);
        INSTANCE = this;
    }

    public String getInfo() {
        return packets.isEmpty() ? null : System.currentTimeMillis() - holdStartAt + "ms";
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        releaseAll();
        resetState();
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        isEnemyNearby = nearestEnemyDistance(mc.player.position())
                <= Math.max(rangeMin.getValue().doubleValue(), rangeMax.getValue().doubleValue());
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        clearWithoutReplay();
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        clearWithoutReplay();
    }

    @EventTarget(value = EventPriority.HIGH)
    public void onPacketSend(PacketEvent event) {
        // PacketEvent is dispatched for both directions; isIncoming() is true
        // for receive events, which must never be held or cancelled here.
        if (event.isIncoming()) return;
        if (mc.player == null || mc.level == null) {
            clearWithoutReplay();
            return;
        }

        Packet<?> packet = event.getPacket();
        // 连接握手包必须立刻发出，压住会让登录流程卡死。
        if (packet instanceof ClientIntentionPacket) return;

        // 死亡、水中、开着界面时不压包；已压的包立即补发，避免新旧包乱序。
        if (mc.player.isDeadOrDying() || mc.player.isInWater() || mc.screen != null) {
            releaseAll();
            return;
        }

        if (shouldFlushOnSend(packet)) {
            releaseAllAndSyncPosition();
            return;
        }

        // 超过随机延时：补发全部已压包（releaseAll 内重抽下一次延时）、本次放行。
        if (!packets.isEmpty() && System.currentTimeMillis() - holdStartAt >= nextDelay) {
            releaseAll();
            return;
        }

        // 刚补发过的 Recoil Time 内不再开始新一批压包；队列非空说明正在压包，不能在这里中断补发判定。
        if (packets.isEmpty()
                && System.currentTimeMillis() - holdStartAt < recoilTime.getValue().longValue()) return;

        // 正在使用非食物 / 药水 / 牛奶类物品（弓、盾、望远镜等）时不压包。
        if (isUsingNonConsumable()) {
            releaseAll();
            return;
        }

        // Dynamic 模式仅在有敌人且压包更有利时压包，一旦决定不压就把已压的包补发掉。
        if (mode.is(Mode.Dynamic.name()) && !shouldLagDynamic()) {
            releaseAll();
            return;
        }

        event.setCancelled(true);
        if (packets.isEmpty()) holdStartAt = System.currentTimeMillis();
        if (heldPosition == null) heldPosition = mc.player.position();
        packets.add(packet);
    }

    @EventTarget(value = EventPriority.HIGH)
    public void onPacketReceive(PacketEvent event) {
        if (!isEnabled()) return;
        if (mc.player == null || mc.level == null) {
            clearWithoutReplay();
            return;
        }
        if (!event.isIncoming()) return;

        Packet<?> packet = event.getPacket();

        // 服务端传送、自身击退、自身爆炸击退、生命值变化：立刻补发，防止拉回与伤害被本地滞后掩盖。
        if (packet instanceof ClientboundPlayerPositionPacket || packet instanceof ClientboundSetHealthPacket) {
            releaseAll();
            return;
        }

        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            if (motion.getId() == mc.player.getId() && !Vec3.ZERO.equals(motionOf(motion))) {
                releaseAll();
            }
            return;
        }

        if (packet instanceof ClientboundExplodePacket explosion) {
            Vec3 knockback = new Vec3(
                    explosion.getKnockbackX(), explosion.getKnockbackY(), explosion.getKnockbackZ());
            if (!Vec3.ZERO.equals(knockback)) {
                releaseAll();
            }
        }
    }

    /** 判断当前发出的包是否需要立刻补发队列中已压的包。 */
    private boolean shouldFlushOnSend(Packet<?> packet) {
        if (flushOnEntityInteract.getValue()
                && (packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundTeleportToEntityPacket
                || packet instanceof ServerboundSwingPacket)) {
            return true;
        }

        if (flushOnBlockInteract.getValue()
                && (packet instanceof ServerboundUseItemOnPacket || packet instanceof ServerboundSignUpdatePacket)) {
            return true;
        }

        if (flushOnAction.getValue() && packet instanceof ServerboundPlayerActionPacket) {
            return true;
        }

        // 资源包应答必须在服务端等待超时前送达。
        return packet instanceof ServerboundResourcePackPacket;
    }

    /** Dynamic 模式的压包条件：敌人附近、服务端所见位置不比自己更近、且未与敌人碰撞箱相交。 */
    private boolean shouldLagDynamic() {
        if (!isEnemyNearby) return false;
        if (heldPosition == null) return true;

        List<AbstractClientPlayer> enemies = nearbyEnemies(heldPosition);
        if (enemies.isEmpty()) return false;

        AABB serverBox = mc.player.getDimensions(mc.player.getPose()).makeBoundingBox(heldPosition);
        double serverDistance = Double.MAX_VALUE;
        double clientDistance = Double.MAX_VALUE;

        for (AbstractClientPlayer enemy : enemies) {
            if (enemy.getBoundingBox().intersects(serverBox)) return false;
            serverDistance = Math.min(serverDistance, enemy.position().distanceTo(heldPosition));
            clientDistance = Math.min(clientDistance, enemy.position().distanceTo(mc.player.position()));
        }

        return serverDistance >= clientDistance;
    }

    /** 收集以 {@code pos} 为中心、Range Max 范围内的敌人。 */
    private List<AbstractClientPlayer> nearbyEnemies(Vec3 pos) {
        double range = Math.max(rangeMin.getValue().doubleValue(), rangeMax.getValue().doubleValue());
        List<AbstractClientPlayer> enemies = new ArrayList<>();
        for (AbstractClientPlayer player : mc.level.players()) {
            if (isValidEnemy(player) && player.position().distanceTo(pos) <= range) {
                enemies.add(player);
            }
        }
        return enemies;
    }

    /** 到最近敌人的距离，没有敌人时返回 {@link Double#MAX_VALUE}。 */
    private double nearestEnemyDistance(Vec3 pos) {
        double nearest = Double.MAX_VALUE;
        for (AbstractClientPlayer player : mc.level.players()) {
            if (isValidEnemy(player)) {
                nearest = Math.min(nearest, player.position().distanceTo(pos));
            }
        }
        return nearest;
    }

    /** 排除自身、假人、好友及队友。 */
    private boolean isValidEnemy(AbstractClientPlayer player) {
        if (player == mc.player || !player.isAlive() || player.isDeadOrDying()) return false;
        if (EpsilonAntiBot.INSTANCE != null && EpsilonAntiBot.INSTANCE.isBot(player)) return false;
        return EpsilonClientSetting.INSTANCE == null || !EpsilonClientSetting.INSTANCE.isFriendly(player);
    }

    /** 当前是否正在使用非食物 / 药水 / 牛奶类物品。1.20.1 用物品类型与 isEdible 代替 DataComponents。 */
    private boolean isUsingNonConsumable() {
        if (!mc.player.isUsingItem()) return false;
        ItemStack useItem = mc.player.getUseItem();
        return !useItem.isEdible()
                && !(useItem.getItem() instanceof PotionItem)
                && !(useItem.getItem() instanceof MilkBucketItem);
    }

    /** 1.20.1 的 ClientboundSetEntityMotionPacket 以 1/8000 的整数保存速度向量。 */
    private static Vec3 motionOf(ClientboundSetEntityMotionPacket packet) {
        return new Vec3(packet.getXa() / 8000.0, packet.getYa() / 8000.0, packet.getZa() / 8000.0);
    }

    /** 按入队顺序补发队列中的全部数据包，重置位置/计时状态并重抽下一次延时。 */
    private void releaseAll() {
        Packet<?> packet;
        while ((packet = packets.poll()) != null) {
            sendNoEvent(packet);
        }
        heldPosition = null;
        holdStartAt = System.currentTimeMillis();
        nextDelay = randomBetween(delayMin.getValue().intValue(), delayMax.getValue().intValue());
    }

    /** 因自身动作补发时，再补一发当前坐标 + 托管朝向。 */
    private void releaseAllAndSyncPosition() {
        releaseAll();
        if (mc.player == null) return;

        Rot2f rotation = currentRotation();
        Vec3 pos = mc.player.position();
        sendNoEvent(new ServerboundMovePlayerPacket.PosRot(
                pos.x, pos.y, pos.z,
                rotation.getYaw(),
                Mth.clamp(rotation.getPitch(), -90.0f, 90.0f),
                mc.player.onGround()
        ));
    }

    /** 托管转向生效时用托管值，否则用玩家真实朝向。 */
    private static Rot2f currentRotation() {
        if (RotationHandler.isRotating && RotationHandler.targetRotation != null) {
            return new Rot2f(
                    RotationHandler.targetRotation.getYaw(),
                    RotationHandler.targetRotation.getPitch()
            );
        }
        return new Rot2f(mc.player.getYRot(), mc.player.getXRot());
    }

    /** 通过 OpenZen 的 bypass 队列发送，避免补发包再次触发 PacketEvent 被自己压住。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void sendNoEvent(Packet<?> packet) {
        PacketUtil.sendQueued((Packet<ServerGamePacketListener>) packet);
    }

    /** 断线/换世界/玩家为空时只丢弃状态，绝不补发上一条连接的包。 */
    private void clearWithoutReplay() {
        packets.clear();
        heldPosition = null;
        isEnemyNearby = false;
        holdStartAt = System.currentTimeMillis();
    }

    private void resetState() {
        packets.clear();
        heldPosition = null;
        isEnemyNearby = false;
        holdStartAt = System.currentTimeMillis();
        nextDelay = randomBetween(delayMin.getValue().intValue(), delayMax.getValue().intValue());
    }

    private static int randomBetween(int first, int second) {
        int min = Math.min(first, second);
        int max = Math.max(first, second);
        return min == max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }
}
