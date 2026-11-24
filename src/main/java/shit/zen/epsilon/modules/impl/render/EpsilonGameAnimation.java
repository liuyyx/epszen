package shit.zen.epsilon.modules.impl.render;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.math.Easing;
import shit.zen.utils.math.Easings;

/**
 * Port of Epsilon's Game Animation module.
 *
 * <p>The module owns the hotbar-selection and inventory-open animation state.
 * In Epsilon the animated values were consumed by three mixins that rewrote the
 * vanilla HUD/screen rendering. Those mixin sites cannot be added here, so the
 * state machine is kept intact and advanced from 1.20.1 events: the hotbar
 * animation is fed from {@link GlRenderEvent} with the vanilla 1.20.1 selection
 * sprite X, and the inventory animation is started/advanced while a container
 * screen is open. See the port report for the visual hooks that remain absent.</p>
 */
public class EpsilonGameAnimation extends Module {

    public static EpsilonGameAnimation INSTANCE;

    private static final float HOTBAR_RESET_DISTANCE = 240.0f;
    private static final long HOTBAR_ANIMATION_DURATION = 150L;
    private static final float INVENTORY_START_SCALE = 0.85f;
    private static final long INVENTORY_ANIMATION_DURATION = 180L;

    private final Animation hotbarAnimation = new Animation(Easings.EASE_OUT_POW3, HOTBAR_ANIMATION_DURATION);
    private final Animation inventoryAnimation = new Animation(Easings.EASE_OUT_POW3, INVENTORY_ANIMATION_DURATION);
    private float lastHotbarTargetX = Float.NaN;
    private boolean containerScreenActive;

    public final BooleanSetting hotbar = new BooleanSetting("Hotbar", true);
    public final BooleanSetting inventory = new BooleanSetting("Inventory", true);

    public EpsilonGameAnimation() {
        super("Game Animation", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        resetHotbarAnimation();
        resetInventoryAnimation();
        this.containerScreenActive = false;
    }

    /**
     * Returns the animated X of the hotbar selection sprite. The vanilla value
     * is returned unchanged when the animation is unavailable or a large jump
     * (world/gui switch) occurred.
     */
    public int getHotbarSelectionX(int vanillaX) {
        if (!shouldAnimateHotbar()) {
            resetHotbarAnimation();
            return vanillaX;
        }

        if (!Float.isFinite(this.lastHotbarTargetX)
                || Math.abs(this.hotbarAnimation.getValue() - vanillaX) > HOTBAR_RESET_DISTANCE) {
            resetHotbarAnimation(vanillaX);
            return vanillaX;
        }

        this.lastHotbarTargetX = vanillaX;
        this.hotbarAnimation.run(vanillaX);
        return Math.round(this.hotbarAnimation.getValue());
    }

    /** Starts the inventory open animation from its shrunken scale. */
    public void beginInventoryAnimation() {
        if (!shouldAnimateInventory()) {
            resetInventoryAnimation();
            return;
        }

        this.inventoryAnimation.setStartValue(INVENTORY_START_SCALE);
        this.inventoryAnimation.reset();
    }

    /** Advances the inventory animation and returns its current scale. */
    public float getInventoryScale() {
        if (!shouldAnimateInventory()) {
            resetInventoryAnimation();
            return 1.0f;
        }

        this.inventoryAnimation.run(1.0f);
        return this.inventoryAnimation.getValue();
    }

    /** Returns the current inventory scale without advancing the animation. */
    public float getCurrentInventoryScale() {
        return shouldAnimateInventory() ? this.inventoryAnimation.getValue() : 1.0f;
    }

    @EventTarget
    public void onGlRender(GlRenderEvent event) {
        if (!shouldAnimateHotbar() || mc.player == null || mc.getWindow() == null) {
            return;
        }
        // 1.20.1 Gui.renderHotbar: guiWidth / 2 - 91 - 1 + selectedSlot * 20
        int vanillaX = mc.getWindow().getGuiScaledWidth() / 2 - 92
                + mc.player.getInventory().selected * 20;
        getHotbarSelectionX(vanillaX);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        boolean containerOpen = mc.screen instanceof AbstractContainerScreen<?>;
        if (containerOpen) {
            if (!this.containerScreenActive) {
                this.containerScreenActive = true;
                beginInventoryAnimation();
            }
            getInventoryScale();
        } else if (this.containerScreenActive) {
            this.containerScreenActive = false;
        }
    }

    private boolean shouldAnimateHotbar() {
        return isEnabled() && this.hotbar.getValue() && mc != null && mc.player != null && mc.level != null;
    }

    private boolean shouldAnimateInventory() {
        return isEnabled() && this.inventory.getValue() && mc != null && mc.player != null && mc.level != null;
    }

    private void resetHotbarAnimation() {
        this.lastHotbarTargetX = Float.NaN;
        this.hotbarAnimation.setStartValue(0.0f);
        this.hotbarAnimation.setValue(0.0f);
        this.hotbarAnimation.setFinished(true);
    }

    private void resetHotbarAnimation(float x) {
        this.lastHotbarTargetX = x;
        this.hotbarAnimation.setStartValue(x);
        this.hotbarAnimation.setValue(x);
        this.hotbarAnimation.setFinished(true);
    }

    private void resetInventoryAnimation() {
        this.inventoryAnimation.setStartValue(1.0f);
        this.inventoryAnimation.setValue(1.0f);
        this.inventoryAnimation.setFinished(true);
    }

    /**
     * Time based float animation matching Epsilon's Animation semantics.
     * Epsilon's EASE_OUT_CUBIC is identical to OpenZen's EASE_OUT_POW3
     * (1 - (1 - t)^3).
     */
    private static final class Animation {
        private final Easing easing;
        private final long duration;
        private long startTime = System.currentTimeMillis();
        private float startValue;
        private float destinationValue;
        private float value;
        private boolean finished;

        private Animation(Easing easing, long duration) {
            this.easing = easing;
            this.duration = duration;
        }

        private void run(float destinationValue) {
            long now = System.currentTimeMillis();
            if (this.destinationValue != destinationValue) {
                this.destinationValue = destinationValue;
                reset();
            } else {
                this.finished = now - this.duration > this.startTime || this.value == destinationValue;
                if (this.finished) {
                    this.value = destinationValue;
                    return;
                }
            }

            float progress = this.duration == 0L ? 1.0f : (float) ((double) (now - this.startTime) / this.duration);
            float result = (float) this.easing.ease(progress);
            if (this.duration == 0L) {
                this.value = destinationValue;
            } else if (this.value > destinationValue) {
                this.value = this.startValue - (this.startValue - destinationValue) * result;
            } else {
                this.value = this.startValue + (destinationValue - this.startValue) * result;
            }

            if (!Float.isFinite(this.value)) {
                this.value = destinationValue;
            }
        }

        private void reset() {
            this.startTime = System.currentTimeMillis();
            this.startValue = this.value;
            this.finished = false;
        }

        private float getValue() {
            return this.value;
        }

        private void setValue(float value) {
            this.value = value;
        }

        private void setStartValue(float startValue) {
            this.startValue = startValue;
            this.value = startValue;
        }

        private void setFinished(boolean finished) {
            this.finished = finished;
        }
    }
}
