package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Squid;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.rotation.Rotation;

/**
 * Epsilon Mace Aura, rewritten against the OpenZen / Minecraft 1.20.1 APIs.
 *
 * <p>PlayerTickEvent.Pre becomes TickEvent. TargetRequest-based acquisition,
 * managed rotations and the VClip move-packet sequence are all expressible on
 * 1.20.1 and are implemented here. Note that 1.20.1 has neither a Mace item nor
 * its enchantments, so the source module's hotbar/inventory mace swap and the
 * server-side smash damage bonus have no counterpart; the packet exploit runs
 * with the currently held item.</p>
 */
public class EpsilonMaceAura extends Module {

    public static EpsilonMaceAura INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode", "Normal", "Mace").withDefault("Mace");
    private final NumberSetting range = new NumberSetting("Range", 3.0, 1.0, 6.0, 0.1);
    private final NumberSetting moveDistance = new NumberSetting("Move Distance", 8.0, 1.0, 20.0, 0.1);
    private final BooleanSetting paperServer = new BooleanSetting("Paper Server", true);
    private final NumberSetting vclip = new NumberSetting("VClip", 10.0, 1.0, 512.0, 1.0);
    private final BooleanSetting damageOverride = new BooleanSetting("Damage VClip", true);
    private final NumberSetting overrideVClip = new NumberSetting("Override VClip", 30.0, 1.0, 512.0, 1.0);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", false);
    private final BooleanSetting cooldown = new BooleanSetting("Cooldown", true);
    private final NumberSetting cooldownBase = new NumberSetting("Cooldown Base", 0.75, 0.1, 1.0, 0.05,
            () -> this.cooldown.getValue());
    private final NumberSetting attackDelay = new NumberSetting("Attack Delay", 50.0, 1.0, 2000.0, 1.0,
            () -> !this.cooldown.getValue());
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting animals = new BooleanSetting("Animals", false);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false);
    private final BooleanSetting villagers = new BooleanSetting("Villagers", false);

    public LivingEntity target;
    private final Timer attackTimer = new Timer();

    public EpsilonMaceAura() {
        super("Mace Aura", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.target = null;
        this.attackTimer.reset();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.target = null;
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (EpsilonElytraCombat.INSTANCE != null && EpsilonElytraCombat.INSTANCE.isControllingCombat()) {
            return;
        }

        this.target = acquireTarget(this.range.getValue().doubleValue());
        if (this.target == null) {
            return;
        }

        Rot2f rotation = RotationUtils.getRotationsToEntity(this.target);
        RotationManager.INSTANCE.setTargetRotation(new Rotation(rotation.getYaw(), rotation.getPitch()));

        if (!isReadyToAttack()) {
            return;
        }

        doAura();
    }

    private LivingEntity acquireTarget(double maxRange) {
        Vec3 eye = mc.player.getEyePosition();
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || living == mc.player || living instanceof ArmorStand) {
                continue;
            }
            if (!living.isAlive() || living.isDeadOrDying() || living.getHealth() <= 0.0f) {
                continue;
            }
            if (EpsilonAntiBot.INSTANCE != null && EpsilonAntiBot.INSTANCE.isBot(living)) {
                continue;
            }
            if (living instanceof Player player && EpsilonClientSetting.INSTANCE != null
                    && EpsilonClientSetting.INSTANCE.isFriendly(player)) {
                continue;
            }
            if (!isValidType(living)) {
                continue;
            }
            double distance = eyeToBoxDistance(eye, living);
            if (distance > maxRange || distance >= bestDistance) {
                continue;
            }
            bestDistance = distance;
            best = living;
        }
        return best;
    }

    private boolean isValidType(LivingEntity entity) {
        if (entity instanceof Player) {
            return this.players.getValue();
        }
        if (entity instanceof Villager) {
            return this.villagers.getValue();
        }
        if (entity instanceof Animal || entity instanceof Squid) {
            return this.animals.getValue();
        }
        MobCategory category = entity.getType().getCategory();
        return switch (category) {
            case AMBIENT, WATER_AMBIENT, WATER_CREATURE, AXOLOTLS, UNDERGROUND_WATER_CREATURE ->
                    this.animals.getValue();
            default -> this.mobs.getValue();
        };
    }

    private static double eyeToBoxDistance(Vec3 eye, LivingEntity entity) {
        var box = entity.getBoundingBox();
        double dx = Math.max(box.minX - eye.x, Math.max(0.0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0.0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0.0, eye.z - box.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean isReadyToAttack() {
        if (mc.gameMode == null) {
            return false;
        }
        float previousYaw = mc.player.getYRot();
        float previousPitch = mc.player.getXRot();
        Rot2f rotation = RotationUtils.getRotationsToEntity(this.target);
        HitResult hitResult;
        try {
            mc.player.setYRot(rotation.getYaw());
            mc.player.setXRot(rotation.getPitch());
            hitResult = mc.player.pick(mc.gameMode.getPickRange(), 1.0f, false);
        } finally {
            mc.player.setYRot(previousYaw);
            mc.player.setXRot(previousPitch);
        }
        if (hitResult == null || hitResult.getType() != HitResult.Type.ENTITY) {
            return false;
        }
        if (this.cooldown.getValue()) {
            return mc.player.getAttackStrengthScale(0.5f) >= this.cooldownBase.getValue().doubleValue();
        }
        return this.attackTimer.hasPassedOrEqual(this.attackDelay.getValue().longValue());
    }

    private void doAura() {
        if (this.target == null) {
            return;
        }
        if (eyeToBoxDistance(mc.player.getEyePosition(), this.target) > this.range.getValue().doubleValue()) {
            return;
        }
        if (this.mode.is("Normal")) {
            attack();
        } else {
            doMaceAttack(this.vclip.getValue().doubleValue());
            if (this.damageOverride.getValue()) {
                doMaceAttack(this.overrideVClip.getValue().doubleValue());
            }
        }
        this.attackTimer.reset();
    }

    /**
     * Packet-side VClip exploit. 1.20.1 provides the move packets needed here,
     * but no Mace item to swap to, so the sequence uses the held item.
     */
    private void doMaceAttack(double vclipAmount) {
        Vec3 startPos = mc.player.position();
        Vec3 targetPos = startPos.add(0.0, vclipAmount, 0.0);

        if (this.paperServer.getValue()) {
            for (int i = 0; i < 4; i++) {
                mc.getConnection().send(new ServerboundMovePlayerPacket.StatusOnly(false));
            }
        }

        doTp(startPos, targetPos, this.moveDistance.getValue().doubleValue(), false, 20);
        sendMovePacket(startPos, false);
        attack();
        sendMovePacket(mc.player.getX(), mc.player.getY() + 1.0E-4, mc.player.getZ(), false);
    }

    private void doTp(Vec3 from, Vec3 to, double maxDistance, boolean onGround, int maxPackets) {
        double distance = from.distanceTo(to);
        if (distance <= 0.0 || maxDistance <= 0.0) {
            sendMovePacket(to, onGround);
            return;
        }
        int steps = (int) Math.ceil(distance / maxDistance);
        if (maxPackets > 0 && steps > maxPackets) {
            steps = maxPackets;
        }
        Vec3 delta = to.subtract(from);
        for (int i = 1; i <= steps; ++i) {
            double t = (double) i / (double) steps;
            sendMovePacket(from.x + delta.x * t, from.y + delta.y * t, from.z + delta.z * t, onGround);
        }
    }

    private void sendMovePacket(Vec3 position, boolean onGround) {
        sendMovePacket(position.x, position.y, position.z, onGround);
    }

    private void sendMovePacket(double x, double y, double z, boolean onGround) {
        if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(x, y, z, onGround));
        }
    }

    private void attack() {
        if (this.target == null || mc.player == null || mc.gameMode == null) {
            return;
        }
        mc.gameMode.attack(mc.player, this.target);
        if (this.swingHand.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }
}
