package shit.zen.settings.impl;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import shit.zen.settings.Setting;
import shit.zen.settings.SettingVisibility;

/** 注册表条目集合设置：以资源 ID 形式持久化，加载时按 1.20.1 注册表还原为对象。 */
public class RegistryListSetting<T> extends Setting<List<T>> {
    public enum Type {
        BLOCK,
        ITEM,
        ENTITY_TYPE,
        SOUND_EVENT,
        ENCHANTMENT;

        @SuppressWarnings("unchecked")
        public <E> Registry<E> registry() {
            return (Registry<E>) (Object) switch (this) {
                case BLOCK -> BuiltInRegistries.BLOCK;
                case ITEM -> BuiltInRegistries.ITEM;
                case ENTITY_TYPE -> BuiltInRegistries.ENTITY_TYPE;
                case SOUND_EVENT -> BuiltInRegistries.SOUND_EVENT;
                case ENCHANTMENT -> BuiltInRegistries.ENCHANTMENT;
            };
        }

        @SuppressWarnings("unchecked")
        public <E> Predicate<E> defaultFilter() {
            return (Predicate<E>) (Object) switch (this) {
                case BLOCK -> (Predicate<Block>) block -> block != null && block != Blocks.AIR;
                case ITEM -> (Predicate<Item>) item -> item != null && item != Items.AIR;
                case ENTITY_TYPE -> (Predicate<EntityType<?>>) Objects::nonNull;
                case SOUND_EVENT -> (Predicate<SoundEvent>) Objects::nonNull;
                case ENCHANTMENT -> (Predicate<Enchantment>) Objects::nonNull;
            };
        }
    }

    private final Type registryType;
    private final Registry<T> registry;
    private final Predicate<T> filter;
    private final List<T> defaultValue;

    public RegistryListSetting(String name, Collection<T> defaults, Type registryType) {
        this(name, defaults, registryType, null, () -> true);
    }

    public RegistryListSetting(String name, Collection<T> defaults, Type registryType, Predicate<T> filter) {
        this(name, defaults, registryType, filter, () -> true);
    }

    public RegistryListSetting(String name, Collection<T> defaults, Type registryType,
                               Predicate<T> filter, SettingVisibility visibility) {
        super(name, new ArrayList<>(), visibility == null ? () -> true : visibility);
        this.registryType = Objects.requireNonNull(registryType, "registryType");
        this.registry = registryType.registry();
        this.filter = filter == null ? registryType.defaultFilter() : filter;
        this.defaultValue = normalize(defaults);
        super.setValue(new ArrayList<>(this.defaultValue));
    }

    @Override
    public void setValue(List<T> value) {
        super.setValue(normalize(value));
    }

    public void reset() {
        setValue(new ArrayList<>(this.defaultValue));
    }

    public boolean contains(T entry) {
        return getValue().contains(entry);
    }

    public void add(T entry) {
        if (!canUse(entry) || contains(entry)) {
            return;
        }
        List<T> next = new ArrayList<>(getValue());
        next.add(entry);
        setValue(next);
    }

    public void remove(T entry) {
        if (!contains(entry)) {
            return;
        }
        List<T> next = new ArrayList<>(getValue());
        next.remove(entry);
        setValue(next);
    }

    public void toggle(T entry) {
        if (contains(entry)) {
            remove(entry);
        } else {
            add(entry);
        }
    }

    public T get(int index) {
        return getValue().get(index);
    }

    public int size() {
        return getValue().size();
    }

    public boolean isEmpty() {
        return getValue().isEmpty();
    }

    /** 把当前条目的资源 ID 取出（用于保存/渲染）。 */
    public String toId(T entry) {
        if (entry == null) {
            return null;
        }
        ResourceLocation key = this.registry.getKey(entry);
        return key == null ? null : key.toString();
    }

    /** 把资源 ID 还原为注册表对象；无效 ID 返回 null。 */
    public T fromId(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) {
            return null;
        }
        return this.registry.getOptional(key).orElse(null);
    }

    public List<String> getIds() {
        List<String> ids = new ArrayList<>();
        for (T entry : getValue()) {
            String id = toId(entry);
            if (id != null && !id.isBlank()) {
                ids.add(id);
            }
        }
        return ids;
    }

    public void setIds(Collection<String> ids) {
        List<T> entries = new ArrayList<>();
        if (ids != null) {
            for (String id : ids) {
                T entry = fromId(id);
                if (canUse(entry) && !entries.contains(entry)) {
                    entries.add(entry);
                }
            }
        }
        setValue(entries);
    }

    public Type getRegistryType() {
        return this.registryType;
    }

    public Registry<T> getRegistry() {
        return this.registry;
    }

    public Predicate<T> getFilter() {
        return this.filter;
    }

    public RegistryListSetting<T> withVisibility(SettingVisibility visibility) {
        setVisibility(visibility == null ? () -> true : visibility);
        return this;
    }

    private List<T> normalize(Collection<T> source) {
        List<T> result = new ArrayList<>();
        if (source == null) {
            return result;
        }
        for (T entry : source) {
            if (canUse(entry) && !result.contains(entry)) {
                result.add(entry);
            }
        }
        return result;
    }

    private boolean canUse(T entry) {
        return entry != null && (this.filter == null || this.filter.test(entry));
    }

    @Override
    public void save(JsonObject json) {
        JsonArray array = new JsonArray();
        for (String id : getIds()) {
            array.add(id);
        }
        json.add(getName(), array);
    }

    @Override
    public void load(JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return;
        }
        List<String> ids = new ArrayList<>();
        for (JsonElement entry : element.getAsJsonArray()) {
            if (entry != null && entry.isJsonPrimitive()) {
                ids.add(entry.getAsString());
            }
        }
        setIds(ids);
    }
}
