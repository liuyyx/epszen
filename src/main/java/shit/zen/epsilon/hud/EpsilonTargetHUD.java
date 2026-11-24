package shit.zen.epsilon.hud;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.manager.TargetManager;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.gui.NewClickGui;
import shit.zen.gui.OldClickGui;
import shit.zen.gui.PanelClickGui;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectShader;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's TargetHUD element to Minecraft 1.20.1 / OpenZen.
 *
 * <p>Epsilon rendered the panel through its {@code UiTree.Scope}: rounded rects, a backdrop blur,
 * drop shadow, scaled text and skin heads, then drew the equipment row through
 * {@code GuiGraphicsExtractor}. OpenZen supplies the same primitives through
 * {@link DrawContext} on {@link GlRenderEvent}: rounded rects (with stroke paints for outlines),
 * {@link RenderUtil#drawBlurredRect} for the backdrop blur,
 * {@link DrawContext#drawBlurredRoundedRect} for the shadow, and {@link GuiGraphics} on the same
 * event for {@code renderItem}. Text is measured and drawn with Epsilon's source font through
 * {@link FontRenderer}: the source's per-call text scale is applied as a pose scale around a fixed
 * base font.</p>
 *
 * <p>Health and target selection follow the 1.20.1 equivalents:
 * {@link ClientboundSetScorePacket} replaces Epsilon's HealthManager scoreboard cache, and
 * {@link TargetManager} replaces the 26.2 {@code KillAura.INSTANCE.target}.
 * State (visibility / health animation) is advanced on the Render2D dispatch, which OpenZen fires
 * before the GlRender dispatch, so the panel is always drawn from a single per-frame snapshot.</p>
 */
public class EpsilonTargetHUD extends HudElement {

    public static EpsilonTargetHUD INSTANCE;

    private static final String STYLE_MODERN = "Modern";
    private static final String STYLE_AKRIEN = "Akrien";
    private static final float BASE_FONT_SIZE = GuiTextMetrics.BASE_FONT_SIZE;
    /** Source 26.2 text raster in pixels; Name Size is expressed in these units. */
    private static final float SOURCE_FONT_SIZE = BASE_FONT_SIZE / 2.0f;

    private static final long VISIBILITY_ANIMATION_DURATION_MS = 300L;
    private static final float HEAD_DAMAGE_SCALE_FACTOR = 0.15f;
    private static final float AKRIEN_HEAD_SIZE = 28.0f;
    private static final float AKRIEN_HEAD_DAMAGE_SCALE_FACTOR = 0.08f;
    private static final float EQUIPMENT_ITEM_SCALE = 0.85f;
    private static final String BELOW_HEALTH_OBJECTIVE = "belowHealth";
    private static final String HEALTH_OBJECTIVE = "health";

    private final ModeSetting style = new ModeSetting("Style", STYLE_MODERN, STYLE_AKRIEN).withDefault(STYLE_MODERN);
    private final NumberSetting scale = new NumberSetting("Scale", 0.9, 0.5, 2.0, 0.1);
    private final NumberSetting width = new NumberSetting("Width", 150.0, 100.0, 300.0, 1.0);
    private final NumberSetting height = new NumberSetting("Height", 52.0, 30.0, 100.0, 1.0);
    private final NumberSetting radius = new NumberSetting("Radius", 5.0, 0.0, 20.0, 1.0);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5.0, 1.0, 20.0, 1.0);
    private final NumberSetting healthBarHeight = new NumberSetting("Bar Height", 5.0, 2.0, 20.0, 1.0);
    private final NumberSetting healthBarRadius = new NumberSetting("Bar Radius", 2.0, 0.0, 15.0, 1.0);
    private final NumberSetting nameSize = new NumberSetting("Name Size", 10.5, 8.0, 18.0, 0.5);
    private final BooleanSetting delayBar = new BooleanSetting("Delay Bar", true);
    private final BooleanSetting delayWait = new BooleanSetting("Delay Wait", true, delayBar::getValue);
    private final NumberSetting delayTime = new NumberSetting("Delay Time", 250.0, 0.0, 500.0, 50.0,
            () -> delayBar.getValue() && delayWait.getValue());
    private final NumberSetting delaySpeed = new NumberSetting("Delay Speed", 2.0, 0.1, 10.0, 0.1, delayBar::getValue);
    private final BooleanSetting barOutline = new BooleanSetting("Bar Outline", true);
    private final NumberSetting barOutlineWidth = new NumberSetting("Bar Outline Width", 1.0, 0.5, 5.0, 0.5, barOutline::getValue);
    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(15, 15, 15, 50));
    private final ColorSetting barBackgroundColor = new ColorSetting("Bar Background Color", new Color(255, 255, 255, 55));
    private final ColorSetting barFillColor = new ColorSetting("Bar Fill Color", new Color(255, 236, 248, 235));
    private final ColorSetting delayBarColor = new ColorSetting("Delay Bar Color", new Color(190, 190, 190, 100), delayBar::getValue);
    private final ColorSetting barOutlineColor = new ColorSetting("Bar Outline Color", new Color(255, 255, 255, 85), barOutline::getValue);
    private final ColorSetting textColor = new ColorSetting("Text Color", new Color(255, 255, 255, 235));
    private final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 10.0, 2.0, 32.0, 1.0, drawShadow::getValue);
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 110), drawShadow::getValue);

    private final FontRenderer textFont = FontPresets.epsilonDefault(BASE_FONT_SIZE);
    private final Paint fillPaint = new Paint();
    private final Paint strokePaint = new Paint();
    private final Paint textPaint = new Paint();
    private final Paint gradientPaint = new Paint();
    private final Map<String, Integer> scoreboardHealth = new ConcurrentHashMap<>();

    private int lastTargetId = Integer.MIN_VALUE;
    private float displayedHealth;
    private float delayedHealth;
    private float lastKnownHealth = -1.0f;
    private float lastKnownMaxHealth = 1.0f;
    private long lastDamageTimeMs;
    private LivingEntity renderedTarget;
    private float visibilityProgress;
    private long lastVisibilityUpdateMs;
    private long lastFrameTimeMs;

    private LivingEntity frameTarget;
    private float frameHealth;
    private float frameMaxHealth;
    private float frameHealthPercent;
    private float frameDelayPercent;

    public EpsilonTargetHUD() {
        super("Target HUD");
        INSTANCE = this;
        setWidth(180.0f);
        setHeight(80.0f);
        setEnabled(true);
    }

    /** Scoreboard health view used by Epsilon's HealthManager, expressed with the 1.20.1 packet. */
    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!event.isIncoming() || mc == null || mc.player == null || mc.level == null
                || event.getPacket() == null) {
            return;
        }
        if (!(event.getPacket() instanceof ClientboundSetScorePacket packet)) {
            return;
        }
        String owner = packet.getOwner();
        if (owner == null) {
            return;
        }
        String objective = packet.getObjectiveName();
        if (packet.getMethod() == ServerScoreboard.Method.REMOVE) {
            // REMOVE carries no usable objective or score: drop every health objective for this owner.
            this.scoreboardHealth.remove(scoreKey(BELOW_HEALTH_OBJECTIVE, owner));
            this.scoreboardHealth.remove(scoreKey(HEALTH_OBJECTIVE, owner));
            return;
        }
        if (packet.getMethod() != ServerScoreboard.Method.CHANGE || objective == null) {
            return;
        }
        if (BELOW_HEALTH_OBJECTIVE.equalsIgnoreCase(objective)) {
            this.scoreboardHealth.put(scoreKey(BELOW_HEALTH_OBJECTIVE, owner), packet.getScore());
        } else if (HEALTH_OBJECTIVE.equalsIgnoreCase(objective)) {
            this.scoreboardHealth.put(scoreKey(HEALTH_OBJECTIVE, owner), packet.getScore());
        }
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        this.scoreboardHealth.clear();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        this.scoreboardHealth.clear();
    }

    private static String scoreKey(String objective, String owner) {
        return objective.toLowerCase(Locale.ROOT) + ':' + owner;
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        this.scoreboardHealth.clear();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        this.scoreboardHealth.clear();
    }

    public void onSettings() {
        // Settings are registered automatically by Module.registerSettings(); no custom editor is needed.
    }

    /**
     * OpenZen fires Render2D before GlRender. Advance visibility, health and bounds here so the
     * DrawContext pass can render one coherent frame (including the equipment overlay).
     */
    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        long now = System.currentTimeMillis();
        float frameTime = this.lastFrameTimeMs == 0L
                ? 0.05f
                : Mth.clamp((now - this.lastFrameTimeMs) / 1000.0f, 0.0f, 0.1f);
        this.lastFrameTimeMs = now;

        LivingEntity liveTarget = resolveTarget();
        LivingEntity target = updateRenderedTarget(liveTarget);
        this.frameTarget = target;

        float panelScale = nonNegative(this.scale.getValue().floatValue());
        if (this.style.is(STYLE_AKRIEN)) {
            float animationScale = (float) Easings.EASE_OUT_SINE.ease(Mth.clamp(this.visibilityProgress, 0.0f, 1.0f));
            if (target == null || animationScale <= 0.01f) {
                setWidth(nonNegative(110.0f * panelScale));
                setHeight(nonNegative(39.0f * panelScale));
                return;
            }
            String name = target.getName().getString();
            String healthText = String.format(Locale.ROOT, "Health: %.1f", resolveHealth(target));
            float distance = mc.player.distanceTo(target);
            String distanceText = String.format(Locale.ROOT, "Distance: %.1f m", distance);
            float nameScale = Math.max(0.45f, nonNegative(this.nameSize.getValue().floatValue()) / SOURCE_FONT_SIZE) * panelScale;
            float bodyScale = Math.max(0.4f, nameScale * 0.78f);
            float textWidth = Math.max(this.textFont.getWidth(name) * nameScale,
                    Math.max(this.textFont.getWidth(healthText) * bodyScale,
                            this.textFont.getWidth(distanceText) * bodyScale));
            setWidth(Math.max(nonNegative(110.0f * panelScale), textWidth + nonNegative(40.0f * panelScale)));
            setHeight(nonNegative(39.0f * panelScale));

            this.frameMaxHealth = Math.max(1.0f, target.getMaxHealth() + Math.max(0.0f, target.getAbsorptionAmount()));
            this.frameHealth = resolveHealth(target);
            this.frameHealthPercent = updateAnimatedHealth(target, this.frameHealth, this.frameMaxHealth, frameTime);
            this.frameDelayPercent = Mth.clamp(this.delayedHealth / this.frameMaxHealth, 0.0f, 1.0f);
            return;
        }

        setWidth(nonNegative(this.width.getValue().floatValue()) * panelScale);
        setHeight(nonNegative(this.height.getValue().floatValue()) * panelScale);
        if (target == null) {
            return;
        }

        float maxHealth;
        float healthPercent;
        if (liveTarget == target) {
            float currentHealth = resolveHealth(target);
            maxHealth = Math.max(1.0f, target.getMaxHealth() + Math.max(0.0f, target.getAbsorptionAmount()));
            this.lastKnownMaxHealth = maxHealth;
            healthPercent = updateAnimatedHealth(target, currentHealth, maxHealth, frameTime);
        } else {
            maxHealth = Math.max(1.0f, this.lastKnownMaxHealth);
            this.displayedHealth = Mth.clamp(this.displayedHealth, 0.0f, maxHealth);
            this.delayedHealth = Mth.clamp(this.delayedHealth, 0.0f, maxHealth);
            healthPercent = Mth.clamp(this.displayedHealth / maxHealth, 0.0f, 1.0f);
        }
        this.frameMaxHealth = maxHealth;
        this.frameHealthPercent = healthPercent;
        this.frameDelayPercent = Mth.clamp(this.delayedHealth / maxHealth, 0.0f, 1.0f);
        this.frameHealth = this.displayedHealth;
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null || this.frameTarget == null
                || this.visibilityProgress <= 0.01f) {
            return;
        }
        DrawContext drawContext = event.drawContext();
        GuiGraphics guiGraphics = event.guiGraphics();
        if (drawContext == null || guiGraphics == null) {
            return;
        }
        float animationScale = (float) Easings.EASE_OUT_SINE.ease(Mth.clamp(this.visibilityProgress, 0.0f, 1.0f));
        if (animationScale <= 0.01f) {
            return;
        }
        if (this.style.is(STYLE_AKRIEN)) {
            renderAkrien(drawContext, animationScale, x, y);
        } else {
            renderModern(drawContext, guiGraphics, animationScale, x, y);
        }
    }

    private void renderModern(DrawContext ctx, GuiGraphics gui, float animationScale, float x, float y) {
        LivingEntity target = this.frameTarget;
        float panelScale = nonNegative(this.scale.getValue().floatValue());
        float panelWidth = nonNegative(this.width.getValue().floatValue()) * panelScale;
        float panelHeight = nonNegative(this.height.getValue().floatValue()) * panelScale;
        float pad = nonNegative(5.0f * panelScale);
        float cornerRadius = nonNegative(this.radius.getValue().floatValue()) * panelScale;
        float barHeight = nonNegative(this.healthBarHeight.getValue().floatValue()) * panelScale;
        float barRadius = nonNegative(this.healthBarRadius.getValue().floatValue()) * panelScale;
        float barWidth = Math.max(1.0f, panelWidth - pad * 2.0f);
        float delayedBarWidth = Mth.clamp(barWidth * this.frameDelayPercent, 0.0f, barWidth);
        float filledBarWidth = Mth.clamp(barWidth * this.frameHealthPercent, 0.0f, barWidth);

        float innerHeight = Math.max(1.0f, panelHeight - pad * 2.0f);
        float contentAreaHeight = Math.max(1.0f, innerHeight - pad - barHeight);
        float headSize = Math.min(contentAreaHeight, Math.max(26.0f * panelScale, panelHeight * 0.6f) * 1.05f);
        float textScale = Math.max(0.45f, nonNegative(this.nameSize.getValue().floatValue()) / SOURCE_FONT_SIZE) * panelScale;
        float textHeight = this.textFont.getMetrics().getLineHeight() * textScale;
        float contentRowHeight = Math.max(headSize, textHeight);
        float contentBlockHeight = contentRowHeight + pad + barHeight;
        float contentStartY = y + pad + Math.max(0.0f, (innerHeight - contentBlockHeight) / 2.0f);
        float headY = contentStartY + (contentRowHeight - headSize) / 2.0f;
        float headX = x + pad;
        float barY = contentStartY + contentRowHeight + pad;
        float textStartX = headX + headSize + pad;

        String nameText = target.getName().getString();
        String healthText = String.format(Locale.ROOT, "%.1f", this.displayedHealth);
        float contentY = headY + 2.0f * panelScale;
        float healthTextWidth = this.textFont.getWidth(healthText) * textScale;
        float healthTextX = x + panelWidth - pad - healthTextWidth;
        float equipmentY = contentY + textHeight + 2.8f * panelScale;
        float equipmentScale = nonNegative(EQUIPMENT_ITEM_SCALE * panelScale);
        float equipmentGap = nonNegative(1.5f * panelScale);

        float centerX = x + panelWidth / 2.0f;
        float centerY = y + panelHeight / 2.0f;
        float panelX = Mth.lerp(animationScale, centerX, x);
        float panelY = Mth.lerp(animationScale, centerY, y);
        float scaledPanelWidth = panelWidth * animationScale;
        float scaledPanelHeight = panelHeight * animationScale;
        float scaledCornerRadius = cornerRadius * animationScale;
        float scaledBarHeight = barHeight * animationScale;
        float scaledBarRadius = barRadius * animationScale;
        float scaledOutlineWidth = nonNegative(this.barOutlineWidth.getValue().floatValue()) * panelScale * animationScale;
        float scaledTextScale = textScale * animationScale;
        float scaledHeadRadius = headSize * 0.23f * animationScale;
        float scaledPadX = Mth.lerp(animationScale, centerX, x + pad);
        float scaledBarY = Mth.lerp(animationScale, centerY, barY);
        float scaledBarWidth = barWidth * animationScale;
        float scaledDelayedWidth = delayedBarWidth * animationScale;
        float scaledFilledWidth = filledBarWidth * animationScale;
        float scaledHeadX = Mth.lerp(animationScale, centerX, headX);
        float scaledHeadY = Mth.lerp(animationScale, centerY, headY);
        float scaledHeadSize = headSize * animationScale;
        float scaledTextStartX = Mth.lerp(animationScale, centerX, textStartX);
        float scaledContentY = Mth.lerp(animationScale, centerY, contentY);
        float scaledHealthTextX = Mth.lerp(animationScale, centerX, healthTextX);
        float scaledEquipmentX = Mth.lerp(animationScale, centerX, textStartX);
        float scaledEquipmentY = Mth.lerp(animationScale, centerY, equipmentY);
        float scaledEquipmentScale = equipmentScale * animationScale;
        float scaledEquipmentGap = equipmentGap * animationScale;

        float damageProgress = (float) Easings.EASE_OUT_SINE.ease(Mth.clamp(target.hurtTime / 10.0f, 0.0f, 1.0f));
        float headDamageScale = 1.0f - damageProgress * HEAD_DAMAGE_SCALE_FACTOR;
        float finalHeadSize = scaledHeadSize * headDamageScale;
        float finalHeadX = scaledHeadX + (scaledHeadSize - finalHeadSize) / 2.0f;
        float finalHeadY = scaledHeadY + (scaledHeadSize - finalHeadSize) / 2.0f;
        float finalHeadRadius = scaledHeadRadius * headDamageScale;
        int headTint = argb(tintColor(Color.WHITE, damageProgress), animationScale);

        RenderUtil.drawBlurredRect(ctx.getPoseStack(), panelX, panelY, scaledPanelWidth, scaledPanelHeight,
                scaledCornerRadius, this.blurStrength.getValue().floatValue(), 1.0f, 0);

        if (this.drawShadow.getValue()) {
            ctx.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(panelX, panelY, scaledPanelWidth, scaledPanelHeight,
                    scaledCornerRadius), 0.0f, 0.0f,
                    nonNegative(this.shadowBlur.getValue().floatValue()) * animationScale, 0.0f,
                    argb(this.shadowColor.getValue(), animationScale));
        }

        ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(panelX, panelY, scaledPanelWidth, scaledPanelHeight,
                scaledCornerRadius), this.fillPaint.setColor(argb(this.backgroundColor.getValue(), animationScale)));
        ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(scaledPadX, scaledBarY, scaledBarWidth, scaledBarHeight,
                scaledBarRadius), this.fillPaint.setColor(argb(this.barBackgroundColor.getValue(), animationScale)));
        if (this.delayBar.getValue() && this.delayedHealth > this.displayedHealth) {
            ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(scaledPadX, scaledBarY, scaledDelayedWidth, scaledBarHeight,
                    scaledBarRadius), this.fillPaint.setColor(argb(this.delayBarColor.getValue(), animationScale)));
        }
        ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(scaledPadX, scaledBarY, scaledFilledWidth, scaledBarHeight,
                scaledBarRadius), this.fillPaint.setColor(argb(this.barFillColor.getValue(), animationScale)));

        if (!(target instanceof AbstractClientPlayer)) {
            ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(finalHeadX, finalHeadY, finalHeadSize, finalHeadSize,
                    finalHeadRadius), this.fillPaint.setColor(
                    argb(tintColor(new Color(80, 80, 80, 200), damageProgress), animationScale)));
        }

        if (this.barOutline.getValue() && scaledOutlineWidth > 0.0f) {
            this.strokePaint.setColor(argb(this.barOutlineColor.getValue(), animationScale))
                    .setStrokeCap(Paint.StrokeCap.STROKE)
                    .setStrokeWidth(scaledOutlineWidth);
            ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(scaledPadX, scaledBarY, scaledBarWidth, scaledBarHeight,
                    scaledBarRadius), this.strokePaint);
            this.strokePaint.setStrokeCap(Paint.StrokeCap.FILL);
        }

        if (target instanceof AbstractClientPlayer player) {
            drawPlayerHead(ctx, player, finalHeadX, finalHeadY, finalHeadSize, finalHeadRadius, headTint);
        }

        int textColorValue = argb(this.textColor.getValue(), animationScale);
        drawScaledText(ctx, nameText, scaledTextStartX, scaledContentY, scaledTextScale, textColorValue);
        drawScaledText(ctx, healthText, scaledHealthTextX, scaledContentY, scaledTextScale, textColorValue);
        renderEquipmentItems(gui, target, scaledEquipmentX, scaledEquipmentY, scaledEquipmentScale, scaledEquipmentGap);
    }

    private void renderAkrien(DrawContext ctx, float animationScale, float x, float y) {
        LivingEntity target = this.frameTarget;
        float panelScale = nonNegative(this.scale.getValue().floatValue());
        float nameScale = Math.max(0.45f, nonNegative(this.nameSize.getValue().floatValue()) / SOURCE_FONT_SIZE) * panelScale;
        float bodyScale = Math.max(0.4f, nameScale * 0.78f);
        String name = target.getName().getString();
        String healthText = String.format(Locale.ROOT, "Health: %.1f", this.frameHealth);
        float distance = mc.player == null ? 0.0f : mc.player.distanceTo(target);
        String distanceText = String.format(Locale.ROOT, "Distance: %.1f m", distance);
        float textWidth = Math.max(this.textFont.getWidth(name) * nameScale,
                Math.max(this.textFont.getWidth(healthText) * bodyScale,
                        this.textFont.getWidth(distanceText) * bodyScale));
        float panelWidth = Math.max(nonNegative(110.0f * panelScale), textWidth + nonNegative(40.0f * panelScale));
        float panelHeight = nonNegative(39.0f * panelScale);
        setWidth(panelWidth);
        setHeight(panelHeight);

        float armorPercent = Mth.clamp(target.getArmorValue() / 20.0f, 0.0f, 1.0f);
        float damageProgress = (float) Easings.EASE_OUT_SINE.ease(Mth.clamp(target.hurtTime / 10.0f, 0.0f, 1.0f));
        float headScale = 1.0f - damageProgress * AKRIEN_HEAD_DAMAGE_SCALE_FACTOR;

        float centerX = x + panelWidth / 2.0f;
        float centerY = y + panelHeight / 2.0f;
        float panelX = Mth.lerp(animationScale, centerX, x);
        float panelY = Mth.lerp(animationScale, centerY, y);
        float scaledWidth = nonNegative(panelWidth * animationScale);
        float scaledHeight = nonNegative(panelHeight * animationScale);
        float scaled = panelScale * animationScale;
        float pad = nonNegative(2.5f * scaled);
        float barWidth = Math.max(1.0f, scaledWidth - 4.5f * scaled);
        float healthWidth = Math.max(0.0f, barWidth * this.frameHealthPercent);
        float armorWidth = Math.max(0.0f, barWidth * armorPercent);

        int background = argb(new Color(8, 8, 8, 225), 0.62f * animationScale);
        int track = argb(new Color(0, 0, 0, 205), animationScale);
        int border = argb(new Color(0, 0, 0, 235), animationScale);
        int shadow = argb(Color.BLACK, 0.68f * animationScale);

        RenderUtil.drawBlurredRect(ctx.getPoseStack(), panelX, panelY, scaledWidth, scaledHeight,
                0.0f, nonNegative(this.blurStrength.getValue().floatValue()), 1.0f, 0);
        float shadowBlurValue = Math.max(6.0f, nonNegative(this.blurStrength.getValue().floatValue()) * 1.35f) * animationScale;
        ctx.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(panelX, panelY, scaledWidth, scaledHeight, 0.0f),
                0.0f, 0.0f, shadowBlurValue, 0.0f, shadow);

        ctx.drawRectXYWH(panelX, panelY, scaledWidth, scaledHeight, this.fillPaint.setColor(background));
        float healthBarY = panelY + 31.0f * scaled;
        float armorBarY = panelY + 34.5f * scaled;
        float barPixelHeight = nonNegative(2.5f * scaled);
        ctx.drawRectXYWH(panelX + pad, healthBarY, barWidth, barPixelHeight, this.fillPaint.setColor(track));
        ctx.drawRectXYWH(panelX + pad, armorBarY, barWidth, barPixelHeight, this.fillPaint.setColor(track));

        if (healthWidth > 0.0f) {
            this.gradientPaint.setGradCoords(new Paint.GradientCoords(panelX + pad, healthBarY,
                    panelX + pad + healthWidth, healthBarY,
                    argb(new Color(0, 156, 65), animationScale),
                    argb(new Color(142, 255, 193), animationScale)));
            ctx.drawRectXYWH(panelX + pad, healthBarY, healthWidth, barPixelHeight, this.gradientPaint);
        }
        if (armorWidth > 0.0f) {
            this.gradientPaint.setGradCoords(new Paint.GradientCoords(panelX + pad, armorBarY,
                    panelX + pad + armorWidth, armorBarY,
                    argb(new Color(0, 103, 176), animationScale),
                    argb(new Color(57, 213, 255), animationScale)));
            ctx.drawRectXYWH(panelX + pad, armorBarY, armorWidth, barPixelHeight, this.gradientPaint);
        }

        this.strokePaint.setColor(border).setStrokeCap(Paint.StrokeCap.STROKE).setStrokeWidth(nonNegative(0.74f * scaled));
        ctx.drawRectXYWH(panelX + pad, healthBarY, barWidth, barPixelHeight, this.strokePaint);
        ctx.drawRectXYWH(panelX + pad, armorBarY, barWidth, barPixelHeight, this.strokePaint);
        this.strokePaint.setStrokeCap(Paint.StrokeCap.FILL);

        float headSize = nonNegative(AKRIEN_HEAD_SIZE * scaled * headScale);
        float headX = panelX + 3.0f * scaled + (AKRIEN_HEAD_SIZE * scaled - headSize) / 2.0f;
        float headY = panelY + 3.0f * scaled + (AKRIEN_HEAD_SIZE * scaled - headSize) / 2.0f;
        int headColor = argb(tintColor(Color.WHITE, damageProgress), animationScale);
        if (target instanceof AbstractClientPlayer player) {
            drawPlayerHead(ctx, player, headX, headY, headSize, 0.0f, headColor);
        } else {
            ctx.drawRectXYWH(panelX + 3.0f * scaled, panelY + 3.0f * scaled, 25.0f * scaled, 25.0f * scaled,
                    this.fillPaint.setColor(argb(new Color(35, 35, 35, 220), animationScale)));
            float questionScale = Math.max(0.72f * panelScale, nameScale * 1.45f) * animationScale;
            float questionWidth = this.textFont.getWidth("?") * questionScale;
            float questionHeight = this.textFont.getMetrics().getLineHeight() * questionScale;
            float questionX = panelX + 3.0f * scaled + (25.0f * scaled - questionWidth) / 2.0f;
            float questionY = panelY + 3.0f * scaled + (25.0f * scaled - questionHeight) / 2.0f;
            drawScaledText(ctx, "?", questionX, questionY, questionScale,
                    argb(new Color(255, 255, 255, 245), animationScale));
        }

        float textX = panelX + 31.0f * scaled;
        drawScaledText(ctx, name, textX, panelY + 2.0f * scaled, nameScale,
                argb(new Color(255, 255, 255, 250), animationScale));
        drawScaledText(ctx, healthText, textX, panelY + 13.0f * scaled, bodyScale,
                argb(new Color(228, 228, 228, 238), animationScale));
        drawScaledText(ctx, distanceText, textX, panelY + 22.0f * scaled, bodyScale,
                argb(new Color(175, 175, 175, 225), animationScale));
    }

    private void drawPlayerHead(DrawContext ctx, AbstractClientPlayer player, float x, float y,
                                float size, float radius, int color) {
        size = nonNegative(size);
        radius = nonNegative(radius);
        AbstractTexture texture = mc.getTextureManager().getTexture(player.getSkinTextureLocation());
        if (texture == null) {
            return;
        }
        Matrix4f pose = ctx.getPoseStack().last().pose();
        RoundedRectShader shader = DrawContext.getRoundedRectShader();
        shader.drawTextured(pose, x, y, x + size, y + size, radius, radius, radius, radius,
                color, texture.getId(), 0.125f, 0.125f, 0.25f, 0.25f);
        shader.drawTextured(pose, x, y, x + size, y + size, radius, radius, radius, radius,
                color, texture.getId(), 0.625f, 0.125f, 0.75f, 0.25f);
    }

    private void drawScaledText(DrawContext ctx, String text, float x, float y, float scale, int color) {
        if (text == null || text.isEmpty() || scale <= 0.0f) {
            return;
        }
        ctx.save();
        ctx.translate(x, y);
        ctx.scale(scale, scale);
        ctx.drawString(text, 0.0f, 0.0f, this.textFont, this.textPaint.setColor(color));
        ctx.restore();
    }

    private void renderEquipmentItems(GuiGraphics gui, LivingEntity target, float startX, float y,
                                      float scale, float gap) {
        List<ItemStack> equipmentItems = new ArrayList<>(5);
        appendEquipmentItem(equipmentItems, target.getMainHandItem());
        appendEquipmentItem(equipmentItems, target.getItemBySlot(EquipmentSlot.HEAD));
        appendEquipmentItem(equipmentItems, target.getItemBySlot(EquipmentSlot.CHEST));
        appendEquipmentItem(equipmentItems, target.getItemBySlot(EquipmentSlot.LEGS));
        appendEquipmentItem(equipmentItems, target.getItemBySlot(EquipmentSlot.FEET));
        if (equipmentItems.isEmpty()) {
            return;
        }
        float itemSize = 16.0f * scale;
        float itemX = startX;
        for (int i = 0; i < equipmentItems.size(); i++) {
            drawItem(gui, target, equipmentItems.get(i), itemX, y, scale, target.getId() + i);
            itemX += itemSize + gap;
        }
    }

    private void drawItem(GuiGraphics gui, LivingEntity owner, ItemStack stack, float x, float y,
                          float scale, int seed) {
        scale = nonNegative(scale);
        gui.pose().pushPose();
        gui.pose().translate(x + scale, y + scale, 0.0f);
        gui.pose().scale(scale, scale, 1.0f);
        gui.renderItem(owner, stack, 0, 0, seed);
        gui.pose().popPose();
    }

    private void appendEquipmentItem(List<ItemStack> items, ItemStack stack) {
        if (!stack.isEmpty()) {
            items.add(stack);
        }
    }

    private LivingEntity resolveTarget() {
        LivingEntity target = TargetManager.INSTANCE.getSharedTarget();
        if (isRenderableTarget(target)) {
            return target;
        }
        if (mc.screen instanceof ChatScreen || mc.screen instanceof NewClickGui
                || mc.screen instanceof PanelClickGui || mc.screen instanceof OldClickGui) {
            return mc.player;
        }
        return null;
    }

    private boolean isRenderableTarget(LivingEntity target) {
        return target != null && target.isAlive() && !target.isDeadOrDying();
    }

    private LivingEntity updateRenderedTarget(LivingEntity liveTarget) {
        long now = System.currentTimeMillis();
        if (this.lastVisibilityUpdateMs == 0L) {
            this.lastVisibilityUpdateMs = now;
        }
        float delta = Mth.clamp((now - this.lastVisibilityUpdateMs) / (float) VISIBILITY_ANIMATION_DURATION_MS,
                0.0f, 1.0f);
        this.lastVisibilityUpdateMs = now;

        if (liveTarget != null) {
            this.renderedTarget = liveTarget;
            this.visibilityProgress = Math.min(1.0f, this.visibilityProgress + delta);
            return this.renderedTarget;
        }
        if (this.renderedTarget == null) {
            this.visibilityProgress = 0.0f;
            return null;
        }
        this.visibilityProgress = Math.max(0.0f, this.visibilityProgress - delta);
        if (this.visibilityProgress <= 0.01f) {
            this.renderedTarget = null;
            resetAnimatedState();
            return null;
        }
        return this.renderedTarget;
    }

    private float resolveHealth(LivingEntity entity) {
        String name = entity.getName().getString();
        Integer score = this.scoreboardHealth.get(scoreKey(BELOW_HEALTH_OBJECTIVE, name));
        if (score == null) {
            score = this.scoreboardHealth.get(scoreKey(HEALTH_OBJECTIVE, name));
        }
        return score == null ? entity.getHealth() + entity.getAbsorptionAmount() : score.floatValue();
    }

    private Color tintColor(Color baseColor, float damageProgress) {
        int greenBlue = Mth.clamp(Math.round(255.0f - 155.0f * damageProgress), 100, 255);
        int red = Mth.clamp(Math.round(baseColor.getRed() + (255 - baseColor.getRed()) * damageProgress), 0, 255);
        int green = Mth.clamp(Math.round(baseColor.getGreen() * greenBlue / 255.0f), 0, 255);
        int blue = Mth.clamp(Math.round(baseColor.getBlue() * greenBlue / 255.0f), 0, 255);
        return new Color(red, green, blue, baseColor.getAlpha());
    }

    private static int argb(Color color, float alphaScale) {
        int alpha = Mth.clamp(Math.round(color.getAlpha() * alphaScale), 0, 255);
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha).getRGB();
    }

    private static float nonNegative(float value) {
        return Math.max(0.0f, value);
    }

    private float updateAnimatedHealth(LivingEntity target, float currentHealth, float maxHealth, float frameTime) {
        int targetId = target.getId();
        if (targetId != this.lastTargetId) {
            this.lastTargetId = targetId;
            this.displayedHealth = currentHealth;
            this.delayedHealth = currentHealth;
            this.lastKnownHealth = currentHealth;
            this.lastKnownMaxHealth = maxHealth;
            this.lastDamageTimeMs = 0L;
        } else {
            if (this.lastKnownHealth >= 0.0f && currentHealth < this.lastKnownHealth) {
                this.lastDamageTimeMs = System.currentTimeMillis();
            }
            float speed = Mth.clamp(frameTime * 10.0f, 0.0f, 1.0f);
            this.displayedHealth = Mth.lerp(speed, this.displayedHealth, currentHealth);
            this.delayedHealth = updateDelayedHealth(currentHealth, frameTime);
            this.lastKnownHealth = currentHealth;
            this.lastKnownMaxHealth = maxHealth;
        }
        this.displayedHealth = Mth.clamp(this.displayedHealth, 0.0f, maxHealth);
        this.delayedHealth = Mth.clamp(this.delayedHealth, 0.0f, maxHealth);
        return Mth.clamp(this.displayedHealth / maxHealth, 0.0f, 1.0f);
    }

    private float updateDelayedHealth(float currentHealth, float frameTime) {
        if (!this.delayBar.getValue() || currentHealth >= this.delayedHealth) {
            return currentHealth;
        }
        if (this.delayWait.getValue()
                && System.currentTimeMillis() - this.lastDamageTimeMs < this.delayTime.getValue().longValue()) {
            return this.delayedHealth;
        }
        float speed = Mth.clamp(frameTime * this.delaySpeed.getValue().floatValue() * 2.0f, 0.0f, 1.0f);
        return Mth.lerp(speed, this.delayedHealth, currentHealth);
    }

    private void resetAnimatedState() {
        this.lastTargetId = Integer.MIN_VALUE;
        this.displayedHealth = 0.0f;
        this.delayedHealth = 0.0f;
        this.lastKnownHealth = -1.0f;
        this.lastKnownMaxHealth = 1.0f;
        this.lastDamageTimeMs = 0L;
    }
}
