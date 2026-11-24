package shit.zen.epsilon.util;

import com.google.common.collect.Multimap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ExperienceBottleItem;
import net.minecraft.world.item.FireworkRocketItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.KnowledgeBookItem;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.PlayerHeadItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.WritableBookItem;
import net.minecraft.world.item.WrittenBookItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.SlabBlock;
import shit.zen.ClientBase;

/**
 * Inventory analysis used by the Inv Manager port. The source module was
 * written against the 26.2 data-component/equipment API; this class expresses
 * the same scoring and slot lookups with the 1.20.1 item API.
 */
public final class InvManagerHelper extends ClientBase {

    public static final List<Block> BLACKLISTED_BLOCKS = Arrays.asList(
            Blocks.AIR, Blocks.WATER, Blocks.LAVA, Blocks.ENCHANTING_TABLE, Blocks.GLASS_PANE,
            Blocks.IRON_BARS, Blocks.SNOW, Blocks.COAL_ORE, Blocks.DIAMOND_ORE, Blocks.EMERALD_ORE,
            Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.TORCH, Blocks.ANVIL, Blocks.NOTE_BLOCK,
            Blocks.JUKEBOX, Blocks.TNT, Blocks.GOLD_ORE, Blocks.IRON_ORE, Blocks.LAPIS_ORE,
            Blocks.STONE_PRESSURE_PLATE, Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE,
            Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE, Blocks.STONE_BUTTON, Blocks.LEVER,
            Blocks.TALL_GRASS, Blocks.TRIPWIRE, Blocks.TRIPWIRE_HOOK, Blocks.RAIL,
            Blocks.CORNFLOWER, Blocks.RED_MUSHROOM, Blocks.BROWN_MUSHROOM, Blocks.VINE,
            Blocks.SUNFLOWER, Blocks.LADDER, Blocks.FURNACE, Blocks.SAND, Blocks.CACTUS,
            Blocks.DISPENSER, Blocks.DROPPER, Blocks.CRAFTING_TABLE, Blocks.COBWEB,
            Blocks.PUMPKIN, Blocks.COBBLESTONE_WALL, Blocks.OAK_FENCE, Blocks.REDSTONE_TORCH,
            Blocks.FLOWER_POT);

    // 1.20.1 has no copper tools; those two entries of the 26.2 set do not exist here.
    private static final Set<Item> SWORDS = Set.of(
            Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD,
            Items.GOLDEN_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD);

    private static final Set<Item> PICKAXES = Set.of(
            Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE,
            Items.GOLDEN_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE);

    private InvManagerHelper() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static List<ItemStack> getAllItems() {
        List<ItemStack> items = new ArrayList<>();
        if (mc == null || mc.player == null) {
            return items;
        }
        Inventory inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            items.add(inventory.getItem(i));
        }
        return items;
    }

    public static ItemStack getInventoryStack(int slot) {
        if (mc == null || mc.player == null || slot < 0
                || slot >= mc.player.getInventory().items.size()) {
            return ItemStack.EMPTY;
        }
        return mc.player.getInventory().items.get(slot);
    }

    public static int inventorySize() {
        return mc == null || mc.player == null ? 0 : mc.player.getInventory().items.size();
    }

    public static ItemStack getArmorStack(EquipmentSlot slot) {
        if (mc == null || mc.player == null) {
            return ItemStack.EMPTY;
        }
        return mc.player.getInventory().getItem(slot.getIndex(36));
    }

    public static ItemStack getOffhandStack() {
        if (mc == null || mc.player == null) {
            return ItemStack.EMPTY;
        }
        return mc.player.getInventory().getItem(Inventory.SLOT_OFFHAND);
    }

    public static boolean isSword(ItemStack stack) {
        return stack != null && !stack.isEmpty() && SWORDS.contains(stack.getItem());
    }

    public static boolean isPickaxe(ItemStack stack) {
        return stack != null && !stack.isEmpty() && PICKAXES.contains(stack.getItem());
    }

    public static boolean isSharpnessAxe(ItemStack stack) {
        int level = enchantment(Enchantments.SHARPNESS, stack);
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof AxeItem
                && level >= 8 && level < 50;
    }

    private static boolean isGodAxe(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() == Items.GOLDEN_AXE
                && enchantment(Enchantments.SHARPNESS, stack) > 100;
    }


    public static boolean isGodItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() instanceof AxeItem && isGodAxe(stack)) {
            return true;
        }
        if (stack.getItem() == Items.SLIME_BALL && enchantment(Enchantments.KNOCKBACK, stack) > 1) {
            return true;
        }
        return stack.getItem() == Items.TOTEM_OF_UNDYING || stack.getItem() == Items.END_CRYSTAL;
    }

    public static boolean isItemValid(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return true;
        }
        if (stack.getItem() instanceof PlayerHeadItem) {
            return false;
        }
        String name = stack.getDisplayName().getString();
        return !name.contains("Click") && !name.contains("Right") && !name.contains("点击")
                && !name.contains("Teleport") && !name.contains("使用")
                && !name.contains("传送") && !name.contains("再来");
    }

    private static int enchantment(net.minecraft.world.item.enchantment.Enchantment enchantment,
                                   ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        return EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack);
    }

    private static float attributeAmount(Multimap<Attribute, AttributeModifier> modifiers,
                                         Attribute attribute) {
        float amount = 0.0F;
        for (Map.Entry<Attribute, AttributeModifier> entry : modifiers.entries()) {
            if (entry.getKey() == attribute) {
                amount += (float) entry.getValue().getAmount();
            }
        }
        return amount;
    }

    public static float getProtection(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0.0F;
        }
        EquipmentSlot slot = InvHelper.getArmorSlot(stack);
        if (slot == null) {
            return 0.0F;
        }
        Multimap<Attribute, AttributeModifier> modifiers = stack.getAttributeModifiers(slot);
        float armor = attributeAmount(modifiers, Attributes.ARMOR);
        float toughness = attributeAmount(modifiers, Attributes.ARMOR_TOUGHNESS);
        return armor * 100.0F + toughness * 10.0F
                + enchantment(Enchantments.ALL_DAMAGE_PROTECTION, stack);
    }

    public static float getCurrentArmorScore(EquipmentSlot slot) {
        return getProtection(getArmorStack(slot));
    }

    public static float getBestArmorScore(EquipmentSlot slot) {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && InvHelper.getArmorSlot(item) == slot)
                .map(InvManagerHelper::getProtection)
                .max(Float::compareTo)
                .orElse(0.0F);
    }

    public static float getMainhandAttackDamage(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0.0F;
        }
        return attributeAmount(stack.getAttributeModifiers(EquipmentSlot.MAINHAND),
                Attributes.ATTACK_DAMAGE);
    }

    private static float getSharpnessBonus(ItemStack stack) {
        int level = enchantment(Enchantments.SHARPNESS, stack);
        return level > 0 ? 0.5F * level + 0.5F : 0.0F;
    }

    public static float getSwordDamage(ItemStack stack) {
        if (!isSword(stack)) {
            return 0.0F;
        }
        return getMainhandAttackDamage(stack) + getSharpnessBonus(stack);
    }

    public static ItemStack getBestSword() {
        return getAllItems().stream()
                .filter(InvManagerHelper::isSword)
                .max(Comparator.comparingInt(stack -> (int) (getSwordDamage(stack) * 100.0F)))
                .orElse(null);
    }

    public static float getAxeDamage(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof AxeItem)) {
            return 0.0F;
        }
        return getMainhandAttackDamage(stack) + getSharpnessBonus(stack);
    }

    public static ItemStack getBestAxe() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof AxeItem
                        && !isSharpnessAxe(item) && isItemValid(item))
                .max(Comparator.comparingInt(stack -> (int) (getToolScore(stack) * 100.0F)))
                .orElse(null);
    }

    public static ItemStack getBestShapeAxe() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof AxeItem
                        && isSharpnessAxe(item) && isItemValid(item) && !isGodAxe(item))
                .max(Comparator.comparingInt(stack -> (int) (getAxeDamage(stack) * 100.0F)))
                .orElse(null);
    }

    public static float getToolScore(ItemStack stack) {
        if (stack == null || stack.isEmpty() || isGodItem(stack) || isSharpnessAxe(stack)) {
            return 0.0F;
        }
        float valence;
        if (isPickaxe(stack)) {
            valence = stack.getDestroySpeed(Blocks.STONE.defaultBlockState());
        } else if (stack.getItem() instanceof AxeItem) {
            valence = stack.getDestroySpeed(Blocks.OAK_LOG.defaultBlockState());
        } else if (stack.getItem() instanceof ShovelItem) {
            valence = stack.getDestroySpeed(Blocks.DIRT.defaultBlockState());
        } else {
            return 0.0F;
        }
        int efficiency = enchantment(Enchantments.BLOCK_EFFICIENCY, stack);
        if (efficiency > 0) {
            valence += efficiency * 0.0075F;
        }
        return valence;
    }

    public static ItemStack getBestPickaxe() {
        return getAllItems().stream()
                .filter(item -> isPickaxe(item) && isItemValid(item))
                .max(Comparator.comparingInt(stack -> (int) (getToolScore(stack) * 100.0F)))
                .orElse(null);
    }

    public static ItemStack getBestShovel() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof ShovelItem
                        && isItemValid(item))
                .max(Comparator.comparingInt(stack -> (int) (getToolScore(stack) * 100.0F)))
                .orElse(null);
    }

    public static float getCrossbowScore(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof CrossbowItem)) {
            return 0.0F;
        }
        return enchantment(Enchantments.QUICK_CHARGE, stack)
                + enchantment(Enchantments.MULTISHOT, stack)
                + enchantment(Enchantments.PIERCING, stack);
    }

    public static ItemStack getBestCrossbow() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof CrossbowItem
                        && isItemValid(item))
                .max(Comparator.comparingInt(stack -> (int) (getCrossbowScore(stack) * 100.0F)))
                .orElse(null);
    }

    public static float getPunchBowScore(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BowItem)) {
            return 0.0F;
        }
        float score = 10.0F;
        score += enchantment(Enchantments.PUNCH_ARROWS, stack);
        score += enchantment(Enchantments.INFINITY_ARROWS, stack);
        score += enchantment(Enchantments.FLAMING_ARROWS, stack);
        score += enchantment(Enchantments.POWER_ARROWS, stack) / 10.0F;
        return score + (float) stack.getDamageValue() / (float) stack.getMaxDamage();
    }

    public static float getPowerBowScore(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BowItem)) {
            return 0.0F;
        }
        float score = 10.0F;
        score += enchantment(Enchantments.PUNCH_ARROWS, stack) / 10.0F;
        score += enchantment(Enchantments.INFINITY_ARROWS, stack);
        score += enchantment(Enchantments.FLAMING_ARROWS, stack);
        score += enchantment(Enchantments.POWER_ARROWS, stack);
        return score + (float) stack.getDamageValue() / (float) stack.getMaxDamage();
    }

    public static boolean isPunchBow(ItemStack stack) {
        return getPunchBowScore(stack) > 10.0F && isItemValid(stack);
    }

    public static boolean isPowerBow(ItemStack stack) {
        return getPowerBowScore(stack) > 10.0F && isItemValid(stack);
    }

    public static ItemStack getBestPunchBow() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof BowItem
                        && isItemValid(item))
                .max(Comparator.comparingInt(stack -> (int) (getPunchBowScore(stack) * 100.0F)))
                .orElse(null);
    }

    public static ItemStack getBestPowerBow() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof BowItem
                        && isItemValid(item))
                .max(Comparator.comparingInt(stack -> (int) (getPowerBowScore(stack) * 100.0F)))
                .orElse(null);
    }

    public static int getItemCount(Item item) {
        int count = 0;
        for (ItemStack stack : getAllItems()) {
            if (!stack.isEmpty() && stack.getItem() == item) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static int getItemSlot(Item item) {
        for (int i = 0; i < inventorySize(); i++) {
            if (getInventoryStack(i).getItem() == item) {
                return i;
            }
        }
        return -1;
    }

    public static int getItemStackSlot(ItemStack stack) {
        if (stack == null || mc == null || mc.player == null) {
            return -1;
        }
        Inventory inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i) == stack) {
                return i;
            }
        }
        return -1;
    }

    public static ItemStack getBestProjectile() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty()
                        && (item.getItem() == Items.EGG || item.getItem() == Items.SNOWBALL)
                        && isItemValid(item))
                .max(Comparator.comparingInt(ItemStack::getCount))
                .orElse(null);
    }

    public static ItemStack getWorstProjectile() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty()
                        && (item.getItem() == Items.EGG || item.getItem() == Items.SNOWBALL))
                .min(Comparator.comparingInt(ItemStack::getCount))
                .orElse(null);
    }

    public static ItemStack getWorstArrow() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof ArrowItem
                        && isItemValid(item))
                .min(Comparator.comparingInt(ItemStack::getCount))
                .orElse(null);
    }

    public static ItemStack getFishingRod() {
        return getAllItems().stream()
                .filter(item -> !item.isEmpty() && item.getItem() instanceof FishingRodItem
                        && isItemValid(item))
                .findAny()
                .orElse(null);
    }

    public static boolean isValidStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem)
                || !isItemValid(stack)) {
            return false;
        }
        String name = stack.getDisplayName().getString();
        if (name.contains("Click") || name.contains("点击")
                || stack.getItem() instanceof StandingAndWallBlockItem) {
            return false;
        }
        Block block = ((BlockItem) stack.getItem()).getBlock();
        if (block instanceof FlowerBlock || block instanceof BushBlock
                || block instanceof FungusBlock || block instanceof CropBlock) {
            return false;
        }
        return !(block instanceof SlabBlock) && !BLACKLISTED_BLOCKS.contains(block);
    }

    public static ItemStack getBestBlock() {
        return getAllItems().stream()
                .filter(InvManagerHelper::isValidStack)
                .max(Comparator.comparingInt(ItemStack::getCount))
                .orElse(null);
    }

    public static ItemStack getWorstBlock() {
        return getAllItems().stream()
                .filter(InvManagerHelper::isValidStack)
                .min(Comparator.comparingInt(ItemStack::getCount))
                .orElse(null);
    }

    public static int getBlockCountInInventory() {
        int count = 0;
        for (ItemStack stack : getAllItems()) {
            if (isValidStack(stack)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static boolean isCommonItemUseful(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return true;
        }
        Item item = stack.getItem();
        if (item instanceof BlockItem) {
            Block block = ((BlockItem) item).getBlock();
            return block != Blocks.ENCHANTING_TABLE && block != Blocks.COBWEB;
        }
        if (item instanceof WritableBookItem || item instanceof WrittenBookItem
                || item instanceof KnowledgeBookItem || item instanceof ExperienceBottleItem
                || item instanceof FireworkRocketItem || item == Items.WHEAT_SEEDS
                || item == Items.BEETROOT_SEEDS || item == Items.MELON_SEEDS
                || item == Items.PUMPKIN_SEEDS || item == Items.FLINT_AND_STEEL) {
            return false;
        }
        return true;
    }
}
