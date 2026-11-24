package shit.zen.epsilon.modules.impl.movement;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.MoveUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon Phase ported to 1.20.1.
 *
 * <p>Epsilon's BlockCollisionEvent (per-block collision shape override) does not exist here and
 * cannot be added without touching OpenZen core classes. The equivalent local clipping is done with
 * {@code Entity.noPhysics}, with the floor block re-created manually so that the source module's
 * "keep the block under the player solid unless sneaking" rule is preserved.
 */
public class EpsilonPhase extends Module {

    public static EpsilonPhase INSTANCE;

    private enum Mode {
        Vanilla,
        Pearl,
        Sunrise,
        ForceMine,
        CCClip
    }

    private enum SwapMode {
        Silent,
        InvSwitch
    }

    private final ModeSetting mode = new ModeSetting("Mode",
            Mode.Vanilla.name(), Mode.Pearl.name(), Mode.Sunrise.name(),
            Mode.ForceMine.name(), Mode.CCClip.name()).withDefault(Mode.Vanilla.name());
    private final ModeSetting swapMode = new ModeSetting("Swap Mode",
            SwapMode.Silent.name(), SwapMode.InvSwitch.name()).withDefault(SwapMode.InvSwitch.name());
    private final BooleanSetting pauseOnPhase = new BooleanSetting("Pause On Phase", false,
            () -> mode.is(Mode.Pearl.name()));
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true,
            () -> mode.is(Mode.Pearl.name()));
    private final BooleanSetting silent = new BooleanSetting("Silent", false,
            () -> mode.is(Mode.Sunrise.name()));
    private final BooleanSetting waitBreak = new BooleanSetting("Wait Break", true,
            () -> mode.is(Mode.Sunrise.name()));
    private final BooleanSetting onlyOnGround = new BooleanSetting("Only On Ground", false,
            () -> mode.is(Mode.Pearl.name()));
    private final BooleanSetting autoDisable = new BooleanSetting("Auto Disable", false,
            () -> mode.is(Mode.Pearl.name()));
    private final NumberSetting afterBreak = new NumberSetting("Break Timeout", 4, 1, 20, 1,
            () -> mode.is(Mode.Sunrise.name()) && waitBreak.getValue());
    private final NumberSetting afterPearl = new NumberSetting("Pearl Timeout", 0, 0, 60, 1,
            () -> mode.is(Mode.Pearl.name()));
    private final NumberSetting pitch = new NumberSetting("Pitch", 80.0, 0.0, 90.0, 1.0,
            () -> mode.is(Mode.Pearl.name()));
    private final BooleanSetting strict = new BooleanSetting("Strict", false,
            () -> mode.is(Mode.ForceMine.name()));

    public int clipTimer;
    public int afterPearlTime;

    /** Blocks whose break was started by this module, waiting for the server's block update. */
    private final Set<BlockPos> pendingBreaks = new HashSet<>();
    /** ForceMine blocks and the last tick they were seen intersecting the player. */
    private final Map<BlockPos, Integer> forceMineBlocks = new HashMap<>();
    private int forceMineTick;
    /** True when this module sent START_SPRINTING and owes the server a STOP_SPRINTING. */
    private boolean sprintStarted;
    private boolean offhandSwap;

    public EpsilonPhase() {
        super("Phase", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        afterPearlTime = 0;
        clipTimer = 0;
        forceMineTick = 0;
        pendingBreaks.clear();
        forceMineBlocks.clear();
        sprintStarted = false;

        if (mc.player == null || mc.level == null || !mc.player.onGround()
                || !mode.is(Mode.CCClip.name())) {
            return;
        }

        double[] diagonalOffset = MoveUtils.forwardWithoutStrafe(0.44);
        // Java % keeps the dividend's sign: normalize so both diagonals are detected for negative yaw.
        double diagonalRemainder = ((mc.player.getYRot() % 90.0) + 90.0) % 90.0;
        boolean diagonal = diagonalRemainder > 35.0 && diagonalRemainder < 55.0;

        mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player,
                ServerboundPlayerCommandPacket.Action.START_SPRINTING));
        sprintStarted = true;

        if (diagonal) {
            double[] directionVec = MoveUtils.forwardWithoutStrafe(0.51);

            int height = clipHeight(diagonalOffset);
            teleport(directionVec, height);

            height = mc.level.getBlockState(BlockPos.containing(mc.player.position()
                    .add(diagonalOffset[0], -2, diagonalOffset[1]))).isAir() ? 2 : 1;
            teleport(directionVec, -height);
            toggle();
        } else {
            double[] directionVec = MoveUtils.forwardWithoutStrafe(0.57);

            int height = clipHeight(diagonalOffset);
            teleport(directionVec, height);

            teleport(directionVec, 0.0);

            height = mc.level.getBlockState(BlockPos.containing(mc.player.position()
                    .add(diagonalOffset[0], -2, diagonalOffset[1]))).isAir() ? 2 : 1;
            teleport(directionVec, -height);
            toggle();
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        pendingBreaks.clear();
        forceMineBlocks.clear();
        offhandSwap = false;
        if (sprintStarted) {
            if (mc.player != null && mc.getConnection() != null) {
                mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player,
                        ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
            }
            sprintStarted = false;
        }
        if (mc.player != null) {
            mc.player.noPhysics = false;
        }
    }

    /** No DestroyedBlockEvent exists in 1.20.1; block updates are the closest equivalent. */
    @EventTarget
    public void onReceivePacket(ReceivePacketEvent event) {
        if (mc.player == null || mc.level == null
                || !(event.getPacket() instanceof ClientboundBlockUpdatePacket update)) {
            return;
        }
        if (update.getBlockState().isAir() && pendingBreaks.remove(update.getPos())) {
            clipTimer = afterBreak.getValue().intValue();
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        if (clipTimer > 0) {
            clipTimer--;
        }
        if (afterPearlTime > 0) {
            afterPearlTime--;
        }
        forceMineTick++;

        // Reclaim ForceMine entries once their block has left the player's bounding box,
        // otherwise pendingBreaks grows without bound while the module stays enabled.
        forceMineBlocks.entrySet().removeIf(entry -> {
            if (entry.getValue() >= forceMineTick - 1) {
                return false;
            }
            pendingBreaks.remove(entry.getKey());
            return true;
        });

        trackDestroyedBlocks();

        if (mode.is(Mode.Sunrise.name()) && isBlocked()
                && !mc.player.isInWater() && !mc.player.isInLava() && clipTimer <= 0) {
            double[] dir = MoveUtils.forward(0.5);
            BlockPos blockToBreak = null;

            if (mc.options.keyJump.isDown()) {
                blockToBreak = BlockPos.containing(mc.player.getX() + dir[0],
                        mc.player.getY() + 2, mc.player.getZ() + dir[1]);
            } else if (mc.options.keyShift.isDown()) {
                blockToBreak = BlockPos.containing(mc.player.getX() + dir[0],
                        mc.player.getY() - 1, mc.player.getZ() + dir[1]);
            } else if (isMoving()) {
                blockToBreak = BlockPos.containing(mc.player.getX() + dir[0],
                        mc.player.getY(), mc.player.getZ() + dir[1]);
            }

            if (blockToBreak == null) {
                return;
            }
            int bestTool = getBestTool(blockToBreak);
            if (bestTool == -1) {
                return;
            }

            InvUtils.swap(bestTool, true);
            mc.gameMode.continueDestroyBlock(blockToBreak, mc.player.getDirection());
            mc.player.swing(InteractionHand.MAIN_HAND);
            pendingBreaks.add(blockToBreak);
            if (silent.getValue()) {
                InvUtils.swapBack();
            }
        }

        if (mode.is(Mode.ForceMine.name()) && isBlocked()
                && !mc.player.isInWater() && !mc.player.isInLava()) {
            for (int x = -2; x < 2; x++) {
                for (int y = -1; y < 3; y++) {
                    for (int z = -2; z < 2; z++) {
                        if (((x == 0 && y == 0 && z == 0) || (x == 0 && y == 1 && z == 0))
                                && !mc.options.keyShift.isDown()) {
                            continue;
                        }
                        BlockPos bp = BlockPos.containing(mc.player.position()).offset(x, y, z);
                        if (mc.player.getBoundingBox().intersects(new AABB(bp))
                                && !mc.level.getBlockState(bp).isAir()) {
                            forceMineBlocks.put(bp, forceMineTick);
                            // Only the first sighting sends a packet; pendingBreaks.add also
                            // dedups against entries already tracked in Sunrise mode.
                            if (pendingBreaks.add(bp)) {
                                mc.getConnection().send(new ServerboundPlayerActionPacket(
                                        ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                                        bp, Direction.UP));
                            }
                        }
                    }
                }
            }
        }

        if (mode.is(Mode.Pearl.name()) && (mc.player.onGround() || !onlyOnGround.getValue())) {
            if (isBlocked() && clipTimer <= 0 && mc.player.tickCount > 60) {
                if (pauseOnPhase.getValue() && isPlayerInBlock()) {
                    return;
                }

                double[] dir = MoveUtils.forward(0.5);
                BlockPos block = BlockPos.containing(mc.player.getX() + dir[0],
                        mc.player.getY(), mc.player.getZ() + dir[1]);

                if (mc.options.keyShift.isDown()) {
                    return;
                }

                Rot2f angle = RotationUtils.calculate(Vec3.atCenterOf(block));
                FindItemResult result = swapMode.is(SwapMode.Silent.name())
                        ? InvUtils.findInHotbar(Items.ENDER_PEARL)
                        : InvUtils.find(Items.ENDER_PEARL);
                if (result.found()) {
                    float prevYaw = mc.player.getYRot();
                    float prevPitch = mc.player.getXRot();

                    mc.player.setYRot(angle.getYaw());
                    mc.player.setXRot(pitch.getValue().floatValue());

                    doUsePearl(result.slot());

                    mc.player.setYRot(prevYaw);
                    mc.player.setXRot(prevPitch);
                }
            }
        }
    }

    /**
     * Per-block collision overrides are unavailable here. Enabling noPhysics is the 1.20.1 equivalent;
     * this restores the floor block that Epsilon kept solid via its BlockCollisionEvent branch.
     */
    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.level == null || !event.isPre()) {
            return;
        }

        if (!canNoClip()) {
            mc.player.noPhysics = false;
            return;
        }

        mc.player.noPhysics = true;

        if (!mc.options.keyShift.isDown()) {
            BlockPos floor = BlockPos.containing(mc.player.position()).below();
            BlockState floorState = mc.level.getBlockState(floor);
            double floorY = floor.getY() + 1.0;
            if (!floorState.isAir() && mc.player.getY() < floorY && mc.player.getY() > floorY - 1.2) {
                mc.player.setPos(mc.player.getX(), floorY, mc.player.getZ());
                mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, 0.0,
                        mc.player.getDeltaMovement().z);
                mc.player.setOnGround(true);
                event.setY(floorY);
                event.setOnGround(true);
            }
        }
    }

    private void doUsePearl(int slot) {
        boolean silentSwap = swapMode.is(SwapMode.Silent.name());
        if (silentSwap) {
            swapToSlot(slot);
        } else {
            InvUtils.invSwap(slot);
        }

        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);

        if (swingHand.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else {
            mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        }

        if (silentSwap) {
            swapBackSlot();
        } else {
            InvUtils.invSwapBack();
        }

        if (autoDisable.getValue()) {
            toggle();
        }

        clipTimer = 20;
        afterPearlTime = afterPearl.getValue().intValue();
    }

    /** InvUtils.swap only covers the hotbar; the offhand uses the vanilla swap action. */
    private void swapToSlot(int slot) {
        offhandSwap = slot == 40;
        if (offhandSwap) {
            mc.getConnection().send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                    mc.player.blockPosition(), Direction.UP));
        } else {
            InvUtils.swap(slot, true);
        }
    }

    private void swapBackSlot() {
        if (offhandSwap) {
            mc.getConnection().send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                    mc.player.blockPosition(), Direction.UP));
            offhandSwap = false;
        } else {
            InvUtils.swapBack();
        }
    }

    private boolean canNoClip() {
        if (afterPearlTime > 0) {
            return true;
        }
        if (mode.is(Mode.Vanilla.name())) {
            return true;
        }
        if (mode.is(Mode.Sunrise.name())) {
            return !waitBreak.getValue() || clipTimer != 0;
        }
        if (mode.is(Mode.ForceMine.name())) {
            // Strict mode kept diagonal blocks solid; with a global collision toggle the safest
            // equivalent is to keep all collisions while such a block is present.
            return !strict.getValue() || !hasDiagonalBlock();
        }
        // Pearl and CCClip only clip via the pearl/teleport routines, not continuously.
        return false;
    }

    private boolean hasDiagonalBlock() {
        BlockPos playerPos = BlockPos.containing(mc.player.position());
        AABB box = mc.player.getBoundingBox();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (x == 0 || z == 0) {
                    continue;
                }
                BlockPos bp = playerPos.offset(x, 0, z);
                if (!mc.level.getBlockState(bp).isAir() && box.intersects(new AABB(bp))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 1.20.1 has no Player.isMoving(); derive it from the client input vector. */
    private boolean isMoving() {
        Vec2 moveVector = mc.player.input.getMoveVector();
        return moveVector.lengthSquared() > 0.0F;
    }

    /** Epsilon relied on horizontalCollision plus its collision override; noPhysics suppresses the flag. */
    private boolean isBlocked() {
        if (mc.player.horizontalCollision || isPlayerInBlock()) {
            return true;
        }
        double[] dir = MoveUtils.forward(0.5);
        if (dir[0] == 0.0 && dir[1] == 0.0) {
            return false;
        }
        return !mc.level.noCollision(mc.player,
                mc.player.getBoundingBox().move(dir[0], 0.0, dir[1]));
    }

    private boolean isPlayerInBlock() {
        return !mc.level.getBlockState(BlockPos.containing(mc.player.position())).isAir();
    }

    /** AutoTool.getBestTool, rewritten against the 1.20.1 enchantment/tag APIs. */
    private int getBestTool(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        Block block = state.getBlock();
        int bestSlot = 0;
        float bestSpeed = 1.0F;

        for (int index = 0; index < 9; index++) {
            ItemStack stack = mc.player.getInventory().getItem(index);
            if (stack.isEmpty() || state.isAir()
                    || (stack.is(ItemTags.SWORDS) && !(block instanceof WebBlock))) {
                continue;
            }
            float speed = stack.getItem().getDestroySpeed(stack, state);
            if (speed > 1.0F && !(block instanceof DropExperienceBlock)
                    && !(block instanceof RedStoneOreBlock)) {
                int efficiency = EnchantmentHelper.getItemEnchantmentLevel(
                        Enchantments.BLOCK_EFFICIENCY, stack);
                if (efficiency > 0) {
                    speed += (float) (efficiency * efficiency + 1);
                }
            }
            if (speed > bestSpeed) {
                bestSlot = index;
                bestSpeed = speed;
            }
        }
        return bestSpeed > 1.0F ? bestSlot : -1;
    }

    private void trackDestroyedBlocks() {
        if (pendingBreaks.isEmpty()) {
            return;
        }
        int timeout = afterBreak.getValue().intValue();
        pendingBreaks.removeIf(pos -> {
            if (mc.level.getBlockState(pos).isAir()) {
                clipTimer = timeout;
                return true;
            }
            return false;
        });
    }

    private int clipHeight(double[] offset) {
        return mc.level.clip(new ClipContext(mc.player.getEyePosition(),
                mc.player.getEyePosition().add(offset[0], 0.0, offset[1]),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType()
                == HitResult.Type.MISS ? 1 : 2;
    }

    /** 1.20.1's Pos packet has four arguments (the horizontalCollision flag came later). */
    private void teleport(double[] directionVec, double height) {
        mc.player.setPos(mc.player.getX() + directionVec[0], mc.player.getY() + height,
                mc.player.getZ() + directionVec[1]);
        mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(
                mc.player.getX(), mc.player.getY(), mc.player.getZ(), true));
    }
}
