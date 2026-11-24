package shit.zen.patch;

import asm.patchify.annotation.Patch;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;

/**
 * 1.20.1 has no {@code prepareFoilSubmit} hook (the 26.2 mixin target does not exist here).
 * The enchantment glint is submitted inside {@code ItemRenderer.render} from
 * {@code ItemStack.hasFoil()}, and {@code ItemStack} is final so it cannot be wrapped to
 * suppress only the foil layer. {@link shit.zen.epsilon.modules.impl.render.EpsilonNoRender}
 * keeps the {@code enchantGlint} setting for configuration parity, but there is no safe
 * 1.20.1 injection point that hides only the glint without also altering the item itself.
 */
@Patch(ItemInHandLayer.class)
public class ItemInHandLayerPatch {
}
