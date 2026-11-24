package shit.zen.epsilon.modules.impl.player;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

public class EpsilonAutoCrossbowRelease extends Module {
    public static EpsilonAutoCrossbowRelease INSTANCE;

    private boolean useKeyOverridden;

    public EpsilonAutoCrossbowRelease() {
        super("Auto Crossbow Release", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.useKeyOverridden = false;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.restoreUseKey();
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (!mc.player.isUsingItem()) {
            return;
        }

        ItemStack crossbow = mc.player.getUseItem();
        if (!(crossbow.getItem() instanceof CrossbowItem)) {
            return;
        }

        int chargeDuration = CrossbowItem.getChargeDuration(crossbow);
        if (mc.player.getTicksUsingItem() < chargeDuration + 1) {
            return;
        }

        this.releaseUseKey();
    }

    private void releaseUseKey() {
        if (mc == null) {
            return;
        }
        // The physical use key must be overridden explicitly: while it is held,
        // checking GLFW state here would skip the release entirely.
        this.useKeyOverridden = true;
        mc.options.keyUse.setDown(false);
    }

    private void restoreUseKey() {
        if (!this.useKeyOverridden) return;
        this.useKeyOverridden = false;
        if (mc == null) return;
        mc.options.keyUse.setDown(isPhysicalUseDown());
    }

    private boolean isPhysicalUseDown() {
        if (mc == null || mc.options == null || mc.getWindow() == null) return false;
        InputConstants.Key bound = mc.options.keyUse.getKey();
        if (bound.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), bound.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), bound.getValue());
    }
}
