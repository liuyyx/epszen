package shit.zen.epsilon.modules.impl.player;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Predicate;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.epsilon.util.ClickSlotUtils;
import shit.zen.epsilon.util.InvHelper;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.KeybindSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of ElytraSwap. 1.20.1 has no Equippable data component, so chest
 * equipment is detected through {@link InvHelper#getArmorSlot(ItemStack)}.
 */
public class EpsilonElytraSwap extends Module {
    public static EpsilonElytraSwap INSTANCE;

    private final KeybindSetting activateKey = new KeybindSetting("Activate Key", GLFW.GLFW_KEY_G);
    private final NumberSetting swapDelay = new NumberSetting("Delay", 0, 0, 20, 1);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", 0, 0, 20, 1);
    private final BooleanSetting moveToSlot = new BooleanSetting("Move to slot", true);
    private final NumberSetting elytraSlotSetting = new NumberSetting("Elytra Slot", 9, 1, 9, 1);

    private boolean isSwinging;
    private boolean isItemSwapped;
    private int swapCounter;
    private int switchCounter;
    private int originalSlot = -1;
    private boolean isKeyDown;

    public EpsilonElytraSwap() {
        super("Elytra Swap", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        resetState();
        this.isKeyDown = false;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        // Disabling mid-switchback must not strand the player in the elytra.
        if (this.originalSlot != -1 && mc != null && mc.player != null) {
            InvUtils.swap(this.originalSlot, false);
        }
        resetState();
        this.isKeyDown = false;
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.getWindow() == null) {
            return;
        }

        // Sample the key before the GUI guard so a release while a screen is open is
        // still observed; otherwise isKeyDown stays set and swallows the next press.
        boolean pressed = InputConstants.isKeyDown(mc.getWindow().getWindow(), this.activateKey.intValue());
        if (!pressed) {
            this.isKeyDown = false;
        }

        if (mc.screen != null) {
            return;
        }

        if (!pressed) {
            return;
        }
        if (this.isKeyDown && this.originalSlot == -1) {
            return;
        }
        this.isKeyDown = true;

        if (this.originalSlot == -1) {
            this.originalSlot = mc.player.getInventory().selected;
        }

        if (this.swapCounter < this.swapDelay.getValue().intValue()) {
            ++this.swapCounter;
            return;
        }

        boolean wearingElytra = mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);

        Predicate<ItemStack> predicate = wearingElytra
                ? stack -> {
                    if (stack.isEmpty()) {
                        return false;
                    }
                    return InvHelper.getArmorSlot(stack) == EquipmentSlot.CHEST;
                }
                : stack -> stack.is(Items.ELYTRA);

        if (!this.isItemSwapped) {
            int targetSlot = InvUtils.findInHotbar(predicate).slot();
            if (targetSlot < 0 || targetSlot > 8) {
                targetSlot = -1;
            }

            if (targetSlot == -1) {
                if (!this.moveToSlot.getValue()) {
                    resetState();
                    return;
                }

                int invSlot = InvUtils.find(predicate).slot();
                if (invSlot != -1) {
                    int containerSlot = InvUtils.toContainerSlot(invSlot);
                    int targetHotbarSlot = this.elytraSlotSetting.getValue().intValue() - 1;
                    ClickSlotUtils.swap(mc.player.containerMenu.containerId, containerSlot, targetHotbarSlot);
                    this.swapCounter = 0;
                    return;
                }
                resetState();
                return;
            }

            InvUtils.swap(targetSlot, false);
            this.isItemSwapped = true;
        }

        if (!this.isSwinging) {
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            mc.player.swing(InteractionHand.MAIN_HAND);
            this.isSwinging = true;
        }

        if (this.switchBack.getValue()) {
            handleSwitchBack();
        } else {
            resetState();
        }
    }

    private void handleSwitchBack() {
        if (this.switchCounter < this.switchDelay.getValue().intValue()) {
            ++this.switchCounter;
            return;
        }

        if (this.originalSlot != -1) {
            InvUtils.swap(this.originalSlot, false);
        }
        resetState();
    }

    private void resetState() {
        this.originalSlot = -1;
        this.switchCounter = 0;
        this.swapCounter = 0;
        this.isSwinging = false;
        this.isItemSwapped = false;
    }
}
