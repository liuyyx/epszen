package shit.zen.epsilon.modules.impl.movement;

import shit.zen.event.EventTarget;
import shit.zen.event.impl.SprintEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.epsilon.modules.impl.player.EpsilonInvManager;

public class EpsilonAutoSprint extends Module {

    public static EpsilonAutoSprint INSTANCE;

    public EpsilonAutoSprint() {
        super("Auto Sprint", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget(value = 4)
    public void onSprint(SprintEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (EpsilonInvManager.INSTANCE != null
                && EpsilonInvManager.INSTANCE.isEnabled()
                && EpsilonInvManager.INSTANCE.isSprintTransitionPending()) return;
        if (mc.screen == null) {
            mc.player.setSprinting(true);
        }
    }
}
