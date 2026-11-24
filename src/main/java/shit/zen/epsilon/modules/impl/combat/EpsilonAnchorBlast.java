package shit.zen.epsilon.modules.impl.combat;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of Epsilon's Anchor Blast module.
 *
 * <p>The original trigger key is kept in a NumberSetting using Epsilon's key
 * encoding (GLFW key codes and negative mouse-button codes). The tick handler
 * is driven by OpenZen's {@link TickEvent}; block interactions use the 1.20.1
 * {@code gameMode.useItemOn(player, hand, BlockHitResult)} API.</p>
 */
public class EpsilonAnchorBlast extends Module {

    public static EpsilonAnchorBlast INSTANCE;
    private final NumberSetting triggerKey = new NumberSetting(
            "Trigger Key", KeybindUtils.NONE, -8, 348, 1);
    private final NumberSetting detonateSlot = new NumberSetting("Detonate Slot", 1, 1, 9, 1);
    private final NumberSetting placeCps = new NumberSetting("Place CPS", 10, 1, 30, 1);
    private final NumberSetting chargeCps = new NumberSetting("Charge CPS", 10, 1, 30, 1);

    private enum Phase {
        IDLE,
        PLACE_ANCHOR,
        CHARGE,
        DETONATE,
        CLEANUP
    }

    private Phase phase = Phase.IDLE;
    private int originalSlot = -1;
    private boolean wasKeyDown;
    private int cooldown;

    public EpsilonAnchorBlast() {
        super("Anchor Blast", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        resetState();
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }

        int key = triggerKey.getValue().intValue();
        if (key == KeybindUtils.NONE) {
            return;
        }

        boolean keyDown = KeybindUtils.isPressed(key);
        boolean newPress = keyDown && !wasKeyDown;
        wasKeyDown = keyDown;

        if (newPress) {
            if (isOtherAnchorSequenceActive()) {
                return;
            }

            if (phase != Phase.IDLE && originalSlot >= 0) {
                mc.player.getInventory().selected = originalSlot;
            }
            originalSlot = mc.player.getInventory().selected;
            cooldown = 0;
            phase = Phase.PLACE_ANCHOR;
        }

        if (phase == Phase.IDLE) {
            return;
        }

        if (cooldown > 0) {
            --cooldown;
            return;
        }

        switch (phase) {
            case PLACE_ANCHOR -> doPlaceAnchor();
            case CHARGE -> doCharge();
            case DETONATE -> doDetonate();
            case CLEANUP -> doCleanup();
            default -> {
            }
        }
    }

    /**
     * Anchor Blast defers to Safe Anchor / Double Anchor when either one is
     * already running a sequence. Their ports are optional peers, so a module
     * that is not registered yet simply cannot be active.
     */
    private static boolean isOtherAnchorSequenceActive() {
        EpsilonSafeAnchor safeAnchor = EpsilonSafeAnchor.INSTANCE;
        if (safeAnchor != null && safeAnchor.isActive()) {
            return true;
        }
        EpsilonDoubleAnchor doubleAnchor = EpsilonDoubleAnchor.INSTANCE;
        return doubleAnchor != null && doubleAnchor.isActive();
    }

    private void doPlaceAnchor() {
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        if (mc.level.getBlockState(blockHit.getBlockPos()).is(Blocks.RESPAWN_ANCHOR)) {
            phase = Phase.CHARGE;
            return;
        }

        int anchorSlot = findHotbarSlot(Items.RESPAWN_ANCHOR);
        if (anchorSlot == -1) {
            doCleanup();
            return;
        }

        mc.player.getInventory().selected = anchorSlot;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        cooldown = humanizedCooldownTicks(placeCps.getValue().intValue());

        phase = Phase.CHARGE;
    }

    private void doCharge() {
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        if (!mc.level.getBlockState(blockHit.getBlockPos()).is(Blocks.RESPAWN_ANCHOR)) {
            return;
        }

        int glowstoneSlot = findHotbarSlot(Items.GLOWSTONE);
        if (glowstoneSlot == -1) {
            doCleanup();
            return;
        }

        mc.player.getInventory().selected = glowstoneSlot;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        cooldown = humanizedCooldownTicks(chargeCps.getValue().intValue());

        phase = Phase.DETONATE;
    }

    private void doDetonate() {
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        if (!mc.level.getBlockState(blockHit.getBlockPos()).is(Blocks.RESPAWN_ANCHOR)) {
            return;
        }

        int slot = detonateSlot.getValue().intValue() - 1;
        mc.player.getInventory().selected = slot;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);

        phase = Phase.CLEANUP;
    }

    private void doCleanup() {
        if (originalSlot >= 0) {
            mc.player.getInventory().selected = originalSlot;
        }
        resetState();
    }

    private int findHotbarSlot(Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Base interval from CPS plus +/-25% Gaussian jitter, clamped to at least
     * one 50 ms tick so the click rhythm stays non-uniform.
     */
    private static int humanizedCooldownTicks(int cps) {
        int baseTicks = Math.max(1, 20 / cps);
        double baseMs = baseTicks * 50.0;
        double jitter = baseMs * 0.25 * ThreadLocalRandom.current().nextGaussian();
        double adjustedMs = Math.max(50.0, baseMs + jitter);
        return Math.max(1, (int) Math.round(adjustedMs / 50.0));
    }

    private void resetState() {
        phase = Phase.IDLE;
        originalSlot = -1;
        wasKeyDown = false;
        cooldown = 0;
    }

    /** True while this module is enabled and mid-action, for peer deferral. */
    public boolean isActive() {
        return isEnabled() && phase != Phase.IDLE;
    }
}
