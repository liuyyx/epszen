package shit.zen.epsilon.modules.impl.combat;

import java.lang.reflect.Method;
import java.awt.Color;
import java.util.TimerTask;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Packet Mine module to OpenZen / Minecraft 1.20.1.
 *
 * <p>The 26.2 {@code StartDestroyBlockEvent} is expressed by cancelling the
 * outgoing {@link ServerboundPlayerActionPacket} {@code START_DESTROY_BLOCK} on
 * {@link PacketEvent}. {@code Render3DScheduler} queues are replaced with direct
 * {@link RenderUtil} drawing inside {@link RenderEvent}. Everything else keeps
 * the original settings, damage model and behaviour branches.
 */
public class EpsilonPacketMine extends Module {

    public static EpsilonPacketMine INSTANCE;

    private static Method predictionHandlerMethod;

    private enum SwitchMode {
        None,
        Delay,
        Silent
    }

    private enum RenderMode {
        Box,
        Normal,
        Shrink,
        Grow
    }

    private final BooleanSetting usingPause = new BooleanSetting("Pause On Use", true);
    private final BooleanSetting onlyMain = new BooleanSetting("Only Main", true, usingPause::getValue);
    private final ModeSetting switchMode = new ModeSetting("Switch Mode", "None", "Delay", "Silent").withDefault("Silent");
    private final NumberSetting range = new NumberSetting("Range", 6, 0, 12, 1);
    private final NumberSetting maxBreaks = new NumberSetting("Try Break Time", 6, 0, 10, 1);
    private final BooleanSetting farCancel = new BooleanSetting("Far Cancel", true);
    private final BooleanSetting swing = new BooleanSetting("Swing Hand", true);
    private final BooleanSetting instantMine = new BooleanSetting("Instant Mine", true);
    private final NumberSetting instantDelay = new NumberSetting("Instant Delay", 10, 0, 1000, 10);
    private final BooleanSetting fastBypass = new BooleanSetting("Fast Bypass", true);
    private final BooleanSetting doubleBreak = new BooleanSetting("Double Break", false);
    private final BooleanSetting checkGround = new BooleanSetting("Check Ground", true);
    private final BooleanSetting bypassGround = new BooleanSetting("Bypass Ground", false);
    private final BooleanSetting clientRemove = new BooleanSetting("Client Remove", true);
    private final NumberSetting switchDamage = new NumberSetting("Switch Damage", 95, 0, 100, 1);
    private final NumberSetting switchTime = new NumberSetting("Switch Time", 100, 0, 1000, 10);
    private final NumberSetting mineDelay = new NumberSetting("Mine Delay", 300, 0, 1000, 10);
    private final NumberSetting packetDelay = new NumberSetting("Packet Delay", 200, 0, 1000, 10);
    private final NumberSetting mineDamage = new NumberSetting("Damage", 0.8, 0.0, 2.0, 0.05);

    private final ModeSetting renderMode = new ModeSetting("Render Mode", "Box", "Normal", "Shrink", "Grow").withDefault("Shrink");
    private final BooleanSetting fading = new BooleanSetting("Fading", true);
    private final NumberSetting renderTime = new NumberSetting("Render Time", 0.1, 0.0, 5, 0.1, fading::getValue);
    private final NumberSetting fadeTime = new NumberSetting("Fade Time", 0.2, 0.0, 5, 0.1, fading::getValue);
    private final ColorSetting fadeSideColor = new ColorSetting("Fade Side Color", new Color(70, 200, 155, 31));
    private final ColorSetting fadeLineColor = new ColorSetting("Fade Line Color", new Color(70, 200, 155, 233));
    private final ColorSetting sideStartColor = new ColorSetting("Side Start", new Color(255, 0, 0, 31));
    private final ColorSetting sideEndColor = new ColorSetting("Side End", new Color(0, 150, 10, 31));
    private final ColorSetting lineStartColor = new ColorSetting("Line Start", new Color(255, 0, 0, 233));
    private final ColorSetting lineEndColor = new ColorSetting("Line End", new Color(5, 160, 0, 233));
    private final ColorSetting secondSideStartColor = new ColorSetting("Second Side Start", new Color(255, 0, 0, 31));
    private final ColorSetting secondSideEndColor = new ColorSetting("Second Side End", new Color(0, 150, 10, 31));
    private final ColorSetting secondLineStartColor = new ColorSetting("Second Line Start", new Color(255, 0, 0, 233));
    private final ColorSetting secondLineEndColor = new ColorSetting("Second Line End", new Color(5, 160, 0, 233));

    public static BlockPos selfClickPos;
    public static int maxBreaksCount;
    public static int mainProgressPercent;
    public static int secondProgressPercent;
    public static boolean completed;
    public static BlockPos targetPos;
    public static BlockPos secondPos;

    private static float progress;
    private static float secondProgress;
    private static boolean started;
    private static boolean secondStarted;

    private long lastTime;
    private long secondLastTime;
    private long fadeLastTime;
    private BlockPos renderPos;
    private BlockPos secondRenderPos;
    private double renderProgress;
    private double secondRenderProgress;
    private int oldSlot = -1;
    private boolean hasSwitch;

    private final Timer timer = new Timer();
    public final Timer mineTimer = new Timer();
    private final Timer instantTimer = new Timer();
    private java.util.Timer packetTimer;

    /** True while this module sends its own action packets, so they are not intercepted. */
    private boolean selfSending;

    public EpsilonPacketMine() {
        super("Packet Mine", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        cancelPacketTimer();
        packetTimer = new java.util.Timer("EpsilonPacketMine", true);
        maxBreaksCount = 0;
        hasSwitch = false;
        expire(mineTimer);
        expire(instantTimer);
        expire(timer);
        targetPos = null;
        secondPos = null;
        started = false;
        secondStarted = false;
        mainProgressPercent = 0;
        secondProgressPercent = 0;
        progress = 0;
        secondProgress = 0;
        lastTime = System.currentTimeMillis();
        secondLastTime = System.currentTimeMillis();
        fadeLastTime = System.currentTimeMillis();
        renderPos = null;
        secondRenderPos = null;
        renderProgress = 0;
        secondRenderProgress = 0;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (hasSwitch) {
            // Silent mode only told the server about the swap, so InvUtils.swap is a
            // client-side no-op here; the old slot must be sent explicitly.
            if (switchMode.is("Silent")) {
                sendCarried(oldSlot);
            } else {
                InvUtils.swap(oldSlot, false);
            }
            hasSwitch = false;
        }
        cancelPacketTimer();
    }

    /** Single guarded damage factor so no progress calculation can divide by zero. */
    private double damageFactor() {
        return Math.max(0.05, mineDamage.getValue().doubleValue());
    }

    private void cancelPacketTimer() {
        if (packetTimer != null) {
            packetTimer.cancel();
            packetTimer.purge();
            packetTimer = null;
        }
    }

    private static void expire(Timer timer) {
        timer.setTimeMs(System.currentTimeMillis() - 917813L);
    }

    /**
     * Equivalent of Epsilon's {@code StartDestroyBlockEvent} handler. Vanilla
     * 1.20.1 starts a break by sending START_DESTROY_BLOCK, which is cancelled
     * here before the server ever sees it.
     */
    @EventTarget(EventPriority.HIGHEST)
    public void onStartBreakingBlock(PacketEvent event) {
        if (event.isIncoming() || selfSending) {
            return;
        }
        if (!(event.getPacket() instanceof ServerboundPlayerActionPacket packet)
                || packet.getAction() != Action.START_DESTROY_BLOCK) {
            return;
        }
        if (mc.player == null || mc.level == null) {
            return;
        }
        BlockPos pos = packet.getPos();
        if (!canBreak(pos)) {
            return;
        }
        event.setCancelled(true);
        if (event.isCancelled() && !mineTimer.hasPassed(mineDelay.getValue().longValue())) {
            return;
        }
        selfClickPos = pos;
        mine(pos);
    }

    public boolean isInstantMining(BlockPos pos) {
        if (!isEnabled() || !instantMine.getValue() || pos == null) {
            return false;
        }
        if (!completed || targetPos == null || !targetPos.equals(pos) || mc.level == null) {
            return false;
        }
        BlockState state = mc.level.getBlockState(pos);
        return !state.isAir() && !state.canBeReplaced();
    }

    public void mine(BlockPos pos) {
        mineTimer.reset();
        maxBreaksCount = 0;

        if (pos != null && pos.equals(secondPos)) {
            // Re-clicking the secondary block must never make both targets the same.
            // Promote it to the primary target and drop the old secondary slot.
            secondPos = null;
            secondStarted = false;
            secondProgress = 0;
            secondProgressPercent = 0;
            mainProgressPercent = 0;
            targetPos = pos;
            started = false;
            progress = 0;
            completed = false;
            return;
        }
        if (doubleBreak.getValue()) {
            if (targetPos != null && secondPos == null && !targetPos.equals(pos)) {
                if (completed) {
                    targetPos = pos;
                    secondStarted = false;
                    secondProgress = 0;
                    secondProgressPercent = 0;
                    mainProgressPercent = 0;
                    started = false;
                    progress = 0;
                    completed = false;
                } else {
                    secondPos = targetPos;
                    targetPos = pos;
                    secondStarted = false;
                    secondProgress = 0;
                    secondProgressPercent = 0;
                    started = false;
                }
            } else if (targetPos == null || !targetPos.equals(pos)) {
                mainProgressPercent = 0;
                targetPos = pos;
                started = false;
                progress = 0;
                completed = false;
            }
        } else if (!pos.equals(targetPos)) {
            mainProgressPercent = 0;
            targetPos = pos;
            started = false;
            progress = 0;
            completed = false;
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        long now = System.currentTimeMillis();
        double fadeDelta = (now - fadeLastTime) / 1000d;
        fadeLastTime = now;

        if (targetPos == null && secondPos == null) {
            selfClickPos = null;
        }
        if (mainProgressPercent >= 100 && !instantMine.getValue()) {
            targetPos = null;
        }
        if (secondProgressPercent >= 100) {
            secondPos = null;
        }
        if (timer.hasPassed(switchTime.getValue().longValue()) && hasSwitch && !switchMode.is("None")) {
            if (switchMode.is("Delay")) {
                InvUtils.swap(oldSlot, false);
            } else if (switchMode.is("Silent")) {
                sendCarried(oldSlot);
            }
            hasSwitch = false;
        }
        if (maxBreaks.getValue().intValue() > 0 && maxBreaksCount >= maxBreaks.getValue().intValue() * 10) {
            maxBreaksCount = 0;
            targetPos = null;
        }
        if (targetPos != null) {
            renderPos = targetPos;
        }
        if (secondPos != null) {
            secondRenderPos = secondPos;
        }

        updateFadeProgress(fadeDelta);

        PoseStack poseStack = event.poseStack();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            renderFadeBoxes(poseStack, cameraPos);

            if (secondPos != null && doubleBreak.getValue()) {
                if (farCancel.getValue()
                        && Math.sqrt(mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(secondPos))) > range.getValue().doubleValue()) {
                    secondPos = null;
                    return;
                }
                double secondMax = getMineTicks(secondPos, getTool(secondPos));
                double secondDelta = (System.currentTimeMillis() - secondLastTime) / 1000d;
                secondProgressPercent = (int) (secondProgress / (secondMax * damageFactor()) * 100);
                secondLastTime = System.currentTimeMillis();
                if (!secondStarted) {
                    sendStart(secondPos);
                    secondStarted = true;
                    secondProgress = 0;
                    return;
                }
                double secondDamage = damageFactor();
                if (!checkGround.getValue() || mc.player.onGround()) {
                    secondProgress += (float) (secondDelta * 20);
                } else if (checkGround.getValue() && !mc.player.onGround()) {
                    secondProgress += (float) (secondDelta * 4);
                }
                secondBlockRender(poseStack, cameraPos);
                if (secondProgress >= secondMax * secondDamage) {
                    sendStopSecond();
                }
            }

            if (doubleBreak.getValue()
                    && (!usingPause.getValue() || !checkPause(onlyMain.getValue()))
                    && ((secondProgressPercent >= switchDamage.getValue().intValue()
                            || mainProgressPercent >= switchDamage.getValue().intValue())
                            && !hasSwitch && secondPos != null)) {
                int bestSlot = getTool(secondPos);
                if (!hasSwitch) {
                    oldSlot = mc.player.getInventory().selected;
                }
                if (!switchMode.is("None") && bestSlot != -1) {
                    if (switchMode.is("Delay")) {
                        InvUtils.swap(bestSlot, false);
                    } else if (switchMode.is("Silent")) {
                        sendCarried(bestSlot);
                    }
                    timer.reset();
                    hasSwitch = true;
                }
            }

            if (targetPos == null) {
                return;
            }
            if (farCancel.getValue()
                    && Math.sqrt(mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(targetPos))) > range.getValue().doubleValue()) {
                targetPos = null;
                return;
            }

            BlockState state = mc.level.getBlockState(targetPos);
            double damage = damageFactor();
            double max = getMineTicks(targetPos, getTool(targetPos));
            mainProgressPercent = (int) (progress / (max * damage) * 100);
            if (progress >= max * damage && completed) {
                if (isAir(targetPos) || state.canBeReplaced()) {
                    maxBreaksCount = 0;
                }
                if (!isAir(targetPos) && !state.canBeReplaced()
                        && !(usingPause.getValue() && checkPause(onlyMain.getValue()))) {
                    maxBreaksCount++;
                }
            }

            if (instantMine.getValue() && completed) {
                Color fill = progress >= 0.95 ? sideEndColor.getValue() : sideStartColor.getValue();
                Color outline = progress >= 0.95 ? lineEndColor.getValue() : lineStartColor.getValue();
                drawBox(poseStack, cameraPos, new AABB(targetPos), fill, outline);
                if (!state.isAir() && !state.canBeReplaced()
                        && instantTimer.hasPassed(instantDelay.getValue().longValue())) {
                    sendStop();
                    instantTimer.reset();
                }
                return;
            }

            double delta = (System.currentTimeMillis() - lastTime) / 1000d;
            lastTime = System.currentTimeMillis();
            if (!started) {
                sendStart(targetPos);
                return;
            }
            if (!checkGround.getValue() || mc.player.onGround()) {
                progress += (float) (delta * 20);
            } else if (checkGround.getValue() && !mc.player.onGround()) {
                progress += (float) (delta * 4);
            }
            mainBlockRender(poseStack, cameraPos);
            if (progress >= max * damage) {
                sendStop();
                completed = true;
                if (!instantMine.getValue() && secondPos == null) {
                    targetPos = null;
                }
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    private void sendStart(BlockPos pos) {
        Direction direction = RotationUtils.getDirection(pos);
        sendAction(Action.START_DESTROY_BLOCK, pos, direction, false);

        if (fastBypass.getValue()) {
            BlockPos bypassPos = BlockPos.containing(mc.player.getX(), 321, mc.player.getZ());
            sendAction(Action.START_DESTROY_BLOCK, bypassPos, Direction.DOWN, true);
        }

        if (doubleBreak.getValue() && packetTimer != null) {
            long delay = packetDelay.getValue().longValue();
            packetTimer.schedule(new TimerTask() {
                @Override
                public void run() {
                    mc.execute(() -> {
                        if (isEnabled()) {
                            sendAction(Action.STOP_DESTROY_BLOCK, pos, RotationUtils.getDirection(pos), false);
                        }
                    });
                }
            }, delay);
        }

        mc.player.swing(InteractionHand.MAIN_HAND);
        if (pos.equals(targetPos)) {
            started = true;
            progress = 0;
        } else {
            secondStarted = true;
            secondProgress = 0;
        }
    }

    private void sendStop() {
        if (usingPause.getValue() && checkPause(onlyMain.getValue())) {
            return;
        }
        if (!doubleBreak.getValue() || secondPos == null) {
            int bestSlot = getTool(targetPos);
            if (!hasSwitch) {
                oldSlot = mc.player.getInventory().selected;
            }
            if (!switchMode.is("None") && bestSlot != -1) {
                if (switchMode.is("Delay")) {
                    InvUtils.swap(bestSlot, false);
                } else if (switchMode.is("Silent")) {
                    sendCarried(bestSlot);
                }
                timer.reset();
                hasSwitch = true;
            }
        }
        if (bypassGround.getValue() && !mc.player.isFallFlying() && targetPos != null
                && !isAir(targetPos) && !mc.player.onGround()) {
            // 1.20.1 PosRot only carries onGround; the later horizontalCollision field does not exist yet.
            mc.getConnection().send(new ServerboundMovePlayerPacket.PosRot(
                    mc.player.getX(), mc.player.getY() + 1.0e-9, mc.player.getZ(),
                    mc.player.getYRot(), mc.player.getXRot(), true));
            mc.player.resetFallDistance();
        }
        if (swing.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
        if (targetPos != null) {
            sendAction(Action.STOP_DESTROY_BLOCK, targetPos, RotationUtils.getDirection(targetPos), true);
            if (clientRemove.getValue() && !isAir(targetPos)) {
                clientDestroy(targetPos);
            }
        }
    }

    private void sendStopSecond() {
        if (secondPos == null) {
            secondStarted = false;
            secondProgress = 0;
            return;
        }
        sendAction(Action.STOP_DESTROY_BLOCK, secondPos, RotationUtils.getDirection(secondPos), true);
        if (bypassGround.getValue() && !mc.player.isFallFlying() && !isAir(secondPos) && !mc.player.onGround()) {
            mc.getConnection().send(new ServerboundMovePlayerPacket.PosRot(
                    mc.player.getX(), mc.player.getY() + 1.0e-9, mc.player.getZ(),
                    mc.player.getYRot(), mc.player.getXRot(), true));
            mc.player.resetFallDistance();
        }
        if (swing.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
        if (clientRemove.getValue() && !isAir(secondPos)) {
            clientDestroy(secondPos);
        }
        secondStarted = false;
        secondProgress = 0;
        secondProgressPercent = 0;
    }

    private void sendAction(Action action, BlockPos pos, Direction direction, boolean predictive) {
        if (mc.getConnection() == null) {
            return;
        }
        net.minecraft.network.protocol.Packet<?> packet = predictive
                ? new ServerboundPlayerActionPacket(action, pos, direction, nextSequence())
                : new ServerboundPlayerActionPacket(action, pos, direction);
        selfSending = true;
        try {
            mc.getConnection().send(packet);
        } finally {
            selfSending = false;
        }
    }

    private int nextSequence() {
        if (mc.level == null) {
            return 0;
        }
        try {
            if (predictionHandlerMethod == null) {
                predictionHandlerMethod = ClientLevel.class.getDeclaredMethod("getBlockStatePredictionHandler");
                predictionHandlerMethod.setAccessible(true);
            }
            BlockStatePredictionHandler handler =
                    (BlockStatePredictionHandler) predictionHandlerMethod.invoke(mc.level);
            try (BlockStatePredictionHandler predicting = handler.startPredicting()) {
                return predicting.currentSequence();
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to read the client prediction sequence", exception);
        }
    }

    private void sendCarried(int slot) {
        if (slot >= 0 && mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
        }
    }

    private void clientDestroy(BlockPos pos) {
        selfSending = true;
        try {
            mc.gameMode.destroyBlock(pos);
        } finally {
            selfSending = false;
        }
    }

    /** Shared 1.20.1 mining-time formula for both the primary and secondary target. */
    private float getMineTicks(BlockPos pos, int slot) {
        if (pos == null || mc.level == null || mc.player == null) {
            return 20;
        }
        BlockState state = mc.level.getBlockState(pos);
        float hardness = state.getDestroySpeed(mc.level, pos);
        if (hardness < 0) {
            return Float.MAX_VALUE;
        }
        if (hardness == 0) {
            return 1;
        }
        ItemStack stack = slot == -1 ? ItemStack.EMPTY : mc.player.getInventory().getItem(slot);
        boolean canHarvest = stack.isCorrectToolForDrops(state);
        float speed = stack.getDestroySpeed(state);
        int efficiency = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, stack);
        if (efficiency > 0 && speed > 1.0f) {
            speed += efficiency * efficiency + 1;
        }
        if (mc.player.hasEffect(MobEffects.DIG_SPEED)) {
            int amp = mc.player.getEffect(MobEffects.DIG_SPEED).getAmplifier();
            speed *= 1.0f + (amp + 1) * 0.2f;
        }
        if (mc.player.hasEffect(MobEffects.DIG_SLOWDOWN)) {
            int amp = mc.player.getEffect(MobEffects.DIG_SLOWDOWN).getAmplifier();
            speed *= switch (amp) {
                case 0 -> 0.3f;
                case 1 -> 0.09f;
                case 2 -> 0.0027f;
                default -> 0.00081f;
            };
        }
        float damage = speed / hardness / (canHarvest ? 30f : 100f);
        if (damage <= 0) {
            return Float.MAX_VALUE;
        }
        return 1f / damage;
    }

    private boolean isAir(BlockPos breakPos) {
        if (mc.level == null) {
            return true;
        }
        BlockState state = mc.level.getBlockState(breakPos);
        return state.isAir() || state.getBlock() == Blocks.FIRE && hasCrystal(breakPos);
    }

    private boolean isSolidForFade(BlockPos pos) {
        if (pos == null || mc.level == null) {
            return false;
        }
        BlockState state = mc.level.getBlockState(pos);
        return !isAir(pos) && !state.canBeReplaced();
    }

    private boolean hasCrystal(BlockPos pos) {
        if (mc.level == null) {
            return false;
        }
        for (Entity entity : mc.level.getEntities((Entity) null, new AABB(pos), entity -> entity instanceof EndCrystal)) {
            if (entity instanceof EndCrystal crystal && crystal.isAlive()) {
                return true;
            }
        }
        return false;
    }

    private int getTool(BlockPos pos) {
        if (pos == null || mc.level == null || mc.player == null) {
            return -1;
        }
        int index = -1;
        float currentFastest = 1.0f;
        for (int i = 0; i < 9; ++i) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                float digSpeed = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, stack);
                float destroySpeed = stack.getDestroySpeed(mc.level.getBlockState(pos));
                if (digSpeed + destroySpeed > currentFastest) {
                    currentFastest = digSpeed + destroySpeed;
                    index = i;
                }
            }
        }
        return index;
    }

    private boolean checkPause(boolean onlyMain) {
        return mc.options.keyUse.isDown()
                && (!onlyMain || mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND);
    }

    private boolean canBreak(BlockPos blockPos) {
        BlockState state = mc.level.getBlockState(blockPos);
        if (!mc.player.isCreative() && state.getDestroySpeed(mc.level, blockPos) < 0) {
            return false;
        }
        return state.getCollisionShape(mc.level, blockPos) != Shapes.empty();
    }

    private void updateFadeProgress(double delta) {
        if (!fading.getValue()) {
            renderProgress = 0;
            secondRenderProgress = 0;
            return;
        }

        boolean paused = usingPause.getValue() && checkPause(onlyMain.getValue());
        if (isSolidForFade(renderPos) && !paused) {
            renderProgress = fadeTime.getValue().doubleValue() + renderTime.getValue().doubleValue();
        } else {
            renderProgress = Math.max(0, renderProgress - delta);
        }

        if (isSolidForFade(secondRenderPos) && !paused) {
            secondRenderProgress = fadeTime.getValue().doubleValue() + renderTime.getValue().doubleValue();
        } else {
            secondRenderProgress = Math.max(0, secondRenderProgress - delta);
        }
    }

    private void renderFadeBoxes(PoseStack poseStack, Vec3 cameraPos) {
        if (fading.getValue()) {
            renderFadeBox(poseStack, cameraPos, renderPos, renderProgress);
            renderFadeBox(poseStack, cameraPos, secondRenderPos, secondRenderProgress);
        }
    }

    private void renderFadeBox(PoseStack poseStack, Vec3 cameraPos, BlockPos pos, double progress) {
        if (pos == null || progress <= 0 || isSolidForFade(pos)) {
            return;
        }
        double ratio = Math.min(1, progress / Math.max(0.0001, fadeTime.getValue().doubleValue()));
        Color side = fadeSideColor.getValue();
        Color line = fadeLineColor.getValue();
        Color fill = new Color(side.getRed(), side.getGreen(), side.getBlue(),
                (int) Math.round(side.getAlpha() * ratio));
        Color outline = new Color(line.getRed(), line.getGreen(), line.getBlue(),
                (int) Math.round(line.getAlpha() * ratio));
        drawBox(poseStack, cameraPos, new AABB(pos), fill, outline);
    }

    private void mainBlockRender(PoseStack poseStack, Vec3 cameraPos) {
        if (targetPos == null) {
            return;
        }
        double max = getMineTicks(targetPos, getTool(targetPos));
        double rawProgress = Mth.clamp(progress / (max * damageFactor()), 0.0, 1.0);

        Color fill = rawProgress >= 0.95 ? sideEndColor.getValue() : sideStartColor.getValue();
        Color outline = rawProgress >= 0.95 ? lineEndColor.getValue() : lineStartColor.getValue();
        drawBox(poseStack, cameraPos, progressBox(targetPos, rawProgress), fill, outline);
    }

    private void secondBlockRender(PoseStack poseStack, Vec3 cameraPos) {
        if (secondPos == null) {
            return;
        }
        double max = getMineTicks(secondPos, getTool(secondPos));
        double rawProgress = Mth.clamp(secondProgress / (max * damageFactor()), 0.0, 1.0);

        Color fill = rawProgress >= 0.95 ? secondSideEndColor.getValue() : secondSideStartColor.getValue();
        Color outline = rawProgress >= 0.95 ? secondLineEndColor.getValue() : secondLineStartColor.getValue();
        drawBox(poseStack, cameraPos, progressBox(secondPos, rawProgress), fill, outline);
    }

    private AABB progressBox(BlockPos pos, double rawProgress) {
        if (renderMode.is("Normal")) {
            return AABB.ofSize(Vec3.atCenterOf(pos), rawProgress, rawProgress, rawProgress);
        }
        if (renderMode.is("Grow")) {
            return new AABB(pos).setMaxY(pos.getY() + rawProgress);
        }
        if (renderMode.is("Shrink")) {
            double maxBound = Math.round(rawProgress * 100.0) / 100.0;
            return new AABB(pos).deflate(1.0 - maxBound);
        }
        return new AABB(pos);
    }

    private static void drawBox(PoseStack poseStack, Vec3 cameraPos, AABB box, Color fill, Color outline) {
        AABB relative = box.move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        RenderUtil.drawFilledColoredBox(relative, poseStack, fill, fill);
        RenderUtil.drawColoredBox(relative, poseStack, outline, outline);
    }
}
