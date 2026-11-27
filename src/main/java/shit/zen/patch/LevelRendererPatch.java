package shit.zen.patch;

import asm.patchify.annotation.At;
import com.mojang.blaze3d.systems.RenderSystem;
import java.awt.Color;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import shit.zen.ZenClient;
import shit.zen.event.impl.RenderEvent;
import asm.patchify.annotation.Overwrite;
import asm.patchify.annotation.WrapInvoke;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;
import shit.zen.epsilon.modules.impl.render.EpsilonWorldTweaks;
import shit.zen.epsilon.modules.impl.render.EpsilonCustomSky;

@Patch(LevelRenderer.class)
public class LevelRendererPatch {
    private static final String RENDER_LEVEL_DESC =
            "(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;"
                    + "Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;"
                    + "Lorg/joml/Matrix4f;)V";

    private static EpsilonWorldTweaks worldTweaks() {
        EpsilonWorldTweaks instance = EpsilonWorldTweaks.INSTANCE;
        return instance != null && instance.isEnabled() ? instance : null;
    }

    private static float fogDistance(Number value, float fallback) {
        float distance = value == null ? fallback : value.floatValue();
        if (!Float.isFinite(distance) || distance < 0.0f) {
            return fallback;
        }
        return Math.min(distance, 1024.0f);
    }

    private static float fogChannel(int channel) {
        return Math.max(0.0f, Math.min(1.0f, channel / 255.0f));
    }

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

    // 26.2 adds a frame-graph pass right after the sky pass. 1.20.1 draws the sky in
    // LevelRenderer.renderSky; TAIL puts the tint at the same frame boundary, before
    // level geometry overwrites it. The module draws a screen-space approximation.
    @Inject(
            method = "renderSky",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V",
            at = @At(At.Type.TAIL)
    )
    public static void onRenderSky(LevelRenderer renderer, PoseStack poseStack, Matrix4f projection,
                                   float partialTick, Camera camera, boolean shouldRenderSky,
                                   Runnable callback, CallbackInfo callbackInfo) {
        EpsilonCustomSky sky = EpsilonCustomSky.INSTANCE;
        if (sky == null || !sky.isEnabled()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        EpsilonCustomSky.renderSkyOverlay(minecraft.getWindow().getWidth(),
                minecraft.getWindow().getHeight());
    }

    // 26.2 LevelExtractor's weather/world-border/block-break hooks map to these
    // 1.20.1 LevelRenderer methods. Each cancel removes only that visual pass.
    @Inject(
            method = "renderSnowAndRain",
            desc = "(Lnet/minecraft/client/renderer/LightTexture;FDDD)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderSnowAndRain(LevelRenderer renderer, LightTexture lightTexture, float partialTick,
                                           double x, double y, double z, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.weather.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "tickRain", desc = "(Lnet/minecraft/client/Camera;)V", at = @At(At.Type.HEAD))
    public static void onTickRain(LevelRenderer renderer, Camera camera, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.weather.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "renderWorldBorder", desc = "(Lnet/minecraft/client/Camera;)V", at = @At(At.Type.HEAD))
    public static void onRenderWorldBorder(LevelRenderer renderer, Camera camera, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.worldBorder.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "destroyBlockProgress",
            desc = "(ILnet/minecraft/core/BlockPos;I)V",
            at = @At(At.Type.HEAD)
    )
    public static void onDestroyBlockProgress(LevelRenderer renderer, int id, BlockPos pos, int progress,
                                              CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.blockBreakOverlay.getValue()) {
            callbackInfo.cancel();
        }
    }

    /** Replaces the two fog setup passes with setupNoFog rather than skipping state changes. */
    @WrapInvoke(
            method = "renderLevel",
            desc = RENDER_LEVEL_DESC,
            target = "net/minecraft/client/renderer/FogRenderer/setupFog",
            targetDesc = "(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/FogRenderer$FogMode;FZF)V"
    )
    public static void onSetupFog(LevelRenderer renderer, PoseStack poseStack, float partialTick,
                                  long finishNanoTime, boolean renderBlockOutline, Camera camera,
                                  GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f projection,
                                  Invocation<Object, Void> original) throws Exception {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        boolean noFog = noRender != null && noRender.isEnabled() && noRender.fog.getValue();
        if (noFog) {
            FogRenderer.setupNoFog();
        } else {
            original.call();
            applyFogDistances();
        }
    }

    /**
     * World Tweaks' fog colour. 1.20.1 computes the biome/effect colour here;
     * overriding after the vanilla call means disabling the module leaves the
     * vanilla value in place on the next frame, with no cached state to restore.
     * RenderSystem only takes RGB here, so the setting's alpha has no hook.
     */
    @WrapInvoke(
            method = "renderLevel",
            desc = RENDER_LEVEL_DESC,
            target = "net/minecraft/client/renderer/FogRenderer/levelFogColor",
            targetDesc = "()V"
    )
    public static void onLevelFogColor(LevelRenderer renderer, PoseStack poseStack, float partialTick,
                                       long finishNanoTime, boolean renderBlockOutline, Camera camera,
                                       GameRenderer gameRenderer, LightTexture lightTexture,
                                       Matrix4f projection, Invocation<Object, Void> original) throws Exception {
        original.call();
        EpsilonWorldTweaks tweaks = worldTweaks();
        if (tweaks == null || !tweaks.fogModify.getValue()) {
            return;
        }
        Color color = tweaks.fogColor.getValue();
        if (color != null) {
            RenderSystem.setShaderFogColor(fogChannel(color.getRed()),
                    fogChannel(color.getGreen()), fogChannel(color.getBlue()));
        }
    }

    private static void applyFogDistances() {
        EpsilonWorldTweaks tweaks = worldTweaks();
        if (tweaks == null || !tweaks.fogModify.getValue()) {
            return;
        }
        float start = fogDistance(tweaks.fogStart.getValue(), 0.0f);
        float end = fogDistance(tweaks.fogEnd.getValue(), 64.0f);
        if (end < start) {
            end = start;
        }
        RenderSystem.setShaderFogStart(start);
        RenderSystem.setShaderFogEnd(end);
    }

    /** 1.20.1's equivalent of 26.2's CameraEntityRenderState#doesMobEffectBlockSky field. */
    @Overwrite(method = "doesMobEffectBlockSky", desc = "(Lnet/minecraft/client/Camera;)Z")
    public static boolean overwriteDoesMobEffectBlockSky(LevelRenderer renderer, Camera camera) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled()
                && (noRender.blindness.getValue() || noRender.darkness.getValue())) {
            return false;
        }
        Entity entity = camera.getEntity();
        if (!(entity instanceof LivingEntity living)) {
            return false;
        }
        return living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS);
    }

    // Coverage notes for the 26.2 MixinLevelRenderer hooks (no fake handlers):
    // - MotionBlur.captureFrame: the TAIL onRenderLevel above fires RenderEvent,
    //   which now only captures camera state in EpsilonMotionBlur.onRender. The
    //   blur itself runs from AfterRender3DEvent (GameRendererPatch), matching
    //   26.2's post-3D pass; a second capture hook would double-render.
    // - AfterRender3DEvent: 26.2's post-3D / pre-HUD boundary is posted from
    //   GameRendererPatch at the GUI-projection setup, not from this level-space
    //   TAIL, where neither the GUI projection nor the main-target blit exist yet.
    // - CustomSky: now ported as a screen-space tint from the renderSky TAIL above;
    //   the 26.2 frame-graph pass and GLSL 410 shaders remain impossible in 1.20.1.
    // - replaceEntityOutlineShader: 1.20.1 calls PostChain.process(F), not
    //   addToFrame(FrameGraphBuilder, w, h, targets), and EpsilonShaders has no
    //   ShaderManager pipeline to substitute; skipping the vanilla post chain
    //   would remove outlines without replacing them.
}
