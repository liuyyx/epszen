package shit.zen.epsilon.modules.impl.player;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.SwordItem;
import shit.zen.epsilon.util.InvHelper;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.game.BlockUtil;
import shit.zen.utils.game.ItemUtil;

/**
 * Epsilon Stealer rewritten against the 1.20.1 container/click APIs. Items are
 * taken with a real {@link ServerboundContainerClickPacket} (quick move) rather
 * than the removed 26.2 ClickSlot API.
 */
public class EpsilonStealer extends Module {

    public static EpsilonStealer INSTANCE;

    private final NumberSetting minDelay = new NumberSetting("Min Delay", 110, 0, 1000, 50);
    private final NumberSetting maxDelay = new NumberSetting("Max Delay", 140, 0, 1000, 50);
    private final BooleanSetting autoClose = new BooleanSetting("Auto Close", true);
    private final NumberSetting closeDelay = new NumberSetting("Close Delay", 100, 0, 1000, 1, this.autoClose::getValue);
    private final BooleanSetting pickEnderChest = new BooleanSetting("Ender Chest", false);

    // Epsilon's InvManager module has no 1.20.1 port; these mirror its defaults
    // so the usefulness checks keep the same thresholds.
    private final NumberSetting maxBlockSize = new NumberSetting("Max Block Size", 256, 64, 512, 64);
    private final NumberSetting maxArrowSize = new NumberSetting("Max Arrow Size", 256, 64, 512, 64);
    private final NumberSetting keepWaterBuckets = new NumberSetting("Keep Water Buckets", 1, 0, 5, 1);
    private final NumberSetting keepLavaBuckets = new NumberSetting("Keep Lava Buckets", 1, 0, 5, 1);
    private final BooleanSetting keepProjectile = new BooleanSetting("Keep Eggs & Snowballs", true);
    private final NumberSetting maxProjectileSize = new NumberSetting("Max Eggs & Snowballs Size", 64, 16, 256, 16);

    private Screen lastTickScreen;

    private static final Timer timer = new Timer();

    public EpsilonStealer() {
        super("Stealer", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.lastTickScreen = null;
        timer.reset();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.lastTickScreen = null;
        timer.reset();
        super.onDisable();
    }

    public boolean isWorking() {
        // The source module's hasDelayed(3) means 3 client ticks (3 * 50 ms), not 3 ms.
        return isEnabled() && !timer.hasPassed(150L);
    }

    public static boolean isItemUseful(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        } else if (ItemUtil.isWeaponItem(stack) || ItemUtil.isLegitAxe(stack)) {
            return true;
        } else if (InvHelper.isArmor(stack)) {
            float protection = ItemUtil.getArmorScore(stack);
            float bestArmor = ItemUtil.getBestArmorScore(InvHelper.getArmorSlot(stack));
            return !(protection <= bestArmor);
        } else if (stack.getItem() instanceof SwordItem) {
            float damage = ItemUtil.getSwordDamage(stack);
            float bestDamage = ItemUtil.getBestSwordDamage();
            return !(damage <= bestDamage);
        } else if (stack.getItem() instanceof PickaxeItem) {
            float score = ItemUtil.getDigSpeed(stack);
            float bestScore = ItemUtil.getBestPickaxeScore();
            return !(score <= bestScore);
        } else if (stack.getItem() instanceof AxeItem) {
            float score = ItemUtil.getDigSpeed(stack);
            float bestScore = ItemUtil.getBestAxeScore();
            return !(score <= bestScore);
        } else if (stack.getItem() instanceof ShovelItem) {
            float score = ItemUtil.getDigSpeed(stack);
            float bestScore = ItemUtil.getBestShovelScore();
            return !(score <= bestScore);
        } else if (stack.getItem() instanceof CrossbowItem) {
            float score = ItemUtil.getCrossbowScore(stack);
            float bestScore = ItemUtil.getBestCrossbowScore();
            return !(score <= bestScore);
        } else if (stack.getItem() instanceof BowItem && ItemUtil.isGoodBow(stack)) {
            float score = ItemUtil.getBowScore(stack);
            float bestScore = ItemUtil.getBestBowScore();
            return !(score <= bestScore);
        } else if (stack.getItem() instanceof BowItem && ItemUtil.isGoodBowAlt(stack)) {
            float score = ItemUtil.getBowScoreAlt(stack);
            float bestScore = ItemUtil.getBestBowScoreAlt();
            return !(score <= bestScore);
        } else if (stack.getItem() == Items.COMPASS) {
            return !ItemUtil.hasItem(Items.COMPASS);
        } else if (stack.getItem() == Items.WATER_BUCKET
                && ItemUtil.countItem(Items.WATER_BUCKET) >= INSTANCE.keepWaterBuckets.getValue().intValue()) {
            return false;
        } else if (stack.getItem() == Items.LAVA_BUCKET
                && ItemUtil.countItem(Items.LAVA_BUCKET) >= INSTANCE.keepLavaBuckets.getValue().intValue()) {
            return false;
        } else if (stack.getItem() instanceof BlockItem
                && BlockUtil.isPlaceable(stack)
                && ItemUtil.countBlocks() + stack.getCount() >= INSTANCE.maxBlockSize.getValue().intValue()) {
            return false;
        } else if (stack.getItem() == Items.ARROW
                && ItemUtil.countItem(Items.ARROW) + stack.getCount() >= INSTANCE.maxArrowSize.getValue().intValue()) {
            return false;
        } else if (stack.getItem() instanceof FishingRodItem && ItemUtil.countFishingRods() >= 1) {
            return false;
        } else if (stack.getItem() != Items.SNOWBALL && stack.getItem() != Items.EGG
                || ItemUtil.countItem(Items.SNOWBALL) + ItemUtil.countItem(Items.EGG) + stack.getCount() < INSTANCE.maxProjectileSize.getValue().intValue()
                && INSTANCE.keepProjectile.getValue()
        ) {
            return !(stack.getItem() instanceof StandingAndWallBlockItem) && ItemUtil.isUsableItem(stack);
        } else {
            return false;
        }
    }

    private static boolean isBestItemInChest(ChestMenu menu, ItemStack stack) {
        if (!ItemUtil.isWeaponItem(stack) && !ItemUtil.isLegitAxe(stack)) {
            EquipmentSlot armorSlot = InvHelper.getArmorSlot(stack);
            for (int i = 0; i < menu.getRowCount() * 9; i++) {
                ItemStack checkStack = menu.getSlot(i).getItem();
                if (checkStack.isEmpty() || checkStack == stack) {
                    continue;
                }
                if (armorSlot != null && armorSlot == InvHelper.getArmorSlot(checkStack)) {
                    if (ItemUtil.getArmorScore(checkStack) > ItemUtil.getArmorScore(stack)) {
                        return false;
                    }
                } else if (stack.getItem() instanceof SwordItem && checkStack.getItem() instanceof SwordItem) {
                    if (ItemUtil.getSwordDamage(checkStack) > ItemUtil.getSwordDamage(stack)) {
                        return false;
                    }
                } else if (stack.getItem() instanceof PickaxeItem && checkStack.getItem() instanceof PickaxeItem) {
                    if (ItemUtil.getDigSpeed(checkStack) > ItemUtil.getDigSpeed(stack)) {
                        return false;
                    }
                } else if (stack.getItem() instanceof AxeItem && checkStack.getItem() instanceof AxeItem) {
                    if (ItemUtil.getDigSpeed(checkStack) > ItemUtil.getDigSpeed(stack)) {
                        return false;
                    }
                } else if (stack.getItem() instanceof ShovelItem && checkStack.getItem() instanceof ShovelItem) {
                    if (ItemUtil.getDigSpeed(checkStack) > ItemUtil.getDigSpeed(stack)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            this.lastTickScreen = null;
            return;
        }

        Screen currentScreen = mc.screen;
        if (currentScreen instanceof AbstractContainerScreen<?> container && container.getMenu() instanceof ChestMenu menu) {
            if (currentScreen != this.lastTickScreen) {
                timer.reset();
            } else {
                String chestTitle = container.getTitle().getString();
                String chest = Component.translatable("container.chest").getString();
                String largeChest = Component.translatable("container.chestDouble").getString();
                String enderChest = Component.translatable("container.enderchest").getString();
                if (chestTitle.equals(chest) || chestTitle.equals(largeChest) || chestTitle.equals("Chest")
                        || this.pickEnderChest.getValue() && chestTitle.equals(enderChest)
                ) {
                    int nextDelay = randomDelay(this.minDelay.getValue().intValue(), this.maxDelay.getValue().intValue());
                    if (this.isChestEmpty(menu) && timer.hasPassed(nextDelay)) {
                        if (this.autoClose.getValue() && timer.hasPassed(this.closeDelay.getValue().longValue())) {
                            mc.player.closeContainer();
                            timer.reset();
                        }
                    } else {
                        List<Integer> slots = new ArrayList<>();
                        for (int i = 0; i < menu.getRowCount() * 9; i++) {
                            slots.add(i);
                        }
                        Collections.shuffle(slots);

                        for (Integer pSlotId : slots) {
                            ItemStack stack = menu.getSlot(pSlotId).getItem();
                            if (isItemUseful(stack) && isBestItemInChest(menu, stack) && timer.hasPassed(nextDelay)) {
                                shiftClick(menu, pSlotId);
                                timer.reset();
                                if (nextDelay > 0) {
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }

        this.lastTickScreen = currentScreen;
    }

    private static int randomDelay(int min, int max) {
        return min >= max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    /** Quick-move the slot using the 1.20.1 container click packet. */
    private static void shiftClick(ChestMenu menu, int slot) {
        if (mc == null || mc.player == null || mc.player.connection == null) {
            return;
        }
        mc.player.connection.send(new ServerboundContainerClickPacket(
                menu.containerId,
                menu.getStateId(),
                slot,
                0,
                ClickType.QUICK_MOVE,
                menu.getCarried(),
                new Int2ObjectOpenHashMap<>()));
    }

    private boolean isChestEmpty(ChestMenu menu) {
        for (int i = 0; i < menu.getRowCount() * 9; i++) {
            ItemStack item = menu.getSlot(i).getItem();
            if (!item.isEmpty() && isItemUseful(item) && isBestItemInChest(menu, item)) {
                return false;
            }
        }
        return true;
    }
}
