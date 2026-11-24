package shit.zen.epsilon.util;

import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.ClientBase;
import shit.zen.utils.rotation.Rotation;

/**
 * Epsilon raycast helpers rewritten against the Minecraft 1.20.1 level/clip API.
 */
public final class RaycastUtility extends ClientBase {

    private RaycastUtility() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /** Clips blocks along the given rotation from the player's interpolated eye position. */
    public static HitResult raycastBlock(double maxDistance, float tickDelta, boolean includeFluids, float yaw, float pitch) {
        if (mc.player == null || mc.level == null) {
            return null;
        }
        return raycastBlock(maxDistance, includeFluids, yaw, pitch, getCameraPosVec(tickDelta, mc.player));
    }

    /** Clips blocks along the given rotation from an explicit start position. */
    public static HitResult raycastBlock(double maxDistance, boolean includeFluids, float yaw, float pitch, Vec3 start) {
        if (mc.level == null || start == null) {
            return null;
        }
        Vec3 rotationVector = RotationUtility.getRotationVector(pitch, yaw);
        Vec3 end = start.add(rotationVector.x * maxDistance, rotationVector.y * maxDistance, rotationVector.z * maxDistance);
        return mc.level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE,
                includeFluids ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE, mc.player));
    }

    /** Finds the first entity along the given rotation from the player's interpolated eye position. */
    public static EntityHitResult raycastEntity(double maxDistance, float tickDelta, float yaw, float pitch, Predicate<Entity> predicate) {
        if (mc.player == null) {
            return null;
        }
        return raycastEntity(maxDistance, getCameraPosVec(tickDelta, mc.player), yaw, pitch, predicate);
    }

    /** Finds the first entity along the given rotation from an explicit start position. */
    public static EntityHitResult raycastEntity(double maxDistance, Vec3 start, float yaw, float pitch, Predicate<Entity> predicate) {
        if (mc.player == null || start == null) {
            return null;
        }
        Vec3 rotationVector = RotationUtility.getRotationVector(pitch, yaw);
        Vec3 end = start.add(rotationVector.x * maxDistance, rotationVector.y * maxDistance, rotationVector.z * maxDistance);
        AABB box = mc.player.getBoundingBox().expandTowards(rotationVector.scale(maxDistance)).inflate(1, 1, 1);
        return ProjectileUtil.getEntityHitResult(mc.player, start, end, box, predicate, Mth.square(maxDistance));
    }

    /** Interpolated eye position of an entity, matching the pick ray used by vanilla. */
    public static Vec3 getCameraPosVec(float tickDelta, Entity entity) {
        double x = Mth.lerp(tickDelta, entity.xOld, entity.getX());
        double y = Mth.lerp(tickDelta, entity.yOld, entity.getY()) + (double) entity.getEyeHeight();
        double z = Mth.lerp(tickDelta, entity.zOld, entity.getZ());
        return new Vec3(x, y, z);
    }

    /** Whether the view described by {@code rotation} lands on the given block (and optionally its face). */
    public static boolean overBlock(Rot2f rotation, BlockPos blockPos, Direction direction, boolean checkFace) {
        if (rotation == null || blockPos == null || mc.player == null || mc.level == null) {
            return false;
        }
        double range = mc.gameMode != null ? mc.gameMode.getPickRange() : 4.5D;
        HitResult result = raycastBlock(range, 1.0F, false, rotation.getYaw(), rotation.getPitch());
        if (result == null || result.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockHitResult hit = (BlockHitResult) result;
        return hit.getBlockPos().equals(blockPos) && (!checkFace || hit.getDirection() == direction);
    }

    /** Convenience overload for the OpenZen rotation type used by existing modules. */
    public static boolean overBlock(Rotation rotation, BlockPos blockPos, Direction direction, boolean checkFace) {
        if (rotation == null) {
            return false;
        }
        return overBlock(new Rot2f(rotation.getYaw(), rotation.getPitch()), blockPos, direction, checkFace);
    }
}
