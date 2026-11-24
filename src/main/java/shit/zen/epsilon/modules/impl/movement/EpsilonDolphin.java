package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

public class EpsilonDolphin extends Module {
    public static EpsilonDolphin INSTANCE;

    public EpsilonDolphin() {
        super("Dolphin", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (!mc.player.isInWater() || mc.player.isShiftKeyDown()) return;

        Vec3 velocity = mc.player.getDeltaMovement();
        mc.player.setDeltaMovement(velocity.x, velocity.y + 0.04, velocity.z);
    }
}
