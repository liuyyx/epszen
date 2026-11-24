package shit.zen.epsilon.gui;

import shit.zen.ClientBase;
import shit.zen.epsilon.gui.hudeditor.EpsilonHudEditorScreen;
import shit.zen.epsilon.gui.screen.EpsilonMainMenuScreen;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.gui.NewClickGui;
import shit.zen.gui.OldClickGui;
import shit.zen.gui.PanelClickGui;

/** Central entry points for the Epsilon GUI, replacing the removed Zen ClickGuiModule. */
public final class EpsilonGuiIntegration {
    private EpsilonGuiIntegration() {
    }

    /** Opens the ClickGui selected by EpsilonClientSetting's Gui Mode (Dropdown/Panel/New). */
    public static void openClickGui() {
        EpsilonClientSetting cs = EpsilonClientSetting.INSTANCE;
        String style = cs == null ? "Dropdown" : cs.getGuiStyle();
        if ("Panel".equals(style)) {
            ClientBase.mc.setScreen(PanelClickGui.panelClickGui);
        } else if ("New".equals(style)) {
            ClientBase.mc.setScreen(new NewClickGui());
        } else {
            ClientBase.mc.setScreen(new OldClickGui());
        }
    }

    public static void openHudEditor() {
        ClientBase.mc.setScreen(EpsilonHudEditorScreen.INSTANCE);
    }

    public static void openMainMenu() {
        ClientBase.mc.setScreen(EpsilonMainMenuScreen.INSTANCE);
    }
}
