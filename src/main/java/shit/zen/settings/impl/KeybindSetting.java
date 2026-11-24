package shit.zen.settings.impl;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/**
 * 键位设置。编码与 Epsilon 26.2 KeybindUtils 一致：
 * GLFW_KEY_UNKNOWN (-1) 表示未绑定，GLFW 键盘键码原样保存，GLFW 鼠标按钮号以
 * {@code MOUSE_OFFSET - button}（即 -2 - button）编码为负值。
 */
public class KeybindSetting extends Setting<Integer> {
    public static final int NONE = GLFW.GLFW_KEY_UNKNOWN;
    public static final int MOUSE_OFFSET = -2;

    public KeybindSetting(String name, int defaultKey) {
        this(name, defaultKey, () -> true);
    }

    public KeybindSetting(String name, int defaultKey, SettingVisibility visibility) {
        super(name, normalize(defaultKey), visibility == null ? () -> true : visibility);
    }

    public static boolean isMouseButton(int keyBind) {
        return keyBind <= MOUSE_OFFSET;
    }

    public static int encodeMouseButton(int button) {
        return MOUSE_OFFSET - button;
    }

    public static int decodeMouseButton(int keyBind) {
        return MOUSE_OFFSET - keyBind;
    }

    /** 把 GLFW 键位编码格式化为本地化显示名；未绑定返回 "None"。 */
    public static String format(int keyBind) {
        int normalized = normalize(keyBind);
        if (normalized == NONE) {
            return "None";
        }
        if (isMouseButton(normalized)) {
            return InputConstants.Type.MOUSE.getOrCreate(decodeMouseButton(normalized))
                    .getDisplayName().getString();
        }
        return InputConstants.Type.KEYSYM.getOrCreate(normalized).getDisplayName().getString();
    }

    /** 未知/越界值退化为 NONE，避免坏配置生成无法显示的键帽。 */
    public static int normalize(int keyBind) {
        if (keyBind == NONE) {
            return NONE;
        }
        if (keyBind >= 0 && keyBind <= GLFW.GLFW_KEY_LAST) {
            return keyBind;
        }
        if (isMouseButton(keyBind)) {
            int button = decodeMouseButton(keyBind);
            if (button >= 0 && button <= GLFW.GLFW_MOUSE_BUTTON_LAST) {
                return keyBind;
            }
        }
        return NONE;
    }

    public int intValue() {
        Integer value = getValue();
        return value == null ? NONE : value;
    }

    public boolean isBound() {
        return intValue() != NONE;
    }

    public String format() {
        return format(intValue());
    }

    public KeybindSetting withVisibility(SettingVisibility visibility) {
        setVisibility(visibility == null ? () -> true : visibility);
        return this;
    }

    public void setValue(int keyBind) {
        super.setValue(normalize(keyBind));
    }

    @Override
    public void setValue(Integer keyBind) {
        setValue(keyBind == null ? NONE : keyBind.intValue());
    }

    @Override
    public void save(JsonObject json) {
        json.addProperty(getName(), intValue());
    }

    @Override
    public void load(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return;
        }
        setValue(element.getAsInt());
    }
}
