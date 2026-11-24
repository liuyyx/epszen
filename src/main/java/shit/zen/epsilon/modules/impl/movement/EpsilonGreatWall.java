package shit.zen.epsilon.modules.impl.movement;

import java.awt.Color;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.misc.ReflectionUtil;
import shit.zen.utils.misc.UnsafeUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Great Wall bridge, ported function-by-function from the Raven 1.8.9 script
 * {@code Normalbridge.java} (original author Monster_Sang).
 *
 * <p>The bridge steers the player's real view angles and places blocks through the vanilla
 * {@code Minecraft.startUseItem()} path. OpenZen has no keyboard-input event carrying forward /
 * strafe / jump fields, so the per-tick movement overrides are applied through
 * {@link StrafeEvent} at the exact point where {@code KeyboardInput.tick()} publishes its
 * impulses; key states are still driven through {@link KeyMapping#setDown(boolean)}.
 *
 * <p>All mode state machines, thresholds and timing constants match the source script.
 */
public final class EpsilonGreatWall extends Module {

    public static EpsilonGreatWall INSTANCE;

    private static final String MODE_GREAT_WALL = "GreatWall";
    private static final String MODE_SY = "Sy";
    private static final String MODE_CLUTCH = "Clutch";

    // ===== Script onLoad: settings (same declaration order as the source) =====

    private final ModeSetting mode = new ModeSetting("Mode", MODE_GREAT_WALL, MODE_SY, MODE_CLUTCH)
            .withDefault(MODE_GREAT_WALL);
    private final BooleanSetting extraClicksSetting = new BooleanSetting("Extra Clicks", false);
    private final BooleanSetting autoSwitchSetting = new BooleanSetting("Auto Switch", true);
    private final BooleanSetting showCountSetting = new BooleanSetting("Show Count", true);
    private final BooleanSetting hideOnLookSetting = new BooleanSetting("Hide On Look", true);
    private final NumberSetting activationTimeSetting = new NumberSetting("Activation Time", 0.5, 0.0, 1.0, 0.1);
    private final BooleanSetting debugSetting = new BooleanSetting("Debug", false);

    private final FontRenderer textRenderer = FontPresets.pingfang(16.0f);

    // ===== Top-level state and constants =====

    private boolean bridging = false;

    private boolean rotationActive = false;
    private long rotationStartedAt = 0;
    private long rotationDuration = 300;
    private float rotationStartYaw = 0, rotationStartPitch = 0;
    private float rotationTargetYaw = 0, rotationTargetPitch = 0;

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_WALK = 1;
    private static final int PHASE_BRIDGE = 2;
    private int phase = PHASE_IDLE;
    private long phaseStart = 0;

    private boolean wasOnGround = false;
    private int placeTick = 0;
    private int placeCount = 0;
    private static final long RELEASE_S_MS = 70;
    private long releaseSUntil = 0;
    private long useStartAt = 0;
    private boolean placing = false;
    private long noPromptUntil = 0;

    private int bridgeBlockStartTotal = 0;
    private int bridgePlacedMax = 0;
    private int bridgeCount = 0;
    private String countLabel = null;
    private int countLabelValue = -1;
    private String countLabelMode = null;
    private float countLabelWidth = 0;
    private double lastGroundY = 0;

    private long activateAt = 0;
    private float promptAlpha = 0;
    private long promptFadeLastAt = 0;
    private int promptRgb = 0xFF5555;
    private int[] aimPos = null;
    private int aimFace = -1;

    /** Shared face-local activation region; deliberately not enlarged to hide coordinate errors. */
    private static final double ACT_ACROSS_MIN = 0.35;
    private static final double ACT_ACROSS_MAX = 0.65;
    private static final double ACT_HEIGHT_MIN = 0.35;
    private static final double ACT_HEIGHT_MAX = 0.65;
    private static final float ACTIVATION_PITCH_TOLERANCE = 6.0f;

    private boolean debug = false;
    private boolean hideOnLook = true;
    private boolean autoSwitch = true;
    private boolean showCount = true;
    private boolean extraClicks = false;
    private String bridgeMode = MODE_GREAT_WALL;

    private static final float GREATWALL_PITCH = 67.0f;
    private static final float SY_BASE_PITCH = 68.0f;
    private static final int SY_JUMP_TICKS = 11;
    private static final int SY_GIVEUP_TICKS = 3;
    private static final double SY_SPEED_GUESS = 0.17;
    private static final double SY_LAND_MAX_INTO = 0.28;
    private static final double SY_RUNWAY_INTO = 0.15;
    private static final int SY_HOLD_MAX_TICKS = 2;
    private static final double SY_DRIFT_HI = 0.06;
    private static final double SY_DRIFT_LO = -0.06;
    private static final float SY_DRIFT_MIN_DEG = 32.0f;
    private static final float SY_DRIFT_MAX_DEG = 48.0f;
    private static final long SY_DRIFT_MS = 50;
    private static final long SY_FLICK_MS = 50;
    private static final float SY_AXIS_TOL_DEG = 2.0f;
    private static final int SY_CYCLE_BLOCKS = 2;
    private static final long SY_CYCLE_MS = 550;
    private static final int SY_USE_HOLD_PERIOD_TICKS = 4;
    private static final long CLUTCH_PAIR_GAP_MS = 100;
    private static final long CLUTCH_PAIR_WAIT_MS = 250;
    private static final long CLUTCH_PAIR_REST_MS = 350;
    private static final long CLUTCH_TAKEOFF_RELEASE_MS = 60;
    private static final long CLUTCH_VERIFY_MS = 50;
    private static final int CLUTCH_RETRY_MAX = 2;
    private static final long CLUTCH_EXTRA_GAP_MS = 30;
    private static final int CLUTCH_PHASE_EVERY = 9;
    private static final long CLUTCH_PHASE_CORRECT_MS = 20;
    private static final int SY_STATE_TURN = 1;
    private static final int SY_STATE_DRIFT = 2;
    private static final int SY_STATE_SETTLE = 3;
    private int syState = SY_STATE_SETTLE;
    private long syStateAt = 0;
    private long sySwingAt = 0;
    private int syCyclePlaced = 0;
    private float syDriftAmp = 0;
    private int syUseTick = 0;
    private long syClickAt = 0;
    private boolean syGround = false;
    private Vec3 syLastCountTarget = null;
    private Vec3 syPendingFill = null;
    private long syPendingFillAt = 0;
    private boolean syStartupClicks = true;
    private float syBaseYaw = 0;
    private Vec3 syPrevPos = null;
    private int syGroundTicks = 0;
    private double syDbgSpeed = 0;
    private double syDbgLanding = 0;
    private int syAirHoldTicks = 0;
    private int syAirHoldLeft = 0;
    private double syLastLandingFrac = -1;
    private long clutchSecondAt = 0;
    private long clutchNextAt = 0;
    private long clutchLastPlaceAt = 0;
    private int clutchJumpCount = 0;
    private int clutchRetryCount = 0;
    private double clutchMmAvg = 0;
    private double clutchMmX = 0;
    private double clutchMmZ = 0;
    private boolean clutchMmInit = false;
    private boolean clutchFirstTakeoff = false;
    private double startY = 0;
    private double bridgeStartX = 0;
    private long bridgeStartMs = 0;
    private long dbgTickAt = -1;
    private int dbgTickLines = 0;
    private String dbgBuf = "";
    private int dbgBufLines = 0;
    private long dbgBufAt = 0;
    private long dbgFlushAt = 0;
    private long dbgRecAt = -1;
    private double lastActX = 0, lastActY = 0, lastActZ = 0;
    private boolean lastActInit = false;
    private float lastActYaw = 0, lastActPitch = 0;
    private boolean lastActLookInit = false;

    /** Input event whose impulses are being written this tick (script's client.setForward/...). */
    private StrafeEvent activeInputEvent = null;

    /** Clutch hard throttle: startUseItem in 1.20.1 is not gated by rightClickDelay. */
    private long lastRightClickAt = 0;

    /** Face hit by this tick's raycast, used to restrict the Great Wall to its two layers. */
    private String placementFace = null;

    public EpsilonGreatWall() {
        super("Great Wall", Category.MOVEMENT);
        INSTANCE = this;
    }

    public String getInfo() {
        return "Made By Monster_Sang(AI)";
    }

    // ===== Lifecycle and event wiring =====

    @Override
    public void onEnable() {
        super.onEnable();
        refreshSettings();
        stopBridge();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        stopBridge();
    }

    /** Script onPreUpdate. */
    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        LocalPlayer player = mc.player;
        refreshSettings();
        dbgFlushStale();

        if (!bridging) {
            updateActivation();
            if (promptReady() && physicalRightMouseDown()) startBridge();
            return;
        }

        if (!physicalRightMouseDown()) {
            debugForce("RIGHT-RELEASE", "&c");
            stopBridge();
            return;
        }

        double py = player.position().y;
        if (player.onGround()) lastGroundY = py;
        if (py < lastGroundY - 1.5) {
            debugForce("FELL", "&e");
            stopBridge();
            return;
        }

        if (!ensureBlock()) {
            debugForce("NOBLOCK", "&e");
            stopBridge();
            return;
        }

        if (showCount) {
            int remaining = totalBlocks();
            if (remaining > 0) {
                int placed = bridgeBlockStartTotal - remaining;
                if (placed > bridgePlacedMax && placed - bridgePlacedMax <= 8) bridgePlacedMax = placed;
            }
            bridgeCount = bridgeMode.equals(MODE_GREAT_WALL) ? bridgePlacedMax / 3 : bridgePlacedMax / 2;
        }

        dbgRec(player);

        if (phase == PHASE_WALK) {
            if (isAtEdge()) {
                enterPhase(PHASE_BRIDGE);
                debugLog("EDGE");
            } else if (clientTime() - phaseStart >= 900) {
                enterPhase(PHASE_BRIDGE);
                debugWarn("EDGE timeout");
            }
        } else if (phase == PHASE_BRIDGE) {
            if (bridgeMode.equals(MODE_SY)) {
                updateSyCycle(player);
            } else {
                boolean grounded = player.onGround();
                if (!wasOnGround && grounded) {
                    debugLog("LAND dx" + r2(player.position().x - bridgeStartX));
                } else if (wasOnGround && !grounded && bridgeMode.equals(MODE_CLUTCH)) {
                    Vec3 tp = player.position();
                    if (clutchMmInit) {
                        double mm = Math.hypot(tp.x - clutchMmX, tp.z - clutchMmZ);
                        clutchMmAvg = clutchMmAvg <= 0.0 ? mm : clutchMmAvg * 0.7 + mm * 0.3;
                    }
                    clutchMmInit = true;
                    clutchMmX = tp.x;
                    clutchMmZ = tp.z;
                    clutchRetryCount = 0;
                    if (clutchFirstTakeoff) {
                        clutchFirstTakeoff = false;
                    } else {
                        clutchJumpCount++;
                        long rel = clutchJumpCount % CLUTCH_PHASE_EVERY == 0
                                ? CLUTCH_PHASE_CORRECT_MS : CLUTCH_TAKEOFF_RELEASE_MS;
                        releaseSUntil = clientTime() + rel;
                        debugLog("J mm" + r2(clutchMmAvg) + " w" + (isPressed("forward") ? 1 : 0) + " s" + rel);
                    }
                }
                wasOnGround = grounded;
            }
        }
    }

    /** Script onPostPlayerInput, applied at the exact point KeyboardInput publishes its impulses. */
    @EventTarget(EventPriority.HIGHEST)
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null || !bridging) return;
        activeInputEvent = event;
        try {
            if (phase == PHASE_WALK) {
                applyMovement(-1.0f, 0.0f, false);
                return;
            }

            if (bridgeMode.equals(MODE_SY)) {
                LocalPlayer syP = mc.player;
                if (syStartupClicks) {
                    if (clientTime() >= useStartAt) {
                        if (!placing) {
                            placing = true;
                            placeTick = 0;
                            placeBlock();
                        } else {
                            placeTick++;
                            if (placeTick >= 4) {
                                placeBlock();
                                placeTick = 0;
                            }
                        }
                        verifyFill();
                    }
                } else {
                    syUseTick++;
                    if (syP != null && clientTime() - syClickAt >= 100 && syRescue(syP)) {
                        syUseTick = SY_USE_HOLD_PERIOD_TICKS;
                    }
                    if (syP != null && clientTime() >= useStartAt && syUseTick >= SY_USE_HOLD_PERIOD_TICKS) {
                        Vec3 target = raycastTarget();
                        if (target != null && onBridgeLine(target, syP)) {
                            syUseTick = 0;
                            syClickAt = clientTime();
                            syPendingFill = target;
                            syPendingFillAt = clientTime();
                            rightClick();
                        }
                    }
                    verifyFill();
                }
            } else if (bridgeMode.equals(MODE_CLUTCH)) {
                long now = clientTime();
                if (now >= useStartAt) {
                    boolean clicked = false;
                    if (clutchSecondAt != 0) {
                        if (now >= clutchSecondAt && (now - clutchSecondAt >= CLUTCH_PAIR_WAIT_MS || clutchSideFill())) {
                            clutchSecondAt = 0;
                            clutchNextAt = now + CLUTCH_PAIR_REST_MS;
                            placeBlock();
                            clicked = true;
                        }
                    } else if (now >= clutchNextAt && clutchSideFill()) {
                        placeBlock();
                        clutchSecondAt = now + CLUTCH_PAIR_GAP_MS;
                        clicked = true;
                    }
                    if (extraClicks && !clicked && now - clutchLastPlaceAt >= CLUTCH_EXTRA_GAP_MS) {
                        LocalPlayer clutchP = mc.player;
                        if (clutchP != null && !clutchP.onGround() && clutchSideFill()) placeBlock();
                    }
                    verifyFill();
                }
            } else if (clientTime() >= useStartAt) {
                if (!placing) {
                    placing = true;
                    placeTick = 0;
                    placeBlock();
                } else {
                    placeTick++;
                    if (placeTick >= 4) {
                        placeBlock();
                        placeTick = 0;
                    }
                }
            }

            if (bridgeMode.equals(MODE_SY)) {
                LocalPlayer syP = mc.player;
                boolean inSwing = syState == SY_STATE_DRIFT || syState == SY_STATE_TURN;
                float yawErr = syP == null ? 0.0f : wrapAngle(syP.getYRot() - syBaseYaw);
                if (yawErr < 0.0f) yawErr = -yawErr;
                boolean releaseS = inSwing && yawErr > SY_AXIS_TOL_DEG;
                boolean holdAir = false;
                boolean jump = false;
                if (syP != null) {
                    Vec3 p = syP.position();
                    double speed = syPrevPos == null ? SY_SPEED_GUESS : Math.hypot(p.x - syPrevPos.x, p.z - syPrevPos.z);
                    syPrevPos = p;
                    if (syP.onGround()) {
                        double dir = syAxisDir();
                        double rawInto = syAxisFrac(syP);
                        if (dir < 0.0) rawInto = 1.0 - rawInto;
                        if (syGroundTicks == 0) {
                            double rawF = syAxisFrac(syP);
                            if (syLastLandingFrac >= 0.0) {
                                double drift = rawF - syLastLandingFrac;
                                if (drift > 0.5) drift -= 1.0;
                                else if (drift < -0.5) drift += 1.0;
                                if (drift > SY_DRIFT_HI) {
                                    if (syAirHoldTicks < SY_HOLD_MAX_TICKS) syAirHoldTicks++;
                                } else if (drift < SY_DRIFT_LO) {
                                    if (syAirHoldTicks > 0) syAirHoldTicks--;
                                }
                            }
                            syLastLandingFrac = rawF;
                            syAirHoldLeft = 0;
                        }
                        double advance = speed * SY_JUMP_TICKS;
                        advance -= Math.floor(advance);
                        double landing = syAxisFrac(syP) + dir * advance;
                        landing -= Math.floor(landing);
                        double into = dir > 0.0 ? landing : 1.0 - landing;
                        syDbgSpeed = speed;
                        syDbgLanding = into;
                        syGroundTicks++;
                        if (syStartupClicks || into <= SY_LAND_MAX_INTO || rawInto > SY_RUNWAY_INTO
                                || syGroundTicks >= SY_GIVEUP_TICKS) {
                            jump = true;
                            syGroundTicks = 0;
                        }
                    } else {
                        syGroundTicks = 0;
                        holdAir = syAirHoldLeft > 0;
                        if (holdAir) syAirHoldLeft--;
                    }
                }
                applyMovement(releaseS || holdAir ? 0.0f : -1.0f, 0.0f, jump);
            } else {
                float forward = clientTime() < releaseSUntil ? 0.0f : -1.0f;
                applyMovement(forward, 0.0f, true);
            }
        } finally {
            activeInputEvent = null;
        }
    }

    /** Script onPreMotion: keep the outbound rotation identical to the real view angles. */
    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.level == null || !bridging) return;
        event.setYaw(mc.player.getYRot());
        event.setPitch(mc.player.getXRot());
    }

    /** Script onRenderWorld: smoothed real-view rotation plus the activation face guide. */
    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (bridging) {
            applySmoothedRotation();
            return;
        }
        updateActivatePromptFade();
        if (aimPos == null || aimFace < 0) return;
        drawActivationFace(event.poseStack(), aimPos, aimFace);
    }

    /** Script onRenderTick HUD. */
    @EventTarget
    public void onGlRender(GlRenderEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (bridging) {
            drawBridgeCount(event.drawContext());
        } else {
            drawActivatePrompt(event.drawContext());
        }
    }

    // ===== Mode, start/stop and phases =====

    private String modeName() {
        return bridgeMode;
    }

    private float basePitch() {
        return bridgeMode.equals(MODE_SY) ? SY_BASE_PITCH : GREATWALL_PITCH;
    }

    private void refreshSettings() {
        debug = debugSetting.getValue();
        hideOnLook = hideOnLookSetting.getValue();
        autoSwitch = autoSwitchSetting.getValue();
        showCount = showCountSetting.getValue();
        bridgeMode = mode.getValue();
        extraClicks = bridgeMode.equals(MODE_CLUTCH) && extraClicksSetting.getValue();
    }

    private void startBridge() {
        LocalPlayer player = mc.player;
        if (player == null || bridging) return;
        if (!ensureBlock()) {
            debugWarn("No placeable blocks in hotbar");
            return;
        }
        bridging = true;
        // OpenZen has no mouse-press event to cancel. Consume the pending vanilla right-click and drop
        // the held use-key state instead; all placements are driven here through startUseItem().
        mc.options.keyUse.setDown(false);
        mc.options.keyUse.consumeClick();
        clearActivation();
        bridgeBlockStartTotal = totalBlocks();
        bridgePlacedMax = 0;
        bridgeCount = 0;
        enterPhase(PHASE_WALK);
        wasOnGround = player.onGround();
        placeTick = 0;
        placeCount = 0;
        releaseSUntil = 0;
        useStartAt = 0;
        placing = false;
        startY = player.position().y;
        bridgeStartX = player.position().x;
        bridgeStartMs = clientTime();
        lastGroundY = startY;
        float snappedYaw = Math.round(player.getYRot() / 90.0f) * 90.0f;
        syBaseYaw = snappedYaw;
        syState = SY_STATE_SETTLE;
        syStateAt = clientTime();
        syCyclePlaced = 0;
        syLastCountTarget = null;
        syUseTick = 0;
        syClickAt = clientTime();
        sySwingAt = clientTime();
        setRotationTarget(snappedYaw, basePitch(), 300);
        debugForce("START", "&a");
    }

    private void stopBridge() {
        if (!bridging) return;
        bridging = false;
        phase = PHASE_IDLE;
        rotationActive = false;
        placing = false;
        releaseAll();
        clearActivation();
        noPromptUntil = clientTime() + 1000;
        debugForce("STOP", "&c");
        dbgFlush();
    }

    private void enterPhase(int next) {
        phase = next;
        phaseStart = clientTime();
        if (next == PHASE_BRIDGE) {
            useStartAt = clientTime() + 320;
            clutchSecondAt = 0;
            clutchNextAt = useStartAt;
            clutchLastPlaceAt = 0;
            clutchJumpCount = 0;
            clutchFirstTakeoff = true;
            clutchRetryCount = 0;
            clutchMmAvg = 0;
            clutchMmInit = false;
            if (bridgeMode.equals(MODE_SY)) {
                syState = SY_STATE_SETTLE;
                syStateAt = clientTime();
                syCyclePlaced = 0;
                syStartupClicks = true;
                syPrevPos = null;
                syGroundTicks = 0;
                syAirHoldTicks = 0;
                syAirHoldLeft = 0;
                syLastLandingFrac = -1;
            }
        }
    }

    // ===== Sy cycle and coordinates =====

    private void syLanding(LocalPlayer player) {
        boolean grounded = player.onGround();
        if (grounded && !syGround) syUseTick = SY_USE_HOLD_PERIOD_TICKS;
        syGround = grounded;
    }

    private void updateSyCycle(LocalPlayer player) {
        long now = clientTime();
        syLanding(player);

        if (syState == SY_STATE_SETTLE) {
            boolean ready = syStartupClicks
                    ? syCyclePlaced >= SY_CYCLE_BLOCKS
                    : now - sySwingAt >= SY_CYCLE_MS && !syRescue(player);
            if (ready) {
                syDriftAmp = syDriftDeg(player);
                debugLog("D a" + r2(syDriftAmp) + " C" + syCyclePlaced + " L" + r2(syLag(player))
                        + " H" + syAirHoldTicks + " I" + r2(syLastLandingFrac));
                syState = SY_STATE_DRIFT;
                syStateAt = now;
                sySwingAt = now;
                syStartupClicks = false;
                setRotationTarget(syBaseYaw + syDriftAmp, SY_BASE_PITCH, SY_DRIFT_MS);
            }
        } else if (syState == SY_STATE_DRIFT) {
            if (now - syStateAt >= SY_DRIFT_MS) {
                player.setYRot(syBaseYaw + syDriftAmp);
                debugLog("K L" + r2(syLag(player)));
                syCyclePlaced = 0;
                setRotationTarget(syBaseYaw, SY_BASE_PITCH, SY_FLICK_MS);
                syState = SY_STATE_TURN;
                syStateAt = now;
            }
        } else if (syState == SY_STATE_TURN) {
            if (now - syStateAt >= SY_FLICK_MS) {
                syState = SY_STATE_SETTLE;
                syStateAt = now;
                syUseTick = SY_USE_HOLD_PERIOD_TICKS;
                syAirHoldLeft = syAirHoldTicks;
            }
        }
    }

    private double syAxisFrac(LocalPlayer player) {
        Vec3 p = player.position();
        double rad = Math.toRadians(syBaseYaw);
        return Math.abs(-Math.sin(rad)) > 0.5 ? p.x - Math.floor(p.x) : p.z - Math.floor(p.z);
    }

    private double syAxisDir() {
        double rad = Math.toRadians(syBaseYaw);
        return (Math.abs(-Math.sin(rad)) > 0.5 ? Math.sin(rad) : -Math.cos(rad)) > 0.0 ? 1.0 : -1.0;
    }

    @SuppressWarnings("unused")
    private double syAxisPos(Vec3 p) {
        double rad = Math.toRadians(syBaseYaw);
        return p.x * -Math.sin(rad) + p.z * Math.cos(rad);
    }

    private double r2(double v) {
        return Math.round(v * 100) / 100.0;
    }

    private double syLateralOffset(LocalPlayer player) {
        if (syLastCountTarget == null) return 0;
        Vec3 p = player.position();
        double rad = Math.toRadians(syBaseYaw);
        double rx = -Math.cos(rad);
        double rz = -Math.sin(rad);
        double dx = p.x - (Math.floor(syLastCountTarget.x) + 0.5);
        double dz = p.z - (Math.floor(syLastCountTarget.z) + 0.5);
        return dx * rx + dz * rz;
    }

    private float syDriftDeg(LocalPlayer player) {
        double t = syLateralOffset(player) + 0.5;
        if (t < 0.0) t = 0.0;
        if (t > 1.0) t = 1.0;
        return (float) (SY_DRIFT_MIN_DEG + (SY_DRIFT_MAX_DEG - SY_DRIFT_MIN_DEG) * t);
    }

    // ===== Placement, verification and bridge line =====

    private void placeBlock() {
        Vec3 target = raycastTarget();
        if (target != null && bridgeMode.equals(MODE_GREAT_WALL) && !isGreatWallLayer(target, placementFace)) {
            return;
        }
        if (target != null) {
            syPendingFill = target;
            syPendingFillAt = clientTime();
        }
        rightClick();
        clutchLastPlaceAt = clientTime();
        placeCount++;
        if (placeCount >= 3) {
            if (!bridgeMode.equals(MODE_CLUTCH)) releaseSUntil = clientTime() + RELEASE_S_MS;
            placeCount = 0;
        }
    }

    private void verifyFill() {
        if (syPendingFill == null) return;
        long wait = bridgeMode.equals(MODE_CLUTCH) ? CLUTCH_VERIFY_MS : 100;
        if (clientTime() - syPendingFillAt < wait) return;
        boolean filled = !isAirBlock(syPendingFill);
        debugLog("F " + (filled ? "ok" : "AIR") + " " + (int) syPendingFill.x + ","
                + (int) syPendingFill.y + "," + (int) syPendingFill.z);
        if (filled) {
            countSyPlacement(syPendingFill);
        } else if (bridgeMode.equals(MODE_CLUTCH) && bridging && clutchRetryCount < CLUTCH_RETRY_MAX && clutchSideFill()) {
            clutchRetryCount++;
            placeBlock();
            return;
        }
        syPendingFill = null;
    }

    private boolean clutchSideFill() {
        PlacementInfo info = raycastInfo();
        if (info == null) return false;
        String face = info.face();
        if (face == null || face.equals("UP") || face.equals("DOWN")) return false;
        Vec3 target = info.target();
        LocalPlayer player = mc.player;
        if (player == null) return false;
        Vec3 p = player.position();
        if (Math.abs(target.y - (lastGroundY - 1.0)) > 0.5) return false;
        double rad = Math.toRadians(syBaseYaw);
        boolean alongX = Math.abs(-Math.sin(rad)) > 0.5;
        double tLat = alongX ? target.z : target.x;
        double pLat = alongX ? p.z : p.x;
        double tAlong = alongX ? target.x : target.z;
        double pAlong = alongX ? p.x : p.z;
        if (Math.abs(tLat - Math.floor(pLat)) > 0.5) return false;
        if (syAxisDir() * (tAlong - pAlong) > 0.5) return false;
        return isAirBlock(target);
    }

    private double syLag(LocalPlayer player) {
        if (syLastCountTarget == null) return 0;
        Vec3 p = player.position();
        boolean alongX = Math.abs(-Math.sin(Math.toRadians(syBaseYaw))) > 0.5;
        double a = alongX ? Math.floor(p.x) : Math.floor(p.z);
        double b = alongX ? syLastCountTarget.x : syLastCountTarget.z;
        return Math.abs(a - b);
    }

    private boolean syRescue(LocalPlayer player) {
        if (syLastCountTarget == null) return false;
        Vec3 m = player.getDeltaMovement();
        if (m.y >= 0.0) return false;
        Vec3 p = player.position();
        return isAirBlock(new Vec3(Math.floor(p.x), syLastCountTarget.y, Math.floor(p.z)));
    }

    private void countSyPlacement(Vec3 target) {
        syCyclePlaced++;
        syLastCountTarget = target;
    }

    private boolean onBridgeLine(Vec3 target, LocalPlayer player) {
        if (syLastCountTarget != null && Math.abs(target.y - syLastCountTarget.y) > 0.5) return false;
        Vec3 p = player.position();
        double rad = Math.toRadians(syBaseYaw);
        boolean alongX = Math.abs(-Math.sin(rad)) > 0.5;
        double tLat = alongX ? Math.floor(target.z) : Math.floor(target.x);
        double pLat = alongX ? Math.floor(p.z) : Math.floor(p.x);
        return Math.abs(tLat - pLat) < 0.5;
    }

    // ===== Movement, raycast and real-view rotation =====

    private void applyMovement(float forward, float strafe, boolean jumping) {
        float fwd = forward > 0.5f ? 1.0f : (forward < -0.5f ? -1.0f : 0.0f);
        float str = strafe > 0.5f ? 1.0f : (strafe < -0.5f ? -1.0f : 0.0f);
        setPressed("forward", fwd > 0.5f);
        setPressed("back", fwd < -0.5f);
        setPressed("left", str > 0.5f);
        setPressed("right", str < -0.5f);
        setPressed("jump", jumping);
        setClientForward(fwd);
        setClientStrafe(str);
        setClientJump(jumping);
        setClientSneak(false);
    }

    private PlacementInfo raycastInfo() {
        RayHit hit = hostRaycast(4.5);
        if (hit == null || hit.support() == null || hit.face() == null) return null;
        Vec3 support = hit.support();
        String face = hit.face();
        placementFace = face;
        Vec3 target = targetFromFace(support, face);
        if (target == null) return null;
        return new PlacementInfo(target, support, face);
    }

    private Vec3 raycastTarget() {
        PlacementInfo info = raycastInfo();
        if (info == null) {
            logPlaceMiss();
            return null;
        }
        logPlaceHit(info);
        return info.target();
    }

    /** Great Wall allows only two layers: side faces lock the deck at startY-1, top the parapet at startY. */
    private boolean isGreatWallLayer(Vec3 target, String face) {
        int f = faceFromName(face);
        if (f <= 0) return false;
        if (f == 1) return target.y == startY;
        return target.y == startY - 1.0;
    }

    private void logPlaceHit(PlacementInfo info) {
        if (!debug) return;
        Vec3 support = info.support();
        Vec3 target = info.target();
        String face = info.face();
        debugLog("P " + (face == null ? "?" : face.substring(0, 1))
                + " " + (int) support.x + "," + (int) support.y + "," + (int) support.z
                + " " + (int) target.x + "," + (int) target.y + "," + (int) target.z);
    }

    private void logPlaceMiss() {
        if (!debug) return;
        debugLog("M");
    }

    private Vec3 targetFromFace(Vec3 support, String face) {
        if (face == null) return null;
        switch (face.toUpperCase(Locale.ROOT)) {
            case "UP": return new Vec3(support.x, support.y + 1, support.z);
            case "DOWN": return new Vec3(support.x, support.y - 1, support.z);
            case "NORTH": return new Vec3(support.x, support.y, support.z - 1);
            case "SOUTH": return new Vec3(support.x, support.y, support.z + 1);
            case "WEST": return new Vec3(support.x - 1, support.y, support.z);
            case "EAST": return new Vec3(support.x + 1, support.y, support.z);
            default: return null;
        }
    }

    private void setRotationTarget(float targetYaw, float targetPitch, long duration) {
        LocalPlayer player = mc.player;
        if (player == null) return;
        rotationStartYaw = player.getYRot();
        rotationStartPitch = player.getXRot();
        rotationTargetYaw = rotationStartYaw + wrapAngle(targetYaw - rotationStartYaw);
        rotationTargetPitch = clamp(targetPitch, -90.0f, 90.0f);
        rotationStartedAt = clientTime();
        rotationDuration = Math.max(1L, duration);
        rotationActive = true;
    }

    private void applySmoothedRotation() {
        if (!rotationActive) return;
        LocalPlayer player = mc.player;
        if (player == null) return;

        double progress = (double) (clientTime() - rotationStartedAt) / (double) rotationDuration;
        if (progress < 0.0) progress = 0.0;
        if (progress > 1.0) progress = 1.0;

        float desiredYaw = rotationStartYaw + (rotationTargetYaw - rotationStartYaw) * (float) progress;
        float desiredPitch = rotationStartPitch + (rotationTargetPitch - rotationStartPitch) * (float) progress;
        float qYaw = quantizeFrom(rotationStartYaw, desiredYaw);
        float qPitch = quantizeFrom(rotationStartPitch, desiredPitch);

        player.setYRot(qYaw);
        player.setXRot(clamp(qPitch, -90.0f, 90.0f));
        if (progress >= 1.0) rotationActive = false;
    }

    /** 1.20.1 equivalent of Epsilon's mouseQuantum(): the sensitivity grid used by mouse input. */
    private double mouseQuantum() {
        if (mc.options == null) return 0.0;
        double sensitivityFactor = mc.options.sensitivity().get() * 0.6 + 0.2;
        return sensitivityFactor * sensitivityFactor * sensitivityFactor * 1.2;
    }

    private float quantizeFrom(float origin, float value) {
        double quantum = mouseQuantum();
        if (quantum <= 0.0) return value;
        double steps = Math.round((value - origin) / quantum);
        return (float) (origin + steps * quantum);
    }

    private void releaseAll() {
        restorePhysicalKey("forward");
        restorePhysicalKey("back");
        restorePhysicalKey("left");
        restorePhysicalKey("right");
        restorePhysicalKey("jump");
        restorePhysicalKey("use");
        restorePhysicalKey("sneak");
        restorePhysicalKey("sprint");
        setClientForward(0);
        setClientStrafe(0);
        setClientJump(false);
        setClientSneak(false);
        setClientSprinting(false);
    }

    private void restorePhysicalKey(String key) {
        setPressed(key, isPhysicalKeyDown(key));
    }

    private boolean isPhysicalKeyDown(String key) {
        if (mc == null || mc.getWindow() == null) return false;
        KeyMapping mapping = mapping(key);
        if (mapping == null) return false;
        InputConstants.Key bound = mapping.getKey();
        if (bound.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), bound.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), bound.getValue());
    }

    private float wrapAngle(float angle) {
        while (angle > 180.0f) angle -= 360.0f;
        while (angle < -180.0f) angle += 360.0f;
        return angle;
    }

    private float clamp(float value, float min, float max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    // ===== Debug chat output =====

    private String debugPrefix() {
        return "&7[&d" + modeName() + "&7]&r ";
    }

    private void debugLog(String msg) {
        if (!debug || !dbgTake()) return;
        dbgAppend(debugPrefix() + "&7" + msg);
    }

    private void debugWarn(String msg) {
        if (!debug || !dbgTake()) return;
        dbgAppend(debugPrefix() + "&e" + msg);
    }

    private void debugForce(String msg, String color) {
        if (debug) dbgAppend(debugPrefix() + color + msg);
    }

    private void dbgAppend(String colored) {
        if (dbgBufLines == 0) dbgBufAt = clientTime();
        dbgBuf = dbgBufLines == 0 ? colored : dbgBuf + "&r | &r" + colored;
        dbgBufLines++;
        if (dbgBufLines >= 5 && clientTime() - dbgFlushAt >= 200) dbgFlush();
    }

    private void dbgFlush() {
        if (dbgBufLines == 0) return;
        ChatUtil.addMessage(styled(dbgBuf));
        dbgBuf = "";
        dbgBufLines = 0;
        dbgFlushAt = clientTime();
    }

    private void dbgFlushStale() {
        if (dbgBufLines > 0 && clientTime() - dbgBufAt >= 500) dbgFlush();
    }

    private boolean dbgTake() {
        long t = clientTime() / 50;
        if (t != dbgTickAt) {
            dbgTickAt = t;
            dbgTickLines = 0;
        }
        if (dbgTickLines >= 4) return false;
        dbgTickLines++;
        return true;
    }

    private String dbgStateChar() {
        if (phase == PHASE_WALK) return "w";
        if (bridgeMode.equals(MODE_CLUTCH)) return "c";
        if (!bridgeMode.equals(MODE_SY)) return "g";
        if (syState == SY_STATE_TURN) return "k";
        if (syState == SY_STATE_DRIFT) return "d";
        return "b";
    }

    private void dbgRec(LocalPlayer player) {
        if (!debug) return;
        long t = clientTime() / 50;
        if (t == dbgRecAt) return;
        dbgRecAt = t;
        Vec3 p = player.position();
        String head = debugPrefix() + "&7R" + ((clientTime() - bridgeStartMs) / 50) + " " + dbgStateChar();
        String tail = " " + r2(p.x) + "," + r2(p.y) + "," + r2(p.z)
                + " h" + r2(p.y - lastGroundY) + " g" + (player.onGround() ? 1 : 0)
                + " S" + (isPressed("back") ? "+" : "-")
                + " J" + (isPressed("jump") ? "+" : "-")
                + " U" + (physicalRightMouseDown() ? "+" : "-");
        if (!bridgeMode.equals(MODE_SY)) {
            dbgAppend(head + tail);
            return;
        }
        float yawErr = wrapAngle(player.getYRot() - syBaseYaw);
        if (yawErr < 0.0f) yawErr = -yawErr;
        dbgAppend(head
                + " y" + r2(player.getYRot())
                + tail
                + " e" + r2(yawErr)
                + " L" + r2(syLag(player)) + " C" + syCyclePlaced
                + " v" + r2(syDbgSpeed * 100) + " l" + r2(syDbgLanding));
    }

    private Component styled(String text) {
        MutableComponent out = Component.empty();
        ChatFormatting format = null;
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                ChatFormatting f = ChatFormatting.getByCode(Character.toLowerCase(text.charAt(i + 1)));
                if (f != null) {
                    if (buf.length() > 0) {
                        out.append(applyStyle(buf.toString(), format));
                        buf.setLength(0);
                    }
                    format = f;
                    i++;
                    continue;
                }
            }
            buf.append(c);
        }
        out.append(applyStyle(buf.toString(), format));
        return out;
    }

    private MutableComponent applyStyle(String text, ChatFormatting format) {
        return format == null ? Component.literal(text) : Component.literal(text).withStyle(format);
    }

    // ===== Activation and HUD =====

    private boolean promptShown() {
        return activateAt != 0 && clientTime() - activateAt >= Math.min(500L, activationWaitMs());
    }

    private boolean promptReady() {
        return activateAt != 0 && clientTime() - activateAt >= activationWaitMs();
    }

    private long activationWaitMs() {
        return Math.round(activationTimeSetting.getValue().doubleValue() * 1000.0);
    }

    private void updateActivation() {
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null) {
            clearActivation();
            return;
        }
        if (clientTime() < noPromptUntil) {
            clearActivation();
            return;
        }

        Vec3 pos = player.position();
        if (lastActInit) {
            double dx = pos.x - lastActX;
            double dy = pos.y - lastActY;
            double dz = pos.z - lastActZ;
            if (dx * dx + dy * dy + dz * dz > 0.0001) {
                clearActivation();
                lastActInit = false;
                return;
            }
        }
        lastActX = pos.x;
        lastActY = pos.y;
        lastActZ = pos.z;
        lastActInit = true;

        float curYaw = player.getYRot();
        float curPitch = player.getXRot();
        if (hideOnLook && lastActLookInit) {
            if (Math.abs(curYaw - lastActYaw) > 0.01f || Math.abs(curPitch - lastActPitch) > 0.01f) {
                // Hide On Look resets the activation timer only; the candidate face stays visible for aiming.
                activateAt = 0;
                promptRgb = 0xFF5555;
                lastActLookInit = false;
                return;
            }
        }
        lastActYaw = curYaw;
        lastActPitch = curPitch;
        lastActLookInit = true;

        if (isAimingForBridge(player)) {
            if (activateAt == 0) activateAt = clientTime();
            promptRgb = promptReady() ? 0x55FF55 : 0xFF5555;
        } else {
            activateAt = 0;
            promptRgb = 0xFF5555;
        }
    }

    private boolean isAimingForBridge(LocalPlayer player) {
        float pitch = player.getXRot();
        float base = basePitch();
        if (pitch < base - ACTIVATION_PITCH_TOLERANCE || pitch > base + ACTIVATION_PITCH_TOLERANCE) {
            aimPos = null;
            aimFace = -1;
            return false;
        }
        return updateAimFromHit(hostRaycast(4.5));
    }

    private boolean updateAimFromHit(RayHit hit) {
        if (hit == null || hit.support() == null || hit.local() == null || hit.face() == null) {
            aimPos = null;
            aimFace = -1;
            return false;
        }
        aimPos = posFromVec(hit.support());
        aimFace = faceFromName(hit.face());
        return aimPos != null && aimFace >= 0 && isInActivationRegion(hit.local(), aimFace);
    }

    /** Whether the current hit point lies in the same face region drawn by drawActivationFace. */
    private boolean isInActivationRegion(Vec3 local, int face) {
        if (face == 0 || face == 1) {
            return inRange(local.x, ACT_ACROSS_MIN, ACT_ACROSS_MAX)
                    && inRange(local.z, ACT_ACROSS_MIN, ACT_ACROSS_MAX);
        }
        double across = face == 4 || face == 5 ? local.z : local.x;
        return inRange(across, ACT_ACROSS_MIN, ACT_ACROSS_MAX)
                && inRange(local.y, ACT_HEIGHT_MIN, ACT_HEIGHT_MAX);
    }

    private boolean inRange(double value, double min, double max) {
        return value >= min && value <= max;
    }

    private void clearActivation() {
        activateAt = 0;
        aimPos = null;
        aimFace = -1;
    }

    private void updateActivatePromptFade() {
        boolean show = promptShown();
        long now = clientTime();
        long elapsed = promptFadeLastAt == 0 ? 0 : Math.min(100, now - promptFadeLastAt);
        promptFadeLastAt = now;
        float step = elapsed / 200.0f;
        promptAlpha += show ? step : -step;
        if (promptAlpha < 0) promptAlpha = 0;
        if (promptAlpha > 1) promptAlpha = 1;
    }

    private void drawActivatePrompt(DrawContext drawContext) {
        if (promptAlpha < 0.05f) return;
        String text = "Activate?";
        int alpha = (int) (promptAlpha * 255.0f);
        if (alpha < 16) alpha = 16;
        int color = (alpha << 24) | promptRgb;
        float x = mc.getWindow().getGuiScaledWidth() / 2.0f - textRenderer.getWidth(text) / 2.0f;
        float y = mc.getWindow().getGuiScaledHeight() / 2.0f + 10.0f;
        try (Paint paint = new Paint()) {
            paint.setColor(color);
            drawContext.drawString(text, x, y, textRenderer, paint);
        }
    }

    private void drawBridgeCount(DrawContext drawContext) {
        if (!showCount) return;
        if (countLabel == null || countLabelValue != bridgeCount || !bridgeMode.equals(countLabelMode)) {
            countLabel = modeName() + " " + bridgeCount;
            countLabelValue = bridgeCount;
            countLabelMode = bridgeMode;
            countLabelWidth = textRenderer.getWidth(countLabel);
        }
        float x = mc.getWindow().getGuiScaledWidth() / 2.0f - countLabelWidth / 2.0f;
        float y = mc.getWindow().getGuiScaledHeight() / 2.0f + 20.0f;
        try (Paint paint = new Paint()) {
            paint.setColor(0xFFFFFFFF);
            drawContext.drawString(countLabel, x, y, textRenderer, paint);
        }
    }

    /** Single face quad + outline, equivalent to the source scheduler's side fill/outline. */
    private void drawActivationFace(com.mojang.blaze3d.vertex.PoseStack poseStack, int[] pos, int face) {
        double px = pos[0], py = pos[1], pz = pos[2];
        double yMin = py + ACT_HEIGHT_MIN;
        double yMax = py + ACT_HEIGHT_MAX;
        double aMin = ACT_ACROSS_MIN;
        double aMax = ACT_ACROSS_MAX;
        double x1, x2, z1, z2;

        if (face == 5) {
            x1 = x2 = px + 1.005;
            z1 = pz + aMin;
            z2 = pz + aMax;
        } else if (face == 4) {
            x1 = x2 = px - 0.005;
            z1 = pz + 1 - aMax;
            z2 = pz + 1 - aMin;
        } else if (face == 3) {
            z1 = z2 = pz + 1.005;
            x1 = px + 1 - aMax;
            x2 = px + 1 - aMin;
        } else if (face == 2) {
            z1 = z2 = pz - 0.005;
            x1 = px + aMin;
            x2 = px + aMax;
        } else {
            x1 = px + aMin;
            x2 = px + aMax;
            z1 = pz + aMin;
            z2 = pz + aMax;
            yMin = yMax = face == 1 ? py + 1.005 : py - 0.005;
        }

        int r = (promptRgb >> 16) & 0xFF;
        int g = (promptRgb >> 8) & 0xFF;
        int b = promptRgb & 0xFF;
        float visibility = Math.max(promptAlpha, 0.35f);
        int fillAlpha = Math.max(4, (int) (60.0f * visibility));
        int lineAlpha = Math.max(16, (int) (220.0f * visibility));
        // The source draws a single side quad with addFilledSide and its four
        // perimeter edges with addSideOutline, both on an ALWAYS_PASS pipeline.
        AABB box = new AABB(Math.min(x1, x2), Math.min(yMin, yMax), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(yMin, yMax), Math.max(z1, z2));
        Direction direction = Direction.from3DDataValue(face);
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        Color fill = new Color(r, g, b, fillAlpha);
        Color line = new Color(r, g, b, lineAlpha);
        ShaderInstance prevShader = RenderSystem.getShader();
        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        float prevLineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH);
        poseStack.pushPose();
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        try {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.lineWidth(2.0F);
            double[][] corners = faceCorners(box, direction);
            drawFaceQuad(poseStack, corners, fill);
            drawFaceOutline(poseStack, corners, line);
        } finally {
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.lineWidth(prevLineWidth);
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
            RenderSystem.depthMask(prevDepthMask);
            if (prevDepth) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            poseStack.popPose();
        }
    }

    private static double[][] faceCorners(AABB box, Direction direction) {
        double minX = box.minX, maxX = box.maxX;
        double minY = box.minY, maxY = box.maxY;
        double minZ = box.minZ, maxZ = box.maxZ;
        switch (direction) {
            case UP:
                return new double[][]{{minX, maxY, minZ}, {maxX, maxY, minZ}, {maxX, maxY, maxZ}, {minX, maxY, maxZ}};
            case DOWN:
                return new double[][]{{minX, minY, minZ}, {maxX, minY, minZ}, {maxX, minY, maxZ}, {minX, minY, maxZ}};
            case NORTH:
                return new double[][]{{minX, minY, minZ}, {maxX, minY, minZ}, {maxX, maxY, minZ}, {minX, maxY, minZ}};
            case SOUTH:
                return new double[][]{{minX, minY, maxZ}, {maxX, minY, maxZ}, {maxX, maxY, maxZ}, {minX, maxY, maxZ}};
            case WEST:
                return new double[][]{{minX, minY, minZ}, {minX, minY, maxZ}, {minX, maxY, maxZ}, {minX, maxY, minZ}};
            case EAST:
            default:
                return new double[][]{{maxX, minY, minZ}, {maxX, minY, maxZ}, {maxX, maxY, maxZ}, {maxX, maxY, minZ}};
        }
    }

    private static void drawFaceQuad(PoseStack poseStack, double[][] corners, Color color) {
        Matrix4f matrix = poseStack.last().pose();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (double[] corner : corners) {
            faceVertex(builder, matrix, corner, color);
        }
        BufferUploader.drawWithShader(builder.end());
    }

    private static void drawFaceOutline(PoseStack poseStack, double[][] corners, Color color) {
        Matrix4f matrix = poseStack.last().pose();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        builder.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < corners.length; i++) {
            faceVertex(builder, matrix, corners[i], color);
            faceVertex(builder, matrix, corners[(i + 1) % corners.length], color);
        }
        BufferUploader.drawWithShader(builder.end());
    }

    private static void faceVertex(BufferBuilder builder, Matrix4f matrix, double[] corner, Color color) {
        builder.vertex(matrix, (float) corner[0], (float) corner[1], (float) corner[2])
                .color(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha())
                .endVertex();
    }

    // ===== Items, blocks and edge detection =====

    private int faceFromName(String name) {
        if (name == null) return -1;
        switch (name.toUpperCase(Locale.ROOT)) {
            case "DOWN": return 0;
            case "UP": return 1;
            case "NORTH": return 2;
            case "SOUTH": return 3;
            case "WEST": return 4;
            case "EAST": return 5;
            default: return -1;
        }
    }

    private int[] posFromVec(Vec3 vec) {
        return new int[]{floor(vec.x), floor(vec.y), floor(vec.z)};
    }

    private int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private boolean isPlaceableBlock(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) return false;
        String name = itemName(stack);
        return !name.contains("slab") && !name.contains("stairs");
    }

    private int heldBlockCount() {
        LocalPlayer player = mc.player;
        if (player == null) return 0;
        ItemStack held = player.getMainHandItem();
        if (!isPlaceableBlock(held) || held.getCount() <= 0) return 0;
        return held.getCount();
    }

    private int totalBlocks() {
        int total = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = hotbarStack(i);
            if (isPlaceableBlock(stack) && stack.getCount() > 0) total += stack.getCount();
        }
        return total;
    }

    private int findBlockSlot() {
        int best = -1;
        int bestCount = 0;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = hotbarStack(i);
            if (!isPlaceableBlock(stack) || stack.getCount() <= 0) continue;
            if (stack.getCount() > bestCount) {
                best = i;
                bestCount = stack.getCount();
            }
        }
        return best;
    }

    private boolean ensureBlock() {
        if (heldBlockCount() > 0) return true;
        if (!autoSwitch) return false;
        int slot = findBlockSlot();
        if (slot < 0) return false;
        setSelectedSlot(slot);
        return true;
    }

    private boolean isAirBlock(Vec3 pos) {
        if (mc.level == null) return true;
        BlockPos blockPos = new BlockPos(floor(pos.x), floor(pos.y), floor(pos.z));
        BlockState state = mc.level.getBlockState(blockPos);
        return state.isAir();
    }

    private boolean isAtEdge() {
        LocalPlayer player = mc.player;
        if (player == null) return false;
        Vec3 feet = player.position();
        float yaw = (float) Math.toRadians(player.getYRot());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        Vec3 sample = new Vec3(feet.x - fx * 0.3, lastGroundY - 0.5, feet.z - fz * 0.3);
        return isAirBlock(sample);
    }

    // ===== Host adapter layer: Raven ScriptDefaults -> 1.20.1 / OpenZen =====

    private long clientTime() {
        return System.currentTimeMillis();
    }

    private void rightClick() {
        if (bridgeMode.equals(MODE_CLUTCH)) {
            long now = clientTime();
            if (now - lastRightClickAt < 50) return;
            lastRightClickAt = now;
        }
        try {
            Method method = mc.getClass().getDeclaredMethod(
                    ReflectionUtil.getMappedMethodName(mc.getClass(), "startUseItem", "()V"));
            UnsafeUtil.makeAccessible(method);
            method.invoke(mc);
        } catch (IllegalAccessException | NoSuchMethodException | InvocationTargetException ex) {
            throw new RuntimeException(ex);
        }
    }

    private RayHit hostRaycast(double reach) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return null;
        Vec3 eyes = player.position().add(0, player.getEyeHeight(), 0);
        Vec3 to = eyes.add(getLookVec(player.getYRot(), player.getXRot()).scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(eyes, to, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.MISS) return null;
        BlockPos blockPos = hit.getBlockPos();
        Vec3 local = hit.getLocation().subtract(blockPos.getX(), blockPos.getY(), blockPos.getZ());
        return new RayHit(new Vec3(blockPos.getX(), blockPos.getY(), blockPos.getZ()), local,
                faceName(hit.getDirection().get3DDataValue()));
    }

    private Vec3 getLookVec(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cosPitch, -Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);
    }

    private String faceName(int face) {
        switch (face) {
            case 0: return "DOWN";
            case 1: return "UP";
            case 2: return "NORTH";
            case 3: return "SOUTH";
            case 4: return "WEST";
            default: return "EAST";
        }
    }

    private ItemStack hotbarStack(int slot) {
        return mc.player == null ? ItemStack.EMPTY : mc.player.getInventory().getItem(slot);
    }

    private void setSelectedSlot(int slot) {
        if (mc.player != null) mc.player.getInventory().selected = slot;
    }

    private String itemName(ItemStack stack) {
        if (stack.isEmpty()) return "air";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().toLowerCase(Locale.ROOT);
    }

    private boolean physicalRightMouseDown() {
        return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
    }

    private KeyMapping mapping(String key) {
        switch (key) {
            case "forward": return mc.options.keyUp;
            case "back": return mc.options.keyDown;
            case "left": return mc.options.keyLeft;
            case "right": return mc.options.keyRight;
            case "jump": return mc.options.keyJump;
            case "sneak": return mc.options.keyShift;
            case "sprint": return mc.options.keySprint;
            case "use": return mc.options.keyUse;
            default: return null;
        }
    }

    private void setPressed(String key, boolean state) {
        KeyMapping mapping = mapping(key);
        if (mapping != null) mapping.setDown(state);
    }

    private boolean isPressed(String key) {
        KeyMapping mapping = mapping(key);
        return mapping != null && mapping.isDown();
    }

    private void setClientForward(float forward) {
        if (activeInputEvent != null) activeInputEvent.setForward(forward);
    }

    private void setClientStrafe(float strafe) {
        if (activeInputEvent != null) activeInputEvent.setStrafe(strafe);
    }

    private void setClientJump(boolean jump) {
        if (activeInputEvent != null) activeInputEvent.setSprinting(jump);
    }

    private void setClientSneak(boolean sneak) {
        if (!sneak && mc.player != null) mc.player.input.shiftKeyDown = false;
    }

    private void setClientSprinting(boolean sprinting) {
        if (mc.player != null) mc.player.setSprinting(sprinting);
    }

    private record RayHit(Vec3 support, Vec3 local, String face) {
    }

    private record PlacementInfo(Vec3 target, Vec3 support, String face) {
    }
}
