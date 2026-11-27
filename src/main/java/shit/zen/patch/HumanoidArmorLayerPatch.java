package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(HumanoidArmorLayer.class)
public class HumanoidArmorLayerPatch {
    @Inject(
            method = "renderArmorPiece",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/EquipmentSlot;I"
                    + "Lnet/minecraft/client/model/HumanoidModel;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderArmorPiece(HumanoidArmorLayer<?, ?, ?> layer, PoseStack poseStack,
                                          MultiBufferSource buffer, LivingEntity entity, EquipmentSlot slot,
                                          int packedLight, HumanoidModel<?> model, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.noArmor.getValue()) {
            callbackInfo.cancel();
        }
    }
}
