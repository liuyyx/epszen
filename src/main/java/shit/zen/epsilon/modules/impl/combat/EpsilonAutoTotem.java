package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
 * Keeps a totem in the offhand. The inventory indexing follows 1.20.1: the
 * player's regular inventory is 0-35 and the InventoryMenu offhand is slot 45.
 */
public class EpsilonAutoTotem extends Module {

    public static EpsilonAutoTotem INSTANCE;
    private static final int OFFHAND_INVENTORY_SLOT = 40;
    private static final int OFFHAND_CONTAINER_SLOT = 45;

    private final BooleanSetting strict = new BooleanSetting("Strict", true);
    private final NumberSetting health = new NumberSetting("Health", 16.0, 0.0, 36.0, 0.5);
    private final BooleanSetting checkGapple = new BooleanSetting("Check Gapple", true);

    private int equipCooldown;

    public EpsilonAutoTotem() {
        super("Auto Totem", Category.COMBAT);
        INSTANCE = this;
    }

    public String getInfo() {
        if (mc == null || mc.player == null) {
            return null;
        }
        int count = InvUtils.find(Items.TOTEM_OF_UNDYING).count();
        ItemStack offhand = mc.player.getOffhandItem();
        if (offhand.is(Items.TOTEM_OF_UNDYING)) {
            count += offhand.getCount();
        }
        return String.valueOf(count);
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }
        if (equipCooldown > 0) {
            --equipCooldown;
            return;
        }
        if (!shouldHoldTotem()) {
            return;
        }
        if (mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            return;
        }

        int slot = InvUtils.find(Items.TOTEM_OF_UNDYING).slot();
        if (slot < 0) {
            return;
        }

        moveItemToOffhand(slot);
        // Scale with RTT: a fixed 5-tick cooldown can expire before the
        // server's offhand sync arrives, so the next tick swaps the totem back.
        equipCooldown = 3 + getPing() / 25;
    }

    private boolean shouldHoldTotem() {
        float totalHealth = mc.player.getHealth() + mc.player.getAbsorptionAmount();
        if (totalHealth <= health.getValue().floatValue()) {
            return true;
        }

        if (mc.player.getOffhandItem().isEmpty()) {
            return true;
        }

        // Simple void safety check for modern overworld min Y.
        if (mc.player.getY() < -64.0) {
            return true;
        }

        if (checkGapple.getValue()) {
            Item mainHandItem = mc.player.getMainHandItem().getItem();
            if (mainHandItem == Items.GOLDEN_APPLE || mainHandItem == Items.ENCHANTED_GOLDEN_APPLE) {
                return true;
            }
        }

        return false;
    }

    private void moveItemToOffhand(int slot) {
        int containerSlot = InvUtils.toContainerSlot(slot);

        if (!strict.getValue()) {
            ClickSlotUtils.swap(containerSlot, OFFHAND_INVENTORY_SLOT);
            return;
        }

        // The old offhand item ends up on the cursor after the second click and
        // is returned to the totem's original slot.
        boolean hadOffhandItem = !mc.player.getOffhandItem().isEmpty();
        ClickSlotUtils.click(containerSlot);
        ClickSlotUtils.click(OFFHAND_CONTAINER_SLOT);
        if (hadOffhandItem) {
            ClickSlotUtils.click(containerSlot);
        }
    }

    @Override
    public void onDisable() {
        // Events are unregistered while disabled, so a leftover cooldown
        // would never tick down and could skip re-equipping after re-enable.
        equipCooldown = 0;
        super.onDisable();
    }

    private int getPing() {
        if (mc.getConnection() == null || mc.player == null
                || mc.getConnection().getPlayerInfo(mc.player.getUUID()) == null) {
            return 50;
        }
        return mc.getConnection().getPlayerInfo(mc.player.getUUID()).getLatency();
    }

}
