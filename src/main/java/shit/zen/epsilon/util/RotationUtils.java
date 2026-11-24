package shit.zen.epsilon.util;

import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import shit.zen.ClientBase;
import shit.zen.utils.game.RotationUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon rotation helpers rewritten against the OpenZen 1.20.1 APIs.
 * The 26.2-specific mouse-quantum mechanism is intentionally not reproduced;
 * sensitivity snapping delegates to {@link RotationUtil#getSensitivitySnappedRotation}.
 */
public class RotationUtils extends ClientBase {

    /**
     * Picks the block face that is most suitable for an interaction.
     */
    public static Direction getDirection(BlockPos pos) {
        if (mc.player == null || mc.level == null) {
            return Direction.UP;
        }

        Direction raycastSide = getNearestSide(pos, direction -> canSee(pos, direction));
        if (raycastSide != null) {
            return raycastSide;
        }
        Direction grimSide = getNearestSide(pos, direction -> isGrimDirection(pos, direction));
        if (grimSide != null) {
            return grimSide;
        }
        return Direction.UP;
    }

    private static Direction getNearestSide(BlockPos pos, Predicate<Direction> predicate) {
        Direction side = null;
        double closestDistanceSq = Double.MAX_VALUE;
        Vec3 eyePos = mc.player.getEyePosition();

        for (Direction direction : Direction.values()) {
            if (!predicate.test(direction)) {
                continue;
            }
            double distanceSq = eyePos.distanceToSqr(Vec3.atCenterOf(pos.relative(direction)));
            if (distanceSq >= closestDistanceSq) {
                continue;
            }
            side = direction;
            closestDistanceSq = distanceSq;
        }
        return side;
    }

    /**
     * Whether the player's eyes have an unobstructed line to the given block face.
     */
    public static boolean canSee(BlockPos pos, Direction side) {
        if (mc.player == null || mc.level == null) {
            return false;
        }
        Vec3 testVec = Vec3.atCenterOf(pos).relative(side, 0.5);
        ClipContext context = new ClipContext(mc.player.getEyePosition(), testVec,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player);
        HitResult result = mc.level.clip(context);
        return result.getType() == HitResult.Type.MISS;
    }

    private static AABB getCollisionBox(BlockPos pos) {
        VoxelShape shape = mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).move(pos.getX(), pos.getY(), pos.getZ());
        AABB collisionBox = new AABB(pos);
        for (AABB box : shape.toAabbs()) {
            collisionBox = collisionBox.intersect(box);
        }
        return collisionBox;
    }

    /**
     * Grim-style check for a block face that can be interacted with from the player's eye line.
     */
    public static boolean isGrimDirection(BlockPos pos, Direction direction) {
        if (mc.player == null || mc.level == null) {
            return false;
        }
        AABB collisionBox = getCollisionBox(pos);
        AABB eyePositions = new AABB(mc.player.getX(), mc.player.getY() + 0.4, mc.player.getZ(),
                mc.player.getX(), mc.player.getY() + 1.62, mc.player.getZ()).inflate(0.0002);
        if (eyePositions.intersects(collisionBox)) {
            return true;
        }
        return !switch (direction) {
            case NORTH -> eyePositions.minZ > collisionBox.minZ;
            case SOUTH -> eyePositions.maxZ < collisionBox.maxZ;
            case EAST -> eyePositions.maxX < collisionBox.maxX;
            case WEST -> eyePositions.minX > collisionBox.minX;
            case UP -> eyePositions.maxY < collisionBox.maxY;
            case DOWN -> eyePositions.minY > collisionBox.minY;
        };
    }

    /**
     * Whether an entity is inside the player's horizontal field of view.
     */
    public static boolean isInFov(Entity entity, float fov) {
        if (fov >= 360.0F) {
            return true;
        }
        if (mc.player == null || entity == null) {
            return false;
        }
        float yawDiff = Math.abs(Mth.wrapDegrees(getRotationsToEntity(entity).getYaw() - mc.player.getYRot()));
        return yawDiff <= fov / 2.0F;
    }

    /**
     * Rotation from the player's eyes to the center of an entity's bounding box.
     */
    public static Rot2f getRotationsToEntity(Entity entity) {
        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 targetPos = entity.position().add(0.0, entity.getBbHeight() / 2.0, 0.0);
        double dx = targetPos.x - eyePos.x;
        double dy = targetPos.y - eyePos.y;
        double dz = targetPos.z - eyePos.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(-Math.atan2(dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, dist));
        return new Rot2f(yaw, Mth.clamp(pitch, -90.0F, 90.0F));
    }

    /**
     * Rotation from an arbitrary eye position to a target point.
     */
    public static Rot2f calculate(Vec3 from, Vec3 to) {
        Vec3 diff = to.subtract(from);
        double distance = Math.hypot(diff.x, diff.z);
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Mth.atan2(diff.z, diff.x)) - 90.0F);
        float pitch = (float) -Math.toDegrees(Mth.atan2(diff.y, distance));
        return new Rot2f(yaw, pitch);
    }

    /**
     * Rotation from the player's eyes to a target point.
     */
    public static Rot2f calculate(Vec3 to) {
        return calculate(mc.player.getEyePosition(), to);
    }

    /**
     * Rotation toward an entity, aiming at an adaptive height inside its bounding box.
     */
    public static Rot2f calculate(Entity entity) {
        AABB box = entity.getBoundingBox();
        double yOffset = Mth.clamp(mc.player.getY() - entity.getY() + mc.player.getEyeHeight(),
                0.0, (box.maxY - box.minY) * 0.9);
        return calculate(entity.position().add(0.0, yOffset, 0.0));
    }

    /**
     * Rotation from the player's eyes to the center of a block.
     */
    public static Rot2f calculate(BlockPos to) {
        return calculate(mc.player.getEyePosition(), Vec3.atCenterOf(to));
    }

    /**
     * Rotation from the player's eyes to the center of a block face.
     */
    public static Rot2f calculate(Vec3 position, Direction direction) {
        double x = position.x + 0.5 + direction.getStepX() * 0.5;
        double y = position.y + 0.5 + direction.getStepY() * 0.5;
        double z = position.z + 0.5 + direction.getStepZ() * 0.5;
        return calculate(new Vec3(x, y, z));
    }

    /**
     * Rotation from the player's eyes to the center of a block face.
     */
    public static Rot2f calculate(BlockPos position, Direction direction) {
        double x = position.getX() + 0.5 + direction.getStepX() * 0.5;
        double y = position.getY() + 0.5 + direction.getStepY() * 0.5;
        double z = position.getZ() + 0.5 + direction.getStepZ() * 0.5;
        return calculate(new Vec3(x, y, z));
    }

    /**
     * Snaps a rotation to the OpenZen sensitivity grid, relative to the last managed rotation.
     */
    public static Rot2f applySensitivityPatch(Rot2f rotation) {
        if (rotation == null) {
            return null;
        }
        Rotation previous = RotationHandler.prevRotation;
        if (previous != null) {
            return applySensitivityPatch(rotation, new Rot2f(previous.getYaw(), previous.getPitch()));
        }
        if (mc.player == null) {
            return new Rot2f(rotation.getYaw(), Mth.clamp(rotation.getPitch(), -90.0F, 90.0F));
        }
        return applySensitivityPatch(rotation, new Rot2f(mc.player.getYRot(), mc.player.getXRot()));
    }

    /**
     * Snaps a rotation to the OpenZen sensitivity grid, relative to an explicit previous rotation.
     */
    public static Rot2f applySensitivityPatch(Rot2f rotation, Rot2f previousRotation) {
        if (rotation == null || previousRotation == null) {
            return rotation;
        }
        Rotation snapped = RotationUtil.getSensitivitySnappedRotation(
                rotation.getYaw(), rotation.getPitch(),
                previousRotation.getYaw(), previousRotation.getPitch());
        return new Rot2f(snapped.getYaw(), Mth.clamp(snapped.getPitch(), -90.0F, 90.0F));
    }
}
