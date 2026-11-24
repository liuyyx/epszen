package shit.zen.patch;

import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import net.minecraft.client.gui.screens.TitleScreen;
import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiIntegration;
import shit.zen.epsilon.gui.screen.EpsilonWelcomeScreen;

/** Redirects the vanilla title screen to Epsilon's welcome/main menu, once per session. */
@Patch(TitleScreen.class)
public class TitleScreenPatch {
    private static boolean redirected;

    @Inject(method = "init", desc = "()V")
    public static void onInit(TitleScreen screen, CallbackInfo callbackInfo) {
        if (redirected) {
            return;
        }
        redirected = true;
        try {
            if (EpsilonWelcomeScreen.shouldShow()) {
                ClientBase.mc.setScreen(EpsilonWelcomeScreen.INSTANCE);
            } else {
                EpsilonGuiIntegration.openMainMenu();
            }
        } catch (Throwable throwable) {
            ClientBase.logger.error("TitleScreenPatch redirect failed", throwable);
        }
    }
}
