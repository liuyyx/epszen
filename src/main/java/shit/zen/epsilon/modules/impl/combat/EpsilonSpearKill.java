package shit.zen.epsilon.modules.impl.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.RotationUtil;
import shit.zen.utils.rotation.Rotation;

/**
 * Epsilon Spear Kill ported to OpenZen / Minecraft 1.20.1.
 *
 * 1.20.1 has no dedicated spear items, but it does have the SPEAR use
 * animation (the trident). Spear-like items are therefore detected through
 * the use animation instead of hard-coded item constants, and the per-tier
 * charge time is derived from the item's registry name so mod-added spears
 * keep their Epsilon charge behaviour.
 */
public class EpsilonSpearKill extends Module {

    public static EpsilonSpearKill INSTANCE;

    private final ModeSetting lungeMode = new ModeSetting("Lunge Mode", "DirectionBased", "Above")
            .withDefault("DirectionBased");
    private final NumberSetting maxRange = new NumberSetting("Max Range", 6.0, 1.0, 16.0, 0.1);
    private final NumberSetting lungeStrength = new NumberSetting("Lunge Strength", 3.7, 0.5, 15.0, 0.1);
    private final NumberSetting aboveHeight = new NumberSetting("Above Height", 10.0, 3.0, 30.0, 0.1,
            () -> lungeMode.is("Above"));
    private final NumberSetting aboveHeightDistance = new NumberSetting("Above Height Distance", 3.0, 1.0, 10.0, 0.1,
            () -> lungeMode.is("Above"));
    private final NumberSetting stopDistance = new NumberSetting("Stop Distance", 0.6, 0.0, 10.0, 0.1);
    private final NumberSetting chargeTimeModifier = new NumberSetting("Charge Time", 100, 0, 100, 1);
    private final BooleanSetting stopOnTarget = new BooleanSetting("Stop On Target", true);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", true);
    private final BooleanSetting rotate = new BooleanSetting("Rotate", true);
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false);
    private final BooleanSetting animals = new BooleanSetting("Animals", false);
    private final BooleanSetting villagers = new BooleanSetting("Villagers", false);
    private final BooleanSetting invisible = new BooleanSetting("Invisible", true);

    public LivingEntity killtarget;
    private boolean currentlyCharging;
    private Vec3 aboveTargetPos;
    private boolean firstPhase;

    public EpsilonSpearKill() {
        super("Spear Kill", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        resetState();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        resetState();
        super.onDisable();
    }

    private void resetState() {
        killtarget = null;
        currentlyCharging = false;
        aboveTargetPos = null;
        firstPhase = false;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (EpsilonElytraCombat.INSTANCE != null && EpsilonElytraCombat.INSTANCE.isControllingCombat()) {
            return;
        }
        if (mc.player == null || mc.level == null) {
            return;
        }

        updateTarget();

        currentlyCharging = isUsingSpear();

        if (currentlyCharging) {
            if (killtarget == null) {
                updateTarget();
            }
            if (killtarget != null && !killtarget.isAlive()) {
                if (stopOnTarget.getValue()) {
                    mc.player.setDeltaMovement(Vec3.ZERO);
                    mc.player.setSprinting(false);
                }
                killtarget = null;
                firstPhase = false;
                aboveTargetPos = null;
            }
            if (killtarget != null) {
                lunge();
            }
        } else {
            killtarget = null;
            firstPhase = false;
            aboveTargetPos = null;
        }
    }

    private void updateTarget() {
        if (killtarget != null && !killtarget.isAlive()) {
            killtarget = null;
        }

        if (killtarget == null || autoSwitch.getValue()) {
            killtarget = acquireTarget();
        }
    }

    /** Nearest valid target, matching Epsilon's distance-sorted TargetManager request. */
    private LivingEntity acquireTarget() {
        double range = maxRange.getValue().doubleValue();
        AABB searchBox = mc.player.getBoundingBox().inflate(range);
        List<LivingEntity> candidates = new ArrayList<>();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof LivingEntity living && isValidTarget(living, range)) {
                candidates.add(living);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        candidates.sort(Comparator.comparingDouble(this::eyeToBoxDistance));
        return candidates.get(0);
    }

    private boolean isValidTarget(LivingEntity entity, double range) {
        if (entity == mc.player || !entity.isAlive() || entity.isDeadOrDying() || entity.isSpectator()) {
            return false;
        }
        EpsilonAntiBot portedBot = EpsilonAntiBot.INSTANCE;
        if (portedBot != null && portedBot.isBot(entity)) {
            return false;
        }
        if (eyeToBoxDistance(entity) > range) {
            return false;
        }
        if (entity instanceof Player player) {
            return players.getValue()
                    && (EpsilonClientSetting.INSTANCE == null || !EpsilonClientSetting.INSTANCE.isFriendly(player))
                    && (!entity.isInvisible() || invisible.getValue());
        }
        if (entity instanceof Villager) {
            return villagers.getValue();
        }
        if (entity instanceof Monster) {
            return mobs.getValue();
        }
        return entity instanceof Animal && animals.getValue();
    }

    private double eyeToBoxDistance(LivingEntity entity) {
        Vec3 eye = mc.player.getEyePosition();
        return RotationUtil.closestPoint(eye, entity.getBoundingBox()).distanceTo(eye);
    }

    /**
     * The SPEAR use animation is the 1.20.1 equivalent of Epsilon's spear item
     * checks; in vanilla it matches a charged trident, and on modded servers it
     * also matches any item that uses the same animation.
     */
    private boolean isUsingSpear() {
        ItemStack stack = mc.player.getUseItem();
        return !stack.isEmpty() && stack.getUseAnimation() == UseAnim.SPEAR;
    }

    private int getReadyTicks(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        int value;
        if (path.contains("wooden_spear")) value = 14;
        else if (path.contains("stone_spear") || path.contains("golden_spear")) value = 13;
        else if (path.contains("copper_spear")) value = 12;
        else if (path.contains("iron_spear")) value = 11;
        else if (path.contains("diamond_spear")) value = 9;
        else if (path.contains("netherite_spear")) value = 7;
        else value = 10;

        return Math.round(value * (chargeTimeModifier.getValue().intValue() / 100.0f));
    }

    private void lunge() {
        if (killtarget == null) {
            return;
        }

        int readyTicks = getReadyTicks(mc.player.getUseItem());

        if (rotate.getValue()) {
            rotateToTarget(killtarget);
        }

        int useTime = mc.player.getTicksUsingItem();
        if (useTime > readyTicks) {
            AABB playerBox = mc.player.getBoundingBox().inflate(stopDistance.getValue().doubleValue());
            AABB targetBox = killtarget.getBoundingBox();
            boolean atTarget = playerBox.intersects(targetBox);

            if (atTarget) {
                if (stopOnTarget.getValue()) {
                    killtarget = null;
                    mc.player.setDeltaMovement(Vec3.ZERO);
                    mc.player.setSprinting(false);
                }
                firstPhase = false;
                aboveTargetPos = null;
                return;
            }

            double lungeSpeed = lungeStrength.getValue().doubleValue();
            Vec3 viewDir;

            if (lungeMode.is("Above")) {
                if (!firstPhase || aboveTargetPos == null) {
                    Vec3 targetCenter = killtarget.getBoundingBox().getCenter();
                    aboveTargetPos = new Vec3(targetCenter.x, targetCenter.y + aboveHeight.getValue().doubleValue(), targetCenter.z);
                    firstPhase = true;
                }

                Vec3 playerPos = mc.player.position();
                double distToAbove = playerPos.distanceTo(aboveTargetPos);

                if (distToAbove < aboveHeightDistance.getValue().doubleValue()) {
                    viewDir = killtarget.getBoundingBox().getCenter().subtract(playerPos).normalize();
                    firstPhase = false;
                } else {
                    viewDir = aboveTargetPos.subtract(playerPos).normalize();
                }
            } else {
                viewDir = killtarget.getBoundingBox().getCenter().subtract(mc.player.position()).normalize();
            }

            mc.player.setSprinting(true);
            mc.player.setDeltaMovement(viewDir.x * lungeSpeed, viewDir.y * lungeSpeed, viewDir.z * lungeSpeed);
        }
    }

    private void rotateToTarget(LivingEntity target) {
        Rotation rotations = RotationUtil.entityRotation(target);
        if (rotations == null) {
            return;
        }
        mc.player.setYRot(rotations.getYaw());
        mc.player.setYHeadRot(rotations.getYaw());
        mc.player.setXRot(rotations.getPitch());
    }
}
