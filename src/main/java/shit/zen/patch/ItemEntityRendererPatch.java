package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.Slice;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonItemPhysics;

/**
 * 26.2's {@code MixinItemEntityRenderer} applied the physics transform right after the submit
 * node's first {@code pushPose} and redirected the vanilla bob/spin calls. In 1.20.1 the same
 * three call sites live in {@code ItemEntityRenderer.render(ItemEntity, float, float, PoseStack,
 * MultiBufferSource, int)}: one outer pushPose, the bob translate, and the Y-axis spin. The slice
 * selects only the outer pushPose so per-item stack pushes are left untouched; the two wraps
 * suppress every translate/mulPose in the method, matching the source redirects.
 */
@Patch(ItemEntityRenderer.class)
public class ItemEntityRendererPatch {

    private static final String RENDER_DESC =
            "(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "com/mojang/blaze3d/vertex/PoseStack/pushPose",
            targetDesc = "()V",
            slice = @Slice(startIndex = 1, endIndex = 1)
    )
    public static void onPushPose(ItemEntityRenderer renderer, ItemEntity entity, float entityYaw,
                                  float partialTick, PoseStack poseStack, MultiBufferSource buffer,
                                  int packedLight, Invocation<PoseStack, Void> original) throws Exception {
        original.call();
        EpsilonItemPhysics physics = EpsilonItemPhysics.INSTANCE;
        if (physics == null || !physics.isEnabled()) {
            return;
        }
        ItemStack stack = entity.getItem();
        if (stack == null || stack.isEmpty()) {
            return;
        }

        // 26.2 uses state.item.getModelBoundingBox().minY + 0.0625F. 1.20.1's BakedModel has no
        // bounding box; the GROUND transform's Y scale is the value vanilla itself uses to seat
        // the item, so it supplies the equivalent lift here.
        ItemRenderer itemRenderer = Minecraft.getInstance().getItemRenderer();
        BakedModel model = itemRenderer.getModel(stack, entity.level(), null, entity.getId());
        float groundScale = model.getTransforms().getTransform(ItemDisplayContext.GROUND).scale.y();
        float modelBottom = Math.max(0.0f, 0.25f * groundScale) + 0.0625f;

        poseStack.translate(0.0f, modelBottom, 0.0f);
        poseStack.mulPose(Axis.XP.rotationDegrees(90.0f));
        poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(partialTick, entity.yRotO, entity.getYRot())));
        if (!entity.onGround()) {
            // render state's ageInTicks corresponds to entity age plus the partial tick here.
            poseStack.mulPose(Axis.XP.rotationDegrees((entity.getAge() + partialTick) * 8.0f));
        }
    }

    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "com/mojang/blaze3d/vertex/PoseStack/translate",
            targetDesc = "(FFF)V"
    )
    public static void onVanillaTranslate(ItemEntityRenderer renderer, ItemEntity entity,
                                          float entityYaw, float partialTick, PoseStack poseStack,
                                          MultiBufferSource buffer, int packedLight,
                                          Invocation<PoseStack, Void> original) throws Exception {
        EpsilonItemPhysics physics = EpsilonItemPhysics.INSTANCE;
        if (physics != null && physics.isEnabled()) {
            return;
        }
        original.call();
    }

    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "com/mojang/blaze3d/vertex/PoseStack/mulPose",
            targetDesc = "(Lorg/joml/Quaternionfc;)V"
    )
    public static void onVanillaSpin(ItemEntityRenderer renderer, ItemEntity entity,
                                     float entityYaw, float partialTick, PoseStack poseStack,
                                     MultiBufferSource buffer, int packedLight,
                                     Invocation<PoseStack, Void> original) throws Exception {
        EpsilonItemPhysics physics = EpsilonItemPhysics.INSTANCE;
        if (physics != null && physics.isEnabled()) {
            return;
        }
        original.call();
    }
}
