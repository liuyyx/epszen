package shit.zen.epsilon.util;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;
import shit.zen.ClientBase;

/**
 * Small inventory helper adapted to the 1.20.1 equipment API: equippable items
 * implement {@link Equipable} (1.20.1 has no equippable data component).
 */
public final class InvHelper extends ClientBase {

    public static boolean isArmor(ItemStack stack) {
        return getArmorSlot(stack) != null;
    }

    public static EquipmentSlot getArmorSlot(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }

        Equipable equipable = Equipable.get(stack);
        if (equipable == null) {
            return null;
        }

        EquipmentSlot slot = equipable.getEquipmentSlot();
        return slot != null && slot.isArmor() ? slot : null;
    }

    /**
     * Returns a stack from the 36 regular inventory slots (0-8 hotbar, 9-35 main).
     */
    public static ItemStack getInventoryStack(int slot) {
        if (mc.player == null || slot < 0 || slot >= mc.player.getInventory().items.size()) {
            return ItemStack.EMPTY;
        }
        return mc.player.getInventory().getItem(slot);
    }

    public static ItemStack getOffhandStack() {
        if (mc.player == null) {
            return ItemStack.EMPTY;
        }
        return mc.player.getInventory().getItem(Inventory.SLOT_OFFHAND);
    }

    public static List<ItemStack> getAllItems() {
        List<ItemStack> items = new ArrayList<>();
        if (mc.player == null) {
            return items;
        }

        Inventory inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            items.add(inventory.getItem(i));
        }
        return items;
    }

    /**
     * Avoids automatic inventory actions while a menu with click-to-confirm style
     * button labels is open.
     */
    public static boolean shouldDisableFeatures() {
        for (ItemStack item : getAllItems()) {
            if (item.isEmpty()) {
                continue;
            }

            String name = item.getDisplayName().getString();
            if (name.contains("Click") || name.contains("点击") || name.contains("Right")
                    || name.contains("Teleport") || name.contains("离开游戏")
                    || name.contains("选择") || name.contains("再来")) {
                return true;
            }
        }
        return false;
    }

    private InvHelper() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
