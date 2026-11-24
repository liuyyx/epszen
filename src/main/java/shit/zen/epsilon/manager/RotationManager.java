package shit.zen.epsilon.manager;

import net.minecraft.util.Mth;
import shit.zen.ClientBase;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon RotationManager 适配层：旋转状态仍由 OpenZen 的 {@link RotationHandler} 持有，
 * 本类只提供 Epsilon 模块所需的访问入口。
 */
public final class RotationManager {

    public static final RotationManager INSTANCE = new RotationManager();

    private RotationManager() {
    }

    public void setTargetRotation(float yaw, float pitch) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            return;
        }
        RotationHandler.setTargetRotation(new Rotation(yaw, Mth.clamp(pitch, -90.0f, 90.0f)));
    }

    public void setTargetRotation(Rotation rotation) {
        if (rotation == null || !Float.isFinite(rotation.getYaw()) || !Float.isFinite(rotation.getPitch())) {
            return;
        }
        RotationHandler.setTargetRotation(new Rotation(rotation.getYaw(), Mth.clamp(rotation.getPitch(), -90.0f, 90.0f)));
    }

    public float getYaw() {
        Rotation target = RotationHandler.targetRotation;
        if (target != null && Float.isFinite(target.getYaw())) {
            return target.getYaw();
        }
        return ClientBase.mc != null && ClientBase.mc.player != null ? ClientBase.mc.player.getYRot() : 0.0f;
    }

    public float getPitch() {
        Rotation target = RotationHandler.targetRotation;
        if (target != null && Float.isFinite(target.getPitch())) {
            return target.getPitch();
        }
        return ClientBase.mc != null && ClientBase.mc.player != null ? ClientBase.mc.player.getXRot() : 0.0f;
    }

    public void reset() {
        RotationHandler.targetRotation = null;
        RotationHandler.prevRotation = null;
        RotationHandler.sentRotation = null;
        RotationHandler.prevSentRotation = null;
        RotationHandler.isRotating = false;
    }
}
