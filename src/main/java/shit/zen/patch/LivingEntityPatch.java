package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Overwrite;
import asm.patchify.annotation.Patch;
import asm.patchify.annotation.WrapInvoke;
import java.util.Map;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.EntityDimensions;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.asm.Invocation;
import shit.zen.event.impl.*;
import shit.zen.modules.impl.movement.NoDelay;
import shit.zen.modules.impl.movement.Scaffold;
import shit.zen.epsilon.modules.impl.render.EpsilonFullbright;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;
import shit.zen.epsilon.modules.impl.render.EpsilonSneakTweak;
import shit.zen.utils.game.PlayerUtil;
import shit.zen.utils.misc.ReflectionUtil;
import shit.zen.utils.rotation.RotationHandler;

@Patch(LivingEntity.class)
public class LivingEntityPatch {
    @Inject(method = "aiStep", desc = "()V", at = @At(At.Type.HEAD))
    public static void onAiStep(LivingEntity entity, CallbackInfo callbackInfo) {
        if (shouldFastDig(entity)) {
            ReflectionUtil.setJumpDelay(entity, 0);
        }
    }

    private static boolean shouldFastDig(LivingEntity entity) {
        if (!ZenClient.isReady() || entity != ClientBase.mc.player) return false;
        NoDelay noDelay = NoDelay.INSTANCE;
        if (noDelay == null || !noDelay.isEnabled() || !noDelay.fastDig.getValue()) return false;
        return Scaffold.INSTANCE == null || !Scaffold.INSTANCE.isEnabled();
    }

    @Overwrite(method = "hasEffect", desc = "(Lnet/minecraft/world/effect/MobEffect;)Z")
    @SuppressWarnings("unchecked")
    public static boolean overwriteHasEffect(LivingEntity entity, MobEffect effect) throws Exception {
        if (ClientBase.mc != null
                && entity == ClientBase.mc.player
                && effect == MobEffects.NIGHT_VISION
                && EpsilonFullbright.INSTANCE != null
                && EpsilonFullbright.INSTANCE.isEnabled()) {
            return true;
        }
        Map<MobEffect, MobEffectInstance> activeEffects =
                (Map<MobEffect, MobEffectInstance>) ReflectionUtil.getStaticField(entity, "activeEffects", "net/minecraft/world/entity/LivingEntity");
        return activeEffects.containsKey(effect);
    }

    @WrapInvoke(method = "tickHeadTurn", desc = "(FF)F", target = "net/minecraft/world/entity/Entity/getYRot", targetDesc = "()F")
    public static float onTickHeadTurn(LivingEntity entity, float yaw, float partial, Invocation<LivingEntity, Float> original) throws Exception {
        float currentYaw = original.call();
        RotationAnimationEvent event = new RotationAnimationEvent(currentYaw, 0, 0, 0);
        if (ZenClient.isReady() && entity == ClientBase.mc.player) {
            ZenClient.getInstance().getEventBus().call(event);
        }
        return event.getYaw();
    }

    @WrapInvoke(method = "tick", desc = "()V", target = "net/minecraft/world/entity/Entity/getYRot", targetDesc = "()F")
    public static float onTickGetYRot(LivingEntity entity, Invocation<LivingEntity, Float> original) throws Exception {
        return ClientBase.yaw;
    }

    @WrapInvoke(method = "jumpFromGround", desc = "()V", target = "net/minecraft/world/entity/Entity/getYRot", targetDesc = "()F")
    public static float onJumpGetYRot(LivingEntity entity, Invocation<LivingEntity, Float> original) throws Exception {
        float yaw = original.call();
        JumpMarkerEvent event = new JumpMarkerEvent(yaw);
        if (ZenClient.isReady()) {
            ZenClient.getInstance().getEventBus().call(event);
        }
        ClientBase.yaw = event.getYaw();
        return event.getYaw();
    }

    @Inject(method = "travel", desc = "(Lnet/minecraft/world/phys/Vec3;)V", at = @At(At.Type.HEAD))
    public static void onTravel(LivingEntity entity, Vec3 movement, CallbackInfo callbackInfo) throws Exception {
        if (entity == null || entity != ClientBase.mc.player || !ZenClient.isReady()) return;
        JumpEvent event = new JumpEvent();
        ZenClient.getInstance().getEventBus().call(event);
        if (event.isCancelled()) {
            PlayerUtil.updateWalkAnim();
        }
        callbackInfo.cancelled = event.isCancelled();
    }

    @WrapInvoke(method = "travel", desc = "(Lnet/minecraft/world/phys/Vec3;)V", target = "net/minecraft/world/entity/Entity/getXRot", targetDesc = "()F")
    public static float onTravelGetXRot(LivingEntity entity, Vec3 movement, Invocation<LivingEntity, Float> original) throws Exception {
        float pitch = original.call();
        FallFlyingEvent event = new FallFlyingEvent(pitch);
        if (ZenClient.isReady()) {
            ZenClient.getInstance().getEventBus().call(event);
        }
        return event.getPitch();
    }

    @Inject(method = "hurt", desc = "(Lnet/minecraft/world/damagesource/DamageSource;F)Z", at = @At(At.Type.HEAD))
    public static void onHurt(LivingEntity entity, DamageSource source, float amount, CallbackInfo callbackInfo) {
        if (ZenClient.isReady()) {
            ZenClient.getInstance().getEventBus().call(new EntityHurtEvent(entity, source, amount));
        }
    }

    // 26.2's LivingEntity#spawnItemParticles hook; 1.20.1 exposes the same
    // private method with ItemStack/int, and food items carry isEdible().
    @Inject(
            method = "spawnItemParticles",
            desc = "(Lnet/minecraft/world/item/ItemStack;I)V",
            at = @At(At.Type.HEAD)
    )
    public static void onSpawnItemParticles(LivingEntity entity, ItemStack stack, int count,
                                            CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.eatParticles.getValue()
                && !stack.isEmpty() && stack.getItem().isEdible()) {
            callbackInfo.cancel();
        }
    }

    /**
     * Sneak Tweak's crouching eye height. 1.20.1 computes the eye height once in
     * {@code LivingEntity.getEyeHeight(Pose, EntityDimensions)}, called by
     * {@code Entity.refreshDimensions()} for every pose change; the player's
     * override of {@code getStandingEyeHeight} is inherited into this final
     * method, so this one hook covers the local player without touching other
     * entities.
     */
    @Inject(
            method = "getEyeHeight",
            desc = "(Lnet/minecraft/world/entity/Pose;Lnet/minecraft/world/entity/EntityDimensions;)F",
            at = @At(At.Type.TAIL)
    )
    public static void onGetEyeHeight(LivingEntity entity, Pose pose, EntityDimensions dimensions,
                                      CallbackInfo callbackInfo) {
        EpsilonSneakTweak tweak = EpsilonSneakTweak.INSTANCE;
        if (tweak == null || !tweak.isEnabled() || pose != Pose.CROUCHING
                || Minecraft.getInstance().player != entity) {
            return;
        }
        if (!(callbackInfo.result instanceof Number original)) {
            return;
        }
        float modified = tweak.modifySneakingEyeHeight(original.floatValue());
        if (!Float.isFinite(modified)) {
            return;
        }
        callbackInfo.result = Float.valueOf(Mth.clamp(modified, 0.0f, 4.0f));
    }
}
