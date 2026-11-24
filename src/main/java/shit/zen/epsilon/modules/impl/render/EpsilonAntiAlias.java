package shit.zen.epsilon.modules.impl.render;

import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.epsilon.util.EpsilonFxaaRenderer;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Port of Epsilon's AntiAlias module to MC 1.20.1 / OpenZen.
 *
 * <p>The original calls {@code FXAAShader.INSTANCE.renderMainTarget()} on
 * {@code AfterRender3DEvent}. OpenZen fires {@link RenderEvent} at the tail of
 * {@code LevelRenderer.renderLevel}, i.e. after the 3D scene has been drawn into
 * the main render target and before it is blitted to the screen — the 1.20.1
 * equivalent of that hook. The 26.2 WebGPU/Lumin shader pipeline is replaced by
 * {@link EpsilonFxaaRenderer}, an OpenGL 3.2 GLSL 150 port of the same FXAA
 * algorithm; see the port report.</p>
 */
public class EpsilonAntiAlias extends Module {

    public static EpsilonAntiAlias INSTANCE;

    public EpsilonAntiAlias() {
        super("Anti Alias", Category.RENDER);
        INSTANCE = this;
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        EpsilonFxaaRenderer.renderMainTarget();
    }
}
