package shit.zen.gui.panel.setting;

import java.util.List;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.settings.Setting;

/**
 * Immutable registry of every concrete Panel setting renderer.
 *
 * <p>Colour adapters are separate instances because their supported setting
 * types are distinct final classes. Callers always go through
 * {@link #findRenderer(Setting)}, which never returns a renderer for a null or
 * unrecognised setting.</p>
 */
public final class SettingRendererRegistry {
    private static final SettingRendererRegistry INSTANCE = new SettingRendererRegistry();

    private final List<SettingRenderer> renderers;

    /** Setting row hit by the latest click dispatch, consumed by the GUI that owns focus. */
    private Setting<?> clickedSetting;

    private SettingRendererRegistry() {
        this.renderers = List.of(
                new KeybindSettingRenderer(),
                new ButtonSettingRenderer(),
                new RegistryListSettingRenderer(),
                new StringListSettingRenderer(),
                new StringSettingRenderer(),
                new BooleanSettingRenderer(),
                new ModeSettingRenderer(),
                new NumberSettingRenderer(),
                new MultiSelectSettingRenderer(),
                new ColorSettingRenderer(),
                new EpsilonColorSettingRenderer());
    }

    public static SettingRendererRegistry getInstance() {
        return INSTANCE;
    }

    public SettingRenderer findRenderer(Setting<?> setting) {
        if (setting == null) {
            return null;
        }
        for (SettingRenderer renderer : this.renderers) {
            if (renderer != null && renderer.supports(setting)) {
                return renderer;
            }
        }
        return null;
    }

    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        SettingRenderer renderer = findRenderer(setting);
        return renderer == null ? 0 : Math.max(0, renderer.render(guiGraphics, setting,
                x, y, width, mouseX, mouseY, alpha, scale));
    }

    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        this.clickedSetting = setting;
        SettingRenderer renderer = findRenderer(setting);
        return renderer != null && renderer.onClick(setting, x, y, width,
                mouseX, mouseY, button, scale);
    }

    /** Returns and clears the setting row hit by the latest click dispatch. */
    public Setting<?> consumeClickedSetting() {
        Setting<?> result = this.clickedSetting;
        this.clickedSetting = null;
        return result;
    }

    public int getHeight(Setting<?> setting, float scale) {
        SettingRenderer renderer = findRenderer(setting);
        return renderer == null ? 0 : Math.max(0, renderer.getHeight(setting, scale));
    }

    public int getHeightForScroll(Setting<?> setting, float scale) {
        return getHeight(setting, scale);
    }

    public void onMouseMove(Setting<?> setting, double mouseX, double mouseY) {
        SettingRenderer renderer = findRenderer(setting);
        if (renderer != null) {
            renderer.onMouseMove(mouseX, mouseY);
        }
    }

    public void onMouseRelease(Setting<?> setting, double mouseX, double mouseY, int button) {
        SettingRenderer renderer = findRenderer(setting);
        if (renderer != null) {
            renderer.onMouseRelease(mouseX, mouseY, button);
        }
    }
}
