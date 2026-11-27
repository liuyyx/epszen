package shit.zen.patch;

import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import net.minecraft.client.MouseHandler;
import shit.zen.ZenClient;
import shit.zen.event.impl.MousePressEvent;

@Patch(MouseHandler.class)
public class MouseHandlerPatch {
    @Inject(method = "onPress", desc = "(JIII)V")
    public static void onPress(MouseHandler handler, long window, int button, int action,
                               int modifiers, CallbackInfo callbackInfo) {
        if (handler == null || !ZenClient.isReady()) {
            return;
        }
        MousePressEvent event = new MousePressEvent(button, action, modifiers);
        ZenClient.getInstance().getEventBus().call(event);
        if (event.isCancelled()) {
            callbackInfo.cancel();
        }
    }
}
