package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.ModifyLocals;
import asm.patchify.annotation.Patch;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import shit.zen.asm.ILocals;
import shit.zen.epsilon.modules.impl.render.EpsilonGameAnimation;

/**
 * 1.20.1's inventory entity preview scales through {@code Matrix4f.scaling}, whose
 * three arguments come from the {@code scale} parameter (local slot 3) of
 * {@code InventoryScreen.renderEntityInInventory}. Rewriting that slot feeds the
 * Game Animation scale without adding a second transform: the method's existing
 * {@code PoseStack.pushPose()}/{@code popPose()} pair stays balanced and no extra
 * matrix state is installed. Only the preview entity is scaled here; 26.2's
 * whole-container screen scale has no 1.20.1 equivalent at this hook.
 */
@Patch(InventoryScreen.class)
public final class InventoryScreenPatch {
    private static final int SCALE_SLOT = 3;
    private static final int MAX_SCALE = 256;

    private InventoryScreenPatch() {
    }

    private static EpsilonGameAnimation animation() {
        EpsilonGameAnimation instance = EpsilonGameAnimation.INSTANCE;
        return instance != null && instance.isEnabled() ? instance : null;
    }

    @ModifyLocals(
            method = "renderEntityInInventory",
            desc = "(Lnet/minecraft/client/gui/GuiGraphics;IIILorg/joml/Quaternionf;"
                    + "Lorg/joml/Quaternionf;Lnet/minecraft/world/entity/LivingEntity;)V",
            indexes = {SCALE_SLOT},
            types = {int.class},
            at = @At(At.Type.HEAD)
    )
    public static void onRenderEntityInInventoryScale(ILocals locals) {
        EpsilonGameAnimation animation = animation();
        if (animation == null) {
            return;
        }
        Object raw = locals.get(SCALE_SLOT);
        if (!(raw instanceof Integer scale)) {
            return;
        }
        float factor = animation.getCurrentInventoryScale();
        if (!Float.isFinite(factor)) {
            return;
        }
        factor = Math.max(0.0f, Math.min(1.0f, factor));
        int modified = Math.round(scale * factor);
        locals.set(SCALE_SLOT, Integer.valueOf(Math.max(0, Math.min(MAX_SCALE, modified))));
    }
}
