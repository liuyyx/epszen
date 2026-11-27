package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.LivingEntity;
import shit.zen.ZenClient;
import shit.zen.modules.impl.render.NameTags;
import shit.zen.epsilon.modules.impl.render.EpsilonCrystalChams;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(EntityRenderer.class)
public class EntityRendererPatch {
    @Inject(
            method = "renderNameTag",
            desc = "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderNameTag(EntityRenderer<?> renderer, Entity entity, Component component, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.noNametags.getValue()) {
            callbackInfo.cancel();
            return;
        }
        if (entity instanceof LivingEntity && ZenClient.isReady() && NameTags.INSTANCE != null && NameTags.INSTANCE.isEnabled()) {
            callbackInfo.cancel();
        }
    }

    // 26.2 MixinEntityRenderer#hookShouldRender cancels End Crystals for
    // Crystal Chams and hidden entity types for No Render. 1.20.1 keeps the
    // same shouldRender(Entity, Frustum, camX, camY, camZ) signature, so a HEAD
    // inject can return false through CallbackInfo.result. Forwarding matches
    // receiver + Entity + Frustum + three doubles + CallbackInfo exactly.
    @Inject(
            method = "shouldRender",
            desc = "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z",
            at = @At(At.Type.HEAD)
    )
    public static void onShouldRender(EntityRenderer<?> renderer, Entity entity, Frustum frustum,
                                      double camX, double camY, double camZ, CallbackInfo callbackInfo) {
        if (EpsilonCrystalChams.INSTANCE != null && EpsilonCrystalChams.INSTANCE.isEnabled()
                && entity instanceof EndCrystal) {
            callbackInfo.result = Boolean.FALSE;
            callbackInfo.cancel();
            return;
        }
        if (EpsilonNoRender.INSTANCE != null && EpsilonNoRender.INSTANCE.isEnabled()) {
            boolean dead = EpsilonNoRender.INSTANCE.noDeadEntities.getValue()
                    && entity instanceof LivingEntity living && living.deathTime > 0;
            boolean falling = EpsilonNoRender.INSTANCE.fallingBlocks.getValue()
                    && entity instanceof FallingBlockEntity;
            if (dead || falling || EpsilonNoRender.INSTANCE.noEntity(entity.getType())) {
                callbackInfo.result = Boolean.FALSE;
                callbackInfo.cancel();
            }
        }
    }

    // Not portable here: 1.20.1 EntityRenderer has neither extractRenderState
    // nor finalizeRenderState, so there is no EntityRenderState to tint for
    // Shaders and no state-finalization hook to cancel. EpsilonShaders applies
    // its outline colour as a RenderEvent overlay instead; dead-entity hiding
    // is covered by this shouldRender hook and LivingEntityRendererPatch's
    // RenderEntityEvent cancellation.
}
