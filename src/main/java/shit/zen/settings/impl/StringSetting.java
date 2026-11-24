package shit.zen.settings.impl;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/**
 * 单行字符串设置。值在写入配置前统一经过 {@link #normalize(String)}：
 * 去掉不可打印控制字符（values.cfg 是逐行格式，换行/回车会破坏配置），并限制到
 * {@link #MAX_LENGTH} 个字符，与 Epsilon 26.2 的 StringSettingRow/StringWidget 一致。
 *
 * <p>文本输入控件使用 {@link #preview(String)} 做逐字符实时预览，用 {@link #commit(String)}
 * 或 {@link #commit()} 结束编辑；{@link #cancelPreview()} 放弃预览并回到上次提交值。</p>
 */
public class StringSetting extends Setting<String> {
    public static final int MAX_LENGTH = 256;

    private String preview;
    private boolean previewing;
    private String committed;

    public StringSetting(String name, String value) {
        this(name, value, () -> true);
    }

    public StringSetting(String name, String value, SettingVisibility visibility) {
        super(name, normalize(value), visibility == null ? () -> true : visibility);
        this.committed = getValue();
    }

    /** 实时预览：与源 GUI 一致，预览期间也写入 value，但保留可取消的预览缓冲。 */
    public void preview(String text) {
        this.preview = normalize(text);
        this.previewing = true;
        super.setValue(this.preview);
    }

    /** 结束编辑并提交给定文本。 */
    public void commit(String text) {
        this.preview = null;
        this.previewing = false;
        setValue(text);
    }

    /** 结束编辑并提交当前预览文本（未处于预览状态时提交当前值）。 */
    public void commit() {
        commit(this.previewing ? this.preview : getValue());
    }

    /** 放弃预览，回到最近一次显式提交/外部 setValue 的值。 */
    public void cancelPreview() {
        this.preview = null;
        this.previewing = false;
        if (!this.committed.equals(getValue())) {
            super.setValue(this.committed);
        }
    }

    public String getPreview() {
        return this.previewing ? this.preview : getValue();
    }

    public boolean isPreviewing() {
        return this.previewing;
    }

    public StringSetting withVisibility(SettingVisibility visibility) {
        setVisibility(visibility == null ? () -> true : visibility);
        return this;
    }

    /** null 视为空串；过滤控制字符后按 UTF-16 长度截断到 {@link #MAX_LENGTH}。 */
    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(value.length());
        value.codePoints().forEach(codePoint -> {
            if (codePoint >= 32 && codePoint != 127) {
                builder.appendCodePoint(codePoint);
            }
        });
        String cleaned = builder.toString();
        return cleaned.length() > MAX_LENGTH ? cleaned.substring(0, MAX_LENGTH) : cleaned;
    }

    @Override
    public void setValue(String value) {
        String normalized = normalize(value);
        this.preview = null;
        this.previewing = false;
        this.committed = normalized;
        super.setValue(normalized);
    }

    @Override
    public void save(JsonObject json) {
        json.addProperty(getName(), getValue());
    }

    @Override
    public void load(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return;
        }
        setValue(element.getAsString());
    }
}
