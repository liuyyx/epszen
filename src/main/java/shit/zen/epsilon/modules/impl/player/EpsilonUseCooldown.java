package shit.zen.epsilon.modules.impl.player;

import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Use Cooldown module.
 *
 * <p>The source class is a pure marker: it declares the configurable cooldown
 * and nothing else. All behaviour lives in Epsilon's {@code MixinMinecraft},
 * which overwrites {@code Minecraft.rightClickDelay} with this value inside
 * {@code startUseItem} whenever the module is enabled. OpenZen has no Mixin
 * config and this port may not modify core files, so there is no hook at that
 * call site; the setting is preserved verbatim but no behaviour is simulated.
 */
public class EpsilonUseCooldown extends Module {

    public static EpsilonUseCooldown INSTANCE;

    public final NumberSetting cooldown = new NumberSetting("Cooldown", 0, 0, 4, 1);

    public EpsilonUseCooldown() {
        super("Use Cooldown", Category.PLAYER);
        INSTANCE = this;
    }
}
