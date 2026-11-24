package shit.zen.epsilon.modules.impl.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Squid;
import net.minecraft.world.level.block.Blocks;

import shit.zen.event.EventTarget;
import shit.zen.event.impl.EntityRemoveEvent;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easing;

/**
 * Port of Epsilon's Kill Effect module.
 *
 * <p>Epsilon's {@code AttackEntityEvent} does not exist on 1.20.1; OpenZen's
 * {@link EntityRemoveEvent} is dispatched from the pre/post {@code Player.attack}
 * hook, so its {@code dead() == false} signal is the attack notification used
 * here. Removal of an attacked entity is still observed on the following client
 * tick, exactly as in the original. The client-only lightning bolt and squid are
 * inserted with {@code ClientLevel.putNonPlayerEntity} because 1.20.1 has no
 * server-style {@code Level.addEntity} on the client.
 */
public class EpsilonKillEffect extends Module {

    public static EpsilonKillEffect INSTANCE;

    private static final double SQUID_BASE_OFFSET = 0.0;
    private static final double SQUID_RISE_HEIGHT = 0.9;
    private static final long SQUID_RISE_DURATION_MS = 450L;
    private static final Easing SMOOTH_STEP = t -> t * t * (3.0 - 2.0 * t);

    private final BooleanSetting lightning = new BooleanSetting("Lightning", true);
    private final BooleanSetting explosion = new BooleanSetting("Explosion", true);
    private final BooleanSetting squidSetting = new BooleanSetting("Squid", true);
    private final BooleanSetting blood = new BooleanSetting("Blood", true);

    private final Set<LivingEntity> pendingTargets = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Entity> effectSquids = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<SquidEffect> squidEffects = new ArrayList<>();
    private int nextLocalEntityId = -8;

    public EpsilonKillEffect() {
        super("Kill Effect", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.clearState();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.clearState();
    }

    @EventTarget
    public void onAttack(EntityRemoveEvent event) {
        if (event.dead()) {
            return;
        }
        if (mc.player == null || mc.level == null) {
            return;
        }
        Entity entity = event.entity();
        if (!this.effectSquids.contains(entity) && entity instanceof LivingEntity living && living.isAlive()) {
            this.pendingTargets.add(living);
        }
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        this.tickKillEffect();
    }

    private void tickKillEffect() {
        if (mc.player == null || mc.level == null) {
            return;
        }

        if (this.squidSetting.getValue()) {
            this.tickSquids();
        } else {
            this.clearSquids();
        }

        this.processRemovedTargets();
    }

    private void processRemovedTargets() {
        if (this.pendingTargets.isEmpty()) {
            return;
        }

        Iterator<LivingEntity> iterator = this.pendingTargets.iterator();
        while (iterator.hasNext()) {
            LivingEntity target = iterator.next();
            if (target.isRemoved() || mc.level.getEntity(target.getId()) != target) {
                iterator.remove();
                this.killEffect(target);
            }
        }
    }

    private void tickSquids() {
        Iterator<SquidEffect> iterator = this.squidEffects.iterator();
        while (iterator.hasNext()) {
            SquidEffect effect = iterator.next();
            if (effect.tick()) {
                effect.remove();
                iterator.remove();
            }
        }
    }

    private void killEffect(LivingEntity target) {
        if (this.lightning.getValue()) {
            LightningBolt bolt = new LightningBolt(EntityType.LIGHTNING_BOLT, mc.level);
            bolt.setId(this.nextLocalEntityId());
            bolt.setVisualOnly(true);
            bolt.setPos(target.getX(), target.getY(), target.getZ());
            bolt.setOldPosAndRot();
            mc.level.putNonPlayerEntity(bolt.getId(), bolt);
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 1.0F, 1.0F, false);
        }

        if (this.explosion.getValue()) {
            for (int i = 0; i <= 8; i++) {
                mc.particleEngine.createTrackingEmitter(target, ParticleTypes.FLAME);
            }
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.0F, 1.0F, false);
        }

        if (this.squidSetting.getValue()) {
            this.squidEffects.add(new SquidEffect(target));
        }

        if (this.blood.getValue()) {
            mc.level.addParticle(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState()),
                    target.getX(),
                    target.getY() + target.getBbHeight() - 0.75,
                    target.getZ(),
                    0.0,
                    0.0,
                    0.0
            );
        }
    }

    private void clearState() {
        this.clearSquids();
        this.effectSquids.clear();
        this.pendingTargets.clear();
    }

    private void clearSquids() {
        for (SquidEffect effect : this.squidEffects) {
            effect.remove();
        }
        this.squidEffects.clear();
    }

    private int nextLocalEntityId() {
        return this.nextLocalEntityId--;
    }

    private final class SquidEffect {

        private final Squid entity;
        private final double baseY;
        private final SmoothAnimationTimer animation;

        private SquidEffect(LivingEntity target) {
            this.entity = new Squid(EntityType.SQUID, mc.level);
            this.entity.setId(EpsilonKillEffect.this.nextLocalEntityId());
            this.entity.setNoAi(true);
            this.baseY = target.getY() + SQUID_BASE_OFFSET;
            this.entity.setPos(target.getX(), this.baseY, target.getZ());
            this.entity.setOldPosAndRot();
            this.animation = new SmoothAnimationTimer();
            this.animation.animate(1.0, SQUID_RISE_DURATION_MS / 1000.0, SMOOTH_STEP);
            EpsilonKillEffect.this.effectSquids.add(this.entity);
            mc.level.putNonPlayerEntity(this.entity.getId(), this.entity);
        }

        private boolean tick() {
            if (mc.level == null || this.entity.isRemoved() || mc.level.getEntity(this.entity.getId()) != this.entity) {
                return true;
            }

            this.animation.tick();
            this.entity.setPos(this.entity.getX(), this.baseY + this.animation.getValueF() * SQUID_RISE_HEIGHT, this.entity.getZ());
            this.entity.xBodyRot = 0.0F;
            this.entity.xBodyRotO = 0.0F;
            this.entity.zBodyRot = 0.0F;
            this.entity.zBodyRotO = 0.0F;

            if (this.animation.isDone()) {
                for (int i = 0; i <= 8; i++) {
                    mc.particleEngine.createTrackingEmitter(this.entity, ParticleTypes.FLAME);
                }
                return true;
            }
            return false;
        }

        private void remove() {
            EpsilonKillEffect.this.effectSquids.remove(this.entity);
            if (mc.level != null && mc.level.getEntity(this.entity.getId()) == this.entity) {
                mc.level.removeEntity(this.entity.getId(), Entity.RemovalReason.DISCARDED);
            }
        }
    }
}
