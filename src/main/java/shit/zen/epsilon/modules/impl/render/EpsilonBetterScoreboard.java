package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import shit.zen.ZenClient;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Better Scoreboard module.
 *
 * <p>Visual calibration against the 26.2 source:</p>
 * <ul>
 *   <li>Background: the source defaults (16,17,20,90) fill, radius 4.5, blur 8 and white
 *       shadow blur 10 are kept; blur, shadow and rounded fill are issued in the same order
 *       as the source's Render2DScheduler layer.</li>
 *   <li>Text scale: the source has no text-scale setting. Its background geometry is
 *       converted from Lumin logical pixels with {@code coordinateScale =
 *       window.getGuiScale() / LuminRenderSystem.getGuiScale()} (default render scale 2.0);
 *       its sidebar text keeps only x/y offsets. The same scale is applied to the
 *       background rectangle here, while vanilla text stays unscaled and crisp.</li>
 *   <li>Rows: hidden (#) owners are filtered before the 15-row cap, matching the source's
 *       capture geometry and the vanilla sidebar selection.</li>
 *   <li>Overlay: OpenZen posts {@link Render2DEvent} after {@code Gui.render}, so the panel is
 *       drawn over the vanilla fill; cancelling that fill would need a core-class patch.</li>
 * </ul>
 */
public class EpsilonBetterScoreboard extends Module {

    public static EpsilonBetterScoreboard INSTANCE;

    private static final float SOURCE_RENDER_SCALE = 2.0f;
    private static final int MAX_VISIBLE_SCORES = 15;
    private static final String HIDDEN_SCORE_PREFIX = "#";
    private static final int SCORE_ROW_HEIGHT = 9;

    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(16, 17, 20, 90));
    private final NumberSetting radius = new NumberSetting("Radius", 4.5, 0.0, 12.0, 0.5);
    private final NumberSetting xOffset = new NumberSetting("X Offset", 0.0, -500.0, 500.0, 1.0);
    private final NumberSetting yOffset = new NumberSetting("Y Offset", 0.0, -500.0, 500.0, 1.0);
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 8.0, 1.0, 20.0, 0.5, this.backgroundBlur::getValue);
    private final BooleanSetting drawShadow = new BooleanSetting("Draw Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 10.0, 2.0, 24.0, 1.0, this.drawShadow::getValue);
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 110), this.drawShadow::getValue);

    public EpsilonBetterScoreboard() {
        super("Better Scoreboard", Category.RENDER);
        INSTANCE = this;
        if (ZenClient.isReady()) {
            setEnabled(true);
        }
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        Scoreboard scoreboard = mc.level.getScoreboard();
        Objective objective = displayObjective(scoreboard);
        if (objective == null) {
            return;
        }
        Bounds bounds = measureSidebar(scoreboard, objective,
                event.guiGraphics().guiWidth(), event.guiGraphics().guiHeight());
        if (bounds == null) {
            return;
        }

        // 1.20.1 GuiGraphics coordinates are already GUI-scaled. The source converts its
        // Lumin-space background rectangle with window.getGuiScale() / renderScale (2.0 by
        // default); apply that same ratio to the panel geometry only. Vanilla sidebar text
        // keeps its x/y offsets in GuiPatch and is never scaled, so it stays crisp.
        float coordinateScale = mc.getWindow() == null
                ? 1.0f : Math.max(0.1f, mc.getWindow().getGuiScale() / SOURCE_RENDER_SCALE);
        float x = (bounds.left() + this.xOffset.getValue().floatValue()) * coordinateScale;
        float y = (bounds.top() + this.yOffset.getValue().floatValue()) * coordinateScale;
        float width = Math.max(0.0f, bounds.width()) * coordinateScale;
        float height = Math.max(0.0f, bounds.height()) * coordinateScale;
        float radius = Math.max(0.0f, this.radius.getValue().floatValue()) * coordinateScale;
        if (width <= 0.0f || height <= 0.0f) {
            return;
        }
        PoseStack poseStack = event.poseStack();

        if (this.backgroundBlur.getValue()) {
            RenderUtil.drawBlurredRect(poseStack, x, y, width, height, radius,
                    this.blurStrength.getValue().floatValue(), 1.0f, 0);
        }
        if (this.drawShadow.getValue()) {
            RenderUtil.drawShadow(poseStack, x, y, width, height,
                    Math.max(0, Math.round(this.shadowBlur.getValue().floatValue() * coordinateScale)),
                    this.shadowColor.getValue().getRGB());
        }
        RenderUtil.drawRoundedRect(poseStack, x, y, width, height, radius, this.backgroundColor.getValue().getRGB());
    }

    /** Mirrors the objective selection in 1.20.1 Gui.render (team-colour sidebar slot first). */
    private static Objective displayObjective(Scoreboard scoreboard) {
        PlayerTeam team = scoreboard.getPlayersTeam(mc.player.getScoreboardName());
        if (team != null && team.getColor() != null) {
            int colorId = team.getColor().getId();
            if (colorId >= 0) {
                Objective teamObjective = scoreboard.getDisplayObjective(Scoreboard.DISPLAY_SLOT_TEAMS_SIDEBAR_START + colorId);
                if (teamObjective != null) {
                    return teamObjective;
                }
            }
        }
        return scoreboard.getDisplayObjective(Scoreboard.DISPLAY_SLOT_SIDEBAR);
    }

    /** Reconstructs the rectangle covered by 1.20.1's Gui.displayScoreboardSidebar. */
    private static Bounds measureSidebar(Scoreboard scoreboard, Objective objective, int screenWidth, int screenHeight) {
        Collection<Score> rawScores = scoreboard.getPlayerScores(objective);
        List<Score> filtered = new ArrayList<>();
        for (Score score : rawScores) {
            String owner = score.getOwner();
            if (owner != null && !owner.startsWith(HIDDEN_SCORE_PREFIX)) {
                filtered.add(score);
            }
        }
        // 1.20.1 Gui.displayScoreboardSidebar filters hidden (#) owners first, then, when more
        // than MAX_VISIBLE_SCORES remain, skips (raw size - MAX_VISIBLE_SCORES) entries from that
        // filtered list. It does not keep the last 15 raw scores: hidden entries shift both which
        // rows are shown and the measured column width of the background.
        List<Score> displayed = filtered;
        if (filtered.size() > MAX_VISIBLE_SCORES) {
            int skip = Math.min(filtered.size(), Math.max(0, rawScores.size() - MAX_VISIBLE_SCORES));
            displayed = new ArrayList<>(filtered.subList(skip, filtered.size()));
        }
        if (displayed.isEmpty()) {
            return null;
        }

        Font font = mc.font;
        Component title = objective.getDisplayName();
        int titleWidth = font.width(title);
        int maxWidth = titleWidth;
        int colonWidth = font.width(": ");
        for (Score score : displayed) {
            String owner = score.getOwner();
            if (owner == null || owner.startsWith(HIDDEN_SCORE_PREFIX)) {
                continue;
            }
            PlayerTeam team = scoreboard.getPlayersTeam(owner);
            Component name = PlayerTeam.formatNameForTeam(team, Component.literal(owner));
            maxWidth = Math.max(maxWidth, font.width(name) + colonWidth + font.width(Integer.toString(score.getScore())));
        }

        int bottom = screenHeight / 2 + displayed.size() * SCORE_ROW_HEIGHT / 3;
        int lastRowTop = bottom - displayed.size() * SCORE_ROW_HEIGHT;
        return new Bounds(screenWidth - maxWidth - 5, lastRowTop - 10, screenWidth - 1, bottom);
    }

    private record Bounds(float left, float top, float right, float bottom) {
        private float width() {
            return right - left;
        }

        private float height() {
            return bottom - top;
        }
    }
}
