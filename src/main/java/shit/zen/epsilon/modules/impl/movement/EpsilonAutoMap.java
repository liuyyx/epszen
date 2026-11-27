package shit.zen.epsilon.modules.impl.movement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.FallFlyingEvent;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Objects;

/**
 * 1.20.1 port of Epsilon's Auto Map module.
 *
 * <p>Epsilon delegates elytra handling to ElytraFly's Pitch40 mode: Auto Map
 * captures that module's state once, drives it through applyPitch40Control, and
 * restores it on disable. The route spiral is kept locally and persisted in a
 * module-owned JSON file because module custom-state hooks do not exist here.</p>
 */
public class EpsilonAutoMap extends Module {

    public static EpsilonAutoMap INSTANCE;

    private static final int STATE_VERSION = 1;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final float DESCEND_PITCH = 37.72F;
    private static final float ASCEND_PITCH = -54.77F;
    private static final double TAKEOFF_REACH_MARGIN = 4.0;
    private static final int FIREWORK_COOLDOWN_TICKS = 10;

    private final BooleanSetting autoLaunch = new BooleanSetting("Auto Launch", true);
    private final NumberSetting spiralSpacing = new NumberSetting("Spiral Spacing", 192.0, 16.0, 1024.0, 1.0);
    private final NumberSetting pointsPerLap = new NumberSetting("Points Per Lap", 16, 4, 96, 1);
    private final NumberSetting arrivalDistance = new NumberSetting("Arrival Distance", 8.0, 2.0, 64.0, 0.5);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 180, 10, 180, 10);
    private final NumberSetting takeoffHeight = new NumberSetting("Takeoff Height", 192.0, 16.0, 1024.0, 1.0);
    private final BooleanSetting takeoffFirework = new BooleanSetting(
            "Takeoff Firework", true, () -> autoLaunch.getValue());

    private final NumberSetting saveInterval = new NumberSetting("Save Interval", 100, 20, 1200, 20);
    private final BooleanSetting writeRecord = new BooleanSetting("Write Record", false) {
        @Override
        public void onChanged(Boolean previous, Boolean current) {
            super.onChanged(previous, current);
            if (Boolean.TRUE.equals(current)) {
                EpsilonAutoMap.this.writeRecord(true);
                setValue(false);
            }
        }
    };
    private final BooleanSetting resetRecord = new BooleanSetting("Reset Record", false) {
        @Override
        public void onChanged(Boolean previous, Boolean current) {
            super.onChanged(previous, current);
            if (Boolean.TRUE.equals(current)) {
                EpsilonAutoMap.this.resetRecord(true);
                setValue(false);
            }
        }
    };

    private boolean initializedInWorld;
    private boolean routeLoaded;
    private boolean routeDirty;
    private int saveTicks;

    private double centerX;
    private double centerZ;
    private double spiralAngle;
    private double spiralRadius;
    private String dimensionId = "";

    private double activeTakeoffTargetHeight = Double.NaN;
    private double takeoffBaseY = Double.NaN;
    private float flightPitch = DESCEND_PITCH;
    private boolean takingOff;
    private double completedTakeoffTarget = Double.NaN;
    private int fireworkCooldown;
    private boolean pendingJump;

    private Float appliedYaw;
    private Float appliedPitch;
    private boolean rotationOwned;

    private EpsilonElytraFly.Pitch40ControlState restorePitch40State;

    public EpsilonAutoMap() {
        super("Auto Map", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        saveTicks = 0;
        if (!nullCheck()) {
            loadRecord();
            initializeInWorld();
        }
    }

    @Override
    public void onDisable() {
        // Restore the ElytraFly settings we borrowed, including its enabled state.
        EpsilonElytraFly elytraFly = EpsilonElytraFly.INSTANCE;
        if (elytraFly != null && restorePitch40State != null) {
            elytraFly.restorePitch40Control(restorePitch40State);
            restorePitch40State = null;
        }
        super.onDisable();
        clearRotationIfOwned();
        initializedInWorld = false;
        takingOff = false;
        pendingJump = false;
        fireworkCooldown = 0;
        flightPitch = DESCEND_PITCH;
        activeTakeoffTargetHeight = Double.NaN;
        takeoffBaseY = Double.NaN;
    }

    public String getInfo() {
        return routeLoaded ? "R" + Math.round(spiralRadius) : null;
    }

    @EventTarget(value = EventPriority.LOWEST)
    public void onTick(TickEvent event) {
        if (nullCheck()) {
            initializedInWorld = false;
            rotationOwned = false;
            return;
        }

        if (!initializedInWorld) {
            initializeInWorld();
        }

        syncFlightControl();
        updateNavigation();
        autoSaveRecord();
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onStrafe(StrafeEvent event) {
        if (nullCheck() || !initializedInWorld) return;

        event.setForward(1.0F);
        event.setStrafe(0.0F);
        if (rotationOwned) {
            // RotationHandler.onTickHigh clears this when no core module is aiming.
            RotationHandler.isRotating = true;
        }

        if (pendingJump) {
            event.setSprinting(true);
            pendingJump = false;
        } else if (autoLaunch.getValue() && !mc.player.isFallFlying() && !mc.player.isInWater()) {
            // KeyboardInputPatch maps StrafeEvent.sprinting onto Input.jumping.
            event.setSprinting(true);
        }
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || nullCheck() || !initializedInWorld) return;
        if (rotationOwned) {
            RotationHandler.isRotating = true;
        }
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onFallFlying(FallFlyingEvent event) {
        if (nullCheck() || !initializedInWorld) return;
        event.setPitch(flightPitch);
    }

    private void initializeInWorld() {
        initializedInWorld = true;

        if (!routeLoaded || !Objects.equals(dimensionId, currentDimension())) {
            resetRouteToPlayer(false);
        }

        updateTakeoffTarget(true);
        syncFlightControl();
    }

    private void syncFlightControl() {
        updateTakeoffTarget(false);

        EpsilonElytraFly elytraFly = EpsilonElytraFly.INSTANCE;
        if (elytraFly != null) {
            if (restorePitch40State == null) {
                restorePitch40State = elytraFly.capturePitch40ControlState();
            }
            elytraFly.applyPitch40Control(autoLaunch.getValue(),
                    autoLaunch.getValue() && takeoffFirework.getValue(), -128.0,
                    activeTakeoffTargetHeight, yawTo(currentTarget()));
        }

        updateFlight();
    }

    private void updateFlight() {
        if (fireworkCooldown > 0) {
            --fireworkCooldown;
        }

        if (mc.player.onGround()) {
            completedTakeoffTarget = Double.NaN;
        }

        if (autoLaunch.getValue() && shouldStartTakeoff()) {
            takingOff = true;
            flightPitch = ASCEND_PITCH;
        }

        if (takingOff) {
            if (mc.player.getY() >= activeTakeoffTargetHeight) {
                takingOff = false;
                flightPitch = DESCEND_PITCH;
                completedTakeoffTarget = activeTakeoffTargetHeight;
            } else if (takeoffFirework.getValue() && mc.player.isFallFlying() && fireworkCooldown <= 0
                    && useFirework()) {
                fireworkCooldown = FIREWORK_COOLDOWN_TICKS;
            }
        }

        maintainFallFlying();
    }

    private boolean shouldStartTakeoff() {
        return !takingOff
                && Double.isFinite(activeTakeoffTargetHeight)
                && mc.player.getY() < activeTakeoffTargetHeight - TAKEOFF_REACH_MARGIN
                && (Double.isNaN(completedTakeoffTarget)
                || activeTakeoffTargetHeight > completedTakeoffTarget + TAKEOFF_REACH_MARGIN);
    }

    private void maintainFallFlying() {
        if (mc.player.onGround() || mc.player.isInWater() || mc.player.isFallFlying()) return;
        if (!canGlide() || mc.getConnection() == null) return;
        if (mc.player.tryToStartFallFlying()) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(
                    mc.player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
            pendingJump = true;
        }
    }

    private boolean canGlide() {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = mc.player.getItemBySlot(slot);
            if (stack.getItem() instanceof ElytraItem && ElytraItem.isFlyEnabled(stack)) {
                return true;
            }
        }
        return false;
    }

    private boolean useFirework() {
        if (mc.gameMode == null) return false;
        FindItemResult rocket = InvUtils.findInHotbar(Items.FIREWORK_ROCKET);
        if (!rocket.found()) return false;

        InvUtils.swap(rocket.slot(), true);
        InteractionResult result = mc.gameMode.useItem(mc.player, rocket.getHand());
        if (result.consumesAction()) {
            mc.player.swing(rocket.getHand());
        }
        InvUtils.swapBack();
        return result.consumesAction();
    }

    private void updateNavigation() {
        Vec3 target = routeLoaded ? currentTarget() : null;
        if (target != null) {
            int advances = 0;
            while (horizontalDistanceSqr(target) <= Mth.square(arrivalDistance.getValue().doubleValue())
                    && advances++ < 8) {
                advanceTarget();
                target = currentTarget();
            }
        }

        float yaw = target != null ? yawTo(target) : mc.player.getYRot();
        aim(yaw, flightPitch);
    }

    private void aim(float yaw, float pitch) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
        if (RotationHandler.targetRotation == null) {
            appliedYaw = null;
            appliedPitch = null;
        }

        float step = (float) rotationSpeed.getValue().doubleValue();
        float fromYaw = appliedYaw != null ? appliedYaw : mc.player.getYRot();
        float fromPitch = appliedPitch != null ? appliedPitch : mc.player.getXRot();
        float nextYaw = Rotation.moveTowards(fromYaw, yaw, step);
        float nextPitch = Mth.clamp(Rotation.moveTowards(fromPitch, pitch, step), -90.0F, 90.0F);

        RotationHandler.setTargetRotation(new Rotation(nextYaw, nextPitch));
        RotationHandler.isRotating = true;
        appliedYaw = nextYaw;
        appliedPitch = nextPitch;
        rotationOwned = true;
    }

    private void clearRotationIfOwned() {
        if (!rotationOwned || RotationHandler.targetRotation == null) return;
        if (appliedYaw != null && Math.abs(RotationHandler.targetRotation.getYaw() - appliedYaw) < 1.0E-3F
                && appliedPitch != null
                && Math.abs(RotationHandler.targetRotation.getPitch() - appliedPitch) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        rotationOwned = false;
        appliedYaw = null;
        appliedPitch = null;
    }

    private Vec3 currentTarget() {
        double x = centerX + Math.cos(spiralAngle) * spiralRadius;
        double z = centerZ + Math.sin(spiralAngle) * spiralRadius;
        return new Vec3(x, mc.player.getY(), z);
    }

    private void advanceTarget() {
        spiralAngle = normalizeAngle(spiralAngle + angleStep());
        spiralRadius += radiusStep();
        routeDirty = true;
    }

    private double angleStep() {
        return TWO_PI / Math.max(1, pointsPerLap.getValue().intValue());
    }

    private double radiusStep() {
        return spiralSpacing.getValue().doubleValue() / Math.max(1, pointsPerLap.getValue().intValue());
    }

    private double horizontalDistanceSqr(Vec3 target) {
        double dx = target.x - mc.player.getX();
        double dz = target.z - mc.player.getZ();
        return dx * dx + dz * dz;
    }

    private float yawTo(Vec3 target) {
        double dx = target.x - mc.player.getX();
        double dz = target.z - mc.player.getZ();
        if (dx * dx + dz * dz < 1.0E-6) {
            return mc.player.getYRot();
        }
        return Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0F);
    }

    private void updateTakeoffTarget(boolean forceReset) {
        if (!forceReset && !needsTakeoffRetarget()) {
            return;
        }

        takeoffBaseY = mc.player.getY();
        activeTakeoffTargetHeight = takeoffBaseY + takeoffHeight.getValue().doubleValue();
        if (forceReset) {
            takingOff = false;
            completedTakeoffTarget = Double.NaN;
            flightPitch = DESCEND_PITCH;
        }
    }

    private boolean needsTakeoffRetarget() {
        if (Double.isNaN(activeTakeoffTargetHeight) || Double.isNaN(takeoffBaseY)) {
            return true;
        }

        return mc.player.onGround() && !mc.player.isFallFlying()
                && Math.abs(mc.player.getY() - takeoffBaseY) > 0.5;
    }

    private void resetRecord(boolean notify) {
        if (nullCheck()) {
            if (notify) sendMessage("当前没有可用的玩家位置");
            return;
        }

        resetRouteToPlayer(true);
        writeRecord(false);
        if (notify) sendMessage("已重置记录");
    }

    private void resetRouteToPlayer(boolean dirty) {
        centerX = mc.player.getX();
        centerZ = mc.player.getZ();
        dimensionId = currentDimension();
        spiralAngle = normalizeAngle(angleStep());
        spiralRadius = radiusStep();
        routeLoaded = true;
        routeDirty = dirty;
        saveTicks = 0;
    }

    private void writeRecord(boolean notify) {
        if (!routeLoaded) {
            if (!nullCheck()) {
                resetRouteToPlayer(true);
            } else {
                if (notify) sendMessage("暂无可写入的记录");
                return;
            }
        }

        if (!saveRecord()) {
            if (notify) sendMessage("记录写入失败，请查看日志");
            return;
        }

        routeDirty = false;
        saveTicks = 0;
        if (notify) sendMessage("已写入记录");
    }

    private void autoSaveRecord() {
        if (!routeDirty) return;

        saveTicks++;
        if (saveTicks >= saveInterval.getValue().intValue()) {
            writeRecord(false);
        }
    }

    private File recordFile() {
        return new File(new File(mc.gameDirectory, "config"), "epsilon-automap.json");
    }

    private boolean saveRecord() {
        if (mc.gameDirectory == null) return false;
        File file = recordFile();
        try {
            JsonObject state = new JsonObject();
            state.addProperty("version", STATE_VERSION);
            state.addProperty("dimension", dimensionId);
            state.addProperty("centerX", centerX);
            state.addProperty("centerZ", centerZ);
            state.addProperty("spiralAngle", spiralAngle);
            state.addProperty("spiralRadius", spiralRadius);

            Files.createDirectories(file.getParentFile().toPath());
            Files.writeString(file.toPath(), state.toString(), StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            logger.error("Failed to write Auto Map record to {}", file, e);
            return false;
        }
    }

    private void loadRecord() {
        if (mc.gameDirectory == null) return;
        File file = recordFile();
        if (!file.isFile()) return;

        try {
            JsonObject state = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (!state.has("version") || state.get("version").getAsInt() != STATE_VERSION) {
                return;
            }

            String loadedDimension = readString(state, "dimension", "");
            double loadedCenterX = readDouble(state, "centerX", Double.NaN);
            double loadedCenterZ = readDouble(state, "centerZ", Double.NaN);
            double loadedAngle = readDouble(state, "spiralAngle", Double.NaN);
            double loadedRadius = readDouble(state, "spiralRadius", Double.NaN);

            if (!isFinite(loadedCenterX) || !isFinite(loadedCenterZ) || !isFinite(loadedAngle)
                    || !isFinite(loadedRadius) || loadedRadius < 0.0) {
                return;
            }

            dimensionId = loadedDimension;
            centerX = loadedCenterX;
            centerZ = loadedCenterZ;
            spiralAngle = normalizeAngle(loadedAngle);
            spiralRadius = loadedRadius;
            routeLoaded = true;
            routeDirty = false;
            saveTicks = 0;
        } catch (Exception e) {
            logger.error("Failed to load Auto Map record from {}", file, e);
        }
    }

    private String currentDimension() {
        return mc.level == null ? "" : mc.level.dimension().location().toString();
    }

    private void sendMessage(String message) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[自动扫图] " + message));
        }
    }

    private boolean nullCheck() {
        return mc == null || mc.player == null || mc.level == null;
    }

    private static double normalizeAngle(double angle) {
        double normalized = angle % TWO_PI;
        return normalized < 0.0 ? normalized + TWO_PI : normalized;
    }

    private static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static String readString(JsonObject object, String key, String fallback) {
        try {
            JsonElement element = object.get(key);
            return element != null && element.isJsonPrimitive() ? element.getAsString() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static double readDouble(JsonObject object, String key, double fallback) {
        try {
            JsonElement element = object.get(key);
            return element != null && element.isJsonPrimitive() ? element.getAsDouble() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }
}
