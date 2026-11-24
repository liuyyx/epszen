package shit.zen.epsilon.util;

import net.minecraft.world.InteractionHand;

/**
 * Result of an inventory lookup. The slot uses the 1.20.1 inventory indexing:
 * 0-8 hotbar, 9-35 main inventory, 36-39 armor, 40 offhand.
 */
public record FindItemResult(int slot, int count, int maxCount) {

    public boolean found() {
        return slot != -1;
    }

    public InteractionHand getHand() {
        return slot == 40 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    public boolean isMainHand() {
        return getHand() == InteractionHand.MAIN_HAND;
    }

    public boolean isOffhand() {
        return getHand() == InteractionHand.OFF_HAND;
    }
}
