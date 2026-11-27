package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.SpawnerRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

/** Hides only the spinning display entity; the spawner cage still renders. */
@Patch(SpawnerRenderer.class)
public class SpawnerRendererPatch {

    private static final String RENDER_DESC =
            "(Lnet/minecraft/world/level/block/entity/SpawnerBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;II)V";

    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "net/minecraft/world/level/BaseSpawner/getOrCreateDisplayEntity",
            targetDesc = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/util/RandomSource;"
                    + "Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/entity/Entity;"
    )
    public static Entity onGetDisplayEntity(SpawnerRenderer renderer, SpawnerBlockEntity blockEntity,
                                            float partialTick, PoseStack poseStack, MultiBufferSource buffer,
                                            int packedLight, int packedOverlay,
                                            Invocation<BaseSpawner, Entity> original) throws Exception {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.noMobInSpawner.getValue()) {
            return null;
        }
        return original.call();
    }
}
