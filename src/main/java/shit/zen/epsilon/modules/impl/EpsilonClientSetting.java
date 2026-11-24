package shit.zen.epsilon.modules.impl;

import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.Player;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's global "Client Setting" module.
 * <p>Epsilon's version was a container for settings consumed by its 26.2-only
 * infrastructure (i18n, Lumin/MD3 themes, AssetManager downloads, custom
 * screens, TTF glyph scheduler, chat-prefix animator). None of those systems
 * exist on 1.20.1, so only the client settings with a real back end are kept
 * here. Gui Keybind, Gui Mode, Teams, Theme Preset, Theme Mode, Use MainMenu
 * and Show Welcome Screen live on this module: the appearance values are read
 * by the Epsilon GUI panel and its MD3 palette adapter. The ally check driven
 * by Epsilon's Teams setting uses {@link EpsilonFriendManager} plus a local
 * scoreboard/team-color comparison matching TargetManager.isSameTeam.</p>
 * {@link EpsilonFriendManager} plus a local scoreboard/team-color comparison.</p>
 *
 * <p>Everything else was omitted rather than faked: see the port report.</p>
 */
public class EpsilonClientSetting extends Module {

    public static EpsilonClientSetting INSTANCE;

    private static final String GUI_DROPDOWN = "Dropdown";
    private static final String GUI_PANEL = "Panel";

    private static final String TEAMS_NONE = "None";
    private static final String TEAMS_COLOR = "Color";
    private static final String TEAMS_SCOREBOARD = "Scoreboard";

    /** GLFW_KEY_RIGHT_SHIFT, Epsilon's default GUI key. */
    private static final int DEFAULT_GUI_KEY = 344;
    private static final int MAX_GLFW_KEY = 348;

    private int guiKey = DEFAULT_GUI_KEY;
    private String guiModeValue = GUI_DROPDOWN;
    private String teamsMode = TEAMS_NONE;

    public final NumberSetting guiKeybind = new NumberSetting(
            "Gui Keybind", DEFAULT_GUI_KEY, 0, MAX_GLFW_KEY, 1) {
        @Override
        public void onChanged(Number previous, Number current) {
            super.onChanged(previous, current);
            guiKey = current.intValue();
        }
    };

    public final ModeSetting guiMode = new ModeSetting("Gui Mode", GUI_DROPDOWN, GUI_PANEL) {
        @Override
        public void onChanged(String previous, String current) {
            super.onChanged(previous, current);
            guiModeValue = current;
        }
    }.withDefault(GUI_DROPDOWN);

    public final ModeSetting teams = new ModeSetting("Teams", TEAMS_NONE, TEAMS_COLOR, TEAMS_SCOREBOARD) {
        @Override
        public void onChanged(String previous, String current) {
            super.onChanged(previous, current);
            teamsMode = current;
        }
    }.withDefault(TEAMS_NONE);

    public final ModeSetting themePreset = new ModeSetting("Theme Preset",
            "TonalSpot", "Neutral", "Vibrant", "Expressive", "Fidelity", "Content",
            "Rainbow", "FruitSalad", "Monochrome").withDefault("TonalSpot");

    public final ModeSetting themeMode = new ModeSetting("Theme Mode", "Dark", "Light")
            .withDefault("Dark");

    public final BooleanSetting useMainMenu = new BooleanSetting("Use MainMenu", true);

    public final BooleanSetting showWelcomeScreen = new BooleanSetting("Show Welcome Screen", true);

    public EpsilonClientSetting() {
        super("Client Setting", Category.RENDER);
        INSTANCE = this;
    }

    /** GLFW key code stored by the Gui Keybind setting. */
    public int getGuiKey() {
        return this.guiKey;
    }

    /** Epsilon GUI style stored by the Gui Mode setting: "Dropdown" or "Panel". */
    public String getGuiStyle() {
        return this.guiModeValue;
    }

    /** Team check mode stored by the Teams setting. */
    public String getTeamsMode() {
        return this.teamsMode;
    }

    /**
     * Epsilon's ally check: the shared friend list, or the team comparison
     * selected by the Teams setting (mirrors Epsilon's TargetManager.isSameTeam).
     */
    public boolean isFriendly(Player player) {
        if (player == null || mc == null || mc.player == null || player == mc.player) {
            return false;
        }
        if (EpsilonFriendManager.isFriend(player)) {
            return true;
        }
        if (TEAMS_COLOR.equals(this.teamsMode)) {
            return player.getTeam() != null && mc.player.getTeam() != null
                    && player.getTeamColor() == mc.player.getTeamColor();
        }
        if (TEAMS_SCOREBOARD.equals(this.teamsMode)) {
            String ownTeam = teamName(mc.player);
            return ownTeam != null && ownTeam.equals(teamName(player));
        }
        return false;
    }

    private static String teamName(Player player) {
        if (mc.getConnection() == null) {
            return null;
        }
        PlayerInfo info = mc.getConnection().getPlayerInfo(player.getUUID());
        return info == null || info.getTeam() == null ? null : info.getTeam().getName();
    }
}
