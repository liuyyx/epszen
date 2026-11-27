package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Slice;
import java.util.List;
import asm.patchify.annotation.WrapInvoke;
import shit.zen.asm.Invocation;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import shit.zen.epsilon.modules.impl.render.EpsilonGameAnimation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.Objective;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

/** 1.20.1 equivalents of Epsilon's 26.2 {@code Hud} overlay extract hooks. */
@Patch(Gui.class)
public class GuiPatch {

    private static EpsilonNoRender module() {
        EpsilonNoRender instance = EpsilonNoRender.INSTANCE;
        return instance != null && instance.isEnabled() ? instance : null;
    }

    private static EpsilonGameAnimation animation() {
        EpsilonGameAnimation instance = EpsilonGameAnimation.INSTANCE;
        return instance != null && instance.isEnabled() ? instance : null;
    }

    @Inject(
            method = "renderPortalOverlay",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;F)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderPortalOverlay(Gui gui, GuiGraphics graphics, float alpha, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.portalOverlay.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "renderSpyglassOverlay",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;F)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderSpyglassOverlay(Gui gui, GuiGraphics graphics, float scale, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.spyglassOverlay.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "renderVignette",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/entity/Entity;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderVignette(Gui gui, GuiGraphics graphics, Entity camera, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.vignette.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "renderCrosshair",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderCrosshair(Gui gui, GuiGraphics graphics, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.crosshair.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "displayScoreboardSidebar",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/scores/Objective;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onDisplayScoreboard(Gui gui, GuiGraphics graphics, Objective objective, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.scoreboard.getValue()) {
            callbackInfo.cancel();
        }
    }

    /** The no-argument overload delegates to this one, so one hook covers both. */
    @Inject(
            method = "renderSelectedItemName",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;I)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderSelectedItemName(Gui gui, GuiGraphics graphics, int height, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.heldItemName.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "renderEffects",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRenderEffects(Gui gui, GuiGraphics graphics, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.potionIcons.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "setTitle",
            desc = "(Lnet/minecraft/network/chat/Component;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onSetTitle(Gui gui, Component title, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.title.getValue()) {
            callbackInfo.cancel();
        }
    }

    @Inject(
            method = "setSubtitle",
            desc = "(Lnet/minecraft/network/chat/Component;)V",
            at = @At(At.Type.HEAD)
    )
    public static void onSetSubtitle(Gui gui, Component subtitle, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = module();
        if (noRender != null && noRender.title.getValue()) {
            callbackInfo.cancel();
        }
    }

    /**
     * 26.2's hotbar animation rewrote the selection sprite X. In 1.20.1 the X is
     * computed inline for the second {@code blit} of {@code renderHotbar}, so the
     * wrapped call is the only safe place to feed the module without duplicating
     * the vanilla layout math. The module advances its state machine here instead
     * of from a render event, keeping one update per drawn frame.
     */
    @WrapInvoke(
            method = "renderHotbar",
            desc = "(FLnet/minecraft/client/gui/GuiGraphics;)V",
            target = "net/minecraft/client/gui/GuiGraphics/blit",
            targetDesc = "(Lnet/minecraft/resources/ResourceLocation;IIIIII)V",
            slice = @Slice(startIndex = 2, endIndex = 2)
    )
    public static void onRenderHotbarSelection(Gui gui, float partialTick, GuiGraphics graphics,
                                               Invocation<GuiGraphics, Void> original) throws Exception {
        EpsilonGameAnimation animation = animation();
        if (animation != null) {
            List<Object> args = original.args();
            if (args.size() > 1 && args.get(1) instanceof Integer selectionX) {
                int animated = animation.getHotbarSelectionX(selectionX.intValue());
                args.set(1, Integer.valueOf(Math.max(0, Math.min(Short.MAX_VALUE, animated))));
            }
        }
        original.call();
    }
}
