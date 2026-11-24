package shit.zen.gui.panel.setting;

import shit.zen.epsilon.util.EpsilonColorSetting;
import shit.zen.settings.Setting;

/**
 * Palette interaction for the second Epsilon colour adapter.
 *
 * <p>The shared swatch, palette popup, hover animation and sizing live in
 * {@link ColorSettingRenderer}; only the accepted setting type differs. The
 * full Epsilon RGBA picker cannot be used here because it consumes
 * {@code shit.zen.epsilon.util.ColorSetting} instances, so this adapter keeps
 * the compact six-row alpha palette instead.</p>
 */
public final class EpsilonColorSettingRenderer extends ColorSettingRenderer {

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof EpsilonColorSetting;
    }
}
