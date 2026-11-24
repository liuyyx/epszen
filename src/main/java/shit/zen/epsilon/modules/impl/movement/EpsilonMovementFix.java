package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.util.Mth;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Epsilon MovementFix port.
 *
 * <p>Epsilon's original class is a utility module: it declares no event handler of its own,
 * and {@code SilentRotationManager} calls {@code fixMovement(event, rotations.getYaw())} at
 * HIGH priority while a silent rotation is active. OpenZen's {@code RotationHandler} already
 * performs the equivalent correction on {@link StrafeEvent} (through
 * {@code MovementUtil.handleStrafe}) whenever it owns a target rotation, so this class keeps
 * the original contract and exposes the Epsilon algorithm for ported modules that need it.
 * Registering a second StrafeEvent listener here would apply the correction twice and invert
 * the resulting movement.</p>
 */
public class EpsilonMovementFix extends Module {

    public static EpsilonMovementFix INSTANCE;

    public EpsilonMovementFix() {
        super("Movement Fix", Category.MOVEMENT);
        INSTANCE = this;
        this.setEnabled(true);
    }

    private float getDirection(float forward, float strafe) {
        float direction = mc.player.getYRot();

        boolean isMovingForward = forward > 0.0f;
        boolean isMovingBack = forward < 0.0f;
        boolean isMovingRight = strafe > 0.0f;
        boolean isMovingLeft = strafe < 0.0f;
        boolean isMovingSideways = isMovingRight || isMovingLeft;
        boolean isMovingStraight = isMovingForward || isMovingBack;

        if (forward != 0.0F || strafe != 0.0F) {
            if (isMovingBack && !isMovingSideways) {
                return direction + 180.0f;
            }
            if (isMovingForward && isMovingLeft) {
                return direction + 45.0f;
            }
            if (isMovingForward && isMovingRight) {
                return direction - 45.0f;
            }
            if (!isMovingStraight && isMovingLeft) {
                return direction + 90.0f;
            }
            if (!isMovingStraight && isMovingRight) {
                return direction - 90.0f;
            }
            if (isMovingBack && isMovingLeft) {
                return direction + 135.0f;
            }
            if (isMovingBack) {
                return direction - 135.0f;
            }
        }

        return direction;
    }

    /**
     * Rewrites the WASD impulses so that they point along {@code yaw} (the rotation the
     * server sees) while keeping the direction the player intended under the client yaw.
     *
     * @param event the OpenZen keyboard-input event ({@link StrafeEvent})
     * @param yaw   the active silent-rotation yaw
     */
    public void fixMovement(StrafeEvent event, float yaw) {
        if (event == null || mc.player == null || mc.level == null) {
            return;
        }

        float forward = event.getForward();
        float strafe = event.getStrafe();

        int angleUnit = 45;
        float angleTolerance = 22.5f;
        float directionFactor = Math.max(Math.abs(forward), Math.abs(strafe));
        double angleDifference = Mth.wrapDegrees(getDirection(forward, strafe) - yaw);
        double angleDistance = Math.abs(angleDifference);

        forward = 0.0f;
        strafe = 0.0f;

        if (angleDistance <= (double) ((float) angleUnit + angleTolerance)) {
            forward++;
        } else if (angleDistance >= (double) (180.0F - (float) angleUnit - angleTolerance)) {
            forward--;
        }

        if (angleDifference >= (double) ((float) angleUnit - angleTolerance) && angleDifference <= (double) (180.0F - (float) angleUnit + angleTolerance)) {
            strafe--;
        } else if (angleDifference <= (double) ((float) (-angleUnit) + angleTolerance) && angleDifference >= (double) (-180.0F + (float) angleUnit - angleTolerance)) {
            strafe++;
        }

        forward *= directionFactor;
        strafe *= directionFactor;

        event.setForward(forward);
        event.setStrafe(strafe);
    }
}
