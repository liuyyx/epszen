package shit.zen.patch;

import asm.patchify.annotation.At;
import asm.patchify.annotation.Inject;
import asm.patchify.annotation.Patch;
import net.minecraft.world.level.material.FogType;
import shit.zen.epsilon.modules.impl.render.EpsilonNoRender;
import asm.patchify.annotation.WrapInvoke;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import shit.zen.asm.Invocation;
import shit.zen.epsilon.modules.impl.render.EpsilonCameraClip;
import shit.zen.epsilon.modules.impl.render.EpsilonFreeCamera;
import shit.zen.epsilon.modules.impl.render.EpsilonSneakTweak;
import shit.zen.utils.misc.ReflectionUtil;

/**
 * 26.2 mixins/MixinCamera's equivalent on 1.20.1, where {@code alignWithEntity} is named
 * {@code setup(BlockGetter, Entity, boolean, boolean, float)} and the zoom collision helper is
 * the private {@code getMaxZoom(double)} called once from that method.
 *
 * <p>Both injection points are single-site: the wrapped {@code getMaxZoom} call is the only one in
 * {@code setup}, and {@code setup} has a single return instruction for the TAIL inject. Camera
 * setters are protected/private here, so the cached reflective handles below are resolved with
 * both mojmap and remapped names; no per-frame lookup or allocation is performed.</p>
 */
@Patch(Camera.class)
public final class CameraPatch {
    private static final String SETUP_DESC =
            "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V";
    private static final String TARGET_CAMERA = "net/minecraft/client/Camera";
    private static final double MAX_COORD = 3.0e7D;
    private static final float MAX_ANGLE = 3.6e5F;

    private static final Method SET_ROTATION = findMethod("setRotation", "(FF)V", float.class, float.class);
    private static final Method SET_POSITION = findMethod("setPosition", "(Lnet/minecraft/world/phys/Vec3;)V", Vec3.class);
    private static final Field ENTITY = findField("entity");
    private static final Field EYE_HEIGHT = findField("eyeHeight");
    private static final Field EYE_HEIGHT_OLD = findField("eyeHeightOld");
    private static final Field DETACHED = findField("detached");

    private CameraPatch() {
    }

    /** Camera Clip's Distance replaces the raycast-limited third-person zoom distance. */
    @WrapInvoke(
            method = "setup",
            desc = SETUP_DESC,
            target = TARGET_CAMERA + "/getMaxZoom",
            targetDesc = "(D)D"
    )
    public static double onGetMaxZoom(Camera camera, BlockGetter level, Entity entity, boolean detached,
                                      boolean mirrored, float partialTick,
                                      Invocation<Camera, Double> original) throws Exception {
        EpsilonCameraClip clip = EpsilonCameraClip.INSTANCE;
        if (clip != null && clip.isEnabled()) {
            double distance = clip.distance.getValue().doubleValue();
            if (Double.isFinite(distance)) {
                return Mth.clamp(distance, 1.0D, 50.0D);
            }
        }
        Object result = original.call();
        return result instanceof Number number ? number.doubleValue() : 4.0D;
    }

    /**
     * Sneak Tweak's camera behaviour: 1.20.1's {@code Camera.tick} only has a
     * hard-coded 0.5 eye-height lerp, so the vanilla body is reproduced here
     * with the module's modifier (or an immediate snap when smoothing is off).
     * When the module is off or reflection is unavailable, this handler returns
     * without cancelling and the untouched vanilla tick runs.
     */
    @Inject(method = "tick", desc = "()V", at = @At(At.Type.HEAD))
    public static void onTick(Camera camera, CallbackInfo callbackInfo) {
        EpsilonSneakTweak tweak = sneakTweak();
        if (tweak == null || ENTITY == null || EYE_HEIGHT == null || EYE_HEIGHT_OLD == null) {
            return;
        }
        try {
            Entity entity = (Entity) ENTITY.get(camera);
            float current = EYE_HEIGHT.getFloat(camera);
            EYE_HEIGHT_OLD.setFloat(camera, current);
            if (entity == null) {
                callbackInfo.cancel();
                return;
            }
            float target = entity.getEyeHeight();
            if (!Float.isFinite(target)) {
                return;
            }
            float updated;
            if (tweak.shouldSnapCameraEyeHeight()) {
                updated = target;
            } else {
                float modifier = tweak.getCameraSmoothingModifier(0.5f);
                if (!Float.isFinite(modifier)) {
                    modifier = 0.5f;
                }
                modifier = Mth.clamp(modifier, 0.0f, 4.0f);
                updated = current + (target - current) * modifier;
            }
            if (!Float.isFinite(updated)) {
                return;
            }
            EYE_HEIGHT.setFloat(camera, updated);
            callbackInfo.cancel();
        } catch (ReflectiveOperationException ignored) {
            // Mapping drift: let the vanilla tick stand.
        }
    }

    private static EpsilonSneakTweak sneakTweak() {
        EpsilonSneakTweak instance = EpsilonSneakTweak.INSTANCE;
        return instance != null && instance.isEnabled() ? instance : null;
    }

    /** 26.2's NoRender#liquidOverlay hook on Camera#getFluidInCamera. */
    @Inject(
            method = "getFluidInCamera",
            desc = "()Lnet/minecraft/world/level/material/FogType;",
            at = @At(At.Type.HEAD)
    )
    public static void onGetFluidInCamera(Camera camera, CallbackInfo callbackInfo) {
        EpsilonNoRender noRender = EpsilonNoRender.INSTANCE;
        if (noRender != null && noRender.isEnabled() && noRender.liquidOverlay.getValue()) {
            callbackInfo.result = FogType.NONE;
            callbackInfo.cancel();
        }
    }

    /**
     * Applies the Free Camera interpolated pose (and detached flag), then Camera Clip's smoothed
     * action pose. Both modules are checked independently; Free Camera wins when both are on.
     */
    @Inject(method = "setup", desc = SETUP_DESC, at = @At(At.Type.TAIL))
    public static void onSetup(Camera camera, BlockGetter level, Entity entity, boolean detached,
                               boolean mirrored, float partialTick, CallbackInfo callbackInfo) {
        if (SET_ROTATION == null || SET_POSITION == null || DETACHED == null) {
            return;
        }

        EpsilonFreeCamera freeCamera = EpsilonFreeCamera.INSTANCE;
        Minecraft minecraft = Minecraft.getInstance();
        if (freeCamera != null && freeCamera.isEnabled()
                && minecraft.player != null && minecraft.level != null) {
            double x = finiteCoord(freeCamera.getX(partialTick), camera.getPosition().x);
            double y = finiteCoord(freeCamera.getY(partialTick), camera.getPosition().y);
            double z = finiteCoord(freeCamera.getZ(partialTick), camera.getPosition().z);
            float yaw = finiteAngle(freeCamera.getYaw(partialTick), camera.getYRot(), true);
            float pitch = finiteAngle(freeCamera.getPitch(partialTick), camera.getXRot(), false);
            applyPose(camera, x, y, z, yaw, pitch, true);
            return;
        }

        EpsilonCameraClip clip = EpsilonCameraClip.INSTANCE;
        if (!detached || clip == null || !clip.isEnabled() || !clip.action.getValue()) {
            return;
        }
        Vec3 target = camera.getPosition();
        if (!isFinite(target)) {
            return;
        }
        clip.updateActionCamera(target);
        Vec3 smoothed = clip.getCameraPos();
        if (isFinite(smoothed)) {
            setPosition(camera, smoothed);
        }
    }

    private static void applyPose(Camera camera, double x, double y, double z,
                                  float yaw, float pitch, boolean detached) {
        try {
            SET_ROTATION.invoke(camera, yaw, pitch);
            SET_POSITION.invoke(camera, x, y, z);
            DETACHED.setBoolean(camera, detached);
        } catch (ReflectiveOperationException ignored) {
            // Never break the render loop because a mapping changed; the vanilla pose stands.
        }
    }

    private static void setPosition(Camera camera, Vec3 position) {
        try {
            SET_POSITION.invoke(camera, position);
        } catch (ReflectiveOperationException ignored) {
            // Same reasoning as applyPose.
        }
    }

    private static double finiteCoord(double value, double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Mth.clamp(value, -MAX_COORD, MAX_COORD);
    }

    private static float finiteAngle(double value, float fallback, boolean wrap) {
        float angle = (float) value;
        if (!Float.isFinite(angle)) {
            return fallback;
        }
        angle = Mth.clamp(angle, -MAX_ANGLE, MAX_ANGLE);
        return wrap ? Mth.wrapDegrees(angle) : Mth.clamp(angle, -90.0F, 90.0F);
    }

    private static boolean isFinite(Vec3 position) {
        return position != null && Double.isFinite(position.x) && Double.isFinite(position.y)
                && Double.isFinite(position.z);
    }

    private static Method findMethod(String mojName, String descriptor, Class<?>... params) {
        String mapped = ReflectionUtil.getMappedMethodName(Camera.class, mojName, descriptor);
        for (String name : new String[]{mojName, mapped}) {
            try {
                Method method = Camera.class.getDeclaredMethod(name, params);
                method.setAccessible(true);
                return method;
            } catch (Throwable ignored) {
                // Try the next spelling.
            }
        }
        return null;
    }

    private static Field findField(String mojName) {
        String mapped = ReflectionUtil.getMappedFieldName(Camera.class, mojName);
        for (String name : new String[]{mojName, mapped}) {
            try {
                Field field = Camera.class.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (Throwable ignored) {
                // Try the next spelling.
            }
        }
        return null;
    }
}
