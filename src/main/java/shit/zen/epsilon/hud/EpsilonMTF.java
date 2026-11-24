package shit.zen.epsilon.hud;

import com.mojang.blaze3d.platform.NativeImage;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.renderer.texture.DynamicTexture;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlyphMetrics;
import shit.zen.render.Paint;
import shit.zen.render.Rectangle;
import shit.zen.render.Texture;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's MTF HUD element: a rotating fishcake emoji tinted by a color setting.
 *
 * <p>Epsilon's {@code SystemEmojiAtlas}/{@code LuminTexture} GPU atlas does not exist in 1.20.1.
 * The glyph is rasterized once from the platform emoji font into a {@link DynamicTexture} and drawn
 * through {@link DrawContext} with the pose stack rotation used for every other 1.20.1 HUD element.
 */
public class EpsilonMTF extends HudElement {

    public static EpsilonMTF INSTANCE;

    private static final String FISHCAKE = "\uD83C\uDF65";
    private static final int CELL_SIZE = 128;
    private static final int FONT_SIZE = 96;

    private final NumberSetting size = new NumberSetting("Size", 32.0, 12.0, 96.0, 1.0);
    private final NumberSetting speed = new NumberSetting("Speed", 160.0, -720.0, 720.0, 5.0);
    private final ColorSetting color = new ColorSetting("Color", new Color(255, 255, 255, 255));

    private final Paint texturePaint = new Paint();
    private Texture emojiTexture;
    private DynamicTexture emojiDynamicTexture;
    private boolean emojiColorUnavailable;
    private float fallbackFontSize = -1.0f;
    private FontRenderer fallbackFont;

    public EpsilonMTF() {
        super("MTF");
        INSTANCE = this;
        setWidth(36.0f);
        setHeight(36.0f);
        // Source HudModule uses setDefaultEnabled(true); without a saved config a HUD must still render.
        setEnabled(true);
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (this.emojiDynamicTexture != null) {
            // DynamicTexture owns the NativeImage passed to its constructor.
            this.emojiDynamicTexture.close();
            this.emojiDynamicTexture = null;
        }
        this.emojiTexture = null;
        this.emojiColorUnavailable = false;
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
    }

    public void onSettings() {
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc.player == null || mc.level == null || event.drawContext() == null) {
            return;
        }

        // Source HudModule keeps a fixed 36x36 hit box; the Size setting only scales the glyph.
        float boxSize = Math.max(0.0f, size.getValue().floatValue());
        if (boxSize <= 0.0f) {
            return;
        }

        Texture texture = getEmojiTexture();
        float originX = x + getWidth() * 0.5f;
        float originY = y + getHeight() * 0.5f;
        // Epsilon: currentTimeMillis / 1000F * speed. Double math keeps the degrees smooth;
        // the modulo only removes whole turns (360 degrees) and never changes the angle.
        float rotation = (float) ((System.currentTimeMillis() / 1000.0
                * speed.getValue().doubleValue()) % 360.0);
        DrawContext drawContext = event.drawContext();
        texturePaint.setColor(color.getValue().getRGB());
        drawContext.save();
        try {
            drawContext.translate(originX, originY);
            drawContext.rotate(rotation);
            if (texture != null) {
                drawContext.translate(-boxSize / 2.0f, -boxSize / 2.0f);
                drawContext.drawTexture(
                        texture,
                        Rectangle.ofXYWH(0.0f, 0.0f, CELL_SIZE, CELL_SIZE),
                        Rectangle.ofXYWH(0.0f, 0.0f, boxSize, boxSize),
                        texturePaint
                );
            } else {
                if (this.fallbackFontSize != boxSize) {
                    this.fallbackFont = FontPresets.epsilonIcons(boxSize);
                    this.fallbackFontSize = boxSize;
                }
                GlyphMetrics metrics = this.fallbackFont.getMetrics();
                drawContext.drawString(FISHCAKE, -this.fallbackFont.getWidth(FISHCAKE) / 2.0f,
                        -(metrics.ascent() + metrics.descent()) / 2.0f, this.fallbackFont, texturePaint);
            }
        } finally {
            drawContext.restore();
        }
    }

    private Texture getEmojiTexture() {
        if (this.emojiTexture != null) {
            return this.emojiTexture;
        }

        if (this.emojiColorUnavailable) {
            return null;
        }

        Path fontPath = emojiFontPath();
        Font emojiFont = loadEmojiFont(fontPath);
        ColorGlyphFont colorGlyphFont = loadColorGlyphFont(fontPath);

        BufferedImage glyphImage = new BufferedImage(CELL_SIZE, CELL_SIZE, BufferedImage.TYPE_INT_ARGB);
        boolean colored;
        Graphics2D graphics = glyphImage.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            graphics.setFont(emojiFont);

            FontRenderContext fontContext = graphics.getFontRenderContext();
            GlyphVector glyphVector = emojiFont.createGlyphVector(fontContext, FISHCAKE);
            Rectangle2D bounds = glyphVector.getVisualBounds();
            float drawX = (CELL_SIZE - (float) bounds.getWidth()) / 2.0f - (float) bounds.getX();
            float drawY = (CELL_SIZE - (float) bounds.getHeight()) / 2.0f - (float) bounds.getY();
            int glyphId = glyphVector.getNumGlyphs() > 0 ? glyphVector.getGlyphCode(0) & 0xFFFF : -1;

            colored = drawColorGlyph(graphics, emojiFont, fontContext, colorGlyphFont, glyphId, drawX, drawY);
        } finally {
            graphics.dispose();
        }
        if (!colored) {
            this.emojiColorUnavailable = true;
            // No COLR/CPAL payload: onGlRender falls back to FontPresets.epsilonIcons.
            return null;
        }

        NativeImage nativeImage = new NativeImage(CELL_SIZE, CELL_SIZE, true);
        for (int imageY = 0; imageY < CELL_SIZE; imageY++) {
            for (int imageX = 0; imageX < CELL_SIZE; imageX++) {
                // setPixelRGBA writes raw RGBA bytes (ABGR as an int); convert BufferedImage ARGB.
                int argb = glyphImage.getRGB(imageX, imageY);
                int abgr = (argb & 0xFF00FF00)
                        | ((argb & 0xFF) << 16)
                        | ((argb >>> 16) & 0xFF);
                nativeImage.setPixelRGBA(imageX, imageY, abgr);
            }
        }

        this.emojiDynamicTexture = new DynamicTexture(nativeImage);
        this.emojiDynamicTexture.setFilter(true, false);
        this.emojiTexture = new Texture(this.emojiDynamicTexture.getId(), CELL_SIZE, CELL_SIZE);
        return this.emojiTexture;
    }

    private static Font loadEmojiFont(Path fontPath) {
        if (Files.isRegularFile(fontPath)) {
            try {
                return Font.createFont(Font.TRUETYPE_FONT, fontPath.toFile()).deriveFont(Font.PLAIN, FONT_SIZE);
            } catch (IOException | FontFormatException exception) {
                logger.warn("MTF: could not load emoji font {}", fontPath, exception);
            }
        }
        return new Font(emojiFamily(), Font.PLAIN, FONT_SIZE);
    }

    private static boolean drawColorGlyph(Graphics2D graphics, Font font, FontRenderContext context,
                                          ColorGlyphFont colorFont, int glyphId, float x, float y) {
        if (colorFont == null || glyphId < 0) {
            return false;
        }
        ColorGlyphLayer[] layers = colorFont.layers(glyphId);
        if (layers == null || layers.length == 0) {
            return false;
        }
        boolean painted = false;
        for (ColorGlyphLayer layer : layers) {
            Color color = colorFont.color(layer.paletteIndex());
            if (color == null || color.getAlpha() == 0) {
                continue;
            }
            GlyphVector vector = font.createGlyphVector(context, new int[]{layer.glyphId()});
            graphics.setColor(color);
            graphics.drawGlyphVector(vector, x, y);
            painted = true;
        }
        return painted;
    }

    private static ColorGlyphFont loadColorGlyphFont(Path path) {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            ByteBuffer data = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.BIG_ENDIAN);
            Table colr = table(data, "COLR");
            Table cpal = table(data, "CPAL");
            if (colr == null || cpal == null) {
                return null;
            }
            Color[] colors = readCpal(data, cpal);
            Map<Integer, ColorGlyphLayer[]> layers = readColr(data, colr);
            return colors.length == 0 || layers.isEmpty() ? null : new ColorGlyphFont(layers, colors);
        } catch (RuntimeException | IOException exception) {
            logger.warn("MTF: could not read emoji color glyph tables from {}", path, exception);
            return null;
        }
    }

    private static Map<Integer, ColorGlyphLayer[]> readColr(ByteBuffer data, Table table) {
        int base = table.offset();
        int numBaseGlyphRecords = u16(data, base + 2);
        int baseGlyphRecordsOffset = i32(data, base + 4);
        int layerRecordsOffset = i32(data, base + 8);
        int numLayerRecords = u16(data, base + 12);
        Map<Integer, ColorGlyphLayer[]> result = new LinkedHashMap<>();
        for (int i = 0; i < numBaseGlyphRecords; i++) {
            int record = base + baseGlyphRecordsOffset + i * 6;
            int glyphId = u16(data, record);
            int firstLayerIndex = u16(data, record + 2);
            int numLayers = u16(data, record + 4);
            if (firstLayerIndex + numLayers > numLayerRecords) {
                continue;
            }
            ColorGlyphLayer[] layers = new ColorGlyphLayer[numLayers];
            for (int layerIndex = 0; layerIndex < numLayers; layerIndex++) {
                int layerRecord = base + layerRecordsOffset + (firstLayerIndex + layerIndex) * 4;
                layers[layerIndex] = new ColorGlyphLayer(u16(data, layerRecord), u16(data, layerRecord + 2));
            }
            result.put(glyphId, layers);
        }
        return result;
    }

    private static Color[] readCpal(ByteBuffer data, Table table) {
        int base = table.offset();
        int numPaletteEntries = u16(data, base + 2);
        int numColorRecords = u16(data, base + 6);
        int offsetFirstColorRecord = i32(data, base + 8);
        int firstPaletteIndex = u16(data, base + 12);
        int colorsToRead = Math.min(numPaletteEntries, Math.max(0, numColorRecords - firstPaletteIndex));
        Color[] colors = new Color[colorsToRead];
        for (int i = 0; i < colors.length; i++) {
            int colorRecord = base + offsetFirstColorRecord + (firstPaletteIndex + i) * 4;
            int blue = u8(data, colorRecord);
            int green = u8(data, colorRecord + 1);
            int red = u8(data, colorRecord + 2);
            int alpha = u8(data, colorRecord + 3);
            colors[i] = new Color(red, green, blue, alpha);
        }
        return colors;
    }

    private static Table table(ByteBuffer data, String tagName) {
        int numTables = u16(data, 4);
        for (int i = 0; i < numTables; i++) {
            int record = 12 + i * 16;
            if (tagName.equals(tag(data, record))) {
                return new Table(i32(data, record + 8), i32(data, record + 12));
            }
        }
        return null;
    }

    private static String tag(ByteBuffer data, int offset) {
        return String.valueOf(new char[]{
                (char) u8(data, offset),
                (char) u8(data, offset + 1),
                (char) u8(data, offset + 2),
                (char) u8(data, offset + 3)
        });
    }

    private static int u8(ByteBuffer data, int offset) {
        return data.get(offset) & 0xFF;
    }

    private static int u16(ByteBuffer data, int offset) {
        return data.getShort(offset) & 0xFFFF;
    }

    private static int i32(ByteBuffer data, int offset) {
        return data.getInt(offset);
    }

    private record ColorGlyphLayer(int glyphId, int paletteIndex) {
    }

    private record ColorGlyphFont(Map<Integer, ColorGlyphLayer[]> layers, Color[] colors) {
        private ColorGlyphLayer[] layers(int glyphId) {
            return this.layers.get(glyphId);
        }

        private Color color(int paletteIndex) {
            if (paletteIndex == 0xFFFF || paletteIndex < 0 || paletteIndex >= this.colors.length) {
                return Color.WHITE;
            }
            return this.colors[paletteIndex];
        }
    }

    private record Table(int offset, int length) {
    }

    private static Path emojiFontPath() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (osName.contains("win")) {
            String windowsDir = System.getenv("WINDIR");
            return windowsDir == null ? Path.of("C:\\Windows\\Fonts\\seguiemj.ttf") : Path.of(windowsDir, "Fonts", "seguiemj.ttf");
        }
        if (osName.contains("mac") || osName.contains("darwin")) {
            return Path.of("/System/Library/Fonts/Apple Color Emoji.ttc");
        }
        Path noto = Path.of("/usr/share/fonts/truetype/noto/NotoColorEmoji.ttf");
        return Files.isRegularFile(noto) ? noto : Path.of("/usr/share/fonts/opentype/noto/NotoColorEmoji.ttf");
    }

    private static String emojiFamily() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (osName.contains("win")) {
            return "Segoe UI Emoji";
        }
        if (osName.contains("mac") || osName.contains("darwin")) {
            return "Apple Color Emoji";
        }
        return "Noto Color Emoji";
    }
}
