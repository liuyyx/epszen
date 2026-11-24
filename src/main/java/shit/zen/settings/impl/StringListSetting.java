package shit.zen.settings.impl;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/** 字符串集合设置：过滤 null、按插入顺序去重，与 Epsilon 26.2 StringListSetting 一致。 */
public class StringListSetting extends Setting<List<String>> {
    private final List<String> defaultValue;

    public StringListSetting(String name, List<String> defaults) {
        this(name, defaults, () -> true);
    }

    public StringListSetting(String name, List<String> defaults, SettingVisibility visibility) {
        super(name, new ArrayList<>(), visibility == null ? () -> true : visibility);
        this.defaultValue = normalize(defaults);
        super.setValue(new ArrayList<>(this.defaultValue));
    }

    public StringListSetting(String name, String... defaults) {
        this(name, Arrays.asList(defaults));
    }

    public static List<String> normalize(Collection<String> source) {
        List<String> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (String entry : source) {
            if (entry != null && !result.contains(entry)) {
                result.add(entry);
            }
        }
        return result;
    }

    @Override
    public void setValue(List<String> value) {
        super.setValue(normalize(value));
    }

    public void reset() {
        setValue(new ArrayList<>(this.defaultValue));
    }

    public boolean contains(String entry) {
        return getValue().contains(entry);
    }

    public void add(String entry) {
        if (entry == null || contains(entry)) {
            return;
        }
        List<String> next = new ArrayList<>(getValue());
        next.add(entry);
        setValue(next);
    }

    public void addAll(Collection<String> entries) {
        List<String> next = new ArrayList<>(getValue());
        next.addAll(normalize(entries));
        setValue(next);
    }

    public void remove(String entry) {
        if (!contains(entry)) {
            return;
        }
        List<String> next = new ArrayList<>(getValue());
        next.remove(entry);
        setValue(next);
    }

    public void toggle(String entry) {
        if (contains(entry)) {
            remove(entry);
        } else {
            add(entry);
        }
    }

    public String get(int index) {
        return getValue().get(index);
    }

    public int size() {
        return getValue().size();
    }

    public boolean isEmpty() {
        return getValue().isEmpty();
    }

    public StringListSetting withVisibility(SettingVisibility visibility) {
        setVisibility(visibility == null ? () -> true : visibility);
        return this;
    }

    @Override
    public void save(JsonObject json) {
        JsonArray array = new JsonArray();
        for (String entry : getValue()) {
            array.add(entry);
        }
        json.add(getName(), array);
    }

    @Override
    public void load(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return;
        }
        List<String> entries = new ArrayList<>();
        for (JsonElement entry : element.getAsJsonArray()) {
            if (entry != null && entry.isJsonPrimitive()) {
                entries.add(entry.getAsString());
            }
        }
        setValue(entries);
    }
}
