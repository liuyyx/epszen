package shit.zen.epsilon.util;

import net.minecraft.world.phys.Vec2;
import shit.zen.ClientBase;

/**
 * Epsilon horizontal-movement helpers, driven by the local player's yaw and input
 * (the 26.2 rotation-manager state does not exist in 1.20.1).
 */
public final class MoveUtils extends ClientBase {

    private MoveUtils() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /** Horizontal movement along the view yaw, ignoring all strafe input. */
    public static double[] forwardWithoutStrafe(double speed) {
        if (mc.player == null) {
            return new double[2];
        }
        float yaw = mc.player.getYRot();
        double rad = Math.toRadians(yaw + 90.0F);
        return new double[]{speed * Math.cos(rad), speed * Math.sin(rad)};
    }

    /** Horizontal movement from the current view yaw and WASD input. */
    public static double[] forward(double speed) {
        if (mc.player == null) {
            return new double[2];
        }
        float yaw = mc.player.getYRot();
        Vec2 moveVector = mc.player.input.getMoveVector();
        float forward = moveVector.y;
        float left = moveVector.x;

        if (forward != 0.0F) {
            if (left > 0.0F) {
                yaw += forward > 0.0F ? -45.0F : 45.0F;
            } else if (left < 0.0F) {
                yaw += forward > 0.0F ? 45.0F : -45.0F;
            }
            left = 0.0F;
            forward = forward > 0.0F ? 1.0F : -1.0F;
        }

        double rad = Math.toRadians(yaw + 90.0F);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);

        return new double[]{forward * speed * cos + left * speed * sin,
                forward * speed * sin - left * speed * cos};
    }
}
