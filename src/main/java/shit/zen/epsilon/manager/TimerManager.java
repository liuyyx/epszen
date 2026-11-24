package shit.zen.epsilon.manager;

import shit.zen.ZenClient;

/**
 * Epsilon TimerManager 适配层：OpenZen 通过 {@link ZenClient#serverTickRate}
 * 与已有的 TimerPatch 控制客户端 tick 速率，无需新增补丁。
 */
public final class TimerManager {

    public static final TimerManager INSTANCE = new TimerManager();

    /** 与 ZenClient / TimerPatch 的默认倍率一致。 */
    public static final float DEFAULT_RATE = 1.0f;
    private static final float MIN_RATE = 0.1f;
    private static final float MAX_RATE = 20.0f;

    private TimerManager() {
    }

    public void set(double factor) {
        if (!Double.isFinite(factor)) {
            return;
        }
        float rate = (float) factor;
        if (!Float.isFinite(rate)) {
            return;
        }
        ZenClient.serverTickRate = Math.min(MAX_RATE, Math.max(MIN_RATE, rate));
    }

    public void reset() {
        ZenClient.serverTickRate = DEFAULT_RATE;
    }

    public float get() {
        return ZenClient.serverTickRate;
    }

    public float getDefault() {
        return DEFAULT_RATE;
    }
}
