package shit.zen.epsilon.modules.impl.combat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import shit.zen.epsilon.util.BlockUtils;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.render.RenderUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * 1.20.1 port of Epsilon's Safe Anchor module.
 *
 * <p>The staged anchor/shield/charge/detonate state machine, randomized delays,
 * assist mode and self-damage guard are preserved. The 26.2 render scheduler is
 * replaced with {@link RenderUtil} and a direct 3D line pass, and the damage
 * estimate is recomputed with the 1.20.1 vanilla formulas.</p>
 */
public class EpsilonSafeAnchor extends Module {

    public static EpsilonSafeAnchor INSTANCE;

    private enum Mode { Assist, Auto }

    private enum PlaceMode { Adaptive, Cover }

    private enum Order { ShieldFirst, ChargeFirst }

    private enum Stage {
        IDLE, PLACE_ANCHOR, PLACE_SHIELD, CHARGE, DETONATE, WAIT_SHIELD, WAIT_ANCHOR
    }

    private enum ProtectionMode { NONE, PPPP, PPBP }

    private record RenderBox(BlockPos pos, long startTime) {
    }

    private final NumberSetting triggerKey = new NumberSetting(
            "Trigger Key", KeybindUtils.NONE, -8, 348, 1);

    private final ModeSetting mode = new ModeSetting("Mode", "Assist", "Auto").withDefault("Auto");
    private final ModeSetting placeMode = new ModeSetting("Place Mode", "Adaptive", "Cover").withDefault("Adaptive");
    private final ModeSetting order = new ModeSetting("Order", "ShieldFirst", "ChargeFirst").withDefault("ShieldFirst");

    private final BooleanSetting rotate = new BooleanSetting("Rotate", true);
    private final NumberSetting rotationSpeedMin = new NumberSetting("Rotation Speed Min", 15, 1, 360, 1);
    private final NumberSetting rotationSpeedMax = new NumberSetting("Rotation Speed Max", 30, 1, 360, 1);
    private final BooleanSetting strict = new BooleanSetting("Strict", true);
    private final BooleanSetting breakCrystal = new BooleanSetting("Break Crystal", false);
    private final BooleanSetting swapBack = new BooleanSetting("SwapBack", true);

    private final NumberSetting anchorPlaceMinDelay = new NumberSetting("Anchor Place Min Delay", 0.0, 0.0, 50.0, 0.1);
    private final NumberSetting anchorPlaceMaxDelay = new NumberSetting("Anchor Place Max Delay", 2.5, 0.0, 50.0, 0.1);

    private final NumberSetting shieldPlaceMinDelay = new NumberSetting(
            "Shield Place Min Delay", 0.0, 0.0, 50.0, 0.1, () -> mode.is("Auto"));
    private final NumberSetting shieldPlaceMaxDelay = new NumberSetting(
            "Shield Place Max Delay", 2.5, 0.0, 50.0, 0.1, () -> mode.is("Auto"));
    private final BooleanSetting multiShield = new BooleanSetting("Multi Shield", false, () -> mode.is("Auto"));
    private final NumberSetting multiShieldChance = new NumberSetting(
            "Multi Shield Chance", 50, 0, 100, 1, () -> multiShield.getValue());
    private final NumberSetting maxExtraShields = new NumberSetting(
            "Max Extra Shields", 1, 1, 5, 1, () -> multiShield.getValue());
    private final NumberSetting shieldDistanceMin = new NumberSetting(
            "Shield Distance Min", 1, 1, 3, 1, () -> mode.is("Auto"));
    private final NumberSetting shieldDistanceMax = new NumberSetting(
            "Shield Distance Max", 1, 1, 3, 1, () -> mode.is("Auto"));

    private final NumberSetting chargeMinDelay = new NumberSetting("Charge Min Delay", 0.0, 0.0, 50.0, 0.1);
    private final NumberSetting chargeMaxDelay = new NumberSetting("Charge Max Delay", 2.5, 0.0, 50.0, 0.1);

    private final NumberSetting detonateMinDelay = new NumberSetting("Detonate Min Delay", 0.0, 0.0, 50.0, 0.1);
    private final NumberSetting detonateMaxDelay = new NumberSetting("Detonate Max Delay", 2.5, 0.0, 50.0, 0.1);
    private final NumberSetting detonateSlot = new NumberSetting("Detonate Slot", 1, 1, 9, 1);
    private final NumberSetting minHealth = new NumberSetting("Min Health", 4.0, 0.0, 20.0, 0.5);

    public final BooleanSetting prediction = new BooleanSetting("Prediction", false);
    public final NumberSetting predictionStrength = new NumberSetting(
            "Prediction Strength", 3.0, 0.5, 20.0, 0.1, () -> prediction.getValue());

    private final BooleanSetting multiCharge = new BooleanSetting("Multi Charge", false);
    private final NumberSetting multiChargeChance = new NumberSetting(
            "Multi Charge Chance", 50, 0, 100, 1, () -> multiCharge.getValue());
    private final NumberSetting minExtraCharges = new NumberSetting(
            "Min Extra Charges", 1, 1, 3, 1, () -> multiCharge.getValue());
    private final NumberSetting maxExtraCharges = new NumberSetting(
            "Max Extra Charges", 1, 1, 3, 1, () -> multiCharge.getValue());

    private final BooleanSetting render = new BooleanSetting("Render", true);
    private final ColorSetting lineColor = new ColorSetting(
            "Line Color", new Color(255, 255, 255, 255), () -> render.getValue());
    private final ColorSetting sideColor = new ColorSetting(
            "Side Color", new Color(255, 255, 255, 50), () -> render.getValue());
    private final NumberSetting lineWidth = new NumberSetting(
            "Line Width", 1.0, 0.0, 5.0, 0.1, () -> render.getValue());

    private Stage stage = Stage.IDLE;
    private BlockPos currentAnchorPos;
    private BlockPos shieldPos;
    private Direction shieldSide;
    private boolean shieldSidePlacement;
    private boolean shieldDiagonal;
    private Rot2f targetRotation;
    private BlockPos targetBlockPos;
    private Rot2f originalRotation;
    private boolean returningRotation;
    private boolean ownsRotation;
    private int originalSlot = -1;
    private BlockPos pendingAnchorPos;
    private BlockHitResult pendingAnchorHit;
    private int stageTicksElapsed;
    private boolean wasKeyDown;
    private boolean holdingSequenceStarted;
    private int cooldownMs;
    private int chargesRemaining = -1;
    private final List<BlockPos> placedShields = new ArrayList<>();
    private final List<RenderBox> renderBoxes = new ArrayList<>();
    private final Deque<Vec3> motionHistory = new ArrayDeque<>();
    private final Timer actionTimer = new Timer();

    private static final int STAGE_TIMEOUT_TICKS = 60;
    private static final float ANCHOR_EXPLOSION_RADIUS = 5.0f;

    public EpsilonSafeAnchor() {
        super("Safe Anchor", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
        wasKeyDown = false;
        holdingSequenceStarted = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetState();
    }

    @EventTarget(EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) return;

        Vec3 motion = mc.player.position().subtract(mc.player.xo, mc.player.yo, mc.player.zo);
        motionHistory.addFirst(motion);
        while (motionHistory.size() > 20) {
            motionHistory.removeLast();
        }

        int key = triggerKey.getValue().intValue();
        if (key == KeybindUtils.NONE) return;

        boolean keyDown = KeybindUtils.isPressed(key);
        boolean newPress = keyDown && !wasKeyDown;
        wasKeyDown = keyDown;

        if (stage == Stage.IDLE && !keyDown) {
            holdingSequenceStarted = false;
        }

        // Epsilon aborts a Safe Anchor sequence while Double Anchor is mid-sequence.
        // Both modules fight over the hotbar slot and the managed rotation.
        EpsilonDoubleAnchor doubleAnchor = EpsilonDoubleAnchor.INSTANCE;
        if (doubleAnchor != null && doubleAnchor.isActive()) {
            if (stage != Stage.IDLE) resetState();
            return;
        }

        if (newPress || (keyDown && stage == Stage.IDLE && holdingSequenceStarted)) {
            resetState();
            holdingSequenceStarted = true;
            originalSlot = mc.player.getInventory().selected;
            originalRotation = new Rot2f(mc.player.getYRot(), mc.player.getXRot());
            stage = Stage.PLACE_ANCHOR;
            scheduleCooldown(anchorPlaceMinDelay, anchorPlaceMaxDelay);
        }

        if (stage == Stage.IDLE) return;

        while (stage != Stage.IDLE && actionTimer.hasPassedOrEqual(cooldownMs)) {
            if (stage != Stage.WAIT_SHIELD && stage != Stage.WAIT_ANCHOR) {
                stageTicksElapsed++;
                if (stageTicksElapsed > STAGE_TIMEOUT_TICKS) {
                    resetState();
                    return;
                }
            }

            if (currentAnchorPos != null && stage != Stage.PLACE_ANCHOR
                    && !mc.level.getBlockState(currentAnchorPos).is(Blocks.RESPAWN_ANCHOR)) {
                resetState();
                return;
            }

            applyTargetRotation();

            if (returningRotation) {
                if (rotationAimed()) {
                    targetRotation = null;
                    returningRotation = false;
                    resetState();
                }
                return;
            }

            if (targetRotation != null && !rotationAimed()) return;

            switch (stage) {
                case PLACE_ANCHOR -> doPlaceAnchor();
                case PLACE_SHIELD -> doPlaceShield();
                case CHARGE -> doCharge();
                case DETONATE -> doDetonate();
                case WAIT_SHIELD -> {
                    doWaitShield();
                    if (stage == Stage.WAIT_SHIELD) return;
                }
                case WAIT_ANCHOR -> {
                    doWaitAnchor();
                    if (stage == Stage.WAIT_ANCHOR) return;
                }
                default -> {
                    return;
                }
            }
        }
    }

    private void doPlaceAnchor() {
        if (breakCrystal.getValue() && breakCrosshairCrystal()) {
            scheduleCooldown(anchorPlaceMinDelay, anchorPlaceMaxDelay);
            return;
        }

        if (pendingAnchorPos == null) {
            HitResult hit = mc.hitResult;
            if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
                resetState();
                return;
            }

            BlockPos hitPos = blockHit.getBlockPos();
            if (mc.level.getBlockState(hitPos).is(Blocks.RESPAWN_ANCHOR)) {
                currentAnchorPos = hitPos;
                targetRotation = null;
                targetBlockPos = null;
                advanceFromPlaceAnchor();
                return;
            }

            BlockState hitState = mc.level.getBlockState(hitPos);
            ItemStack anchorStack = Items.RESPAWN_ANCHOR.getDefaultInstance();
            BlockPos placePos = !hitState.isAir() && BlockUtils.canBeReplacedWith(hitState, anchorStack)
                    ? hitPos
                    : hitPos.relative(blockHit.getDirection());
            if (!BlockUtils.isWithinRange(Vec3.atCenterOf(placePos))
                    || !canPlaceAnchor(placePos, anchorStack)) {
                resetState();
                return;
            }

            pendingAnchorPos = placePos;
            pendingAnchorHit = blockHit;

            if (rotate.getValue()) {
                targetRotation = getTargetRotation(pendingAnchorHit.getLocation());
                targetBlockPos = pendingAnchorPos;
                return;
            }
        }

        if (rotate.getValue() && !rotationAimed()) return;

        FindItemResult anchor = InvUtils.findInHotbar(Items.RESPAWN_ANCHOR);
        if (!anchor.found()) {
            resetState();
            return;
        }

        InvUtils.swap(anchor.slot(), false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, pendingAnchorHit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        currentAnchorPos = pendingAnchorPos;
        targetRotation = null;
        targetBlockPos = null;
        pendingAnchorPos = null;
        pendingAnchorHit = null;
        addRenderBox(currentAnchorPos);
        advanceFromPlaceAnchor();
    }

    private boolean canPlaceAnchor(BlockPos pos, ItemStack item) {
        if (pos == null || !mc.level.isLoaded(pos)) return false;
        if (!BlockUtils.canBeReplacedWith(mc.level.getBlockState(pos), item)) return false;
        return !BlockUtils.hasBlockingEntity(new AABB(pos));
    }

    private void doPlaceShield() {
        shieldPos = null;

        if (hasExistingShield() && !shouldPlaceExtraShield()) {
            targetRotation = null;
            targetBlockPos = null;
            advanceFromPlaceShield();
            return;
        }

        shieldPos = findShieldPos();
        if (shieldPos == null) {
            shieldPos = findFallbackShieldPos();
        }
        if (shieldPos == null) {
            if (!placedShields.isEmpty()) {
                targetRotation = null;
                targetBlockPos = null;
                advanceFromPlaceShield();
            } else if (isExplosionSafe()) {
                targetRotation = null;
                targetBlockPos = null;
                scheduleCooldown(chargeMinDelay, chargeMaxDelay);
                stage = Stage.CHARGE;
            } else {
                abortSequence();
            }
            return;
        }

        FindItemResult glowstone = InvUtils.findInHotbar(Items.GLOWSTONE);
        if (!glowstone.found()) {
            abortSequence();
            return;
        }

        InvUtils.swap(glowstone.slot(), false);

        Vec3 shieldInteractPos = shieldSidePlacement && shieldSide != null
                ? Vec3.atCenterOf(currentAnchorPos)
                : Vec3.atCenterOf(shieldPos.below());
        if (!BlockUtils.isWithinRange(shieldInteractPos)) {
            abortSequence();
            return;
        }

        if (rotate.getValue()) {
            if (targetRotation == null) {
                Vec3 lookTarget = shieldSidePlacement && shieldSide != null
                        ? Vec3.atCenterOf(currentAnchorPos).add(
                                shieldSide.getStepX() * 0.5,
                                shieldSide.getStepY() * 0.5,
                                shieldSide.getStepZ() * 0.5)
                        : Vec3.atCenterOf(shieldPos.below());
                targetRotation = getTargetRotation(lookTarget);
                targetBlockPos = shieldSidePlacement && shieldSide != null ? currentAnchorPos : shieldPos.below();
                return;
            }
            if (!rotationAimed()) return;
        }

        if (shieldSidePlacement && shieldSide != null) {
            setShiftState(true);
            if (!placeAtAvoiding(shieldPos, currentAnchorPos)) {
                setShiftState(false);
                BlockPos fallback = findFallbackShieldPos();
                if (fallback == null) {
                    abortSequence();
                    return;
                }
                shieldPos = fallback;
                shieldSidePlacement = false;
                if (!BlockUtils.isWithinRange(Vec3.atCenterOf(shieldPos.below()))) {
                    abortSequence();
                    return;
                }
                if (rotate.getValue()) {
                    targetRotation = getTargetRotation(Vec3.atCenterOf(shieldPos.below()));
                    targetBlockPos = shieldPos.below();
                    return;
                }
            }
            setShiftState(false);
        }
        interactBlock(shieldPos.below(), Direction.UP);

        placedShields.add(shieldPos);
        addRenderBox(shieldPos);
        targetRotation = null;
        targetBlockPos = null;

        if (shouldPlaceExtraShield()) {
            shieldPos = null;
            scheduleCooldown(shieldPlaceMinDelay, shieldPlaceMaxDelay);
            return;
        }

        shieldPos = null;
        advanceFromPlaceShield();
    }

    private void doCharge() {
        BlockState state = mc.level.getBlockState(currentAnchorPos);
        if (!state.is(Blocks.RESPAWN_ANCHOR)) {
            abortSequence();
            return;
        }

        if (state.getValue(RespawnAnchorBlock.CHARGE) > 0) {
            advanceFromCharge();
            return;
        }

        if (!BlockUtils.isWithinRange(Vec3.atCenterOf(currentAnchorPos))) {
            abortSequence();
            return;
        }

        if (chargesRemaining < 0) {
            chargesRemaining = calculateChargeActions(state);
        }

        if (chargesRemaining <= 0) {
            scheduleCooldown(detonateMinDelay, detonateMaxDelay);
            stage = Stage.DETONATE;
            return;
        }

        if (rotate.getValue()) {
            if (targetRotation == null) {
                targetRotation = getTargetRotation(Vec3.atCenterOf(currentAnchorPos));
                targetBlockPos = currentAnchorPos;
                return;
            }
            if (!rotationAimed()) return;
        }

        FindItemResult glowstone = InvUtils.findInHotbar(Items.GLOWSTONE);
        if (!glowstone.found()) {
            abortSequence();
            return;
        }

        InvUtils.swap(glowstone.slot(), false);
        targetRotation = null;
        targetBlockPos = null;
        interactBlock(currentAnchorPos, BlockUtils.getVisibleFace(currentAnchorPos));
        chargesRemaining--;

        if (chargesRemaining > 0) {
            scheduleCooldown(chargeMinDelay, chargeMaxDelay);
            stage = Stage.CHARGE;
        } else {
            advanceFromCharge();
        }
    }

    private int calculateChargeActions(BlockState state) {
        int currentCharge = state.getValue(RespawnAnchorBlock.CHARGE);
        int availableCharges = Math.max(0, 4 - currentCharge);
        if (availableCharges <= 0) return 0;

        int charges = 1;
        if (multiCharge.getValue()
                && ThreadLocalRandom.current().nextInt(100) < multiChargeChance.getValue().intValue()) {
            charges += randomInclusive(minExtraCharges.getValue().intValue(), maxExtraCharges.getValue().intValue());
        }

        return Math.min(charges, availableCharges);
    }

    private void doDetonate() {
        BlockState state = mc.level.getBlockState(currentAnchorPos);
        if (!state.is(Blocks.RESPAWN_ANCHOR)) {
            abortSequence();
            return;
        }

        if (!BlockUtils.isWithinRange(Vec3.atCenterOf(currentAnchorPos))) {
            abortSequence();
            return;
        }

        if (!isExplosionSafe()) {
            abortSequence();
            return;
        }

        if (rotate.getValue()) {
            if (targetRotation == null) {
                targetRotation = getTargetRotation(Vec3.atCenterOf(currentAnchorPos));
                targetBlockPos = currentAnchorPos;
                return;
            }
            if (!rotationAimed()) return;
        }

        if (!selectExplosionItem()) {
            abortSequence();
            return;
        }

        targetRotation = null;
        targetBlockPos = null;
        interactBlock(currentAnchorPos, BlockUtils.getVisibleFace(currentAnchorPos));
        finishSequence();
    }

    private void finishSequence() {
        switchBackToOriginal();
        if (rotate.getValue() && originalRotation != null) {
            targetRotation = originalRotation;
            targetBlockPos = null;
            returningRotation = true;
        } else {
            resetState();
        }
    }

    private void advanceFromPlaceAnchor() {
        if (mode.is("Assist")) {
            cooldownMs = 0;
            actionTimer.reset();
            stage = Stage.WAIT_SHIELD;
            return;
        }

        boolean alreadyCharged = isAnchorCharged(currentAnchorPos);

        if (hasExistingShield()) {
            if (alreadyCharged) {
                scheduleCooldown(detonateMinDelay, detonateMaxDelay);
                stage = Stage.DETONATE;
            } else {
                scheduleCooldown(chargeMinDelay, chargeMaxDelay);
                stage = Stage.CHARGE;
            }
            return;
        }

        if (order.is("ChargeFirst")) {
            if (alreadyCharged) {
                scheduleCooldown(shieldPlaceMinDelay, shieldPlaceMaxDelay);
                stage = Stage.PLACE_SHIELD;
            } else {
                scheduleCooldown(chargeMinDelay, chargeMaxDelay);
                stage = Stage.CHARGE;
            }
        } else {
            scheduleCooldown(shieldPlaceMinDelay, shieldPlaceMaxDelay);
            stage = Stage.PLACE_SHIELD;
        }
    }

    private void advanceFromPlaceShield() {
        if (mode.is("Assist")) {
            cooldownMs = 0;
            actionTimer.reset();
            stage = Stage.WAIT_ANCHOR;
            return;
        }

        boolean alreadyCharged = isAnchorCharged(currentAnchorPos);

        if (alreadyCharged) {
            scheduleCooldown(detonateMinDelay, detonateMaxDelay);
            stage = Stage.DETONATE;
        } else if (order.is("ChargeFirst")) {
            scheduleCooldown(detonateMinDelay, detonateMaxDelay);
            stage = Stage.DETONATE;
        } else {
            scheduleCooldown(chargeMinDelay, chargeMaxDelay);
            stage = Stage.CHARGE;
        }
    }

    private void advanceFromCharge() {
        if (order.is("ChargeFirst")) {
            if (hasExistingShield()) {
                scheduleCooldown(detonateMinDelay, detonateMaxDelay);
                stage = Stage.DETONATE;
            } else {
                scheduleCooldown(shieldPlaceMinDelay, shieldPlaceMaxDelay);
                stage = Stage.PLACE_SHIELD;
            }
        } else {
            scheduleCooldown(detonateMinDelay, detonateMaxDelay);
            stage = Stage.DETONATE;
        }
    }

    private BlockPos findShieldPos() {
        shieldSidePlacement = false;
        shieldDiagonal = false;

        int min = Math.min(shieldDistanceMin.getValue().intValue(), shieldDistanceMax.getValue().intValue());
        int max = Math.max(shieldDistanceMin.getValue().intValue(), shieldDistanceMax.getValue().intValue());

        BlockPos pos = findDistanceShieldPos(min, max);
        if (pos != null) return pos;

        if (min > 1 || max < 1) {
            pos = findDistanceShieldPos(1, 1);
            if (pos != null) return pos;
        }

        Vec3 playerPos = getShieldPlayerPos();
        Vec3 anchorPos = Vec3.atCenterOf(currentAnchorPos);
        Vec3 toAnchor = anchorPos.subtract(playerPos);
        double distance = toAnchor.length();
        if (distance < 1.0) return null;

        Vec3 dir = toAnchor.scale(1.0 / distance);
        double start = Math.min(distance - 0.5, 3.5);
        double end = 1.5;
        for (double d = start; d >= end; d -= 0.5) {
            Vec3 point = playerPos.add(dir.scale(d));
            BlockPos pathPos = BlockPos.containing(point);
            if (trySetShieldPlacement(pathPos) && isShieldBlocking(pathPos)) {
                return pathPos;
            }
        }

        if (placeMode.is("Cover") && mc.player.isShiftKeyDown()) {
            double dx = playerPos.x - (currentAnchorPos.getX() + 0.5);
            double dz = playerPos.z - (currentAnchorPos.getZ() + 0.5);
            double absX = Math.abs(dx);
            double absZ = Math.abs(dz);
            Direction xDir = dx > 0 ? Direction.EAST : Direction.WEST;
            Direction zDir = dz > 0 ? Direction.SOUTH : Direction.NORTH;
            boolean diagonalArea = absX > 0 && absZ > 0 && Math.min(absX, absZ) / Math.max(absX, absZ) > 0.5;

            Direction[] sides = diagonalArea
                    ? new Direction[]{xDir, zDir}
                    : new Direction[]{absX > absZ ? xDir : zDir};
            ItemStack glowStack = Items.GLOWSTONE.getDefaultInstance();
            for (Direction side : sides) {
                BlockPos sidePos = currentAnchorPos.relative(side);
                if (isValidShieldPos(sidePos, side, glowStack)) {
                    if (isSupportedOnGround(sidePos)) {
                        shieldSide = Direction.UP;
                        shieldSidePlacement = false;
                        shieldDiagonal = false;
                        return sidePos;
                    }
                    if (trySetShieldPlacement(sidePos)) {
                        shieldDiagonal = false;
                        return sidePos;
                    }
                }
            }
        }

        return null;
    }

    private BlockPos findDistanceShieldPos(int min, int max) {
        List<BlockPos> candidates = new ArrayList<>();
        for (int dx = -max; dx <= max; dx++) {
            for (int dz = -max; dz <= max; dz++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dz));
                if (dist < min || dist > max) continue;
                BlockPos pos = currentAnchorPos.offset(dx, 0, dz);
                ItemStack glowStack = Items.GLOWSTONE.getDefaultInstance();
                if (isValidShieldPos(pos, Direction.UP, glowStack) && isSupportedOnGround(pos)) {
                    candidates.add(pos);
                }
            }
        }

        if (candidates.isEmpty()) return null;
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private BlockPos findFallbackShieldPos() {
        if (!mc.player.isShiftKeyDown()) return null;

        Vec3 playerPos = getShieldPlayerPos();
        Vec3 anchorPos = Vec3.atCenterOf(currentAnchorPos);
        double dx = playerPos.x - anchorPos.x;
        double dz = playerPos.z - anchorPos.z;
        Direction facing = nearestHorizontal(dx, dz);
        ItemStack glowStack = Items.GLOWSTONE.getDefaultInstance();

        BlockPos sidePos = currentAnchorPos.relative(facing);
        if (isValidShieldPos(sidePos, facing, glowStack) && isSupportedOnGround(sidePos)) {
            shieldSide = Direction.UP;
            shieldSidePlacement = false;
            return sidePos;
        }

        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (side == facing) continue;
            BlockPos pos = currentAnchorPos.relative(side);
            if (!isValidShieldPos(pos, side, glowStack)) continue;
            if (isSupportedOnGround(pos)) {
                shieldSide = Direction.UP;
                shieldSidePlacement = false;
                return pos;
            }
        }

        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos pos = currentAnchorPos.relative(side);
            if (!isValidShieldPos(pos, side, glowStack)) continue;
            if (trySetShieldPlacement(pos)) return pos;
        }

        return null;
    }

    private static Direction nearestHorizontal(double dx, double dz) {
        Direction best = Direction.NORTH;
        double bestDot = Double.NEGATIVE_INFINITY;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            double dot = dx * side.getStepX() + dz * side.getStepZ();
            if (dot > bestDot) {
                bestDot = dot;
                best = side;
            }
        }
        return best;
    }

    private boolean trySetShieldPlacement(BlockPos pos) {
        if (pos.equals(currentAnchorPos)) return false;
        ItemStack glowStack = Items.GLOWSTONE.getDefaultInstance();
        if (!BlockUtils.canBeReplacedWith(mc.level.getBlockState(pos), glowStack)) return false;
        if (BlockUtils.hasBlockingEntity(new AABB(pos))) return false;

        BlockPos below = pos.below();
        if (!below.equals(currentAnchorPos)) {
            BlockState belowState = mc.level.getBlockState(below);
            if (!belowState.isAir() && !BlockUtils.canBeReplacedWith(belowState, glowStack)
                    && !belowState.getCollisionShape(mc.level, below).isEmpty()) {
                shieldSide = Direction.UP;
                shieldSidePlacement = false;
                return true;
            }
        }

        for (Direction side : Direction.values()) {
            if (side == Direction.DOWN) continue;
            BlockPos neighbor = pos.relative(side);
            if (neighbor.equals(currentAnchorPos)) continue;
            if (!BlockUtils.isSolidBlock(neighbor)) continue;
            Direction clickFace = side.getOpposite();
            if (strict.getValue() && !BlockUtils.isFaceVisible(neighbor, clickFace)) continue;
            shieldSide = clickFace;
            shieldSidePlacement = true;
            return true;
        }

        return false;
    }

    private boolean isShieldBlocking(BlockPos pos) {
        Vec3 anchor = Vec3.atCenterOf(currentAnchorPos);
        Vec3 player = getShieldPlayerPos();
        Vec3 block = Vec3.atCenterOf(pos);
        double vx = player.x - anchor.x;
        double vy = player.y - anchor.y;
        double vz = player.z - anchor.z;
        double wx = block.x - anchor.x;
        double wy = block.y - anchor.y;
        double wz = block.z - anchor.z;
        double vv = vx * vx + vy * vy + vz * vz;
        if (vv < 1.0E-6) return false;
        double t = (wx * vx + wy * vy + wz * vz) / vv;
        if (t <= 0.0 || t >= 1.0) return false;
        double nx = wx - t * vx;
        double ny = wy - t * vy;
        double nz = wz - t * vz;
        return nx * nx + ny * ny + nz * nz <= 0.64;
    }

    private boolean isValidShieldPos(BlockPos pos, Direction side, ItemStack item) {
        if (pos.equals(currentAnchorPos)) return false;
        if (placedShields.contains(pos)) return false;
        if (BlockUtils.hasBlockingEntity(new AABB(pos))) return false;
        if (!BlockUtils.canBeReplacedWith(mc.level.getBlockState(pos), item)) return false;
        return isShieldBlocking(pos);
    }

    private boolean isSupportedOnGround(BlockPos pos) {
        BlockPos below = pos.below();
        if (below.equals(currentAnchorPos)) return false;
        BlockState state = mc.level.getBlockState(below);
        return !state.isAir() && !BlockUtils.canBeReplacedWith(state, Items.GLOWSTONE.getDefaultInstance())
                && !state.getCollisionShape(mc.level, below).isEmpty();
    }

    private boolean isAnchorCharged(BlockPos pos) {
        if (pos == null || !mc.level.isLoaded(pos)) return false;
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) > 0;
    }

    private boolean hasExistingShield() {
        Vec3 playerPos = getShieldPlayerPos();
        Vec3 anchorPos = Vec3.atCenterOf(currentAnchorPos);
        Vec3 toAnchor = anchorPos.subtract(playerPos);
        double distance = toAnchor.length();
        if (distance < 1.0) return false;

        Vec3 dir = toAnchor.scale(1.0 / distance);
        double start = Math.min(distance, 3.5);
        double end = 0.5;
        for (double d = start; d >= end; d -= 0.3) {
            Vec3 point = playerPos.add(dir.scale(d));
            BlockPos pos = BlockPos.containing(point);
            if (isExistingShield(pos)) return true;
        }

        if (placeMode.is("Cover")) {
            double dx = playerPos.x - (currentAnchorPos.getX() + 0.5);
            double dz = playerPos.z - (currentAnchorPos.getZ() + 0.5);
            Direction xDir = dx > 0 ? Direction.EAST : Direction.WEST;
            Direction zDir = dz > 0 ? Direction.SOUTH : Direction.NORTH;
            for (Direction side : new Direction[]{xDir, zDir}) {
                BlockPos pos = currentAnchorPos.relative(side);
                if (isShieldBlocking(pos) && isExistingShield(pos)) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean isExistingShield(BlockPos pos) {
        if (pos.equals(currentAnchorPos)) return false;
        BlockState state = mc.level.getBlockState(pos);
        if (BlockUtils.canBeReplacedWith(state, Items.GLOWSTONE.getDefaultInstance())) return false;
        return Block.isShapeFullBlock(state.getCollisionShape(mc.level, pos));
    }

    private boolean isExplosionSafe() {
        if (currentAnchorPos == null || mc.player == null) return false;
        Vec3 explosionCenter = Vec3.atCenterOf(currentAnchorPos);
        float health = mc.player.getHealth() + mc.player.getAbsorptionAmount();
        float threshold = minHealth.getValue().floatValue();

        float actual = anchorDamage(mc.player, explosionCenter, ProtectionMode.NONE);
        float pppp = anchorDamage(mc.player, explosionCenter, ProtectionMode.PPPP);
        float ppbp = anchorDamage(mc.player, explosionCenter, ProtectionMode.PPBP);

        float worstDamage = Math.max(actual, Math.max(pppp, ppbp));
        worstDamage *= 1.12f;

        return health - worstDamage > threshold;
    }

    private boolean selectExplosionItem() {
        int preferredSlot = detonateSlot.getValue().intValue() - 1;
        if (isHotbarSlotSafe(preferredSlot)) {
            InvUtils.swap(preferredSlot, false);
            return true;
        }

        if (isExplosionHandSafe(mc.player.getMainHandItem())) return true;

        if (isHotbarSlotSafe(originalSlot)) {
            InvUtils.swap(originalSlot, false);
            return true;
        }

        for (int slot = 0; slot < 9; slot++) {
            if (isHotbarSlotSafe(slot)) {
                InvUtils.swap(slot, false);
                return true;
            }
        }

        return false;
    }

    private boolean isHotbarSlotSafe(int slot) {
        if (slot < 0 || slot > 8) return false;
        return isExplosionHandSafe(mc.player.getInventory().getItem(slot));
    }

    private static boolean isExplosionHandSafe(ItemStack stack) {
        return !stack.is(Items.GLOWSTONE) && !stack.is(Items.RESPAWN_ANCHOR);
    }

    private void switchBackToOriginal() {
        if (!swapBack.getValue()) return;
        if (originalSlot >= 0 && originalSlot <= 8) {
            InvUtils.swap(originalSlot, false);
        }
    }

    private void abortSequence() {
        switchBackToOriginal();
        resetState();
    }

    private void applyTargetRotation() {
        if (targetRotation == null || !rotate.getValue()) return;

        Rot2f patchedTarget = RotationUtils.applySensitivityPatch(targetRotation);
        int minSpeed = Math.min(rotationSpeedMin.getValue().intValue(), rotationSpeedMax.getValue().intValue());
        int maxSpeed = Math.max(rotationSpeedMin.getValue().intValue(), rotationSpeedMax.getValue().intValue());
        int speed = ThreadLocalRandom.current().nextInt(minSpeed, maxSpeed + 1);

        Rotation from = RotationHandler.sentRotation != null
                ? RotationHandler.sentRotation
                : new Rotation(mc.player.getYRot(), mc.player.getXRot());
        float yawDiff = Mth.wrapDegrees(patchedTarget.getYaw() - from.getYaw());
        float pitchDiff = patchedTarget.getPitch() - from.getPitch();
        double distance = Math.sqrt(yawDiff * yawDiff + pitchDiff * pitchDiff);
        Rotation desired = new Rotation(patchedTarget.getYaw(), patchedTarget.getPitch());
        if (speed < 180 && distance > speed) {
            float scale = (float) (speed / distance);
            desired = new Rotation(from.getYaw() + yawDiff * scale, from.getPitch() + pitchDiff * scale);
        }

        RotationHandler.setTargetRotation(desired);
        RotationHandler.isRotating = true;
        ownsRotation = true;
    }

    private boolean rotationAimed() {
        if (targetRotation == null || !rotate.getValue()) return true;
        Rotation current = RotationHandler.sentRotation != null && ownsRotation
                ? RotationHandler.sentRotation
                : new Rotation(mc.player.getYRot(), mc.player.getXRot());
        float yawDiff = Math.abs(Mth.wrapDegrees(targetRotation.getYaw() - current.getYaw()));
        float pitchDiff = Math.abs(targetRotation.getPitch() - current.getPitch());
        return yawDiff < 0.5f && pitchDiff < 0.5f;
    }

    private Rot2f getTargetRotation(Vec3 targetPos) {
        return RotationUtils.calculate(mc.player.getEyePosition(), targetPos);
    }

    private boolean placeAtAvoiding(BlockPos placePos, BlockPos avoidPos) {
        if (placePos == null) return false;

        ItemStack handItem = mc.player.getMainHandItem();
        for (Direction dir : Direction.values()) {
            BlockPos neighbor = placePos.relative(dir);
            if (neighbor.equals(avoidPos)) continue;
            BlockState state = mc.level.getBlockState(neighbor);
            if (state.isAir() || BlockUtils.canBeReplacedWith(state, handItem)) continue;
            interactBlock(neighbor, dir.getOpposite());
            setShiftState(false);
            return true;
        }
        setShiftState(false);
        return false;
    }

    private void interactBlock(BlockPos pos, Direction side) {
        Vec3 hitVec = new Vec3(
                pos.getX() + 0.5 + side.getStepX() * 0.45,
                pos.getY() + 0.5 + side.getStepY() * 0.45,
                pos.getZ() + 0.5 + side.getStepZ() * 0.45
        );
        BlockHitResult hit = new BlockHitResult(hitVec, side, pos, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        mc.player.swing(InteractionHand.MAIN_HAND);
    }

    private static void setShiftState(boolean state) {
        mc.player.setShiftKeyDown(state);
    }

    private void addRenderBox(BlockPos pos) {
        if (render.getValue() && pos != null) {
            renderBoxes.add(new RenderBox(pos, System.currentTimeMillis()));
        }
    }

    private void doWaitShield() {
        if (hasAssistShield()) {
            cooldownMs = 0;
            actionTimer.reset();
            stage = Stage.WAIT_ANCHOR;
            return;
        }

        if (!(mc.hitResult instanceof BlockHitResult blockHit)) return;

        BlockPos hitPos = blockHit.getBlockPos();
        Direction hitSide = blockHit.getDirection();

        if (tryAssistShieldPlace(hitPos, hitPos.below(), Direction.UP)) return;
        if (hitPos.equals(currentAnchorPos)) return;
        BlockPos placePos = hitPos.relative(hitSide);
        tryAssistShieldPlace(placePos, hitPos, hitSide);
    }

    private boolean hasAssistShield() {
        for (BlockPos pos : placedShields) {
            BlockState state = mc.level.getBlockState(pos);
            if (Block.isShapeFullBlock(state.getCollisionShape(mc.level, pos))) return true;
        }
        return hasExistingShield();
    }

    private boolean tryAssistShieldPlace(BlockPos pos, BlockPos interactPos, Direction interactSide) {
        if (pos.equals(currentAnchorPos) || placedShields.contains(pos)) return false;
        if (!BlockUtils.canBeReplacedWith(mc.level.getBlockState(pos), Items.GLOWSTONE.getDefaultInstance()))
            return false;
        if (BlockUtils.hasBlockingEntity(new AABB(pos))) return false;

        FindItemResult glowstone = InvUtils.findInHotbar(Items.GLOWSTONE);
        if (!glowstone.found()) return false;

        InvUtils.swap(glowstone.slot(), false);
        setShiftState(true);
        interactBlock(interactPos, interactSide);
        setShiftState(false);

        placedShields.add(pos);
        return true;
    }

    private void doWaitAnchor() {
        if (!isAimingAtAnchor()) return;

        if (mode.is("Assist") && !hasAssistShield()) {
            cooldownMs = 0;
            actionTimer.reset();
            stage = Stage.WAIT_SHIELD;
            return;
        }

        BlockState state = mc.level.getBlockState(currentAnchorPos);
        if (!state.is(Blocks.RESPAWN_ANCHOR)) {
            abortSequence();
            return;
        }

        if (chargesRemaining < 0) {
            chargesRemaining = calculateChargeActions(state);
        }

        if (chargesRemaining > 0) {
            if (!isExplosionSafe()) {
                abortSequence();
                return;
            }
            FindItemResult glowstone = InvUtils.findInHotbar(Items.GLOWSTONE);
            if (!glowstone.found()) return;
            InvUtils.swap(glowstone.slot(), false);
            interactBlock(currentAnchorPos, BlockUtils.getVisibleFace(currentAnchorPos));
            chargesRemaining--;

            if (chargesRemaining > 0) {
                scheduleCooldown(chargeMinDelay, chargeMaxDelay);
            } else {
                scheduleCooldown(detonateMinDelay, detonateMaxDelay);
            }
            return;
        }

        if (!isExplosionSafe()) {
            abortSequence();
            return;
        }
        if (selectExplosionItem()) {
            interactBlock(currentAnchorPos, BlockUtils.getVisibleFace(currentAnchorPos));
            finishSequence();
        } else {
            abortSequence();
        }
    }

    private boolean isAimingAtAnchor() {
        return mc.hitResult instanceof BlockHitResult blockHit
                && blockHit.getBlockPos().equals(currentAnchorPos);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.gameRenderer == null) return;
        PoseStack poseStack = event.poseStack();
        long time = System.currentTimeMillis();
        renderBoxes.removeIf(box -> time - box.startTime() > 1000);
        float width = lineWidth.getValue().floatValue();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();

        poseStack.pushPose();
        try {
            // The source render scheduler receives world coordinates. This pose stack carries
            // only the camera rotation, so apply the camera translation explicitly.
            poseStack.translate(-camera.x, -camera.y, -camera.z);
            for (RenderBox box : renderBoxes) {
                float progress = Mth.clamp((float) (time - box.startTime()) / 1000.0f, 0.0f, 1.0f);
                AABB bounds = new AABB(box.pos());
                Color fill = withAlpha(sideColor.getValue(), 1.0f - progress);
                RenderUtil.drawFilledColoredBox(bounds, poseStack, fill, fill);
                Color outline = withAlpha(lineColor.getValue(), 1.0f - progress);
                drawBoxOutline(poseStack, bounds, outline, width);
            }

            if (!mode.is("Assist") || currentAnchorPos == null) return;
            Vec3 anchorCenter = Vec3.atCenterOf(currentAnchorPos);
            drawLine(poseStack, anchorCenter, mc.player.position(), lineColor.getValue(), width);

            if (stage == Stage.WAIT_ANCHOR) {
                AABB bounds = new AABB(currentAnchorPos);
                RenderUtil.drawFilledColoredBox(bounds, poseStack, sideColor.getValue(), sideColor.getValue());
                drawBoxOutline(poseStack, bounds, lineColor.getValue(), width);
            }
        } finally {
            poseStack.popPose();
        }
    }

    private static Color withAlpha(Color color, float multiplier) {
        int alpha = Mth.clamp((int) (color.getAlpha() * multiplier), 0, 255);
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }

    /** RenderUtil hardcodes a 1.5 px outline; the source uses the configured line width. */
    private static void drawBoxOutline(PoseStack poseStack, AABB box, Color color, float width) {
        float minX = (float) box.minX;
        float minY = (float) box.minY;
        float minZ = (float) box.minZ;
        float maxX = (float) box.maxX;
        float maxY = (float) box.maxY;
        float maxZ = (float) box.maxZ;
        drawLines(poseStack, color, width,
                minX, minY, minZ, maxX, minY, minZ,
                maxX, minY, minZ, maxX, minY, maxZ,
                maxX, minY, maxZ, minX, minY, maxZ,
                minX, minY, maxZ, minX, minY, minZ,
                minX, maxY, minZ, maxX, maxY, minZ,
                maxX, maxY, minZ, maxX, maxY, maxZ,
                maxX, maxY, maxZ, minX, maxY, maxZ,
                minX, maxY, maxZ, minX, maxY, minZ,
                minX, minY, minZ, minX, maxY, minZ,
                maxX, minY, minZ, maxX, maxY, minZ,
                maxX, minY, maxZ, maxX, maxY, maxZ,
                minX, minY, maxZ, minX, maxY, maxZ);
    }

    private static void drawLine(PoseStack poseStack, Vec3 from, Vec3 to, Color color, float width) {
        drawLines(poseStack, color, width,
                (float) from.x, (float) from.y, (float) from.z,
                (float) to.x, (float) to.y, (float) to.z);
    }

    private static void drawLines(PoseStack poseStack, Color color, float width, float... positions) {
        Matrix4f matrix = poseStack.last().pose();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        ShaderInstance previousShader = RenderSystem.getShader();
        float previousLineWidth = RenderSystem.getShaderLineWidth();
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.lineWidth(Math.max(width, 0.1f));
            builder.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            for (int i = 0; i < positions.length; i += 6) {
                builder.vertex(matrix, positions[i], positions[i + 1], positions[i + 2])
                        .color(color.getRGB()).endVertex();
                builder.vertex(matrix, positions[i + 3], positions[i + 4], positions[i + 5])
                        .color(color.getRGB()).endVertex();
            }
            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                try {
                    BufferBuilder.RenderedBuffer partial = builder.end();
                    partial.release();
                } catch (RuntimeException ignored) {
                    // Never mask the original failure with a cleanup failure.
                }
            }
            RenderSystem.lineWidth(previousLineWidth);
            RenderSystem.setShader(() -> previousShader);
        }
    }

    private void resetState() {
        stage = Stage.IDLE;
        currentAnchorPos = null;
        shieldPos = null;
        shieldSide = null;
        shieldSidePlacement = false;
        shieldDiagonal = false;
        targetRotation = null;
        targetBlockPos = null;
        originalRotation = null;
        returningRotation = false;
        originalSlot = -1;
        stageTicksElapsed = 0;
        cooldownMs = 0;
        chargesRemaining = -1;
        placedShields.clear();
        renderBoxes.clear();
        pendingAnchorPos = null;
        pendingAnchorHit = null;
        actionTimer.setTimeMs(System.currentTimeMillis());
        if (ownsRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
            ownsRotation = false;
        }
    }

    private Vec3 getShieldPlayerPos() {
        if (!prediction.getValue() || mc.player == null || mc.level == null) {
            return mc.player.position();
        }

        int steps = Math.max(1, Math.min(20, (int) Math.ceil(predictionStrength.getValue().doubleValue())));
        Vec3 motion = averageMotion(Math.min(20, Math.max(2, steps)));
        AABB box = mc.player.getBoundingBox();
        for (int i = 0; i < steps; i++) {
            AABB moved = box.move(motion);
            if (mc.level.getBlockCollisions(mc.player, moved).iterator().hasNext()) break;
            box = moved;
            motion = new Vec3(motion.x, (motion.y - 0.08) * 0.98, motion.z);
        }
        return box.getCenter();
    }

    private Vec3 averageMotion(int samples) {
        if (motionHistory.isEmpty()) return mc.player.getDeltaMovement();
        Vec3 sum = new Vec3(0.0, 0.0, 0.0);
        int count = 0;
        for (Vec3 motion : motionHistory) {
            if (count++ >= samples) break;
            sum = sum.add(motion);
        }
        Vec3 average = sum.scale(1.0 / count);
        return new Vec3(average.x, (average.y - 0.08) * 0.98, average.z);
    }

    public boolean isActive() {
        return isEnabled() && stage != Stage.IDLE;
    }

    public void abort() {
        resetState();
    }

    private void scheduleCooldown(NumberSetting minDelay, NumberSetting maxDelay) {
        cooldownMs = getDelayMs(minDelay, maxDelay);
        actionTimer.reset();
    }

    private static int getDelayMs(NumberSetting minDelay, NumberSetting maxDelay) {
        int min = (int) Math.max(0, minDelay.getValue().doubleValue() * 10.0);
        int max = (int) Math.max(min + 1, maxDelay.getValue().doubleValue() * 10.0);
        return randomInclusive(min, max);
    }

    private boolean shouldPlaceExtraShield() {
        if (mode.is("Assist")) return false;
        return multiShield.getValue()
                && placedShields.size() < maxExtraShields.getValue().intValue()
                && ThreadLocalRandom.current().nextInt(100) < multiShieldChance.getValue().intValue();
    }

    private static int randomInclusive(int min, int max) {
        int actualMin = Math.max(0, Math.min(min, max));
        int actualMax = Math.max(actualMin, Math.max(min, max));
        return ThreadLocalRandom.current().nextInt(actualMin, actualMax + 1);
    }

    /**
     * Attacks the closest live end crystal within 4 blocks of the crosshair,
     * provided there is a replaceable block to place against along the look ray.
     */
    private boolean breakCrosshairCrystal() {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getLookAngle();
        Vec3 end = eye.add(look.scale(4.0));

        BlockPos placePos = null;
        for (double d = 0.1; d <= 4.0; d += 0.1) {
            Vec3 point = eye.add(look.scale(d));
            BlockPos pos = BlockPos.containing(point);
            BlockState state = mc.level.getBlockState(pos);
            if (state.isAir() || state.canBeReplaced()) {
                placePos = pos;
                break;
            }
        }
        if (placePos == null) return false;

        EndCrystal target = null;
        double bestDistSq = Double.MAX_VALUE;
        AABB searchBox = new AABB(
                Math.min(eye.x, end.x) - 0.5, Math.min(eye.y, end.y) - 0.5, Math.min(eye.z, end.z) - 0.5,
                Math.max(eye.x, end.x) + 0.5, Math.max(eye.y, end.y) + 0.5, Math.max(eye.z, end.z) + 0.5);
        for (EndCrystal crystal : mc.level.getEntitiesOfClass(EndCrystal.class, searchBox)) {
            if (!crystal.isAlive()) continue;
            Vec3 toCrystal = crystal.position().subtract(eye);
            double projection = toCrystal.dot(look);
            if (projection < 0 || projection > 4.0) continue;
            Vec3 closest = eye.add(look.scale(projection));
            if (closest.distanceToSqr(crystal.position()) > 1.5 * 1.5) continue;
            double distSq = eye.distanceToSqr(crystal.position());
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                target = crystal;
            }
        }

        if (target == null) return false;
        mc.gameMode.attack(mc.player, target);
        mc.player.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    /** Client-side reproduction of vanilla explosion damage against the local player. */
    private static float anchorDamage(LivingEntity target, Vec3 center, ProtectionMode mode) {
        if (target.isInvulnerable()) return 0.0f;

        float doubleRadius = ANCHOR_EXPLOSION_RADIUS * 2.0f;
        double dist = target.position().distanceTo(center) / doubleRadius;
        if (dist > 1.0) return 0.0f;

        float exposure = seenPercent(center, target.getBoundingBox(), target);
        if (exposure <= 0.0f) return 0.0f;

        double impact = (1.0 - dist) * exposure;
        float damage = (float) ((impact * impact + impact) / 2.0 * 7.0 * doubleRadius + 1.0);
        if (target instanceof Player player) {
            damage = applyDifficulty(damage, player);
        }

        damage = applyArmor(target, damage);
        damage = applyResistance(target, damage);
        damage = applyProtection(target, damage, mode);
        return Math.max(0.0f, damage);
    }

    private static float seenPercent(Vec3 center, AABB bounds, LivingEntity target) {
        double xs = 1.0 / ((bounds.maxX - bounds.minX) * 2.0 + 1.0);
        double ys = 1.0 / ((bounds.maxY - bounds.minY) * 2.0 + 1.0);
        double zs = 1.0 / ((bounds.maxZ - bounds.minZ) * 2.0 + 1.0);
        double xOffset = (1.0 - Math.floor(1.0 / xs) * xs) / 2.0;
        double zOffset = (1.0 - Math.floor(1.0 / zs) * zs) / 2.0;
        if (xs < 0.0 || ys < 0.0 || zs < 0.0) return 0.0f;

        int hits = 0;
        int total = 0;
        for (double xx = 0.0; xx <= 1.0; xx += xs) {
            for (double yy = 0.0; yy <= 1.0; yy += ys) {
                for (double zz = 0.0; zz <= 1.0; zz += zs) {
                    Vec3 from = new Vec3(
                            Mth.lerp((float) xx, (float) bounds.minX, (float) bounds.maxX) + xOffset,
                            Mth.lerp((float) yy, (float) bounds.minY, (float) bounds.maxY),
                            Mth.lerp((float) zz, (float) bounds.minZ, (float) bounds.maxZ) + zOffset);
                    HitResult result = mc.level.clip(new ClipContext(
                            from, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target));
                    if (result.getType() == HitResult.Type.MISS) hits++;
                    total++;
                }
            }
        }
        return total == 0 ? 0.0f : (float) hits / total;
    }

    private static float applyDifficulty(float damage, Player player) {
        Difficulty difficulty = player.level().getDifficulty();
        return switch (difficulty) {
            case PEACEFUL -> 0.0f;
            case EASY -> Math.min(damage / 2.0f + 1.0f, damage);
            case NORMAL -> damage;
            case HARD -> damage * 1.5f;
        };
    }

    private static float applyArmor(LivingEntity target, float damage) {
        float armor = (float) target.getAttributeValue(Attributes.ARMOR);
        float toughness = (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        float divisor = 2.0f + toughness / 4.0f;
        float effective = Mth.clamp(armor - damage / divisor, armor * 0.2f, 20.0f);
        return damage * (1.0f - effective / 25.0f);
    }

    private static float applyResistance(LivingEntity target, float damage) {
        if (!target.hasEffect(MobEffects.DAMAGE_RESISTANCE)) return damage;
        int amplifier = target.getEffect(MobEffects.DAMAGE_RESISTANCE).getAmplifier();
        int remaining = 25 - (amplifier + 1) * 5;
        return Math.max(damage * remaining / 25.0f, 0.0f);
    }

    private static float applyProtection(LivingEntity target, float damage, ProtectionMode mode) {
        float protection = 0.0f;
        if (mode == ProtectionMode.NONE) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (!slot.isArmor()) continue;
                ItemStack stack = target.getItemBySlot(slot);
                if (stack.isEmpty()) continue;
                protection += EnchantmentHelper.getItemEnchantmentLevel(Enchantments.ALL_DAMAGE_PROTECTION, stack);
                protection += 2.0f * EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLAST_PROTECTION, stack);
            }
        } else if (mode == ProtectionMode.PPPP) {
            protection = 16.0f;
        } else if (mode == ProtectionMode.PPBP) {
            protection = 20.0f;
        }
        return damage * (1.0f - Mth.clamp(protection, 0.0f, 20.0f) / 25.0f);
    }
}
