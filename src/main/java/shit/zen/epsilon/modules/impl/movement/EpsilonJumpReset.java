package shit.zen.epsilon.modules.impl.movement;

import shit.zen.event.EventTarget;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

public class EpsilonJumpReset extends Module {

    public static EpsilonJumpReset INSTANCE;

    public EpsilonJumpReset() {
        super("Jump Reset", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.player.onGround() && mc.player.hurtTime == 9) {
            event.setSprinting(true);
        }
    }
}
