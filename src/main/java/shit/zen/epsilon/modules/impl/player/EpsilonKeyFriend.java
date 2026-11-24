package shit.zen.epsilon.modules.impl.player;

import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import org.lwjgl.glfw.GLFW;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.KeyEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.KeybindSetting;

/**
 * 1.20.1 port of Epsilon's Key Friend module.
 *
 * <p>OpenZen has no native friend manager, but the Epsilon port shares one
 * through {@link EpsilonFriendManager} so toggling a friend here is visible to
 * every other ported module. Keyboard presses are handled through
 * {@link KeyEvent}; mouse buttons have no OpenZen event and are polled from
 * GLFW on client ticks.</p>
 */
public class EpsilonKeyFriend extends Module {

    public static EpsilonKeyFriend INSTANCE;

    private final KeybindSetting activateKey = new KeybindSetting(
            "Activate Key", KeybindSetting.encodeMouseButton(GLFW.GLFW_MOUSE_BUTTON_MIDDLE));

    private boolean inputHeld;

    public EpsilonKeyFriend() {
        super("Key Friend", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        inputHeld = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        inputHeld = false;
    }

    @EventTarget(value = 0)
    public void onKey(KeyEvent event) {
        int key = activateKey.intValue();
        if (KeybindUtils.isMouseButton(key) || event.getKeyCode() != key) {
            return;
        }
        if (event.isPressed()) {
            if (!inputHeld && handleInput(key)) {
                event.setCancelled(true);
            }
            inputHeld = true;
        } else {
            inputHeld = false;
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        int key = activateKey.intValue();
        if (!KeybindUtils.isMouseButton(key)) {
            return;
        }
        boolean pressed = KeybindUtils.isPressed(key);
        if (pressed && !inputHeld) {
            handleInput(key);
        }
        inputHeld = pressed;
    }

    private boolean handleInput(int key) {
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null
                || key != activateKey.intValue()
                || !(mc.hitResult instanceof EntityHitResult hitResult)
                || !(hitResult.getEntity() instanceof Player player)) {
            return false;
        }

        String playerName = player.getGameProfile().getName();
        if (EpsilonFriendManager.isFriend(playerName)) {
            EpsilonFriendManager.remove(playerName);
            EpsilonNotificationManager.INSTANCE.error(getName(), "Removed " + playerName + " from friends");
        } else {
            EpsilonFriendManager.add(playerName);
            EpsilonNotificationManager.INSTANCE.success(getName(), "Added " + playerName + " as a friend");
        }
        return true;
    }

    public static boolean isFriend(String name) {
        return EpsilonFriendManager.isFriend(name);
    }

    public static void addFriend(String name) {
        EpsilonFriendManager.add(name);
    }

    public static void removeFriend(String name) {
        EpsilonFriendManager.remove(name);
    }

    public static void clearFriends() {
        EpsilonFriendManager.clear();
    }

    public static List<String> getFriends() {
        return EpsilonFriendManager.names();
    }
}
