package shit.zen.epsilon.modules.impl.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.epsilon.modules.impl.combat.EpsilonAntiBot;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon Multi Aura, rewritten against the OpenZen / Minecraft 1.20.1 APIs.
 *
 * <p>PlayerTickEvent.Pre becomes TickEvent. Epsilon's TargetRequest-based
 * TargetManager.acquireTargets() has no 1.20.1 counterpart; the equivalent
 * range/FOV/category filtering is performed here against the level entities,
 * including the shared-target preference and the 64-target cap.</p>
 */
public class EpsilonMultiAura extends Module {

    public static EpsilonMultiAura INSTANCE;

    private final NumberSetting range = new NumberSetting("Range", 5.0, 1.0, 6.0, 0.05);
    private final NumberSetting minCPS = new NumberSetting("Min CPS", 10, 1, 20, 1);
    private final NumberSetting maxCPS = new NumberSetting("Max CPS", 12, 1, 20, 1);
    private final NumberSetting fov = new NumberSetting("FOV", 360, 30, 360, 10);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true);
    private final BooleanSetting pauseOnContainers = new BooleanSetting("Pause On Containers", false);

    private final BooleanSetting targetPlayer = new BooleanSetting("Player", true);
    private final BooleanSetting targetMob = new BooleanSetting("Mob", true);
    private final BooleanSetting targetAnimal = new BooleanSetting("Animal", true);
    private final BooleanSetting targetVillager = new BooleanSetting("Villager", false);
    private final BooleanSetting targetAmbient = new BooleanSetting("Ambient", false);
    private final BooleanSetting targetWater = new BooleanSetting("Water", false);
    private final BooleanSetting targetOthers = new BooleanSetting("Others", false);
    private final BooleanSetting targetInvisible = new BooleanSetting("Invisible", true);

    private static final int MAX_TARGETS = 64;

    private double attacks;
    private LivingEntity sharedTarget;

    public EpsilonMultiAura() {
        super("Multi Aura", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        attacks = 0.0;
        sharedTarget = null;
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) return;
        if (pauseOnContainers.getValue() && mc.screen != null) return;
        if (mc.player.isUsingItem() || mc.player.isBlocking()) return;

        double min = minCPS.getValue().doubleValue();
        double max = maxCPS.getValue().doubleValue();
        double cps = min >= max ? min : ThreadLocalRandom.current().nextDouble(min, Math.nextUp(max));
        attacks += cps / 20.0;
        if (attacks < 1.0) return;

        List<LivingEntity> targets = acquireTargets(range.getValue().doubleValue(), fov.getValue().floatValue());
        if (targets.isEmpty()) return;

        while (attacks >= 1.0) {
            for (LivingEntity target : targets) {
                mc.gameMode.attack(mc.player, target);
            }
            attacks -= 1.0;
        }

        if (swingHand.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        }
    }

    private List<LivingEntity> acquireTargets(double maxRange, float maxFov) {
        Vec3 eye = mc.player.getEyePosition();
        List<LivingEntity> candidates = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || living instanceof ArmorStand || living == mc.player) {
                continue;
            }
            if (isValidTarget(living, eye, maxRange, maxFov)) {
                candidates.add(living);
            }
        }
        candidates.sort(Comparator.comparingDouble(entity -> eyeToBoxDistance(eye, entity)));

        if (sharedTarget != null && !sharedTarget.isAlive()) {
            sharedTarget = null;
        }
        if (sharedTarget != null && isValidTarget(sharedTarget, eye, maxRange, maxFov)
                && candidates.remove(sharedTarget)) {
            candidates.add(0, sharedTarget);
        } else if (sharedTarget == null && !candidates.isEmpty()) {
            sharedTarget = candidates.get(0);
        }

        if (candidates.size() > MAX_TARGETS) {
            return new ArrayList<>(candidates.subList(0, MAX_TARGETS));
        }
        return candidates;
    }

    private boolean isValidTarget(LivingEntity entity, Vec3 eye, double maxRange, float maxFov) {
        if (!entity.isAlive() || entity.isDeadOrDying()) return false;
        if (EpsilonAntiBot.INSTANCE != null && EpsilonAntiBot.INSTANCE.isBot(entity)) return false;
        if (eyeToBoxDistance(eye, entity) > maxRange) return false;
        if (maxFov < 360.0F && !isInFov(entity, eye, maxFov)) return false;

        if (entity instanceof Player player) {
            if (EpsilonClientSetting.INSTANCE != null && EpsilonClientSetting.INSTANCE.isFriendly(player)) return false;
            if (!targetPlayer.getValue()) return false;
            return !entity.isInvisible() || targetInvisible.getValue();
        }
        if (entity instanceof Villager) {
            return targetVillager.getValue();
        }
        if (entity instanceof Monster) {
            return targetMob.getValue();
        }
        if (entity instanceof Animal) {
            return targetAnimal.getValue();
        }
        MobCategory category = entity.getType().getCategory();
        return switch (category) {
            case AMBIENT, WATER_AMBIENT -> targetAmbient.getValue();
            case WATER_CREATURE, AXOLOTLS, UNDERGROUND_WATER_CREATURE -> targetWater.getValue();
            default -> targetOthers.getValue();
        };
    }

    private boolean isInFov(LivingEntity entity, Vec3 eye, float maxFov) {
        Vec3 target = entity.position().add(0.0, entity.getBbHeight() / 2.0, 0.0);
        float yaw = (float) Math.toDegrees(-Math.atan2(target.x - eye.x, target.z - eye.z));
        return Math.abs(Mth.wrapDegrees(yaw - mc.player.getYRot())) <= maxFov / 2.0F;
    }

    /** Distance from the player's eye to the closest point on the entity's bounding box. */
    private double eyeToBoxDistance(Vec3 eye, LivingEntity entity) {
        var box = entity.getBoundingBox();
        double dx = Math.max(box.minX - eye.x, Math.max(0.0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0.0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0.0, eye.z - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
