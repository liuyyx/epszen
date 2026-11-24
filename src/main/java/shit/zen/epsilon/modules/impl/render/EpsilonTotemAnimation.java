package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Totem Animation module.
 *
 * <p>The settings, lifetime counter and the complete animation transform math
 * are portable. Two parts of the original needed a 1.20.1 mapping:</p>
 * <ul>
 *   <li>Original {@code MixinScreenEffectRenderer} cancels
 *       {@code displayItemActivation} / {@code renderItemActivationAnimation}
 *       and calls {@link #showFloatingItem(ItemStack)} /
 *       {@link #renderFloatingItem(float, PoseStack)} from those hooks.
 *       In 1.20.1 both methods live on {@code GameRenderer}; GameRendererPatch
 *       HEAD-injects them and forwards these calls while cancelling vanilla.</li>
 *   <li>The 26.2 item submission pipeline ({@code ItemStackRenderState},
 *       {@code SubmitNodeCollector}, {@code gameRenderer.lighting()}) does not
 *       exist in 1.20.1. Item drawing is done through
 *       {@link ItemRenderer#renderStatic(ItemStack, ItemDisplayContext, int, int, PoseStack, MultiBufferSource, net.minecraft.world.level.Level, int)}
 *       with the original maximum combined light value.</li>
 * </ul>
 */
public class EpsilonTotemAnimation extends Module {

    public static EpsilonTotemAnimation INSTANCE;

    public final ModeSetting mode = new ModeSetting(
            "Mode", "FadeOut", "Size", "Otkisuli", "Insert", "Fall", "Rocket", "Roll"
    ).withDefault("FadeOut");
    public final NumberSetting speed = new NumberSetting("Speed", 40, 1, 100, 1);

    private ItemStack floatingItem;
    private int floatingItemTimeLeft;

    public EpsilonTotemAnimation() {
        super("Totem Animation", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        this.floatingItem = null;
        this.floatingItemTimeLeft = 0;
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (this.floatingItemTimeLeft > 0 && --this.floatingItemTimeLeft == 0) {
            this.floatingItem = null;
        }
    }

    public void showFloatingItem(ItemStack item) {
        this.floatingItem = item;
        this.floatingItemTimeLeft = getTime();
    }

    public void renderFloatingItem(float tickDelta, PoseStack poseStack) {
        if (this.floatingItem == null || this.floatingItemTimeLeft <= 0
                || mc == null || mc.level == null) {
            return;
        }

        int duration = getTime();
        int elapsedTime = duration - this.floatingItemTimeLeft;
        float animationProgress = (elapsedTime + tickDelta) / (float) duration;
        float progressSquared = animationProgress * animationProgress;
        float progressCubed = animationProgress * progressSquared;
        float oscillationFactor = 10.25f * progressCubed * progressSquared
                - 24.95f * progressSquared * progressSquared
                + 25.5f * progressCubed
                - 13.8f * progressSquared
                + 4.0f * animationProgress;
        float oscillationRadians = oscillationFactor * (float) Math.PI;
        float adjustedProgress = elapsedTime + tickDelta;
        float scale = 50.0f + 175.0f * Mth.sin(oscillationRadians);

        poseStack.pushPose();
        if (this.mode.is("FadeOut")) {
            float x = (float) Math.sin(adjustedProgress * 112.0f / 180.0f) * 100.0f;
            float y = (float) Math.cos(adjustedProgress * 112.0f / 180.0f) * 50.0f;
            poseStack.translate(x * 0.008f, y * 0.008f, -10.0f);
            poseStack.scale(scale * 0.016f, scale * 0.016f, scale * 0.016f);
        } else if (this.mode.is("Size")) {
            poseStack.translate(0.0f, 0.0f, -10.0f);
            poseStack.scale(scale * 0.016f, scale * 0.016f, scale * 0.016f);
        } else if (this.mode.is("Otkisuli")) {
            poseStack.translate(0.0f, 0.0f, -10.0f);
            poseStack.mulPose(Axis.XP.rotationDegrees(adjustedProgress * 2.0f));
            poseStack.mulPose(Axis.ZP.rotationDegrees(adjustedProgress * 2.0f));
            float size = 200.0f - adjustedProgress * 1.5f;
            poseStack.scale(size * 0.016f, size * 0.016f, size * 0.016f);
        } else if (this.mode.is("Insert")) {
            poseStack.translate(0.0f, 0.0f, -10.0f);
            poseStack.mulPose(Axis.XP.rotationDegrees(adjustedProgress * 3.0f));
            float size = 200.0f - adjustedProgress * 1.5f;
            poseStack.scale(size * 0.016f, size * 0.016f, size * 0.016f);
        } else if (this.mode.is("Fall")) {
            float downFactor = (float) Math.pow(adjustedProgress, 3) * 0.2f;
            poseStack.translate(0.0f, downFactor * 0.008f, -10.0f);
            poseStack.mulPose(Axis.ZP.rotationDegrees(adjustedProgress * 5.0f));
            float size = 200.0f - adjustedProgress * 1.5f;
            poseStack.scale(size * 0.016f, size * 0.016f, size * 0.016f);
        } else if (this.mode.is("Rocket")) {
            float downFactor = (float) Math.pow(adjustedProgress, 3) * 0.2f - 20.0f;
            poseStack.translate(0.0f, -downFactor * 0.008f, -10.0f);
            poseStack.mulPose(Axis.YP.rotationDegrees(adjustedProgress * this.floatingItemTimeLeft * 2.0f));
            float size = 200.0f - adjustedProgress * 1.5f;
            poseStack.scale(size * 0.016f, size * 0.016f, size * 0.016f);
        } else if (this.mode.is("Roll")) {
            float rightFactor = (float) Math.pow(adjustedProgress, 2) * 4.5f;
            poseStack.translate(rightFactor * 0.008f, 0.0f, -10.0f);
            poseStack.mulPose(Axis.ZP.rotationDegrees(adjustedProgress * 40.0f));
            float size = 200.0f - adjustedProgress * 1.5f;
            poseStack.scale(size * 0.016f, size * 0.016f, size * 0.016f);
        }

        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        ItemRenderer itemRenderer = mc.getItemRenderer();
        Lighting.setupFor3DItems();
        itemRenderer.renderStatic(this.floatingItem, ItemDisplayContext.FIXED,
                15728880, OverlayTexture.NO_OVERLAY, poseStack, bufferSource, mc.level, 0);
        bufferSource.endBatch();
        poseStack.popPose();
    }

    public int getTime() {
        int invertedSpeed = 101 - this.speed.getValue().intValue();
        if (this.mode.is("FadeOut")) {
            return Math.max(1, invertedSpeed / 4);
        }
        if (this.mode.is("Insert")) {
            return Math.max(1, invertedSpeed / 2);
        }
        return Math.max(1, invertedSpeed);
    }
}
