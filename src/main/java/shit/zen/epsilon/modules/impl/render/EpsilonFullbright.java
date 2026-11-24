package shit.zen.epsilon.modules.impl.render;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;

/**
 * Port of Epsilon's Fullbright module.
 *
 * <p>Potion mode applies a real infinite Night Vision effect on each tick.
 * Gamma mode is exposed as a state flag ({@link #isGammaMode()}) so the
 * renderer hook can apply the brightness override, mirroring the source
 * module's engine mixins.</p>
 */
public class EpsilonFullbright extends Module {

    public static EpsilonFullbright INSTANCE;

    private static final String GAMMA = "Gamma";
    private static final String POTION = "Potion";

    public final ModeSetting mode = new ModeSetting("Mode", GAMMA, POTION) {
        @Override
        public void onChanged(String oldValue, String newValue) {
            super.onChanged(oldValue, newValue);
            if (GAMMA.equals(newValue) && mc != null && mc.player != null) {
                mc.player.removeEffect(MobEffects.NIGHT_VISION);
            }
        }
    }.withDefault(GAMMA);

    public EpsilonFullbright() {
        super("Fullbright", Category.RENDER);
        INSTANCE = this;
    }

    public boolean isGammaMode() {
        return isEnabled() && mode.is(GAMMA);
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        if (mc != null && mc.player != null && !mode.is(GAMMA)) {
            mc.player.removeEffect(MobEffects.NIGHT_VISION);
        }
    }

    @EventTarget
    public void onTick(GameTickEvent event) {
        if (mc == null || mc.player == null) return;
        if (mode.is(POTION)) {
            mc.player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0));
        }
    }

}
