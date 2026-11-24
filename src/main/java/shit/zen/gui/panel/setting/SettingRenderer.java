package shit.zen.gui.panel.setting;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.settings.Setting;

public interface SettingRenderer {
    int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width, int mouseX, int mouseY, float alpha, float scale);

    boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY, int button, float scale);

    boolean supports(Setting<?> setting);

    /** Handles a key while this renderer's setting is focused; false lets the GUI keep routing it. */
    default boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return false;
    }

    /** Handles a typed character while this renderer's setting is focused. */
    default boolean charTyped(char codePoint, int modifiers) {
        return false;
    }

    /** Called when focus leaves the setting so an unfinished edit can be committed or dropped. */
    default void onFocusLost() {
    }

    default int getHeight(Setting<?> setting, float scale) {
        return Math.round(20.0f * scale);
    }

    default void onMouseMove(double mouseX, double mouseY) {
    }

    void onMouseRelease(double mouseX, double mouseY, int button);
}
