package shit.zen.epsilon.modules.impl.player;

import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Jump Cooldown module.
 *
 * <p>The source class is a pure marker: it declares the configurable cooldown
 * and nothing else. All behaviour lives in Epsilon's {@code MixinLivingEntity},
 * which wraps the {@code PUTFIELD} of {@code LivingEntity.noJumpDelay} inside
 * {@code aiStep} and replaces that value with {@code cooldown.getValue()} for
 * the local player while the module is enabled.</p>
 *
 * <p>OpenZen has no usable equivalent hook. Its only {@code aiStep} patch is
 * {@code LivingEntityPatch.onAiStep}, which clears the jump delay for the
 * NoDelay fast-dig feature instead of applying a configurable value. The
 * patch framework supports wrapping method invocations, not field writes, and
 * patch classes are registered in a fixed list in {@code ZenClient.registerPatches()},
 * a core file this port may not modify. Adding a new patch here would therefore
 * never be registered. No behaviour is simulated; the setting is preserved
 * verbatim so the module can be configured and extended by an integrator with
 * a real hook.</p>
 */
public class EpsilonJumpCooldown extends Module {

    public static EpsilonJumpCooldown INSTANCE;

    public final NumberSetting cooldown = new NumberSetting("Cooldown", 0, 0, 9, 1);

    public EpsilonJumpCooldown() {
        super("Jump Cooldown", Category.PLAYER);
        INSTANCE = this;
    }
}
