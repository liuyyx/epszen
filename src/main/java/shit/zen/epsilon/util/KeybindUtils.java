package shit.zen.epsilon.util;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;
import shit.zen.ClientBase;

/**
 * Key binding state helper for ported Epsilon modules.
 *
 * <p>Epsilon encodes keyboard codes as GLFW key codes and mouse buttons as
 * negative values, with -1 meaning "no binding". OpenZen stores such bindings
 * in a NumberSetting, so this helper reproduces the original encoding on the
 * 1.20.1 client.</p>
 */
public final class KeybindUtils extends ClientBase {

    public static final int NONE = -1;
    public static final int MOUSE_OFFSET = -2;

    public static boolean isMouseButton(int keyBind) {
        return keyBind <= MOUSE_OFFSET;
    }

    public static int encodeMouseButton(int button) {
        return MOUSE_OFFSET - button;
    }

    public static int decodeMouseButton(int keyBind) {
        return MOUSE_OFFSET - keyBind;
    }

    public static boolean isPressed(int keyBind) {
        if (keyBind == NONE || mc == null || mc.getWindow() == null) {
            return false;
        }
        long window = mc.getWindow().getWindow();
        if (isMouseButton(keyBind)) {
            return GLFW.glfwGetMouseButton(window, decodeMouseButton(keyBind)) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, keyBind);
    }

    private KeybindUtils() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
