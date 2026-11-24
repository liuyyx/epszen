package shit.zen.epsilon.modules.impl.combat;

import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import shit.zen.epsilon.util.InvUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;

/**
 * 1.20.1 port of Epsilon's Auto Dtap module.
 *
 * <p>The 26.2 mouse-press event is replaced by {@code KeyMapping#consumeClick()}
 * on the use key: the click is only consumed once the sword/block/crystal
 * preconditions are met, so ordinary right-clicks still reach vanilla.
 * Clicks made while the placement sequence is running are drained just as the
 * original module drained them.</p>
 */
public class EpsilonAutoDtap extends Module {

    public static EpsilonAutoDtap INSTANCE;

    private final BooleanSetting swapBack = new BooleanSetting("SwapBack", true);

    private final Random random = new Random();

    private int stepDelay;
    private int step;
    private int originalSlot = -1;

    public EpsilonAutoDtap() {
        super("Auto Dtap", Category.COMBAT);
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

        if (step != 0) {
            // Swallow use-key clicks while the sequence is placing blocks so vanilla
            // does not start an overlapping use action.
            while (mc.options.keyUse.consumeClick()) {
                // drained on purpose
            }
        }

        if (stepDelay > 0) {
            stepDelay--;
            return;
        }

        switch (step) {
            case 0 -> startSequence();
            case 1 -> placeCrystalOnPlacedObsidian();
            case 2 -> restoreSlot();
            default -> resetState();
        }
    }

    private void startSequence() {
        ItemStack main = mc.player.getMainHandItem();
        if (!main.is(ItemTags.SWORDS)) {
            return;
        }

        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockPos pos = blockHit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }

        boolean isObsidian = state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);

        int endCrystalSlot = InvUtils.findInHotbar(Items.END_CRYSTAL).slot();
        if (endCrystalSlot == -1) {
            return;
        }

        // Only take the right-click once this can actually start a sequence.
        if (!mc.options.keyUse.consumeClick()) {
            return;
        }

        originalSlot = mc.player.getInventory().selected;

        if (isObsidian) {
            InvUtils.swap(endCrystalSlot, false);
            BlockHitResult topHit = new BlockHitResult(blockHit.getLocation(), Direction.UP, pos, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, topHit);
            mc.player.swing(InteractionHand.MAIN_HAND);

            stepDelay = 1 + random.nextInt(2);
            step = 2;
        } else {
            int obsidianSlot = InvUtils.findInHotbar(Items.OBSIDIAN).slot();
            if (obsidianSlot == -1) {
                restoreSlot();
                return;
            }

            InvUtils.swap(obsidianSlot, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHit);
            mc.player.swing(InteractionHand.MAIN_HAND);

            InvUtils.swap(endCrystalSlot, false);

            stepDelay = 1 + random.nextInt(2);
            step = 1;
        }
    }

    private void placeCrystalOnPlacedObsidian() {
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult baseHit)) {
            resetState();
            return;
        }

        BlockPos base = baseHit.getBlockPos();
        BlockHitResult topHit = new BlockHitResult(baseHit.getLocation(), Direction.UP, base, false);
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, topHit);
        mc.player.swing(InteractionHand.MAIN_HAND);

        stepDelay = 1 + random.nextInt(2);
        step = 2;
    }

    private void restoreSlot() {
        if (swapBack.getValue() && originalSlot != -1) {
            InvUtils.swap(originalSlot, false);
        }
        resetState();
    }

    private void resetState() {
        step = 0;
        stepDelay = 0;
        originalSlot = -1;
    }
}
