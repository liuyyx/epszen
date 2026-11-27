package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import net.minecraft.network.chat.Style;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

/** 26.2's Font#getGlyph obfuscation modifier maps to StringRenderOutput#accept. */
@Patch(className = "net.minecraft.client.gui.Font$StringRenderOutput")
public class FontPatch {

    @WrapInvoke(
            method = "accept",
            desc = "(ILnet/minecraft/network/chat/Style;I)Z",
            target = "net/minecraft/network/chat/Style/isObfuscated",
            targetDesc = "()Z"
    )
    public static boolean onIsObfuscated(Object output, int codePoint, Style style, int width,
                                         Invocation<Style, Boolean> original) throws Exception {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.obfuscation.getValue()) {
            return false;
        }
        return original.call();
    }
}
