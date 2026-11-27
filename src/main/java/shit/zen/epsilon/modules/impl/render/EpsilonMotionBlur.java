package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import shit.zen.epsilon.util.MotionBlurRenderer;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.AfterRender3DEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Motion Blur module.
 *
 * <p>Camera state is captured at {@link RenderEvent}, the 1.20.1 equivalent of the source's
 * per-frame capture. The effect runs at {@link AfterRender3DEvent}: the level, hands and
 * EpsilonShaders composite are already on the main target, while the HUD and EpsilonFilter
 * tint are still ahead. Depth Blur drives the source's 3x3 depth dilation in
 * {@link MotionBlurRenderer}.</p>
 */
public class EpsilonMotionBlur extends Module {

    public static EpsilonMotionBlur INSTANCE;

    private final NumberSetting strength = new NumberSetting("Strength", 1.0, 0.0, 5.0, 0.05);
    private final NumberSetting samples = new NumberSetting("Samples", 100, 4, 256, 4);
    private final ModeSetting algorithm = new ModeSetting("Algorithm", "Backwards", "Centered")
            .withDefault("Centered");
    /** Source setting; now drives the 3x3 depth dilation in {@link MotionBlurRenderer}. */
    private final BooleanSetting depthBlur = new BooleanSetting("Depth Blur", true);
    private final BooleanSetting renderThirdPerson = new BooleanSetting("Third Person", true);
    private final BooleanSetting refreshRateScaling = new BooleanSetting("Refresh Rate Scaling", true);

    private final Matrix4f pendingView = new Matrix4f();
    private final Matrix4f pendingProjection = new Matrix4f();
    private Vec3 pendingCameraPosition = Vec3.ZERO;
    private boolean frameCaptured;

    public EpsilonMotionBlur() {
        super("Motion Blur", Category.RENDER);
        INSTANCE = this;
    }

    @EventTarget(EventPriority.HIGHEST)
    public void onRender(RenderEvent event) {
        if (INSTANCE == null || !isEnabled() || mc.player == null || mc.level == null) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera == null) {
            return;
        }
        Vec3 position = camera.getPosition();
        pendingView.set(new Matrix4f().rotation(camera.rotation()).invert()
                .translate((float) -position.x, (float) -position.y, (float) -position.z));
        pendingProjection.set(new Matrix4f(RenderSystem.getProjectionMatrix()));
        pendingCameraPosition = position;
        frameCaptured = true;
    }

    /**
     * The source applies the blur in AfterRender3D; the port's event is posted at the same
     * GUI-projection boundary. HIGHEST keeps it ahead of EpsilonFilter's LOW tint pass and
     * after EpsilonShaders' RenderEvent composite.
     */
    @EventTarget(EventPriority.HIGHEST)
    public void onAfterRender3D(AfterRender3DEvent event) {
        if (INSTANCE == null || !isEnabled() || !frameCaptured) {
            return;
        }
        frameCaptured = false;
        boolean cameraAllowed = mc.options.getCameraType().isFirstPerson()
                || renderThirdPerson.getValue();
        MotionBlurRenderer.INSTANCE.render(
                pendingView,
                pendingProjection,
                pendingCameraPosition,
                strength.getValue().floatValue(),
                samples.getValue().intValue(),
                algorithm.is("Centered") ? 1 : 0,
                depthBlur.getValue(),
                refreshRateScaling.getValue(),
                cameraAllowed
        );
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        resetHistory();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        resetHistory();
    }

    @Override
    public void onEnable() {
        super.onEnable();
        // Drop GL objects from the previous session; render() recreates them lazily.
        MotionBlurRenderer.INSTANCE.close();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        MotionBlurRenderer.INSTANCE.close();
    }

    private void resetHistory() {
        frameCaptured = false;
        MotionBlurRenderer.INSTANCE.resetHistory();
    }
}
