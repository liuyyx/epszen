package shit.zen.epsilon.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.joml.Matrix4f;
import shit.zen.hud.TabListInfo;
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
 * <p>The source also runs a TabList panel (priority 5) and a Windows/x64 SMTC Music panel
 * (priority 1). The TabList panel is ported here using 1.20.1's {@link PlayerInfo} and
 * {@link PlayerTabOverlay} data. 1.20.1 has no {@code getTabListOrder()}, so the first
 * comparator key is derived from the scoreboard's list-objective score, falling back to
 * the team's position in the scoreboard's sorted team names. Spectators still sort last.
 * Music is deliberately not faked: SMTC is a Windows media-session API and the source
 * snapshot exposes title/artist/cover data that Java running on Minecraft 1.20.1 cannot read.
 * The text-glitch effect also has no 1.20.1 equivalent. The palette is preserved, including the
 * colors used by the unported latency watermark.</p>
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


    // Source TabListInstance layout, already multiplied by its UI_SCALE of 0.7f.
    private static final float TAB_OUTER_PADDING = 12.0f * 0.7f;
    private static final float TAB_INNER_PADDING = 8.0f * 0.7f;
    private static final float TAB_HEADER_FOOTER_PADDING_Y = 4.0f * 0.7f;
    private static final float TAB_LIST_INNER_PADDING_Y = 4.0f * 0.7f;
    private static final float TAB_ROW_HEIGHT = 22.0f * 0.7f;
    private static final float TAB_HEADER_LINE_HEIGHT = 18.0f * 0.7f;
    private static final float TAB_COL_GAP = 8.0f * 0.7f;
    private static final float TAB_LINE_GAP = 8.0f * 0.7f;
    private static final int TAB_MAX_ROWS_PER_COL = 20;
    private static final int TAB_MAX_COLS = 4;
    private static final float TAB_HEAD_SIZE = 12.0f * 0.7f;
    private static final float TAB_HEAD_GAP = 6.0f * 0.7f;
    private static final float TAB_HEAD_OUTLINE_WIDTH = 0.5f * 0.7f;
    private static final float TAB_PING_GAP = 8.0f * 0.7f;
    private static final float TAB_PING_ICON_WIDTH = 16.0f * 0.7f;
    private static final float TAB_PING_BAR_WIDTH = 2.5f * 0.7f;
    private static final float TAB_PING_BAR_GAP = 1.0f * 0.7f;
    private static final float TAB_PING_MAX_HEIGHT = 11.0f * 0.7f;
    private static final float TAB_SCORE_GAP = 8.0f * 0.7f;
    private static final float TAB_TEXT_SHADOW_OFFSET = 0.65f * 0.7f;
    private static final float TAB_RADIUS = 0.15f;
    private static final FontRenderer TAB_ROW_FONT = FontPresets.epsilonDefault(12.0f);
    private static final FontRenderer TAB_HEADER_FONT = FontPresets.epsilonDefault(14.0f);
    private static final int TAB_ROW_EVEN = argb(255, 255, 255, 0x25);
    private static final int TAB_ROW_ODD = argb(255, 255, 255, 0x15);
    private static final int TAB_HEADER_FOOTER = argb(0, 0, 0, 0x30);
    private static final int TAB_TEXT_DEFAULT = argb(0xF0, 0xF0, 0xF0, 255);
    private static final int TAB_TEXT_HEADER = WHITE;
    private static final int TAB_TEXT_SCORE = argb(0xFF, 0xFF, 0x55, 255);
    private static final int TAB_TEXT_SHADOW = argb(0, 0, 0, 160);
    private static final int TAB_HEAD_OUTLINE = argb(255, 255, 255, 0x30);
    private static final int TAB_PING_BACKGROUND = argb(255, 255, 255, 0x40);
    private static final int TAB_PING_GOOD = argb(0x55, 0xFF, 0x55, 255);
    private static final int TAB_PING_MEDIUM = argb(0xFF, 0xFF, 0x55, 255);
    private static final int TAB_PING_BAD = argb(0xFF, 0x55, 0x55, 255);
    /** Rebuilds the source comparator with a 1.20.1-derived tab-list-order key. */
    private static Comparator<PlayerInfo> tabComparator(Map<String, Integer> orderScores,
                                                        Map<String, Integer> teamRanks) {
        return Comparator
                .comparingInt((PlayerInfo info) -> -tabListOrder(info, orderScores, teamRanks))
                .thenComparingInt(info -> info.getGameMode() == GameType.SPECTATOR ? 1 : 0)
                .thenComparing(info -> {
                    PlayerTeam team = info.getTeam();
                    return team == null ? "" : team.getName();
                })
                .thenComparing(info -> info.getProfile().getName(), String.CASE_INSENSITIVE_ORDER);
    }

    /**
     * 26.2 receives an explicit tab-list order per player. 1.20.1 has no such field, so
     * use the server-controlled list-objective score first and the team's reverse rank in
     * the scoreboard's sorted team names as a stable fallback.
     */
    private static int tabListOrder(PlayerInfo info, Map<String, Integer> orderScores,
                                    Map<String, Integer> teamRanks) {
        if (info == null || info.getProfile() == null || orderScores == null || teamRanks == null) {
            return 0;
        }
        String name = info.getProfile().getName();
        Integer score = name == null ? null : orderScores.get(name);
        if (score != null) {
            return Mth.clamp(score, -1_000_000, 1_000_000);
        }
        PlayerTeam team = info.getTeam();
        Integer rank = team == null ? null : teamRanks.get(team.getName());
        return rank == null ? 0 : rank;
    }

    private final BooleanSetting targetHud = new BooleanSetting("Target", true);
    private final BooleanSetting scaffoldBlocks = new BooleanSetting("Scaffold Blocks", true);
    private final BooleanSetting timerBalance = new BooleanSetting("Timer Balance", true);
    private final BooleanSetting tabList = new BooleanSetting("Tab List", true);
    // Source also exposes "Music" (Windows/x64 SMTC; title/artist/cover art). Java on 1.20.1
    // cannot read a Windows media session, so no setting or panel is registered for it.
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5.0, 1.0, 20.0, 1.0, this.backgroundBlur::getValue);
    public final ColorSetting backgroundColor = new ColorSetting("Background Color", new java.awt.Color(15, 15, 15, 50));
    public final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true);
    public final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 10.0, 2.0, 32.0, 1.0, this.drawShadow::getValue);
    public final ColorSetting shadowColor = new ColorSetting("Shadow Color", new java.awt.Color(255, 255, 255, 110), this.drawShadow::getValue);
    public final BooleanSetting outline = new BooleanSetting("Outline", false);
    public final NumberSetting outlineWidth = new NumberSetting("Outline Width", 1.0, 0.1, 3.0, 0.1, this.outline::getValue);
    public final ColorSetting outlineColor = new ColorSetting("Outline Color", new java.awt.Color(0, 0, 0, 125));


    private final List<TabEntry> tabEntries = new ArrayList<>();
    private final List<List<TabSegment>> tabHeaderLines = new ArrayList<>();
    private final List<List<TabSegment>> tabFooterLines = new ArrayList<>();
    private final float[] tabColumnWidths = new float[TAB_MAX_COLS];
    private boolean tabShowScore;
    private int tabColumns = 1;
    private int tabRows;
    private float tabMaxNameWidth;
    private float tabMaxScoreWidth;
    private float tabListWidth;
    private float tabListHeight;
    private float tabHeaderBoxHeight;
    private float tabFooterBoxHeight;
    private float tabTargetWidth;
    private float tabTargetHeight;
    private float tabRadius;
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
        } else if (this.panel == Panel.TAB_LIST) {
            drawTabList(drawContext, width, alpha);
        }
        drawContext.restore();

        this.setWidth(width);
        this.setHeight(height);
    }

    private void update(long now, float elapsedMs) {
        updateTarget(now);
        boolean tabActive = isTabListActive();
        if (tabActive) {
            updateTabList();
        }

        boolean blocksActive = this.scaffoldBlocks.getValue()
                && EpsilonScaffold.INSTANCE != null && EpsilonScaffold.INSTANCE.isEnabled();
        int blockCount = blocksActive ? Math.max(0, ItemUtil.countBlocks()) : 0;
        boolean balanceActive = isBalanceActive();
        if (balanceActive) {
            EpsilonTimer timer = EpsilonTimer.INSTANCE;
            this.balance = Math.max(0L, timer.getBalanceTime());
            this.maxBalance = Math.max(1L, timer.getMaxBalance());
        }

        Panel next = tabActive ? Panel.TAB_LIST
                : blocksActive ? Panel.BLOCKS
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
        if (this.panel == Panel.TAB_LIST) {
            targetWidth = this.tabTargetWidth;
            targetHeight = this.tabTargetHeight;
            targetRadius = this.tabRadius;
        } else if (this.panel == Panel.BLOCKS) {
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

    /** Same takeover condition as the source's Island.isTabListActive(). */
    public boolean isTabListActive() {
        return this.tabList.getValue() && mc != null && mc.player != null && mc.level != null
                && mc.screen == null && mc.options.keyPlayerList.isDown();
    }

    private void updateTabList() {
        this.tabEntries.clear();
        this.tabHeaderLines.clear();
        this.tabFooterLines.clear();
        this.tabMaxNameWidth = 0.0f;
        this.tabMaxScoreWidth = 0.0f;

        Scoreboard scoreboard = mc.level == null ? null : mc.level.getScoreboard();
        Objective objective = scoreboard == null ? null : scoreboard.getDisplayObjective(Scoreboard.DISPLAY_SLOT_LIST);
        this.tabShowScore = objective != null && objective.getRenderType() != ObjectiveCriteria.RenderType.HEARTS;
        Map<String, Integer> scores = new HashMap<>();
        if (this.tabShowScore) {
            for (Score score : scoreboard.getPlayerScores(objective)) {
                scores.put(score.getOwner(), score.getScore());
            }
        }
        Collection<PlayerInfo> listed = mc.getConnection() == null
                ? List.of() : mc.getConnection().getListedOnlinePlayers();
        List<PlayerInfo> players = new ArrayList<>(listed);
        Map<String, Integer> teamRanks = new HashMap<>();
        if (scoreboard != null) {
            List<String> teamNames = new ArrayList<>();
            for (PlayerTeam team : scoreboard.getTeams()) {
                if (team != null && team.getName() != null) {
                    teamNames.add(team.getName());
                }
            }
            teamNames.sort(String.CASE_INSENSITIVE_ORDER);
            for (int index = 0; index < teamNames.size(); index++) {
                teamRanks.put(teamNames.get(index), teamNames.size() - index);
            }
        }
        players.sort(tabComparator(scores, teamRanks));
        PlayerTabOverlay overlay = mc.gui.getTabList();
        for (PlayerInfo info : players) {
            List<TabSegment> display = flattenTabComponent(
                    overlay.getNameForDisplay(info), tabTeamColor(info.getTeam()), TAB_ROW_FONT);
            String scoreText = null;
            float scoreWidth = 0.0f;
            if (this.tabShowScore) {
                Integer value = scores.get(info.getProfile().getName());
                if (value != null) {
                    scoreText = Integer.toString(value);
                    scoreWidth = TAB_ROW_FONT.getWidth(scoreText);
                }
            }
            this.tabEntries.add(new TabEntry(info.getSkinLocation(), display,
                    info.getLatency(), scoreText, scoreWidth));
            this.tabMaxNameWidth = Math.max(this.tabMaxNameWidth, tabLineWidth(display));
            this.tabMaxScoreWidth = Math.max(this.tabMaxScoreWidth, scoreWidth);
        }

        int total = Math.min(this.tabEntries.size(), TAB_MAX_COLS * TAB_MAX_ROWS_PER_COL);
        if (this.tabEntries.size() > total) {
            this.tabEntries.subList(total, this.tabEntries.size()).clear();
        }
        this.tabColumns = 1;
        while (this.tabColumns < TAB_MAX_COLS
                && Math.ceil(total / (double) this.tabColumns) > TAB_MAX_ROWS_PER_COL) {
            this.tabColumns++;
        }
        this.tabRows = total == 0 ? 0 : (int) Math.ceil(total / (double) this.tabColumns);

        float gapsWidth = TAB_COL_GAP * Math.max(0, this.tabColumns - 1);
        float screenMaxWidth = Math.max(1.0f, mc.getWindow().getGuiScaledWidth() - 50.0f);
        float maxColumnWidth = Math.max(1.0f, (screenMaxWidth - gapsWidth) / this.tabColumns);
        float baseRowWidth = TAB_INNER_PADDING * 2.0f + TAB_HEAD_SIZE + TAB_HEAD_GAP + this.tabMaxNameWidth;
        if (this.tabShowScore) {
            baseRowWidth += TAB_SCORE_GAP + this.tabMaxScoreWidth;
        }
        baseRowWidth += TAB_PING_GAP + TAB_PING_ICON_WIDTH;
        float columnWidth = Math.max(1.0f, Math.min(baseRowWidth, maxColumnWidth));
        Arrays.fill(this.tabColumnWidths, columnWidth);
        float contentWidth = columnWidth * this.tabColumns + gapsWidth;

        splitTabLines(TabListInfo.header, this.tabHeaderLines);
        splitTabLines(TabListInfo.footer, this.tabFooterLines);
        this.tabHeaderBoxHeight = this.tabHeaderLines.isEmpty() ? 0.0f
                : this.tabHeaderLines.size() * TAB_HEADER_LINE_HEIGHT + TAB_HEADER_FOOTER_PADDING_Y * 2.0f;
        this.tabFooterBoxHeight = this.tabFooterLines.isEmpty() ? 0.0f
                : this.tabFooterLines.size() * TAB_HEADER_LINE_HEIGHT + TAB_HEADER_FOOTER_PADDING_Y * 2.0f;

        float maxLineWidth = 0.0f;
        for (List<TabSegment> line : this.tabHeaderLines) maxLineWidth = Math.max(maxLineWidth, tabLineWidth(line));
        for (List<TabSegment> line : this.tabFooterLines) maxLineWidth = Math.max(maxLineWidth, tabLineWidth(line));
        this.tabListWidth = Math.max(contentWidth, maxLineWidth + TAB_INNER_PADDING * 2.0f);
        if (this.tabListWidth > contentWidth) {
            float extra = (this.tabListWidth - contentWidth) / this.tabColumns;
            for (int i = 0; i < this.tabColumns; i++) this.tabColumnWidths[i] += extra;
        }
        this.tabListHeight = Math.max(1, this.tabRows) * TAB_ROW_HEIGHT + TAB_LIST_INNER_PADDING_Y * 2.0f;
        float headerHeight = this.tabHeaderLines.isEmpty() ? 0.0f : this.tabHeaderBoxHeight + TAB_LINE_GAP;
        float footerHeight = this.tabFooterLines.isEmpty() ? 0.0f : this.tabFooterBoxHeight + TAB_LINE_GAP;
        this.tabTargetWidth = TAB_OUTER_PADDING * 2.0f + this.tabListWidth;
        this.tabTargetHeight = TAB_OUTER_PADDING * 2.0f + headerHeight + this.tabListHeight + footerHeight;
        float maxRadius = Math.min(this.tabListWidth, this.tabListHeight) * 0.5f;
        this.tabRadius = Math.min(TAB_RADIUS * this.tabListWidth * 0.5f * 0.8f, maxRadius);
    }

    private void drawTabList(DrawContext context, float width, float alpha) {
        if (this.tabListWidth <= 0.0f) return;
        float left = (width - this.tabListWidth) * 0.5f;
        float y = TAB_OUTER_PADDING;
        if (!this.tabHeaderLines.isEmpty()) {
            drawTabBlock(context, left, y, this.tabListWidth, this.tabHeaderBoxHeight,
                    TAB_HEADER_FOOTER, alpha);
            drawTabCenteredLines(context, this.tabHeaderLines, left, y,
                    this.tabHeaderBoxHeight, alpha);
            y += this.tabHeaderBoxHeight + TAB_LINE_GAP;
        }

        drawTabBlock(context, left, y, this.tabListWidth, this.tabListHeight,
                this.tabRows % 2 == 0 ? TAB_ROW_ODD : TAB_ROW_EVEN, alpha);
        context.save();
        context.clip(Rectangle.ofXYWH(left, y, this.tabListWidth, this.tabListHeight));
        if (this.tabEntries.isEmpty()) {
            String empty = "Empty";
            float textX = left + (this.tabListWidth - TAB_ROW_FONT.getWidth(empty)) * 0.5f;
            drawTabText(context, empty, textX,
                    y + (this.tabListHeight - TAB_ROW_FONT.getMetrics().getLineHeight()) * 0.5f,
                    TAB_ROW_FONT, TAB_TEXT_DEFAULT, alpha);
        } else {
            float columnX = left;
            for (int column = 0; column < this.tabColumns; column++) {
                drawTabColumn(context, column, columnX, y + TAB_LIST_INNER_PADDING_Y,
                        Math.max(0.0f, this.tabColumnWidths[column]), alpha);
                columnX += this.tabColumnWidths[column] + TAB_COL_GAP;
            }
        }
        context.restore();
        y += this.tabListHeight + TAB_LINE_GAP;

        if (!this.tabFooterLines.isEmpty()) {
            drawTabBlock(context, left, y, this.tabListWidth, this.tabFooterBoxHeight,
                    TAB_HEADER_FOOTER, alpha);
            drawTabCenteredLines(context, this.tabFooterLines, left, y,
                    this.tabFooterBoxHeight, alpha);
        }
    }

    private void drawTabColumn(DrawContext context, int column, float columnX, float top,
                               float columnWidth, float alpha) {
        for (int row = 0; row < this.tabRows; row++) {
            int index = row + column * this.tabRows;
            if (index >= this.tabEntries.size()) break;
            drawTabEntry(context, this.tabEntries.get(index), columnX, top + row * TAB_ROW_HEIGHT,
                    columnWidth, alpha);
        }
    }

    private void drawTabEntry(DrawContext context, TabEntry entry, float cellX, float cellY,
                              float cellWidth, float alpha) {
        float centerY = cellY + TAB_ROW_HEIGHT * 0.5f;
        float x = cellX + TAB_INNER_PADDING;
        float headY = centerY - TAB_HEAD_SIZE * 0.5f;
        drawTabHead(context, entry.skin(), x, headY, alpha);
        x += TAB_HEAD_SIZE + TAB_HEAD_GAP;
        float textY = centerY - TAB_ROW_FONT.getMetrics().getLineHeight() * 0.5f;
        for (TabSegment segment : entry.display()) {
            drawTabText(context, segment.text(), x, textY, TAB_ROW_FONT, segment.color(), alpha);
            x += segment.width();
        }
        float pingX = cellX + cellWidth - TAB_INNER_PADDING - TAB_PING_ICON_WIDTH;
        drawTabPing(context, pingX, centerY, entry.latency(), alpha);
        if (entry.scoreText() != null) {
            float scoreX = pingX - TAB_SCORE_GAP - entry.scoreWidth();
            drawTabText(context, entry.scoreText(), scoreX, textY, TAB_ROW_FONT, TAB_TEXT_SCORE, alpha);
        }
    }

    private void drawTabHead(DrawContext context, ResourceLocation skin, float x, float y, float alpha) {
        if (skin != null) {
            AbstractTexture texture = mc.getTextureManager().getTexture(skin);
            if (texture != null) {
                Matrix4f pose = context.getPoseStack().last().pose();
                RoundedRectShader shader = DrawContext.getRoundedRectShader();
                shader.drawTextured(pose, x, y, x + TAB_HEAD_SIZE, y + TAB_HEAD_SIZE,
                        0.0f, 0.0f, 0.0f, 0.0f, withAlpha(WHITE, alpha), texture.getId(),
                        0.125f, 0.125f, 0.25f, 0.25f);
                shader.drawTextured(pose, x, y, x + TAB_HEAD_SIZE, y + TAB_HEAD_SIZE,
                        0.0f, 0.0f, 0.0f, 0.0f, withAlpha(WHITE, alpha), texture.getId(),
                        0.625f, 0.125f, 0.75f, 0.25f);
            }
        }
        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(TAB_HEAD_OUTLINE, alpha));
            paint.setStrokeCap(Paint.StrokeCap.STROKE);
            paint.setStrokeWidth(Math.max(0.0f, TAB_HEAD_OUTLINE_WIDTH));
            context.drawRectXYWH(x, y, TAB_HEAD_SIZE, TAB_HEAD_SIZE, paint);
        }
    }

    private void drawTabPing(DrawContext context, float x, float centerY, int latency, float alpha) {
        int strength;
        if (latency < 0) strength = 0;
        else if (latency < 150) strength = 5;
        else if (latency < 300) strength = 4;
        else if (latency < 600) strength = 3;
        else if (latency < 1000) strength = 2;
        else strength = 1;
        int active = strength >= 4 ? TAB_PING_GOOD : strength >= 2 ? TAB_PING_MEDIUM : TAB_PING_BAD;
        float bottom = centerY + TAB_PING_MAX_HEIGHT * 0.5f;
        try (Paint paint = new Paint()) {
            for (int i = 1; i <= 5; i++) {
                float barHeight = TAB_PING_MAX_HEIGHT / 5.0f * i;
                float barX = x + (i - 1) * (TAB_PING_BAR_WIDTH + TAB_PING_BAR_GAP);
                paint.setColor(withAlpha(i <= strength ? active : TAB_PING_BACKGROUND, alpha));
                context.drawRectXYWH(barX, bottom - barHeight,
                        TAB_PING_BAR_WIDTH, barHeight, paint);
            }
        }
    }

    private void drawTabBlock(DrawContext context, float x, float y, float width, float height,
                              int color, float alpha) {
        if (width <= 0.0f || height <= 0.0f) return;
        float radius = Math.max(0.0f, Math.min(TAB_RADIUS * this.tabListWidth * 0.5f * 0.8f,
                Math.min(width, height) * 0.5f));
        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(color, alpha));
            context.drawRoundedRect(RoundedRectangle.ofXYWHR(x, y, width, height, radius), paint);
        }
    }

    private void drawTabCenteredLines(DrawContext context, List<List<TabSegment>> lines, float left,
                                      float top, float boxHeight, float alpha) {
        float contentTop = top + (boxHeight - lines.size() * TAB_HEADER_LINE_HEIGHT) * 0.5f;
        for (int i = 0; i < lines.size(); i++) {
            List<TabSegment> line = lines.get(i);
            float x = Math.round(left + (this.tabListWidth - tabLineWidth(line)) * 0.5f);
            float y = contentTop + i * TAB_HEADER_LINE_HEIGHT
                    + (TAB_HEADER_LINE_HEIGHT - TAB_HEADER_FONT.getMetrics().getLineHeight()) * 0.5f;
            for (TabSegment segment : line) {
                drawTabText(context, segment.text(), x, y, TAB_HEADER_FONT, segment.color(), alpha);
                x += segment.width();
            }
        }
    }

    private static void drawTabText(DrawContext context, String text, float x, float y,
                                    FontRenderer font, int color, float alpha) {
        if (text == null || text.isEmpty()) return;
        try (Paint paint = new Paint()) {
            paint.setColor(withAlpha(TAB_TEXT_SHADOW, alpha));
            context.drawString(text, x + TAB_TEXT_SHADOW_OFFSET, y + TAB_TEXT_SHADOW_OFFSET, font, paint);
            paint.setColor(withAlpha(color, alpha));
            context.drawString(text, x, y, font, paint);
        }
    }

    private static int tabTeamColor(PlayerTeam team) {
        ChatFormatting formatting = team == null ? null : team.getColor();
        Integer rgb = formatting == null ? null : formatting.getColor();
        return rgb == null ? TAB_TEXT_DEFAULT : 0xFF000000 | rgb;
    }

    private static void splitTabLines(Component component, List<List<TabSegment>> output) {
        if (component == null) return;
        String value = component.getString();
        if (value == null || value.isEmpty()) return;
        for (String line : value.split("\\n", -1)) {
            List<TabSegment> segments = flattenTabComponent(
                    Component.literal(line), TAB_TEXT_HEADER, TAB_HEADER_FONT);
            if (!segments.isEmpty()) output.add(segments);
        }
    }

    private static List<TabSegment> flattenTabComponent(Component component, int fallback,
                                                        FontRenderer font) {
        List<TabSegment> output = new ArrayList<>();
        component.visit((style, text) -> {
            TextColor styleColor = style.getColor();
            int base = styleColor == null ? fallback : 0xFF000000 | styleColor.getValue();
            int current = base;
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char character = text.charAt(i);
                if (character == '\u00a7' && i + 1 < text.length()) {
                    char code = Character.toLowerCase(text.charAt(i + 1));
                    if (code == 'r') {
                        flushTabSegment(output, builder, current, font);
                        current = base;
                    } else {
                        ChatFormatting formatting = ChatFormatting.getByCode(code);
                        Integer rgb = formatting == null ? null : formatting.getColor();
                        if (rgb != null) {
                            flushTabSegment(output, builder, current, font);
                            current = 0xFF000000 | rgb;
                        }
                    }
                    i++;
                    continue;
                }
                builder.append(character == '\n' ? ' ' : character);
            }
            flushTabSegment(output, builder, current, font);
            return Optional.empty();
        }, Style.EMPTY);
        return output;
    }

    private static void flushTabSegment(List<TabSegment> output, StringBuilder builder, int color,
                                        FontRenderer font) {
        if (builder.isEmpty()) return;
        String text = builder.toString();
        builder.setLength(0);
        output.add(new TabSegment(text, color, font.getWidth(text)));
    }

    private static float tabLineWidth(List<TabSegment> line) {
        float width = 0.0f;
        for (TabSegment segment : line) width += segment.width();
        return width;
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
        NONE, TAB_LIST, BALANCE, TARGET, BLOCKS
    }

    private record TabSegment(String text, int color, float width) {
    }

    private record TabEntry(ResourceLocation skin, List<TabSegment> display, int latency,
                            String scoreText, float scoreWidth) {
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
