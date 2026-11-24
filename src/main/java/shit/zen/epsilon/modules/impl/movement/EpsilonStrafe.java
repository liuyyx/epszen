package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.AABB;
import shit.zen.epsilon.util.MoveUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.game.MovementUtil;

public class EpsilonStrafe extends Module {

    public static EpsilonStrafe INSTANCE;

    private final BooleanSetting airStop = new BooleanSetting("Air Stop", true);
    private final BooleanSetting autoJump = new BooleanSetting("Auto Jump", true);

    public EpsilonStrafe() {
        super("Strafe", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || mc.player == null || mc.level == null) return;
        if (mc.player.isCrouching() || mc.player.isFallFlying() || mc.player.isInLava()
                || isInBlock() || mc.player.isInWater() || mc.player.getAbilities().flying
                || (EpsilonFlight.INSTANCE != null && EpsilonFlight.INSTANCE.isEnabled())
                || (EpsilonSpeed.INSTANCE != null && EpsilonSpeed.INSTANCE.isEnabled())) {
            return;
        }

        if (airStop.getValue() && !MovementUtil.isMoving()) {
            mc.player.setDeltaMovement(0.0, mc.player.getDeltaMovement().y, 0.0);
            return;
        }

        double speed = 0.2873;
        if (mc.player.hasEffect(MobEffects.MOVEMENT_SPEED) && !mc.player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)) {
            double amplifier = mc.player.getEffect(MobEffects.MOVEMENT_SPEED).getAmplifier() + 1.0;
            speed *= 1.0 + 0.2 * amplifier;
        }

        double[] strafe = MoveUtils.forward(speed);
        mc.player.setDeltaMovement(strafe[0], mc.player.getDeltaMovement().y, strafe[1]);
    }

    /**
     * KeyboardInputPatch feeds StrafeEvent.sprinting into Input.jumping, so this
     * is the 1.20.1 equivalent of Epsilon's KeyboardInputEvent.setJump(true).
     */
    @EventTarget(value = EventPriority.LOWEST)
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (autoJump.getValue() && MovementUtil.isMoving()) {
            event.setSprinting(true);
        }
    }

    private boolean isInBlock() {
        AABB box = mc.player.getBoundingBox().deflate(1.0E-6);
        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY);
        int minZ = Mth.floor(box.minZ);
        int maxX = Mth.floor(box.maxX);
        int maxY = Mth.floor(box.maxY);
        int maxZ = Mth.floor(box.maxZ);

        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    mutablePos.set(x, y, z);
                    if (mc.level.getBlockState(mutablePos).isSolidRender(mc.level, mutablePos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
