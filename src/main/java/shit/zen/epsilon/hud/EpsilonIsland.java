package shit.zen.epsilon.hud;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.epsilon.modules.impl.player.EpsilonTimer;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.Rectangle;
import shit.zen.render.RoundedRectShader;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.BlockUtil;
import shit.zen.utils.game.ItemUtil;
import shit.zen.utils.render.RenderUtil;
import shit.zen.utils.math.Easings;

/**
 * Port of Epsilon's Island HUD to MC 1.20.1 / OpenZen.
 *
 * <p>Epsilon kept one panel (a "land instance") at a time in its HudModule and morphed the
 * container between the target, scaffold-block and timer-balance panels. The same state
 * machine, priorities, animations and layout constants are reproduced here with
 * {@link DrawContext}, {@link FontRenderer} and OpenZen's real module/inventory state.</p>
 *
 * <p>The 26.2 source also runs higher-priority TabList (priority 5) and Windows/x64 SMTC Music
 * (priority 1) land instances plus an idle watermark. The tab-list takeover, SMTC service and
 * icon font have no 1.20.1 equivalent, so those panels and the text-glitch effect are documented
 * here instead of being faked. The palette still mirrors the source, including its status colors
 * used by the unported latency watermark.</p>
 */
public class EpsilonIsland extends HudElement {

    public static EpsilonIsland INSTANCE;

    private static final int TEXT_PRIMARY = argb(246, 248, 252, 245);
    private static final int TEXT_SECONDARY = argb(207, 216, 230, 220);
    private static final int TEXT_MUTED = argb(153, 166, 184, 190);
    private static final int ACCENT = argb(111, 224, 211, 255);
    private static final int ACCENT_ALT = argb(157, 166, 255, 255);
    private static final int SUCCESS = argb(111, 224, 153, 255);
    private static final int TRACK = argb(255, 255, 255, 48);
    private static final int WHITE = 0xFFFFFFFF;
    // Source IslandPalette status colors; used by the unported latency watermark in 26.2.
    private static final int WARNING = argb(244, 201, 105, 255);
    private static final int DANGER = argb(245, 125, 142, 255);
    private static final float BASE_WIDTH = 154.0f;
    private static final float BASE_HEIGHT = 24.0f;

    private static final float PADDING = 8.0f;
    private static final float MIN_WIDTH = 160.0f;
    private static final float HEAD_SIZE = 36.0f;
    private static final float HEAD_GAP = 6.0f;
    private static final float ICON_SIZE = 16.0f;
    private static final float ICON_RIGHT_PADDING = 12.0f;
    private static final float ICON_TOP_OFFSET = 4.0f;
    private static final float NAME_ICON_GAP = 4.0f;
    private static final float BAR_HEIGHT = 4.0f;
    private static final float HEALTH_ROW_GAP = 6.0f;
    private static final float HEALTH_TEXT_INSET = 10.0f;
    private static final float HEALTH_BAR_GAP = 5.0f;

    private static final float BLOCK_PADDING = 6.0f;
    private static final float BLOCK_ICON_SIZE = 26.0f;
    private static final float BLOCK_GAP = 6.0f;
    private static final float BLOCK_RING_SIZE = 26.0f;
    private static final float BLOCK_RING_STROKE = 2.5f;
    private static final float DIGIT_ROLL_STEP = 9.0f;
    private static final float SPIN_DEGREES_PER_SECOND = 240.0f;

    private static final float BALANCE_PADDING = 6.0f;
    private static final String BALANCE_TITLE = "Timer Balance";
    private static final float BALANCE_GAP = 5.0f;

    private final BooleanSetting targetHud = new BooleanSetting("Target", true);
    private final BooleanSetting scaffoldBlocks = new BooleanSetting("Scaffold Blocks", true);
    private final BooleanSetting timerBalance = new BooleanSetting("Timer Balance", true);
    // Source also exposes "Tab List" (priority 5) and "Music" (Windows/x64 SMTC, priority 1).
    // MC 1.20.1 has neither the 26.2 tab-list takeover hook nor SmtcService, so no fake settings.
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5.0, 1.0, 20.0, 1.0, this.backgroundBlur::getValue);
    public final ColorSetting backgroundColor = new ColorSetting("Background Color", new java.awt.Color(15, 15, 15, 50));
    public final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true);
    public final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 10.0, 2.0, 32.0, 1.0, this.drawShadow::getValue);
    public final ColorSetting shadowColor = new ColorSetting("Shadow Color", new java.awt.Color(255, 255, 255, 110), this.drawShadow::getValue);
    public final BooleanSetting outline = new BooleanSetting("Outline", false);
    public final NumberSetting outlineWidth = new NumberSetting("Outline Width", 1.0, 0.1, 3.0, 0.1, this.outline::getValue);
    public final ColorSetting outlineColor = new ColorSetting("Outline Color", new java.awt.Color(0, 0, 0, 125));

    private final Map<String, Float> scoreboardHealth = new ConcurrentHashMap<>();
    private final FloatAnim widthAnim = new FloatAnim(BASE_WIDTH, 220.0f, true);
    private final FloatAnim heightAnim = new FloatAnim(BASE_HEIGHT, 220.0f, true);
    private final FloatAnim radiusAnim = new FloatAnim(1.0f, 160.0f);
    private final FloatAnim contentAlpha = new FloatAnim(0.0f, 90.0f);
    private final FloatAnim countAnim = new FloatAnim(0.0f, 560.0f);
    private final FloatAnim blockProgress = new FloatAnim(0.0f, 100.0f);
    private final FloatAnim balanceProgress = new FloatAnim(0.0f, 200.0f);

    private final FontRenderer nameFont = FontPresets.epsilonDefault(35.0f);
    private final FontRenderer infoFont = FontPresets.epsilonDefault(28.0f);
    private final FontRenderer healthFont = FontPresets.epsilonDefault(25.0f);
    private final FontRenderer balanceFont = FontPresets.epsilonDefault(28.0f);
    private final FontRenderer countFont = FontPresets.epsilonDefault(22.0f);

    private Panel panel = Panel.NONE;
    private long lastFrameMs;
    private LivingEntity target;
    private long targetLostMs;
    private float healthWidth;
    private boolean healthInitialized;
    private int maxBlocks = 1;
    private int blockFrom;
    private int blockTo;
    private float spinAngleDeg;
    private long balance;
    private long maxBalance = 1L;
    private net.minecraft.client.renderer.texture.TextureAtlasSprite blockIconSprite;
    private int blockIconTint = 0xFFFFFFFF;
    private long blockIconRefreshMs;

    public EpsilonIsland() {
        super("Island");
        INSTANCE = this;
        this.setWidth(BASE_WIDTH);
        this.setHeight(BASE_HEIGHT);
    }

    @Override
    protected void onEnable() {
        this.lastFrameMs = 0L;
        super.onEnable();
    }

    @Override
    protected void onDisable() {
        this.target = null;
        this.panel = Panel.NONE;
        this.contentAlpha.jump(0.0f, 0L);
        super.onDisable();
    }

    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        // Island is drawn in the GUI pass, where DrawContext is available.
    }

    public void onSettings() {
        // Settings are registered by ModuleManager.
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundSetScorePacket packet) {
            String objective = packet.getObjectiveName();
            if ("health".equalsIgnoreCase(objective) || "belowHealth".equalsIgnoreCase(objective)) {
                this.scoreboardHealth.put(packet.getOwner(), (float) packet.getScore());
            }
        }
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        long now = System.currentTimeMillis();
        float elapsedMs = this.lastFrameMs == 0L ? 16.0f : Mth.clamp((float) (now - this.lastFrameMs), 0.0f, 100.0f);
        this.lastFrameMs = now;
        update(now, elapsedMs);

        float width = Math.max(0.0f, this.widthAnim.get(now));
        float height = Math.max(0.0f, this.heightAnim.get(now));
        float alpha = this.contentAlpha.get(now);
        if (width < 1.0f || height < 1.0f || alpha <= 0.001f) {
            return;
        }

        DrawContext drawContext = event.drawContext();
        float radius = Math.min(width, height) * 0.4f * Mth.clamp(this.radiusAnim.get(now), 0.0f, 1.0f);
        radius = Math.max(0.0f, Math.min(radius, Math.min(width, height) * 0.5f));

        // Source LandRenderer emits blur -> shadow -> roundRect -> outline before the panel
        // content. Draw the shell ahead of the content clip so its shadow can extend past
        // the panel; HudManager supplies GUI-scaled coordinates, so scale here is 1:1.
        drawShell(drawContext, x, y, width, height, radius, alpha);
        drawContext.save();
        drawContext.translate(x, y);
        drawContext.clipRoundedRect(RoundedRectangle.ofXYWHR(0.0f, 0.0f, width, height, radius), true);
        if (this.panel == Panel.BLOCKS) {
            drawBlocks(drawContext, width, height, alpha, now);
        } else if (this.panel == Panel.TARGET) {
            drawTarget(drawContext, width, height, alpha);
        } else if (this.panel == Panel.BALANCE) {
            drawBalance(drawContext, width, height, alpha, now);
        }
        drawContext.restore();

        this.setWidth(width);
        this.setHeight(height);
    }

    private void update(long now, float elapsedMs) {
        updateTarget(now);

        boolean blocksActive = this.scaffoldBlocks.getValue()
                && EpsilonScaffold.INSTANCE != null && EpsilonScaffold.INSTANCE.isEnabled();
        int blockCount = blocksActive ? Math.max(0, ItemUtil.countBlocks()) : 0;
        boolean balanceActive = isBalanceActive();
        if (balanceActive) {
            EpsilonTimer timer = EpsilonTimer.INSTANCE;
            this.balance = Math.max(0L, timer.getBalanceTime());
            this.maxBalance = Math.max(1L, timer.getMaxBalance());
        }

        Panel next = blocksActive ? Panel.BLOCKS
                : this.target != null ? Panel.TARGET
                : balanceActive ? Panel.BALANCE
                : Panel.NONE;
        if (next != this.panel) {
            this.panel = next;
            if (next == Panel.BLOCKS) {
                this.maxBlocks = Math.max(1, blockCount);
                this.blockFrom = blockCount;
                this.blockTo = blockCount;
                this.countAnim.jump(blockCount, now);
                this.blockProgress.jump(Mth.clamp(blockCount / (float) this.maxBlocks, 0.0f, 1.0f), now);
            } else if (next == Panel.BALANCE) {
                this.balanceProgress.jump(Mth.clamp((float) this.balance / this.maxBalance, 0.0f, 1.0f), now);
            } else if (next == Panel.TARGET) {
                this.healthInitialized = false;
            }
        }

        float targetWidth = BASE_WIDTH;
        float targetHeight = BASE_HEIGHT;
        float targetRadius = 1.0f;
        if (this.panel == Panel.BLOCKS) {
            targetWidth = BLOCK_PADDING * 2.0f + BLOCK_ICON_SIZE + BLOCK_GAP + BLOCK_RING_SIZE;
            targetHeight = BLOCK_PADDING * 2.0f + Math.max(BLOCK_ICON_SIZE, BLOCK_RING_SIZE);
            targetRadius = 1.0f;
            updateBlocks(now, elapsedMs, blockCount);
        } else if (this.panel == Panel.TARGET) {
            float[] size = targetSize();
            targetWidth = size[0];
            targetHeight = size[1];
            targetRadius = 0.5f;
            updateHealth(targetWidth);
        } else if (this.panel == Panel.BALANCE) {
            float titleWidth = this.balanceFont.getWidth(BALANCE_TITLE);
            float valueWidth = this.balanceFont.getWidth(this.balance + "ms");
            targetWidth = Math.max(100.0f, BALANCE_PADDING * 2.0f + titleWidth + BALANCE_GAP + valueWidth);
            targetHeight = BALANCE_PADDING * 2.0f + this.balanceFont.getMetrics().getLineHeight()
                    + BALANCE_GAP + BAR_HEIGHT;
            targetRadius = 0.5f;
            this.balanceProgress.set(Mth.clamp((float) this.balance / this.maxBalance, 0.0f, 1.0f), now);
        }

        this.widthAnim.set(targetWidth, now);
        this.heightAnim.set(targetHeight, now);
        this.radiusAnim.set(targetRadius, now);
        this.contentAlpha.set(this.panel == Panel.NONE ? 0.0f : 1.0f, now);
    }

    private void updateTarget(long now) {
        LivingEntity next = null;
        if (this.targetHud.getValue()) {
            if (EpsilonKillAura.INSTANCE != null && EpsilonKillAura.INSTANCE.isEnabled()
                    && EpsilonKillAura.INSTANCE.target != null) {
                next = EpsilonKillAura.INSTANCE.target;
            } else if (mc.screen instanceof ChatScreen) {
                next = mc.player;
            }
        }

        if (next != null) {
            this.targetLostMs = 0L;
            if (this.target != next) {
                this.target = next;
                this.healthInitialized = false;
            }
        } else if (this.target != null && this.targetLostMs == 0L) {
            this.targetLostMs = now;
        }
        if (this.targetLostMs != 0L && now - this.targetLostMs >= 1200L) {
            this.target = null;
            this.targetLostMs = 0L;
        }
    }

    private boolean isBalanceActive() {
        EpsilonTimer timer = EpsilonTimer.INSTANCE;
        if (!this.timerBalance.getValue() || timer == null || !timer.isEnabled()) {
            return false;
        }
        return timer.isReleasing()
                || Math.max(0L, timer.getBalanceTime()) < Math.max(1L, timer.getMaxBalance());
    }

    private void updateBlocks(long now, float elapsedMs, int count) {
        this.blockProgress.set(Mth.clamp(count / (float) this.maxBlocks, 0.0f, 1.0f), now);
        if (count != this.blockTo) {
            this.blockFrom = Math.round(this.countAnim.get(now));
            this.blockTo = count;
            this.countAnim.set(count, now);
        } else if (this.blockFrom != this.blockTo && Math.round(this.countAnim.get(now)) == this.blockTo) {
            this.blockFrom = this.blockTo;
        }
        this.spinAngleDeg = (this.spinAngleDeg + SPIN_DEGREES_PER_SECOND
                * Mth.clamp(elapsedMs / 1000.0f, 0.0f, 0.05f)) % 360.0f;
        ItemStack icon = iconStack();
        if (this.blockIconSprite == null || now - this.blockIconRefreshMs >= 350L) {
            this.blockIconRefreshMs = now;
            this.blockIconSprite = null;
            this.blockIconTint = 0xFFFFFFFF;
            if (mc.level != null && mc.player != null && !icon.isEmpty()
                    && icon.getItem() instanceof BlockItem blockItem) {
                net.minecraft.world.level.block.state.BlockState state = blockItem.getBlock().defaultBlockState();
                this.blockIconSprite = mc.getModelManager().getBlockModelShaper().getParticleIcon(state);
                int tint = mc.getBlockColors().getColor(state, mc.level, mc.player.blockPosition(), 0);
                if (tint != 0) {
                    this.blockIconTint = tint;
                }
            }
        }
    }

    private void updateHealth(float panelWidth) {
        LivingEntity entity = this.target;
        if (entity == null) {
            return;
        }
        float maxHealth = Math.max(1.0f, entity.getMaxHealth() + Math.max(0.0f, entity.getAbsorptionAmount()));
        float health = getHealth(entity);
        float healthTextWidth = this.healthFont.getWidth(formatHealth(health));
        float maxHealthTextWidth = this.healthFont.getWidth(formatHealth(maxHealth));
        float maxBarWidth = Math.max(1.0f, panelWidth - HEALTH_TEXT_INSET * 2.0f
                - healthTextWidth - maxHealthTextWidth - HEALTH_BAR_GAP * 2.0f);
        float current = Math.max(1.0f, maxBarWidth * Mth.clamp(health / maxHealth, 0.0f, 1.0f));
        if (!this.healthInitialized) {
            this.healthWidth = current;
            this.healthInitialized = true;
        } else {
            this.healthWidth = moveTowards(this.healthWidth, current, maxBarWidth * 0.04f);
        }
    }

    private float[] targetSize() {
        LivingEntity entity = this.target;
        if (entity == null) {
            return new float[]{MIN_WIDTH, PADDING * 2.0f + HEAD_SIZE + HEALTH_ROW_GAP + BAR_HEIGHT};
        }
        float nameWidth = this.nameFont.getWidth(entity.getName().getString());
        float desired = PADDING + HEAD_SIZE + HEAD_GAP + nameWidth + NAME_ICON_GAP + ICON_SIZE + ICON_RIGHT_PADDING;
        float screenMaxWidth = mc.getWindow().getGuiScaledWidth() - 50.0f;
        float width = Mth.clamp(desired, MIN_WIDTH, Math.max(MIN_WIDTH, screenMaxWidth));
        float healthRowHeight = Math.max(BAR_HEIGHT, this.healthFont.getMetrics().getLineHeight());
        return new float[]{width, PADDING * 2.0f + HEAD_SIZE + HEALTH_ROW_GAP + healthRowHeight};
    }

    private void drawShell(DrawContext drawContext, float x, float y, float width, float height,
                           float radius, float alpha) {
        float shellWidth = Math.max(0.0f, width);
        float shellHeight = Math.max(0.0f, height);
        float shellRadius = Math.max(0.0f, Math.min(radius, Math.min(shellWidth, shellHeight) * 0.5f));
        if (this.backgroundBlur.getValue()) {
            RenderUtil.drawBlurredRect(drawContext.getPoseStack(), x, y, shellWidth, shellHeight, shellRadius,
                    Math.max(0.0f, this.blurStrength.getValue().floatValue()), 1.0f, 0);
        }
        RoundedRectangle shape = RoundedRectangle.ofXYWHR(x, y, shellWidth, shellHeight, shellRadius);
        if (this.drawShadow.getValue()) {
            java.awt.Color color = this.shadowColor.getValue();
            if (color != null && color.getAlpha() > 0) {
                drawContext.drawBlurredRoundedRect(shape, 0.0f, 0.0f,
                        Math.max(0.0f, this.shadowBlur.getValue().floatValue()), 1.0f,
                        withAlpha(color.getRGB(), alpha));
            }
        }
        try (Paint paint = new Paint()) {
            java.awt.Color color = this.backgroundColor.getValue();
            paint.setColor(color == null ? 0 : withAlpha(color.getRGB(), alpha));
            drawContext.drawRoundedRect(shape, paint);
        }
        if (this.outline.getValue()) {
            java.awt.Color color = this.outlineColor.getValue();
            if (color != null && color.getAlpha() > 0) {
                try (Paint paint = new Paint()) {
                    paint.setColor(withAlpha(color.getRGB(), alpha));
                    paint.setStrokeCap(Paint.StrokeCap.STROKE);
                    paint.setStrokeWidth(Math.max(0.0f, this.outlineWidth.getValue().floatValue()));
                    drawContext.drawRoundedRect(shape, paint);
                }
            }
        }
    }

    private void drawTarget(DrawContext drawContext, float width, float height, float alpha) {
        LivingEntity entity = this.target;
        if (entity == null) {
            return;
        }

        float headX = PADDING;
        float headY = PADDING;
        float headRadius = Math.max(0.0f, HEAD_SIZE * 0.22f);
        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(argb(0, 0, 0, 48), alpha));
            drawContext.drawRoundedRect(
                    RoundedRectangle.ofXYWHR(headX, headY, HEAD_SIZE, HEAD_SIZE, headRadius), paint);
        }
        if (entity instanceof AbstractClientPlayer player) {
            ResourceLocation skin = player.getSkinTextureLocation();
            AbstractTexture texture = skin == null ? null : mc.getTextureManager().getTexture(skin);
            if (texture != null) {
                Matrix4f pose = drawContext.getPoseStack().last().pose();
                RoundedRectShader shader = DrawContext.getRoundedRectShader();
                int tint = withAlpha(WHITE, alpha);
                shader.drawTextured(pose, headX, headY, headX + HEAD_SIZE, headY + HEAD_SIZE,
                        headRadius, headRadius, headRadius, headRadius, tint, texture.getId(),
                        0.125f, 0.125f, 0.25f, 0.25f);
                shader.drawTextured(pose, headX, headY, headX + HEAD_SIZE, headY + HEAD_SIZE,
                        headRadius, headRadius, headRadius, headRadius, tint, texture.getId(),
                        0.625f, 0.125f, 0.75f, 0.25f);
            }
        }

        float textX = headX + HEAD_SIZE + HEAD_GAP;
        float iconX = width - ICON_SIZE - ICON_RIGHT_PADDING;
        drawText(drawContext, entity.getName().getString(), textX, headY + 2.0f,
                this.nameFont, withAlpha(TEXT_PRIMARY, alpha));
        String distance = String.format(Locale.ROOT, "distance: %.1f", mc.player.distanceTo(entity));
        drawText(drawContext, distance, textX, headY + 2.0f + this.nameFont.getMetrics().getLineHeight() + 3.0f,
                this.infoFont, withAlpha(TEXT_MUTED, alpha));
        drawTargetIcon(drawContext, iconX + ICON_SIZE * 0.5f,
                headY + ICON_TOP_OFFSET + ICON_SIZE * 0.5f, alpha);

        float maxHealth = Math.max(1.0f, entity.getMaxHealth() + Math.max(0.0f, entity.getAbsorptionAmount()));
        float health = getHealth(entity);
        String healthText = formatHealth(health);
        String maxHealthText = formatHealth(maxHealth);
        float healthTextHeight = this.healthFont.getMetrics().getLineHeight();
        float healthTextWidth = this.healthFont.getWidth(healthText);
        float maxHealthTextWidth = this.healthFont.getWidth(maxHealthText);
        float healthRowHeight = Math.max(BAR_HEIGHT, healthTextHeight);
        float healthRowY = headY + HEAD_SIZE + HEALTH_ROW_GAP;
        float healthY = healthRowY + (healthRowHeight - healthTextHeight) * 0.5f;

        float barX = HEALTH_TEXT_INSET + healthTextWidth + HEALTH_BAR_GAP;
        float barRight = width - HEALTH_TEXT_INSET - maxHealthTextWidth - HEALTH_BAR_GAP;
        float barWidth = Math.max(1.0f, barRight - barX);
        float barY = healthRowY + (healthRowHeight - BAR_HEIGHT) * 0.5f;
        float barRadius = Math.max(0.0f, BAR_HEIGHT * 0.5f);

        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(TRACK, alpha));
            drawContext.drawRoundedRect(
                    RoundedRectangle.ofXYWHR(barX, barY, barWidth, BAR_HEIGHT, barRadius), paint);
            float filled = Mth.clamp(barWidth, 0.0f, this.healthWidth);
            if (filled > 0.0f) {
                paint.setGradCoords(new Paint.GradientCoords(barX, barY, barX + filled, barY,
                        withAlpha(ACCENT, alpha), withAlpha(SUCCESS, alpha)));
                drawContext.drawRoundedRect(
                        RoundedRectangle.ofXYWHR(barX, barY, filled, BAR_HEIGHT, barRadius), paint);
            }
        }
        drawText(drawContext, healthText, HEALTH_TEXT_INSET, healthY,
                this.healthFont, withAlpha(TEXT_SECONDARY, alpha));
        drawText(drawContext, maxHealthText, width - HEALTH_TEXT_INSET - maxHealthTextWidth, healthY,
                this.healthFont, withAlpha(TEXT_SECONDARY, alpha));
    }

    private void drawTargetIcon(DrawContext drawContext, float centerX, float centerY, float alpha) {
        float radius = Math.max(0.0f, ICON_SIZE * 0.34f);
        int color = withAlpha(ACCENT, alpha);
        try (Paint paint = new Paint()) {
            paint.setColor(color);
            paint.setStrokeCap(Paint.StrokeCap.STROKE);
            paint.setStrokeWidth(1.4f);
            drawContext.drawArc(centerX - radius, centerY - radius,
                    centerX + radius, centerY + radius, 0.0f, 360.0f, true, paint);
        }
        try (Paint paint = new Paint()) {
            paint.setColor(color);
            float tick = radius + 2.4f;
            drawContext.drawRectXYWH(centerX - 1.0f, centerY - 1.0f, 2.0f, 2.0f, paint);
            drawContext.drawRectXYWH(centerX - 0.6f, centerY - tick, 1.2f, 2.2f, paint);
            drawContext.drawRectXYWH(centerX - 0.6f, centerY + tick - 2.2f, 1.2f, 2.2f, paint);
            drawContext.drawRectXYWH(centerX - tick, centerY - 0.6f, 2.2f, 1.2f, paint);
            drawContext.drawRectXYWH(centerX + tick - 2.2f, centerY - 0.6f, 2.2f, 1.2f, paint);
        }
    }

    private void drawBlocks(DrawContext drawContext, float width, float height, float alpha, long now) {
        net.minecraft.client.renderer.texture.TextureAtlasSprite sprite = this.blockIconSprite;
        if (sprite != null) {
            AbstractTexture atlas = mc.getTextureManager().getTexture(sprite.atlasLocation());
            if (atlas != null) {
                float iconX = BLOCK_PADDING;
                float iconY = (height - BLOCK_ICON_SIZE) * 0.5f;
                float iconRadius = BLOCK_ICON_SIZE * 0.4f;
                Matrix4f pose = drawContext.getPoseStack().last().pose();
                RoundedRectShader shader = DrawContext.getRoundedRectShader();
                shader.drawTextured(pose, iconX, iconY, iconX + BLOCK_ICON_SIZE, iconY + BLOCK_ICON_SIZE,
                        iconRadius, iconRadius, iconRadius, iconRadius,
                        withAlpha(this.blockIconTint, alpha), atlas.getId(),
                        sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1());
            }
        }

        float ringRadius = Math.max(0.0f, (BLOCK_RING_SIZE - BLOCK_RING_STROKE) * 0.5f);
        float centerX = Math.max(0.0f, width - BLOCK_PADDING - BLOCK_RING_SIZE * 0.5f);
        float centerY = Math.max(0.0f, height * 0.5f);
        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(WHITE, alpha * (60.0f / 255.0f)));
            paint.setStrokeCap(Paint.StrokeCap.STROKE);
            paint.setStrokeWidth(Math.max(0.0f, BLOCK_RING_STROKE));
            drawContext.drawArc(centerX - ringRadius, centerY - ringRadius,
                    centerX + ringRadius, centerY + ringRadius, 0.0f, 360.0f, true, paint);
        }

        float progress = Mth.clamp(this.blockProgress.get(now), 0.0f, 1.0f);
        if (progress > 0.0f) {
            int segments = 12;
            float arc = Math.max(0.0f, progress * 359.0f / segments);
            try (Paint paint = new Paint()) {
                paint.setStrokeCap(Paint.StrokeCap.STROKE);
                paint.setStrokeWidth(Math.max(0.0f, BLOCK_RING_STROKE));
                for (int i = 0; i < segments; i++) {
                    float t = i / (float) Math.max(1, segments - 1);
                    int color = t < 0.5f
                            ? lerp(ACCENT, ACCENT_ALT, t * 2.0f)
                            : lerp(ACCENT_ALT, SUCCESS, (t - 0.5f) * 2.0f);
                    paint.setColor(withAlpha(color, alpha));
                    float start = -90.0f + this.spinAngleDeg + arc * i;
                    drawContext.drawArc(centerX - ringRadius, centerY - ringRadius,
                            centerX + ringRadius, centerY + ringRadius, start, arc + 0.5f, true, paint);
                }
            }
        }

        drawRollingCount(drawContext, centerX, centerY, alpha, now);
    }

    private ItemStack iconStack() {
        if (mc.player == null) {
            return ItemStack.EMPTY;
        }
        ItemStack held = mc.player.getMainHandItem();
        if (!held.isEmpty() && held.getItem() instanceof BlockItem && BlockUtil.isPlaceable(held)) {
            return held;
        }
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem && BlockUtil.isPlaceable(stack)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private void drawRollingCount(DrawContext drawContext, float centerX, float centerY, float alpha, long now) {
        float textHeight = this.countFont.getMetrics().getLineHeight();
        float baseY = centerY - textHeight * 0.5f;
        if (this.blockFrom == this.blockTo) {
            drawCentered(drawContext, String.valueOf(Math.max(0, this.blockTo)), centerX, baseY, alpha);
            return;
        }

        int direction = this.blockTo > this.blockFrom ? 1 : -1;
        int distance = Math.abs(this.blockTo - this.blockFrom);
        if (distance <= 0) {
            drawCentered(drawContext, String.valueOf(Math.max(0, this.blockTo)), centerX, baseY, alpha);
            return;
        }
        float progressed = Math.abs(this.countAnim.get(now) - this.blockFrom);
        int step = Math.min((int) Math.floor(progressed), distance);
        if (step >= distance) {
            drawCentered(drawContext, String.valueOf(Math.max(0, this.blockTo)), centerX, baseY, alpha);
            return;
        }

        float localProgress = Mth.clamp(progressed - step, 0.0f, 1.0f);
        int current = this.blockFrom + direction * Mth.clamp(distance - 1, 0, step);
        int next = current + direction;
        String currentText = String.valueOf(Math.max(0, current));
        String nextText = String.valueOf(Math.max(0, next));
        int length = Math.max(currentText.length(), nextText.length());
        float zeroWidth = charWidth('0');
        float[] cellWidths = new float[length];
        float totalWidth = 0.0f;
        for (int i = 0; i < length; i++) {
            float cell = Math.max(Math.max(charWidth(paddedChar(currentText, length, i)),
                    charWidth(paddedChar(nextText, length, i))), zeroWidth);
            cellWidths[i] = cell;
            totalWidth += cell;
        }

        float eased = (float) Easings.easeInOut(3).ease(localProgress);
        drawContext.save();
        drawContext.clip(Rectangle.ofXYWH(centerX - totalWidth * 0.5f - 2.0f,
                baseY - textHeight * 0.6f, Math.max(0.0f, totalWidth + 4.0f), Math.max(0.0f, textHeight * 2.2f)));
        float cellX = centerX - totalWidth * 0.5f;
        for (int i = 0; i < length; i++) {
            char currentChar = paddedChar(currentText, length, i);
            char nextChar = paddedChar(nextText, length, i);
            float cellCenterX = cellX + cellWidths[i] * 0.5f;
            if (currentChar == nextChar) {
                if (currentChar != ' ') {
                    drawCentered(drawContext, String.valueOf(currentChar), cellCenterX, baseY, alpha);
                }
            } else {
                float currentY = baseY + (direction > 0 ? -eased : eased) * DIGIT_ROLL_STEP;
                float nextY = baseY + (direction > 0 ? 1.0f - eased : -(1.0f - eased)) * DIGIT_ROLL_STEP;
                if (currentChar != ' ') {
                    drawCentered(drawContext, String.valueOf(currentChar), cellCenterX, currentY,
                            alpha * (1.0f - eased));
                }
                if (nextChar != ' ') {
                    drawCentered(drawContext, String.valueOf(nextChar), cellCenterX, nextY, alpha * eased);
                }
            }
            cellX += cellWidths[i];
        }
        drawContext.restore();
    }

    private void drawBalance(DrawContext drawContext, float width, float height, float alpha, long now) {
        if (width < 20.0f || height < 10.0f) {
            return;
        }
        String valueText = this.balance + "ms";
        float titleWidth = this.balanceFont.getWidth(BALANCE_TITLE);
        float valueWidth = this.balanceFont.getWidth(valueText);
        float textHeight = this.balanceFont.getMetrics().getLineHeight();

        float barWidth = Math.max(1.0f, width - BALANCE_PADDING * 2.0f);
        float barY = height - BALANCE_PADDING - BAR_HEIGHT;
        float textX = Math.round((width - (titleWidth + BALANCE_GAP + valueWidth)) * 0.5f);
        float textY = Math.max(BALANCE_PADDING,
                (barY - BALANCE_PADDING - textHeight) * 0.5f + BALANCE_PADDING * 0.5f);
        drawText(drawContext, BALANCE_TITLE, textX, textY,
                this.balanceFont, withAlpha(TEXT_PRIMARY, alpha));
        drawText(drawContext, valueText, textX + titleWidth + BALANCE_GAP, textY,
                this.balanceFont, withAlpha(ACCENT, alpha));

        float barRadius = Math.max(0.0f, BAR_HEIGHT * 0.5f);
        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(TRACK, alpha));
            drawContext.drawRoundedRect(
                    RoundedRectangle.ofXYWHR(BALANCE_PADDING, barY, barWidth, BAR_HEIGHT, barRadius), paint);
            float progress = Mth.clamp(this.balanceProgress.get(now), 0.0f, 1.0f);
            if (progress > 0.0f) {
                float filled = Math.max(0.0f, barWidth * progress);
                paint.setGradCoords(new Paint.GradientCoords(BALANCE_PADDING, barY,
                        BALANCE_PADDING + filled, barY, withAlpha(ACCENT, alpha), withAlpha(ACCENT_ALT, alpha)));
                drawContext.drawRoundedRect(
                        RoundedRectangle.ofXYWHR(BALANCE_PADDING, barY, filled, BAR_HEIGHT, barRadius), paint);
                paint.setGradCoords(null);
                paint.setColor(withAlpha(ACCENT, alpha));
                paint.setStrokeCap(Paint.StrokeCap.STROKE);
                paint.setStrokeWidth(1.2f);
                drawContext.drawArc(BALANCE_PADDING + filled - 1.4f, barY + barRadius - 1.4f,
                        BALANCE_PADDING + filled + 1.4f, barY + barRadius + 1.4f,
                        0.0f, 360.0f, true, paint);
            }
        }
    }

    private float getHealth(LivingEntity entity) {
        Float scoreHealth = this.scoreboardHealth.get(entity.getName().getString());
        return scoreHealth == null ? entity.getHealth() + entity.getAbsorptionAmount() : scoreHealth;
    }

    private float charWidth(char character) {
        return character == ' ' ? 0.0f : this.countFont.getWidth(String.valueOf(character));
    }

    private void drawCentered(DrawContext drawContext, String text, float centerX, float y, float alpha) {
        drawText(drawContext, text, centerX - this.countFont.getWidth(text) * 0.5f, y,
                this.countFont, withAlpha(WHITE, alpha));
    }

    private void drawText(DrawContext drawContext, String text, float x, float y,
                          FontRenderer font, int color) {
        if (text == null || text.isEmpty()) {
            return;
        }
        try (Paint paint = new Paint()) {
            paint.setColor(color);
            drawContext.drawString(text, x, y, font, paint);
        }
    }

    private static String formatHealth(float health) {
        return String.format(Locale.ROOT, "%.1f", health);
    }

    private static float moveTowards(float current, float target, float speed) {
        float difference = target - current;
        if (Math.abs(difference) <= speed) {
            return target;
        }
        return current + Math.signum(difference) * speed;
    }

    private static char paddedChar(String text, int length, int index) {
        int source = index - (length - text.length());
        return source < 0 || source >= text.length() ? ' ' : text.charAt(source);
    }

    private static int argb(int r, int g, int b, int a) {
        return (a & 0xFF) << 24 | (r & 0xFF) << 16 | (g & 0xFF) << 8 | (b & 0xFF);
    }

    private static int withAlpha(int color, float alpha) {
        int a = Mth.clamp((int) (((color >>> 24) & 0xFF) * Mth.clamp(alpha, 0.0f, 1.0f)), 0, 255);
        return color & 0xFFFFFF | a << 24;
    }

    private static int lerp(int from, int to, float t) {
        float amount = Mth.clamp(t, 0.0f, 1.0f);
        int r = (int) Mth.lerp(amount, (float) ((from >> 16) & 0xFF), (float) ((to >> 16) & 0xFF));
        int g = (int) Mth.lerp(amount, (float) ((from >> 8) & 0xFF), (float) ((to >> 8) & 0xFF));
        int b = (int) Mth.lerp(amount, (float) (from & 0xFF), (float) (to & 0xFF));
        return argb(r, g, b, 255);
    }

    private enum Panel {
        NONE, BALANCE, TARGET, BLOCKS
    }

    private static final class FloatAnim {
        private final float durationMs;
        private final boolean backEase;
        private float from;
        private float to;
        private long startMs;

        FloatAnim(float initial, float durationMs) {
            this(initial, durationMs, false);
        }

        FloatAnim(float initial, float durationMs, boolean backEase) {
            this.from = initial;
            this.to = initial;
            this.durationMs = durationMs;
            this.backEase = backEase;
        }

        void set(float target, long now) {
            if (Mth.equal(this.to, target)) {
                return;
            }
            this.from = this.get(now);
            this.to = target;
            this.startMs = now;
        }

        void jump(float value, long now) {
            this.from = value;
            this.to = value;
            this.startMs = now;
        }

        float get(long now) {
            if (this.startMs == 0L) {
                return this.to;
            }
            float t = Mth.clamp((float) (now - this.startMs) / this.durationMs, 0.0f, 1.0f);
            // Source Easing.DECELERATE for content/radius/progress, EASE_OUT_BACK for size.
            float eased = this.backEase
                    ? 1.0f + (t - 1.0f) * (t - 1.0f) * (2.70158f * (t - 1.0f) + 1.70158f)
                    : 1.0f - (1.0f - t) * (1.0f - t);
            return this.from + (this.to - this.from) * eased;
        }
    }
}
