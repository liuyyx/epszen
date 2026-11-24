package shit.zen.epsilon.util;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import shit.zen.ClientBase;

/**
 * Sends 1.20.1 container click packets. In this version the 26.2
 * {@code ContainerInput} enum is called {@link ClickType} and the connection
 * method is {@code ClientPacketListener#send(net.minecraft.network.protocol.Packet)}.
 */
public final class ClickSlotUtils extends ClientBase {

    public static void click(int containerId, int slot, int button, ClickType action) {
        if (mc.player == null || mc.player.connection == null) {
            return;
        }

        AbstractContainerMenu menu = mc.player.containerMenu;
        int stateId = menu == null ? 0 : menu.getStateId();
        ItemStack carried = menu == null ? ItemStack.EMPTY : menu.getCarried();
        mc.player.connection.send(new ServerboundContainerClickPacket(
                containerId, stateId, slot, button, action, carried, new Int2ObjectOpenHashMap<>()));
    }

    public static void clickSlot(int containerId, int slot, int button, ClickType action) {
        click(containerId, slot, button, action);
    }

    public static void clickSlot(int slot, int button, ClickType action) {
        if (mc.player == null) {
            return;
        }
        click(mc.player.inventoryMenu.containerId, slot, button, action);
    }

    public static void click(int containerId, int slot) {
        click(containerId, slot, 0, ClickType.PICKUP);
    }

    public static void click(int slot) {
        clickSlot(slot, 0, ClickType.PICKUP);
    }

    public static void shiftClick(int containerId, int slot) {
        click(containerId, slot, 0, ClickType.QUICK_MOVE);
    }

    public static void shiftClick(int slot) {
        clickSlot(slot, 0, ClickType.QUICK_MOVE);
    }

    public static void drop(int containerId, int slot) {
        click(containerId, slot, 0, ClickType.THROW);
    }

    public static void drop(int slot) {
        clickSlot(slot, 0, ClickType.THROW);
    }

    public static void dropAll(int containerId, int slot) {
        click(containerId, slot, 1, ClickType.THROW);
    }

    public static void dropAll(int slot) {
        clickSlot(slot, 1, ClickType.THROW);
    }

    public static void swap(int containerId, int slot, int hotbarSlot) {
        click(containerId, slot, hotbarSlot, ClickType.SWAP);
    }

    public static void swap(int slot, int hotbarSlot) {
        clickSlot(slot, hotbarSlot, ClickType.SWAP);
    }

    private ClickSlotUtils() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
