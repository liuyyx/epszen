package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import asm.patchify.annotation.Slice;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonYsmModel;
import shit.zen.event.impl.RenderEntityEvent;
import shit.zen.event.impl.RotationAnimationEvent;

@Patch(LivingEntityRenderer.class)
public class LivingEntityRendererPatch {
    @Inject(
            method = "render",
            desc = "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderPre(
            LivingEntityRenderer<?, ?> renderer, LivingEntity entity, float yaw, float partialTick,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo callbackInfo) {
        if (!ZenClient.isReady()) return;
        RenderEntityEvent.Post pre = new RenderEntityEvent.Post(renderer, entity, poseStack, bufferSource, partialTick, packedLight);
        ZenClient.getInstance().getEventBus().call(pre);
        if (pre.isCancelled()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "render",
            desc = "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(At.Type.TAIL)
    )
    public static void onRenderPost(
            LivingEntityRenderer<?, ?> renderer, LivingEntity entity, float yaw, float partialTick,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo callbackInfo) {
        if (EpsilonYsmModel.INSTANCE != null) {
            EpsilonYsmModel.INSTANCE.endThirdPerson();
        }
        if (!ZenClient.isReady()) return;
        RenderEntityEvent.Pre post = new RenderEntityEvent.Pre(renderer, entity, poseStack, bufferSource, partialTick, packedLight);
        ZenClient.getInstance().getEventBus().call(post);
    }

    // PatchTransformer.wrapInvoke now tries strict owner+name+desc matching first,
    // so this slice index is independent of the other Mth.* wraps in this patch.
    // LivingEntityRenderer.render holds 3 Mth.rotLerp(FFF)F calls in order:
    //   1: body yaw    (Mth.rotLerp(g, yBodyRotO, yBodyRot))
    //   2: head yaw    (Mth.rotLerp(g, yHeadRotO, yHeadRot))      <- we want this
    //   3: head yaw recalc in the conditional branch
    @WrapInvoke(
            method = "render",
            desc = "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            target = "net/minecraft/util/Mth/rotLerp",
            targetDesc = "(FFF)F",
            slice = @Slice(startIndex = 2, endIndex = 2)
    )
    public static float onRenderHeadYawLerp(
            LivingEntityRenderer<?, ?> renderer, LivingEntity entity, float entityYaw, float partialTick,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            Invocation<Object, Float> original) throws Exception {
        float delta = (Float) original.args().get(0);
        float start = (Float) original.args().get(1);
        float end   = (Float) original.args().get(2);
        RotationAnimationEvent event = new RotationAnimationEvent(end, start, 0.0f, 0.0f);
        if (ZenClient.isReady() && entity == ClientBase.mc.player) {
            ZenClient.getInstance().getEventBus().call(event);
        }
        return Mth.rotLerp(delta, event.getLastYaw(), event.getYaw());
    }

    // Only one Mth.lerp(FFF)F call site in LivingEntityRenderer.render (pitch
    // lerp: Mth.lerp(g, xRotO, getXRot())). The strict matcher in
    // PatchTransformer.wrapInvoke filters out the three Mth.rotLerp calls, so
    // slice (1,1) is the right pick.
    @WrapInvoke(
            method = "render",
            desc = "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            target = "net/minecraft/util/Mth/lerp",
            targetDesc = "(FFF)F",
            slice = @Slice(startIndex = 1, endIndex = 1)
    )
    public static float onRenderPitchLerp(
            LivingEntityRenderer<?, ?> renderer, LivingEntity entity, float entityYaw, float partialTick,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            Invocation<Object, Float> original) throws Exception {
        float delta = (Float) original.args().get(0);
        float start = (Float) original.args().get(1);
        float end   = (Float) original.args().get(2);
        RotationAnimationEvent event = new RotationAnimationEvent(0.0f, 0.0f, end, start);
        if (ZenClient.isReady() && entity == ClientBase.mc.player) {
            ZenClient.getInstance().getEventBus().call(event);
        }
        return Mth.lerp(delta, event.getLastPitch(), event.getPitch());
    }

    private static final String RENDER_DESC =
            "(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String MODEL_RENDER_DESC =
            "(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V";
    private static final String LAYER_RENDER_DESC =
            "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I"
                    + "Lnet/minecraft/world/entity/Entity;FFFFFF)V";

    /**
     * 26.2 的 {@code SubmitNodeCollector.submitModel} 替换为 1.20.1 的
     * {@code EntityModel.renderToBuffer} 调用点。这里已经完成 setupAnim 并处于
     * 实体本地 PoseStack，YSM 几何直接提交到当前 bufferSource，无需 26.2 的
     * 矩阵逆变换握手。失败时调用原版模型，保证不出现空身体。
     */
    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "net/minecraft/client/model/EntityModel/renderToBuffer",
            targetDesc = MODEL_RENDER_DESC
    )
    public static void onRenderYsmBody(
            LivingEntityRenderer<?, ?> renderer, LivingEntity entity, float yaw, float partialTick,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            Invocation<Object, Void> original) throws Exception {
        if (ZenClient.isReady() && EpsilonYsmModel.INSTANCE != null
                && EpsilonYsmModel.INSTANCE.replaceBody(renderer, entity, poseStack,
                bufferSource, packedLight, partialTick)) {
            return;
        }
        original.call();
    }

    /** YSM 接管身体时跳过原版渲染层（源用 {@code shouldRenderLayers} 返回 false）。 */
    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "net/minecraft/client/renderer/entity/layers/RenderLayer/render",
            targetDesc = LAYER_RENDER_DESC
    )
    public static void onRenderYsmLayer(
            LivingEntityRenderer<?, ?> renderer, LivingEntity entity, float yaw, float partialTick,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            Invocation<Object, Void> original) throws Exception {
        if (ZenClient.isReady() && EpsilonYsmModel.INSTANCE != null
                && EpsilonYsmModel.INSTANCE.isHandling()) {
            return;
        }
        original.call();
    }
}
