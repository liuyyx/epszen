package shit.zen.epsilon.modules.impl.player;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import shit.zen.epsilon.util.RotationUtility;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PreMotionEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Epsilon Ghost Hand rewritten against the 1.20.1 client.
 *
 * <p>Epsilon fired a cancellable {@code StartUseItemEvent}; OpenZen fires {@link PreMotionEvent}
 * from {@code Minecraft.handleKeybinds} immediately before {@code startUseItem()}, so cancelling
 * it prevents the vanilla interaction in the same way. The scan itself keeps the original
 * 0.1-block stepping along the view ray and the two-hand fallback.</p>
 */
public class EpsilonGhostHand extends Module {

    public static EpsilonGhostHand INSTANCE;

    private final Set<BlockPos> posList = new HashSet<>();

    public EpsilonGhostHand() {
        super("Ghost Hand", Category.PLAYER);
        INSTANCE = this;
    }

    @EventTarget
    public void onPreMotion(PreMotionEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }
        if (!mc.options.keyUse.isDown()) {
            return;
        }
        if (!tryGhostHand()) {
            return;
        }
        event.setCancelled(true);
    }

    private boolean tryGhostHand() {
        float partialTicks = mc.getPartialTick();

        HitResult normalHit = mc.player.pick(mc.gameMode.getPickRange(), partialTicks, false);
        if (normalHit != null
                && mc.level.getBlockState(BlockPos.containing(normalHit.getLocation())).hasBlockEntity()) {
            return false;
        }

        Vec3 direction = RotationUtility.getRotationVector(mc.player.getXRot(), mc.player.getYRot()).scale(0.1);
        Vec3 eyePos = mc.player.getEyePosition(partialTicks);

        posList.clear();
        int maxSteps = (int) (mc.gameMode.getPickRange() * 10.0F);
        for (int i = 1; i < maxSteps; i++) {
            BlockPos pos = BlockPos.containing(eyePos.add(direction.scale(i)));
            if (!posList.add(pos)) {
                continue;
            }
            if (!mc.level.getBlockState(pos).hasBlockEntity()) {
                continue;
            }

            for (InteractionHand hand : InteractionHand.values()) {
                InteractionResult result = mc.gameMode.useItemOn(mc.player, hand,
                        new BlockHitResult(Vec3.atCenterOf(pos), RotationUtils.getDirection(pos), pos, true));
                if (result == InteractionResult.SUCCESS || result == InteractionResult.CONSUME
                        || result == InteractionResult.CONSUME_PARTIAL || result == InteractionResult.FAIL) {
                    mc.player.swing(hand);
                    return true;
                }
            }
        }
        return false;
    }
}
