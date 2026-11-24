package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.world.phys.Vec2;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

public class EpsilonFlight extends Module {

    public static EpsilonFlight INSTANCE;

    private final NumberSetting horizontalSpeed = new NumberSetting("Horizontal Speed", 3.5, 0.1, 10.0, 0.1);
    private final NumberSetting verticalSpeed = new NumberSetting("Vertical Speed", 1.0, 0.1, 5.0, 0.1);

    public EpsilonFlight() {
        super("Flight", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (mc.player == null) return;
        mc.player.setDeltaMovement(0.0, 0.0, 0.0);
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (!event.isPost()) return;

        double y = 0.0;
        if (mc.options.keyJump.isDown()) {
            y = verticalSpeed.getValue().doubleValue();
        } else if (mc.options.keyShift.isDown()) {
            y = -verticalSpeed.getValue().doubleValue();
        }

        double[] strafe = forward(horizontalSpeed.getValue().doubleValue());
        mc.player.setDeltaMovement(strafe[0], y, strafe[1]);
    }

    /**
     * Horizontal movement vector for the current rotation and movement input.
     */
    private double[] forward(double speed) {
        float yaw = mc.player.getYRot();
        Vec2 moveVector = mc.player.input.getMoveVector();
        float forward = moveVector.y;
        float left = moveVector.x;

        if (forward != 0.0f) {
            if (left > 0.0f) {
                yaw += forward > 0.0f ? -45.0f : 45.0f;
            } else if (left < 0.0f) {
                yaw += forward > 0.0f ? 45.0f : -45.0f;
            }
            left = 0.0f;
            if (forward > 0.0f) {
                forward = 1.0f;
            } else if (forward < 0.0f) {
                forward = -1.0f;
            }
        }

        double rad = Math.toRadians(yaw + 90.0f);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);

        return new double[]{
                forward * speed * cos + left * speed * sin,
                forward * speed * sin - left * speed * cos
        };
    }
}
