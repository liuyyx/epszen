package shit.zen.epsilon.modules.impl.movement;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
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
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.EventPriority;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

public class EpsilonEagle extends Module {

    public static EpsilonEagle INSTANCE;

    private final NumberSetting minDelay = new NumberSetting("Min Delay", 2, 0, 10, 1);
    private final NumberSetting maxDelay = new NumberSetting("Max Delay", 3, 0, 10, 1);
    private final BooleanSetting directionCheck = new BooleanSetting("Direction Check", true);
    private final BooleanSetting jumpCheck = new BooleanSetting("Jump Check", true);
    private final BooleanSetting pitchCheck = new BooleanSetting("Pitch Check", true);
    private final BooleanSetting blocksOnly = new BooleanSetting("Blocks Only", true);
    private final BooleanSetting sneakingOnly = new BooleanSetting("Sneaking Only", false);

    private int sneakDelay;

    public EpsilonEagle() {
        super("Eagle", Category.MOVEMENT);
        INSTANCE = this;
    }

    public String getInfo() {
        return minDelay.getValue().equals(maxDelay.getValue())
                ? minDelay.getValue().toString()
                : minDelay.getValue() + "-" + maxDelay.getValue();
    }

    @Override
    public void onDisable() {
        sneakDelay = 0;
        if (mc != null && mc.player != null && mc.level != null) {
            mc.options.keyShift.setDown(isPhysicalShiftDown());
        }
        super.onDisable();
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;

        if (sneakDelay > 0) {
            sneakDelay--;
        }

        if (sneakDelay == 0 && isOverEdge()) {
            sneakDelay = randomDelay();
        }
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onWorldChange(WorldChangeEvent event) {
        sneakDelay = 0;
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || mc.player == null || mc.level == null || mc.screen != null) return;

        boolean physicallySneaking = isPhysicalShiftDown();
        boolean should = shouldSneak(physicallySneaking);

        // The vanilla input value before Eagle's override: the physical shift key state.
        // Reading keyShift.isDown() here would feed our own previous override back in.
        boolean sneakInput = physicallySneaking;

        if (sneakingOnly.getValue().booleanValue() && physicallySneaking && should) {
            sneakInput = false;
        }

        if (!sneakInput && should && (sneakDelay > 0 || isOverEdge())) {
            sneakInput = true;
        }

        mc.options.keyShift.setDown(sneakInput);
    }

    private int randomDelay() {
        int min = minDelay.getValue().intValue();
        int max = maxDelay.getValue().intValue();
        return min >= max ? min : (int) ThreadLocalRandom.current().nextLong(min, (long) max + 1L);
    }

    private boolean shouldSneak(boolean physicallySneaking) {
        if (directionCheck.getValue().booleanValue() && mc.options.keyUp.isDown()) return false;
        if (jumpCheck.getValue().booleanValue() && mc.options.keyJump.isDown()) return false;
        if (pitchCheck.getValue().booleanValue() && mc.player.getXRot() < 69.0f) return false;
        if (sneakingOnly.getValue().booleanValue() && !physicallySneaking) return false;
        return (!blocksOnly.getValue().booleanValue() || isHoldingBlock()) && mc.player.onGround();
    }

    private boolean isPhysicalShiftDown() {
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), mc.options.keyShift.getKey().getValue());
    }

    public boolean isOverEdge() {
        Vec3 predictedMovement = predictMovement();
        Vec3 movement = mc.player.getDeltaMovement().add(predictedMovement.x, 0.0, predictedMovement.z);
        return mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(movement.x, -1.0, movement.z));
    }

    private Vec3 predictMovement() {
        float strafeInput = getInput(mc.options.keyLeft.isDown(), mc.options.keyRight.isDown()) * 0.98F;
        float forwardInput = getInput(mc.options.keyUp.isDown(), mc.options.keyDown.isDown()) * 0.98F;
        float inputMagnitude = strafeInput * strafeInput + forwardInput * forwardInput;
        if (inputMagnitude < 1.0E-4F) return Vec3.ZERO;

        inputMagnitude = Math.max(Mth.sqrt(inputMagnitude), 1.0F);
        float inputScale = getAllowedHorizontalDistance() / inputMagnitude;
        strafeInput *= inputScale;
        forwardInput *= inputScale;

        float sinYaw = Mth.sin(mc.player.getYRot() * (float) (Math.PI / 180.0));
        float cosYaw = Mth.cos(mc.player.getYRot() * (float) (Math.PI / 180.0));
        return new Vec3(strafeInput * cosYaw - forwardInput * sinYaw, 0.0, forwardInput * cosYaw + strafeInput * sinYaw);
    }

    private float getAllowedHorizontalDistance() {
        // Entity#getBlockPosBelowThatAffectsMyMovement() is protected in 1.20.1;
        // inline its implementation rather than widening access with a patch.
        BlockPos posBelow = BlockPos.containing(
                mc.player.getX(),
                Mth.floor(mc.player.getBoundingBox().minY - 0.5000001),
                mc.player.getZ()
        );
        float blockFriction = mc.level.getBlockState(posBelow).getBlock().getFriction();
        return mc.player.getSpeed() * (0.21600002F / (blockFriction * blockFriction * blockFriction));
    }

    private float getInput(boolean positive, boolean negative) {
        if (positive == negative) return 0.0F;
        return positive ? 1.0F : -1.0F;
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
