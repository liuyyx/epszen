package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.commons.lang3.tuple.Pair;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;
import shit.zen.epsilon.modules.impl.render.EpsilonMasEffects;

/**
 * 26.2's {@code submitBlockSprite} / {@code submitWater} / {@code submitFire} hooks
 * map to the three private helpers called by 1.20.1's {@code renderScreenEffect}.
 * Each wrap discards only the targeted overlay, leaving the rest of the pass alone.
 */
@Patch(ScreenEffectRenderer.class)
public class ScreenEffectRendererPatch {
    private static final String SCREEN_EFFECT_DESC = "(Lnet/minecraft/client/Minecraft;Lcom/mojang/blaze3d/vertex/PoseStack;)V";

    private static EpsilonNoRender module() {
        EpsilonNoRender instance = EpsilonNoRender.INSTANCE;
        return instance != null && instance.isEnabled() ? instance : null;
    }

    /**
     * 1.20.1's {@code ScreenEffectRenderer} has no totem pass, so the vanilla
     * totem overlay is cancelled at its real hook in {@code GameRendererPatch}.
     * Both modules share this predicate: Mas Effects' custom totem effect and
     * No Render's {@code Totem Animation} each suppress the vanilla animation
     * on their own, and neither depends on the other's enable state.
     */
    public static boolean suppressVanillaTotem() {
        if (module() != null && EpsilonNoRender.INSTANCE.totemAnimation.getValue()) {
            return true;
        }
        EpsilonMasEffects masEffects = EpsilonMasEffects.INSTANCE;
        return masEffects != null && masEffects.isEnabled()
                && masEffects.shouldHideVanillaTotemParticles();
    }

    @WrapInvoke(
            method = "renderScreenEffect",
            desc = "(Lnet/minecraft/client/Minecraft;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            target = "net/minecraft/client/renderer/ScreenEffectRenderer/getOverlayBlock",
            targetDesc = "(Lnet/minecraft/world/entity/player/Player;)Lorg/apache/commons/lang3/tuple/Pair;"
    )
    public static Pair<BlockState, BlockPos> onGetOverlayBlock(Minecraft minecraft, PoseStack poseStack,
                                                              Invocation<Object, Pair<BlockState, BlockPos>> original) throws Exception {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.blockOverlay.getValue()) {
            return null;
        }
        return original.call();
    }

    @WrapInvoke(
            method = "renderScreenEffect",
            desc = SCREEN_EFFECT_DESC,
            target = "net/minecraft/client/player/LocalPlayer/isEyeInFluid",
            targetDesc = "(Lnet/minecraft/tags/TagKey;)Z"
    )
    public static boolean onIsEyeInFluid(Minecraft minecraft, PoseStack poseStack,
                                         Invocation<LocalPlayer, Boolean> original) throws Exception {
        EpsilonNoRender noRender = module();
        return noRender == null || !noRender.liquidOverlay.getValue() || original.call();
    }

    @WrapInvoke(
            method = "renderScreenEffect",
            desc = SCREEN_EFFECT_DESC,
            target = "net/minecraft/client/renderer/ScreenEffectRenderer/renderWater",
            targetDesc = "(Lnet/minecraft/client/Minecraft;Lcom/mojang/blaze3d/vertex/PoseStack;)V"
    )
    public static void onRenderWater(Minecraft minecraft, PoseStack poseStack,
                                     Invocation<Object, Void> original) throws Exception {
        EpsilonNoRender noRender = module();
        if (noRender == null || !noRender.liquidOverlay.getValue()) {
            original.call();
        }
    }

    @WrapInvoke(
            method = "renderScreenEffect",
            desc = SCREEN_EFFECT_DESC,
            target = "net/minecraft/client/renderer/ScreenEffectRenderer/renderFire",
            targetDesc = "(Lnet/minecraft/client/Minecraft;Lcom/mojang/blaze3d/vertex/PoseStack;)V"
    )
    public static void onRenderFire(Minecraft minecraft, PoseStack poseStack,
                                    Invocation<Object, Void> original) throws Exception {
        EpsilonNoRender noRender = module();
        if (noRender == null || !noRender.fireOverlay.getValue()) {
            original.call();
        }
    }
}
