package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import shit.zen.epsilon.util.MotionBlurRenderer;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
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
 * <p>The velocity reconstruction and accumulation are performed by
 * {@link MotionBlurRenderer}, a 1.20.1 OpenGL post-process that mirrors the
 * 26.2 shader. The original's sampled depth buffer (and its 3x3 depth
 * dilation, i.e. the "Depth Blur" setting) is not available in 1.20.1 and is
 * listed as an unported capability.</p>
 */
public class EpsilonMotionBlur extends Module {

    public static EpsilonMotionBlur INSTANCE;

    private final NumberSetting strength = new NumberSetting("Strength", 1.0, 0.0, 5.0, 0.05);
    private final NumberSetting samples = new NumberSetting("Samples", 100, 4, 256, 4);
    private final ModeSetting algorithm = new ModeSetting("Algorithm", "Backwards", "Centered")
            .withDefault("Centered");
    /**
     * Config/UI parity with the source module. The 1.20.1 render target exposes only a depth
     * renderbuffer, so {@link MotionBlurRenderer} cannot sample depth for the 3x3 dilation this
     * setting enables upstream; the visible effect remains unported.
     */
    private final BooleanSetting depthBlur = new BooleanSetting("Depth Blur", true);
    private final BooleanSetting renderThirdPerson = new BooleanSetting("Third Person", true);
    private final BooleanSetting refreshRateScaling = new BooleanSetting("Refresh Rate Scaling", true);

    public EpsilonMotionBlur() {
        super("Motion Blur", Category.RENDER);
        INSTANCE = this;
    }

    @EventTarget(EventPriority.HIGHEST)
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        boolean cameraAllowed = mc.options.getCameraType().isFirstPerson()
                || renderThirdPerson.getValue();

        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera == null) {
            return;
        }

        Vec3 position = camera.getPosition();
        Matrix4f view = new Matrix4f().rotation(camera.rotation()).invert()
                .translate((float) -position.x, (float) -position.y, (float) -position.z);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());

        MotionBlurRenderer.INSTANCE.render(
                view,
                projection,
                position,
                strength.getValue().floatValue(),
                samples.getValue().intValue(),
                algorithm.is("Centered") ? 1 : 0,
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
        MotionBlurRenderer.INSTANCE.resetHistory();
    }
}
