package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(BossHealthOverlay.class)
public class BossHealthOverlayPatch {
    @Inject(
            method = "render",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRender(BossHealthOverlay overlay, GuiGraphics graphics, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.bossBar.getValue()) {
            callbackInfo.cancel();
        }
    }
}
