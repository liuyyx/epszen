package shit.zen.epsilon.manager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import shit.zen.ClientBase;

/**
 * Epsilon TargetManager 适配层：候选目标由 OpenZen 的
 * {@link shit.zen.manager.TargetManager} 维护（其列表由 KillAura 的目标过滤逻辑填充）。
 */
public final class TargetManager {

    public static final TargetManager INSTANCE = new TargetManager();

    private LivingEntity sharedTarget;

    private TargetManager() {
    }

    /** 返回当前有效目标中离玩家最近的一个。 */
    public LivingEntity acquirePrimary() {
        List<LivingEntity> targets = currentTargets();
        if (targets.isEmpty()) {
            return null;
        }
        if (ClientBase.mc != null && ClientBase.mc.player != null) {
            targets.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(ClientBase.mc.player)));
        }
        LivingEntity primary = targets.get(0);
        if (sharedTarget == null) {
            sharedTarget = primary;
        }
        return primary;
    }

    /** 返回跨模块共享的目标；目标失效时重新从 OpenZen 的目标列表中挑选。 */
    public LivingEntity getSharedTarget() {
        List<LivingEntity> targets = currentTargets();
        if (targets.isEmpty()) {
            sharedTarget = null;
            return null;
        }
        if (sharedTarget != null && sharedTarget.isAlive() && targets.contains(sharedTarget)) {
            return sharedTarget;
        }
        sharedTarget = acquirePrimary();
        return sharedTarget;
    }

    private List<LivingEntity> currentTargets() {
        shit.zen.manager.TargetManager backend = shit.zen.manager.TargetManager.INSTANCE;
        if (backend == null) {
            return List.of();
        }
        // 走 OpenZen 已有的范围过滤入口，Float.MAX_VALUE 表示保留所有通过 KillAura 校验的目标。
        return new ArrayList<>(backend.getTargets(Float.MAX_VALUE));
    }
}
