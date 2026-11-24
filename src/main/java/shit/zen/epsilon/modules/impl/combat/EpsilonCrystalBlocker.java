package shit.zen.epsilon.modules.impl.combat;

import java.util.Comparator;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.util.BlockUtils;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Crystal Blocker rewritten against the OpenZen 1.20.1 / Forge 47 APIs.
 *
 * <p>The source module places obsidian between the local player and the nearest
 * end crystal. Silent rotation is expressed through OpenZen's RotationHandler:
 * Epsilon's speed/priority arguments are implemented locally by stepping toward
 * the target with {@link Rotation#moveTowards} and taking over the global
 * rotation at LOWEST event priority, after RotationHandler's arbitration.</p>
 */
public class EpsilonCrystalBlocker extends Module {

    public static EpsilonCrystalBlocker INSTANCE;

    private final NumberSetting range = new NumberSetting("Range", 4.0, 1.0, 6.0, 0.1);
    private final ModeSetting rotate = new ModeSetting("Rotate", "None", "Normal", "Silent")
            .withDefault("Silent");
    private final ModeSetting switchMode = new ModeSetting("Switch", "Visible", "Silent")
            .withDefault("Visible");
    private final NumberSetting delay = new NumberSetting("Delay", 2, 0, 20, 1);
    private final NumberSetting visibleSwapBackDelay = new NumberSetting("Swap Back Delay", 0, 0, 20, 1,
            () -> switchMode.is("Visible"));
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 180, 10, 180, 10,
            () -> rotate.is("Silent"));

    private int timer;
    private boolean waitingSwapBack;
    private int swapBackTicks;
    private int savedOldSlot = -1;
    private Rot2f currentRotation;
    private Rotation appliedRotation;

    public EpsilonCrystalBlocker() {
        super("Crystal Blocker", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        clearRotation();
        resetState();
    }

    @Override
    public void onDisable() {
        clearRotation();
        resetState();
        super.onDisable();
    }

    private void resetState() {
        timer = 0;
        waitingSwapBack = false;
        swapBackTicks = 0;
        savedOldSlot = -1;
    }

    /** Epsilon PlayerTickEvent.Pre -> OpenZen client tick, after rotation arbitration. */
    @EventTarget(value = EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null || !mc.player.onGround()) {
            return;
        }

        if (waitingSwapBack) {
            if (swapBackTicks > 0) {
                swapBackTicks--;
                if (swapBackTicks > 0) {
                    return;
                }
            }
            if (savedOldSlot >= 0) {
                InvUtils.swap(savedOldSlot, false);
            }
            waitingSwapBack = false;
            savedOldSlot = -1;
            return;
        }

        if (timer > 0) {
            timer--;
        }

        // 1. Find the closest crystal within range and roughly at the player's height.
        EndCrystal targetCrystal = mc.level.getEntitiesOfClass(EndCrystal.class,
                        mc.player.getBoundingBox().inflate(range.getValue().doubleValue()),
                        crystal -> Math.abs(crystal.getY() - mc.player.getY()) < 1.0)
                .stream()
                .min(Comparator.comparingDouble(crystal -> mc.player.distanceTo(crystal)))
                .orElse(null);

        if (targetCrystal == null) {
            clearRotation();
            return;
        }

        // 2.1 A crystal already occluded by obsidian does not need another block.
        Vec3 eyes = mc.player.getEyePosition();
        Vec3 towards = targetCrystal.position().add(0.0, 0.5, 0.0);
        HitResult hit = mc.level.clip(new ClipContext(
                eyes, towards, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() == HitResult.Type.BLOCK
                && mc.level.getBlockState(((BlockHitResult) hit).getBlockPos()).is(Blocks.OBSIDIAN)) {
            clearRotation();
            return;
        }

        // 2. Place midway between player and crystal, one block toward the crystal on overlap.
        Vec3 crystalPos = targetCrystal.position();
        Vec3 playerPos = mc.player.position();
        Vec3 midPoint = playerPos.lerp(crystalPos, 0.5);
        BlockPos placePos = BlockPos.containing(midPoint.x, mc.player.getY(), midPoint.z);

        if (placePos.equals(mc.player.blockPosition()) || placePos.equals(targetCrystal.blockPosition())) {
            Vec3 dir = crystalPos.subtract(playerPos).normalize();
            placePos = BlockPos.containing(playerPos.x + dir.x, mc.player.getY(), playerPos.z + dir.z);
        }

        // 3. Check that the block can be placed and has support.
        if (!BlockUtils.canPlaceAt(placePos) || !mc.level.getBlockState(placePos.below()).isSolid()) {
            clearRotation();
            return;
        }

        // 4. Find obsidian in the hotbar.
        FindItemResult obsidian = InvUtils.findInHotbar(Items.OBSIDIAN);
        if (!obsidian.found()) {
            clearRotation();
            return;
        }

        // 5. Rotation and placement.
        Rot2f rot = RotationUtils.calculate(mc.player.getEyePosition(), Vec3.atCenterOf(placePos));
        boolean readyToPlace = true;

        if (rotate.is("Normal")) {
            mc.player.setYRot(rot.getYaw());
            mc.player.setXRot(Mth.clamp(rot.getPitch(), -90.0f, 90.0f));
            clearRotation();
        } else if (rotate.is("Silent")) {
            applySilentRotation(rot);
            double yawDiff = Math.abs(Mth.wrapDegrees(currentRotation.getYaw() - rot.getYaw()));
            double pitchDiff = Math.abs(currentRotation.getPitch() - rot.getPitch());
            if (yawDiff > 15.0 || pitchDiff > 15.0) {
                readyToPlace = false;
            }
        }

        if (readyToPlace && timer <= 0) {
            placeBlock(placePos, obsidian);
            timer = delay.getValue().intValue();
        }
    }

    private void applySilentRotation(Rot2f target) {
        float targetYaw = Mth.wrapDegrees(target.getYaw());
        float targetPitch = Mth.clamp(target.getPitch(), -90.0f, 90.0f);

        float fromYaw;
        float fromPitch;
        if (currentRotation != null) {
            fromYaw = currentRotation.getYaw();
            fromPitch = currentRotation.getPitch();
        } else if (RotationHandler.sentRotation != null) {
            fromYaw = RotationHandler.sentRotation.getYaw();
            fromPitch = RotationHandler.sentRotation.getPitch();
        } else {
            fromYaw = mc.player.getYRot();
            fromPitch = mc.player.getXRot();
        }

        float speed = rotationSpeed.getValue().floatValue();
        float yaw = Rotation.moveTowards(fromYaw, targetYaw, speed);
        float pitch = Rotation.moveTowards(fromPitch, targetPitch, speed);
        currentRotation = new Rot2f(yaw, pitch);

        Rotation desired = new Rotation(yaw, pitch);
        RotationHandler.setTargetRotation(desired);
        RotationHandler.isRotating = true;
        appliedRotation = desired;
    }

    private void clearRotation() {
        if (appliedRotation != null && RotationHandler.targetRotation == appliedRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        appliedRotation = null;
        currentRotation = null;
    }

    private void placeBlock(BlockPos pos, FindItemResult item) {
        int oldSlot = mc.player.getInventory().selected;

        Direction side = RotationUtils.getDirection(pos);
        BlockHitResult bhr = new BlockHitResult(Vec3.atCenterOf(pos), side, pos, false);

        if (switchMode.is("Visible")) {
            int target = item.slot();
            boolean needSwitch = oldSlot != target;
            if (needSwitch) {
                InvUtils.swap(target, true);
            }

            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, bhr);
            mc.player.swing(InteractionHand.MAIN_HAND);

            if (needSwitch) {
                int backDelay = visibleSwapBackDelay.getValue().intValue();
                if (backDelay > 0) {
                    waitingSwapBack = true;
                    swapBackTicks = backDelay;
                    savedOldSlot = oldSlot;
                } else {
                    InvUtils.swapBack();
                }
            }
        } else {
            InvUtils.invSwap(item.slot());
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, bhr);
            mc.player.swing(InteractionHand.MAIN_HAND);
            InvUtils.invSwapBack();
        }
    }
}
