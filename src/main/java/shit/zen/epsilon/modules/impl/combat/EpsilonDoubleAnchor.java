package shit.zen.epsilon.modules.impl.combat;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of Epsilon's Double Anchor module.
 *
 * <p>The 26.2 player-tick event and keybind setting become {@link TickEvent}
 * and a {@link NumberSetting} polled through {@link KeybindUtils}. Hotbar
 * selection and item use go through the OpenZen 1.20.1 inventory/game-mode
 * APIs; the state machine, timings and click rhythm are unchanged.</p>
 */
public class EpsilonDoubleAnchor extends Module {

    public static EpsilonDoubleAnchor INSTANCE;

    private final NumberSetting triggerKey = new NumberSetting("Trigger Key", KeybindUtils.NONE, -8, 348, 1);
    private final NumberSetting detonateSlot = new NumberSetting("Detonate Slot", 1, 1, 9, 1);
    private final NumberSetting placeCps = new NumberSetting("Place CPS", 10, 1, 30, 1);
    private final NumberSetting chargeCps = new NumberSetting("Charge CPS", 10, 1, 30, 1);

    private enum Phase {
        IDLE,
        PLACE_ANCHOR,
        CHARGE,
        AIRPLACE,
        CHARGE_2,
        DETONATE,
        CLEANUP
    }

    private Phase phase = Phase.IDLE;
    private int originalSlot = -1;
    private boolean wasKeyDown;
    private int cooldown;

    public EpsilonDoubleAnchor() {
        super("Double Anchor", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetState();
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

        boolean keyDown = isTriggerKeyDown(key);
        boolean newPress = keyDown && !wasKeyDown;
        wasKeyDown = keyDown;

        if (newPress) {
            if (phase != Phase.IDLE && originalSlot >= 0) {
                InvUtils.swap(originalSlot, false);
            }
            originalSlot = mc.player.getInventory().selected;
            cooldown = 0;
            phase = Phase.PLACE_ANCHOR;
        }

        if (phase == Phase.IDLE) {
            return;
        }

        if (cooldown > 0) {
            cooldown--;
            return;
        }

        switch (phase) {
            case PLACE_ANCHOR -> doPlaceAnchor();
            case CHARGE -> doCharge();
            case AIRPLACE -> doAirplace();
            case CHARGE_2 -> doCharge2();
            case DETONATE -> doDetonate();
            case CLEANUP -> doCleanup();
            default -> {
            }
        }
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

        InvUtils.swap(anchorSlot, false);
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

        InvUtils.swap(glowstoneSlot, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        cooldown = humanizedCooldownTicks(chargeCps.getValue().intValue());

        phase = Phase.AIRPLACE;
    }

    private void doAirplace() {
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        if (!mc.level.getBlockState(blockHit.getBlockPos()).is(Blocks.RESPAWN_ANCHOR)) {
            return;
        }

        int anchorSlot = findHotbarSlot(Items.RESPAWN_ANCHOR);
        if (anchorSlot == -1) {
            doCleanup();
            return;
        }

        InvUtils.swap(anchorSlot, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);

        phase = Phase.CHARGE_2;
    }

    private void doCharge2() {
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

        InvUtils.swap(glowstoneSlot, false);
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

        InvUtils.swap(detonateSlot.getValue().intValue() - 1, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
        mc.player.swing(InteractionHand.MAIN_HAND);

        phase = Phase.CLEANUP;
    }

    private void doCleanup() {
        if (originalSlot >= 0) {
            InvUtils.swap(originalSlot, false);
        }
        resetState();
    }

    private boolean isTriggerKeyDown(int key) {
        return KeybindUtils.isPressed(key);
    }

    private int findHotbarSlot(Item item) {
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return -1;
    }

    /** CPS-derived base interval with +/-25% Gaussian jitter, clamped to one tick. */
    private int humanizedCooldownTicks(int cps) {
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

    public boolean isActive() {
        return isEnabled() && phase != Phase.IDLE;
    }
}
