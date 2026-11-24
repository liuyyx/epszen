package shit.zen.epsilon.modules.impl.combat;

import java.util.Random;

import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Items;

import shit.zen.epsilon.util.ClickSlotUtils;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon Hover Totem rewritten against the OpenZen 1.20.1 / Forge 47 APIs.
 *
 * <p>In 1.20.1 the screen is {@code mc.screen}, the selected hotbar slot is
 * {@code Inventory#selected}, and a container click is sent through
 * {@link ClickSlotUtils}. The hovered slot's {@code index} is a slot in the
 * {@code InventoryMenu}: 9-35 are the main inventory and 36-44 the hotbar, so
 * indices above 35 are ignored just like in the original module. Slot 40 in a
 * SWAP click targets the offhand.</p>
 */
public class EpsilonHoverTotem extends Module {

    public static EpsilonHoverTotem INSTANCE;

    private final NumberSetting delay = new NumberSetting("Delay", 0.0, 0.0, 20.0, 0.1);
    private final NumberSetting randomDelay = new NumberSetting("Random Delay", 0.0, 0.0, 10.0, 0.1);
    private final BooleanSetting hotbar = new BooleanSetting("Hotbar", true);
    private final NumberSetting slot = new NumberSetting("Totem Slot", 1.0, 1.0, 9.0, 1.0);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", true);

    private int clock;
    private final Random random = new Random();

    public EpsilonHoverTotem() {
        super("Hover Totem", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        this.clock = 0;
    }

    private int getRandomDelay() {
        int baseDelay = this.delay.getValue().intValue();
        double randomDelayValue = this.randomDelay.getValue().doubleValue();

        if (randomDelayValue <= 0.0) {
            return baseDelay;
        }

        double randomValue = this.random.nextDouble() * randomDelayValue;
        return (int) Math.ceil(baseDelay + randomValue);
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        if (!(mc.screen instanceof InventoryScreen inventoryScreen)) {
            this.clock = this.getRandomDelay();
            return;
        }

        Slot hoveredSlot = inventoryScreen.getSlotUnderMouse();

        if (this.autoSwitch.getValue()) {
            InvUtils.swap(this.slot.getValue().intValue() - 1, false);
        }

        if (hoveredSlot == null) {
            return;
        }

        int slotIndex = hoveredSlot.index;
        if (slotIndex > 35) {
            return;
        }

        int totemSlot = this.slot.getValue().intValue() - 1;

        if (!hoveredSlot.getItem().is(Items.TOTEM_OF_UNDYING)) {
            return;
        }

        if (this.hotbar.getValue()
                && !mc.player.getInventory().getItem(totemSlot).is(Items.TOTEM_OF_UNDYING)) {
            if (this.clock > 0) {
                --this.clock;
                return;
            }
            ClickSlotUtils.swap(mc.player.containerMenu.containerId, slotIndex, totemSlot);
            this.clock = this.getRandomDelay();
        } else if (!mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            if (this.clock > 0) {
                --this.clock;
                return;
            }
            ClickSlotUtils.swap(mc.player.containerMenu.containerId, slotIndex, 40);
            this.clock = this.getRandomDelay();
        }
    }
}
