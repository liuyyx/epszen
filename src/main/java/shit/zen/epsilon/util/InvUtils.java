package shit.zen.epsilon.util;

import java.util.function.Predicate;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import shit.zen.ClientBase;

/**
 * Inventory queries and slot switching adapted to the 1.20.1 inventory layout:
 * slots 0-8 are the hotbar, 9-35 the main inventory, 36-39 armor and 40 offhand.
 */
public final class InvUtils extends ClientBase {

    public static int[] invSlots;
    public static int previousSlot = -1;

    public static boolean testInMainHand(Predicate<ItemStack> predicate) {
        return mc.player != null && predicate.test(mc.player.getMainHandItem());
    }

    public static boolean testInOffHand(Predicate<ItemStack> predicate) {
        return mc.player != null && predicate.test(mc.player.getOffhandItem());
    }

    public static FindItemResult findInHotbar(Item... items) {
        return findInHotbar(stack -> {
            for (Item item : items) {
                if (stack.getItem() == item) {
                    return true;
                }
            }
            return false;
        });
    }

    public static FindItemResult findInHotbar(Predicate<ItemStack> isGood) {
        if (mc.player == null) {
            return new FindItemResult(-1, 0, 0);
        }

        if (testInOffHand(isGood)) {
            ItemStack stack = mc.player.getOffhandItem();
            return new FindItemResult(40, stack.getCount(), stack.getMaxStackSize());
        }
        if (testInMainHand(isGood)) {
            ItemStack stack = mc.player.getMainHandItem();
            return new FindItemResult(mc.player.getInventory().selected, stack.getCount(), stack.getMaxStackSize());
        }

        return find(isGood, 0, 8);
    }

    public static FindItemResult find(Item... items) {
        return find(stack -> {
            for (Item item : items) {
                if (stack.getItem() == item) {
                    return true;
                }
            }
            return false;
        });
    }

    public static FindItemResult find(Predicate<ItemStack> isGood) {
        return find(isGood, 0, 35);
    }

    /**
     * Maps an inventory index to the corresponding slot in the player's InventoryMenu.
     * Hotbar 0-8 becomes 36-44, the main inventory stays 9-35, armor 36-39 becomes
     * 8/7/6/5 (feet/legs/chest/head) and offhand 40 becomes 45.
     */
    public static int toContainerSlot(int inventoryIndex) {
        if (inventoryIndex >= 0 && inventoryIndex < 9) {
            return inventoryIndex + 36;
        }
        if (inventoryIndex <= 35) {
            return inventoryIndex;
        }
        return switch (inventoryIndex) {
            case 36 -> 8;
            case 37 -> 7;
            case 38 -> 6;
            case 39 -> 5;
            case 40 -> 45;
            default -> inventoryIndex;
        };
    }

    public static FindItemResult find(Predicate<ItemStack> isGood, int start, int end) {
        int slot = -1;
        int count = 0;
        int maxCount = 0;

        if (mc.player != null) {
            int last = Math.min(end, mc.player.getInventory().getContainerSize() - 1);
            for (int i = Math.max(start, 0); i <= last; i++) {
                ItemStack stack = mc.player.getInventory().getItem(i);
                if (isGood.test(stack)) {
                    if (slot == -1) {
                        slot = i;
                    }
                    count += stack.getCount();
                    maxCount += stack.getMaxStackSize();
                }
            }
        }

        return new FindItemResult(slot, count, maxCount);
    }

    /**
     * Selects a hotbar slot (0-8), optionally remembering the previous selection
     * for a later {@link #swapBack()}.
     */
    public static void swap(int slot, boolean saveSwap) {
        if (mc.player == null || slot < 0 || slot >= 9 || mc.player.getInventory().selected == slot) {
            return;
        }

        if (saveSwap && previousSlot == -1) {
            previousSlot = mc.player.getInventory().selected;
        } else if (!saveSwap) {
            previousSlot = -1;
        }

        mc.player.getInventory().selected = slot;
        mc.player.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    public static void swapBack() {
        if (previousSlot == -1 || mc.player == null) {
            return;
        }
        int slot = previousSlot;
        swap(slot, false);
        previousSlot = -1;
    }

    /**
     * Swaps an inventory/armor slot into the selected hotbar slot via a container click.
     */
    public static void invSwap(int slot) {
        if (mc.player == null) {
            return;
        }

        int containerSlot = toContainerSlot(slot);
        int selectedSlot = mc.player.getInventory().selected;
        ClickSlotUtils.swap(mc.player.containerMenu.containerId, containerSlot, selectedSlot);
        invSlots = new int[]{containerSlot, selectedSlot};
    }

    public static void invSwapBack() {
        if (invSlots == null || invSlots.length < 2 || mc.player == null) {
            return;
        }
        ClickSlotUtils.swap(mc.player.containerMenu.containerId, invSlots[0], invSlots[1]);
    }

    private InvUtils() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
