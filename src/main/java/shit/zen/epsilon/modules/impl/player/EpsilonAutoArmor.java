package shit.zen.epsilon.modules.impl.player;

import com.google.common.collect.Multimap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.MovementUtil;
import shit.zen.epsilon.modules.impl.movement.EpsilonElytraFly;
import shit.zen.gui.NewClickGui;
import shit.zen.gui.OldClickGui;
import shit.zen.gui.PanelClickGui;

public class EpsilonAutoArmor extends Module {

    public static EpsilonAutoArmor INSTANCE;

    private final ModeSetting head = new ModeSetting("Head", "Blast", "Protection").withDefault("Protection");
    private final ModeSetting body = new ModeSetting("Body", "Blast", "Protection").withDefault("Protection");
    private final ModeSetting tights = new ModeSetting("Tights", "Blast", "Protection").withDefault("Protection");
    private final ModeSetting feet = new ModeSetting("Feet", "Blast", "Protection").withDefault("Protection");
    private final ModeSetting elytraPriority = new ModeSetting(
            "Elytra Priority", "None", "Always", "ElytraPlus", "Ignore").withDefault("Ignore");
    private final NumberSetting delay = new NumberSetting("Delay", 5, 0, 10, 1);
    private final BooleanSetting oldVersion = new BooleanSetting("Old Version", false);
    private final BooleanSetting pauseInventory = new BooleanSetting("Pause Inventory", false);
    private final BooleanSetting noMove = new BooleanSetting("No Move", false);
    private final BooleanSetting ignoreCurse = new BooleanSetting("Ignore Curse", true);
    private final BooleanSetting strict = new BooleanSetting("Strict", false);

    private int tickDelay;

    private final List<ArmorData> armorList = List.of(
            new ArmorData(EquipmentSlot.FEET, 36),
            new ArmorData(EquipmentSlot.LEGS, 37),
            new ArmorData(EquipmentSlot.CHEST, 38),
            new ArmorData(EquipmentSlot.HEAD, 39)
    );

    public EpsilonAutoArmor() {
        super("Auto Armor", Category.PLAYER);
        INSTANCE = this;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) return;

        // Source behaviour: pause while a container/other screen is open, but keep
        // working in chat and the client's own GUI screens.
        if (pauseInventory.getValue() && mc.screen != null && !isClientGuiScreen(mc.screen)) {
            return;
        }

        // Auto Armor only rewrites slots in the player's own inventory menu. Any
        // other open container has a server-assigned menu id (>= 1) that does not
        // match InventoryMenu's hardcoded 0, so clicks would be dropped and a close
        // packet would shut the container the player is using.
        if (mc.player.containerMenu != mc.player.inventoryMenu) return;

        if (tickDelay-- > 0) return;

        for (ArmorData armorData : armorList) {
            armorData.reset();
        }

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            int protection = getProtection(stack);
            if (protection <= 0) continue;

            EquipmentSlot equipmentSlot = getEquipmentSlot(stack);
            if (equipmentSlot == null) continue;

            for (ArmorData armorData : armorList) {
                if (armorData.equipmentSlot == equipmentSlot
                        && protection > armorData.prevProtection
                        && protection > armorData.newProtection) {
                    armorData.newSlot = slot;
                    armorData.newProtection = protection;
                }
            }
        }

        for (ArmorData armorPiece : armorList) {
            int slot = armorPiece.newSlot;
            if (slot == -1) continue;

            if ((armorPiece.prevProtection == -1 || !oldVersion.getValue()) && slot < 9) {
                if (mc.gameMode == null) return;
                int previousSlot = mc.player.getInventory().selected;
                mc.player.getInventory().selected = slot;
                try {
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                } finally {
                    mc.player.getInventory().selected = previousSlot;
                }
            } else {
                if (MovementUtil.isMoving() && noMove.getValue()) return;

                int inventorySlot = slot < 9 ? 36 + slot : slot;
                int armorSlot = armorContainerSlot(armorPiece.equipmentSlot);

                if (strict.getValue() && mc.getConnection() != null) {
                    mc.getConnection().send(new ServerboundPlayerCommandPacket(
                            mc.player,
                            ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
                }

                clickSlot(inventorySlot);
                clickSlot(armorSlot);
                if (armorPiece.prevProtection != -1) {
                    clickSlot(inventorySlot);
                }
            }

            tickDelay = delay.getValue().intValue();
            return;
        }
    }

    private static boolean isClientGuiScreen(Screen screen) {
        if (screen instanceof ChatScreen || screen instanceof NewClickGui
                || screen instanceof OldClickGui || screen instanceof PanelClickGui) {
            return true;
        }
        // OpenZen has no dedicated HUD editor class; other ported code detects it
        // the same way.
        String name = screen.getClass().getName().toLowerCase(Locale.ROOT);
        return name.contains("hud") && name.contains("editor");
    }

    private void clickSlot(int slot) {
        if (mc == null || mc.player == null || mc.gameMode == null || slot < 0) return;
        if (mc.player.containerMenu != mc.player.inventoryMenu) return;
        mc.gameMode.handleInventoryMouseClick(
                mc.player.containerMenu.containerId, slot, 0, ClickType.PICKUP, mc.player);
    }

    private int armorContainerSlot(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> 5;
            case CHEST -> 6;
            case LEGS -> 7;
            case FEET -> 8;
            default -> -1;
        };
    }

    private EquipmentSlot getEquipmentSlot(ItemStack stack) {
        if (stack.isEmpty()) return null;

        Equipable equipable = Equipable.get(stack);
        if (equipable == null) return null;

        EquipmentSlot slot = equipable.getEquipmentSlot();
        return slot.getType() == EquipmentSlot.Type.ARMOR ? slot : null;
    }

    private int getProtection(ItemStack stack) {
        if (stack.isEmpty()) return -1;

        EquipmentSlot slot = getEquipmentSlot(stack);
        if (slot == null) return 0;

        boolean elytra = stack.is(Items.ELYTRA);
        int enchantmentScore = 0;

        if (elytra) {
            if (!(stack.getItem() instanceof ElytraItem) || !ElytraItem.isFlyEnabled(stack)) return 0;

            boolean elytraFlightActive = elytraPriority.is("ElytraPlus")
                    && EpsilonElytraFly.INSTANCE != null
                    && EpsilonElytraFly.INSTANCE.isEnabled()
                    && !EpsilonElytraFly.INSTANCE.isArmorMode();
            boolean preserveEquippedElytra = elytraPriority.is("Ignore")
                    && mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);

            if (elytraFlightActive || preserveEquippedElytra || elytraPriority.is("Always")) {
                enchantmentScore = 999;
            }
        }

        int blastMultiplier = 1;
        int protectionMultiplier = 1;

        switch (slot) {
            case HEAD -> {
                if (head.is("Protection")) protectionMultiplier = 2;
                else blastMultiplier = 2;
            }
            case CHEST -> {
                if (body.is("Protection")) protectionMultiplier = 2;
                else blastMultiplier = 2;
            }
            case LEGS -> {
                if (tights.is("Protection")) protectionMultiplier = 2;
                else blastMultiplier = 2;
            }
            case FEET -> {
                if (feet.is("Protection")) protectionMultiplier = 2;
                else blastMultiplier = 2;
            }
            default -> {
                return 0;
            }
        }

        enchantmentScore += EnchantmentHelper.getItemEnchantmentLevel(
                Enchantments.ALL_DAMAGE_PROTECTION, stack) * protectionMultiplier;
        enchantmentScore += EnchantmentHelper.getItemEnchantmentLevel(
                Enchantments.BLAST_PROTECTION, stack) * blastMultiplier;

        if (ignoreCurse.getValue() && EnchantmentHelper.hasBindingCurse(stack)) {
            return -999;
        }

        double[] armor = {0.0};
        double[] toughness = {0.0};
        Multimap<Attribute, AttributeModifier> modifiers = stack.getAttributeModifiers(slot);
        for (Map.Entry<Attribute, AttributeModifier> entry : modifiers.entries()) {
            if (entry.getKey() == Attributes.ARMOR) {
                armor[0] += entry.getValue().getAmount();
            } else if (entry.getKey() == Attributes.ARMOR_TOUGHNESS) {
                toughness[0] += entry.getValue().getAmount();
            }
        }

        if (!elytra && armor[0] <= 0.0 && toughness[0] <= 0.0) return 0;

        return (int) ((armor[0] + Math.ceil(toughness[0])) * 10.0) + enchantmentScore;
    }

    private final class ArmorData {
        private final EquipmentSlot equipmentSlot;
        private final int inventorySlot;
        private int prevProtection;
        private int newSlot;
        private int newProtection;

        private ArmorData(EquipmentSlot equipmentSlot, int inventorySlot) {
            this.equipmentSlot = equipmentSlot;
            this.inventorySlot = inventorySlot;
            reset();
        }

        private void reset() {
            prevProtection = (mc == null || mc.player == null || mc.level == null)
                    ? -1
                    : getProtection(mc.player.getInventory().getItem(inventorySlot));
            newSlot = -1;
            newProtection = -1;
        }
    }
}
