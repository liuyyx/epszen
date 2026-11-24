package shit.zen.epsilon.modules.impl.player;

import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Break Cooldown module.
 *
 * <p>The source class is a pure marker: it only declares the configurable
 * cooldown. All behaviour lives in Epsilon's {@code MixinMultiPlayerGameMode},
 * which wraps writes to {@code MultiPlayerGameMode.destroyDelay} in
 * {@code startDestroyBlock} and {@code continueDestroyBlock} whenever the
 * module is enabled. OpenZen's patch set has no equivalent injection point
 * (there is no patch for {@code MultiPlayerGameMode} and no destroy-block
 * event), and this port may not modify core files, so the setting is preserved
 * verbatim but no behaviour is simulated.
 */
public class EpsilonBreakCooldown extends Module {

    public static EpsilonBreakCooldown INSTANCE;

    public final NumberSetting cooldown = new NumberSetting("Cooldown", 0, 0, 5, 1);

    public EpsilonBreakCooldown() {
        super("Break Cooldown", Category.PLAYER);
        INSTANCE = this;
    }
}
