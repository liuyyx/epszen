package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.MapRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

@Patch(MapRenderer.class)
public class MapRendererPatch {
    @Inject(
            method = "render",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I"
                    + "Lnet/minecraft/world/level/saveddata/maps/MapItemSavedData;ZI)V",
            at = @At(At.Type.HEAD)
    )
    public static void onRender(MapRenderer renderer, PoseStack poseStack, MultiBufferSource buffer, int mapId,
                                MapItemSavedData mapData, boolean showOnlyFrame, int light,
                                CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.mapContents.getValue()) {
            callbackInfo.cancel();
        }
    }
}
