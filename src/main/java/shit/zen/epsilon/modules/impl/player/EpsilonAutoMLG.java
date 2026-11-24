package shit.zen.epsilon.modules.impl.player;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.movement.EpsilonNoSlowdown;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Port of Epsilon's Auto MLG to OpenZen / Minecraft 1.20.1.
 *
 * <p>ClientTickEvent.Pre becomes {@link TickEvent}. Rotations are handed to
 * {@link RotationManager} (backed by OpenZen's RotationHandler) instead of
 * Epsilon's timed, priority-based rotation manager; the two-phase
 * "rotate first, interact on a later tick" handshake of the original is kept.
 * The handler runs at {@link EventPriority#LOWEST} so it applies its rotation
 * after RotationHandler's own priority chain has made its choice for the tick.
 */
public class EpsilonAutoMLG extends Module {

    public static EpsilonAutoMLG INSTANCE;

    private final NumberSetting interactDelay = new NumberSetting("Interact Delay", 60, 0, 300, 5);
    private final NumberSetting collectDelayTicks = new NumberSetting("Collect Delay Ticks", 2, 0, 10, 1);

    private boolean mlgCompleted = true;
    private final Timer interactTimer = new Timer();
    private int quickCollectDelayTicks;

    private boolean shouldInteract;
    private int pendingSlot = -1;

    private Rot2f lockedRotation;
    private boolean waitingForRotation;

    private boolean grimShouldCollect;
    private Rot2f grimCollectRotation;
    private int grimCollectSlot = -1;
    private boolean grimWaitingCollectRotation;
    private final Timer swapTimer = new Timer();
    private boolean pendingSwapBack;

    private static final int WAIT_TIMEOUT_TICKS = 100;
    private static final int WATER_SEARCH_RADIUS = 5;
    private static final double MAX_REACH_SQR = 4.5 * 4.5;

    private Rotation submittedRotation;
    private BlockPos lastPlacementPos;
    private int waitStartTick = -1;

    public EpsilonAutoMLG() {
        super("Auto MLG", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        resetCycleSafe();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        resetCycleSafe();
        super.onDisable();
    }

    @EventTarget(EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (isScaffoldEmergencyActive()) return;

        if (isWaitStateActive()) {
            if (waitStartTick < 0) {
                waitStartTick = mc.player.tickCount;
            }
            if (mc.player.tickCount - waitStartTick > WAIT_TIMEOUT_TICKS
                    || mc.player.onGround() || awaitedItemsGone()) {
                resetCycleSafe();
                return;
            }
        } else {
            waitStartTick = -1;
        }

        if ((isFalling() || mc.player.isInWater() || mc.player.isInLava()) && !mlgCompleted) {
            mc.player.setSprinting(false);
        }

        if (pendingSwapBack && swapTimer.passedMillise(200)) {
            InvUtils.swapBack();
            pendingSwapBack = false;
        }

        if (grimShouldCollect) {
            if (quickCollectDelayTicks > 0) {
                quickCollectDelayTicks--;
            } else if (grimWaitingCollectRotation && grimCollectRotation != null) {
                setRotation(grimCollectRotation);

                if (isFacing(grimCollectRotation, 2.0f, 2.5f)) {
                    InvUtils.swap(grimCollectSlot, true);
                    if (useItem()) {
                        mc.player.swing(InteractionHand.MAIN_HAND);
                        pendingSwapBack = true;
                        swapTimer.reset();
                        completeMlgCycle();
                    } else {
                        grimWaitingCollectRotation = false;
                        grimCollectRotation = null;
                        grimCollectSlot = -1;
                    }
                }
            } else {
                if (InvUtils.findInHotbar(Items.WATER_BUCKET).found()) {
                    InvUtils.swapBack();
                    completeMlgCycle();
                    return;
                }

                FindItemResult bucket = InvUtils.findInHotbar(Items.BUCKET);
                if (bucket.found()) {
                    BlockPos waterPos = grimFindCollectableWater();
                    if (waterPos != null) {
                        Vec3 eyesPos = mc.player.getEyePosition();
                        double hitX = Mth.clamp(eyesPos.x, waterPos.getX(), waterPos.getX() + 1.0);
                        double hitZ = Mth.clamp(eyesPos.z, waterPos.getZ(), waterPos.getZ() + 1.0);
                        Vec3 hitVec = new Vec3(hitX, waterPos.getY() + 0.875, hitZ);
                        Rot2f rotation = RotationUtils.calculate(hitVec);
                        setRotation(rotation);
                        grimCollectRotation = rotation;
                        grimCollectSlot = bucket.slot();
                        grimWaitingCollectRotation = true;
                    }
                }
            }
            return;
        }

        if (waitingForRotation && lockedRotation != null) {
            setRotation(lockedRotation);

            if (!isFacing(lockedRotation, 1.6f, 2.0f)) return;

            if (shouldInteract && pendingSlot != -1) {
                InvUtils.swap(pendingSlot, true);
                if (interactTimer.passedMillise(interactDelay.getValue().doubleValue()) && useItem()) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                    interactTimer.reset();
                    quickCollectDelayTicks = collectDelayTicks.getValue().intValue();
                    grimShouldCollect = true;
                    resetPending();
                }
            }
            return;
        }

        if (isFalling() && !grimShouldCollect) {
            mlgCompleted = false;

            FindItemResult waterBucket = InvUtils.findInHotbar(Items.WATER_BUCKET);

            if (waterBucket.found()) {
                BlockPos bestPos = getBestPos();
                if (bestPos != null) {
                    if (shouldSkipMlgPlacement(bestPos)) {
                        mlgCompleted = true;
                        resetPending();
                        return;
                    }

                    double dist = mc.player.getEyePosition()
                            .distanceTo(Vec3.atCenterOf(bestPos).add(0.0, 0.5, 0.0));

                    if (dist < 10) {
                        Vec3 targetVec = new Vec3(bestPos.getX() + 0.5, bestPos.getY() + 1.0, bestPos.getZ() + 0.5);
                        Rot2f rotation = RotationUtils.calculate(targetVec);
                        setRotation(rotation);

                        if (rotation.getPitch() > 45) {
                            Vec3 eyesPos = mc.player.getEyePosition();
                            BlockPos neighbor = bestPos.below();

                            double hitX = Mth.clamp(eyesPos.x, neighbor.getX(), neighbor.getX() + 1.0);
                            double hitZ = Mth.clamp(eyesPos.z, neighbor.getZ(), neighbor.getZ() + 1.0);
                            Vec3 hitVec = new Vec3(hitX, neighbor.getY() + 1.0, hitZ);

                            if (eyesPos.distanceTo(hitVec) > 4.5) return;

                            Rot2f preciseRotation = RotationUtils.calculate(hitVec);
                            setRotation(preciseRotation);

                            EpsilonNoSlowdown noSlowdown = EpsilonNoSlowdown.INSTANCE;
                            if (noSlowdown != null && noSlowdown.isWorking()) {
                                mc.player.displayClientMessage(Component.literal(
                                        "[Auto MLG] " + noSlowdown.getName() + " disabled for water placement"), false);
                                noSlowdown.stop();
                            }

                            pendingSlot = waterBucket.slot();
                            shouldInteract = true;

                            lastPlacementPos = bestPos;
                            lockedRotation = preciseRotation;
                            waitingForRotation = true;
                        }
                    }
                }
            }
        }
    }

    private boolean isWaitStateActive() {
        return waitingForRotation || grimShouldCollect || grimWaitingCollectRotation;
    }

    private boolean awaitedItemsGone() {
        if (waitingForRotation) {
            return !InvUtils.findInHotbar(Items.WATER_BUCKET).found();
        }
        if (grimWaitingCollectRotation) {
            return !InvUtils.findInHotbar(Items.BUCKET).found();
        }
        if (grimShouldCollect) {
            return !InvUtils.findInHotbar(Items.WATER_BUCKET).found()
                    && !InvUtils.findInHotbar(Items.BUCKET).found();
        }
        return false;
    }

    private BlockPos grimFindCollectableWater() {
        Vec3 eyesPos = mc.player.getEyePosition();
        BlockPos center = lastPlacementPos != null ? lastPlacementPos
                : BlockPos.containing(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        BlockPos bestPos = null;
        double bestRank = Double.MAX_VALUE;

        // The bucket is used from up to 4.5 blocks away, so a +/-1 scan around
        // the player misses water that flowed away from the placement point.
        for (int x = -WATER_SEARCH_RADIUS; x <= WATER_SEARCH_RADIUS; x++) {
            for (int y = -WATER_SEARCH_RADIUS; y <= WATER_SEARCH_RADIUS; y++) {
                for (int z = -WATER_SEARCH_RADIUS; z <= WATER_SEARCH_RADIUS; z++) {
                    BlockPos check = center.offset(x, y, z);
                    FluidState fluidState = mc.level.getFluidState(check);
                    if (!fluidState.isSourceOfType(Fluids.WATER)) continue;

                    double hitX = Mth.clamp(eyesPos.x, check.getX(), check.getX() + 1.0);
                    double hitZ = Mth.clamp(eyesPos.z, check.getZ(), check.getZ() + 1.0);
                    Vec3 targetVec = new Vec3(hitX, check.getY() + 0.875, hitZ);
                    double distance = eyesPos.distanceToSqr(targetVec);
                    if (distance > MAX_REACH_SQR) continue;

                    // Probe the recorded placement coordinate first.
                    double rank = check.equals(lastPlacementPos) ? -1.0 : distance;
                    if (rank >= bestRank) continue;
                    if (!canSeePosition(eyesPos, targetVec, check)) continue;

                    bestRank = rank;
                    bestPos = check;
                }
            }
        }

        return bestPos;
    }

    private boolean canSeePosition(Vec3 from, Vec3 to, BlockPos targetBlock) {
        ClipContext context = new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.SOURCE_ONLY, mc.player);
        BlockHitResult result = mc.level.clip(context);
        if (result.getType() == HitResult.Type.MISS) return true;
        return result.getBlockPos().equals(targetBlock);
    }

    private boolean shouldSkipMlgPlacement(BlockPos bestPos) {
        BlockPos landingPos = bestPos.below();
        BlockState landingState = mc.level.getBlockState(landingPos);
        if (landingState.isAir()) return false;
        if (!landingState.hasProperty(BlockStateProperties.WATERLOGGED)) return false;

        if (landingState.getBlock() instanceof SlabBlock) {
            SlabType slabType = landingState.getValue(SlabBlock.TYPE);
            if (slabType == SlabType.BOTTOM) {
                return false;
            }
        }

        return true;
    }

    private void completeMlgCycle() {
        mlgCompleted = true;
        quickCollectDelayTicks = 0;
        grimShouldCollect = false;
        grimCollectRotation = null;
        grimCollectSlot = -1;
        grimWaitingCollectRotation = false;
        lastPlacementPos = null;
        resetPending();
    }

    private BlockPos getBestPos() {
        Vec3 velocity = mc.player.getDeltaMovement();
        Vec3 predictedPos = new Vec3(mc.player.getX() + velocity.x * 3,
                mc.player.getY(), mc.player.getZ() + velocity.z * 3);

        BlockPos base = BlockPos.containing(predictedPos.x, mc.player.getY() - 1, predictedPos.z);
        BlockPos direct = BlockPos.containing(mc.player.getX(), mc.player.getY() - 1, mc.player.getZ());

        if (!mc.level.getBlockState(base).isAir()) {
            return base.above();
        }
        if (!mc.level.getBlockState(direct).isAir()) {
            return direct.above();
        }

        for (int i = 0; i <= 20; i++) {
            BlockPos check = base.below(i);
            if (!mc.level.getBlockState(check).isAir()) {
                return check.above();
            }
        }

        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) continue;
                for (int i = 0; i <= 20; i++) {
                    BlockPos check = base.offset(x, -i, z);
                    if (!mc.level.getBlockState(check).isAir()) {
                        return check.above();
                    }
                }
            }
        }

        BlockPos fallbackBase = BlockPos.containing(mc.player.getX(), mc.player.getY() - 1, mc.player.getZ());
        for (int i = 0; i <= 20; i++) {
            BlockPos check = fallbackBase.below(i);
            if (!mc.level.getBlockState(check).isAir()) {
                return check.above();
            }
        }

        return null;
    }

    private boolean isFalling() {
        boolean falling = mc.player.fallDistance > 3.0 && !mc.player.onGround();
        if (mc.player.getDeltaMovement().y > 0) return false;
        return falling;
    }

    private boolean isFacing(Rot2f target, float yawTolerance, float pitchTolerance) {
        // Epsilon's RotationManager.getRotation() is the rotation actually sent to
        // the server; the adapter's getYaw()/getPitch() expose the *target* and
        // would make this check pass on the very tick the request is submitted.
        Rotation current = RotationHandler.sentRotation;
        if (current == null) {
            current = new Rotation(mc.player.getYRot(), mc.player.getXRot());
        }
        float yawDiff = Math.abs(Mth.wrapDegrees(current.getYaw() - target.getYaw()));
        float pitchDiff = Math.abs(Mth.wrapDegrees(current.getPitch() - target.getPitch()));
        return yawDiff <= yawTolerance && pitchDiff <= pitchTolerance;
    }

    private boolean useItem() {
        InteractionResult result = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        return result.consumesAction();
    }

    /** Mirrors Epsilon's Scaffold.isEmergencyPlacementActive() guard. */
    private boolean isScaffoldEmergencyActive() {
        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        return scaffold != null && scaffold.isEmergencyPlacementActive();
    }

    private void setRotation(Rot2f rotation) {
        RotationManager.INSTANCE.setTargetRotation(rotation.getYaw(), rotation.getPitch());
        RotationHandler.isRotating = true;
        submittedRotation = RotationHandler.targetRotation;
    }

    private void releaseRotation() {
        if (submittedRotation != null && RotationHandler.targetRotation == submittedRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        submittedRotation = null;
    }

    private void resetCycleSafe() {
        if (pendingSwapBack) {
            InvUtils.swapBack();
        }
        resetCycle();
    }

    private void resetPending() {
        shouldInteract = false;
        pendingSlot = -1;
        lockedRotation = null;
        waitingForRotation = false;
        releaseRotation();
    }

    private void resetCycle() {
        mlgCompleted = true;
        quickCollectDelayTicks = 0;
        interactTimer.reset();
        swapTimer.reset();
        grimShouldCollect = false;
        grimCollectRotation = null;
        grimCollectSlot = -1;
        grimWaitingCollectRotation = false;
        lastPlacementPos = null;
        pendingSwapBack = false;
        releaseRotation();
        resetPending();
    }

    private static final class Timer {
        private long start = System.nanoTime();

        void reset() {
            start = System.nanoTime();
        }

        boolean passedMillise(double ms) {
            return (System.nanoTime() - start) / 1_000_000.0 >= ms;
        }
    }
}
