package shit.zen.epsilon.modules.impl.render;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Camera Clip module.
 *
 * <p>26.2's {@code Camera.alignWithEntity} maps to 1.20.1's
 * {@code Camera.setup(BlockGetter, Entity, boolean, boolean, float)}.
 * {@link shit.zen.patch.CameraPatch} replaces the private {@code getMaxZoom(double)}
 * result with {@link #distance} and applies {@link #getCameraPos()} after setup when
 * {@link #action} is on; {@link shit.zen.patch.GameRendererPatch} consumes
 * {@link #betterBobView} to suppress view bobbing.</p>
 */
public class EpsilonCameraClip extends Module {

    public static EpsilonCameraClip INSTANCE;

    public final NumberSetting distance = new NumberSetting("Distance", 3.5, 1.0, 20.0, 0.5);
    public final BooleanSetting action = new BooleanSetting("Action", true) {
        @Override
        public void onChanged(Boolean previous, Boolean current) {
            super.onChanged(previous, current);
            resetCameraPos();
        }
    };
    public final NumberSetting actionSmoothness = new NumberSetting(
            "Action Smoothness", 0.3, 0.1, 0.95, 0.01, action::getValue);
    public final NumberSetting actionMaxDistance = new NumberSetting(
            "Action Max Distance", 20.0, 1.0, 50.0, 0.5, action::getValue);
    public final BooleanSetting betterBobView = new BooleanSetting(
            "Better Bob View", true, () -> mc.options.bobView().get());

    private Vec3 cameraPos;

    public EpsilonCameraClip() {
        super("Camera Clip", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        cameraPos = null;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        cameraPos = null;
    }

    public void updateActionCamera(Vec3 targetPos) {
        if (cameraPos == null) {
            cameraPos = targetPos;
            return;
        }

        double distanceToTarget = cameraPos.distanceTo(targetPos);
        double maxDistance = actionMaxDistance.getValue().doubleValue();
        if (distanceToTarget > maxDistance) {
            cameraPos = targetPos;
            return;
        }

        double smoothFactor = actionSmoothness.getValue().doubleValue()
                * (1.0 - Math.exp(-distanceToTarget / maxDistance));

        cameraPos = new Vec3(
                Mth.lerp(smoothFactor, cameraPos.x, targetPos.x),
                Mth.lerp(smoothFactor, cameraPos.y, targetPos.y),
                Mth.lerp(smoothFactor, cameraPos.z, targetPos.z)
        );
    }

    public void resetCameraPos() {
        cameraPos = null;
    }

    public Vec3 getCameraPos() {
        return cameraPos;
    }
}
