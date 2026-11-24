package shit.zen.epsilon.manager;

import java.util.concurrent.atomic.AtomicInteger;

/** Epsilon SkipTickUtility 适配层：移植模块共用的逐刻跳过计数器。 */
public final class SkipTickUtility {

    private static final AtomicInteger SKIP_TICKS = new AtomicInteger();

    private SkipTickUtility() {
    }

    public static void addSkipTicks(int ticks) {
        if (ticks <= 0) {
            return;
        }
        while (true) {
            int current = SKIP_TICKS.get();
            if (current >= Integer.MAX_VALUE) {
                return;
            }
            long next = Math.min((long) Integer.MAX_VALUE, (long) current + (long) ticks);
            if (SKIP_TICKS.compareAndSet(current, (int) next)) {
                return;
            }
        }
    }

    public static boolean consumeSkipTick() {
        while (true) {
            int current = SKIP_TICKS.get();
            if (current <= 0) {
                return false;
            }
            if (SKIP_TICKS.compareAndSet(current, current - 1)) {
                return true;
            }
        }
    }

    public static void reset() {
        SKIP_TICKS.set(0);
    }
}
