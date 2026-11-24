package shit.zen.epsilon.modules.impl.render;

import java.awt.Color;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.Paint;
import shit.zen.settings.impl.ModeSetting;

/**
 * Port of Epsilon's Filter module to MC 1.20.1 / OpenZen.
 *
 * <p>The original renders {@code filter.fsh} into the main render target: it
 * samples the scene and outputs {@code mix(scene.rgb, tint.rgb, tint.a)}. A
 * translucent full-screen quad with the same colour and alpha, drawn by
 * {@link DrawContext} (which enables {@code SRC_ALPHA / ONE_MINUS_SRC_ALPHA}
 * blending), produces the identical result without the WebGPU/Lumin shader
 * pipeline that does not exist in 1.20.1.</p>
 *
 * <p>The LightMap mode of the original only published state consumed by a
 * dedicated {@code Lightmap} mixin. OpenZen has no such patch/event, so the
 * mode and its accessors are preserved but no lightmap texture write is
 * performed; see the port report.</p>
 *
 * <p>Upstream renders in {@code AfterRender3D}, before the HUD; OpenZen only posts
 * {@link GlRenderEvent} after {@code Render2DEvent} and after the vanilla HUD.
 * The tint therefore sits in front of HUD elements here. Retaining this event
 * is a porting limitation, not a behaviour change to the tint itself.</p>
 */
public class EpsilonFilter extends Module {

    public static EpsilonFilter INSTANCE;

    private static final String MODE_SHADER = "Shader";
    private static final String MODE_LIGHTMAP = "LightMap";

    public final ModeSetting mode = new ModeSetting("Mode", MODE_SHADER, MODE_LIGHTMAP)
            .withDefault(MODE_SHADER);

    /**
     * Epsilon's {@code colorSetting("Base Color", new Color(70, 70, 150, 50), true)}.
     * The shared adapter persists the packed ARGB value in ValuesConfig.
     */
    public final ColorSetting baseColor = new ColorSetting("Base Color", new Color(70, 70, 150, 50));

    public EpsilonFilter() {
        super("Filter", Category.RENDER);
        INSTANCE = this;
    }

    /** Mirrors the original accessor used by the lightmap hook. */
    public boolean isLightMapMode() {
        return this.isEnabled() && this.mode.is(MODE_LIGHTMAP);
    }

    /** Mirrors the original accessor used by the lightmap hook. */
    public Color getLightMapColor() {
        Color color = this.baseColor.getValue();
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), 255);
    }

    @EventTarget(EventPriority.LOW)
    public void onGlRender(GlRenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!this.mode.is(MODE_SHADER)) {
            return;
        }
        Color color = this.baseColor.getValue();
        if (color == null || color.getAlpha() <= 0) {
            return;
        }

        DrawContext drawContext = event.drawContext();
        if (drawContext == null) {
            return;
        }
        float width = Math.max(0.0f, (float) mc.getWindow().getGuiScaledWidth());
        float height = Math.max(0.0f, (float) mc.getWindow().getGuiScaledHeight());
        try (Paint paint = new Paint()) {
            paint.setColor(color.getRGB());
            drawContext.drawRectXYWH(0.0f, 0.0f, width, height, paint);
        }
    }
}
