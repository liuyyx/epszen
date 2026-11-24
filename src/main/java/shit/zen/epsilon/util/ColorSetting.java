package shit.zen.epsilon.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.Color;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/**
 * Small adapter for Epsilon's color settings. OpenZen only ships Boolean/Number/Mode/MultiSelect
 * settings, so the packed ARGB value is stored as a {@link Color} and serialized as an int.
 */
public final class ColorSetting extends Setting<Color> {

    public ColorSetting(String name, Color color) {
        super(name, color);
    }

    public ColorSetting(String name, Color color, SettingVisibility visibility) {
        super(name, color, visibility);
    }

    @Override
    public void save(JsonObject jsonObject) {
        jsonObject.addProperty(this.getName(), this.getValue().getRGB());
    }

    @Override
    public void load(JsonElement jsonElement) {
        this.setValue(new Color(jsonElement.getAsInt(), true));
    }
}
