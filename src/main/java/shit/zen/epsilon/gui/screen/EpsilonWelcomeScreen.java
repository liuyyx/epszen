package shit.zen.epsilon.gui.screen;

import java.awt.Color;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.utils.render.RenderUtil;

/**
 * 1.20.1 port of Epsilon's {@code WelcomeScreen}.
 *
 * <p>The 26.2 renderer ({@code GuiGraphicsExtractor}) and i18n/config singletons do not exist here,
 * so the bilingual first-run card is drawn with {@link GuiGraphics}, OpenZen's {@link RenderUtil}
 * and the shared {@link EpsilonGuiTheme} palette. The visual language follows the client's main
 * menu: dark blue-violet gradient, Cinzel branding, hairline accents and a purple primary action.
 * No illustration or background texture is used. The source's bilingual strings are kept
 * verbatim; the language cycle button was dropped because the port has no i18n backend.</p>
 */
public final class EpsilonWelcomeScreen extends Screen {

    private static final Logger LOGGER = LogManager.getLogger(EpsilonWelcomeScreen.class);

    private static final String TITLE = "欢迎使用 Epsilon / Welcome to Epsilon";
    private static final String NOTICE = "本客户端为免费项目，别买！/ This client is FURRY, don't buy.";
    private static final String WEBSITE_PREFIX_ZH = "官网: ";
    private static final String WEBSITE_PREFIX_EN = "Official website: ";
    private static final String WEBSITE_LABEL = "https://sofurry.me/";
    private static final String WEBSITE_URL = "https://sofurry.me/";
    private static final String CONTINUE = "继续 / Continue";
    private static final String DONT_SHOW_AGAIN = "下次不再显示 / Do not show again";
    private static final String OPEN_WEBSITE = "打开官网 / Open Website";

    private static final String BRAND = "EPSILON";
    private static final String VERSION = "26.2 PORT / FORGE 1.20.1";

    private static final FontRenderer BRAND_FONT = FontPresets.epsilonCinzel(16.0f);
    private static final FontRenderer VERSION_FONT = FontPresets.epsilonDefault(9.0f);
    private static final FontRenderer TITLE_FONT = FontPresets.epsilonDefault(16.0f);
    private static final FontRenderer BODY_FONT = FontPresets.epsilonDefault(12.0f);
    private static final FontRenderer BUTTON_FONT = FontPresets.epsilonDefault(12.0f);
    private static final FontRenderer INDEX_FONT = FontPresets.epsilonDefault(10.0f);

    private static final List<String> BODY_LINES = List.of(
            NOTICE,
            WEBSITE_PREFIX_ZH + WEBSITE_LABEL,
            WEBSITE_PREFIX_EN + WEBSITE_LABEL
    );

    public static final EpsilonWelcomeScreen INSTANCE = new EpsilonWelcomeScreen();

    private static final int CARD_MARGIN = 16;
    private static final int CARD_PADDING = 28;
    private static final int CARD_TOP_PADDING = 24;
    private static final int CARD_BOTTOM_PADDING = 20;
    private static final int BRAND_GAP = 6;
    private static final int VERSION_GAP = 12;
    private static final int DIVIDER_GAP = 14;
    private static final int TITLE_GAP = 8;
    private static final int BODY_BLOCK_GAP = 6;
    private static final int BUTTON_TOP_GAP = 14;
    private static final int BUTTON_HEIGHT = 26;
    private static final int BUTTON_GAP = 8;
    private static final int BUTTON_COUNT = 3;
    private static final int BUTTON_BLOCK_HEIGHT = BUTTON_HEIGHT * BUTTON_COUNT
            + BUTTON_GAP * (BUTTON_COUNT - 1);
    private static final int BUTTON_INSET = 14;
    private static final float BUTTON_RADIUS = 8.0f;
    private static final float BRAND_SCALE = 2.7f;
    private static final long FADE_DURATION_MS = 300L;

    private static final int BACKGROUND_TOP = 0xFF0E142D;
    private static final int BACKGROUND_MIDDLE = 0xFF070A19;
    private static final int BACKGROUND_BOTTOM = 0xFF040712;
    private static final int BACKGROUND_GLOW = 0x33120E28;

    /** MD3 on-primary-container token, absent from the shared palette class. */
    private static final Color ON_PRIMARY_CONTAINER = new Color(234, 221, 255);
    private static final Color PRIMARY_HOVER = new Color(104, 78, 170, 244);

    private static final Path PREFERENCES_FILE = Path.of(ZenClient.configDir, "epsilon-welcome.properties");
    private static final String SHOW_WELCOME_KEY = "showWelcome";

    private long openedAtMs;

    private EpsilonWelcomeScreen() {
        super(Component.literal(TITLE));
    }

    /**
     * Whether the first-run card should be shown. Integration code can call this before
     * redirecting the title screen; the value is backed by a small config file so that
     * "do not show again" survives a client restart.
     */
    public static boolean shouldShow() {
        return !Boolean.FALSE.toString().equals(loadPreferences().getProperty(SHOW_WELCOME_KEY, Boolean.TRUE.toString()));
    }

    @Override
    protected void init() {
        super.init();
        this.openedAtMs = Util.getMillis();

        CardLayout layout = layout();
        int buttonX = layout.x() + CARD_PADDING;
        int buttonWidth = Math.max(1, layout.width() - CARD_PADDING * 2);
        int buttonY = layout.y() + layout.height() - CARD_BOTTOM_PADDING - BUTTON_BLOCK_HEIGHT;

        this.addRenderableWidget(new Md3Button(buttonX, buttonY, buttonWidth, BUTTON_HEIGHT,
                Component.literal(DONT_SHOW_AGAIN), "01", false, button -> confirmDoNotShowAgain()));
        this.addRenderableWidget(new Md3Button(buttonX, buttonY + BUTTON_HEIGHT + BUTTON_GAP,
                buttonWidth, BUTTON_HEIGHT, Component.literal(CONTINUE), "02", true,
                button -> continueToNextScreen()));
        this.addRenderableWidget(new Md3Button(buttonX, buttonY + (BUTTON_HEIGHT + BUTTON_GAP) * 2,
                buttonWidth, BUTTON_HEIGHT, Component.literal(OPEN_WEBSITE), "03", false,
                button -> openWebsite()));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        float fade = fade();
        int width = Math.max(0, this.width);
        int height = Math.max(0, this.height);

        graphics.fill(0, 0, width, height, BACKGROUND_MIDDLE);
        RenderUtil.drawGradientV(graphics.pose(), 0.0f, 0.0f, width, height,
                BACKGROUND_TOP, BACKGROUND_MIDDLE);
        RenderUtil.drawGradientV(graphics.pose(), 0.0f, height * 0.5f, width, height * 0.5f,
                BACKGROUND_MIDDLE, BACKGROUND_BOTTOM);
        RenderUtil.drawGradientH(graphics.pose(), 0.0f, height * 0.3f, width, height * 0.4f,
                BACKGROUND_GLOW, BACKGROUND_MIDDLE);

        int accentWidth = Math.max(1, Math.round(105.0f));
        int accentHeight = 3;
        graphics.fill(0, Math.max(0, height - accentHeight), accentWidth, height,
                withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, 0.35f * fade));

        drawCard(graphics, fade);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public void onClose() {
        continueToNextScreen();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void drawCard(GuiGraphics graphics, float fade) {
        CardLayout layout = layout();
        int cardX = layout.x();
        int cardY = layout.y();
        int cardWidth = layout.width();
        int cardHeight = layout.height();
        int textX = cardX + CARD_PADDING;
        int contentWidth = Math.max(1, cardWidth - CARD_PADDING * 2);
        float radius = (float) EpsilonGuiTheme.PANEL_RADIUS;

        RenderUtil.drawRoundedRect(graphics.pose(), cardX - 8.0f, cardY - 8.0f,
                cardWidth + 16.0f, cardHeight + 16.0f, radius + 8.0f,
                rgba(EpsilonGuiTheme.PRIMARY, 0.05f * fade));
        RenderUtil.drawRoundedRect(graphics.pose(), cardX - 1.0f, cardY - 1.0f,
                cardWidth + 2.0f, cardHeight + 2.0f, radius + 1.0f,
                rgba(EpsilonGuiTheme.PRIMARY, 0.45f * fade));
        RenderUtil.drawRoundedRect(graphics.pose(), cardX, cardY, cardWidth, cardHeight, radius,
                rgba(EpsilonGuiTheme.SURFACE, fade));

        int cursorY = cardY + CARD_TOP_PADDING;
        float brandScale = layout.brandScale();
        Paint brandPaint = new Paint().setColor(rgba(EpsilonGuiTheme.TEXT_PRIMARY, fade));
        graphics.pose().pushPose();
        graphics.pose().scale(brandScale, brandScale, 1.0f);
        new DrawContext(graphics, graphics.pose()).drawString(BRAND, textX / brandScale,
                cursorY / brandScale, BRAND_FONT, brandPaint);
        graphics.pose().popPose();

        cursorY += layout.brandHeight() + BRAND_GAP;
        drawText(graphics, VERSION, textX, cursorY, VERSION_FONT,
                rgba(EpsilonGuiTheme.TEXT_MUTED, fade));

        cursorY += lineHeight(VERSION_FONT) + VERSION_GAP;
        graphics.fill(textX, cursorY, textX + contentWidth, cursorY + 1,
                withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, 0.55f * fade));
        graphics.fill(textX, cursorY, textX + Math.min(64, contentWidth), cursorY + 1,
                withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, 0.9f * fade));

        cursorY += 1 + DIVIDER_GAP;
        drawText(graphics, TITLE, textX, cursorY, TITLE_FONT,
                rgba(EpsilonGuiTheme.TEXT_PRIMARY, fade));
        cursorY += lineHeight(TITLE_FONT) + TITLE_GAP;

        int bodyLineHeight = lineHeight(BODY_FONT);
        for (String source : BODY_LINES) {
            for (String line : GuiTextMetrics.wrap(source, contentWidth, BODY_FONT)) {
                drawBodyLine(graphics, line, textX, cursorY, bodyLineHeight, fade);
                cursorY += bodyLineHeight;
            }
            cursorY += BODY_BLOCK_GAP;
        }
    }

    private void drawBodyLine(GuiGraphics graphics, String line, int x, int y,
                              int lineHeight, float fade) {
        int secondaryColor = rgba(EpsilonGuiTheme.TEXT_SECONDARY, fade);
        int urlStart = line.indexOf(WEBSITE_LABEL);
        if (urlStart < 0 || !line.substring(urlStart).equals(WEBSITE_LABEL)) {
            drawText(graphics, line, x, y, BODY_FONT, secondaryColor);
            return;
        }

        String prefix = line.substring(0, urlStart);
        String suffix = line.substring(urlStart + WEBSITE_LABEL.length());
        drawText(graphics, prefix, x, y, BODY_FONT, secondaryColor);
        int urlX = x + Math.round(GuiTextMetrics.measure(prefix, BODY_FONT));
        int urlWidth = Math.round(GuiTextMetrics.measure(WEBSITE_LABEL, BODY_FONT));
        drawText(graphics, WEBSITE_LABEL, urlX, y, BODY_FONT,
                rgba(EpsilonGuiTheme.PRIMARY, fade));
        graphics.fill(urlX, y + lineHeight - 2, urlX + urlWidth, y + lineHeight - 1,
                rgba(EpsilonGuiTheme.PRIMARY, 0.55f * fade));
        if (!suffix.isEmpty()) {
            drawText(graphics, suffix, urlX + urlWidth, y, BODY_FONT, secondaryColor);
        }
    }

    private CardLayout layout() {
        int cardWidth = Math.max(1, Math.min(620, this.width - CARD_MARGIN * 2));
        int contentWidth = Math.max(1, cardWidth - CARD_PADDING * 2);
        int bodyHeight = 0;
        for (String source : BODY_LINES) {
            bodyHeight += GuiTextMetrics.wrap(source, contentWidth, BODY_FONT).size() * lineHeight(BODY_FONT);
            bodyHeight += BODY_BLOCK_GAP;
        }
        if (bodyHeight > 0) {
            bodyHeight -= BODY_BLOCK_GAP;
        }

        float scale = Mth.clamp(Math.min((float) cardWidth / 620.0f,
                (float) Math.max(1, this.height) / 520.0f), 0.6f, 1.0f);
        float brandWidth = Math.max(1.0f, BRAND_FONT.getWidth(BRAND));
        float brandScale = Math.min(BRAND_SCALE * scale, (float) contentWidth / brandWidth);
        int brandHeight = Math.max(1, Math.round(GuiTextMetrics.lineHeight(BRAND_FONT) * brandScale));

        int cardHeight = CARD_TOP_PADDING + brandHeight + BRAND_GAP + lineHeight(VERSION_FONT)
                + VERSION_GAP + 1 + DIVIDER_GAP + lineHeight(TITLE_FONT) + TITLE_GAP + bodyHeight
                + BUTTON_TOP_GAP + BUTTON_BLOCK_HEIGHT + CARD_BOTTOM_PADDING;
        return new CardLayout((this.width - cardWidth) / 2, (this.height - cardHeight) / 2,
                cardWidth, cardHeight, brandHeight, brandScale);
    }

    private float fade() {
        return Mth.clamp((float) (Util.getMillis() - this.openedAtMs) / FADE_DURATION_MS, 0.0f, 1.0f);
    }

    private void confirmDoNotShowAgain() {
        Properties preferences = loadPreferences();
        preferences.setProperty(SHOW_WELCOME_KEY, Boolean.FALSE.toString());
        savePreferences(preferences);
        continueToNextScreen();
    }

    private void continueToNextScreen() {
        this.minecraft.setScreen(EpsilonMainMenuScreen.INSTANCE);
    }

    private void openWebsite() {
        try {
            Util.getPlatform().openUri(URI.create(WEBSITE_URL));
        } catch (RuntimeException exception) {
            LOGGER.error("Failed to open Epsilon website", exception);
        }
    }

    private static int lineHeight(FontRenderer font) {
        return Math.max(1, Math.round(GuiTextMetrics.lineHeight(font)));
    }

    private static void drawText(GuiGraphics graphics, String text, float x, float y,
                                 FontRenderer font, int color) {
        if (text.isEmpty()) {
            return;
        }
        DrawContext context = new DrawContext(graphics, graphics.pose());
        context.drawString(text, x, y, font, new Paint().setColor(color));
    }

    private static void drawFitted(GuiGraphics graphics, String text, float x, float y,
                                   float maxWidth, FontRenderer font, int color) {
        float naturalWidth = GuiTextMetrics.measure(text, font);
        if (naturalWidth <= 0.0f || maxWidth <= 0.0f) {
            return;
        }
        if (naturalWidth <= maxWidth) {
            drawText(graphics, text, x, y, font, color);
            return;
        }
        float factor = maxWidth / naturalWidth;
        graphics.pose().pushPose();
        graphics.pose().scale(factor, 1.0f, 1.0f);
        drawText(graphics, text, x / factor, y, font, color);
        graphics.pose().popPose();
    }

    private static int rgba(Color color, float alpha) {
        int effectiveAlpha = Math.round(color.getAlpha() * Mth.clamp(alpha, 0.0f, 1.0f));
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                Mth.clamp(effectiveAlpha, 0, 255)).getRGB();
    }

    private static int withAlpha(int argb, float factor) {
        int alpha = Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(factor, 0.0f, 1.0f));
        return (Mth.clamp(alpha, 0, 255) << 24) | (argb & 0xFFFFFF);
    }

    private static Properties loadPreferences() {
        Properties preferences = new Properties();
        if (!Files.isRegularFile(PREFERENCES_FILE)) {
            return preferences;
        }
        try (Reader reader = Files.newBufferedReader(PREFERENCES_FILE, StandardCharsets.UTF_8)) {
            preferences.load(reader);
        } catch (IOException exception) {
            LOGGER.error("Failed to read Epsilon welcome preferences", exception);
        }
        return preferences;
    }

    private static void savePreferences(Properties preferences) {
        try {
            Files.createDirectories(PREFERENCES_FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(PREFERENCES_FILE, StandardCharsets.UTF_8)) {
                preferences.store(writer, "Epsilon welcome screen preferences");
            }
        } catch (IOException exception) {
            LOGGER.error("Failed to save Epsilon welcome preferences", exception);
        }
    }

    /** Rounded tonal button with a numbered accent, matching the main menu entries. */
    private final class Md3Button extends Button {

        private final boolean primary;
        private final String index;

        private Md3Button(int x, int y, int width, int height, Component message,
                          String index, boolean primary, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
            this.index = index;
            this.primary = primary;
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            float alpha = fade();
            boolean hovered = this.isHovered();
            Color surface = this.primary
                    ? hovered ? PRIMARY_HOVER : EpsilonGuiTheme.PRIMARY_CONTAINER
                    : hovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH : EpsilonGuiTheme.SURFACE_CONTAINER;
            Color outline = this.isFocused() || this.primary
                    ? EpsilonGuiTheme.PRIMARY : EpsilonGuiTheme.OUTLINE_SOFT;
            Color textColor = this.primary
                    ? ON_PRIMARY_CONTAINER
                    : hovered ? EpsilonGuiTheme.TEXT_PRIMARY : EpsilonGuiTheme.TEXT_SECONDARY;
            Color indexColor = this.primary
                    ? ON_PRIMARY_CONTAINER : EpsilonGuiTheme.PRIMARY;

            int x = this.getX();
            int y = this.getY();
            int width = this.getWidth();
            int height = this.getHeight();

            RenderUtil.drawRoundedRect(graphics.pose(), x - 1.0f, y - 1.0f, width + 2.0f, height + 2.0f,
                    BUTTON_RADIUS + 1.0f, rgba(outline, (this.primary ? 0.95f : 0.7f) * alpha));
            RenderUtil.drawRoundedRect(graphics.pose(), x, y, width, height, BUTTON_RADIUS,
                    rgba(surface, alpha));

            int textY = y + (height - lineHeight(BUTTON_FONT)) / 2;
            drawText(graphics, this.index, x + BUTTON_INSET,
                    y + (height - lineHeight(INDEX_FONT)) / 2, INDEX_FONT,
                    rgba(indexColor, 0.9f * alpha));
            int labelX = x + BUTTON_INSET + Math.round(GuiTextMetrics.measure(this.index, INDEX_FONT)) + 10;
            drawFitted(graphics, this.getMessage().getString(), labelX, textY,
                    x + width - BUTTON_INSET - labelX, BUTTON_FONT, rgba(textColor, alpha));
        }
    }

    private record CardLayout(int x, int y, int width, int height, int brandHeight, float brandScale) {
    }
}
