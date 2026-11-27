package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BannerRenderer;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(BannerRenderer.class)
public class BannerRendererPatch {
    @Inject(
            method = "render",
            desc = "(Lnet/minecraft/world/level/block/entity/BannerBlockEntity;F"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRender(BannerRenderer renderer, BannerBlockEntity blockEntity, float partialTick,
                                PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                                int packedOverlay, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.bannerRender.getValue()) {
            callbackInfo.cancel();
        }
    }
}
