package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

/**
 * 26.2's {@code prepareFoilSubmit} has no submit-node equivalent in 1.20.1.
 * Here the item renderer decides the glint pass from {@code ItemStack.hasFoil()};
 * forcing that call to false keeps the normal model render and drops only the
 * enchanted foil buffer.
 */
@Patch(ItemRenderer.class)
public class ItemRendererPatch {

    private static final String RENDER_DESC =
            "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Z"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II"
                    + "Lnet/minecraft/client/resources/model/BakedModel;)V";

    @WrapInvoke(
            method = "render",
            desc = RENDER_DESC,
            target = "net/minecraft/world/item/ItemStack/hasFoil",
            targetDesc = "()Z"
    )
    public static boolean onHasFoil(ItemRenderer renderer, ItemStack stack, ItemDisplayContext context,
                                    boolean leftHand, PoseStack poseStack, MultiBufferSource buffer,
                                    int packedLight, int packedOverlay, BakedModel model,
                                    Invocation<ItemStack, Boolean> original) throws Exception {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.enchantGlint.getValue()) {
            return false;
        }
        return original.call();
    }
}
