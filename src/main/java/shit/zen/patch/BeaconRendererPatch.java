package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.resources.ResourceLocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(BeaconRenderer.class)
public class BeaconRendererPatch {
    @Inject(
            method = "renderBeaconBeam",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "Lnet/minecraft/resources/ResourceLocation;FFJII[FFF)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderBeaconBeam(PoseStack poseStack, MultiBufferSource buffer,
                                          ResourceLocation beamLocation, float scale, float animationTime,
                                          long gameTime, int beamStart, int height, float[] colors,
                                          float solidRadius, float glowRadius, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.beaconBeams.getValue()) {
            callbackInfo.cancel();
        }
    }
}
