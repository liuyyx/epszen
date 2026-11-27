package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.movement.EpsilonNoSlowdown;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.KeybindSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * 1.20.1 port of Epsilon's Key Pearl module.
 *
 * <p>OpenZen only posts keyboard key events, so the activate key is polled
 * through {@link KeybindUtils}; that also covers mouse-button bindings.</p>
 */
public class EpsilonKeyPearl extends Module {

    public static EpsilonKeyPearl INSTANCE;

    private final KeybindSetting activateKey = new KeybindSetting("Activate Key", KeybindSetting.NONE);
    private final BooleanSetting pauseOnEat = new BooleanSetting("Pause On Eat", true);
    private final NumberSetting delay = new NumberSetting("Delay", 0, 0, 20, 1);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", 0, 0, 20, 1);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true);

    private boolean pressed;
    private boolean hasActivated;
    private int clock;
    private int switchClock;
    private boolean rotationForced;
    private float appliedYaw = Float.NaN;
    private float appliedPitch = Float.NaN;

    public EpsilonKeyPearl() {
        super("Key Pearl", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
        pressed = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        releaseForcedRotation();
        resetState();
        pressed = false;
    }

    /** LOWEST runs after RotationHandler's own tick rotation pass, so the pearl is thrown facing forward. */
    @EventTarget(value = EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            pressed = false;
            return;
        }

        if (mc.screen != null) {
            pressed = false;
            return;
        }

        pressed = KeybindUtils.isPressed(activateKey.intValue());

        if (hasActivated) {
            if (switchBack.getValue()) {
                handleSwitchBack();
            } else {
                resetState();
            }
        }

        if (!pressed) return;

        FindItemResult pearl = InvUtils.findInHotbar(Items.ENDER_PEARL);
        if (!pearl.found()) {
            resetState();
            return;
        }

        if (mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL)) {
            return;
        }

        if (pauseOnEat.getValue() && isEating()) return;

        EpsilonNoSlowdown noSlowdown = EpsilonNoSlowdown.INSTANCE;
        if (noSlowdown != null && noSlowdown.isWorking()) {
            if (pauseOnEat.getValue()) return;
            EpsilonNotificationManager.INSTANCE.warning(noSlowdown.getName(),
                    "Disabled while throwing an ender pearl");
            noSlowdown.stop();
        }

        forceCurrentRotation();
        InvUtils.swap(pearl.slot(), switchBack.getValue());

        if (clock < delay.getValue().intValue()) {
            clock++;
            return;
        }

        if (!hasActivated) {
            InteractionResult result = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            if (result.consumesAction()) {
                if (swingHand.getValue()) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                } else {
                    mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
                }
            }
            hasActivated = true;
        }
    }

    private boolean isEating() {
        return mc.player.isUsingItem()
                && (mc.player.getMainHandItem().isEdible() || mc.player.getOffhandItem().isEdible());
    }

    /**
     * Epsilon's "Highest" priority rotation lock: hold the current view angle
     * for this tick so the pearl flies where the player was looking.
     */
    private void forceCurrentRotation() {
        RotationManager.INSTANCE.setTargetRotation(
                new Rotation(mc.player.getYRot(), mc.player.getXRot()));
        RotationHandler.isRotating = true;
        rotationForced = true;
        if (RotationHandler.targetRotation != null) {
            appliedYaw = RotationHandler.targetRotation.getYaw();
            appliedPitch = RotationHandler.targetRotation.getPitch();
        }
    }

    private void releaseForcedRotation() {
        if (!rotationForced) return;
        Rotation target = RotationHandler.targetRotation;
        if (target != null && Math.abs(target.getYaw() - appliedYaw) < 1.0E-3F
                && Math.abs(target.getPitch() - appliedPitch) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        rotationForced = false;
    }

    private void handleSwitchBack() {
        if (switchClock < switchDelay.getValue().intValue()) {
            switchClock++;
            return;
        }
        InvUtils.swapBack();
        resetState();
    }

    private void resetState() {
        releaseForcedRotation();
        clock = 0;
        switchClock = 0;
        hasActivated = false;
    }
}
