package shit.zen.epsilon.modules.impl.player;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.StandingAndWallBlockItem;
import shit.zen.epsilon.modules.impl.movement.EpsilonNoSlowdown;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.epsilon.util.ClickSlotUtils;
import shit.zen.epsilon.util.InvHelper;
import shit.zen.epsilon.util.InvManagerHelper;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon Inventory Manager rewritten for Minecraft 1.20.1. Inventory actions
 * are sent as real container click packets through {@link ClickSlotUtils}; the
 * 26.2 container-input API has no equivalent in this version.
 */
public class EpsilonInvManager extends Module {

    public static EpsilonInvManager INSTANCE;

    private enum Mode {
        Inventory,
        Silent
    }

    private enum OffhandItemMode {
        None,
        GoldenApple,
        Projectile,
        FishingRod,
        Block
    }

    private enum BowPriorityMode {
        Crossbow,
        PowerBow,
        PunchBow
    }

    private enum ActionState {
        IDLE,
        WAITING_FOR_SPRINT_STOP,
        READY_TO_EXECUTE,
        WAITING_FOR_INVENTORY_CLOSE
    }

    private final ModeSetting mode = new ModeSetting("Mode", "Inventory", "Silent").withDefault("Silent");
    private final BooleanSetting pauseOnEat = new BooleanSetting("Pause On Eat", true);
    private final BooleanSetting pauseOnKillAura = new BooleanSetting("Pause On KillAura", true);
    private final BooleanSetting pauseOnScaffold = new BooleanSetting("Pause On Scaffold", true);
    private final NumberSetting minDelay = new NumberSetting("Min Delay", 95, 0, 1000, 50);
    private final NumberSetting maxDelay = new NumberSetting("Max Delay", 135, 0, 1000, 50);
    private final ModeSetting offhandItem = new ModeSetting(
            "Offhand Item", "None", "GoldenApple", "Projectile", "FishingRod", "Block").withDefault("None");
    private final BooleanSetting autoArmor = new BooleanSetting("Auto Armor", true);
    private final BooleanSetting switchSword = new BooleanSetting("Switch Sword", true);
    private final NumberSetting swordSlot = new NumberSetting(
            "Sword Slot", 1, 1, 9, 1, this.switchSword::getValue);
    private final BooleanSetting switchBlock = new BooleanSetting(
            "Switch Block", true, () -> !isOffhand(OffhandItemMode.Block));
    private final NumberSetting blockSlot = new NumberSetting("Block Slot", 2, 1, 9, 1,
            () -> this.switchBlock.getValue() && !isOffhand(OffhandItemMode.Block));
    public final NumberSetting maxBlockSize = new NumberSetting(
            "Max Block Size", 256, 64, 512, 64, this.switchBlock::getValue);
    private final BooleanSetting switchPickaxe = new BooleanSetting("Switch Pickaxe", true);
    private final NumberSetting pickaxeSlot = new NumberSetting(
            "Pickaxe Slot", 3, 1, 9, 1, this.switchPickaxe::getValue);
    private final BooleanSetting switchAxe = new BooleanSetting("Switch Axe", true);
    private final NumberSetting axeSlot = new NumberSetting("Axe Slot", 4, 1, 9, 1, this.switchAxe::getValue);
    private final BooleanSetting switchBow = new BooleanSetting("Switch Bow or Crossbow", true);
    private final NumberSetting bowSlot = new NumberSetting(
            "Bow Slot", 5, 1, 9, 1, this.switchBow::getValue);
    private final ModeSetting preferBow = new ModeSetting("Bow Priority", "Crossbow", "PowerBow", "PunchBow")
            .withDefault("Crossbow").withVisibility(this.switchBow::getValue);
    public final NumberSetting maxArrowSize = new NumberSetting(
            "Max Arrow Size", 256, 64, 512, 64, this.switchBow::getValue);
    private final BooleanSetting switchWaterBucket = new BooleanSetting("Switch Water Bucket", true);
    private final NumberSetting waterBucketSlot = new NumberSetting(
            "Water Bucket Slot", 6, 1, 9, 1, this.switchWaterBucket::getValue);
    private final BooleanSetting switchEnderPearl = new BooleanSetting("Switch Ender Pearl", true);
    private final NumberSetting enderPearlSlot = new NumberSetting(
            "Ender Pearl Slot", 7, 1, 9, 1, this.switchEnderPearl::getValue);
    private final BooleanSetting switchFireball = new BooleanSetting("Switch Fireball", true);
    private final NumberSetting fireballSlot = new NumberSetting(
            "Fireball Slot", 8, 1, 9, 1, this.switchFireball::getValue);
    private final BooleanSetting switchGoldenApple = new BooleanSetting(
            "Switch Golden Apple", true, () -> !isOffhand(OffhandItemMode.GoldenApple));
    private final NumberSetting goldenAppleSlot = new NumberSetting("Golden Apple Slot", 9, 1, 9, 1,
            () -> this.switchGoldenApple.getValue() && !isOffhand(OffhandItemMode.GoldenApple));
    private final BooleanSetting throwItems = new BooleanSetting("Throw Items", true);
    public final NumberSetting waterBucketCount = new NumberSetting(
            "Keep Water Buckets", 1, 0, 5, 1, this.throwItems::getValue);
    public final NumberSetting lavaBucketCount = new NumberSetting(
            "Keep Lava Buckets", 1, 0, 5, 1, this.throwItems::getValue);
    public final BooleanSetting keepProjectile = new BooleanSetting("Keep Eggs & Snowballs", true);
    private final BooleanSetting switchProjectile = new BooleanSetting("Switch Eggs & Snowballs", false,
            () -> this.keepProjectile.getValue() && !isOffhand(OffhandItemMode.Projectile));
    private final NumberSetting projectileSlot = new NumberSetting("Eggs & Snowballs Slot", 9, 1, 9, 1,
            () -> this.switchProjectile.getValue() && this.keepProjectile.getValue()
                    && !isOffhand(OffhandItemMode.Projectile));
    public final NumberSetting maxProjectileSize = new NumberSetting(
            "Max Eggs & Snowballs Size", 64, 16, 256, 16, this.keepProjectile::getValue);
    private final BooleanSetting switchRod = new BooleanSetting(
            "Switch Rod", false, () -> !isOffhand(OffhandItemMode.FishingRod));
    private final NumberSetting rodSlot = new NumberSetting("Rod Slot", 9, 1, 9, 1,
            () -> this.switchRod.getValue() && !isOffhand(OffhandItemMode.FishingRod));

    private int noMoveTicks;
    private boolean clickOffHand;
    private boolean inventoryOpen;

    private ActionState actionState = ActionState.IDLE;
    private boolean actionConsumed;
    private int delayMs;
    private long lastActionTime = System.currentTimeMillis();

    public EpsilonInvManager() {
        super("Inv Manager", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        clickOffHand = false;
        inventoryOpen = false;
        actionState = ActionState.IDLE;
        actionConsumed = false;
        delayMs = randomDelay(minDelay.getValue().intValue(), maxDelay.getValue().intValue());
        lastActionTime = System.currentTimeMillis();
    }

    @Override
    public void onDisable() {
        boolean closeSilentInventory = inventoryOpen && modeIs(Mode.Silent)
                && mc != null && mc.player != null && mc.getConnection() != null;
        super.onDisable();
        clickOffHand = false;
        inventoryOpen = false;
        actionState = ActionState.IDLE;
        actionConsumed = false;
        delayMs = 0;
        if (closeSilentInventory) {
            sendContainerClose();
        }
    }

    private boolean modeIs(Mode value) {
        return mode.is(value.name());
    }

    private boolean isOffhand(OffhandItemMode value) {
        return offhandItem.is(value.name());
    }

    private boolean isBowPriority(BowPriorityMode value) {
        return preferBow.is(value.name());
    }

    private boolean isItemUseful(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (InvManagerHelper.isGodItem(stack)) {
            return true;
        }
        if (stack.getDisplayName().getString().contains("点击使用")) {
            return true;
        }
        if (InvHelper.isArmor(stack)) {
            float protection = InvManagerHelper.getProtection(stack);
            EquipmentSlot slot = InvHelper.getArmorSlot(stack);
            if (InvManagerHelper.getCurrentArmorScore(slot) >= protection) {
                return false;
            }
            float bestArmor = InvManagerHelper.getBestArmorScore(slot);
            return !(protection < bestArmor);
        }
        if (InvManagerHelper.isSword(stack)) {
            return InvManagerHelper.getBestSword() == stack;
        }
        if (InvManagerHelper.isPickaxe(stack)) {
            return InvManagerHelper.getBestPickaxe() == stack;
        }
        if (stack.getItem() instanceof AxeItem && !InvManagerHelper.isSharpnessAxe(stack)) {
            return InvManagerHelper.getBestAxe() == stack;
        }
        if (stack.getItem() instanceof net.minecraft.world.item.ShovelItem) {
            return InvManagerHelper.getBestShovel() == stack;
        }
        if (stack.getItem() instanceof net.minecraft.world.item.CrossbowItem) {
            return InvManagerHelper.getBestCrossbow() == stack;
        }
        if (stack.getItem() instanceof BowItem && InvManagerHelper.isPunchBow(stack)) {
            return InvManagerHelper.getBestPunchBow() == stack;
        }
        if (stack.getItem() instanceof BowItem && InvManagerHelper.isPowerBow(stack)) {
            return InvManagerHelper.getBestPowerBow() == stack;
        }
        if (stack.getItem() instanceof BowItem
                && InvManagerHelper.getItemCount(Items.BOW) > 1) {
            return false;
        }
        if (stack.getItem() == Items.WATER_BUCKET
                && InvManagerHelper.getItemCount(Items.WATER_BUCKET) > waterBucketCount.getValue().intValue()) {
            return false;
        }
        if (stack.getItem() == Items.LAVA_BUCKET
                && InvManagerHelper.getItemCount(Items.LAVA_BUCKET) > lavaBucketCount.getValue().intValue()) {
            return false;
        }
        if (stack.getItem() instanceof FishingRodItem
                && InvManagerHelper.getItemCount(Items.FISHING_ROD) > 1) {
            return false;
        }
        if ((stack.getItem() == Items.SNOWBALL || stack.getItem() == Items.EGG)
                && !keepProjectile.getValue()) {
            return false;
        }
        if (stack.getItem() == Items.GOLDEN_APPLE
                || stack.getItem() == Items.ENCHANTED_GOLDEN_APPLE) {
            return true;
        }
        return !(stack.getItem() instanceof StandingAndWallBlockItem)
                && InvManagerHelper.isCommonItemUseful(stack);
    }

    @EventTarget
    public void onPacketSend(PacketEvent event) {
        if (event.isIncoming()) {
            return;
        }
        if (event.getPacket() instanceof ServerboundContainerClosePacket) {
            inventoryOpen = false;
            if (actionState == ActionState.WAITING_FOR_INVENTORY_CLOSE) {
                actionState = ActionState.IDLE;
            }
        }
        if (!inventoryOpen || !modeIs(Mode.Silent)) {
            return;
        }
        Packet<?> packet = event.getPacket();
        // 1.20.1 has no ServerboundAttackPacket; attacks travel as interact packets.
        if (packet instanceof ServerboundMovePlayerPacket
                || packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundInteractPacket
                || packet instanceof ServerboundPlayerActionPacket) {
            inventoryOpen = false;
            sendContainerClose();
        }
    }

    private void sendContainerClose() {
        if (mc != null && mc.player != null && mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundContainerClosePacket(mc.player.inventoryMenu.containerId));
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        actionConsumed = false;

        if (InvHelper.shouldDisableFeatures()) {
            cancelPendingAction();
            return;
        }
        if (EpsilonNoSlowdown.INSTANCE != null && EpsilonNoSlowdown.INSTANCE.isWorking()) {
            cancelPendingAction();
            return;
        }

        boolean moving = mc.player.input != null
                && (mc.player.input.forwardImpulse != 0.0F || mc.player.input.leftImpulse != 0.0F);
        if (moving) {
            noMoveTicks = 0;
        } else {
            noMoveTicks++;
        }

        if (pauseOnEat.getValue() && mc.player.isUsingItem()
                && (mc.player.getMainHandItem().isEdible() || mc.player.getOffhandItem().isEdible())) {
            cancelPendingAction();
            return;
        }

        if (pauseOnKillAura.getValue() && EpsilonKillAura.INSTANCE != null
                && EpsilonKillAura.INSTANCE.isEnabled() && EpsilonKillAura.INSTANCE.target != null) {
            cancelPendingAction();
            return;
        }
        if (pauseOnScaffold.getValue() && EpsilonScaffold.INSTANCE != null
                && EpsilonScaffold.INSTANCE.isEnabled()) {
            cancelPendingAction();
            return;
        }

        boolean allowMove = modeIs(Mode.Silent);
        boolean stealerWorking = EpsilonStealer.INSTANCE != null
                && EpsilonStealer.INSTANCE.isWorking();
        if (stealerWorking || (modeIs(Mode.Inventory) ? !(mc.screen instanceof InventoryScreen)
                : (!allowMove && noMoveTicks <= 1))) {
            clickOffHand = false;
            cancelPendingAction();
            return;
        }
        if (mc.screen instanceof AbstractContainerScreen<?> container
                && container.getMenu().containerId != mc.player.inventoryMenu.containerId) {
            cancelPendingAction();
            return;
        }

        if (autoArmor.getValue()) {
            for (int ix = 0; ix < InvManagerHelper.inventorySize(); ix++) {
                ItemStack stack = InvManagerHelper.getInventoryStack(ix);
                if (!stack.isEmpty() && InvHelper.isArmor(stack)) {
                    float currentItemScore = InvManagerHelper.getProtection(stack);
                    boolean isBestItem = InvManagerHelper.getBestArmorScore(
                            InvHelper.getArmorSlot(stack)) == currentItemScore;
                    boolean isBetterItem = InvManagerHelper.getCurrentArmorScore(
                            InvHelper.getArmorSlot(stack)) < currentItemScore;
                    if (isBestItem && isBetterItem && canExecuteInventoryAction()) {
                        if (ix < 9) {
                            shiftClick(ix + 36);
                        } else {
                            shiftClick(ix);
                        }
                    }
                }
            }
        }

        if (clickOffHand && canExecuteInventoryAction()) {
            if (click(45)) {
                clickOffHand = false;
            }
        }

        if (isOffhand(OffhandItemMode.GoldenApple)) {
            ItemStack offHand = InvManagerHelper.getOffhandStack();
            Item offHandItem = offHand.getItem();

            int egapSlot = InvManagerHelper.getItemSlot(Items.ENCHANTED_GOLDEN_APPLE);
            int gapSlot = InvManagerHelper.getItemSlot(Items.GOLDEN_APPLE);

            if (offHandItem == Items.ENCHANTED_GOLDEN_APPLE) {
                if (offHand.getCount() < offHand.getMaxStackSize() && egapSlot != -1
                        && canExecuteInventoryAction()) {
                    boolean clicked;
                    if (egapSlot < 9) {
                        clicked = click(egapSlot + 36);
                    } else {
                        clicked = click(egapSlot);
                    }
                    if (clicked) {
                        clickOffHand = true;
                    }
                }
            } else if (offHandItem == Items.GOLDEN_APPLE) {
                if (egapSlot != -1) {
                    if (canExecuteInventoryAction()) {
                        swapOffHand(egapSlot);
                    }
                } else if (offHand.getCount() < offHand.getMaxStackSize() && gapSlot != -1
                        && canExecuteInventoryAction()) {
                    boolean clicked;
                    if (gapSlot < 9) {
                        clicked = click(gapSlot + 36);
                    } else {
                        clicked = click(gapSlot);
                    }
                    if (clicked) {
                        clickOffHand = true;
                    }
                }
            } else {
                if (egapSlot != -1) {
                    if (canExecuteInventoryAction()) {
                        swapOffHand(egapSlot);
                    }
                } else if (gapSlot != -1) {
                    if (canExecuteInventoryAction()) {
                        swapOffHand(gapSlot);
                    }
                }
            }
        } else if (isOffhand(OffhandItemMode.Projectile)) {
            ItemStack offHand = InvManagerHelper.getOffhandStack();
            ItemStack bestProjectile = InvManagerHelper.getBestProjectile();
            if (bestProjectile != null) {
                int slot = InvManagerHelper.getItemStackSlot(bestProjectile);
                boolean shouldSwap = offHand.getItem() != Items.EGG && offHand.getItem() != Items.SNOWBALL
                        || offHand.getCount() < bestProjectile.getCount();
                if (shouldSwap && slot != -1 && canExecuteInventoryAction()) {
                    swapOffHand(slot);
                }
            }
        } else if (isOffhand(OffhandItemMode.FishingRod)) {
            ItemStack offHand = InvManagerHelper.getOffhandStack();
            int slot = InvManagerHelper.getItemSlot(Items.FISHING_ROD);
            if (slot != -1 && canExecuteInventoryAction() && offHand.getItem() != Items.FISHING_ROD) {
                swapOffHand(slot);
            }
        } else if (isOffhand(OffhandItemMode.Block)) {
            ItemStack offHand = InvManagerHelper.getOffhandStack();
            ItemStack bestBlock = InvManagerHelper.getBestBlock();
            if (bestBlock != null) {
                int slot = InvManagerHelper.getItemStackSlot(bestBlock);
                boolean shouldSwap = !InvManagerHelper.isValidStack(offHand)
                        || offHand.getCount() < bestBlock.getCount();
                if (shouldSwap && slot != -1 && canExecuteInventoryAction()) {
                    swapOffHand(slot);
                }
            }
        }

        if (switchGoldenApple.getValue() && !isOffhand(OffhandItemMode.GoldenApple)) {
            int targetSlotIdx = goldenAppleSlot.getValue().intValue() - 1;
            int egapSlot = InvManagerHelper.getItemSlot(Items.ENCHANTED_GOLDEN_APPLE);
            int gapSlot = InvManagerHelper.getItemSlot(Items.GOLDEN_APPLE);
            int bestGapSlot = egapSlot != -1 ? egapSlot : gapSlot;
            if (bestGapSlot != -1) {
                ItemStack currentInSlot = InvManagerHelper.getInventoryStack(targetSlotIdx);
                ItemStack bestGapItem = InvManagerHelper.getInventoryStack(bestGapSlot);
                if (currentInSlot.getItem() != bestGapItem.getItem()
                        || (currentInSlot.getCount() < bestGapItem.getCount()
                                && currentInSlot.getItem() == bestGapItem.getItem())) {
                    swapItem(targetSlotIdx, bestGapItem);
                }
            }
        }

        if (switchBlock.getValue()) {
            int blockSlotIndex = blockSlot.getValue().intValue() - 1;
            ItemStack currentBlock = InvManagerHelper.getInventoryStack(blockSlotIndex);
            ItemStack bestBlock = InvManagerHelper.getBestBlock();
            if (bestBlock != null
                    && (bestBlock.getCount() > currentBlock.getCount()
                            || !InvManagerHelper.isValidStack(currentBlock))
                    && !isOffhand(OffhandItemMode.Block)) {
                swapItem(blockSlotIndex, bestBlock);
            }
            if ((float) InvManagerHelper.getBlockCountInInventory() > maxBlockSize.getValue().floatValue()) {
                throwItem(InvManagerHelper.getWorstBlock());
            }
        }

        if (switchSword.getValue()) {
            int slotIndex = swordSlot.getValue().intValue() - 1;
            ItemStack currentSword = InvManagerHelper.getInventoryStack(slotIndex);
            ItemStack bestSword = InvManagerHelper.getBestSword();
            ItemStack bestShapeAxe = InvManagerHelper.getBestShapeAxe();
            if (InvManagerHelper.getAxeDamage(bestShapeAxe) > InvManagerHelper.getSwordDamage(bestSword)) {
                bestSword = bestShapeAxe;
            }
            if (bestSword != null) {
                float currentDamage = InvManagerHelper.isSword(currentSword)
                        ? InvManagerHelper.getSwordDamage(currentSword)
                        : InvManagerHelper.getAxeDamage(currentSword);
                float bestWeaponDamage = InvManagerHelper.isSword(bestSword)
                        ? InvManagerHelper.getSwordDamage(bestSword)
                        : InvManagerHelper.getAxeDamage(bestSword);
                if (bestWeaponDamage > currentDamage) {
                    swapItem(slotIndex, bestSword);
                }
            }
        }

        if (switchPickaxe.getValue()) {
            int slotIndex = pickaxeSlot.getValue().intValue() - 1;
            ItemStack bestPickaxe = InvManagerHelper.getBestPickaxe();
            ItemStack currentPickaxe = InvManagerHelper.getInventoryStack(slotIndex);
            if (InvManagerHelper.isPickaxe(bestPickaxe)
                    && (InvManagerHelper.getToolScore(bestPickaxe) > InvManagerHelper.getToolScore(currentPickaxe)
                            || !InvManagerHelper.isPickaxe(currentPickaxe))) {
                swapItem(slotIndex, bestPickaxe);
            }
        }

        if (switchAxe.getValue()) {
            int slotIndex = axeSlot.getValue().intValue() - 1;
            ItemStack bestAxe = InvManagerHelper.getBestAxe();
            ItemStack currentAxe = InvManagerHelper.getInventoryStack(slotIndex);
            if (bestAxe != null && bestAxe.getItem() instanceof AxeItem
                    && (InvManagerHelper.getToolScore(bestAxe) > InvManagerHelper.getToolScore(currentAxe)
                            || !(currentAxe.getItem() instanceof AxeItem))) {
                swapItem(slotIndex, bestAxe);
            }
        }

        if (switchRod.getValue() && !isOffhand(OffhandItemMode.FishingRod)) {
            int slotIndex = rodSlot.getValue().intValue() - 1;
            ItemStack bestRod = InvManagerHelper.getFishingRod();
            ItemStack currentRod = InvManagerHelper.getInventoryStack(slotIndex);
            if (!(currentRod.getItem() instanceof FishingRodItem)) {
                swapItem(slotIndex, bestRod);
            }
        }

        if (switchBow.getValue()) {
            int slotIndex = bowSlot.getValue().intValue() - 1;
            ItemStack currentBow = InvManagerHelper.getInventoryStack(slotIndex);
            ItemStack bestBow;
            float bestScore;
            float currentScore;
            if (isBowPriority(BowPriorityMode.Crossbow)) {
                bestBow = InvManagerHelper.getBestCrossbow();
                bestScore = InvManagerHelper.getCrossbowScore(bestBow);
                currentScore = InvManagerHelper.getCrossbowScore(currentBow);
            } else if (isBowPriority(BowPriorityMode.PowerBow)) {
                bestBow = InvManagerHelper.getBestPowerBow();
                bestScore = InvManagerHelper.getPowerBowScore(bestBow);
                currentScore = InvManagerHelper.getPowerBowScore(currentBow);
            } else {
                bestBow = InvManagerHelper.getBestPunchBow();
                bestScore = InvManagerHelper.getPunchBowScore(bestBow);
                currentScore = InvManagerHelper.getPunchBowScore(currentBow);
            }
            if (bestBow == null) {
                bestBow = InvManagerHelper.getBestCrossbow();
                bestScore = InvManagerHelper.getCrossbowScore(bestBow);
                currentScore = InvManagerHelper.getCrossbowScore(currentBow);
            }
            if (bestBow == null) {
                bestBow = InvManagerHelper.getBestPowerBow();
                bestScore = InvManagerHelper.getPowerBowScore(bestBow);
                currentScore = InvManagerHelper.getPowerBowScore(currentBow);
            }
            if (bestBow == null) {
                bestBow = InvManagerHelper.getBestPunchBow();
                bestScore = InvManagerHelper.getPunchBowScore(bestBow);
                currentScore = InvManagerHelper.getPunchBowScore(currentBow);
            }
            if (bestBow != null && bestScore > currentScore) {
                swapItem(slotIndex, bestBow);
            }
            if ((float) InvManagerHelper.getItemCount(Items.ARROW) > maxArrowSize.getValue().floatValue()) {
                throwItem(InvManagerHelper.getWorstArrow());
            }
        }

        if (switchEnderPearl.getValue()) {
            swapItem(enderPearlSlot.getValue().intValue() - 1, Items.ENDER_PEARL);
        }
        if (switchWaterBucket.getValue()) {
            swapItem(waterBucketSlot.getValue().intValue() - 1, Items.WATER_BUCKET);
        }
        if (switchFireball.getValue()) {
            swapItem(fireballSlot.getValue().intValue() - 1, Items.FIRE_CHARGE);
        }

        if (keepProjectile.getValue()) {
            int projectileCount = InvManagerHelper.getItemCount(Items.EGG)
                    + InvManagerHelper.getItemCount(Items.SNOWBALL);
            if ((float) projectileCount > maxProjectileSize.getValue().floatValue()) {
                throwItem(InvManagerHelper.getWorstProjectile());
            }
            if (switchProjectile.getValue() && !isOffhand(OffhandItemMode.Projectile)) {
                int slotIndex = projectileSlot.getValue().intValue() - 1;
                if (InvManagerHelper.getItemCount(Items.EGG) > 0) {
                    swapItem(slotIndex, Items.EGG);
                } else if (InvManagerHelper.getItemCount(Items.SNOWBALL) > 0) {
                    swapItem(slotIndex, Items.SNOWBALL);
                }
            }
        }

        if (throwItems.getValue()) {
            List<Integer> slots = IntStream.range(0, InvManagerHelper.inventorySize())
                    .boxed().collect(Collectors.toList());
            Collections.shuffle(slots);
            for (Integer slotIdx : slots) {
                ItemStack stack = InvManagerHelper.getInventoryStack(slotIdx);
                if (!stack.isEmpty() && !isItemUseful(stack) && canExecuteInventoryAction()) {
                    if (throwItem(stack)) {
                        return;
                    }
                }
            }
        }

        if (actionState == ActionState.READY_TO_EXECUTE && !actionConsumed) {
            actionState = ActionState.IDLE;
        }
    }

    @EventTarget(EventPriority.HIGHEST)
    public void onSprintTick(TickEvent event) {
        if (mc != null && mc.player != null && actionState == ActionState.WAITING_FOR_SPRINT_STOP) {
            mc.player.setSprinting(false);
            // 1.20.1 keeps the old wasSprinting flag private; the sprint state itself
            // is cleared by setSprinting(false), so it is the observable equivalent.
            if (!mc.player.isSprinting()) {
                actionState = ActionState.READY_TO_EXECUTE;
            }
        }
    }

    private void swapOffHand(int slot) {
        if (slot < 9) {
            swap(slot + 36, 40);
        } else {
            swap(slot, 40);
        }
    }

    private boolean throwItem(ItemStack item) {
        if (InvManagerHelper.isItemValid(item) && canExecuteInventoryAction()) {
            int itemSlot = InvManagerHelper.getItemStackSlot(item);
            if (itemSlot != -1) {
                if (itemSlot < 9) {
                    return dropAll(itemSlot + 36);
                }
                return dropAll(itemSlot);
            }
        }
        return false;
    }

    private void swapItem(int targetSlot, ItemStack bestItem) {
        ItemStack currentSlot = InvManagerHelper.getInventoryStack(targetSlot);
        if (InvManagerHelper.isItemValid(currentSlot) && bestItem != currentSlot
                && canExecuteInventoryAction()) {
            int bestItemSlot = InvManagerHelper.getItemStackSlot(bestItem);
            if (bestItemSlot != -1) {
                if (bestItemSlot < 9) {
                    swap(bestItemSlot + 36, targetSlot);
                } else {
                    swap(bestItemSlot, targetSlot);
                }
            }
        }
    }

    private void swapItem(int targetSlot, Item item) {
        ItemStack currentSlot = InvManagerHelper.getInventoryStack(targetSlot);
        if (InvManagerHelper.isItemValid(currentSlot) && canExecuteInventoryAction()) {
            int bestItemSlot = InvManagerHelper.getItemSlot(item);
            if (bestItemSlot != -1) {
                ItemStack bestItemStack = InvManagerHelper.getInventoryStack(bestItemSlot);
                if (currentSlot.getItem() != item
                        || (currentSlot.getItem() == item && currentSlot.getCount() < bestItemStack.getCount())) {
                    if (bestItemSlot < 9) {
                        swap(bestItemSlot + 36, targetSlot);
                    } else {
                        swap(bestItemSlot, targetSlot);
                    }
                }
            }
        }
    }

    public boolean isSprintTransitionPending() {
        return modeIs(Mode.Silent) && actionState != ActionState.IDLE;
    }

    public boolean prepareInventoryAction() {
        if (!modeIs(Mode.Silent)) {
            return true;
        }
        if (actionState == ActionState.WAITING_FOR_SPRINT_STOP) {
            return false;
        }
        if (actionState == ActionState.READY_TO_EXECUTE) {
            return true;
        }
        if (mc != null && mc.player != null && mc.player.isSprinting()) {
            actionState = ActionState.WAITING_FOR_SPRINT_STOP;
            mc.player.setSprinting(false);
            return false;
        }
        return true;
    }

    private void completeInventoryAction() {
        lastActionTime = System.currentTimeMillis();
        delayMs = randomDelay(minDelay.getValue().intValue(), maxDelay.getValue().intValue());
        inventoryOpen = true;
        actionConsumed = true;
        actionState = modeIs(Mode.Silent)
                ? ActionState.WAITING_FOR_INVENTORY_CLOSE
                : ActionState.IDLE;
    }

    private boolean canExecuteInventoryAction() {
        return !actionConsumed && System.currentTimeMillis() - lastActionTime >= delayMs;
    }

    private void cancelPendingAction() {
        if (actionState != ActionState.IDLE && actionState != ActionState.WAITING_FOR_INVENTORY_CLOSE) {
            actionState = ActionState.IDLE;
        }
        // clickOffHand is part of the same action state machine: a cancel must roll it back
        // too, otherwise a paused container close leaves a stale pending click(45) that
        // fires with an empty cursor and loses/strands the offhand item.
        clickOffHand = false;
    }

    private static int randomDelay(int min, int max) {
        return min >= max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private boolean click(int slot) {
        if (!prepareInventoryAction()) {
            return false;
        }
        ClickSlotUtils.click(slot);
        completeInventoryAction();
        return true;
    }

    private boolean swap(int slot, int hotbarSlot) {
        if (!prepareInventoryAction()) {
            return false;
        }
        ClickSlotUtils.swap(slot, hotbarSlot);
        completeInventoryAction();
        return true;
    }

    private boolean shiftClick(int slot) {
        if (!prepareInventoryAction()) {
            return false;
        }
        ClickSlotUtils.shiftClick(slot);
        completeInventoryAction();
        return true;
    }

    private boolean dropAll(int slot) {
        if (!prepareInventoryAction()) {
            return false;
        }
        ClickSlotUtils.dropAll(slot);
        completeInventoryAction();
        return true;
    }
}
