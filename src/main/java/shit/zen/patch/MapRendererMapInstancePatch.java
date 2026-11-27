package shit.zen.patch;

import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;

/** Decoration icons are drawn from this private inner renderer's draw pass. */
@Patch(className = "net.minecraft.client.gui.MapRenderer$MapInstance")
public class MapRendererMapInstancePatch {

    @WrapInvoke(
            method = "draw",
            desc = "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ZI)V",
            target = "net/minecraft/world/level/saveddata/maps/MapItemSavedData/getDecorations",
            targetDesc = "()Ljava/lang/Iterable;"
    )
    public static Iterable<MapDecoration> onGetDecorations(Object mapInstance, PoseStack poseStack,
                                                           MultiBufferSource buffer, boolean showOnlyFrame,
                                                           int light,
                                                           Invocation<MapItemSavedData, Iterable<MapDecoration>> original)
            throws Exception {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.mapMarkers.getValue()) {
            return List.of();
        }
        return original.call();
    }
}
