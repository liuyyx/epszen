package shit.zen.epsilon.hud;

import java.awt.Color;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.EntityRemoveEvent;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontPresets;
import shit.zen.render.Paint;
import shit.zen.render.Rectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.settings.impl.StringListSetting;
import shit.zen.settings.impl.StringSetting;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Victory Banner HUD element to MC 1.20.1 / OpenZen.
 *
 * <p>Epsilon rendered through {@code UiTree.Scope} and a scalable {@code TextRenderer}, neither of
 * which exists here. The banner is drawn with {@link DrawContext} from {@link GlRenderEvent};
 * OpenZen's {@link FontPresets} renderers are measured once and scaled with the pose stack. Kill detection
 * uses {@link EntityRemoveEvent} (the attack notification) plus the clientbound death entity event
 * and a per-frame fallback, since 1.20.1 has no Epsilon {@code AttackEntityEvent}.</p>
 */
public class EpsilonVictoryBanner extends HudElement {

    public static EpsilonVictoryBanner INSTANCE;

    private static final String MODE_OFF = "Off";
    private static final String MODE_TITLE = "Title";
    private static final String MODE_KILL = "Kill";
    private static final String MODE_CHAT = "Chat";

    private static final long FRAME_IN_DURATION = 240L;
    private static final long CONTENT_DELAY = 110L;
    private static final long CONTENT_IN_DURATION = 180L;
    private static final long CONTENT_OUT_DURATION = 110L;
    private static final long FRAME_OUT_DURATION = 180L;
    private static final long KILL_CONFIRMATION_WINDOW_MS = 4_000L;

    /** Source banner canvas: 500x66 before the presentation scale is applied. */
    private static final float IDEAL_WIDTH = 500.0f;
    private static final float BASE_HEIGHT = 66.0f;
    private static final float BASE_FONT_PIXELS = GuiTextMetrics.BASE_FONT_SIZE;

    private static final Color TEXT = new Color(244, 245, 240, 255);
    private static final Color MUTED = new Color(128, 132, 135, 255);
    private static final Color HAIRLINE = new Color(224, 226, 220, 45);

    /** Measured at {@link #BASE_FONT_PIXELS}; every line uses the source default TTF font. */
    private static final FontRenderer TEXT_FONT = FontPresets.epsilonDefault(BASE_FONT_PIXELS);

    private final Map<Integer, TrackedTarget> recentTargets = new HashMap<>();

    private final ModeSetting triggerMode = new ModeSetting("Trigger Mode", MODE_OFF, MODE_TITLE, MODE_KILL, MODE_CHAT) {
        @Override
        public void onChanged(String previous, String current) {
            recentTargets.clear();
        }
    }.withDefault(MODE_KILL);
    private final StringListSetting titleTriggers = new StringListSetting("Title Triggers",
            List.of("胜利", "挑战成功", "Victory"), () -> triggerMode.is(MODE_TITLE));
    private final StringListSetting chatTriggers = new StringListSetting("Chat Triggers",
            List.of("获胜", "胜利", "挑战成功", "Victory"), () -> triggerMode.is(MODE_CHAT));
    private final StringSetting title = new StringSetting("Title", "TARGET ELIMINATED");
    private final StringSetting subtitle = new StringSetting("Subtitle", "ELIMINATION CONFIRMED");
    private final NumberSetting holdTime = new NumberSetting("Hold Time", 1.9, 0.2, 10.0, 0.1);
    private final NumberSetting scale = new NumberSetting("Scale", 0.75, 0.5, 2.0, 0.05);
    private final NumberSetting titleScale = new NumberSetting("Title Scale", 1.5, 0.8, 1.8, 0.05);
    private final NumberSetting subtitleScale = new NumberSetting("Subtitle Scale", 0.7, 0.6, 1.2, 0.05);
    private final ColorSetting accentColor = new ColorSetting("Accent Color", new Color(244, 244, 20, 255));
    private final ColorSetting subtitleColor = new ColorSetting("Subtitle Color", new Color(141, 145, 148, 255));
    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(14, 15, 17, 158));
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 8.0, 1.0, 20.0, 1.0, backgroundBlur::getValue);

    private volatile long animationStartMs;
    private volatile boolean active;
    private volatile String currentTitle;

    private int lastScreenWidth = -1;
    private boolean centered = true;
    private float lastLayoutWidth = -1.0f;

    public EpsilonVictoryBanner() {
        super("Victory Banner");
        INSTANCE = this;
        this.setWidth(IDEAL_WIDTH);
        this.setHeight(BASE_HEIGHT);
        this.setY(72.0f);
        centerOnScreen();
        this.setEnabled(true);
    }

    public static boolean isPlaying() {
        return INSTANCE != null && INSTANCE.active;
    }

    public static void show(String title) {
        if (INSTANCE != null) {
            INSTANCE.play(title);
        }
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        // Everything is painted through DrawContext in onGlRender.
    }

    public void onSettings() {
        // No custom screen; all presentation is controlled by the registered settings.
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        clearRuntimeState();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        clearRuntimeState();
    }

    @Override
    public void mouseDragged(int mouseX, int mouseY) {
        super.mouseDragged(mouseX, mouseY);
        this.centered = false;
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        boolean preview = isHudEditorOpen();
        if (preview) {
            renderBanner(event.drawContext(), true, 0L, x, y);
            return;
        }

        updateKillTrigger();
        if (!active) {
            return;
        }

        long elapsed = Math.max(0L, System.currentTimeMillis() - animationStartMs);
        if (elapsed >= totalDuration()) {
            active = false;
            currentTitle = null;
            return;
        }
        renderBanner(event.drawContext(), false, elapsed, x, y);
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        switch (triggerMode.getValue()) {
            case MODE_TITLE -> {
                Component text = null;
                if (event.getPacket() instanceof ClientboundSetTitleTextPacket titlePacket) {
                    text = titlePacket.getText();
                } else if (event.getPacket() instanceof ClientboundSetSubtitleTextPacket subtitlePacket) {
                    text = subtitlePacket.getText();
                }
                if (text != null && matches(text.getString(), titleTriggers.getValue())) {
                    play(null);
                }
            }
            case MODE_CHAT -> {
                String message = null;
                if (event.getPacket() instanceof ClientboundSystemChatPacket systemPacket && !systemPacket.overlay()) {
                    message = systemPacket.content().getString();
                } else if (event.getPacket() instanceof ClientboundDisguisedChatPacket disguisedPacket) {
                    message = disguisedPacket.message().getString();
                } else if (event.getPacket() instanceof ClientboundPlayerChatPacket playerPacket) {
                    message = visiblePlayerChat(playerPacket);
                }
                if (matches(message, chatTriggers.getValue())) {
                    play(null);
                }
            }
            case MODE_KILL -> {
                if (event.getPacket() instanceof ClientboundEntityEventPacket entityPacket
                        && entityPacket.getEventId() == EntityEvent.DEATH && mc != null) {
                    mc.execute(() -> confirmDeathEvent(entityPacket));
                }
            }
            default -> {
            }
        }
    }

    /** OpenZen fires this from the {@code Player.attack} hook with {@code dead() == false}. */
    @EventTarget
    public void onAttack(EntityRemoveEvent event) {
        if (event.dead() || !triggerMode.is(MODE_KILL) || mc == null || mc.player == null || mc.level == null) {
            return;
        }
        Entity entity = event.entity();
        if (entity instanceof Player player && player != mc.player && player.isAlive()) {
            recentTargets.put(player.getId(), new TrackedTarget(player, System.currentTimeMillis()));
        }
    }

    private void updateKillTrigger() {
        if (!triggerMode.is(MODE_KILL) || mc.player == null || mc.level == null) {
            recentTargets.clear();
            return;
        }
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Integer, TrackedTarget>> iterator = recentTargets.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, TrackedTarget> entry = iterator.next();
            TrackedTarget target = entry.getValue();
            Player player = target.player();
            if (!target.isRecent(now) || player.level() != mc.level) {
                iterator.remove();
                continue;
            }
            boolean dead = player.isDeadOrDying() || player.deathTime > 0 || player.getHealth() <= 0.0f;
            boolean removed = player.isRemoved() || mc.level.getEntity(entry.getKey()) != player;
            if (dead || removed) {
                iterator.remove();
                play(null);
            }
        }
    }

    private void confirmTrackedDeath(int entityId) {
        if (!isEnabled() || !triggerMode.is(MODE_KILL) || mc == null || mc.level == null) {
            return;
        }
        TrackedTarget target = recentTargets.get(entityId);
        if (target == null || target.player().level() != mc.level
                || !target.isRecent(System.currentTimeMillis())) {
            return;
        }
        recentTargets.remove(entityId);
        play(null);
    }

    private void confirmDeathEvent(ClientboundEntityEventPacket packet) {
        if (!isEnabled() || !triggerMode.is(MODE_KILL) || mc == null || mc.level == null) {
            return;
        }
        Entity entity = packet.getEntity(mc.level);
        if (entity != null) {
            confirmTrackedDeath(entity.getId());
        }
    }

    private void play(String overrideTitle) {
        if (!isEnabled() || active) {
            return;
        }
        String requested = overrideTitle == null ? title.getValue() : overrideTitle;
        currentTitle = requested == null || requested.isBlank() ? "TARGET ELIMINATED" : requested;
        animationStartMs = System.currentTimeMillis();
        active = true;
    }

    private void renderBanner(DrawContext context, boolean preview, long elapsed, float x, float y) {
        float uiScale = Math.max(0.01f, scale.getValue().floatValue());
        String bannerTitle = displayTitle(preview ? title.getValue() : currentTitle);
        String bannerSubtitle = subtitle.getValue() == null ? "" : subtitle.getValue();
        Layout layout = createLayout(uiScale);
        setWidth(layout.width());
        setHeight(layout.height());
        keepCentered(layout.width());

        float frameProgress = preview ? 1.0f : frameProgress(elapsed);
        float contentAlpha = preview ? 1.0f : contentAlpha(elapsed);
        float visibleWidth = Math.max(1.0f, layout.width() * frameProgress);
        float visibleX = x + (layout.width() - visibleWidth) * 0.5f;
        float frameAlpha = Math.min(1.0f, frameProgress * 1.8f);
        float offset = (1.0f - (float) Easings.EASE_OUT_POW3.ease(contentAlpha)) * 5.0f * uiScale;

        int backgroundArgb = withAlpha(backgroundColor.getValue(), frameAlpha);
        if (backgroundBlur.getValue()) {
            RenderUtil.drawBlurredRect(context.getPoseStack(), visibleX, y, visibleWidth,
                    layout.height(), 0.0f, Math.max(0.0f, blurStrength.getValue().floatValue()), 1.0f, 0);
        }

        try (Paint paint = new Paint()) {
            context.drawRectXYWH(visibleX, y, visibleWidth, layout.height(), paint.setColor(backgroundArgb));
            context.drawRectXYWH(visibleX, y, visibleWidth, 2.0f * uiScale,
                    paint.setColor(withAlpha(accentColor.getValue(), frameAlpha)));
        }

        if (contentAlpha <= 0.0f || frameProgress < 0.72f) {
            return;
        }

        context.save();
        context.clip(Rectangle.ofXYWH(visibleX, y, visibleWidth, layout.height()));
        drawIdentityModule(context, layout, contentAlpha, offset, uiScale, x, y);
        drawMessage(context, layout, bannerTitle, bannerSubtitle, contentAlpha, offset, uiScale, preview, x, y);
        drawStatusModule(context, layout, contentAlpha, offset, uiScale, preview, x, y);
        context.restore();
    }

    private Layout createLayout(float uiScale) {
        return new Layout(bannerWidth(), Math.max(0.0f, BASE_HEIGHT * uiScale));
    }

    private float bannerWidth() {
        return Math.max(0.0f, IDEAL_WIDTH * Math.max(0.01f, scale.getValue().floatValue()));
    }

    private void drawIdentityModule(DrawContext context, Layout layout, float alpha, float offset,
                                    float uiScale, float x, float y) {
        float dividerX = x + 70.0f * uiScale;
        try (Paint paint = new Paint()) {
            context.drawRectXYWH(dividerX, y + 10.0f * uiScale, uiScale,
                    Math.max(0.0f, layout.height() - 20.0f * uiScale), paint.setColor(withAlpha(HAIRLINE, alpha)));
        }
        // The source reads the local QQ client account partition (or Tencent Files directory)
        // and downloads that QQ number's avatar from q1.qlogo.cn into a DynamicTexture; it
        // falls back to the Steve texture when no local QQ account exists. This port has no
        // QQ account/avatar API or texture: EpsilonFriendManager stores names only. Drawing a
        // substitute square would be a fake, so the identity module keeps only its hairline.
    }

    private void drawMessage(DrawContext context, Layout layout, String bannerTitle, String bannerSubtitle,
                             float alpha, float offset, float uiScale, boolean preview, float x, float y) {
        float left = x + 84.0f * uiScale;
        boolean showStatus = layout.width() >= 360.0f * uiScale;
        float right = x + layout.width() - (showStatus ? 88.0f : 18.0f) * uiScale;
        float available = Math.max(80.0f * uiScale, right - left);

        String eyebrow = preview ? "SYSTEM // VISUAL PREVIEW" : "COMBAT // ELIMINATION CONFIRMED";
        float eyebrowScale = 0.55f * uiScale;
        float fittedTitleScale = fitScale(bannerTitle, titleScale.getValue().floatValue() * uiScale, available, TEXT_FONT);
        boolean hasSubtitle = !bannerSubtitle.isBlank();
        String upperSubtitle = bannerSubtitle.toUpperCase(Locale.ROOT);
        float fittedSubtitleScale = fitScale(upperSubtitle, subtitleScale.getValue().floatValue() * uiScale, available, TEXT_FONT);

        float eyebrowHeight = lineHeight(eyebrowScale);
        float titleHeight = lineHeight(fittedTitleScale);
        float subtitleHeight = hasSubtitle ? lineHeight(fittedSubtitleScale) : 0.0f;
        float blockHeight = eyebrowHeight + 3.0f * uiScale + titleHeight
                + (hasSubtitle ? 2.0f * uiScale + subtitleHeight : 0.0f);
        float lineY = y + (layout.height() - blockHeight) * 0.5f + offset;

        drawText(context, eyebrow, left, lineY, eyebrowScale, withAlpha(MUTED, alpha), TEXT_FONT);
        lineY += eyebrowHeight + 2.0f * uiScale;
        drawText(context, bannerTitle, left, lineY, fittedTitleScale, withAlpha(TEXT, alpha), TEXT_FONT);
        if (hasSubtitle) {
            lineY += titleHeight + 1.0f * uiScale;
            drawText(context, upperSubtitle, left, lineY, fittedSubtitleScale,
                    withAlpha(subtitleColor.getValue(), alpha), TEXT_FONT);
        }
    }

    private void drawStatusModule(DrawContext context, Layout layout, float alpha, float offset,
                                  float uiScale, boolean preview, float x, float y) {
        if (layout.width() < 360.0f * uiScale) {
            return;
        }
        float moduleX = x + layout.width() - 76.0f * uiScale;
        try (Paint paint = new Paint()) {
            context.drawRectXYWH(moduleX, y + 10.0f * uiScale, uiScale,
                    Math.max(0.0f, layout.height() - 20.0f * uiScale), paint.setColor(withAlpha(HAIRLINE, alpha)));
        }

        float numberScale = 1.0f * uiScale;
        float labelScale = 0.8f * uiScale;
        float statusScale = 0.6f * uiScale;
        float numberHeight = lineHeight(numberScale);
        float labelHeight = lineHeight(labelScale);
        float statusHeight = lineHeight(statusScale);
        float primaryHeight = Math.max(numberHeight, labelHeight);
        float groupHeight = primaryHeight + 3.0f * uiScale + statusHeight;
        float groupY = y + (layout.height() - groupHeight) * 0.5f + offset;

        drawText(context, "01", moduleX + 9.0f * uiScale, groupY, numberScale, withAlpha(TEXT, alpha), TEXT_FONT);
        drawText(context, preview ? "TEST" : "KILL", moduleX + 30.0f * uiScale,
                groupY + (primaryHeight - labelHeight) * 0.5f, labelScale,
                withAlpha(accentColor.getValue(), alpha), TEXT_FONT);
        drawText(context, "STATUS / OK", moduleX + 9.0f * uiScale,
                groupY + primaryHeight + 3.0f * uiScale, statusScale, withAlpha(MUTED, alpha), TEXT_FONT);
    }

    private static void drawText(DrawContext context, String text, float x, float y, float scale, int color,
                                 FontRenderer font) {
        if (text == null || text.isEmpty() || scale <= 0.0f) {
            return;
        }
        context.save();
        context.scale(scale, scale);
        try (Paint paint = new Paint().setColor(color)) {
            context.drawString(text, x / scale, y / scale, font, paint);
        } finally {
            context.restore();
        }
    }

    private static float lineHeight(float scale) {
        return Math.max(1.0f, TEXT_FONT.getMetrics().getLineHeight()) * scale;
    }

    private static float fitScale(String text, float requested, float maxWidth, FontRenderer font) {
        if (text == null || text.isEmpty()) {
            return requested;
        }
        float natural = font.getWidth(text);
        if (natural <= 0.0f) {
            return requested;
        }
        return Mth.clamp(maxWidth / natural, 0.1f, requested);
    }

    private float frameProgress(long elapsed) {
        if (elapsed < FRAME_IN_DURATION) {
            return (float) Easings.EASE_OUT_POW5.ease(elapsed / (float) FRAME_IN_DURATION);
        }
        long frameOutStart = frameOutStart();
        if (elapsed < frameOutStart) {
            return 1.0f;
        }
        return 1.0f - (float) Easings.EASE_IN_POW3.ease(
                (elapsed - frameOutStart) / (float) FRAME_OUT_DURATION);
    }

    private float contentAlpha(long elapsed) {
        if (elapsed < CONTENT_DELAY) {
            return 0.0f;
        }
        long contentInEnd = CONTENT_DELAY + CONTENT_IN_DURATION;
        if (elapsed < contentInEnd) {
            return (float) Easings.EASE_OUT_POW3.ease(
                    (elapsed - CONTENT_DELAY) / (float) CONTENT_IN_DURATION);
        }
        long contentOutStart = contentOutStart();
        if (elapsed < contentOutStart) {
            return 1.0f;
        }
        return 1.0f - (float) Easings.EASE_IN_POW3.ease(
                (elapsed - contentOutStart) / (float) CONTENT_OUT_DURATION);
    }

    private long contentOutStart() {
        return CONTENT_DELAY + CONTENT_IN_DURATION + holdDurationMs();
    }

    private long frameOutStart() {
        return contentOutStart() + CONTENT_OUT_DURATION;
    }

    private long totalDuration() {
        return frameOutStart() + FRAME_OUT_DURATION;
    }

    private long holdDurationMs() {
        return Math.max(0L, Math.round(holdTime.getValue().doubleValue() * 1_000.0));
    }

    private void clearRuntimeState() {
        active = false;
        animationStartMs = 0L;
        currentTitle = null;
        recentTargets.clear();
    }

    private static boolean matches(String text, List<String> triggers) {
        if (text == null || text.isEmpty() || triggers == null) {
            return false;
        }
        for (String candidate : triggers) {
            if (candidate != null && !candidate.isEmpty() && text.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static String visiblePlayerChat(ClientboundPlayerChatPacket packet) {
        if (packet.unsignedContent() != null) {
            return packet.unsignedContent().getString();
        }
        return packet.filterMask().apply(packet.body().content());
    }

    private static String displayTitle(String value) {
        return value == null || value.isBlank() ? "TARGET ELIMINATED" : value;
    }

    private static int withAlpha(Color color, float alphaMultiplier) {
        Color source = color == null ? Color.WHITE : color;
        int alpha = Mth.clamp(Math.round(source.getAlpha() * Mth.clamp(alphaMultiplier, 0.0f, 1.0f)), 0, 255);
        return new Color(source.getRed(), source.getGreen(), source.getBlue(), alpha).getRGB();
    }

    private static int screenWidth() {
        return mc != null && mc.getWindow() != null ? mc.getWindow().getGuiScaledWidth() : 1920;
    }

    private static boolean isHudEditorOpen() {
        if (mc == null || mc.screen == null) {
            return false;
        }
        String name = mc.screen.getClass().getName().toLowerCase(Locale.ROOT);
        return name.contains("hud") && name.contains("editor");
    }

    private void centerOnScreen() {
        float width = bannerWidth();
        setX((screenWidth() - width) * 0.5f);
        lastScreenWidth = screenWidth();
        lastLayoutWidth = width;
    }

    private void keepCentered(float width) {
        int current = screenWidth();
        boolean resized = current != lastScreenWidth;
        boolean widthChanged = Math.abs(width - lastLayoutWidth) > 0.5f;
        if (centered && (resized || widthChanged)) {
            setX((current - width) * 0.5f);
        }
        lastScreenWidth = current;
        lastLayoutWidth = width;
    }

    private record Layout(float width, float height) {
    }

    private record TrackedTarget(Player player, long attackedAtMs) {
        private boolean isRecent(long now) {
            return now - attackedAtMs <= KILL_CONFIRMATION_WINDOW_MS;
        }
    }

}
