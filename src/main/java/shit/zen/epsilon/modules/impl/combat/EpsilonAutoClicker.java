package shit.zen.epsilon.modules.impl.combat;

import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.KeyMapping;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon AutoClicker ported to OpenZen / 1.20.1.
 */
public class EpsilonAutoClicker extends Module {

    public static EpsilonAutoClicker INSTANCE;

    private final ModeSetting button = new ModeSetting("Button", "Left", "Right", "Both").withDefault("Both");

    private final NumberSetting leftMinCPS = new NumberSetting("Left Min CPS", 8, 1, 520, 1, () -> isLeftButtonEnabled());
    private final NumberSetting leftMaxCPS = new NumberSetting("Left Max CPS", 12, 1, 520, 1, () -> isLeftButtonEnabled());
    private final BooleanSetting leftJitter = new BooleanSetting("Left Jitter", false, () -> isLeftButtonEnabled());

    private final NumberSetting rightMinCPS = new NumberSetting("Right Min CPS", 8, 1, 520, 1, () -> isRightButtonEnabled());
    private final NumberSetting rightMaxCPS = new NumberSetting("Right Max CPS", 12, 1, 520, 1, () -> isRightButtonEnabled());
    private final BooleanSetting rightJitter = new BooleanSetting("Right Jitter", false, () -> isRightButtonEnabled());

    private final BooleanSetting enableBurst = new BooleanSetting("Enable Burst", true);
    private final NumberSetting burstChance = new NumberSetting("Burst Chance", 15, 1, 100, 1, () -> enableBurst.getValue());
    private final NumberSetting burstDuration = new NumberSetting("Burst Duration", 800, 100, 3000, 100, () -> enableBurst.getValue());
    private final NumberSetting burstCPSMultiplier = new NumberSetting("Burst CPS Multiplier", 1.8, 1.1, 3.0, 0.1, () -> enableBurst.getValue());
    private final NumberSetting decayDuration = new NumberSetting("Decay Duration", 1200, 500, 5000, 100, () -> enableBurst.getValue());
    private final NumberSetting decayCurve = new NumberSetting("Decay Curve", 1.5, 1.0, 3.0, 0.1, () -> enableBurst.getValue());

    private final BooleanSetting enableDoubleClick = new BooleanSetting("Enable Double Click", true);
    private final NumberSetting doubleClickChance = new NumberSetting("Double Click Chance", 8, 1, 50, 1, () -> enableDoubleClick.getValue());
    private final NumberSetting doubleClickDelay = new NumberSetting("Double Click Delay", 40, 10, 100, 5, () -> enableDoubleClick.getValue());

    private final BooleanSetting enableMiss = new BooleanSetting("Enable Miss", true);
    private final NumberSetting missChance = new NumberSetting("Miss Chance", 5, 1, 30, 1, () -> enableMiss.getValue());

    private final ButtonState leftState = new ButtonState();
    private final ButtonState rightState = new ButtonState();

    public EpsilonAutoClicker() {
        super("Auto Clicker", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        leftState.reset();
        rightState.reset();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        long currentTime = System.currentTimeMillis();

        if (isLeftButtonEnabled()) {
            handleButton(leftState, ClickButton.LEFT, currentTime);
        } else {
            leftState.reset();
        }

        if (isRightButtonEnabled()) {
            handleButton(rightState, ClickButton.RIGHT, currentTime);
        } else {
            rightState.reset();
        }
    }

    private boolean isLeftButtonEnabled() {
        return button.is("Left") || button.is("Both");
    }

    private boolean isRightButtonEnabled() {
        return button.is("Right") || button.is("Both");
    }

    private void handleButton(ButtonState state, ClickButton clickButton, long currentTime) {
        if (!isButtonPressed(clickButton)) {
            state.reset();
            return;
        }

        state.updateBurstState(currentTime);

        if (currentTime - state.lastClickTime < state.nextDelay) {
            handlePendingDoubleClick(state, clickButton, currentTime);
            return;
        }

        if (shouldMiss()) {
            state.lastClickTime = currentTime;
            updateNextDelay(state, clickButton, currentTime);
            return;
        }

        performClick(clickButton);
        applyJitter(clickButton);
        scheduleDoubleClick(state, currentTime);
        handlePendingDoubleClick(state, clickButton, currentTime);

        state.lastClickTime = currentTime;
        updateNextDelay(state, clickButton, currentTime);
    }

    private void updateNextDelay(ButtonState state, ClickButton clickButton, long currentTime) {
        NumberSetting minCPS = clickButton == ClickButton.LEFT ? leftMinCPS : rightMinCPS;
        NumberSetting maxCPS = clickButton == ClickButton.LEFT ? leftMaxCPS : rightMaxCPS;

        double baseCPS = randomInt(minCPS.getValue().intValue(), maxCPS.getValue().intValue());
        double adjustedCPS = applyBurstAndDecay(state, baseCPS, currentTime);

        state.nextDelay = (long) (1000.0 / adjustedCPS);
    }

    private void applyJitter(ClickButton clickButton) {
        BooleanSetting jitterSetting = clickButton == ClickButton.LEFT ? leftJitter : rightJitter;
        if (!jitterSetting.getValue()) return;

        float yaw = mc.player.getYRot();
        float pitch = mc.player.getXRot();
        float yawRandom = (float) (randomFloat(-0.5f, 0.5f) * 0.5f);
        float pitchRandom = (float) (randomFloat(-0.5f, 0.5f) * 0.5f);
        mc.player.setYRot(yaw + yawRandom);
        mc.player.setXRot(pitch + pitchRandom);
    }

    private boolean isButtonPressed(ClickButton clickButton) {
        return clickButton == ClickButton.LEFT ? mc.options.keyAttack.isDown() : mc.options.keyUse.isDown();
    }

    private void performClick(ClickButton clickButton) {
        KeyMapping key = clickButton == ClickButton.LEFT ? mc.options.keyAttack : mc.options.keyUse;
        KeyMapping.click(key.getKey());
    }

    private boolean shouldMiss() {
        if (!enableMiss.getValue()) return false;
        return randomInt(1, 100) <= missChance.getValue().intValue();
    }

    private void scheduleDoubleClick(ButtonState state, long currentTime) {
        if (!enableDoubleClick.getValue()) return;
        if (state.pendingDoubleClick) return;

        if (randomInt(1, 100) <= doubleClickChance.getValue().intValue()) {
            state.pendingDoubleClick = true;
            state.doubleClickTime = currentTime + doubleClickDelay.getValue().longValue();
        }
    }

    private void handlePendingDoubleClick(ButtonState state, ClickButton clickButton, long currentTime) {
        if (!state.pendingDoubleClick) return;
        if (currentTime < state.doubleClickTime) return;

        KeyMapping key = clickButton == ClickButton.LEFT ? mc.options.keyAttack : mc.options.keyUse;
        KeyMapping.click(key.getKey());

        state.pendingDoubleClick = false;
    }

    private double applyBurstAndDecay(ButtonState state, double value, long currentTime) {
        if (!enableBurst.getValue()) return value;

        if (state.isInBurst) {
            return value * burstCPSMultiplier.getValue().doubleValue();
        } else if (state.isInDecay) {
            double decayProgress = (double) (currentTime - state.decayStartTime) / decayDuration.getValue().doubleValue();
            decayProgress = Math.min(1.0, Math.max(0.0, decayProgress));

            double curveFactor = Math.pow(1.0 - decayProgress, decayCurve.getValue().doubleValue());
            double multiplier = 1.0 + (burstCPSMultiplier.getValue().doubleValue() - 1.0) * curveFactor;

            return value * multiplier;
        }

        return value;
    }

    private static int randomInt(int min, int max) {
        return min >= max ? min : (int) ThreadLocalRandom.current().nextLong(min, (long) max + 1L);
    }

    private static float randomFloat(float min, float max) {
        return min >= max ? min : (float) ThreadLocalRandom.current().nextDouble(min, Math.nextUp(max));
    }

    private enum ClickButton {
        LEFT("Left"),
        RIGHT("Right"),
        BOTH("Both");

        public final String name;

        ClickButton(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private class ButtonState {
        long lastClickTime = 0;
        long nextDelay = 0;

        boolean isInBurst = false;
        boolean isInDecay = false;
        long burstStartTime = 0;
        long burstEndTime = 0;
        long decayStartTime = 0;
        long decayEndTime = 0;

        boolean pendingDoubleClick = false;
        long doubleClickTime = 0;

        void updateBurstState(long currentTime) {
            if (!enableBurst.getValue()) return;

            if (isInBurst) {
                if (currentTime >= burstEndTime) {
                    isInBurst = false;
                    isInDecay = true;
                    decayStartTime = currentTime;
                }
            } else if (isInDecay) {
                if (currentTime >= decayEndTime) {
                    isInDecay = false;
                }
            } else if (randomInt(1, 100) <= burstChance.getValue().intValue()) {
                isInBurst = true;
                burstStartTime = currentTime;
                burstEndTime = currentTime + burstDuration.getValue().longValue();
                decayEndTime = burstEndTime + decayDuration.getValue().longValue();
            }
        }

        void reset() {
            lastClickTime = 0;
            nextDelay = 0;
            isInBurst = false;
            isInDecay = false;
            burstStartTime = 0;
            burstEndTime = 0;
            decayStartTime = 0;
            decayEndTime = 0;
            pendingDoubleClick = false;
            doubleClickTime = 0;
        }
    }
}
