package shit.zen.epsilon.modules.impl.combat;

import java.util.List;

import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.RayTraceUtil;
import shit.zen.utils.game.RotationUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Silent Aim, rewritten against the OpenZen / Minecraft 1.20.1 APIs.
 *
 * OpenZen has no SwingHandEvent or TargetManager. A left-click swing is
 * observed through the outgoing ServerboundSwingPacket (PacketEvent), and the
 * target is acquired directly from the level using the module's settings.
 * Rotations are applied via RotationHandler.setTargetRotation and forced on
 * the post-motion event so the redirected yaw/pitch reaches the server packet.
 */
public class EpsilonSilentAim extends Module {

    public static EpsilonSilentAim INSTANCE;

    private final BooleanSetting weaponOnly = new BooleanSetting("Weapon Only", false);
    private final BooleanSetting player = new BooleanSetting("Player", true);
    private final BooleanSetting mob = new BooleanSetting("Mob", false);
    private final BooleanSetting animal = new BooleanSetting("Animal", false);
    private final BooleanSetting villagers = new BooleanSetting("Villagers", false);
    private final BooleanSetting invisible = new BooleanSetting("Invisible", false);
    private final NumberSetting range = new NumberSetting("Range", 3.0, 1.0, 6.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", 360, 10, 360, 1);

    private boolean redirecting;
    private LivingEntity target;
    /** The exact Rotation instance handed to RotationHandler, used to check ownership before clearing. */
    private Rotation submittedRotation;

    public EpsilonSilentAim() {
        super("Silent Aim", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        clearRedirect();
    }

    /** Ends the current one-click-one-attempt redirect and releases only our own rotation. */
    private void clearRedirect() {
        redirecting = false;
        target = null;
        if (submittedRotation != null && RotationHandler.targetRotation == submittedRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        submittedRotation = null;
    }

    /** Swing-hand interception: the swing packet is the 1.20.1 equivalent of Epsilon's SwingHandEvent. */
    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.isIncoming() || !(event.getPacket() instanceof ServerboundSwingPacket swing)) return;
        if (swing.getHand() != InteractionHand.MAIN_HAND) return;
        if (redirecting) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        if (weaponOnly.getValue() && !isWeapon(mc.player.getMainHandItem())) return;

        HitResult hitResult = mc.hitResult;
        if (hitResult == null || hitResult.getType() != HitResult.Type.MISS) return;

        LivingEntity acquired = acquireTarget();
        if (acquired == null) return;

        event.setCancelled(true);
        target = acquired;
        redirecting = true;
    }

    /**
     * Applies the silent rotation before RotationHandler writes it into the
     * movement packet, then verifies the raycast and attacks when it lands.
     */
    @EventTarget(0)
    public void onMotion(MotionEvent event) {
        if (!event.isPost()) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (!redirecting) return;

        if (target == null || !target.isAlive() || target.isDeadOrDying()
                || eyeToBoxDistance(target) > range.getValue().doubleValue()) {
            clearRedirect();
            return;
        }

        Rotation rotation = RotationUtil.exactRotation(mc.player.getEyePosition(), target.getEyePosition());
        RotationHandler.setTargetRotation(rotation);
        RotationHandler.isRotating = true;
        submittedRotation = rotation;

        HitResult hitResult = RayTraceUtil.rayTraceForEntity(
                rotation, range.getValue().doubleValue(), 0.1F, mc.player, target, false);
        if (hitResult != null && hitResult.getType() == HitResult.Type.ENTITY
                && ((EntityHitResult) hitResult).getEntity() == target) {
            mc.gameMode.attack(mc.player, target);
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
        // One click is one attempt: a ray miss must not leave the redirect armed.
        clearRedirect();
    }

    private LivingEntity acquireTarget() {
        double maxRange = range.getValue().doubleValue();
        AABB searchBox = mc.player.getBoundingBox().inflate(maxRange);
        List<LivingEntity> candidates = mc.level.getEntitiesOfClass(LivingEntity.class, searchBox,
                candidate -> isValidTarget(candidate, maxRange));

        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity candidate : candidates) {
            double distance = eyeToBoxDistance(candidate);
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    private boolean isValidTarget(LivingEntity entity, double maxRange) {
        if (entity == mc.player || !entity.isAlive() || entity.isDeadOrDying()) return false;
        if (entity.isSpectator() || (entity.isInvisible() && !invisible.getValue())) return false;
        if (EpsilonAntiBot.INSTANCE != null && EpsilonAntiBot.INSTANCE.isBot(entity)) return false;
        if (entity instanceof Player candidate && EpsilonClientSetting.INSTANCE != null
                && EpsilonClientSetting.INSTANCE.isFriendly(candidate)) return false;

        boolean isPlayer = entity instanceof Player;
        boolean isVillager = entity instanceof Villager;
        boolean isMonster = entity instanceof Monster;
        boolean isAnimal = entity instanceof Animal;
        if (!isPlayer && !isVillager && !isMonster && !isAnimal) return false;

        if (isPlayer && !player.getValue()) return false;
        if (isVillager && !villagers.getValue()) return false;
        if (isMonster && !mob.getValue()) return false;
        if (isAnimal && !animal.getValue()) return false;
        if (eyeToBoxDistance(entity) > maxRange) return false;
        return isInFov(entity);
    }

    private boolean isInFov(LivingEntity entity) {
        Vec3 delta = entity.getEyePosition().subtract(mc.player.getEyePosition());
        float yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0F);
        return Math.abs(Mth.wrapDegrees(yaw - mc.player.getYRot())) <= fov.getValue().floatValue() / 2.0F;
    }

    /** Distance from the player's eye to the nearest point of the entity's bounding box. */
    private double eyeToBoxDistance(LivingEntity entity) {
        Vec3 eye = mc.player.getEyePosition();
        AABB box = entity.getBoundingBox();
        double dx = Math.max(box.minX - eye.x, Math.max(0.0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0.0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0.0, eye.z - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * 1.20.1 has no DataComponents.WEAPON component; an attack-damage modifier
     * is the equivalent way to tell a weapon from a non-weapon item.
     */
    private static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getAttributeModifiers(EquipmentSlot.MAINHAND).containsKey(Attributes.ATTACK_DAMAGE);
    }
}
