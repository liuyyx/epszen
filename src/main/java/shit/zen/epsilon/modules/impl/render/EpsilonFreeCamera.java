package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.KeyEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.RotationUtil;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Port of Epsilon's Free Camera module.
 *
 * <p>The full movement / look / option state machine is preserved: movement keys are taken over
 * and suppressed, the camera position is interpolated between {@link #pos} and {@link #prevPos},
 * view bobbing and FOV effects can be frozen, and the module switches itself off on disconnect,
 * damage, death or dimension change.</p>
 *
 * <p>OpenZen differences:</p>
 * <ul>
 *   <li>26.2's Camera mixin maps to {@code Camera.setup} on 1.20.1.
 *       {@code shit.zen.patch.CameraPatch} consumes the public
 *       {@code getX/getY/getZ/getYaw/getPitch} accessors after setup to detach
 *       the camera and apply the interpolated pose. It skips when no world/player
 *       exists, so enabling the module outside a world cannot snap the view to the origin.</li>
 *   <li>OpenZen has no mouse-press or scroll event of its own. Mouse-bound movement keys and
 *       the "Speed Scroll Sensitivity" adjustment use Forge's {@link InputEvent}, registered
 *       while the module is enabled; {@code KeyEvent} covers keyboard keys only.</li>
 *   <li>There is no chunk-occlusion or screen-open event. Screen opening is detected by polling
 *       {@code mc.screen} in {@link #onTick(TickEvent)}, which reproduces the same key-release /
 *       interpolation-reset behaviour.</li>
 *   <li>Epsilon's {@code KeyboardInputEvent.setSneak(true)} is not exposed by OpenZen.
 *       "Stay Sneaking" is applied by keeping the physical shift key mapping down while the
 *       movement state requires it.</li>
 *   <li>Epsilon's {@code RotationManager.setRotations(..., Highest)} maps to
 *       {@link RotationHandler#setTargetRotation(Rotation)}; it is shared with combat modules but
 *       is the only silent-rotation provider available here.</li>
 *   <li>{@code renderHands()} is consumed by {@code GameRendererPatch}'s
 *       {@code renderItemInHand} inject, so "Show Hands" hides first-person hands.</li>
 * </ul>
 */
public class EpsilonFreeCamera extends Module {

    public static EpsilonFreeCamera INSTANCE;

    private double speedValue = 1.0;

    private final NumberSetting speed = new NumberSetting("Speed", 1.0, 0.0, 10.0, 0.1) {
        @Override
        public void onChanged(Number previous, Number current) {
            super.onChanged(previous, current);
            speedValue = current.doubleValue();
        }
    };
    private final NumberSetting speedScrollSensitivity = new NumberSetting(
            "Speed Scroll Sensitivity", 0.0, 0.0, 2.0, 0.1);
    private final BooleanSetting staySneaking = new BooleanSetting("Stay Sneaking", true);
    private final BooleanSetting toggleOnDamage = new BooleanSetting("Toggle On Damage", false);
    private final BooleanSetting toggleOnDeath = new BooleanSetting("Toggle On Death", false);
    private final BooleanSetting toggleOnLog = new BooleanSetting("Toggle On Log", true);
    private final BooleanSetting reloadChunks = new BooleanSetting("Reload Chunks", true);
    private final BooleanSetting renderHands = new BooleanSetting("Show Hands", true);
    private final BooleanSetting rotate = new BooleanSetting("Rotate", false);
    private final BooleanSetting staticView = new BooleanSetting("Static", true);

    public final Vector3d pos = new Vector3d();
    public final Vector3d prevPos = new Vector3d();

    private CameraType perspective;
    private double fovScale;
    private boolean bobView;
    private boolean staticViewApplied;

    private ClientLevel world;
    private Rotation ownRotation;
    private Rotation lastTarget;

    private boolean forward, backward, right, left, up, down, isSneaking;

    public float yaw, pitch;
    public float lastYaw, lastPitch;

    private boolean wasScreenOpen;
    private boolean worldActive;
    private boolean lookTracked;
    private float lastPlayerYaw, lastPlayerPitch;

    public EpsilonFreeCamera() {
        super("Free Camera", Category.RENDER);
        INSTANCE = this;
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        initialize();
    }

    /** Sets up the detached-camera state. Also called lazily if the module was enabled without a world. */
    private void initialize() {
        world = mc.level;
        ownRotation = null;
        lastTarget = RotationHandler.targetRotation;
        fovScale = mc.options.fovEffectScale().get();
        bobView = mc.options.bobView().get();
        if (staticView.getValue()) {
            mc.options.fovEffectScale().set(0.0);
            mc.options.bobView().set(false);
            staticViewApplied = true;
        }

        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();
        perspective = mc.options.getCameraType();
        speedValue = speed.getValue().doubleValue();

        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        pos.set(cameraPos.x, cameraPos.y, cameraPos.z);
        prevPos.set(pos);

        if (perspective == CameraType.THIRD_PERSON_FRONT) {
            yaw += 180;
            pitch *= -1;
        }

        lastYaw = yaw;
        lastPitch = pitch;
        lastPlayerYaw = mc.player.getYRot();
        lastPlayerPitch = mc.player.getXRot();
        lookTracked = true;

        isSneaking = isPhysicalDown(mc.options.keyShift);
        forward = isPhysicalDown(mc.options.keyUp);
        backward = isPhysicalDown(mc.options.keyDown);
        right = isPhysicalDown(mc.options.keyRight);
        left = isPhysicalDown(mc.options.keyLeft);
        up = isPhysicalDown(mc.options.keyJump);
        down = isPhysicalDown(mc.options.keyShift);

        unpress();

        if (reloadChunks.getValue()) {
            mc.levelRenderer.allChanged();
        }
        wasScreenOpen = mc.screen != null;
        worldActive = true;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        lookTracked = false;
        if (perspective == null) {
            return;
        }
        if (reloadChunks.getValue()) {
            mc.execute(() -> mc.levelRenderer.allChanged());
        }

        mc.options.setCameraType(perspective);

        // Restore the options only when this module actually changed them; the user may have
        // switched Static off while the module was running.
        if (staticViewApplied) {
            mc.options.fovEffectScale().set(fovScale);
            mc.options.bobView().set(bobView);
            staticViewApplied = false;
        }

        if (mc.getCameraEntity() != null) {
            mc.getCameraEntity().noPhysics = false;
        }
        if (mc.player != null) {
            mc.player.noPhysics = false;
        }

        // Restore every movement mapping to its physical state: writing KeyMapping state can
        // stick, which would leave walking / sneaking / jumping broken after exiting.
        restoreKey(mc.options.keyUp);
        restoreKey(mc.options.keyDown);
        restoreKey(mc.options.keyLeft);
        restoreKey(mc.options.keyRight);
        restoreKey(mc.options.keyJump);
        restoreKey(mc.options.keyShift);

        isSneaking = false;
        perspective = null;
    }

    private static void restoreKey(KeyMapping mapping) {
        mapping.setDown(isPhysicalDown(mapping));
    }

    private static boolean isPhysicalDown(KeyMapping mapping) {
        return isPhysicalDown(mapping.getKey().getValue());
    }

    private static boolean isPhysicalDown(int keyCode) {
        return mc.getWindow() != null && InputConstants.isKeyDown(mc.getWindow().getWindow(), keyCode);
    }

    private void unpress() {
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyJump.setDown(false);
        mc.options.keyShift.setDown(false);
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (mc.level != world) {
            // A new world (or a world after returning to the main menu) needs fresh option
            // snapshots and a fresh camera origin even when Toggle On Log is off.
            if (perspective != null) {
                onDisable();
            }
            initialize();
            return;
        }
        if (perspective == null) {
            initialize();
            return;
        }
        worldActive = true;

        boolean screenOpen = mc.screen != null;
        if (screenOpen && !wasScreenOpen) {
            unpress();
            prevPos.set(pos);
            lastYaw = yaw;
            lastPitch = pitch;
        }
        wasScreenOpen = screenOpen;

        // Entity.turn is not exposed by OpenZen. The player still receives mouse look, so the
        // change of the player's angles is the delta that Epsilon fed to changeLookDirection.
        float playerYaw = mc.player.getYRot();
        float playerPitch = mc.player.getXRot();
        // Combat modules silently rewrite the player's angles through RotationHandler; those
        // changes are not mouse input and must not drag the detached camera. isRotating can
        // already be cleared at this event priority, so also detect a freshly submitted target
        // that is neither ours nor the one observed on the previous tick.
        Rotation activeTarget = RotationHandler.targetRotation;
        boolean silentRotation = RotationHandler.isRotating
                || (activeTarget != null && activeTarget != ownRotation && activeTarget != lastTarget);
        if (lookTracked && !silentRotation) {
            changeLookDirection(Mth.wrapDegrees(playerYaw - lastPlayerYaw), playerPitch - lastPlayerPitch);
        }
        lastPlayerYaw = playerYaw;
        lastPlayerPitch = playerPitch;
        lookTracked = true;

        // Disable collision only while the camera entity is actually inside a wall.
        if (mc.getCameraEntity() != null) {
            mc.getCameraEntity().noPhysics = mc.getCameraEntity().isInWall();
        }
        if (!perspective.isFirstPerson()) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }

        if (rotate.getValue()) {
            Rotation target = null;
            if (mc.hitResult instanceof EntityHitResult ehr) {
                target = RotationUtil.rotationFromVec(ehr.getEntity().blockPosition().getCenter());
            } else if (mc.hitResult instanceof BlockHitResult bhr) {
                if (!mc.level.getBlockState(bhr.getBlockPos()).isAir()) {
                    target = RotationUtil.rotationFromVec(bhr.getLocation());
                }
            }
            if (target != null) {
                ownRotation = target;
                RotationHandler.setTargetRotation(target);
            } else {
                ownRotation = null;
            }
        } else {
            ownRotation = null;
        }
        lastTarget = RotationHandler.targetRotation;

        Vec3 forwardVec = Vec3.directionFromRotation(0, yaw);
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
        double s = isPhysicalDown(mc.options.keySprint) ? 1 : 0.5;
        double velX = 0;
        double velY = 0;
        double velZ = 0;

        boolean a = false;
        if (forward) {
            velX += forwardVec.x * s * speedValue;
            velZ += forwardVec.z * s * speedValue;
            a = true;
        }
        if (backward) {
            velX -= forwardVec.x * s * speedValue;
            velZ -= forwardVec.z * s * speedValue;
            a = true;
        }

        boolean b = false;
        if (this.right) {
            velX += right.x * s * speedValue;
            velZ += right.z * s * speedValue;
            b = true;
        }
        if (left) {
            velX -= right.x * s * speedValue;
            velZ -= right.z * s * speedValue;
            b = true;
        }

        if (a && b) {
            double diagonal = 1 / Math.sqrt(2);
            velX *= diagonal;
            velZ *= diagonal;
        }

        if (up) {
            velY += s * speedValue;
        }
        if (down) {
            velY -= s * speedValue;
        }

        prevPos.set(pos);
        pos.set(pos.x + velX, pos.y + velY, pos.z + velZ);

        if (!mc.player.getAbilities().flying && staySneaking.getValue() && isSneaking) {
            mc.options.keyShift.setDown(true);
        }
    }

    @EventTarget(value = EventPriority.HIGH)
    public void onKey(KeyEvent event) {
        if (mc.screen != null) return;
        if (onInput(event.getKeyCode(), event.isPressed()) && !isPhysicalDown(GLFW.GLFW_KEY_F3)) {
            event.setCancelled(true);
        }
    }

    @SubscribeEvent
    public void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (!isEnabled() || mc.screen != null) return;
        if (onInput(event.getButton(), event.getAction() != GLFW.GLFW_RELEASE)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        double sensitivity = speedScrollSensitivity.getValue().doubleValue();
        if (sensitivity <= 0.0 || mc.screen != null || !isEnabled()) {
            return;
        }
        speedValue += event.getScrollDelta() * 0.25 * (sensitivity * speedValue);
        if (speedValue < 0.1) {
            speedValue = 0.1;
        }
        event.setCanceled(true);
    }

    private boolean onInput(int keyCode, boolean pressed) {
        if (mc.options.keyUp.getKey().getValue() == keyCode) {
            forward = pressed;
            mc.options.keyUp.setDown(false);
        } else if (mc.options.keyDown.getKey().getValue() == keyCode) {
            backward = pressed;
            mc.options.keyDown.setDown(false);
        } else if (mc.options.keyRight.getKey().getValue() == keyCode) {
            right = pressed;
            mc.options.keyRight.setDown(false);
        } else if (mc.options.keyLeft.getKey().getValue() == keyCode) {
            left = pressed;
            mc.options.keyLeft.setDown(false);
        } else if (mc.options.keyJump.getKey().getValue() == keyCode) {
            up = pressed;
            mc.options.keyJump.setDown(false);
        } else if (mc.options.keyShift.getKey().getValue() == keyCode) {
            down = pressed;
            mc.options.keyShift.setDown(false);
        } else {
            return false;
        }
        return true;
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        if (worldActive && toggleOnLog.getValue()) {
            worldActive = false;
            toggle();
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        // Packet dispatch can happen on the netty thread, so always null-check.
        if (!event.isIncoming() || mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundPlayerCombatKillPacket packet) {
            Entity entity = mc.level.getEntity(packet.getPlayerId());
            if (entity == mc.player && toggleOnDeath.getValue()) {
                mc.execute(() -> {
                    toggle();
                    sendChatInfo("Toggled off because you died.");
                });
            }
        } else if (event.getPacket() instanceof ClientboundSetHealthPacket packet) {
            if (mc.player.getHealth() - packet.getHealth() > 0 && toggleOnDamage.getValue()) {
                mc.execute(() -> {
                    toggle();
                    sendChatInfo("Toggled off because you took damage.");
                });
            }
        } else if (event.getPacket() instanceof ClientboundRespawnPacket) {
            mc.execute(() -> {
                toggle();
                sendChatInfo("Toggled off because you changed dimensions.");
            });
        }
    }

    public void changeLookDirection(double deltaX, double deltaY) {
        lastYaw = yaw;
        lastPitch = pitch;

        yaw += (float) deltaX;
        pitch += (float) deltaY;

        pitch = Mth.clamp(pitch, -90, 90);
    }

    public void sendChatInfo(String text) {
        ChatUtil.addMessage(Component.literal("[Free Camera] " + text));
    }

    public boolean renderHands() {
        return !isEnabled() || renderHands.getValue();
    }

    public double getX(float tickDelta) {
        return Mth.lerp(tickDelta, prevPos.x, pos.x);
    }

    public double getY(float tickDelta) {
        return Mth.lerp(tickDelta, prevPos.y, pos.y);
    }

    public double getZ(float tickDelta) {
        return Mth.lerp(tickDelta, prevPos.z, pos.z);
    }

    public double getYaw(float tickDelta) {
        return Mth.lerp(tickDelta, lastYaw, yaw);
    }

    public double getPitch(float tickDelta) {
        return Mth.lerp(tickDelta, lastPitch, pitch);
    }
}
