package shit.zen.epsilon.modules.impl.combat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.misc.PacketUtil;

/**
 * Epsilon Auto Weapon ported to OpenZen / 1.20.1.
 *
 * <p>Epsilon's AttackEntityEvent is represented by the outgoing
 * {@link ServerboundInteractPacket} of action ATTACK; the target entity id is
 * read from that packet. Hotbar changes use {@link ServerboundSetCarriedItemPacket}
 * because 1.20.1 has no Inventory#setSelectedSlot. Mace and its three enchantments
 * do not exist in 1.20.1, so those settings and score terms are absent.
 */
public class EpsilonAutoWeapon extends Module {

    public static EpsilonAutoWeapon INSTANCE;

    private static final Field INTERACT_ENTITY_ID = locateInteractEntityId();
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private final BooleanSetting pauseOnEat = new BooleanSetting("Pause On Eat", true);
    private final ModeSetting mode = new ModeSetting("Mode", "Simple", "Smart").withDefault("Simple");
    private final NumberSetting targetSlot = new NumberSetting(
            "Target Slot", 1, 1, 9, 1, () -> mode.is("Simple"));
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", true);
    private final NumberSetting swapBackDelay = new NumberSetting("Swap Back Delay", 200, 0, 500, 10);

    private final BooleanSetting smartDurability = new BooleanSetting(
            "Smart Durability Saver", false, () -> mode.is("Smart"));
    private final BooleanSetting smartShieldBreak = new BooleanSetting(
            "Smart Shield Breaker", true, () -> mode.is("Smart"));
    private final BooleanSetting swordSwapping = new BooleanSetting(
            "Sword Swapping", true, () -> mode.is("Smart"));
    private final BooleanSetting otherSwapping = new BooleanSetting(
            "Other Swapping", true, () -> mode.is("Smart"));

    private final BooleanSetting enchantFireAspect = new BooleanSetting(
            "Fire Aspect", true, () -> mode.is("Smart") && swordSwapping.getValue());
    private final BooleanSetting enchantLooting = new BooleanSetting(
            "Looting", true, () -> mode.is("Smart") && swordSwapping.getValue());
    private final BooleanSetting enchantSharpness = new BooleanSetting(
            "Sharpness", true, () -> mode.is("Smart") && swordSwapping.getValue());
    private final BooleanSetting enchantSmite = new BooleanSetting(
            "Smite", true, () -> mode.is("Smart") && swordSwapping.getValue());
    private final BooleanSetting enchantBaneOfArthropods = new BooleanSetting(
            "Bane of Arthropods", true, () -> mode.is("Smart") && swordSwapping.getValue());
    private final BooleanSetting enchantSweepingEdge = new BooleanSetting(
            "Sweeping Edge", true, () -> mode.is("Smart") && swordSwapping.getValue());

    private final BooleanSetting enchantImpaling = new BooleanSetting(
            "Impaling", true, () -> mode.is("Smart") && otherSwapping.getValue());

    private final BooleanSetting onlyOnWeapon = new BooleanSetting(
            "Only On Weapon", false, () -> mode.is("Smart"));
    private final BooleanSetting sword = new BooleanSetting(
            "Sword", true, () -> mode.is("Smart") && onlyOnWeapon.getValue());
    private final BooleanSetting axe = new BooleanSetting(
            "Axe", true, () -> mode.is("Smart") && onlyOnWeapon.getValue());
    private final BooleanSetting pickaxe = new BooleanSetting(
            "Pickaxe", true, () -> mode.is("Smart") && onlyOnWeapon.getValue());
    private final BooleanSetting shovel = new BooleanSetting(
            "Shovel", true, () -> mode.is("Smart") && onlyOnWeapon.getValue());
    private final BooleanSetting hoe = new BooleanSetting(
            "Hoe", true, () -> mode.is("Smart") && onlyOnWeapon.getValue());
    private final BooleanSetting trident = new BooleanSetting(
            "Trident", true, () -> mode.is("Smart") && onlyOnWeapon.getValue());

    private final Timer backTimer = new Timer();
    private boolean awaitingBack;
    private int savedSlot = -1;
    /** Player that owned the pending swap; a different instance means the state is stale. */
    private LocalPlayer swapPlayer;
    private boolean attackAction;

    private final ServerboundInteractPacket.Handler attackListener = new ServerboundInteractPacket.Handler() {
        @Override
        public void onInteraction(InteractionHand hand) {
        }

        @Override
        public void onInteraction(InteractionHand hand, Vec3 pos) {
        }

        @Override
        public void onAttack() {
            attackAction = true;
        }
    };

    public EpsilonAutoWeapon() {
        super("Auto Weapon", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (awaitingBack && savedSlot >= 0 && savedSlot <= 8
                && mc.player != null && mc.player == swapPlayer) {
            mc.player.getInventory().selected = savedSlot;
            PacketUtil.sendQueued(new ServerboundSetCarriedItemPacket(savedSlot));
        }
        resetPendingState();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        resetPendingState();
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        resetPendingState();
    }

    private void resetPendingState() {
        awaitingBack = false;
        savedSlot = -1;
        swapPlayer = null;
        backTimer.reset();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.isCancelled() || event.isIncoming()) return;
        if (mc.player == null || mc.level == null) return;
        if (EpsilonElytraCombat.INSTANCE != null && EpsilonElytraCombat.INSTANCE.isControllingCombat()) return;

        Packet<?> packet = event.getPacket();
        if (!(packet instanceof ServerboundInteractPacket interact)) return;
        if (!isAttack(interact)) return;
        if (pauseOnEat.getValue() && isEating()) return;
        if (!canSwapByWeapon()) return;

        performSwap(attackTarget(interact));
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (!awaitingBack) return;
        if (mc.player == null || mc.level == null || mc.player != swapPlayer) {
            resetPendingState();
            return;
        }
        if (!backTimer.hasPassedOrEqual(swapBackDelay.getValue().longValue())) return;

        if (savedSlot >= 0 && savedSlot <= 8 && savedSlot != mc.player.getInventory().selected) {
            mc.player.getInventory().selected = savedSlot;
            PacketUtil.sendQueued(new ServerboundSetCarriedItemPacket(savedSlot));
        }
        resetPendingState();
    }

    private boolean isAttack(ServerboundInteractPacket packet) {
        attackAction = false;
        packet.dispatch(attackListener);
        return attackAction;
    }

    private Entity attackTarget(ServerboundInteractPacket packet) {
        try {
            return mc.level.getEntity(INTERACT_ENTITY_ID.getInt(packet));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read attack target entity id", e);
        }
    }

    private void performSwap(Entity target) {
        if (awaitingBack) return;

        int slotIndex;
        if (mode.is("Simple")) {
            slotIndex = targetSlot.getValue().intValue() - 1;
        } else {
            slotIndex = getSmartSlot(target);
        }

        if (slotIndex < 0 || slotIndex > 8) return;

        int currentSlot = mc.player.getInventory().selected;
        if (slotIndex == currentSlot) return;

        savedSlot = swapBack.getValue() ? currentSlot : -1;
        swapPlayer = swapBack.getValue() ? mc.player : null;
        mc.player.getInventory().selected = slotIndex;
        PacketUtil.sendQueued(new ServerboundSetCarriedItemPacket(slotIndex));
        awaitingBack = swapBack.getValue();
        backTimer.reset();
    }

    private boolean isEating() {
        return mc.player.isUsingItem()
                && (mc.player.getMainHandItem().isEdible() || mc.player.getOffhandItem().isEdible());
    }

    private boolean canSwapByWeapon() {
        if (!onlyOnWeapon.getValue()) return true;
        ItemStack item = mc.player.getMainHandItem();
        return (sword.getValue() && item.is(ItemTags.SWORDS))
                || (axe.getValue() && item.is(ItemTags.AXES))
                || (pickaxe.getValue() && item.is(ItemTags.PICKAXES))
                || (shovel.getValue() && item.is(ItemTags.SHOVELS))
                || (hoe.getValue() && item.is(ItemTags.HOES))
                || (trident.getValue() && item.getItem() instanceof TridentItem);
    }

    private int getSmartSlot(Entity target) {
        ItemStack currentStack = mc.player.getMainHandItem();

        if (target instanceof LivingEntity living && smartShieldBreak.getValue() && living.isBlocking()) {
            if (currentStack.getItem() instanceof AxeItem) return -1;
            int axeSlot = findAxeSlot();
            if (axeSlot != -1) return axeSlot;
        }

        boolean durability = smartDurability.getValue();
        boolean isLiving = target instanceof LivingEntity;
        boolean isPlayer = target instanceof Player;
        boolean isOnFire = target != null && target.isOnFire();
        boolean isUndead = isLiving && ((LivingEntity) target).getMobType() == MobType.UNDEAD;
        boolean isArthropod = isLiving && ((LivingEntity) target).getMobType() == MobType.ARTHROPOD;
        boolean isAquatic = isLiving && ((LivingEntity) target).getMobType() == MobType.WATER;
        boolean hasFireResistance = isLiving && (((LivingEntity) target).hasEffect(MobEffects.FIRE_RESISTANCE)
                || hasFireProtectionArmor((LivingEntity) target));
        double armor = isLiving ? ((LivingEntity) target).getAttributeValue(Attributes.ARMOR) : 0.0;
        float health = isLiving ? ((LivingEntity) target).getHealth() : 0.0f;

        int bestSlot = -1;
        double bestScore = getItemScore(currentStack, durability, isLiving, isPlayer, isOnFire,
                hasFireResistance, isUndead, isArthropod, isAquatic, armor, health);

        for (int i = 0; i < 9; i++) {
            if (i == mc.player.getInventory().selected) continue;

            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.isEmpty() && !durability) continue;

            double score = getItemScore(stack, durability, isLiving, isPlayer, isOnFire,
                    hasFireResistance, isUndead, isArthropod, isAquatic, armor, health);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }

        return bestSlot;
    }

    private int findAxeSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() instanceof AxeItem) return i;
        }
        return -1;
    }

    private double getItemScore(ItemStack stack, boolean durability, boolean isLiving, boolean isPlayer,
                                boolean isOnFire, boolean hasFireResistance, boolean isUndead,
                                boolean isArthropod, boolean isAquatic, double armor, float health) {
        double score = 0.0;
        if (durability) {
            score += getDurabilityScore(stack);
        }
        if (stack.isEmpty()) return score;

        score += getCombatScore(stack, isLiving, isPlayer, isOnFire, hasFireResistance,
                isUndead, isArthropod, isAquatic, armor, health);
        return score;
    }

    private double getDurabilityScore(ItemStack stack) {
        if (!stack.isDamageableItem()) return 4.0;

        int unbreaking = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.UNBREAKING, stack);
        if (unbreaking > 0) return unbreaking * 0.05;
        return 0.0;
    }

    private double getCombatScore(ItemStack stack, boolean isLiving, boolean isPlayer, boolean isOnFire,
                                  boolean hasFireResistance, boolean isUndead, boolean isArthropod,
                                  boolean isAquatic, double armor, float health) {
        double score = 0.0;
        if (swordSwapping.getValue()) {
            score += getFireAspectScore(stack, isOnFire, hasFireResistance);
            score += getLootingScore(stack, isPlayer, isLiving, isOnFire, health);
            score += getSharpnessScore(stack, isOnFire);
            score += getSmiteScore(stack, isUndead, isOnFire);
            score += getBaneOfArthropodsScore(stack, isArthropod, isOnFire);
            score += getSweepingEdgeScore(stack);
        }
        if (otherSwapping.getValue()) {
            score += getImpalingScore(stack, isAquatic);
        }
        return score;
    }

    private double getFireAspectScore(ItemStack stack, boolean isOnFire, boolean hasFireResistance) {
        if (!enchantFireAspect.getValue() || isOnFire || hasFireResistance) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.FIRE_ASPECT, stack);
        return level > 0 ? 30.0 : 0.0;
    }

    private double getLootingScore(ItemStack stack, boolean isPlayer, boolean isLiving,
                                   boolean isOnFire, float health) {
        if (!enchantLooting.getValue() || isPlayer) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.MOB_LOOTING, stack);
        if (level > 0) {
            boolean execute = (isLiving && health < 20.0f) || isOnFire;
            return level * (execute ? 10.0 : 5.0);
        }
        return 0.0;
    }

    private double getSharpnessScore(ItemStack stack, boolean isOnFire) {
        if (!enchantSharpness.getValue()) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SHARPNESS, stack);
        if (level > 0) {
            double baseScore = (1.0 + 0.5 * (level - 1)) * 3.0;
            return isOnFire ? baseScore * 1.5 : baseScore;
        }
        return 0.0;
    }

    private double getSmiteScore(ItemStack stack, boolean isUndead, boolean isOnFire) {
        if (!enchantSmite.getValue() || !isUndead) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SMITE, stack);
        if (level > 0) {
            double baseScore = level * 5.0;
            return isOnFire ? baseScore * 1.5 : baseScore;
        }
        return 0.0;
    }

    private double getBaneOfArthropodsScore(ItemStack stack, boolean isArthropod, boolean isOnFire) {
        if (!enchantBaneOfArthropods.getValue() || !isArthropod) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BANE_OF_ARTHROPODS, stack);
        if (level > 0) {
            double baseScore = level * 5.0;
            return isOnFire ? baseScore * 1.5 : baseScore;
        }
        return 0.0;
    }

    private double getSweepingEdgeScore(ItemStack stack) {
        if (!enchantSweepingEdge.getValue()) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.SWEEPING_EDGE, stack);
        return level > 0 ? level * 3.0 : 0.0;
    }

    private double getImpalingScore(ItemStack stack, boolean isAquatic) {
        if (!enchantImpaling.getValue() || !isAquatic) return 0.0;
        int level = EnchantmentHelper.getItemEnchantmentLevel(Enchantments.IMPALING, stack);
        return level > 0 ? level * 5.0 : 0.0;
    }

    private boolean hasFireProtectionArmor(LivingEntity entity) {
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack stack = entity.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            if (EnchantmentHelper.getItemEnchantmentLevel(Enchantments.FIRE_PROTECTION, stack) > 0) {
                return true;
            }
        }
        return false;
    }

    private static Field locateInteractEntityId() {
        for (Field field : ServerboundInteractPacket.class.getDeclaredFields()) {
            if (field.getType() == int.class && !Modifier.isStatic(field.getModifiers())) {
                field.setAccessible(true);
                return field;
            }
        }
        throw new IllegalStateException("ServerboundInteractPacket entity id field not found");
    }
}
