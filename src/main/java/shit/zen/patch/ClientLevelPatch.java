package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.Slice;
import asm.patchify.annotation.WrapInvoke;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import shit.zen.ClientBase;
import shit.zen.asm.Invocation;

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

    // Coverage notes for the 26.2 MixinClientLevel hooks (no fake handlers):
    // - levelEvent(MasEffects): EpsilonMasEffects.onPacket already consumes
    //   ClientboundLevelEventPacket and calls onLevelEvent with the same
    //   position; a HEAD hook here would spawn the slam particles twice.
    // - animateTick(NoRender.barrierInvis): 1.20.1 splits this into
    //   animateTick(III) / doAnimateTick(IIII, RandomSource, Block,
    //   MutableBlockPos), and the ported EpsilonNoRender has no barrierInvis
    //   setting. Replacing the block argument without that setting would be a
    //   fake implementation.
}
