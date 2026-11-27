package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(ChatComponent.class)
public class ChatComponentPatch {
    @Inject(
            method = "render",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;III)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRender(ChatComponent chat, GuiGraphics graphics, int x, int y, int lineHeight,
                                CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.chat.getValue()) {
            callbackInfo.cancel();
        }
    }
}
