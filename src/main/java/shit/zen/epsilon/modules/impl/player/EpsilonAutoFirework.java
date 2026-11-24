package shit.zen.epsilon.modules.impl.player;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.KeybindSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of Epsilon's Auto Firework module.
 */
public class EpsilonAutoFirework extends Module {

    public static EpsilonAutoFirework INSTANCE;

    private final KeybindSetting activateKey = new KeybindSetting("Activate Key", KeybindSetting.NONE);
    private final NumberSetting delay = new NumberSetting("Delay", 0, 0, 20, 1);
    private final BooleanSetting switchBack = new BooleanSetting("Switch Back", true);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", 0, 0, 20, 1);

    private boolean hasUsedFirework;
    private int useDelayCounter;
    private int previousSelectedSlot = -1;
    private int switchDelayCounter;
    private int cooldownCounter;
    private ItemStack previousItem;
    private boolean isKeyDown;

    public EpsilonAutoFirework() {
        super("Auto Firework", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
        isKeyDown = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetState();
        isKeyDown = false;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        boolean pressed = KeybindUtils.isPressed(activateKey.intValue());
        if (!pressed) {
            isKeyDown = false;
        }

        if (cooldownCounter > 0) {
            --cooldownCounter;
            return;
        }

        if (pressed) {
            if (isKeyDown && previousSelectedSlot == -1) {
                return;
            }
            isKeyDown = true;

            if (previousSelectedSlot == -1) {
                previousSelectedSlot = mc.player.getInventory().selected;
                previousItem = mc.player.getMainHandItem();
            }

            int fireworkSlot = InvUtils.findInHotbar(Items.FIREWORK_ROCKET).slot();
            if (fireworkSlot == -1) {
                resetState();
                return;
            }

            InvUtils.swap(fireworkSlot, false);

            if (useDelayCounter < delay.getValue().intValue()) {
                ++useDelayCounter;
                return;
            }

            if (!hasUsedFirework && mc.gameMode != null) {
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                hasUsedFirework = true;
                if (!switchBack.getValue()) {
                    resetState();
                }
            }

            if (hasUsedFirework && switchBack.getValue()) {
                handleSwitchBack();
            }
        }
    }

    private void handleSwitchBack() {
        if (switchDelayCounter < switchDelay.getValue().intValue()) {
            ++switchDelayCounter;
            return;
        }

        if (previousSelectedSlot != -1) {
            InvUtils.swap(previousSelectedSlot, false);
        }

        resetState();
    }

    private void resetState() {
        previousSelectedSlot = -1;
        previousItem = null;
        useDelayCounter = 0;
        switchDelayCounter = 0;
        cooldownCounter = 4;
        hasUsedFirework = false;
    }
}
