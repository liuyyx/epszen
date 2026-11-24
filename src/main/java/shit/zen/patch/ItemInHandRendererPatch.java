package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import asm.patchify.annotation.Slice;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.lang.reflect.Field;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.UseAnim;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.asm.Invocation;
import shit.zen.event.impl.UpdateHeldItemEvent;
import shit.zen.epsilon.modules.impl.render.EpsilonHandView;
import shit.zen.modules.impl.render.OldHitting;
import shit.zen.utils.misc.ReflectionUtil;

@Patch(ItemInHandRenderer.class)
public class ItemInHandRendererPatch {
    @WrapInvoke(
            method = "tick",
            desc = "()V",
            target = "net/minecraft/world/entity/LivingEntity/getMainHandItem",
            targetDesc = "()Lnet/minecraft/world/item/ItemStack;"
    )
    public static ItemStack onGetMainHandItem(ItemInHandRenderer renderer, Invocation<ItemInHandRenderer, ItemStack> original) {
        UpdateHeldItemEvent event = new UpdateHeldItemEvent(InteractionHand.MAIN_HAND, ClientBase.mc.player.getMainHandItem());
        if (ZenClient.isReady()) {
            ZenClient.getInstance().getEventBus().call(event);
        }
        return event.getItemStack();
    }

    @Inject(
            method = "renderArmWithItem",
            desc = "(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderArmWithItem(
            ItemInHandRenderer renderer,
            AbstractClientPlayer player,
            float partialTicks,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            CallbackInfo callbackInfo) {
        if (!ZenClient.isReady() || OldHitting.INSTANCE == null || !OldHitting.INSTANCE.isEnabled()) {
            return;
        }
        boolean useKeyHeld = ClientBase.mc.options.keyUse.isDown() && ClientBase.mc.player.getOffhandItem().isEmpty();
        boolean killAuraAttacking = OldHitting.INSTANCE.isKillAuraAttacking();
        if (hand != InteractionHand.MAIN_HAND
                || !(stack.getItem() instanceof SwordItem)
                || (!useKeyHeld && !killAuraAttacking)) {
            return;
        }
        callbackInfo.cancel();
        OldHitting.INSTANCE.applyHitAnimation(poseStack, swingProgress, player.getMainArm(), equippedProgress);
        boolean rightHand = player.getMainArm() == HumanoidArm.RIGHT;
        renderer.renderItem(
                player, stack,
                rightHand ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
                !rightHand, poseStack, bufferSource, packedLight);
    }

    private static final String ARM_DESC = "(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String RENDER_ITEM_DESC = "(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String ARM_TRANSFORM_DESC = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/entity/HumanoidArm;F)V";
    /**
     * Epsilon's ArmRenderEvent: the custom arm transform belongs after renderArmWithItem's
     * pushPose, not at HEAD where it would leak into later renders. The first
     * ItemStack.isEmpty() call is exactly that boundary on 1.20.1 (the second belongs to
     * the two-handed-map branch), so slice to the first site to cover empty hands, maps
     * and items once each.
     */
    @Inject(
            method = "renderArmWithItem",
            desc = ARM_DESC,
            at = @At(value = At.Type.BEFORE_INVOKE,
                    method = "net/minecraft/world/item/ItemStack/isEmpty",
                    desc = "()Z"),
            slice = @Slice(startIndex = 1, endIndex = 1)
    )
    public static void onBeforeItemEmpty(
            ItemInHandRenderer renderer,
            AbstractClientPlayer player,
            float partialTicks,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            CallbackInfo callbackInfo) {
        if (!ZenClient.isReady()) {
            return;
        }
        EpsilonHandView handView = EpsilonHandView.INSTANCE;
        if (handView != null && handView.isEnabled()) {
            handView.applyArmTransform(poseStack);
        }
    }

    /**
     * Epsilon's applyBlockingAnimation + held-item transform. Injecting immediately before
     * renderItem keeps the pose change inside the pushPose/popPose pair of renderArmWithItem.
     */
    @Inject(
            method = "renderArmWithItem",
            desc = ARM_DESC,
            at = @At(value = At.Type.BEFORE_INVOKE,
                    method = "net/minecraft/client/renderer/ItemInHandRenderer/renderItem",
                    desc = RENDER_ITEM_DESC)
    )
    public static void onBeforeRenderItem(
            ItemInHandRenderer renderer,
            AbstractClientPlayer player,
            float partialTicks,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            CallbackInfo callbackInfo) {
        if (!ZenClient.isReady()) {
            return;
        }
        EpsilonHandView handView = EpsilonHandView.INSTANCE;
        if (handView == null || !handView.isEnabled()) {
            return;
        }
        handView.applyHeldItemTransform(hand, poseStack);
        if (handView.shouldApplyBlockingAnimation(hand, stack)) {
            HumanoidArm arm = hand == InteractionHand.MAIN_HAND
                    ? player.getMainArm() : player.getMainArm().getOpposite();
            handView.applyBlockingTransform(poseStack, arm, swingProgress, equippedProgress);
        }
    }

    /** Epsilon's addSwingToEating: the source's ordinal-2 applyItemArmTransform site is the
     *  EAT/DRINK branch on 1.20.1, which is selected here by use animation rather than ordinal. */
    @Inject(
            method = "renderArmWithItem",
            desc = ARM_DESC,
            at = @At(value = At.Type.AFTER_INVOKE,
                    method = "net/minecraft/client/renderer/ItemInHandRenderer/applyItemArmTransform",
                    desc = ARM_TRANSFORM_DESC)
    )
    public static void onAfterItemArmTransform(
            ItemInHandRenderer renderer,
            AbstractClientPlayer player,
            float partialTicks,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            CallbackInfo callbackInfo) {
        if (!ZenClient.isReady()) {
            return;
        }
        EpsilonHandView handView = EpsilonHandView.INSTANCE;
        if (handView == null || !handView.isEnabled() || !handView.swingWhileUsing.getValue()
                || swingProgress <= 0.0F || !player.isUsingItem()) {
            return;
        }
        UseAnim animation = stack.getUseAnimation();
        if (animation != UseAnim.EAT && animation != UseAnim.DRINK) {
            return;
        }
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        // Body of 1.20.1's private ItemInHandRenderer.applyItemArmAttackTransform.
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float ySwing = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        poseStack.mulPose(Axis.YP.rotationDegrees(side * (45.0F + ySwing * -20.0F)));
        float xzSwing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * xzSwing * -20.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(xzSwing * -80.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(side * -45.0F));
    }

    private static Field mainHandHeightField;
    private static Field offHandHeightField;
    private static Field mainHandItemField;
    private static Field offHandItemField;

    /** Epsilon's hideHotbarSwitchAnimation: the module only exposes the two settings, the
     *  renderer fields it drives are private on 1.20.1, so resolve them once via the mapping. */
    @Inject(method = "tick", desc = "()V", at = @At(At.Type.TAIL))
    public static void onTickTail(ItemInHandRenderer renderer, CallbackInfo callbackInfo) {
        if (!ZenClient.isReady()) {
            return;
        }
        EpsilonHandView handView = EpsilonHandView.INSTANCE;
        if (handView == null || !handView.isEnabled() || ClientBase.mc.player == null) {
            return;
        }
        boolean hideMain = handView.disableSwapMain.getValue();
        boolean hideOff = handView.disableSwapOff.getValue();
        if (!hideMain && !hideOff) {
            return;
        }
        try {
            if (hideMain) {
                Field height = mainHandHeightField != null ? mainHandHeightField
                        : (mainHandHeightField = resolveField("mainHandHeight"));
                Field item = mainHandItemField != null ? mainHandItemField
                        : (mainHandItemField = resolveField("mainHandItem"));
                if (height != null) {
                    height.setFloat(renderer, 1.0F);
                }
                if (item != null) {
                    item.set(renderer, ClientBase.mc.player.getMainHandItem());
                }
            }
            if (hideOff) {
                Field height = offHandHeightField != null ? offHandHeightField
                        : (offHandHeightField = resolveField("offHandHeight"));
                Field item = offHandItemField != null ? offHandItemField
                        : (offHandItemField = resolveField("offHandItem"));
                if (height != null) {
                    height.setFloat(renderer, 1.0F);
                }
                if (item != null) {
                    item.set(renderer, ClientBase.mc.player.getOffhandItem());
                }
            }
        } catch (IllegalAccessException | RuntimeException ignored) {
            // Optional integration point: a missing field must never break hand rendering.
        }
    }

    private static Field resolveField(String name) {
        try {
            Field field = ItemInHandRenderer.class.getDeclaredField(
                    ReflectionUtil.getMappedFieldName(ItemInHandRenderer.class, name));
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    // Coverage notes for the remaining 26.2 hand-render hooks:
    // - Epsilon's Flux swing mode / Modify Swing Duration change LivingEntity swing
    //   timing, not ItemInHandRenderer poses; there is no safe hook on this target
    //   to alter them without duplicating vanilla swing state.
    // - prepareFoilSubmit has no 1.20.1 equivalent (see ItemInHandLayerPatch).
}
