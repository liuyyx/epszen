package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BedBlock;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

public class EpsilonReverseStep extends Module {

    public static EpsilonReverseStep INSTANCE;

    private final NumberSetting fallSpeed = new NumberSetting("Fall Speed", 3.0, 0.0, 10.0, 1.0);
    private final NumberSetting fallDistance = new NumberSetting("Fall Distance", 3.0, 0.0, 10.0, 1.0);
    private final BooleanSetting vehicles = new BooleanSetting("Vehicles", false);

    public EpsilonReverseStep() {
        super("Reverse Step", Category.MOVEMENT);
        INSTANCE = this;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (EpsilonScaffold.INSTANCE != null && EpsilonScaffold.INSTANCE.isEnabled()) return;

        Entity vehicle = mc.player.getVehicle();
        if (vehicle != null && vehicles.getValue()) {
            if (canSnap(vehicle)) {
                vehicle.setDeltaMovement(vehicle.getDeltaMovement().x, -fallSpeed.getValue().doubleValue(), vehicle.getDeltaMovement().z);
            }
        } else {
            if (mc.player.isSuppressingSlidingDownLadder() || mc.player.zza == 0 && mc.player.xxa == 0) return;
            if (!isOnBed() && canSnap(mc.player)) {
                mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, -fallSpeed.getValue().doubleValue(), mc.player.getDeltaMovement().z);
            }
        }
    }

    private boolean canSnap(Entity entity) {
        if (!entity.onGround() || entity.isUnderWater() || entity.isInLava() || mc.options.keyJump.isDown() || entity.noPhysics) {
            return false;
        }
        return !mc.level.noCollision(entity.getBoundingBox().move(0.0, (float) -(fallDistance.getValue().doubleValue() + 0.01), 0.0));
    }

    private boolean isOnBed() {
        BlockPos.MutableBlockPos blockPos = mc.player.blockPosition().mutable();

        if (check(blockPos, 0, 0)) return true;

        double xa = mc.player.getX() - blockPos.getX();
        double za = mc.player.getZ() - blockPos.getZ();

        if (xa >= 0 && xa <= 0.3 && check(blockPos, -1, 0)) return true;
        if (xa >= 0.7 && check(blockPos, 1, 0)) return true;
        if (za >= 0 && za <= 0.3 && check(blockPos, 0, -1)) return true;
        if (za >= 0.7 && check(blockPos, 0, 1)) return true;

        if (xa >= 0 && xa <= 0.3 && za >= 0 && za <= 0.3 && check(blockPos, -1, -1)) return true;
        if (xa >= 0 && xa <= 0.3 && za >= 0.7 && check(blockPos, -1, 1)) return true;
        if (xa >= 0.7 && za >= 0 && za <= 0.3 && check(blockPos, 1, -1)) return true;
        return xa >= 0.7 && za >= 0.7 && check(blockPos, 1, 1);
    }

    private boolean check(BlockPos.MutableBlockPos blockPos, int x, int z) {
        blockPos.move(x, 0, z);
        boolean isBed = mc.level.getBlockState(blockPos).getBlock() instanceof BedBlock;
        blockPos.move(-x, 0, -z);
        return isBed;
    }
}
