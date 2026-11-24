package shit.zen.epsilon.util;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import shit.zen.ClientBase;

/**
 * Epsilon's player rotation helpers adapted to OpenZen 1.20.1.
 */
public final class RotationUtility extends ClientBase {

    private RotationUtility() {
    }

    /**
     * Sum of the wrapped yaw difference and the absolute pitch difference.
     */
    public static float getRotationDifference(Rot2f a, Rot2f b) {
        return Math.abs(Mth.wrapDegrees(b.getYaw() - a.getYaw())) + Math.abs(a.getPitch() - b.getPitch());
    }

    /**
     * Rotation from the player's eyes to a world position.
     */
    public static Rot2f getRotationFromPosition(Vec3 pos) {
        return getRotationFromPosition(mc.player.getEyePosition(), pos);
    }

    /**
     * Rotation from an arbitrary origin to a world position.
     */
    public static Rot2f getRotationFromPosition(Vec3 from, Vec3 to) {
        double xDiff = to.x - from.x;
        double yDiff = to.y - from.y;
        double zDiff = to.z - from.z;

        double distance = Math.sqrt(xDiff * xDiff + zDiff * zDiff);

        float yaw = (float) Math.toDegrees(-Math.atan2(xDiff, zDiff));
        float pitch = (float) -Math.toDegrees(Math.atan2(yDiff, distance));

        return new Rot2f(yaw, pitch);
    }

    /**
     * Look direction vector for a pitch/yaw pair, in degrees.
     */
    public static Vec3 getRotationVector(float pitch, float yaw) {
        float f = pitch * ((float) Math.PI / 180.0F);
        float g = -yaw * ((float) Math.PI / 180.0F);
        float h = Mth.cos(g);
        float i = Mth.sin(g);
        float j = Mth.cos(f);
        float k = Mth.sin(f);
        return new Vec3(i * j, -k, h * j);
    }

    /**
     * Horizontal angle between the player's view and an entity, wrapped to [-180, 180].
     */
    public static double getEntityFOV(Entity entity) {
        double yawDiff = (mc.player.getYRot() - getRotationFromPosition(entity.position()).getYaw()) % 360.0 + 540.0;
        return yawDiff % 360.0 - 180.0;
    }

    /**
     * Whether an entity is inside the given horizontal field of view (degrees).
     */
    public static boolean isEntityInFOV(Entity entity, float fov) {
        if (fov >= 180.0F) {
            return true;
        }
        return Math.abs(getEntityFOV(entity)) < fov;
    }

    /**
     * The player's current rotation.
     */
    public static Rot2f getRotation() {
        return new Rot2f(mc.player.getYRot(), mc.player.getXRot());
    }
}
