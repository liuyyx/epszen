package shit.zen.epsilon.modules.impl.player;

import shit.zen.modules.Category;
import shit.zen.modules.Module;

/**
 * Port of Epsilon's Multi Task module.
 *
 * <p>The source class is a pure marker: it declares no settings and no event
 * handlers. All behaviour lives in Epsilon's {@code MixinMinecraft}, which
 * wraps {@code LocalPlayer.isUsingItem()} in {@code continueAttack} and
 * {@code MultiPlayerGameMode.isDestroying()} in {@code startUseItem} so the
 * player can keep attacking while using an item, and start using an item
 * while breaking a block, when the module is enabled.
 *
 * <p>OpenZen's registered patches have no equivalent hook: KeyboardInputPatch
 * only rewrites movement input, GameRendererPatch only handles night vision,
 * HUD rendering, projection and hurt cam, MinecraftPatch's {@code startUseItem}
 * injections only manipulate the hit result for NoSlow, and LocalPlayerPatch's
 * {@code aiStep} transform only replaces {@code isUsingItem()} with a
 * SlowdownEvent for the NoSlow module. None of them bypass the two call sites
 * above, and patches are registered by an explicit whitelist in ZenClient
 * which this port may not modify. The enabled flag therefore has no hook to
 * drive; no behaviour is simulated. The marker is kept for registration and
 * configuration parity with the source module.
 */
public class EpsilonMultiTask extends Module {

    public static EpsilonMultiTask INSTANCE;

    public EpsilonMultiTask() {
        super("Multi Task", Category.PLAYER);
        INSTANCE = this;
    }
}
