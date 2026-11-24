package shit.zen.epsilon.modules.impl.movement;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ChatScreen;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;

/**
 * Port of Epsilon's GUI Move module.
 *
 * <p>Epsilon wrote a {@code KeyboardInputEvent}; that event does not exist on
 * 1.20.1. The equivalent hook here is {@link StrafeEvent}, fired at the tail of
 * {@code KeyboardInput.tick} by OpenZen's input patch. Its {@code sprinting}
 * field is written back to {@code Input.jumping}, so it carries the jump input.
 * Sneak and sprint have no writable input field on that event; they are applied
 * as player state so the {@code Sneak} setting keeps its original meaning.
 */
public class EpsilonGUIMove extends Module {

    public static EpsilonGUIMove INSTANCE;

    private final BooleanSetting sneakValue = new BooleanSetting("Sneak", false);

    public EpsilonGUIMove() {
        super("GUI Move", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null || mc.screen == null || mc.screen instanceof ChatScreen) {
            return;
        }

        event.setSprinting(isKeyDown(mc.options.keyJump));
        event.setForward(getMovementSpeed(isKeyDown(mc.options.keyUp), isKeyDown(mc.options.keyDown)));
        event.setStrafe(getMovementSpeed(isKeyDown(mc.options.keyLeft), isKeyDown(mc.options.keyRight)));

        if (sneakValue.getValue()) {
            mc.player.input.shiftKeyDown = isKeyDown(mc.options.keyShift);
        }
        mc.player.setSprinting(isKeyDown(mc.options.keySprint));
    }

    private boolean isKeyDown(KeyMapping mapping) {
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), mapping.getDefaultKey().getValue());
    }

    private static float getMovementSpeed(boolean forward, boolean back) {
        if (forward == back) {
            return 0.0F;
        }
        return forward ? 1.0F : -1.0F;
    }
}
