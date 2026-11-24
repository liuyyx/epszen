package shit.zen.patch;

import asm.patchify.annotation.Overwrite;
import asm.patchify.annotation.Patch;
import java.lang.reflect.Field;
import net.minecraft.client.Timer;
import net.minecraft.util.Mth;
import shit.zen.ZenClient;
import shit.zen.asm.Bootstrap;
import shit.zen.utils.misc.ReflectionUtil;

@Patch(Timer.class)
public class TimerPatch {
    private static Field lastMsField;

    @Overwrite(method = "advanceTime", desc = "(J)I")
    public static int overwriteAdvanceTime(Timer timer, long currentMs) {
        long lastMs = (Long) ReflectionUtil.getStaticField(timer, "lastMs", "net/minecraft/client/Timer");
        float msPerTick = (Float) ReflectionUtil.getStaticField(timer, "msPerTick", "net/minecraft/client/Timer");
        float deltaTicks = (float) (currentMs - lastMs) / msPerTick;

        // 未初始化或非法的倍率会让 tickDelta 变成 0/NaN，导致客户端停止推进 tick。
        float rate = ZenClient.serverTickRate;
        if (!Float.isFinite(rate) || rate <= 0.0f) {
            rate = 1.0f;
        }
        timer.tickDelta = rate == 1.0f ? deltaTicks : deltaTicks * rate;

        // 与 MC 1.20.1 Timer.advanceTime(J) 一致：delta 基于旧 lastMs 计算，
        // 随后 lastMs = currentMs，再累加 partialTick 并取出整 tick 数。
        setLastMs(timer, currentMs);
        timer.partialTick += timer.tickDelta;
        int wholeTicks = Mth.floor(timer.partialTick);
        timer.partialTick -= (float) wholeTicks;
        return wholeTicks;
    }

    /**
     * Timer.lastMs 是 primitive long。ReflectionUtil.setInstanceField 内部走的是
     * Unsafe.putObject，会把 Long 对象的引用写进 long 字段，使 lastMs 变成垃圾值，
     * 下一次 delta 暴涨并触发疯狂补 tick。这里按字段真实类型写入。
     */
    private static void setLastMs(Timer timer, long currentMs) {
        Field field = lastMsField;
        if (field == null) {
            String mapped = Bootstrap.remapField("net/minecraft/client/Timer", "lastMs");
            try {
                field = Timer.class.getDeclaredField(mapped);
            } catch (NoSuchFieldException e) {
                if (mapped.equals("lastMs")) {
                    throw new IllegalStateException("Timer.lastMs field not found", e);
                }
                try {
                    field = Timer.class.getDeclaredField("lastMs");
                } catch (NoSuchFieldException e2) {
                    e2.addSuppressed(e);
                    throw new IllegalStateException("Timer.lastMs field not found", e2);
                }
            }
            field.setAccessible(true);
            lastMsField = field;
        }
        try {
            field.setLong(timer, currentMs);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Unable to write Timer.lastMs", e);
        }
    }
}
