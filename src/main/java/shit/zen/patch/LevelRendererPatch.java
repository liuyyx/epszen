package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import shit.zen.ZenClient;
import shit.zen.event.impl.RenderEvent;

@Patch(LevelRenderer.class)
public class LevelRendererPatch {
    @Inject(
            method = "renderLevel",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;)V",
            at = @At(At.Type.TAIL)
    )
    public static void onRenderLevel(
            LevelRenderer renderer,
            PoseStack poseStack,
            float partialTick,
            long finishNanoTime,
            boolean renderBlockOutline,
            Camera camera,
            GameRenderer gameRenderer,
            LightTexture lightTexture,
            Matrix4f projection,
            CallbackInfo callbackInfo) {
        if (ZenClient.isReady()) {
            ZenClient.getInstance().getEventBus().call(new RenderEvent(poseStack, partialTick));
        }
    }

    // Coverage notes for the 26.2 MixinLevelRenderer hooks (no fake handlers):
    // - MotionBlur.captureFrame / Render3DEvent / AfterRender3DEvent: the TAIL
    //   onRenderLevel above already fires RenderEvent, which drives
    //   EpsilonMotionBlur.onRender -> MotionBlurRenderer.render (it both draws
    //   the blur and stores the previous camera matrices). A second capture
    //   hook would double-render; AfterRender3DEvent itself is not part of the
    //   ported event set, so there is no event to post here.
    // - CustomSky: no EpsilonCustomSky port exists, and 1.20.1 has no
    //   FrameGraphBuilder / FramePass to add a custom sky pass to.
    // - modifyMobEffectBlocksSky: 1.20.1 has doesMobEffectBlockSky(Camera),
    //   but the ported EpsilonNoRender has no blindness/darkness settings to
    //   gate a HEAD cancellation on.
    // - replaceEntityOutlineShader: 1.20.1 calls PostChain.process(F), not
    //   addToFrame(FrameGraphBuilder, w, h, targets), and EpsilonShaders has no
    //   ShaderManager pipeline to substitute; skipping the vanilla post chain
    //   would remove outlines without replacing them.
}
