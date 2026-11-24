package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.util.BlockUtils;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.RaycastUtility;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.game.MovementUtil;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Feet Trap rewritten against the Minecraft 1.20.1 / OpenZen APIs.
 *
 * <p>Epsilon's {@code PlayerTickEvent.Pre} rotation request is expressed here as a
 * per-tick smoothing step driven from {@link GameTickEvent}; the block-placing
 * logic keeps running on the client {@link TickEvent}. Rotation state is held by
 * {@link RotationHandler} through the Epsilon rotation adapter, and the visibility
 * check before each placement uses the same managed angle that the rotation step
 * produced.</p>
 */
public class EpsilonFeetTrap extends Module {

    public static EpsilonFeetTrap INSTANCE;

    private final BooleanSetting toggleOnMove = new BooleanSetting("Toggle On Move", true);
    private final BooleanSetting toggleOnJump = new BooleanSetting("Toggle On Jump", true);
    private final BooleanSetting inAir = new BooleanSetting("In Air", true);
    private final BooleanSetting pauseOnEat = new BooleanSetting("Pause On Eat", true);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", 50, 0, 500, 50);
    private final BooleanSetting extend = new BooleanSetting("Extend", true);
    private final NumberSetting blocksPerTick = new NumberSetting("Blocks Per Tick", 1, 1, 8, 1);
    private final BooleanSetting rotate = new BooleanSetting("Rotate", true);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 180, 18, 180, 18, rotate::getValue);
    private final BooleanSetting enderChest = new BooleanSetting("Ender Chest", true);
    private final BooleanSetting inventorySwap = new BooleanSetting("Inventory Swap", true);

    private double startX = 0.0D;
    private double startY = 0.0D;
    private double startZ = 0.0D;
    private int progress = 0;

    /** Rotation requested by the placement pass, consumed by the rotation step. */
    private Rot2f rotation = null;
    /** Managed angle actually sent this tick; also used for the pre-placement raycast. */
    private final Rot2f currentRotation = new Rot2f(0.0F, 0.0F);
    /** True while targetRotation still holds the angle this module last wrote. */
    private boolean rotationOwned;
    private float appliedYaw = Float.NaN;
    private float appliedPitch = Float.NaN;

    private final Timer timer = new Timer();

    private static final Direction[] DIRECTIONS = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    public EpsilonFeetTrap() {
        super("Feet Trap", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (mc.player == null || mc.level == null) {
            toggle();
            return;
        }
        startX = mc.player.getX();
        startY = mc.player.getY();
        startZ = mc.player.getZ();
        currentRotation.set(mc.player.getYRot(), mc.player.getXRot());
    }

    @Override
    public void onDisable() {
        super.onDisable();
        rotation = null;
        clearRotationIfOwned();
    }

    /** Epsilon PlayerTickEvent.Pre: advance the managed angle toward the pending target. */
    @EventTarget
    public void onRotationTick(GameTickEvent event) {
        if (rotation == null || !rotate.getValue() || mc.player == null) {
            return;
        }
        // Never take the rotation away from an OpenZen module that claimed it this tick.
        if (RotationHandler.isRotating) {
            return;
        }
        smoothRotation(rotation, rotationSpeed.getValue().doubleValue());
        RotationManager.INSTANCE.setTargetRotation(new Rotation(currentRotation.getYaw(), currentRotation.getPitch()));
        RotationHandler.isRotating = true;
        if (RotationHandler.targetRotation != null) {
            appliedYaw = RotationHandler.targetRotation.getYaw();
            appliedPitch = RotationHandler.targetRotation.getPitch();
            rotationOwned = true;
        }
    }

    /** Never clear a rotation another module claimed after ours. */
    private void clearRotationIfOwned() {
        if (!rotationOwned || RotationHandler.targetRotation == null) return;
        Rotation target = RotationHandler.targetRotation;
        if (Math.abs(target.getYaw() - appliedYaw) < 1.0E-3F
                && Math.abs(target.getPitch() - appliedPitch) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        rotationOwned = false;
    }
    private void smoothRotation(Rot2f target, double speed) {
        double maxStep = Mth.clamp(speed, 0.0D, 180.0D);
        if (maxStep >= 180.0D) {
            currentRotation.set(target);
            return;
        }
        if (maxStep <= 0.0D) {
            return;
        }
        float yawDiff = Mth.wrapDegrees(target.getYaw() - currentRotation.getYaw());
        float pitchDiff = target.getPitch() - currentRotation.getPitch();
        double distance = Math.hypot(yawDiff, pitchDiff);
        if (distance <= maxStep) {
            currentRotation.set(target);
            return;
        }
        currentRotation.set(
                Mth.wrapDegrees(currentRotation.getYaw() + (float) (yawDiff / distance * maxStep)),
                Mth.clamp(currentRotation.getPitch() + (float) (pitchDiff / distance * maxStep), -90.0F, 90.0F));
    }

    /** Epsilon ClientTickEvent.Pre: find blocks and place the surround. */
    @EventTarget(value = 4)
    public void onClientTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (timer.hasPassedOrEqual(placeDelay.getValue().longValue())) {
            progress = 0;

            if (!MovementUtil.isMoving() && !mc.options.keyJump.isDown()) {
                startX = mc.player.getX();
                startY = mc.player.getY();
                startZ = mc.player.getZ();
            }

            FindItemResult result = findBlocks();
            if (!result.found()) {
                ChatUtil.print(false, "[FeetTrap] No block found");
                toggle();
                return;
            }

            if (toggleOnMove.getValue() && mc.player.distanceToSqr(startX, startY, startZ) > 1.0D
                    || toggleOnJump.getValue() && mc.player.input.jumping) {
                toggle();
                return;
            }

            if (pauseOnEat.getValue() && isEating()) {
                return;
            }

            if (!inAir.getValue() && !mc.player.onGround()) {
                return;
            }

            doSurround(BlockPos.containing(mc.player.getX(), mc.player.getY(), mc.player.getZ()), result.slot());
            doSurround(BlockPos.containing(mc.player.getX(), mc.player.getY() + 0.8D, mc.player.getZ()), result.slot());
        }
    }

    private void doSurround(BlockPos pos, int slot) {
        for (Direction i : DIRECTIONS) {
            BlockPos offsetPos = pos.relative(i);
            tryPlaceBlockOrHelper(offsetPos, slot);
            if ((selfIntersectPos(offsetPos) || otherIntersectPos(offsetPos)) && extend.getValue()) {
                for (Direction i2 : DIRECTIONS) {
                    BlockPos offsetPos2 = offsetPos.relative(i2);
                    if (selfIntersectPos(offsetPos2) || otherIntersectPos(offsetPos2)) {
                        for (Direction i3 : DIRECTIONS) {
                            tryPlaceBlock(offsetPos2, slot);
                            BlockPos offsetPos3 = offsetPos2.relative(i3);
                            tryPlaceBlockOrHelper(offsetPos3, slot);
                        }
                    }
                    tryPlaceBlockOrHelper(offsetPos2, slot);
                }
            }
        }
    }

    private void tryPlaceBlockOrHelper(BlockPos pos, int slot) {
        if (pos == null || mc.level == null) {
            return;
        }
        if (getPlaceSide(pos) != null || !mc.level.getBlockState(pos).canBeReplaced()) {
            tryPlaceBlock(pos, slot);
        } else {
            tryPlaceBlock(getHelperPos(pos), slot);
        }
    }

    private Direction getPlaceSide(BlockPos pos) {
        double minDistance = Double.MAX_VALUE;
        Direction side = null;
        for (Direction i : Direction.values()) {
            BlockPos neighbourPos = pos.relative(i);
            BlockState neighbourState = mc.level.getBlockState(neighbourPos);
            if (neighbourState.canBeReplaced() || !isClickable(neighbourState, neighbourPos)) {
                continue;
            }
            if (!RotationUtils.canSee(neighbourPos, i.getOpposite())) {
                continue;
            }
            double vecDis = mc.player.getEyePosition().distanceToSqr(hitVec(pos, i));
            if (vecDis > minDistance) {
                continue;
            }
            side = i;
            minDistance = vecDis;
        }
        return side;
    }

    private boolean isClickable(BlockState state, BlockPos pos) {
        return mc.player.isSecondaryUseActive() || !(
                state.getMenuProvider(mc.level, pos) != null
                        || state.getBlock() instanceof EntityBlock
                        || state.is(BlockTags.BUTTONS)
                        || state.is(BlockTags.PRESSURE_PLATES)
                        || state.is(BlockTags.BEDS)
                        || state.is(BlockTags.FENCE_GATES)
                        || state.is(BlockTags.DOORS)
                        || state.is(BlockTags.TRAPDOORS)
                        || state.getBlock() instanceof NoteBlock
        );
    }

    private void tryPlaceBlock(BlockPos pos, int slot) {
        if (pos == null || mc.level == null || mc.gameMode == null) {
            return;
        }
        if (progress >= blocksPerTick.getValue().intValue()) {
            return;
        }
        Direction side = getPlaceSide(pos);
        if (side == null) {
            return;
        }
        if (!BlockUtils.canPlaceAt(pos)) {
            return;
        }

        if (rotate.getValue()) {
            this.rotation = RotationUtils.calculate(hitVec(pos, side));
            Rotation managed = new Rotation(currentRotation.getYaw(), currentRotation.getPitch());
            if (RaycastUtility.overBlock(managed, pos.relative(side), null, false)) {
                // This tick's managed angle already points at the support block.
                this.rotation = null;
                clearRotationIfOwned();
            } else {
                // Keep waiting for the rotation step to arrive before placing.
                return;
            }
        }

        if (inventorySwap.getValue()) {
            InvUtils.invSwap(slot);
        } else {
            InvUtils.swap(slot, true);
        }

        placeBlock(pos.relative(side), side.getOpposite(), InteractionHand.MAIN_HAND);
        timer.reset();

        if (inventorySwap.getValue()) {
            InvUtils.invSwapBack();
        } else {
            InvUtils.swapBack();
        }

        progress++;
    }

    private void placeBlock(BlockPos pos, Direction side, InteractionHand hand) {
        BlockHitResult result = new BlockHitResult(hitVec(pos, side), side, pos, false);
        mc.gameMode.useItemOn(mc.player, hand, result);
    }

    private Vec3 hitVec(BlockPos pos, Direction side) {
        return Vec3.atCenterOf(pos).relative(side, 0.5D);
    }

    private BlockPos getHelperPos(BlockPos pos) {
        for (Direction i : Direction.values()) {
            if (!RotationUtils.canSee(pos.relative(i), i.getOpposite())) {
                continue;
            }
            if (BlockUtils.canPlaceAt(pos.relative(i))) {
                return pos.relative(i);
            }
        }
        return null;
    }

    private boolean selfIntersectPos(BlockPos pos) {
        return mc.player.getBoundingBox().intersects(new AABB(pos));
    }

    private boolean otherIntersectPos(BlockPos pos) {
        for (AbstractClientPlayer player : mc.level.players()) {
            if (player.getBoundingBox().intersects(new AABB(pos))) {
                return true;
            }
        }
        return false;
    }

    private boolean isEating() {
        return mc.player.isUsingItem()
                && (mc.player.getMainHandItem().isEdible() || mc.player.getOffhandItem().isEdible());
    }

    private FindItemResult findBlocks() {
        if (inventorySwap.getValue()) {
            FindItemResult result = InvUtils.find(Items.OBSIDIAN);
            if (result.found() || !enderChest.getValue()) {
                return result;
            }
            return InvUtils.find(Items.ENDER_CHEST);
        }
        FindItemResult result = InvUtils.findInHotbar(Items.OBSIDIAN);
        if (result.found() || !enderChest.getValue()) {
            return result;
        }
        return InvUtils.findInHotbar(Items.ENDER_CHEST);
    }
}
