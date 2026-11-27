package shit.zen.event.impl;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiGraphics;
import shit.zen.event.EventMarker;
import shit.zen.render.DrawContext;

/**
 * Fired after the 3D level and the vanilla post chain have been rendered and
 * the GUI projection is installed, but before any {@code Gui} / HUD draw call.
 *
 * <p>Epsilon 26.2 calls this boundary {@code AfterRender3D}. Minecraft 1.20.1
 * has no dedicated event for it, so {@code GameRendererPatch} posts this from
 * the single {@code GuiGraphics} construction in {@code GameRenderer.render}.</p>
 */
public record AfterRender3DEvent(GuiGraphics guiGraphics, PoseStack poseStack,
                                 DrawContext drawContext, float partialTick)
        implements EventMarker {
}
