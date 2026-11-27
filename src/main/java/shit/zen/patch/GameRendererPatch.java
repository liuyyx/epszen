package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Overwrite;
import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import shit.zen.ZenClient;
import shit.zen.asm.Invocation;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.AfterRender3DEvent;
import shit.zen.render.DrawContext;
import shit.zen.epsilon.modules.impl.render.EpsilonAspectRatio;
import shit.zen.epsilon.modules.impl.render.EpsilonFullbright;
import shit.zen.epsilon.modules.impl.render.EpsilonCameraClip;
import shit.zen.epsilon.modules.impl.render.EpsilonFreeCamera;
import shit.zen.epsilon.modules.impl.render.EpsilonTotemAnimation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;
import shit.zen.modules.impl.render.NoHurtCam;
import shit.zen.render.Renderer;
import shit.zen.utils.misc.ReflectionUtil;

@Patch(GameRenderer.class)
public class GameRendererPatch {

    // 1.20.1 GUI rendering is in pixels while the ported transform math scales by 0.016.
    private static final float TOTEM_GUI_SCALE = 1.0f / 0.016f;

    @Overwrite(method = "getNightVisionScale", desc = "(Lnet/minecraft/world/entity/LivingEntity;F)F")
    public static float overwriteGetNightVisionScale(LivingEntity entity, float partial) {
        if (EpsilonFullbright.INSTANCE != null && EpsilonFullbright.INSTANCE.isEnabled() && EpsilonFullbright.INSTANCE.isGammaMode()) {
            return 1.0f;
        }
        return entity.hasEffect(MobEffects.NIGHT_VISION) ? 1.0f : 0.0f;
    }

    @Inject(
            method = "render",
            desc = "(FJZ)V",
            at = @At(value = At.Type.AFTER_INVOKE, method = "net/minecraft/client/gui/Gui/render", desc = "(Lnet/minecraft/client/gui/GuiGraphics;F)V")
    )
    public static void onRender(GameRenderer gameRenderer, float partialTick, long nanoTime, boolean renderLevel, CallbackInfo callbackInfo) {
        GuiGraphics graphics = new GuiGraphics(gameRenderer.getMinecraft(), gameRenderer.getMinecraft().renderBuffers().bufferSource());
        Render2DEvent event = new Render2DEvent(graphics.pose(), graphics, partialTick);
        if (ZenClient.isReady()) {
            ZenClient.getInstance().getEventBus().call(event);
            graphics.pose().pushPose();
            Renderer.render(graphics, glEvent -> {
                GlRenderEvent glRender = new GlRenderEvent(graphics, graphics.pose(), glEvent);
                ZenClient.getInstance().getEventBus().call(glRender);
            });
            graphics.pose().popPose();
        }
    }

    /**
     * Epsilon 26.2 applies full-screen filters in AfterRender3D: the level and
     * its post chain are already on the main render target, the GUI projection
     * is installed, and no HUD element has been drawn yet. 1.20.1 exposes no
     * event at that boundary; the single {@code GuiGraphics} construction in
     * {@code GameRenderer.render} sits exactly between the GUI projection
     * setup and the nausea / item-activation / {@code Gui.render} passes, so
     * that call site is used here. The existing post-{@code Gui.render} hook
     * below stays where it is: it drives the 2D modules that intentionally
     * draw on top of the HUD.
     */
    @Inject(
            method = "render",
            desc = "(FJZ)V",
            at = @At(value = At.Type.AFTER_INVOKE,
                    method = "net/minecraft/client/gui/GuiGraphics/<init>",
                    desc = "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;)V")
    )
    public static void onAfterRender3D(GameRenderer gameRenderer, float partialTick, long nanoTime,
                                       boolean renderLevel, CallbackInfo callbackInfo) {
        if (!ZenClient.isReady()) {
            return;
        }
        GuiGraphics graphics = new GuiGraphics(gameRenderer.getMinecraft(),
                gameRenderer.getMinecraft().renderBuffers().bufferSource());
        DrawContext drawContext = new DrawContext(graphics, graphics.pose());
        ZenClient.getInstance().getEventBus().call(
                new AfterRender3DEvent(graphics, graphics.pose(), drawContext, partialTick));
    }

    @WrapInvoke(
            method = "getProjectionMatrix",
            desc = "(D)Lorg/joml/Matrix4f;",
            target = "org/joml/Matrix4f/setPerspective",
            targetDesc = "(FFFF)Lorg/joml/Matrix4f;"
    )
    public static Matrix4f onGetProjectionMatrix(GameRenderer gameRenderer, double fov, Invocation<GameRenderer, Matrix4f> original) throws Exception {
        if (!ZenClient.isReady() || EpsilonAspectRatio.INSTANCE == null || !EpsilonAspectRatio.INSTANCE.isEnabled()) {
            return original.call();
        }
        PoseStack poseStack = new PoseStack();
        poseStack.last().pose().identity();
        float zoom = (Float) ReflectionUtil.getStaticField(gameRenderer, "zoom", "net/minecraft/client/renderer/GameRenderer");
        float zoomX = (Float) ReflectionUtil.getStaticField(gameRenderer, "zoomX", "net/minecraft/client/renderer/GameRenderer");
        float zoomY = (Float) ReflectionUtil.getStaticField(gameRenderer, "zoomY", "net/minecraft/client/renderer/GameRenderer");
        if (zoom != 1.0f) {
            poseStack.translate(zoomX, -zoomY, 0.0f);
            poseStack.scale(zoom, zoom, 1.0f);
        }
        poseStack.last().pose().mul(new Matrix4f().setPerspective(
                (float) (fov * (float) (Math.PI / 180.0)),
                EpsilonAspectRatio.INSTANCE.ratio.getValue().floatValue(),
                0.05f,
                gameRenderer.getDepthFar()));
        return poseStack.last().pose();
    }

    @Inject(method = "bobHurt", desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;F)V", at = @At(At.Type.HEAD))
    public static void onBobHurt(GameRenderer gameRenderer, PoseStack poseStack, float partial, CallbackInfo callbackInfo) {
        if (ZenClient.isReady() && NoHurtCam.INSTANCE != null && NoHurtCam.INSTANCE.isEnabled()) {
            callbackInfo.cancel();
        }
    }

    // 26.2's Hud#extractConfusionOverlay is GameRenderer's nausea pass in 1.20.1.
    @Inject(
            method = "renderConfusionOverlay",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;F)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderConfusionOverlay(GameRenderer gameRenderer, GuiGraphics graphics,
                                                float strength, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.nausea.getValue()) {
            callbackInfo.cancel();
        }
    }

    // 26.2 MixinGameRenderer#renderItemInHand: FreeCamera "Show Hands" cancels
    // the hand pass entirely. renderItemInHand(PoseStack, Camera, float) is the
    // 1.20.1 equivalent; HEAD forwarding is receiver + PoseStack + Camera +
    // float + CallbackInfo, which PatchTransformer validates exactly.
    @Inject(
            method = "renderItemInHand",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;F)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderItemInHand(GameRenderer gameRenderer, PoseStack poseStack, Camera camera,
                                          float partialTick, CallbackInfo callbackInfo) {
        if (EpsilonFreeCamera.INSTANCE != null && EpsilonFreeCamera.INSTANCE.isEnabled()
                && !EpsilonFreeCamera.INSTANCE.renderHands()) {
            callbackInfo.cancel();
        }
    }

    // 26.2 MixinGameRenderer#hookBobView wraps PoseStack.translate(FFF)V inside
    // GameRenderer.bobView. In 1.20.1 bobView has exactly one such call site, so
    // no slice is required. Forwarding is receiver + PoseStack + float +
    // Invocation; wrapping the call and declining original.call() reproduces
    // CameraClip's "Better Bob View" suppression without touching bobView's
    // rotation math.
    @WrapInvoke(
            method = "bobView",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;F)V",
            target = "com/mojang/blaze3d/vertex/PoseStack/translate",
            targetDesc = "(FFF)V"
    )
    public static void onBobView(GameRenderer gameRenderer, PoseStack poseStack, float partialTick,
                                 Invocation<PoseStack, Void> original) throws Exception {
        if (EpsilonCameraClip.INSTANCE != null && EpsilonCameraClip.INSTANCE.isEnabled()
                && EpsilonCameraClip.INSTANCE.betterBobView.getValue()) {
            return;
        }
        original.call();
    }

    // 26.2 MixinScreenEffectRenderer hooks displayItemActivation /
    // renderItemActivationAnimation. Both live on GameRenderer in 1.20.1, so
    // these HEAD injections are the direct equivalents: activation is stored in
    // the module and the module draws the totem instead of the vanilla item.
    @Inject(
            method = "displayItemActivation",
            desc = "(Lnet/minecraft/world/item/ItemStack;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onDisplayItemActivation(GameRenderer gameRenderer, ItemStack itemStack,
                                               CallbackInfo callbackInfo) {
        if (EpsilonTotemAnimation.INSTANCE != null && EpsilonTotemAnimation.INSTANCE.isEnabled()
                && itemStack != null && !itemStack.isEmpty()) {
            EpsilonTotemAnimation.INSTANCE.showFloatingItem(itemStack);
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "renderItemActivationAnimation",
            desc = "(IIF)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderItemActivationAnimation(GameRenderer gameRenderer, int screenWidth,
                                                       int screenHeight, float partialTick,
                                                       CallbackInfo callbackInfo) {
        boolean customTotem = EpsilonTotemAnimation.INSTANCE != null && EpsilonTotemAnimation.INSTANCE.isEnabled();
        if (!customTotem) {
            if (ScreenEffectRendererPatch.suppressVanillaTotem()) {
                callbackInfo.cancel();
            }
            return;
        }
        float width = Math.max(0, screenWidth);
        float height = Math.max(0, screenHeight);
        float guiScale = Math.max(0.0f, TOTEM_GUI_SCALE);
        PoseStack poseStack = new PoseStack();
        poseStack.translate(width / 2.0f, height / 2.0f, -50.0f);
        poseStack.scale(guiScale, -guiScale, guiScale);
        EpsilonTotemAnimation.INSTANCE.renderFloatingItem(partialTick, poseStack);
        callbackInfo.cancel();
    }

    // Not portable here: 26.2's hand/entity outline hooks wrap
    // FeatureRenderDispatcher.renderAllFeatures(SubmitNodeStorage) and the
    // submit-node pipeline's ShaderManager passes; neither exists in 1.20.1.
    // EpsilonShaders instead draws its target overlay from RenderEvent, so
    // adding a GameRenderer/EntityRenderer patch would double-draw or fake a
    // pipeline that the module does not own.
}
