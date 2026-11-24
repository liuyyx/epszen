package shit.zen.settings.impl;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/** 按钮设置：value 是点击时执行的动作，本身没有可持久化状态。 */
public class ButtonSetting extends Setting<Runnable> {
    public ButtonSetting(String name, Runnable action) {
        this(name, action, () -> true);
    }

    public ButtonSetting(String name, Runnable action, SettingVisibility visibility) {
        super(name, action, visibility == null ? () -> true : visibility);
    }

    /** GUI 点击按钮时调用；空动作（null）直接忽略。 */
    public void click() {
        Runnable action = getValue();
        if (action != null) {
            action.run();
        }
    }

    public ButtonSetting withVisibility(SettingVisibility visibility) {
        setVisibility(visibility == null ? () -> true : visibility);
        return this;
    }

    @Override
    public void save(JsonObject json) {
        // 动作是代码而非配置数据，没有可写回的值。
    }

    @Override
    public void load(JsonElement element) {
        // 动作由构造时注入，配置文件不提供可反序列化的 Runnable。
    }
}
