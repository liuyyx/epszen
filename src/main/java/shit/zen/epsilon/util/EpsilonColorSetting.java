package shit.zen.epsilon.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.Color;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/**
 * OpenZen has no colour setting type. This adapter keeps Epsilon's colour
 * settings persistable in the normal {@link Setting} pipeline; the existing
 * click GUI simply skips setting types it does not know how to render.
 */
public final class EpsilonColorSetting extends Setting<Color> {

    public EpsilonColorSetting(String name, Color value) {
        super(name, value);
    }

    public EpsilonColorSetting(String name, Color value, SettingVisibility visibility) {
        super(name, value, visibility);
    }

    public int argb() {
        return getValue().getRGB();
    }

    @Override
    public void save(JsonObject jsonObject) {
        jsonObject.addProperty(getName(), argb());
    }

    @Override
    public void load(JsonElement jsonElement) {
        setValue(new Color(jsonElement.getAsInt(), true));
    }
}
