package shit.zen.epsilon.modules.impl.movement;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.PreMotionEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.BlockUtil;
import shit.zen.utils.game.RotationUtil;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.misc.PacketUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Auto Build, ported from Epsilon's 1.20.1 rewrite of the 1.8.9 script by
 * Monster_Sang / DeepSeek-V4-Pro (https://space.bilibili.com/1581282621).
 *
 * <p>The script builds a five-block shape in front of the player: three blocks
 * across, then two blocks above the centre. Placement is incremental, with an
 * optional jumping placement for the top block and an optional "Perfect" dig
 * of the centre block afterwards.</p>
 *
 * <p>OpenZen has no MousePressEvent, KeyboardInputEvent or SendPositionEvent.
 * The equivalent hooks here are GLFW button polling in TickEvent, StrafeEvent
 * for movement injection, and MotionEvent for the rotation written into the
 * movement packet. PacketUtil.sendQueued is the existing way to send a packet
 * past the client's packet-event pipeline (needed for the silent dig).</p>
 */
public class EpsilonAutoBuild extends Module {

    public static EpsilonAutoBuild INSTANCE;

    private static final String[] UNPLACEABLE = {
            "chest", "barrel", "furnace", "crafting_table", "enchanting_table", "anvil",
            "brewing_stand", "hopper", "dropper", "dispenser", "door", "trapdoor",
            "fence_gate", "lever", "button", "pressure_plate", "sign", "bed",
            "beacon", "shulker_box", "loom", "cartography_table", "smithing_table",
            "stonecutter", "grindstone", "note_block", "jukebox", "bell", "campfire"
    };

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_ALIGN = 1;
    private static final int PHASE_CHECK = 2;
    private static final int PHASE_PLACE = 3;
    private static final int PHASE_DIG = 4;

    private final ModeSetting trigger = new ModeSetting("Trigger", "Right Click", "Middle Click")
            .withDefault("Right Click");
    private final NumberSetting rotateSpeed = new NumberSetting("Rotate Speed", 99, 0, 99, 1);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", true);
    private final BooleanSetting allowKillAura = new BooleanSetting("Allow KillAura", false);
    private final BooleanSetting allowScaffold = new BooleanSetting("Allow Scaffold", false);
    private final BooleanSetting speedBuild = new BooleanSetting("Speed Build", false);
    private final BooleanSetting throughWall = new BooleanSetting("Through Wall", false);
    private final BooleanSetting silentAim = new BooleanSetting("Silent Aim", false);
    private final BooleanSetting perfect = new BooleanSetting("Perfect", false);
    private final BooleanSetting debug = new BooleanSetting("Debug", false);

    private int triggerButton = GLFW.GLFW_MOUSE_BUTTON_RIGHT;
    private boolean triggerHeld;
    private int rotateSpeedValue = 100;

    private boolean building = false;
    private int phase = PHASE_IDLE;
    private int step = 0;
    private int previousSlot = 0;
    private int buildSlot = -1;
    private long placeStart = 0;
    private long lastPrompt = 0;
    private float aimYaw = 0;
    private float aimPitch = 0;
    private boolean jumped = false;
    private long jumpStart = 0;

    private double originX = 0, originY = 0, originZ = 0;

    private int aimStep = -1;
    private boolean rotActive = false;
    private float rotTargetYaw = 0, rotTargetPitch = 0;

    private Vec3 verifyPos = null;
    private long verifyStart = 0;

    private double buildBaseY = 0;
    private Vec3 middleBlock = null;
    private int buildFx = 0;
    private int buildFz = 0;
    private String buildBlockName = "";
    private int digSlot = -1;
    private int digOriginalSlot = -1;
    private long digStart = 0;
    private int digStage = 0;
    private long digSentAt = 0;

    private boolean walking = false;
    private float walkForward = 0, walkStrafe = 0;

    private final List<Vec3> queue = new ArrayList<>();

    /** The StrafeEvent currently being dispatched, target of movement injection. */
    private StrafeEvent activeInputEvent = null;

    private int lastRotationSyncTick = -1;
    private boolean attackKeyOverridden;
    private boolean useKeyOverridden;

    public EpsilonAutoBuild() {
        super("Auto Build", Category.MOVEMENT);
        INSTANCE = this;
    }

    public String getInfo() {
        return "Made By Monster_Sang(AI)";
    }

    @Override
    public void onEnable() {
        resetBuild();
        refreshSettings();
        debugSuccess("Enabled");
        super.onEnable();
    }

    @Override
    public void onDisable() {
        resetBuild();
        triggerHeld = false;
        debugError("Disabled");
        super.onDisable();
    }

    /**
     * OpenZen only emits KeyEvent for keyboard keys; mouse buttons are polled
     * here with the same GLFW codes the original trigger setting uses.
     */
    @EventTarget(value = EventPriority.HIGHEST)
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            triggerHeld = false;
            return;
        }

        pollTrigger();
        refreshSettings();
        applyRotation();

        if (isBlocked()) {
            if (building) resetBuild();
            return;
        }

        if (!building) return;

        LocalPlayer player = mc.player;
        if (tooFar(player)) {
            prompt("Stopped (too far)");
            resetBuild();
            return;
        }

        verifyPlaced();

        if (phase == PHASE_ALIGN) {
            alignPhase(player);
        } else if (phase == PHASE_CHECK) {
            checkPhase(player);
        } else if (phase == PHASE_PLACE) {
            placePhase(player);
        } else if (phase == PHASE_DIG) {
            digPhase(player);
        }
    }

    private void pollTrigger() {
        if (mc.screen != null) {
            triggerHeld = false;
            return;
        }
        long window = mc.getWindow().getWindow();
        boolean down = GLFW.glfwGetMouseButton(window, triggerButton) == GLFW.GLFW_PRESS;
        if (!down) {
            triggerHeld = false;
            return;
        }
        if (triggerHeld) return;
        triggerHeld = true;

        if (building) {
            clientPrint("&7[&dAutoBuild&7]&r &cStop");
            resetBuild();
            suppressUse();
            return;
        }
        if (isBlocked()) {
            debugLog("Blocked");
            return;
        }
        startBuild(mc.player);
        suppressUse();
    }

    /** Equivalent of cancelling the original right-click press event. */
    private void suppressUse() {
        if (triggerButton == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            this.releaseUseKey();
        }
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onPreMotion(PreMotionEvent event) {
        if (building && triggerButton == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            this.releaseUseKey();
        }
    }

    /** Server position corrections reset the build on the client thread. */
    @EventTarget(value = EventPriority.HIGHEST)
    public void onPacket(PacketEvent event) {
        if (!event.isIncoming() || !(event.getPacket() instanceof ClientboundPlayerPositionPacket)) return;
        mc.execute(() -> {
            if (!building) return;
            prompt("Flag (teleport)");
            resetBuild();
        });
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onStrafe(StrafeEvent event) {
        activeInputEvent = event;
        if (!building) return;
        if (walking) {
            setClientForward(walkForward);
            setClientStrafe(walkStrafe);
        } else if (phase == PHASE_PLACE && step < queue.size()) {
            applyMovementFix();
        } else {
            releaseMovement();
        }
    }

    /**
     * Silent Aim must reach the outgoing movement packet. RotationHandler owns
     * that packet and records sentRotation/prevRotation at LOWEST priority, so
     * submit our aim before it runs instead of rewriting the event afterwards
     * (which left the bookkeeping and ray traces on another module's angle).
     */
    @EventTarget(value = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || !building || !silentAim.getValue()) return;
        if (mc.player == null) return;
        // Another rotation consumer already claimed this tick; keep its angle.
        if (RotationHandler.isRotating && RotationHandler.targetRotation != null) return;
        RotationHandler.setTargetRotation(new Rotation(aimYaw, aimPitch));
        RotationHandler.isRotating = true;
    }

    private void applyMovementFix() {
        LocalPlayer player = mc.player;
        if (player == null) return;
        float forward = clientForward();
        float strafe = clientStrafe();
        if (forward == 0 && strafe == 0) {
            setClientForward(0);
            setClientStrafe(0);
            return;
        }
        double angle = wrapTo180(Math.toDegrees(getDirection(player.getYRot(), forward, strafe)));
        float bestForward = 0;
        float bestStrafe = 0;
        double bestDiff = Double.MAX_VALUE;
        for (float pf = -1f; pf <= 1f; pf += 1f) {
            for (float ps = -1f; ps <= 1f; ps += 1f) {
                if (pf == 0 && ps == 0) continue;
                double predicted = wrapTo180(Math.toDegrees(getDirection(player.getYRot(), pf, ps)));
                double diff = Math.abs(angle - predicted);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestForward = pf;
                    bestStrafe = ps;
                }
            }
        }
        setClientForward(bestForward);
        setClientStrafe(bestStrafe);
    }

    private void releaseMovement() {
        setClientForward(0);
        setClientStrafe(0);
    }

    private double getDirection(float yaw, float forward, float strafe) {
        if (forward < 0f) yaw += 180f;
        float f = 1f;
        if (forward < 0f) f = -0.5f;
        else if (forward > 0f) f = 0.5f;
        if (strafe > 0f) yaw -= 90f * f;
        if (strafe < 0f) yaw += 90f * f;
        return Math.toRadians(yaw);
    }

    private double wrapTo180(double angle) {
        while (angle > 180.0) angle -= 360.0;
        while (angle < -180.0) angle += 360.0;
        return angle;
    }

    private void setRotationTarget(float targetYaw, float targetPitch) {
        rotTargetYaw = targetYaw;
        rotTargetPitch = clamp(targetPitch, -90.0f, 90.0f);
        rotActive = true;
    }

    private void applyRotation() {
        if (!rotActive) return;
        LocalPlayer player = mc.player;
        if (player == null) return;
        float factor = rotationFactor();
        float yawDelta = normalizeYawDelta(rotTargetYaw - aimYaw);
        float pitchDelta = rotTargetPitch - aimPitch;
        if (Math.abs(yawDelta) < 1.0f && Math.abs(pitchDelta) < 1.0f) {
            aimYaw = rotTargetYaw;
            aimPitch = rotTargetPitch;
            rotActive = false;
        } else {
            aimYaw += yawDelta * factor;
            aimPitch += pitchDelta * factor;
        }
        if (!silentAim.getValue()) {
            player.setYRot(aimYaw);
            player.setXRot(aimPitch);
        }
    }

    private void refreshSettings() {
        triggerButton = trigger.is("Middle Click") ? GLFW.GLFW_MOUSE_BUTTON_MIDDLE : GLFW.GLFW_MOUSE_BUTTON_RIGHT;
        rotateSpeedValue = rotateSpeed.getValue().intValue() + 1;
    }

    private float rotationFactor() {
        if (speedBuild.getValue()) return 0.9f;
        return 0.05f + rotateSpeedValue * 0.009f;
    }

    private long placementDelay() {
        return (long) clamp(300f - rotateSpeedValue * 2.5f, 50f, 300f);
    }

    private long verifyDelay() {
        return (long) clamp(300f - rotateSpeedValue * 2.0f, 100f, 300f);
    }

    private boolean isBlocked() {
        return (!allowKillAura.getValue() && EpsilonKillAura.INSTANCE != null
                && EpsilonKillAura.INSTANCE.isEnabled() && EpsilonKillAura.INSTANCE.target != null)
                || (!allowScaffold.getValue() && EpsilonScaffold.INSTANCE != null
                && EpsilonScaffold.INSTANCE.isEnabled());
    }

    private boolean tooFar(LocalPlayer player) {
        Vec3 pos = player.position();
        double dx = pos.x - originX;
        double dy = pos.y - originY;
        double dz = pos.z - originZ;
        return dx * dx + dy * dy + dz * dz > 9.0;
    }

    private void startBuild(LocalPlayer player) {
        previousSlot = selectedSlot();
        step = 0;
        buildSlot = -1;
        placeStart = 0;
        jumped = false;
        jumpStart = 0;
        walking = false;
        aimStep = -1;
        rotActive = false;
        verifyPos = null;
        Vec3 pos = player.position();
        originX = pos.x;
        originY = pos.y;
        originZ = pos.z;
        aimYaw = player.getYRot();
        aimPitch = player.getXRot();
        queue.clear();
        building = true;
        phase = PHASE_ALIGN;
        debugLog("Build started");
    }

    private void alignPhase(LocalPlayer player) {
        Vec3 pos = player.position();
        double cx = Math.floor(pos.x) + 0.5;
        double cz = Math.floor(pos.z) + 0.5;
        double dx = cx - pos.x;
        double dz = cz - pos.z;

        if (Math.abs(dx) < 0.25 && Math.abs(dz) < 0.25) {
            walking = false;
            walkForward = 0;
            walkStrafe = 0;
            phase = PHASE_CHECK;
            debugLog("Aligned");
            return;
        }

        float yaw = player.getYRot();
        float rad = (float) Math.toRadians(yaw);
        float sin = (float) Math.sin(rad);
        float cos = (float) Math.cos(rad);
        float fwd = (float) (-sin * dx + cos * dz);
        float str = (float) (cos * dx + sin * dz);
        walkForward = fwd > 0.1f ? 1.0f : (fwd < -0.1f ? -1.0f : 0.0f);
        walkStrafe = str > 0.1f ? 1.0f : (str < -0.1f ? -1.0f : 0.0f);
        if (!walking) debugLog("Walking");
        walking = true;
    }

    private void checkPhase(LocalPlayer player) {
        buildQueue(player);
        List<Vec3> full = new ArrayList<>(queue);

        List<Vec3> missing = new ArrayList<>();
        for (Vec3 pos : queue) {
            if (isAir(pos)) missing.add(pos);
        }
        queue.clear();
        queue.addAll(missing);

        if (queue.isEmpty()) {
            prompt("Already built");
            resetBuild();
            return;
        }

        if (!throughWall.getValue() && !areaClear(full)) {
            prompt("Blocks detected nearby");
            resetBuild();
            return;
        }

        buildSlot = findBlockSlot();
        if (buildSlot < 0) {
            prompt("No placeable blocks in hotbar");
            resetBuild();
            return;
        }

        ItemStack block = hotbarStack(buildSlot);
        if (block.getCount() < queue.size()) {
            prompt("Not enough blocks (need " + queue.size() + ")");
            resetBuild();
            return;
        }

        setSelectedSlot(buildSlot);
        phase = PHASE_PLACE;
        step = 0;
        placeStart = 0;
        aimStep = -1;
        buildBlockName = normalize(itemName(block));
        debugLog("Building with " + buildBlockName);
    }

    private void placePhase(LocalPlayer player) {
        if (verifyPos != null) return;

        if (step >= queue.size()) {
            if (perfect.getValue()) startDig(player);
            else finishBuild();
            return;
        }

        Vec3 target = queue.get(step);
        Vec3 support = target.add(0, -1, 0);
        Vec3 aimPoint = support.add(0.5, 1.0, 0.5);
        float[] rot = getRotations(aimPoint);
        boolean top = isTop(target);

        if (speedBuild.getValue()) {
            placeFast(player, target, support, rot, top);
            return;
        }

        if (aimStep != step) {
            setRotationTarget(rot[0], rot[1]);
            aimStep = step;
        }

        if (top && jumped) {
            aimAt(aimPoint);
            if (clientTime() - jumpStart < 150) return;
            if (clientTime() - jumpStart > 3000) {
                prompt("Placement failed");
                resetBuild();
                return;
            }
            if (!throughWall.getValue() && !canPlace(support)) return;
            if (hostPlaceBlock(support, "UP", new Vec3(0.5, 1.0, 0.5))) {
                player.swing(InteractionHand.MAIN_HAND);
                verifyPos = target;
                verifyStart = clientTime();
                debugLog("Placed " + (step + 1) + "/" + queue.size());
            }
            return;
        }

        if (rotActive || !aimClose(rot[0], rot[1])) {
            placeStart = 0;
            return;
        }

        if (top) {
            player.jumpFromGround();
            jumped = true;
            jumpStart = clientTime();
            return;
        }

        if (placeStart == 0) placeStart = clientTime();
        if (clientTime() - placeStart < placementDelay()) return;
        if (clientTime() - placeStart > 3000) {
            prompt("Placement failed");
            resetBuild();
            return;
        }

        if (!throughWall.getValue() && !canPlace(support)) return;
        if (hostPlaceBlock(support, "UP", new Vec3(0.5, 1.0, 0.5))) {
            player.swing(InteractionHand.MAIN_HAND);
            verifyPos = target;
            verifyStart = clientTime();
            debugLog("Placed " + (step + 1) + "/" + queue.size());
        }
    }

    private void placeFast(LocalPlayer player, Vec3 target, Vec3 support, float[] rot, boolean top) {
        aimYaw = rot[0];
        aimPitch = rot[1];
        if (!silentAim.getValue()) {
            player.setYRot(aimYaw);
            player.setXRot(aimPitch);
        }

        if (top) {
            if (!jumped) {
                player.jumpFromGround();
                jumped = true;
                jumpStart = clientTime();
                return;
            }
            if (clientTime() - jumpStart < 100) return;
            if (clientTime() - jumpStart > 3000) {
                prompt("Placement failed");
                resetBuild();
                return;
            }
            if (!throughWall.getValue() && !canPlace(support)) return;
            if (hostPlaceBlock(support, "UP", new Vec3(0.5, 1.0, 0.5))) {
                player.swing(InteractionHand.MAIN_HAND);
                step++;
                placeStart = 0;
                debugLog("Placed " + step + "/" + queue.size());
            }
            return;
        }

        if (!throughWall.getValue() && !canPlace(support)) return;
        if (hostPlaceBlock(support, "UP", new Vec3(0.5, 1.0, 0.5))) {
            player.swing(InteractionHand.MAIN_HAND);
            step++;
            placeStart = 0;
            debugLog("Placed " + step + "/" + queue.size());
        }
    }

    private void aimAt(Vec3 point) {
        LocalPlayer player = mc.player;
        if (player == null) return;
        float[] r = getRotations(point);
        aimYaw = r[0];
        aimPitch = r[1];
        if (!silentAim.getValue()) {
            player.setYRot(aimYaw);
            player.setXRot(aimPitch);
        }
    }

    private boolean canPlace(Vec3 support) {
        Object[] hit = hostRaycast(4.5, aimYaw, aimPitch);
        if (hit == null) return false;
        Vec3 block = (Vec3) hit[0];
        return Math.floor(block.x) == Math.floor(support.x)
                && Math.floor(block.y) == Math.floor(support.y)
                && Math.floor(block.z) == Math.floor(support.z);
    }

    private void verifyPlaced() {
        if (verifyPos == null) return;
        if (clientTime() - verifyStart < verifyDelay()) return;
        if (isAir(verifyPos)) {
            prompt("Flag (block not placed)");
            resetBuild();
            return;
        }
        verifyPos = null;
        step++;
        placeStart = 0;
    }

    private boolean aimClose(float targetYaw, float targetPitch) {
        return Math.abs(normalizeYawDelta(aimYaw - targetYaw)) < 1.0f
                && Math.abs(aimPitch - targetPitch) < 1.0f;
    }

    private void startDig(LocalPlayer player) {
        if (middleBlock == null) {
            finishBuild();
            return;
        }
        digOriginalSlot = selectedSlot();
        String tool = toolForBlock(buildBlockName);
        digSlot = tool.isEmpty() ? -1 : findToolSlot(tool);
        if (digSlot < 0) digSlot = findEmptySlot();
        if (digSlot >= 0) setSelectedSlot(digSlot);
        digStage = 0;
        digSentAt = 0;
        rotActive = false;
        aimStep = -1;
        digStart = clientTime();
        phase = PHASE_DIG;
        debugLog("Perfect: digging");
    }

    private Vec3 digAimPoint() {
        if (buildFz == 1) return middleBlock.add(0.5, 0.5, 0.0);
        if (buildFz == -1) return middleBlock.add(0.5, 0.5, 1.0);
        if (buildFx == 1) return middleBlock.add(0.0, 0.5, 0.5);
        return middleBlock.add(1.0, 0.5, 0.5);
    }

    private void digPhase(LocalPlayer player) {
        Vec3 aimPoint = digAimPoint();
        float[] r = getRotations(aimPoint);
        aimYaw = r[0];
        aimPitch = r[1];
        if (!silentAim.getValue()) {
            player.setYRot(aimYaw);
            player.setXRot(aimPitch);
        }

        if (clientTime() - digStart > 5000) {
            stopDig();
            prompt("Dig failed");
            finishBuild();
            return;
        }

        if (!player.onGround()) return;

        if (silentAim.getValue()) {
            // The client crosshair stays put; send the dig packets for the
            // intended block directly so no unrelated block is targeted.
            if (digStage == 0) {
                sendPlayerAction(middleBlock, "START_DESTROY_BLOCK", digFacing());
                player.swing(InteractionHand.MAIN_HAND);
                digStage = 1;
                digSentAt = clientTime();
                debugLog("Perfect: mining");
            } else if (digStage == 1 && clientTime() - digSentAt >= digDelay()) {
                sendPlayerAction(middleBlock, "STOP_DESTROY_BLOCK", digFacing());
                digStage = 2;
            }
        } else {
            this.pressAttackKey();
        }

        if (isAir(middleBlock)) {
            stopDig();
            finishBuild();
        }
    }

    private void stopDig() {
        this.restoreAttackKey();
        abortSilentDig();
        if (digSlot >= 0 && digOriginalSlot >= 0 && selectedSlot() == digSlot) {
            setSelectedSlot(digOriginalSlot);
        }
    }

    private void abortSilentDig() {
        if (digStage == 1 && middleBlock != null) {
            sendPlayerAction(middleBlock, "ABORT_DESTROY_BLOCK", digFacing());
        }
        digStage = 0;
    }

    private String digFacing() {
        if (buildFz == 1) return "NORTH";
        if (buildFz == -1) return "SOUTH";
        if (buildFx == 1) return "WEST";
        return "EAST";
    }

    private long digDelay() {
        String tool = toolForBlock(buildBlockName);
        if (tool.equals("shears")) return 150;
        if (tool.equals("axe")) return 300;
        if (tool.equals("shovel")) return 250;
        if (tool.equals("pickaxe")) return 500;
        return 400;
    }

    private void finishBuild() {
        if (autoSwitch.getValue() && previousSlot >= 0 && previousSlot != selectedSlot()) {
            setSelectedSlot(previousSlot);
        }
        resetBuild();
        debugSuccess("Build complete");
    }

    private void resetBuild() {
        building = false;
        phase = PHASE_IDLE;
        step = 0;
        buildSlot = -1;
        placeStart = 0;
        jumped = false;
        jumpStart = 0;
        walking = false;
        aimStep = -1;
        rotActive = false;
        verifyPos = null;
        queue.clear();
        releaseMovement();
        this.restoreAttackKey();
        this.restoreUseKey();
        abortSilentDig();
        digStage = 0;
        digSentAt = 0;
        digSlot = -1;
        digOriginalSlot = -1;
        digStart = 0;
    }

    private void buildQueue(LocalPlayer player) {
        queue.clear();
        Vec3 feet = floor(player.position());
        float yaw = normalizeYaw(player.getYRot());
        int dir = (int) (Math.round(yaw / 90.0f) * 90.0f) % 360;

        int fx = forwardX(dir);
        int fz = forwardZ(dir);
        int rx = rightX(dir);
        int rz = rightZ(dir);

        double mx = feet.x + fx;
        double my = feet.y;
        double mz = feet.z + fz;

        buildBaseY = my;
        middleBlock = new Vec3(mx, my, mz);
        buildFx = fx;
        buildFz = fz;

        queue.add(new Vec3(mx - rx, my, mz - rz));
        queue.add(new Vec3(mx, my, mz));
        queue.add(new Vec3(mx + rx, my, mz + rz));
        queue.add(new Vec3(mx, my + 1, mz));
        queue.add(new Vec3(mx, my + 2, mz));
    }

    private boolean areaClear(List<Vec3> full) {
        Vec3 middle = full.get(1);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Vec3 p = middle.add(dx, 0, dz);
                if (isTarget(full, p)) continue;
                if (!isAir(p)) return false;
            }
        }
        Vec3 up1 = middle.add(0, 1, 0);
        Vec3 up2 = middle.add(0, 2, 0);
        if (!isTarget(full, up1) && !isAir(up1)) return false;
        if (!isTarget(full, up2) && !isAir(up2)) return false;
        return true;
    }

    private boolean isTarget(List<Vec3> full, Vec3 pos) {
        for (Vec3 q : full) {
            if (Math.floor(q.x) == Math.floor(pos.x)
                    && Math.floor(q.y) == Math.floor(pos.y)
                    && Math.floor(q.z) == Math.floor(pos.z)) {
                return true;
            }
        }
        return false;
    }

    private boolean isTop(Vec3 target) {
        return Math.floor(target.y) == Math.floor(buildBaseY) + 2;
    }

    private boolean isAir(Vec3 pos) {
        String n = normalize(blockNameAt(pos));
        return n.equals("air") || n.equals("cave_air") || n.equals("void_air");
    }

    private int findBlockSlot() {
        int best = -1;
        int bestCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack s = hotbarStack(i);
            if (s.isEmpty() || !(s.getItem() instanceof BlockItem)) continue;
            if (!isPlaceable(s)) continue;
            if (s.getCount() > bestCount) {
                best = i;
                bestCount = s.getCount();
            }
        }
        return best;
    }

    private boolean isPlaceable(ItemStack s) {
        String n = normalize(itemName(s));
        if (n.equals("air")) return false;
        if (n.contains("slab")) return false;
        if (n.contains("stairs")) return false;
        for (String bad : UNPLACEABLE) {
            if (n.contains(bad)) return false;
        }
        return true;
    }

    private String toolForBlock(String blockName) {
        if (blockName.contains("wool") || blockName.contains("leaves") || blockName.contains("cobweb")
                || blockName.contains("vine") || blockName.contains("fern") || blockName.contains("grass")) {
            return "shears";
        }
        if (blockName.contains("log") || blockName.contains("wood") || blockName.contains("plank")
                || blockName.contains("fence") || blockName.contains("bamboo")) {
            return "axe";
        }
        if (blockName.contains("dirt") || blockName.contains("sand") || blockName.contains("gravel")
                || blockName.contains("clay") || blockName.contains("snow") || blockName.contains("soul")) {
            return "shovel";
        }
        if (blockName.contains("stone") || blockName.contains("cobble") || blockName.contains("ore")
                || blockName.contains("deepslate") || blockName.contains("granite") || blockName.contains("diorite")
                || blockName.contains("andesite") || blockName.contains("copper") || blockName.contains("iron")
                || blockName.contains("gold") || blockName.contains("diamond") || blockName.contains("netherite")
                || blockName.contains("concrete") || blockName.contains("obsidian") || blockName.contains("netherrack")
                || blockName.contains("basalt") || blockName.contains("quartz")) {
            return "pickaxe";
        }
        return "";
    }

    private int findToolSlot(String tool) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = hotbarStack(i);
            if (s.isEmpty()) continue;
            String n = normalize(itemName(s));
            if ("axe".equals(tool)) {
                if (n.contains("axe") && !n.contains("pickaxe")) return i;
            } else if (n.contains(tool)) {
                return i;
            }
        }
        return -1;
    }

    private int findEmptySlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack s = hotbarStack(i);
            if (s.isEmpty()) return i;
            if (normalize(itemName(s)).equals("air")) return i;
        }
        return -1;
    }

    private String normalize(String name) {
        if (name == null) return "";
        if (name.startsWith("minecraft:")) return name.substring(10);
        return name;
    }

    private int forwardX(int dir) {
        if (dir == 90) return -1;
        if (dir == 270) return 1;
        return 0;
    }

    private int forwardZ(int dir) {
        if (dir == 0) return 1;
        if (dir == 180) return -1;
        return 0;
    }

    private int rightX(int dir) {
        if (dir == 0) return -1;
        if (dir == 180) return 1;
        return 0;
    }

    private int rightZ(int dir) {
        if (dir == 90) return -1;
        if (dir == 270) return 1;
        return 0;
    }

    private float normalizeYaw(float yaw) {
        while (yaw >= 360.0f) yaw -= 360.0f;
        while (yaw < 0.0f) yaw += 360.0f;
        return yaw;
    }

    private float normalizeYawDelta(float d) {
        while (d > 180.0f) d -= 360.0f;
        while (d < -180.0f) d += 360.0f;
        return d;
    }

    private float clamp(float value, float min, float max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    private void prompt(String msg) {
        long now = clientTime();
        if (now - lastPrompt < 1000) return;
        lastPrompt = now;
        clientPrint("&7[&dAutoBuild&7]&r &c" + msg);
    }

    private void debugLog(String msg) {
        if (debug.getValue()) {
            clientPrint("&7[&dAutoBuild&7]&r &7" + colorNumbers(msg, "&7"));
        }
    }

    private void debugSuccess(String msg) {
        if (debug.getValue()) {
            clientPrint("&7[&dAutoBuild&7]&r &a" + colorNumbers(msg, "&a"));
        }
    }

    private void debugError(String msg) {
        if (debug.getValue()) {
            clientPrint("&7[&dAutoBuild&7]&r &c" + colorNumbers(msg, "&c"));
        }
    }

    private String colorNumbers(String msg, String base) {
        StringBuilder sb = new StringBuilder();
        boolean inNumber = false;
        for (int i = 0; i < msg.length(); i++) {
            char c = msg.charAt(i);
            boolean digit = c >= '0' && c <= '9';
            if (digit && !inNumber) {
                sb.append("&b");
                inNumber = true;
            } else if (!digit && inNumber) {
                sb.append(base);
                inNumber = false;
            }
            sb.append(c);
        }
        if (inNumber) sb.append(base);
        return sb.toString();
    }

    // ===== 1.20.1 host layer =====

    private long clientTime() {
        return System.currentTimeMillis();
    }

    private void setClientForward(float forward) {
        if (activeInputEvent != null) activeInputEvent.setForward(forward);
    }

    private void setClientStrafe(float strafe) {
        if (activeInputEvent != null) activeInputEvent.setStrafe(strafe);
    }

    private float clientForward() {
        return activeInputEvent == null ? 0.0f : activeInputEvent.getForward();
    }

    private float clientStrafe() {
        return activeInputEvent == null ? 0.0f : activeInputEvent.getStrafe();
    }

    private float[] getRotations(Vec3 point) {
        Rotation rot = RotationUtil.rotationFromVec(point);
        return new float[]{rot.getYaw(), rot.getPitch()};
    }

    /** Returns {block position Vec3, in-face offset Vec3, face name}. */
    private Object[] hostRaycast(double reach, float yaw, float pitch) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return null;
        Vec3 eyes = getEyes(player);
        Vec3 to = eyes.add(getLookVec(yaw, pitch).scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(eyes, to, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (hit == null || hit.getType() == HitResult.Type.MISS) return null;
        BlockPos blockPos = hit.getBlockPos();
        Vec3 localOffset = hit.getLocation().subtract(blockPos.getX(), blockPos.getY(), blockPos.getZ());
        return new Object[]{
                new Vec3(blockPos.getX(), blockPos.getY(), blockPos.getZ()),
                localOffset,
                faceName(hit.getDirection().get3DDataValue())
        };
    }

    /** Third argument is the in-face offset, as in the original script. */
    private boolean hostPlaceBlock(Vec3 support, String face, Vec3 offsetInBlock) {
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null) return false;
        int f = faceFromName(face);
        if (f < 0) return false;
        syncRotationBeforePlacement();
        Vec3 hitAbs = support.add(offsetInBlock);
        BlockHitResult result = new BlockHitResult(hitAbs, Direction.from3DDataValue(f),
                BlockUtil.getPos(support.x, support.y, support.z), false);
        InteractionResult interaction = mc.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, result);
        return interaction != null && interaction.consumesAction();
    }

    /** Send this tick's aim once before the placement packet reaches the server. */
    private void syncRotationBeforePlacement() {
        LocalPlayer player = mc.player;
        if (player == null) return;
        if (lastRotationSyncTick == player.tickCount) return;
        Rotation active = RotationHandler.isRotating ? RotationHandler.targetRotation : null;
        float yaw = active != null ? active.getYaw() : aimYaw;
        float pitch = active != null ? active.getPitch() : aimPitch;
        pitch = Mth.clamp(pitch, -90.0f, 90.0f);
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
        // sendQueued is OpenZen's existing bypass for the packet-event pipeline.
        PacketUtil.sendQueued(new ServerboundMovePlayerPacket.Rot(yaw, pitch, player.onGround()));
        lastRotationSyncTick = player.tickCount;
    }

    /** ServerboundPlayerActionPacket (the C07 of 1.8.9). */
    private void sendPlayerAction(Vec3 pos, String action, String facing) {
        if (pos == null || mc.player == null) return;
        ServerboundPlayerActionPacket.Action act;
        if ("START_DESTROY_BLOCK".equals(action)) {
            act = ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        } else if ("STOP_DESTROY_BLOCK".equals(action)) {
            act = ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK;
        } else if ("ABORT_DESTROY_BLOCK".equals(action)) {
            act = ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK;
        } else {
            return;
        }
        int face = faceFromName(facing);
        if (face < 0) return;
        // Bypass the packet event pipeline: Blink / Telly style modules would
        // otherwise swallow the nested DESTROY actions and silently cancel mining.
        PacketUtil.sendQueued(new ServerboundPlayerActionPacket(act, BlockPos.containing(pos),
                Direction.from3DDataValue(face)));
    }

    private Vec3 getEyes(LocalPlayer player) {
        Vec3 pos = player.position();
        return new Vec3(pos.x, pos.y + player.getEyeHeight(), pos.z);
    }

    private Vec3 getLookVec(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosPitch, -Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);
    }

    private Vec3 floor(Vec3 pos) {
        return new Vec3(Math.floor(pos.x), Math.floor(pos.y), Math.floor(pos.z));
    }

    private String blockNameAt(Vec3 pos) {
        if (mc.level == null) return "air";
        BlockPos blockPos = BlockUtil.getPos(pos.x, pos.y, pos.z);
        BlockState state = mc.level.getBlockState(blockPos);
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().toLowerCase(Locale.ROOT);
    }

    private int selectedSlot() {
        return mc.player == null ? -1 : mc.player.getInventory().selected;
    }

    private void setSelectedSlot(int slot) {
        if (mc.player == null || slot < 0 || slot > 8) return;
        mc.player.getInventory().selected = slot;
        // The server must know which hotbar item the placement uses.
        PacketUtil.sendQueued(new ServerboundSetCarriedItemPacket(slot));
    }

    private ItemStack hotbarStack(int slot) {
        if (mc.player == null) return ItemStack.EMPTY;
        return mc.player.getInventory().getItem(slot);
    }

    private String itemName(ItemStack stack) {
        if (stack.isEmpty()) return "air";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
    }

    private String faceName(int face) {
        if (face == 0) return "DOWN";
        if (face == 1) return "UP";
        if (face == 2) return "NORTH";
        if (face == 3) return "SOUTH";
        if (face == 4) return "WEST";
        return "EAST";
    }

    private int faceFromName(String name) {
        if (name == null) return -1;
        String upper = name.toUpperCase(Locale.ROOT);
        if (upper.equals("DOWN")) return 0;
        if (upper.equals("UP")) return 1;
        if (upper.equals("NORTH")) return 2;
        if (upper.equals("SOUTH")) return 3;
        if (upper.equals("WEST")) return 4;
        if (upper.equals("EAST")) return 5;
        return -1;
    }

    private void clientPrint(String message) {
        ChatUtil.print(false, styled(message));
    }

    /** Convert the script's &X formatting codes to 1.20.1 legacy section codes. */
    private String styled(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (ChatFormatting.getByCode(code) != null) {
                    out.append('§').append(code);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private void releaseUseKey() {
        if (this.useKeyOverridden || physicalKeyDown(mc.options.keyUse)) return;
        mc.options.keyUse.setDown(false);
        this.useKeyOverridden = true;
    }

    private void pressAttackKey() {
        if (this.attackKeyOverridden || physicalKeyDown(mc.options.keyAttack)) return;
        mc.options.keyAttack.setDown(true);
        this.attackKeyOverridden = true;
    }

    private void restoreAttackKey() {
        if (!this.attackKeyOverridden) return;
        this.attackKeyOverridden = false;
        if (mc == null) return;
        mc.options.keyAttack.setDown(physicalKeyDown(mc.options.keyAttack));
    }

    private void restoreUseKey() {
        if (!this.useKeyOverridden) return;
        this.useKeyOverridden = false;
        if (mc == null) return;
        mc.options.keyUse.setDown(physicalKeyDown(mc.options.keyUse));
    }

    private boolean physicalKeyDown(KeyMapping mapping) {
        if (mc == null || mc.options == null || mc.getWindow() == null) return false;
        InputConstants.Key bound = mapping.getKey();
        if (bound.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), bound.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), bound.getValue());
    }
}
