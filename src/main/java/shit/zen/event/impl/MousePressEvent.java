package shit.zen.event.impl;

import shit.zen.event.Event;

/** GLFW mouse button press/release callback, posted before vanilla button handling. */
public class MousePressEvent extends Event {
    private final int button;
    private final int action;
    private final int modifiers;

    public MousePressEvent(int button, int action, int modifiers) {
        this.button = button;
        this.action = action;
        this.modifiers = modifiers;
    }

    public int getButton() {
        return this.button;
    }

    public int getAction() {
        return this.action;
    }

    public int getModifiers() {
        return this.modifiers;
    }
}
