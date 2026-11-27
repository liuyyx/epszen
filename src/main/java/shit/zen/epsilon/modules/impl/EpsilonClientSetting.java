package shit.zen.epsilon.modules.impl;

import java.util.List;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.Player;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.theme.EpsilonThemePalette.ThemeMode;
import shit.zen.epsilon.gui.theme.EpsilonThemePalette.ThemePreset;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.epsilon.util.EpsilonI18n;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ButtonSetting;

/**
 * Port of Epsilon's global "Client Setting" module.
 * <p>The source was a container for settings consumed by 26.2-only infrastructure.
 * The language button now drives the bundled {@link EpsilonI18n} bridge (English /
 * Chinese Simplified resources), and the theme button plus the two appearance mode
 * settings drive {@link EpsilonGuiTheme#applyPreset(ThemePreset, ThemeMode)}.</p>
 * <p>Gui Keybind, Gui Mode, Teams, Theme Preset, Theme Mode, Use MainMenu and Show
 * Welcome Screen live on this module: appearance values are read by the Epsilon GUI
 * panel and its palette adapter. The ally check driven by Epsilon's Teams setting uses
 * {@link EpsilonFriendManager} plus a local scoreboard/team-color comparison matching
 * TargetManager.isSameTeam.</p>
 * <p>AssetManager downloads/cache, TranslationManager, custom language/theme screens,
 * the TTF glyph scheduler and the chat-prefix animator have no 1.20.1 back end and are
 * omitted rather than faked; see the port report.</p>
 */
public class EpsilonClientSetting extends Module {

    public static EpsilonClientSetting INSTANCE;

    private static final ThemePreset[] THEME_PRESETS = {
            ThemePreset.TONAL_SPOT, ThemePreset.NEUTRAL, ThemePreset.VIBRANT,
            ThemePreset.EXPRESSIVE, ThemePreset.FIDELITY, ThemePreset.CONTENT,
            ThemePreset.RAINBOW, ThemePreset.FRUIT_SALAD, ThemePreset.MONOCHROME
    };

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
            "Rainbow", "FruitSalad", "Monochrome") {
        @Override
        public void onChanged(String previous, String current) {
            super.onChanged(previous, current);
            applyThemeSettings();
        }
    }.withDefault("TonalSpot");

    public final ModeSetting themeMode = new ModeSetting("Theme Mode", "Dark", "Light") {
        @Override
        public void onChanged(String previous, String current) {
            super.onChanged(previous, current);
            applyThemeSettings();
        }
    }.withDefault("Dark");

    /** Cycles the two bundled Epsilon language resources via the i18n bridge. */
    public final ButtonSetting language = new ButtonSetting("Language", this::cycleLanguage);

    /** Cycles the nine source theme presets and applies the palette globally. */
    public final ButtonSetting theme = new ButtonSetting("Theme", this::cycleTheme);

    public final BooleanSetting useMainMenu = new BooleanSetting("Use MainMenu", true);

    public final BooleanSetting showWelcomeScreen = new BooleanSetting("Show Welcome Screen", true);

    public EpsilonClientSetting() {
        super("Client Setting", Category.RENDER);
        INSTANCE = this;
        applyThemeSettings();
        updateButtonLabels();
    }

    private void cycleLanguage() {
        List<String> languages = EpsilonI18n.supportedLanguages();
        if (languages == null || languages.isEmpty()) {
            return;
        }
        int index = languages.indexOf(EpsilonI18n.currentLanguage());
        String next = languages.get((index + 1) % languages.size());
        EpsilonI18n.setLanguage(next);
        updateButtonLabels();
    }

    private void cycleTheme() {
        ThemePreset current = presetFromValue(this.themePreset == null ? null : this.themePreset.getValue())
                .sourcePreset();
        int index = -1;
        for (int i = 0; i < THEME_PRESETS.length; i++) {
            if (THEME_PRESETS[i] == current) {
                index = i;
                break;
            }
        }
        ThemePreset next = THEME_PRESETS[(index + 1) % THEME_PRESETS.length];
        if (this.themePreset != null) {
            this.themePreset.setValue(presetSettingValue(next));
        }
        applyThemeSettings();
        updateButtonLabels();
    }

    /** Mirrors the source MD3Theme.syncFromSettings for changes made outside the GUI panel. */
    private void applyThemeSettings() {
        ThemePreset preset = presetFromValue(
                this.themePreset == null ? null : this.themePreset.getValue());
        ThemeMode mode = this.themeMode != null
                && "Light".equalsIgnoreCase(this.themeMode.getValue()) ? ThemeMode.LIGHT : ThemeMode.DARK;
        EpsilonGuiTheme.applyPreset(preset, mode);
    }

    private void updateButtonLabels() {
        if (this.language != null) {
            this.language.setName("Language: " + EpsilonI18n.languageLabel(EpsilonI18n.currentLanguage()));
        }
        if (this.theme != null) {
            ThemePreset preset = presetFromValue(
                    this.themePreset == null ? null : this.themePreset.getValue());
            this.theme.setName("Theme: " + presetLabel(preset));
        }
    }

    private static ThemePreset presetFromValue(String value) {
        if (value != null) {
            for (ThemePreset preset : ThemePreset.values()) {
                if (preset.name().replace("_", "").equalsIgnoreCase(value)) {
                    return preset;
                }
            }
        }
        return ThemePreset.TONAL_SPOT;
    }

    private static String presetSettingValue(ThemePreset preset) {
        return switch (preset.sourcePreset()) {
            case NEUTRAL -> "Neutral";
            case VIBRANT -> "Vibrant";
            case EXPRESSIVE -> "Expressive";
            case FIDELITY -> "Fidelity";
            case CONTENT -> "Content";
            case RAINBOW -> "Rainbow";
            case FRUIT_SALAD -> "FruitSalad";
            case MONOCHROME -> "Monochrome";
            default -> "TonalSpot";
        };
    }

    private static String presetLabel(ThemePreset preset) {
        return switch (preset.sourcePreset()) {
            case NEUTRAL -> "Neutral";
            case VIBRANT -> "Vibrant";
            case EXPRESSIVE -> "Expressive";
            case FIDELITY -> "Fidelity";
            case CONTENT -> "Content";
            case RAINBOW -> "Rainbow";
            case FRUIT_SALAD -> "Fruit Salad";
            case MONOCHROME -> "Monochrome";
            default -> "Tonal Spot";
        };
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
