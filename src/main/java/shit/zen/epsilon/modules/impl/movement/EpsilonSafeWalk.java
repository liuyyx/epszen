package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.PumpkinBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

public class EpsilonSafeWalk extends Module {
    public static EpsilonSafeWalk INSTANCE;

    public final NumberSetting motion = new NumberSetting("Motion", 1.0, 0.5, 1.0, 0.05);
    public final NumberSetting speedMotion = new NumberSetting("Speed Motion", 1.0, 0.5, 1.5, 0.05);
    public final BooleanSetting air = new BooleanSetting("Air", false);
    public final BooleanSetting directionCheck = new BooleanSetting("Direction Check", true);
    public final BooleanSetting pitchCheck = new BooleanSetting("Pitch Check", true);
    public final BooleanSetting requirePress = new BooleanSetting("Require Press", false);
    public final BooleanSetting blocksOnly = new BooleanSetting("Blocks Only", true);

    public EpsilonSafeWalk() {
        super("Safe Walk", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (!mc.player.onGround() || !isMovementInputPressed()) return;

        double motionX = mc.player.getDeltaMovement().x;
        double motionZ = mc.player.getDeltaMovement().z;
        if (!canSafeWalk(motionX, motionZ)) return;

        double multiplier = mc.player.hasEffect(MobEffects.MOVEMENT_SPEED)
                ? this.speedMotion.getValue().doubleValue()
                : this.motion.getValue().doubleValue();
        if (multiplier == 1.0) return;

        mc.player.setDeltaMovement(
                motionX * multiplier,
                mc.player.getDeltaMovement().y,
                motionZ * multiplier
        );
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || mc.player == null || mc.level == null) return;

        double movementX = mc.player.getDeltaMovement().x;
        double movementZ = mc.player.getDeltaMovement().z;
        if (!canSafeWalk(movementX, movementZ)) return;

        double stepX = Math.signum(movementX) * 0.05;
        double stepZ = Math.signum(movementZ) * 0.05;
        float maxDownStep = mc.player.maxUpStep();

        while (movementX != 0.0 && canFallAtLeast(movementX, 0.0, maxDownStep)) {
            if (Math.abs(movementX) <= 0.05) {
                movementX = 0.0;
                break;
            }
            movementX -= stepX;
        }

        while (movementZ != 0.0 && canFallAtLeast(0.0, movementZ, maxDownStep)) {
            if (Math.abs(movementZ) <= 0.05) {
                movementZ = 0.0;
                break;
            }
            movementZ -= stepZ;
        }

        while (movementX != 0.0 && movementZ != 0.0 && canFallAtLeast(movementX, movementZ, maxDownStep)) {
            if (Math.abs(movementX) <= 0.05) {
                movementX = 0.0;
            } else {
                movementX -= stepX;
            }

            if (Math.abs(movementZ) <= 0.05) {
                movementZ = 0.0;
            } else {
                movementZ -= stepZ;
            }
        }

        mc.player.setDeltaMovement(movementX, mc.player.getDeltaMovement().y, movementZ);
    }

    private boolean canSafeWalk(double movementX, double movementZ) {
        if (EpsilonScaffold.INSTANCE != null && EpsilonScaffold.INSTANCE.isEnabled()) return false;
        if (this.directionCheck.getValue() && mc.options.keyUp.isDown()) return false;
        if (this.pitchCheck.getValue() && mc.player.getXRot() < 69.0F) return false;
        if (this.blocksOnly.getValue() && !isHoldingBlock()) return false;
        if (this.requirePress.getValue() && !mc.options.keyUse.isDown()) return false;

        return mc.player.onGround() && canMove(movementX, movementZ, -1.0)
                || this.air.getValue() && canMove(movementX, movementZ, -2.0);
    }

    private boolean canMove(double movementX, double movementZ, double movementY) {
        return mc.level.noCollision(
                mc.player,
                mc.player.getBoundingBox().move(movementX, movementY, movementZ)
        );
    }

    private boolean canFallAtLeast(double movementX, double movementZ, double minHeight) {
        AABB boundingBox = mc.player.getBoundingBox();
        return mc.level.noCollision(
                mc.player,
                new AABB(
                        boundingBox.minX + 1.0E-7 + movementX,
                        boundingBox.minY - minHeight - 1.0E-7,
                        boundingBox.minZ + 1.0E-7 + movementZ,
                        boundingBox.maxX - 1.0E-7 + movementX,
                        boundingBox.minY,
                        boundingBox.maxZ - 1.0E-7 + movementZ
                )
        );
    }

    private boolean isMovementInputPressed() {
        if (mc.options.keyUp.isDown() != mc.options.keyDown.isDown()) return true;
        return mc.options.keyLeft.isDown() != mc.options.keyRight.isDown();
    }

    private boolean isHoldingBlock() {
        ItemStack stack = mc.player.getMainHandItem();
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) return false;

        Block block = blockItem.getBlock();
        BlockState state = block.defaultBlockState();
        if (block instanceof EntityBlock || state.getMenuProvider(mc.level, BlockPos.ZERO) != null) return false;
        if (!state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) return false;

        return !(block instanceof FallingBlock)
                && !(block instanceof PumpkinBlock)
                && !(block instanceof CarvedPumpkinBlock)
                && !(block instanceof SlimeBlock)
                && !(block instanceof TntBlock);
    }
}
