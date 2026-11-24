package shit.zen.render;

import com.mojang.logging.LogUtils;
import java.awt.Font;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import shit.zen.utils.misc.Assets;

public final class Fonts {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, FontRenderer> fontRendererCache = new HashMap<>();
    private static final Map<String, CustomFont> customFontCache = new HashMap<>();
    private static final Map<String, Font> awtFontCache = new HashMap<>();

    public static FontRenderer getRenderer(String name, float size, FontFormat format) {
        String key = cacheKey(name, size);
        return fontRendererCache.computeIfAbsent(key, k -> new FontRenderer(name, size));
    }

    public static FontRenderer getRenderer(String name, float size) {
        return getRenderer(name, size, detectFormat(name));
    }

    public static FontRenderer getRenderer(ResourceLocation location, float size, FontFormat format) {
        String key = cacheKey(location, size);
        return fontRendererCache.computeIfAbsent(key, k -> new FontRenderer(getCustomFont(location, size), size));
    }

    public static FontRenderer getRenderer(ResourceLocation location, float size) {
        return getRenderer(location, size, detectFormat(location.getPath()));
    }

    public static synchronized CustomFont getCustomFont(String name, float size) {
        String key = cacheKey(name, size);
        CustomFont customFont = customFontCache.get(key);
        if (customFont != null) {
            return customFont;
        }
        try {
            Font font = awtFontCache.computeIfAbsent(cacheKey(name), k -> loadAwtFont(name));
            customFont = createCustomFont(font, size, key);
            if (customFont != null) {
                customFontCache.put(key, customFont);
            }
            return customFont;
        } catch (Exception exception) {
            LOGGER.error("Failed to prepare font {} at size {}", key, size, exception);
            return null;
        }
    }

    public static synchronized CustomFont getCustomFont(ResourceLocation location, float size) {
        String key = cacheKey(location, size);
        CustomFont customFont = customFontCache.get(key);
        if (customFont != null) {
            return customFont;
        }
        try {
            Font font = awtFontCache.computeIfAbsent(cacheKey(location), k -> loadAwtFont(location));
            customFont = createCustomFont(font, size, key);
            if (customFont != null) {
                customFontCache.put(key, customFont);
            }
            return customFont;
        } catch (Exception exception) {
            LOGGER.error("Failed to prepare font {} at size {}", key, size, exception);
            return null;
        }
    }

    private static Font loadAwtFont(String name) {
        String classpath = "/assets/zen/fonts/" + name;
        try (InputStream stream = Assets.open(classpath)) {
            if (stream == null) {
                LOGGER.error("Font resource not found: {}", classpath);
                return null;
            }
            return Font.createFont(Font.TRUETYPE_FONT, stream);
        } catch (Exception exception) {
            LOGGER.error("Failed to load font resource: {}", classpath, exception);
            return null;
        }
    }

    private static Font loadAwtFont(ResourceLocation location) {
        String classpath = "/assets/" + location.getNamespace() + "/" + location.getPath();
        try (InputStream stream = Assets.open(classpath)) {
            if (stream == null) {
                LOGGER.error("Font resource not found: {}", classpath);
                return null;
            }
            return Font.createFont(Font.TRUETYPE_FONT, stream);
        } catch (Exception exception) {
            LOGGER.error("Failed to load font resource: {}", classpath, exception);
            return null;
        }
    }

    private static CustomFont createCustomFont(Font font, float size, String key) {
        if (font == null) {
            LOGGER.error("Font {} is unavailable; falling back to the system sans-serif font", key);
            font = Font.getFont(Font.SANS_SERIF);
            if (font == null) {
                font = new Font(Font.DIALOG, Font.PLAIN, 1);
            }
        }
        float awtSize = size / 2.0f;
        return new CustomFont(font.deriveFont(0, awtSize), awtSize);
    }

    private static String cacheKey(String name) {
        return "name:" + name;
    }

    private static String cacheKey(String name, float size) {
        return cacheKey(name) + "-" + size;
    }

    private static String cacheKey(ResourceLocation location) {
        return "location:" + location.getNamespace() + ":" + location.getPath();
    }

    private static String cacheKey(ResourceLocation location, float size) {
        return cacheKey(location) + "-" + size;
    }

    private static FontFormat detectFormat(String name) {
        int dotIndex = name.lastIndexOf(46);
        if (dotIndex < 0) {
            return FontFormat.UNKNOWN;
        }
        return FontFormat.fromExtension(name.substring(dotIndex + 1));
    }
}
