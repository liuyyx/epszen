package shit.zen.epsilon.modules.impl.render;

import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Aspect Ratio module.
 *
 * <p>Like the source, this is a state holder: it keeps the original Epsilon
 * setting (default 1.78, range 0.1 - 8.0) and exposes it through
 * {@link #INSTANCE} for the renderer hook that applies the projection rewrite.</p>
 */
public class EpsilonAspectRatio extends Module {

    public static EpsilonAspectRatio INSTANCE;

    public final NumberSetting ratio = new NumberSetting("Ratio", 1.78f, 0.1f, 8.0f, 0.1f);

    public EpsilonAspectRatio() {
        super("Aspect Ratio", Category.RENDER);
        INSTANCE = this;
    }
}
