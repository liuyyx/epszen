package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Slice;
import asm.patchify.annotation.WrapInvoke;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.Entity;
import shit.zen.ClientBase;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(ClientLevel.class)
public class ClientLevelPatch {
    @WrapInvoke(
            method = "tickNonPassenger",
            desc = "(Lnet/minecraft/world/entity/Entity;)V",
            target = "net/minecraft/world/entity/Entity/tick",
            targetDesc = "()V",
            slice = @Slice(startIndex = 2, endIndex = 2)
    )
    public static void onTickEntity(ClientLevel level, Entity entity, Invocation<Entity, Void> original) throws Exception {
        if (!ClientBase.delayPackets.isEmpty() && entity == ClientBase.mc.player) {
            Runnable delayed = ClientBase.delayPackets.poll();
            if (delayed != null) {
                delayed.run();
            }
        } else {
            original.call();
        }
    }

    // 26.2's firework-explosion particle extraction maps to the packet-driven
    // client spawn in 1.20.1; cancelling it removes the burst but not the rocket.
    @Inject(
            method = "createFireworks",
            desc = "(DDDDDDLnet/minecraft/nbt/CompoundTag;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onCreateFireworks(ClientLevel level, double x, double y, double z,
                                         double dx, double dy, double dz, CompoundTag tag,
                                         CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.fireworkExplosions.getValue()) {
            callbackInfo.cancel();
        }
    }

    // Barrier visibility in 1.20.1 comes from Block.animateTick's barrier branch.
    // Skipping only that call keeps every other block animation intact.
    @WrapInvoke(
            method = "doAnimateTick",
            desc = "(IIIILnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/block/Block;"
                    + "Lnet/minecraft/core/BlockPos$MutableBlockPos;)V",
            target = "net/minecraft/world/level/block/Block/animateTick",
            targetDesc = "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V"
    )
    public static void onAnimateTick(ClientLevel level, int x, int y, int z, int blockStateId,
                                     RandomSource random, Block block, BlockPos.MutableBlockPos mutablePos,
                                     Invocation<Block, Void> original) throws Exception {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.barrierInvis.getValue()
                && block == Blocks.BARRIER) {
            return;
        }
        original.call();
    }

    // Coverage notes for the 26.2 MixinClientLevel hooks (no fake handlers):
    // - levelEvent(MasEffects): EpsilonMasEffects.onPacket already consumes
    //   ClientboundLevelEventPacket and calls onLevelEvent with the same
    //   position; a HEAD hook here would spawn the slam particles twice.
}
