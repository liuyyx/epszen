package shit.zen.epsilon.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.Logger;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Lightweight bridge from Epsilon's shipped i18n files to the ported GUI/HUD labels.
 *
 * <p>The JSON files under {@code assets/epsilon/i18n} are nested objects; they are parsed once per
 * selected Minecraft language into a flat dotted-key map. Lookups are plain map reads, so they are
 * safe to use from render code. A language switch is detected on the next lookup and reloads the
 * table. If the selected language cannot be loaded, {@code en_us} is tried; if that fails too the
 * caller's fallback text is used. Every failure is logged rather than silently swallowed.</p>
 */
public final class EpsilonI18n {

    private static final Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(EpsilonI18n.class);
    private static final String DEFAULT_LANGUAGE = "en_us";
    private static final String RESOURCE_ROOT = "/assets/epsilon/i18n/";
    private static final String JSON_SUFFIX = ".json";

    private static final List<String> SUPPORTED_LANGUAGES = List.of("en_us", "zh_cn");

    private static volatile TranslationTable current = new TranslationTable("", Map.of());
    private static volatile String languageOverride;

    private EpsilonI18n() {
    }

    /** Languages shipped under {@code assets/epsilon/i18n}, in cycle order. */
    public static List<String> supportedLanguages() {
        return SUPPORTED_LANGUAGES;
    }

    /** Source-style display label for a bundled language code. */
    public static String languageLabel(String language) {
        if ("en_us".equals(language)) {
            return "English";
        }
        if ("zh_cn".equals(language)) {
            return "Chinese Simplified";
        }
        return language == null ? "" : language;
    }

    /** Language currently used for lookups: the override when set, otherwise Minecraft's. */
    public static String currentLanguage() {
        String override = languageOverride;
        return override == null ? selectedLanguage() : override;
    }

    /**
     * Selects a bundled language, or restores Minecraft's language when {@code null}.
     * Unknown codes are ignored; successful calls reload the table immediately.
     */
    public static void setLanguage(String language) {
        if (language != null && !SUPPORTED_LANGUAGES.contains(language)) {
            LOGGER.warn("Unsupported Epsilon i18n language: {}", language);
            return;
        }
        synchronized (EpsilonI18n.class) {
            languageOverride = language;
            current = new TranslationTable("", Map.of());
        }
        table();
    }

    /** Forces a re-read of the selected language resource, e.g. after a config reload. */
    public static void reload() {
        synchronized (EpsilonI18n.class) {
            current = new TranslationTable("", Map.of());
        }
        table();
    }

    public static String get(String key, String fallback) {
        if (key == null || key.isEmpty()) {
            return fallback;
        }
        String value = table().values().get(key);
        return value != null ? value : fallback;
    }

    /**
     * Returns the localized module name from {@code epsilon.modules.<normalized name>._value},
     * falling back to the module's registered name.
     */
    public static String moduleName(Module module) {
        if (module == null) {
            return "";
        }
        String name = module.getName();
        if (name == null || name.isEmpty()) {
            return "";
        }
        String key = "epsilon.modules." + normalize(name);
        String localized = get(key + "._value", null);
        return localized != null ? localized : get(key, name);
    }

    /** Returns the localized category label, falling back to the enum's display name. */
    public static String categoryName(Category category) {
        if (category == null) {
            return "";
        }
        String fallback = category.displayName != null ? category.displayName : category.name();
        return get("epsilon.categories." + normalize(fallback), fallback);
    }

    private static TranslationTable table() {
        String language = currentLanguage();
        TranslationTable snapshot = current;
        if (snapshot.language().equals(language)) {
            return snapshot;
        }
        synchronized (EpsilonI18n.class) {
            snapshot = current;
            if (snapshot.language().equals(language)) {
                return snapshot;
            }
            Map<String, String> values = load(language);
            if (values == null) {
                values = load(DEFAULT_LANGUAGE);
            }
            if (values == null) {
                values = Map.of();
            }
            snapshot = new TranslationTable(language, values);
            current = snapshot;
            return snapshot;
        }
    }

    private static String selectedLanguage() {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                if (minecraft.getLanguageManager() != null) {
                    String selected = minecraft.getLanguageManager().getSelected();
                    if (selected != null && !selected.isEmpty()) {
                        return selected;
                    }
                }
                if (minecraft.options != null && minecraft.options.languageCode != null) {
                    return minecraft.options.languageCode;
                }
            }
        } catch (RuntimeException | LinkageError error) {
            LOGGER.warn("Unable to query the Minecraft language; using {}", DEFAULT_LANGUAGE, error);
        }
        return DEFAULT_LANGUAGE;
    }

    private static Map<String, String> load(String language) {
        String path = RESOURCE_ROOT + sanitize(language) + JSON_SUFFIX;
        try (InputStream stream = EpsilonI18n.class.getResourceAsStream(path)) {
            if (stream == null) {
                LOGGER.warn("Epsilon i18n resource is missing: {}", path);
                return null;
            }
            JsonElement root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            Map<String, String> flat = new HashMap<>();
            flatten("", root, flat);
            LOGGER.debug("Loaded Epsilon i18n resource: {} ({} entries)", path, flat.size());
            return Map.copyOf(flat);
        } catch (Exception error) {
            LOGGER.warn("Failed to parse Epsilon i18n resource: {}", path, error);
            return null;
        }
    }

    private static void flatten(String prefix, JsonElement element, Map<String, String> out) {
        if (element == null || element.isJsonNull()) {
            return;
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
                flatten(key, entry.getValue(), out);
            }
        } else if (element.isJsonPrimitive()) {
            out.put(prefix, element.getAsString());
        }
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
    }

    /** Restricts the language code to a flat resource file name. */
    private static String sanitize(String language) {
        if (language == null || language.isEmpty()) {
            return DEFAULT_LANGUAGE;
        }
        StringBuilder builder = new StringBuilder(language.length());
        for (int index = 0; index < language.length(); index++) {
            char character = language.charAt(index);
            boolean allowed = character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9'
                    || character == '_' || character == '-';
            builder.append(allowed ? character : '_');
        }
        return builder.toString();
    }

    private record TranslationTable(String language, Map<String, String> values) {
    }
}
