package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * 1.20.1 port of Epsilon's Auto Mend module.
 *
 * <p>Drinks an experience bottle from the hotbar when an equipped item with
 * Mending is damaged. The bottle is thrown straight down by temporarily
 * applying the aim rotation to the player around the {@code useItem} call,
 * which is how 1.20.1 resolves throwable-item direction.</p>
 */
public class EpsilonAutoMend extends Module {

    public static EpsilonAutoMend INSTANCE;

    private static final String SWITCH_NORMAL = "Normal";
    private static final String SWITCH_SILENT = "Silent";

    private static final EquipmentSlot[] MENDABLE_SLOTS = {
            EquipmentSlot.MAINHAND,
            EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET
    };

    private final ModeSetting switchMode = new ModeSetting(
            "Switch Mode", SWITCH_NORMAL, SWITCH_SILENT).withDefault(SWITCH_NORMAL);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", false);

    private boolean shouldSwapBack;
    private Rotation activeRotation;

    public EpsilonAutoMend() {
        super("Auto Mend", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        shouldSwapBack = false;
        activeRotation = null;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (shouldSwapBack) {
            InvUtils.swapBack();
        }
        shouldSwapBack = false;
        // Only release rotations that are still ours; other modules own theirs.
        if (activeRotation != null && RotationHandler.targetRotation == activeRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        activeRotation = null;
    }

    /**
     * LOWEST so this runs after RotationHandler's own LOWEST tick hook, which
     * otherwise resets isRotating when no vanilla module claims the rotation.
     */
    @EventTarget(EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null
                || mc.gameMode == null || mc.getConnection() == null) {
            return;
        }
        if (!needsMending()) {
            return;
        }
        // One bottle per 4 ticks instead of emptying the whole hotbar at once.
        if (mc.player.tickCount % 4 != 0) {
            return;
        }

        FindItemResult result = InvUtils.findInHotbar(Items.EXPERIENCE_BOTTLE);
        if (!result.found()) {
            return;
        }

        float yaw = mc.player.getYRot();
        Rotation rotation = new Rotation(yaw, 90.0f);
        RotationHandler.setTargetRotation(rotation);
        RotationHandler.isRotating = true;
        activeRotation = rotation;

        InvUtils.swap(result.slot(), true);

        InteractionHand hand = result.getHand();
        float previousYaw = mc.player.getYRot();
        float previousPitch = mc.player.getXRot();
        mc.player.setYRot(rotation.getYaw());
        mc.player.setXRot(rotation.getPitch());
        try {
            mc.gameMode.useItem(mc.player, hand);
        } finally {
            mc.player.setYRot(previousYaw);
            mc.player.setXRot(previousPitch);
        }

        if (swingHand.getValue()) {
            mc.player.swing(hand);
        } else {
            mc.getConnection().send(new ServerboundSwingPacket(hand));
        }

        if (switchMode.is(SWITCH_SILENT)) {
            InvUtils.swapBack();
            shouldSwapBack = false;
        } else {
            shouldSwapBack = true;
        }
    }

    /** Whether an equipped item is damaged and can be repaired. */
    private boolean needsMending() {
        for (EquipmentSlot slot : MENDABLE_SLOTS) {
            ItemStack stack = mc.player.getItemBySlot(slot);
            if (stack.isDamageableItem() && stack.getDamageValue() > 0) {
                return true;
            }
        }
        return false;
    }
}
