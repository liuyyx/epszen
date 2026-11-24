package shit.zen.epsilon.modules.impl.render;

import net.minecraft.util.Mth;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.CameraPitchEvent;
import shit.zen.event.impl.RotationAnimationEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.MathUtil;

/**
 * Port of Epsilon's Derp module.
 *
 * <p>Epsilon drove the derp angles through {@code RotationManager.setRotationsDirect} (its
 * silent-rotation manager). OpenZen has no direct equivalent: {@code RotationHandler} is a shared
 * static rotation provider owned by the combat modules, and injecting into it would both be
 * smoothed away and redirect attacks/ray traces. The visible head effect is therefore produced at
 * the render hooks instead: {@link RotationAnimationEvent} feeds the rendered head yaw/pitch and
 * {@link CameraPitchEvent} feeds the model pitch. Both listeners run at
 * {@link EventPriority#LOWEST} so they are applied after {@code RotationHandler}'s own NORMAL
 * priority handlers.</p>
 *
 * <p>Angles are resolved once per {@link TickEvent} (not once per frame) so random/jitter/spin
 * advance at the same rate as the original {@code PlayerTickEvent.Pre} state machine.</p>
 */
public class EpsilonDerp extends Module {

    public static EpsilonDerp INSTANCE;

    /** 1.20.1 hardcodes the double-tap sprint window (LocalPlayer.sprintTriggerTime) to 7 ticks;
     * the 26.2 {@code Options.sprintWindow()} setting used by the source does not exist here. */
    private static final int SPRINT_WINDOW_TICKS = 7;
    private static final int PRESS_TICK_RESET = -1000;

    private final ModeSetting yawMode = new ModeSetting("Yaw", "Static", "Offset", "Random", "Jitter", "Spin").withDefault("Random");
    private final ModeSetting pitchMode = new ModeSetting("Pitch", "Static", "Offset", "Random").withDefault("Random");
    private final BooleanSetting safePitch = new BooleanSetting("Safe Pitch", true);
    private final BooleanSetting notDuringSprint = new BooleanSetting("Not During Sprint", true);

    private final NumberSetting yawValue = new NumberSetting("Yaw Value", 0.0, -180.0, 180.0, 1.0, () -> yawMode.is("Static"));
    private final NumberSetting yawOffsetValue = new NumberSetting("Yaw Offset", 0.0, -180.0, 180.0, 1.0, () -> yawMode.is("Offset"));
    private final NumberSetting jitterForwardTicks = new NumberSetting("Forward Ticks", 2, 0, 100, 1, () -> yawMode.is("Jitter"));
    private final NumberSetting jitterBackwardTicks = new NumberSetting("Backward Ticks", 2, 0, 100, 1, () -> yawMode.is("Jitter"));
    private final NumberSetting spinSpeed = new NumberSetting("Spin Speed", 50, -70, 70, 1, () -> yawMode.is("Spin"));
    private final NumberSetting pitchValue = new NumberSetting("Pitch Value", -90.0, -180.0, 180.0, 1.0, () -> pitchMode.is("Static"));
    private final NumberSetting pitchOffsetValue = new NumberSetting("Pitch Offset", 0.0, -180.0, 180.0, 1.0, () -> pitchMode.is("Offset"));

    private int jitterTick;
    private boolean jitterForward;
    private float spinYaw;

    private int forwardPressTick = PRESS_TICK_RESET;
    private boolean forwardWasDown;
    private int doubleTapUntil = PRESS_TICK_RESET;

    private float derpYaw;
    private float derpPitch;
    private boolean active;

    public EpsilonDerp() {
        super("Derp", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        jitterTick = 0;
        jitterForward = false;
        spinYaw = 0.0F;
        forwardPressTick = PRESS_TICK_RESET;
        forwardWasDown = false;
        doubleTapUntil = PRESS_TICK_RESET;
        active = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        active = false;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            active = false;
            return;
        }

        updateForwardDoubleTap();
        if (shouldYield()) {
            active = false;
            return;
        }

        float yaw = resolveYaw();
        float pitch = resolvePitch();
        if (safePitch.getValue()) {
            pitch = Mth.clamp(pitch, -90.0F, 90.0F);
        }

        derpYaw = yaw;
        derpPitch = pitch;
        active = true;
    }

    /** Reproduces the vanilla double-tap sprint window one tick ahead of LocalPlayer.aiStep. */
    private void updateForwardDoubleTap() {
        boolean down = mc.options.keyUp.isDown();
        if (down && !forwardWasDown) {
            int now = mc.player.tickCount;
            if (now - forwardPressTick <= SPRINT_WINDOW_TICKS) {
                doubleTapUntil = now + SPRINT_WINDOW_TICKS;
            }
            forwardPressTick = now;
        }
        forwardWasDown = down;
    }

    /** Yield the rendered head to the real view for sprinting and every player-initiated action. */
    private boolean shouldYield() {
        if (notDuringSprint.getValue()
                && (mc.options.keySprint.isDown() || mc.player.isSprinting() || mc.player.tickCount <= doubleTapUntil)) {
            return true;
        }
        return mc.options.keyAttack.isDown() || mc.options.keyUse.isDown() || mc.player.isUsingItem();
    }

    private float resolveYaw() {
        if (yawMode.is("Static")) {
            return yawValue.getValue().floatValue();
        }
        if (yawMode.is("Offset")) {
            return mc.player.getYRot() + yawOffsetValue.getValue().floatValue();
        }
        if (yawMode.is("Random")) {
            return MathUtil.randomFloat(180.0F, -180.0F);
        }
        if (yawMode.is("Jitter")) {
            return jitterYaw();
        }
        if (yawMode.is("Spin")) {
            spinYaw = Mth.wrapDegrees(spinYaw + spinSpeed.getValue().intValue());
            return spinYaw;
        }
        return mc.player.getYRot();
    }

    private float resolvePitch() {
        if (pitchMode.is("Static")) {
            return pitchValue.getValue().floatValue();
        }
        if (pitchMode.is("Offset")) {
            return mc.player.getXRot() + pitchOffsetValue.getValue().floatValue();
        }
        return safePitch.getValue()
                ? MathUtil.randomFloat(90.0F, -90.0F)
                : MathUtil.randomFloat(180.0F, -180.0F);
    }

    /** State-machine version of LB's repeat(ForwardTicks){...}; repeat(BackwardTicks){...}. */
    private float jitterYaw() {
        if (jitterTick <= 0) {
            jitterForward = !jitterForward;
            jitterTick = Math.max(0, (jitterForward ? jitterForwardTicks : jitterBackwardTicks).getValue().intValue());
        }
        if (jitterTick > 0) {
            jitterTick--;
        }
        return mc.player.getYRot() + (jitterForward ? 0.0F : 180.0F);
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onRotationAnimation(RotationAnimationEvent event) {
        if (!active) {
            return;
        }
        // Equal start/end values make the renderer snap to the derp angle instead of lerping.
        event.setYaw(derpYaw);
        event.setLastYaw(derpYaw);
        event.setPitch(derpPitch);
        event.setLastPitch(derpPitch);
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onCameraPitch(CameraPitchEvent event) {
        if (!active) {
            return;
        }
        event.setPitch(derpPitch);
    }
}
