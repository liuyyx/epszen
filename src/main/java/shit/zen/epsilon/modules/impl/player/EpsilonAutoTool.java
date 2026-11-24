package shit.zen.epsilon.modules.impl.player;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.RedStoneOreBlock;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.ItemUtil;

/**
 * Port of Epsilon's Auto Tool module to OpenZen / Minecraft 1.20.1.
 *
 * <p>1.20.1 has no StartDestroyBlockEvent or AfterSendPositionEvent equivalent.
 * Both hooks are expressed on {@link MotionEvent} post: the breaking target is
 * taken from the client hit result while {@code MultiPlayerGameMode.isDestroying()}
 * is true, and the swap-back delay is measured in player ticks exactly as in
 * the original. {@code ensureHasSentCarriedItem()} is replaced by explicitly
 * sending {@link ServerboundSetCarriedItemPacket}, which is what 1.20.1 uses to
 * synchronise the selected hotbar slot with the server.
 */
public class EpsilonAutoTool extends Module {

    public static EpsilonAutoTool INSTANCE;

    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", true);
    private final NumberSetting swapBackDelay = new NumberSetting("Swap Back Delay", 0, 0, 15, 1, this.swapBack::getValue);

    private int oldSlot = -1;
    private int lastDestroyTick = -1;
    private boolean breaking;
    private BlockPos breakPos;

    public EpsilonAutoTool() {
        super("Auto Tool", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (oldSlot != -1 && mc.player != null) {
            selectSlot(oldSlot);
        }
        oldSlot = -1;
        lastDestroyTick = -1;
        breaking = false;
        breakPos = null;
    }

    /**
     * Equivalent of Epsilon's LOWEST-priority StartDestroyBlockEvent handler.
     * A new break is either a fresh isDestroying() transition or a change of
     * the targeted block while the button is still held.
     */
    @EventTarget(EventPriority.LOWEST)
    public void onStartDestroyBlock(MotionEvent event) {
        if (!event.isPost() || mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }
        if (!mc.gameMode.isDestroying()) {
            breaking = false;
            breakPos = null;
            return;
        }

        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit)) {
            return;
        }
        BlockPos pos = blockHit.getBlockPos();
        if (breaking && pos.equals(breakPos)) {
            return;
        }
        breaking = true;
        breakPos = pos;
        lastDestroyTick = mc.player.tickCount;

        int bestTool = getBestTool(pos);
        int selectedSlot = mc.player.getInventory().selected;
        if (bestTool == -1 || bestTool == selectedSlot) {
            return;
        }
        if (swapBack.getValue()) {
            if (oldSlot == -1) {
                oldSlot = selectedSlot;
            }
        } else {
            oldSlot = -1;
        }
        selectSlot(bestTool);
    }

    /** Equivalent of Epsilon's AfterSendPositionEvent handler. */
    @EventTarget
    public void onAfterSendPosition(MotionEvent event) {
        if (!event.isPost() || oldSlot == -1 || mc.player == null) {
            return;
        }
        // Both vanilla breaking and the ported BedNuker keep the swapped tool
        // armed until they stop, so the swap-back timer must not run meanwhile.
        if ((mc.gameMode != null && mc.gameMode.isDestroying())
                || (EpsilonBedNuker.INSTANCE != null && EpsilonBedNuker.INSTANCE.isBreakingTarget())) {
            lastDestroyTick = mc.player.tickCount;
            return;
        }
        if (mc.player.tickCount - lastDestroyTick >= swapBackDelay.getValue().intValue()) {
            selectSlot(oldSlot);
            oldSlot = -1;
        }
    }

    public int getBestTool(BlockPos pos) {
        if (pos == null || mc.player == null || mc.level == null) {
            return -1;
        }
        BlockState blockState = mc.level.getBlockState(pos);
        Block block = blockState.getBlock();
        int slot = 0;
        float dmg = 1.0F;

        for (int index = 0; index < 9; index++) {
            ItemStack itemStack = mc.player.getInventory().getItem(index);
            if (!ItemUtil.isWeaponItem(itemStack)
                    && !itemStack.isEmpty()
                    && !blockState.isAir()
                    && (!itemStack.is(ItemTags.SWORDS) || block instanceof WebBlock)) {
                float strVsBlock = itemStack.getItem().getDestroySpeed(itemStack, blockState);
                if (strVsBlock > 1.0F && !(block instanceof DropExperienceBlock) && !(block instanceof RedStoneOreBlock)) {
                    int efficiency = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, itemStack);
                    if (efficiency > 0) {
                        strVsBlock += (float) (efficiency * efficiency + 1);
                    }
                }

                if (strVsBlock > dmg) {
                    slot = index;
                    dmg = strVsBlock;
                }
            }
        }

        return dmg > 1.0F ? slot : -1;
    }

    private static void selectSlot(int slot) {
        if (mc.player == null) {
            return;
        }
        mc.player.getInventory().selected = slot;
        if (mc.player.connection != null) {
            mc.player.connection.send(new ServerboundSetCarriedItemPacket(slot));
        }
    }
}
