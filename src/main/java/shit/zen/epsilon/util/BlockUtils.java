package shit.zen.epsilon.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.ClientBase;

/**
 * Epsilon world/block helpers rewritten against the Minecraft 1.20.1 level API.
 */
public final class BlockUtils extends ClientBase {

    private BlockUtils() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /** Whether the state can be overwritten by the given stack. */
    public static boolean canBeReplacedWith(BlockState state, ItemStack item) {
        return state.canBeReplaced() && (item.isEmpty() || !item.is(state.getBlock().asItem()));
    }

    /** Whether the local player can place a block at {@code pos} right now. */
    public static boolean canPlaceAt(BlockPos pos) {
        if (mc.level == null || pos == null) {
            return false;
        }
        if (!mc.level.getBlockState(pos).canBeReplaced()) {
            return false;
        }
        return mc.level.getEntities((Entity) null, new AABB(pos), entity ->
                !(entity instanceof ItemEntity || entity instanceof ExperienceOrb
                        || entity instanceof ThrownExperienceBottle || entity instanceof Arrow)).isEmpty();
    }

    /** Target position for placing the given stack against a block hit. */
    public static BlockPos getPlacePos(BlockHitResult hit, ItemStack item) {
        if (mc.level == null || hit == null) {
            return null;
        }
        BlockState state = mc.level.getBlockState(hit.getBlockPos());
        ItemStack stack = item == null ? ItemStack.EMPTY : item;
        if (!state.isAir() && canBeReplacedWith(state, stack)) {
            return hit.getBlockPos();
        }
        return hit.getBlockPos().relative(hit.getDirection());
    }

    /** Whether the eye is outside the given face of the block, i.e. that face is visible. */
    public static boolean isFaceVisible(BlockPos pos, Direction face) {
        if (mc.player == null || pos == null || face == null) {
            return false;
        }
        Vec3 eyePos = mc.player.getEyePosition();
        AABB box = new AABB(pos);
        return switch (face) {
            case NORTH -> eyePos.z < box.minZ;
            case SOUTH -> eyePos.z > box.maxZ;
            case EAST -> eyePos.x > box.maxX;
            case WEST -> eyePos.x < box.minX;
            case UP -> eyePos.y > box.maxY;
            case DOWN -> eyePos.y < box.minY;
        };
    }

    /** Whether the block at {@code pos} has a non-replaceable, solid collision shape. */
    public static boolean isSolidBlock(BlockPos pos) {
        if (mc.level == null || pos == null) {
            return false;
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir() || canBeReplacedWith(state, ItemStack.EMPTY)) {
            return false;
        }
        return !state.getCollisionShape(mc.level, pos).isEmpty();
    }

    /** Whether a living non-item/non-crystal entity currently overlaps the given box. */
    public static boolean hasBlockingEntity(AABB box) {
        if (mc.level == null || box == null) {
            return false;
        }
        for (Entity entity : mc.level.getEntities((Entity) null, box)) {
            if (!entity.isAlive()) {
                continue;
            }
            if (entity instanceof ItemEntity || entity instanceof ExperienceOrb || entity instanceof EndCrystal) {
                continue;
            }
            return true;
        }
        return false;
    }

    /** Whether the point is within the local player's block interaction reach. */
    public static boolean isWithinRange(Vec3 point) {
        if (mc.player == null || mc.gameMode == null || point == null) {
            return false;
        }
        double range = mc.gameMode.getPickRange();
        return point.distanceToSqr(mc.player.getEyePosition()) <= range * range;
    }

    /** Face of the block that is closest to the player's eye. */
    public static Direction getVisibleFace(BlockPos pos) {
        if (mc.player == null || pos == null) {
            return Direction.UP;
        }
        Vec3 difference = mc.player.position().subtract(Vec3.atCenterOf(pos));
        return Direction.getNearest(difference.x, difference.y, difference.z);
    }
}
