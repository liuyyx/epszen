package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.SignText;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(SignRenderer.class)
public class SignRendererPatch {
    @Inject(
            method = "renderSignText",
            desc = "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/SignText;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IIIZ)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderSignText(SignRenderer renderer, BlockPos pos, SignText text, PoseStack poseStack,
                                        MultiBufferSource buffer, int packedLight, int packedOverlay,
                                        int darkColor, boolean front, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.signText.getValue()) {
            callbackInfo.cancel();
        }
    }
}
