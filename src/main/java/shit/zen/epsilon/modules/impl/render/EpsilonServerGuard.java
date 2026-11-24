package shit.zen.epsilon.modules.impl.render;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.Paint;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.ChatUtil;

/**
 * Epsilon Server Guard ported to MC 1.20.1 / OpenZen.
 *
 * <p>Only incoming packets are observed; no packet is generated or modified. Four independent
 * warnings are produced: the server rolling back a block we just placed, the server never
 * broadcasting the hurt animation for one of our attacks, an anti-cheat setback, and players
 * that are not in the server's online list ("bots"). Every trigger emits a separate red chat
 * message and lights a blinking gradient band around the whole screen edge.</p>
 *
 * <p>Version differences: Epsilon's {@code ClientboundPlayerRotationPacket} does not exist in
 * 1.20.1 (yaw/pitch travel inside {@link ClientboundPlayerPositionPacket} with
 * {@link RelativeMovement} flags), and {@code ServerboundAttackPacket} is represented by
 * {@link ServerboundInteractPacket}'s ATTACK action. The Lumin {@code RectRenderer} is replaced
 * by OpenZen's {@link DrawContext} gradient quads, delivered by {@link GlRenderEvent}.</p>
 */
public class EpsilonServerGuard extends Module {

    public static EpsilonServerGuard INSTANCE;

    private final BooleanSetting swallowBlock = new BooleanSetting("Swallow Block", true);
    private final BooleanSetting swallowAttack = new BooleanSetting("Swallow Attack", true);
    private final BooleanSetting rubberbandWarning = new BooleanSetting("Rubberband Warning", true);
    private final NumberSetting rubberbandRange = new NumberSetting("Rubberband Range", 8.0, 1.0, 32.0, 0.5);
    private final BooleanSetting botWarning = new BooleanSetting("Bot Warning", true);
    private final BooleanSetting tabListCheck = new BooleanSetting("Tab List Check", false);
    private final NumberSetting botRange = new NumberSetting("Bot Range", 64.0, 8.0, 128.0, 4.0);
    private final NumberSetting alertCooldown = new NumberSetting("Alert Cooldown", 0, 0, 5000, 50);

    private final BooleanSetting flash = new BooleanSetting("Flash", true);
    private final NumberSetting flashDuration = new NumberSetting("Flash Duration", 1200, 200, 5000, 100);
    private final NumberSetting flashThickness = new NumberSetting("Flash Thickness", 0.30, 0.05, 1.0, 0.05);
    private final ColorSetting flashColor = new ColorSetting("Flash Color", new Color(255, 42, 42, 255), () -> true);

    /** Recently placed block positions -> placement time (ms). */
    private final Map<BlockPos, Long> placedBlocks = new HashMap<>();
    /** Attack packets sent, with no hurt animation seen yet -> send time (ms). */
    private final Map<Integer, Long> pendingAttacks = new HashMap<>();
    /** Entity ids already reported as bots, so one player does not spam the chat. */
    private final Set<Integer> warnedBots = new HashSet<>();
    /** Per-type alert counters, used as the message sequence number. */
    private final Map<String, Integer> counters = new HashMap<>();
    /** Per-type last alert time (ms), used for the optional cooldown. */
    private final Map<String, Long> lastAlertAt = new HashMap<>();

    /** Last alert time (ms); the screen-edge glow counts down from here. */
    private long flashStartAt = 0L;

    private static final long PLACED_TTL_MS = 3_000L;
    private static final long ATTACK_TIMEOUT_MS = 1_000L;
    private static final int JOIN_GRACE_TICKS = 20;
    /** Ignore look changes below this angle (degrees): those are ordinary sync packets. */
    private static final float ROTATION_EPSILON = 0.01f;

    private static final String KEY_BLOCK = "block";
    private static final String KEY_ATTACK = "attack";
    private static final String KEY_RUBBERBAND = "rubberband";
    private static final String KEY_BOT = "bot";

    /** 1.20.1 has no public attack-target accessor on ServerboundInteractPacket. */
    private static final Field INTERACT_ENTITY_ID = locateInteractEntityId();

    private static Field locateInteractEntityId() {
        for (Field field : ServerboundInteractPacket.class.getDeclaredFields()) {
            if (field.getType() == int.class && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                return field;
            }
        }
        throw new IllegalStateException("ServerboundInteractPacket entity id field not found");
    }

    public EpsilonServerGuard() {
        super("Server Guard", Category.RENDER);
        INSTANCE = this;
    }

    /**
     * Highest priority so position packets are seen before modules such as FakeLag can delay
     * or cancel them. The incoming half is dispatched on the netty thread, so all shared state
     * is marshalled back onto the client thread (as in the original module).
     */
    @EventTarget(value = EventPriority.HIGHEST)
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) return;
        Packet<?> packet = event.getPacket();
        if (event.isIncoming()) {
            handleIncoming(packet);
        } else {
            handleOutgoing(packet);
        }
    }

    private void handleOutgoing(Packet<?> packet) {
        if (swallowBlock.getValue() && packet instanceof ServerboundUseItemOnPacket placement) {
            BlockHitResult hit = placement.getHitResult();
            if (hit == null || hit.getType() == HitResult.Type.MISS) return;
            BlockPos pos = hit.getBlockPos().immutable();
            mc.execute(() -> placedBlocks.put(pos, System.currentTimeMillis()));
            return;
        }

        if (swallowAttack.getValue() && packet instanceof ServerboundInteractPacket interact) {
            int entityId = attackTargetId(interact);
            if (entityId < 0) return;
            mc.execute(() -> pendingAttacks.put(entityId, System.currentTimeMillis()));
        }
    }

    private static int attackTargetId(ServerboundInteractPacket packet) {
        boolean[] attack = new boolean[1];
        packet.dispatch(new ServerboundInteractPacket.Handler() {
            @Override
            public void onInteraction(InteractionHand hand) {
            }

            @Override
            public void onInteraction(InteractionHand hand, Vec3 pos) {
            }

            @Override
            public void onAttack() {
                attack[0] = true;
            }
        });
        if (!attack[0]) return -1;
        try {
            return INTERACT_ENTITY_ID.getInt(packet);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read attack target entity id", e);
        }
    }

    private void handleIncoming(Packet<?> packet) {
        if (swallowBlock.getValue() && packet instanceof ClientboundBlockUpdatePacket update) {
            BlockPos pos = update.getPos().immutable();
            BlockState state = update.getBlockState();
            mc.execute(() -> onBlockUpdate(pos, state));
            return;
        }

        if (swallowAttack.getValue() && packet instanceof ClientboundHurtAnimationPacket hurt) {
            int entityId = hurt.id();
            mc.execute(() -> pendingAttacks.remove(entityId));
            return;
        }

        if (rubberbandWarning.getValue() && packet instanceof ClientboundPlayerPositionPacket position) {
            double x = position.getX();
            double y = position.getY();
            double z = position.getZ();
            float yRot = position.getYRot();
            float xRot = position.getXRot();
            Set<RelativeMovement> relatives = EnumSet.noneOf(RelativeMovement.class);
            relatives.addAll(position.getRelativeArguments());
            mc.execute(() -> onSetback(x, y, z, yRot, xRot, relatives));
        }
    }

    /** Reads only the packet state: the client world has not applied the update yet. */
    private void onBlockUpdate(BlockPos pos, BlockState state) {
        Long placedAt = placedBlocks.remove(pos);
        if (placedAt == null) return;

        boolean passable = state == null || state.isAir() || state.canBeReplaced();
        if (!passable) return;

        alert(KEY_BLOCK, "服务器吞方块", String.format(Locale.ROOT,
                "位置 %d, %d, %d（发出 %d ms 后被服务端回成空气）",
                pos.getX(), pos.getY(), pos.getZ(), System.currentTimeMillis() - placedAt));
    }

    /**
     * 1.20.1 carries both the position correction and the forced look in one packet. Relative
     * coordinates are resolved against the local player, matching the server's own semantics.
     */
    private void onSetback(double packetX, double packetY, double packetZ,
                           float packetYRot, float packetXRot, Set<RelativeMovement> relatives) {
        if (mc.player.tickCount < JOIN_GRACE_TICKS) return;

        double targetX = relatives.contains(RelativeMovement.X) ? mc.player.getX() + packetX : packetX;
        double targetY = relatives.contains(RelativeMovement.Y) ? mc.player.getY() + packetY : packetY;
        double targetZ = relatives.contains(RelativeMovement.Z) ? mc.player.getZ() + packetZ : packetZ;
        float targetYaw = relatives.contains(RelativeMovement.Y_ROT)
                ? mc.player.getYRot() + packetYRot : packetYRot;
        float targetPitch = relatives.contains(RelativeMovement.X_ROT)
                ? mc.player.getXRot() + packetXRot : packetXRot;

        Vec3 local = mc.player.position();
        double distance = local.distanceTo(new Vec3(targetX, targetY, targetZ));

        // A zero-distance packet is the ordinary position confirmation servers send; a very
        // large delta is a teleport (/spawn, dimension change), not an anti-cheat correction.
        if (distance >= 0.05D && distance <= rubberbandRange.getValue().doubleValue()) {
            alert(KEY_RUBBERBAND, "服务器回弹", String.format(Locale.ROOT,
                    "被拉回 (%.2f, %.2f, %.2f)，与本地相差 %.2f 格",
                    targetX, targetY, targetZ, distance));
            return;
        }

        // Replaces Epsilon's separate ClientboundPlayerRotationPacket branch.
        float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - mc.player.getYRot()));
        float pitchDiff = Math.abs(targetPitch - mc.player.getXRot());
        if (yawDiff > ROTATION_EPSILON || pitchDiff > ROTATION_EPSILON) {
            alert(KEY_RUBBERBAND, "服务器回弹", String.format(Locale.ROOT,
                    "服务端强行扭转视角 -> yaw %.1f / pitch %.1f", targetYaw, targetPitch));
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();

        if (swallowBlock.getValue() && !placedBlocks.isEmpty()) {
            placedBlocks.values().removeIf(at -> now - at > PLACED_TTL_MS);
        }
        if (swallowAttack.getValue() && !pendingAttacks.isEmpty()) {
            checkSwallowedAttacks(now);
        }
        if (botWarning.getValue()) {
            scanBots();
        }
    }

    private void checkSwallowedAttacks(long now) {
        Iterator<Map.Entry<Integer, Long>> iterator = pendingAttacks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, Long> entry = iterator.next();
            long elapsed = now - entry.getValue();
            if (elapsed <= ATTACK_TIMEOUT_MS) continue;

            int entityId = entry.getKey();
            iterator.remove();

            Entity target = mc.level.getEntity(entityId);
            alert(KEY_ATTACK, "服务器吞刀", target == null
                    ? String.format(Locale.ROOT, "目标 id=%d 已不可见，攻击包发出 %d ms 无受伤反馈",
                    entityId, elapsed)
                    : String.format(Locale.ROOT, "目标 %s（%.2f 格）攻击包发出 %d ms 无受伤反馈",
                    target.getName().getString(), mc.player.distanceTo(target), elapsed));
        }
    }

    /** Same bot condition as Epsilon AntiBot's Default mode plus its "Not In Tab List" check. */
    private void scanBots() {
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) return;

        // Entity ids are reused; release the warning once the old entity has unloaded.
        warnedBots.removeIf(id -> mc.level.getEntity(id) == null);

        double range = botRange.getValue().doubleValue();
        double rangeSquared = range * range;

        for (AbstractClientPlayer player : mc.level.players()) {
            if (player == mc.player) continue;
            if (mc.player.distanceToSqr(player) > rangeSquared) continue;
            if (!isBot(connection, player)) continue;
            if (!warnedBots.add(player.getId())) continue;

            alert(KEY_BOT, "服务器假人", String.format(Locale.ROOT, "%s（%.2f 格）不在服务端玩家列表",
                    player.getName().getString(), mc.player.distanceTo(player)));
        }
    }

    private boolean isBot(ClientPacketListener connection, Player player) {
        UUID uuid = player.getUUID();
        if (!connection.getOnlinePlayerIds().contains(uuid)) return true;
        if (!tabListCheck.getValue()) return false;

        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            if (info.getProfile().getId().equals(uuid)) return false;
        }
        return true;
    }

    /**
     * Four gradient bands around the whole screen edge, fading towards the centre. Strength is
     * the remaining lifetime multiplied by a sine pulse, exactly as in the original module.
     */
    @EventTarget
    public void onRender(GlRenderEvent event) {
        if (mc.player == null || mc.level == null || !flash.getValue() || flashStartAt == 0L) return;

        long now = System.currentTimeMillis();
        long elapsed = now - flashStartAt;
        int duration = flashDuration.getValue().intValue();
        if (duration <= 0 || elapsed < 0 || elapsed > duration) return;

        float life = 1.0f - (float) elapsed / duration;
        float blink = 0.35f + 0.65f * Math.abs((float) Math.sin(now * 0.012D));

        Color base = flashColor.getValue();
        int alpha = Mth.clamp((int) (base.getAlpha() * life * blink), 0, 255);
        if (alpha <= 2) return;

        int edge = argb(base, alpha);
        int inner = argb(base, 0);

        float width = (float) mc.getWindow().getGuiScaledWidth();
        float height = (float) mc.getWindow().getGuiScaledHeight();
        float band = Math.max(0.0f, Math.min(width, height) * flashThickness.getValue().floatValue());
        if (band <= 0.0f) return;

        DrawContext drawContext = event.drawContext();
        try (Paint paint = new Paint()) {
            paint.setGradCoords(new Paint.GradientCoords(0.0f, 0.0f, 0.0f, band, edge, inner));
            drawContext.drawRectXYWH(0.0f, 0.0f, width, band, paint);

            paint.setGradCoords(new Paint.GradientCoords(0.0f, height - band, 0.0f, height, inner, edge));
            drawContext.drawRectXYWH(0.0f, height - band, width, band, paint);

            paint.setGradCoords(new Paint.GradientCoords(0.0f, 0.0f, band, 0.0f, edge, inner));
            drawContext.drawRectXYWH(0.0f, 0.0f, band, height, paint);

            paint.setGradCoords(new Paint.GradientCoords(width - band, 0.0f, width, 0.0f, inner, edge));
            drawContext.drawRectXYWH(width - band, 0.0f, band, height, paint);
        }
    }

    private static int argb(Color color, int alpha) {
        return (alpha << 24) | (color.getRed() << 16) | (color.getGreen() << 8) | color.getBlue();
    }

    /** Always a fresh, uncollapsed red chat message; the cooldown is opt-in (default 0). */
    private void alert(String key, String title, String detail) {
        long now = System.currentTimeMillis();
        int cooldown = alertCooldown.getValue().intValue();
        Long last = lastAlertAt.get(key);
        if (cooldown > 0 && last != null && now - last < cooldown) return;
        lastAlertAt.put(key, now);

        int count = counters.merge(key, 1, Integer::sum);
        MutableComponent message = Component.empty()
                .append(Component.literal("⚠ " + title + " #" + count).withStyle(ChatFormatting.RED))
                .append(Component.literal(" " + detail).withStyle(ChatFormatting.RED));

        ChatUtil.addMessage(message);
        flashStartAt = now;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetState();
    }

    private void resetState() {
        placedBlocks.clear();
        pendingAttacks.clear();
        warnedBots.clear();
        counters.clear();
        lastAlertAt.clear();
        flashStartAt = 0L;
    }
}
