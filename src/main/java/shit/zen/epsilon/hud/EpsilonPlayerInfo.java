package shit.zen.epsilon.hud;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.epsilon.util.EpsilonI18n;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.Rectangle;
import shit.zen.render.RoundedRectangle;
import shit.zen.render.RoundedRectShader;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon Player Info port.
 *
 * <p>The Epsilon original rendered through its 26.2 UiTree/TextRenderer/BlurShader stack. This
 * version is rewritten for 1.20.1 using OpenZen's {@link DrawContext}, {@link FontRenderer},
 * {@link RenderUtil} and the existing friend adapter. Columns, defaults and the pop/name-scroll
 * behaviour are kept from the source module.</p>
 */
public class EpsilonPlayerInfo extends HudElement {

    public static EpsilonPlayerInfo INSTANCE;

    private static final String HEADER_PLAYERS_KEY = "epsilon.elements.player info.players";
    private static final String HEADER_DISTANCE_KEY = "epsilon.elements.player info.distance";
    private static final String HEADER_HEALTH_KEY = "epsilon.elements.player info.health";
    private static final String HEADER_POPS_KEY = "epsilon.elements.player info.pops";
    private static final String HEADER_DIRECTION_KEY = "epsilon.elements.player info.direction";
    private static final String EMPTY_TEXT_KEY = "epsilon.elements.player info.empty";

    /**
     * Minecraft 1.20.1 has no EntityEvent.PROTECTED_FROM_DEATH: the totem-of-undying protection
     * event is named TALISMAN_ACTIVATE there (renamed to PROTECTED_FROM_DEATH in newer versions).
     * Both are byte 35, so the 1.20.1 constant preserves the source module's pop counting.
     */
    private static final byte PROTECTED_FROM_DEATH_EVENT = EntityEvent.TALISMAN_ACTIVATE;

    private static final float PANEL_PADDING_X = 8.0f;
    private static final float PANEL_PADDING_Y = 7.0f;
    private static final float HEADER_SCALE = 0.68f;
    private static final float TEXT_SCALE = 0.66f;
    private static final float ROW_HEIGHT = 19.0f;
    private static final float HEAD_SIZE = 14.0f;
    private static final float HEAD_TEXT_GAP = 5.0f;
    private static final float COLUMN_GAP = 12.0f;
    private static final float HEADER_BODY_GAP = 6.0f;
    private static final float NAME_SCROLL_SPEED = 18.0f;
    private static final long NAME_SCROLL_HOLD_MS = 800L;

    private static final int FRIEND_COLOR = new Color(112, 225, 168, 235).getRGB();
    private static final int HEALTH_HIGH_COLOR = new Color(116, 228, 135, 235).getRGB();
    private static final int HEALTH_MEDIUM_COLOR = new Color(238, 201, 47, 235).getRGB();
    private static final int HEALTH_LOW_COLOR = new Color(244, 93, 94, 235).getRGB();

    private final NumberSetting scale = new NumberSetting("Scale", 1.0, 0.5, 2.0, 0.05);
    private final NumberSetting panelWidth = new NumberSetting("Width", 250.0, 200.0, 300.0, 1.0);
    private final BooleanSetting textGlow = new BooleanSetting("Text Glow", true);
    private final NumberSetting glowRadius = new NumberSetting("Glow Radius", 3.0, 0.1, 6.0, 0.1, this.textGlow::getValue);
    private final NumberSetting glowIntensity = new NumberSetting("Glow Intensity", 2, 1, 5, 1, this.textGlow::getValue);
    private final NumberSetting playerRange = new NumberSetting("Range", 128.0, 8.0, 256.0, 1.0);
    private final NumberSetting maxPlayers = new NumberSetting("Max Players", 8, 1, 20, 1);
    private final BooleanSetting showSelf = new BooleanSetting("Show Self", false);
    private final BooleanSetting showHeads = new BooleanSetting("Show Heads", true);
    private final NumberSetting cornerRadius = new NumberSetting("Corner Radius", 6.0, 0.0, 20.0, 0.5);
    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(18, 24, 21, 150));
    private final ColorSetting headerColor = new ColorSetting("Header Color", new Color(255, 255, 255, 240));
    private final ColorSetting textColor = new ColorSetting("Text Color", new Color(240, 243, 241, 230));
    private final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 9.0, 2.0, 32.0, 1.0, this.drawShadow::getValue);
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 90), this.drawShadow::getValue);
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5, 1, 16, 1, this.backgroundBlur::getValue);

    private final Map<String, Float> scoreboardHealth = new ConcurrentHashMap<>();
    private final FontRenderer font = FontPresets.epsilonDefault(28.0f);
    private final Map<UUID, Integer> popCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> nameScrollStartTimes = new HashMap<>();
    private List<PlayerRow> cachedRows = List.of();
    private boolean rowsInitialized;

    public EpsilonPlayerInfo() {
        super("Player Info");
        INSTANCE = this;
        this.setX(4.0f);
        this.setY(48.0f);
        this.setWidth(250.0f);
        this.setHeight(70.0f);
        this.setEnabled(true);
    }

    @Override
    protected void onEnable() {
        clearState();
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        clearState();
        super.onDisable();
    }

    private void clearState() {
        this.popCounts.clear();
        this.nameScrollStartTimes.clear();
        this.cachedRows = List.of();
        this.rowsInitialized = false;
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundSetScorePacket scorePacket) {
            String objective = scorePacket.getObjectiveName();
            if ("health".equalsIgnoreCase(objective) || "belowHealth".equalsIgnoreCase(objective)) {
                this.scoreboardHealth.put(scorePacket.getOwner(), (float) scorePacket.getScore());
            }
            return;
        }
        if (!(event.getPacket() instanceof ClientboundEntityEventPacket packet)
                || packet.getEventId() != PROTECTED_FROM_DEATH_EVENT) {
            return;
        }
        Entity entity = packet.getEntity(mc.level);
        if (entity instanceof AbstractClientPlayer player) {
            this.popCounts.merge(player.getUUID(), 1, Integer::sum);
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            clearState();
            return;
        }
        refreshRows();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        clearState();
    }

    private void refreshRows() {
        this.cachedRows = collectRows();
        this.rowsInitialized = true;
        pruneNameScrollState(this.cachedRows);
    }

    private List<PlayerRow> collectRows() {
        double maxDistanceSquared = Mth.square(this.playerRange.getValue().doubleValue());
        List<AbstractClientPlayer> players = new ArrayList<>();
        for (Player candidate : mc.level.players()) {
            if (!(candidate instanceof AbstractClientPlayer player)) {
                continue;
            }
            if ((!this.showSelf.getValue() && player == mc.player) || player.isRemoved()) {
                continue;
            }
            if (mc.player.distanceToSqr(player) > maxDistanceSquared) {
                continue;
            }
            players.add(player);
        }
        players.sort(Comparator.comparingDouble(mc.player::distanceToSqr));

        int count = Math.min(this.maxPlayers.getValue().intValue(), players.size());
        List<PlayerRow> rows = new ArrayList<>(count);
        int textColorValue = this.textColor.getValue().getRGB();
        for (int i = 0; i < count; i++) {
            AbstractClientPlayer player = players.get(i);
            Float scoreHealth = this.scoreboardHealth.get(player.getName().getString());
            float health = scoreHealth != null
                    ? scoreHealth
                    : player.getHealth() + player.getAbsorptionAmount();
            float maxHealth = Math.max(1.0f, player.getMaxHealth() + Math.max(0.0f, player.getAbsorptionAmount()));
            int distance = Math.round(mc.player.distanceTo(player));
            int direction = Math.round(Mth.wrapDegrees(player.getYRot()));
            rows.add(new PlayerRow(
                    player.getUUID(),
                    player.getSkinTextureLocation(),
                    player.getGameProfile().getName(),
                    distance + "m",
                    String.format(Locale.ROOT, "%.1f", health),
                    Integer.toString(this.popCounts.getOrDefault(player.getUUID(), 0)),
                    Integer.toString(direction),
                    EpsilonFriendManager.isFriend(player) ? FRIEND_COLOR : textColorValue,
                    resolveHealthColor(health / maxHealth)
            ));
        }
        return rows;
    }

    private void pruneNameScrollState(List<PlayerRow> rows) {
        if (this.nameScrollStartTimes.isEmpty()) {
            return;
        }
        Set<UUID> visiblePlayers = new HashSet<>(rows.size());
        for (PlayerRow row : rows) {
            visiblePlayers.add(row.playerId());
        }
        this.nameScrollStartTimes.keySet().retainAll(visiblePlayers);
    }

    private Layout createLayout(List<PlayerRow> rows) {
        float scale = Math.max(0.0f, this.scale.getValue().floatValue());
        float headerScale = HEADER_SCALE * scale;
        float textScale = TEXT_SCALE * scale;
        float paddingX = PANEL_PADDING_X * scale;
        float paddingY = PANEL_PADDING_Y * scale;
        float rowHeight = ROW_HEIGHT * scale;
        float headSize = this.showHeads.getValue() ? HEAD_SIZE * scale : 0.0f;
        float headTextGap = this.showHeads.getValue() ? HEAD_TEXT_GAP * scale : 0.0f;
        float columnGap = COLUMN_GAP * scale;
        float headerBodyGap = HEADER_BODY_GAP * scale;

        float headerLineHeight = Math.max(0.0f, this.font.getMetrics().getLineHeight());
        float distanceWidth = Math.max(0.0f, this.font.getWidth(EpsilonI18n.get(HEADER_DISTANCE_KEY, "Distance")) * headerScale);
        float healthWidth = Math.max(0.0f, this.font.getWidth(EpsilonI18n.get(HEADER_HEALTH_KEY, "Health")) * headerScale);
        float popsWidth = Math.max(0.0f, this.font.getWidth(EpsilonI18n.get(HEADER_POPS_KEY, "Pops")) * headerScale);
        float directionWidth = Math.max(0.0f, this.font.getWidth(EpsilonI18n.get(HEADER_DIRECTION_KEY, "Dir")) * headerScale);

        for (PlayerRow row : rows) {
            distanceWidth = Math.max(distanceWidth, Math.max(0.0f, this.font.getWidth(row.distance()) * textScale));
            healthWidth = Math.max(healthWidth, Math.max(0.0f, this.font.getWidth(row.health()) * textScale));
            popsWidth = Math.max(popsWidth, Math.max(0.0f, this.font.getWidth(row.pops()) * textScale));
            directionWidth = Math.max(directionWidth, Math.max(0.0f, this.font.getWidth(row.direction()) * textScale));
        }

        float panelWidth = Math.max(0.0f, this.panelWidth.getValue().floatValue() * scale);
        float tableWidth = Math.max(0.0f, panelWidth - paddingX * 2.0f);
        float nameWidth = Math.max(0.0f, tableWidth - distanceWidth - healthWidth - popsWidth - directionWidth - columnGap * 4.0f);
        float headerHeight = Math.max(0.0f, headerLineHeight * headerScale);
        float bodyHeight = Math.max(0.0f, Math.max(1, rows.size()) * rowHeight);
        float panelHeight = Math.max(0.0f, paddingY * 2.0f + headerHeight + headerBodyGap + bodyHeight);

        return new Layout(scale, headerScale, textScale, paddingX, paddingY, rowHeight, headSize,
                headTextGap, columnGap, headerBodyGap, headerHeight, nameWidth, distanceWidth,
                healthWidth, popsWidth, directionWidth, tableWidth, panelWidth, panelHeight);
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        // All drawing uses the Gl-render DrawContext; there is nothing to add to the GuiGraphics pass.
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!this.rowsInitialized) {
            refreshRows();
        }
        List<PlayerRow> rows = this.cachedRows;
        Layout layout = createLayout(rows);
        setWidth(layout.panelWidth());
        setHeight(layout.panelHeight());

        DrawContext drawContext = event.drawContext();
        float panelX = x;
        float panelY = y;
        float panelRadius = Math.max(0.0f, this.cornerRadius.getValue().floatValue() * layout.scale());

        float blurStrength = Math.max(0.0f, this.blurStrength.getValue().floatValue());
        if (this.backgroundBlur.getValue() && blurStrength > 0.0f) {
            RenderUtil.drawBlurredRect(drawContext.getPoseStack(), panelX, panelY, layout.panelWidth(),
                    layout.panelHeight(), panelRadius, blurStrength, 1.0f, 0);
        }
        if (this.drawShadow.getValue()) {
            float shadowBlur = Math.max(0.0f, this.shadowBlur.getValue().floatValue() * layout.scale());
            drawContext.drawBlurredRoundedRect(
                    RoundedRectangle.ofXYWHR(panelX, panelY, layout.panelWidth(), layout.panelHeight(), panelRadius),
                    0.0f, 0.0f, shadowBlur, 0.0f, this.shadowColor.getValue().getRGB());
        }
        drawContext.drawRoundedRect(
                RoundedRectangle.ofXYWHR(panelX, panelY, layout.panelWidth(), layout.panelHeight(), panelRadius),
                new Paint().setColor(this.backgroundColor.getValue().getRGB()));

        drawHeaders(drawContext, layout, panelX, panelY);

        float dividerY = panelY + layout.paddingY() + layout.headerHeight() + layout.headerBodyGap() * 0.5f;
        drawContext.drawRectXYWH(panelX + layout.paddingX(), dividerY, layout.tableWidth(),
                Math.max(0.5f, layout.scale() * 0.75f),
                new Paint().setColor(withAlpha(this.headerColor.getValue(), 0.14f)));

        float rowY = panelY + layout.paddingY() + layout.headerHeight() + layout.headerBodyGap();
        if (rows.isEmpty()) {
            String emptyText = EpsilonI18n.get(EMPTY_TEXT_KEY, "No players nearby");
            float emptyWidth = Math.max(0.0f, this.font.getWidth(emptyText) * layout.textScale());
            float emptyX = panelX + (layout.panelWidth() - emptyWidth) * 0.5f;
            float emptyY = rowY + (layout.rowHeight() - lineHeight(layout.textScale())) * 0.5f;
            drawText(drawContext, emptyText, emptyX, emptyY, layout.textScale(),
                    withAlpha(this.textColor.getValue(), 0.72f));
            return;
        }

        for (PlayerRow row : rows) {
            drawRow(drawContext, layout, row, panelX, rowY);
            rowY += layout.rowHeight();
        }
    }

    public void onSettings() {
        // OpenZen renders the registered settings generically; no custom settings screen is needed.
    }

    private void drawHeaders(DrawContext drawContext, Layout layout, float panelX, float panelY) {
        float x = panelX + layout.paddingX();
        float y = panelY + layout.paddingY();
        int color = this.headerColor.getValue().getRGB();

        drawText(drawContext, EpsilonI18n.get(HEADER_PLAYERS_KEY, "Players"), x, y, layout.headerScale(), color);
        x += layout.nameWidth() + layout.columnGap();
        drawText(drawContext, EpsilonI18n.get(HEADER_DISTANCE_KEY, "Distance"), x, y, layout.headerScale(), color);
        x += layout.distanceWidth() + layout.columnGap();
        drawText(drawContext, EpsilonI18n.get(HEADER_HEALTH_KEY, "Health"), x, y, layout.headerScale(), color);
        x += layout.healthWidth() + layout.columnGap();
        drawText(drawContext, EpsilonI18n.get(HEADER_POPS_KEY, "Pops"), x, y, layout.headerScale(), color);
        x += layout.popsWidth() + layout.columnGap();
        drawText(drawContext, EpsilonI18n.get(HEADER_DIRECTION_KEY, "Dir"), x, y, layout.headerScale(), color);
    }

    private void drawRow(DrawContext drawContext, Layout layout, PlayerRow row, float panelX, float rowY) {
        float x = panelX + layout.paddingX();
        float textY = rowY + (layout.rowHeight() - lineHeight(layout.textScale())) * 0.5f;
        int textColorValue = this.textColor.getValue().getRGB();

        if (this.showHeads.getValue()) {
            float headY = rowY + (layout.rowHeight() - layout.headSize()) * 0.5f;
            drawHead(drawContext, row.skinTexture(), x, headY, layout.headSize(), layout.headSize() * 0.12f);
            x += layout.headSize() + layout.headTextGap();
        }

        float nameTextWidth = Math.max(0.0f, layout.nameWidth() - layout.headSize() - layout.headTextGap());
        float fullNameWidth = this.font.getWidth(row.name()) * layout.textScale();
        if (nameTextWidth > 0.0f && fullNameWidth > nameTextWidth) {
            float overflow = fullNameWidth - nameTextWidth;
            float scrollOffset = getNameScrollOffset(row.playerId(), overflow, layout.scale());
            drawContext.save();
            drawContext.clipRect(Rectangle.ofXYWH(x, rowY, nameTextWidth, layout.rowHeight()), true);
            drawText(drawContext, row.name(), x - scrollOffset, textY, layout.textScale(), row.nameColor());
            drawContext.restore();
        } else {
            this.nameScrollStartTimes.remove(row.playerId());
            if (nameTextWidth > 0.0f) {
                drawText(drawContext, row.name(), x, textY, layout.textScale(), row.nameColor());
            }
        }

        x = panelX + layout.paddingX() + layout.nameWidth() + layout.columnGap();
        drawText(drawContext, row.distance(), x, textY, layout.textScale(), textColorValue);
        x += layout.distanceWidth() + layout.columnGap();
        drawText(drawContext, row.health(), x, textY, layout.textScale(), row.healthColor());
        x += layout.healthWidth() + layout.columnGap();
        drawText(drawContext, row.pops(), x, textY, layout.textScale(), textColorValue);
        x += layout.popsWidth() + layout.columnGap();
        drawText(drawContext, row.direction(), x, textY, layout.textScale(), textColorValue);
    }

    private float lineHeight(float textScale) {
        return Math.max(1.0f, this.font.getMetrics().getLineHeight()) * textScale;
    }

    private int resolveHealthColor(float ratio) {
        if (ratio > 0.75f) {
            return HEALTH_HIGH_COLOR;
        }
        if (ratio > 0.35f) {
            return HEALTH_MEDIUM_COLOR;
        }
        return HEALTH_LOW_COLOR;
    }

    private int withAlpha(Color color, float multiplier) {
        int alpha = Mth.clamp(Math.round(color.getAlpha() * multiplier), 0, 255);
        return alpha << 24 | (color.getRGB() & 0xFFFFFF);
    }

    private float getNameScrollOffset(UUID playerId, float overflow, float scale) {
        long now = System.currentTimeMillis();
        long startedAt = this.nameScrollStartTimes.computeIfAbsent(playerId, ignored -> now);
        double travelDurationMs = overflow / (NAME_SCROLL_SPEED * scale) * 1000.0;
        double cycleDurationMs = NAME_SCROLL_HOLD_MS * 2.0 + travelDurationMs * 2.0;
        double phase = (now - startedAt) % cycleDurationMs;

        if (phase < NAME_SCROLL_HOLD_MS) {
            return 0.0f;
        }
        phase -= NAME_SCROLL_HOLD_MS;
        if (phase < travelDurationMs) {
            return (float) (overflow * phase / travelDurationMs);
        }
        phase -= travelDurationMs;
        if (phase < NAME_SCROLL_HOLD_MS) {
            return overflow;
        }
        phase -= NAME_SCROLL_HOLD_MS;
        return overflow - (float) (overflow * phase / travelDurationMs);
    }

    private void drawText(DrawContext drawContext, String text, float x, float y, float textScale, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (this.textGlow.getValue()) {
            float radius = Math.max(0.0f, this.glowRadius.getValue().floatValue() * textScale);
            int passes = Math.max(1, this.glowIntensity.getValue().intValue());
            int glowAlpha = Math.max(8, ((color >>> 24) & 0xFF) / (passes + 1));
            int glowColor = glowAlpha << 24 | (color & 0xFFFFFF);
            for (int i = 0; i < passes; i++) {
                double angle = Math.PI * 2.0 * i / passes;
                drawTextPlain(drawContext, text,
                        x + (float) (Math.cos(angle) * radius),
                        y + (float) (Math.sin(angle) * radius),
                        textScale, glowColor);
            }
        }
        drawTextPlain(drawContext, text, x, y, textScale, color);
    }

    private void drawTextPlain(DrawContext drawContext, String text, float x, float y, float textScale, int color) {
        drawContext.save();
        drawContext.translate(x, y);
        drawContext.scale(textScale, textScale);
        drawContext.drawString(text, 0.0f, 0.0f, this.font, new Paint().setColor(color));
        drawContext.restore();
    }

    private void drawHead(DrawContext drawContext, ResourceLocation skinTexture, float x, float y, float size, float radius) {
        float headSize = Math.max(0.0f, size);
        float headRadius = Math.max(0.0f, radius);
        if (headSize <= 0.0f || skinTexture == null) {
            return;
        }
        AbstractTexture texture = mc.getTextureManager().getTexture(skinTexture);
        if (texture == null) {
            return;
        }
        int packedColor = 0xFF000000 | 0xFFFFFF;
        Matrix4f pose = drawContext.getPoseStack().last().pose();
        RoundedRectShader shader = DrawContext.getRoundedRectShader();
        shader.drawTextured(pose, x, y, x + headSize, y + headSize, headRadius, headRadius, headRadius, headRadius,
                packedColor, texture.getId(), 0.125f, 0.125f, 0.25f, 0.25f);
        shader.drawTextured(pose, x, y, x + headSize, y + headSize, headRadius, headRadius, headRadius, headRadius,
                packedColor, texture.getId(), 0.625f, 0.125f, 0.75f, 0.25f);
    }

    private record PlayerRow(
            UUID playerId,
            ResourceLocation skinTexture,
            String name,
            String distance,
            String health,
            String pops,
            String direction,
            int nameColor,
            int healthColor
    ) {
    }

    private record Layout(
            float scale,
            float headerScale,
            float textScale,
            float paddingX,
            float paddingY,
            float rowHeight,
            float headSize,
            float headTextGap,
            float columnGap,
            float headerBodyGap,
            float headerHeight,
            float nameWidth,
            float distanceWidth,
            float healthWidth,
            float popsWidth,
            float directionWidth,
            float tableWidth,
            float panelWidth,
            float panelHeight
    ) {
    }
}
