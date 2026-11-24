package shit.zen.epsilon.modules.impl.render;

import java.awt.Color;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's World Tweaks module.
 *
 * Epsilon applied its fog settings from a Mixin into 26.2's FogRenderer, which
 * has no 1.20.1 equivalent reachable from this module. The four fog settings are
 * kept as public state (same names/defaults/visibility as the source) so a fog
 * patch can consume them without a config migration; no fake fog code is added.
 * Epsilon only rewrote the dimension's default clock: in 1.20.1 the closest
 * guard is {@code dimensionType().hasFixedTime()}, because fixed-time dimensions
 * do not use the client clock at all. The clock part is expressed here with
 * OpenZen's TickEvent: one Epsilon hour still maps to 1000 ticks.
 */
public class EpsilonWorldTweaks extends Module {

    public static EpsilonWorldTweaks INSTANCE;

    public final BooleanSetting fogModify = new BooleanSetting("Fog Modify", true);
    public final NumberSetting fogStart = new NumberSetting("Fog Start", 0, 0, 256, 1, fogModify::getValue);
    public final NumberSetting fogEnd = new NumberSetting("Fog End", 64, 10, 256, 1, fogModify::getValue);
    public final ColorSetting fogColor = new ColorSetting("Fog Color", new Color(0xA900FF), fogModify::getValue);
    public final BooleanSetting changeTime = new BooleanSetting("Change Time", false);
    public final NumberSetting time = new NumberSetting("Time", 21, 0, 23, 1, changeTime::getValue);

    public EpsilonWorldTweaks() {
        super("World Tweaks", Category.RENDER);
        INSTANCE = this;
    }

    /**
     * 1.20.1 has no WorldClock holders. The current ClientLevel's day time is
     * the direct equivalent of the clock value Epsilon's Mixin rewrote; skip
     * dimensions whose time is fixed, matching the source's default-clock check.
     */
    public long getModifiedClockTime(long original) {
        if (!canModifyTime()) return original;
        return time.getValue().longValue() * 1000L;
    }

    private boolean canModifyTime() {
        return isEnabled() && changeTime.getValue() && mc != null && mc.level != null
                && !mc.level.dimensionType().hasFixedTime();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (!canModifyTime()) return;
        long original = mc.level.getDayTime();
        long modified = getModifiedClockTime(original);
        if (original != modified) {
            mc.level.setDayTime(modified);
        }
    }
}
