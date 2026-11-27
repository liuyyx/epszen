package shit.zen.epsilon.modules.impl.render;

import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Port of Epsilon 26.2's {@code ItemPhysics} module.
 *
 * <p>Like the source class this is a pure toggle with no settings. The behaviour lives in
 * {@code ItemEntityRendererPatch}: dropped items lie flat, spin around the vertical axis by their
 * render yaw, and airborne items tumble with their age. The vanilla bob and spin transforms are
 * suppressed while this module is enabled.</p>
 */
public class EpsilonItemPhysics extends Module {

    public static EpsilonItemPhysics INSTANCE;

    public EpsilonItemPhysics() {
        super("Item Physics", Category.RENDER);
        INSTANCE = this;
    }
}
