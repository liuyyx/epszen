package shit.zen.epsilon.modules.impl.combat;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.RotationManager;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.modules.impl.combat.EpsilonPacketMine;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.UseItemRayTraceEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.ProjectionUtil;
import shit.zen.utils.render.RenderUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * 1.20.1 port of Epsilon's Zealot Crystal+.
 *
 * <p>Epsilon's worker snapshot/damage model is kept intact; the 26.2-only rotation,
 * render and inventory infrastructure is expressed with OpenZen's RotationHandler,
 * RenderUtil, ProjectionUtil and the Epsilon inventory adapters. Settings keep their
 * original names and defaults.</p>
 */
public class EpsilonZealotCrystalPlus extends Module {

    public static EpsilonZealotCrystalPlus INSTANCE;

    // General
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false);
    private final BooleanSetting animals = new BooleanSetting("Animals", false);
    private final NumberSetting maxTargets = new NumberSetting("Max Targets", 4, 1, 10, 1);
    private final NumberSetting targetRange = new NumberSetting("Target Range", 16.0, 0.0, 32.0, 0.5);
    private final NumberSetting yawSpeed = new NumberSetting("Yaw Speed", 45.0, 5.0, 180.0, 5.0);
    private final NumberSetting placeRotationRange = new NumberSetting("Place Rotation Range", 0.0, 0.0, 180.0, 5.0);
    private final NumberSetting breakRotationRange = new NumberSetting("Break Rotation Range", 90.0, 0.0, 180.0, 5.0);
    private final BooleanSetting eatingPause = new BooleanSetting("Eating Pause", false);
    private final NumberSetting updateDelay = new NumberSetting("Update Delay", 5, 0, 250, 1);
    private final NumberSetting globalDelay = new NumberSetting("Global Delay", 1_000_000, 1_000, 10_000_000, 1_000);

    // Force Place
    private final NumberSetting forcePlaceHealth = new NumberSetting("Force Place Health", 8.0, 0.0, 20.0, 0.5);
    private final NumberSetting forcePlaceArmorRate = new NumberSetting("Force Place Armor Rate", 3, 0, 25, 1);
    private final NumberSetting forcePlaceMinDamage = new NumberSetting("Force Place Min Damage", 1.5, 0.0, 10.0, 0.25);
    private final NumberSetting forcePlaceMotion = new NumberSetting("Force Place Motion", 4.0, 0.0, 10.0, 0.25);
    private final NumberSetting forcePlaceBalance = new NumberSetting("Force Place Balance", -1.0, -10.0, 10.0, 0.25);
    private final BooleanSetting forcePlaceWhileSwording = new BooleanSetting("Force Place While Swording", false);

    // Calculation
    private final BooleanSetting assumeInstantMine = new BooleanSetting("Assume Instant Mine", true);
    private final NumberSetting noSuicide = new NumberSetting("No Suicide", 2.0, 0.0, 20.0, 0.25);
    private final NumberSetting wallRange = new NumberSetting("Wall Range", 3.0, 0.0, 8.0, 0.1);
    private final BooleanSetting motionPredict = new BooleanSetting("Motion Predict", true);
    private final NumberSetting predictTicks = new NumberSetting("Predict Ticks", 8, 0, 20, 1, motionPredict::getValue);
    private final ModeSetting damagePriority = new ModeSetting("Damage Priority", MODE_EFFICIENT, MODE_AGGRESSIVE).withDefault(MODE_EFFICIENT);
    private final ModeSetting armorMode = new ModeSetting("Armor Mode", MODE_ARMOR_NONE, MODE_ARMOR_PPPP, MODE_ARMOR_PPBP).withDefault(MODE_ARMOR_NONE);
    private final BooleanSetting lethalOverride = new BooleanSetting("Lethal Override", true);
    private final NumberSetting lethalThresholdAddition = new NumberSetting("Lethal Threshold Addition", 0.5, -5.0, 5.0, 0.1, lethalOverride::getValue);
    private final NumberSetting lethalMaxSelfDamage = new NumberSetting("Lethal Max Self Damage", 16.0, 0.0, 20.0, 0.25, lethalOverride::getValue);
    private final NumberSetting safeMaxTargetDamageReduction = new NumberSetting("Safe Max Target Damage Reduction", 1.0, 0.0, 10.0, 0.1);
    private final NumberSetting safeMinSelfDamageReduction = new NumberSetting("Safe Min Self Damage Reduction", 2.0, 0.0, 10.0, 0.1);
    private final NumberSetting collidingCrystalExtraSelfDamageThreshold = new NumberSetting(
            "Colliding Crystal Extra Self Damage Threshold", 4.0, 0.0, 10.0, 0.1);

    // Place
    private final ModeSetting placeMode = new ModeSetting("Place Mode", MODE_OFF, MODE_SINGLE, MODE_MULTI).withDefault(MODE_SINGLE);
    private final ModeSetting packetPlace = new ModeSetting("Packet Place", MODE_PACKET_OFF, MODE_PACKET_WEAK, MODE_PACKET_STRONG).withDefault(MODE_PACKET_WEAK);
    private final BooleanSetting spamPlace = new BooleanSetting("Spam Place", false);
    private final ModeSetting placeSwitchMode = new ModeSetting("Place Switch Mode", MODE_SWITCH_OFF, MODE_SWITCH_LEGIT, MODE_SWITCH_GHOST).withDefault(MODE_SWITCH_OFF);
    private final BooleanSetting placeSwing = new BooleanSetting("Place Swing", false);
    private final ModeSetting placeSideBypass = new ModeSetting("Place Side Bypass", MODE_BYPASS_UP, MODE_BYPASS_DOWN, MODE_BYPASS_CLOSEST).withDefault(MODE_BYPASS_UP);
    private final NumberSetting placeMinDamage = new NumberSetting("Place Min Damage", 5.0, 0.0, 20.0, 0.25);
    private final NumberSetting placeMaxSelfDamage = new NumberSetting("Place Max Self Damage", 6.0, 0.0, 20.0, 0.25);
    private final NumberSetting placeBalance = new NumberSetting("Place Balance", -3.0, -10.0, 10.0, 0.25);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", 50, 0, 500, 1);
    private final NumberSetting placeRange = new NumberSetting("Place Range", 5.0, 0.0, 8.0, 0.1);
    private final ModeSetting placeRangeMode = new ModeSetting("Place Range Mode", MODE_FEET, MODE_EYES).withDefault(MODE_FEET);

    // Break
    private final ModeSetting breakMode = new ModeSetting("Break Mode", MODE_OFF, MODE_TARGET, MODE_OWN, MODE_SMART, MODE_ALL).withDefault(MODE_SMART);
    private final BooleanSetting bbtt = new BooleanSetting("2B2T", false);
    private final NumberSetting bbttFactor = new NumberSetting("2B2T Factor", 200, 0, 1000, 25, bbtt::getValue);
    private final ModeSetting packetBreak = new ModeSetting("Packet Break", MODE_OFF, MODE_TARGET, MODE_OWN, MODE_SMART, MODE_ALL)
            .withDefault(MODE_TARGET).withVisibility(() -> !bbtt.getValue());
    private final NumberSetting ownTimeout = new NumberSetting("Own Timeout", 100, 0, 2000, 25,
            () -> breakMode.is(MODE_OWN) || packetBreak.is(MODE_OWN));
    private final ModeSetting antiWeakness = new ModeSetting("Anti Weakness", MODE_SWITCH_OFF, MODE_SWITCH_LEGIT, MODE_SWITCH_GHOST).withDefault(MODE_SWITCH_OFF);
    private final NumberSetting swapDelay = new NumberSetting("Swap Delay", 0, 0, 20, 1);
    private final NumberSetting breakMinDamage = new NumberSetting("Break Min Damage", 4.0, 0.0, 20.0, 0.25);
    private final NumberSetting breakMaxSelfDamage = new NumberSetting("Break Max Self Damage", 8.0, 0.0, 20.0, 0.25);
    private final NumberSetting breakBalance = new NumberSetting("Break Balance", -4.0, -10.0, 10.0, 0.25);
    private final NumberSetting breakDelay = new NumberSetting("Break Delay", 100, 0, 500, 1);
    private final NumberSetting breakRange = new NumberSetting("Break Range", 5.0, 0.0, 8.0, 0.1);
    private final ModeSetting breakRangeMode = new ModeSetting("Break Range Mode", MODE_FEET, MODE_EYES).withDefault(MODE_FEET);

    // Render
    private final ModeSetting swingMode = new ModeSetting("Swing Mode", MODE_SWING_NONE, MODE_SWING_CLIENT, MODE_SWING_PACKET).withDefault(MODE_SWING_CLIENT);
    private final ModeSetting swingHand = new ModeSetting("Swing Hand", MODE_HAND_AUTO, MODE_HAND_OFF, MODE_HAND_MAIN).withDefault(MODE_HAND_AUTO);
    private final ModeSetting renderPredict = new ModeSetting("Render Predict", MODE_OFF, MODE_SINGLE, MODE_MULTI).withDefault(MODE_OFF);
    private final ModeSetting hudInfo = new ModeSetting("Hud Info", MODE_HUD_OFF, MODE_HUD_SPEED, MODE_HUD_TARGET,
            MODE_HUD_DAMAGE, MODE_HUD_CALC).withDefault(MODE_HUD_SPEED);
    private final NumberSetting filledAlpha = new NumberSetting("Filled Alpha", 63, 0, 255, 1);
    private final NumberSetting outlineAlpha = new NumberSetting("Outline Alpha", 200, 0, 255, 1);
    private final BooleanSetting renderTargetDamage = new BooleanSetting("Target Damage", true);
    private final BooleanSetting renderSelfDamage = new BooleanSetting("Self Damage", true);
    private final ColorSetting renderColor = new ColorSetting("Render Color", new Color(255, 150, 120, 255));
    private final NumberSetting outlineWidth = new NumberSetting("Outline Width", 3.0, 1.0, 10.0, 0.5);
    private final NumberSetting movingLength = new NumberSetting("Moving Length", 400, 0, 1000, 50);
    private final NumberSetting fadeLength = new NumberSetting("Fade Length", 200, 0, 1000, 50);

    private long lastPlaceTime;
    private long lastBreakTime;
    private long lastSnapshotTime;
    private long lastExplosionSampleTime;
    private final Map<Long, Long> placedPosMap = new HashMap<>();
    private final Map<Integer, Long> crystalSpawnMap = new HashMap<>();
    private final Map<Integer, Long> attackedCrystalMap = new HashMap<>();
    private final Map<Long, Long> attackedPosMap = new HashMap<>();
    private long lastSwapTime;
    private long lastActiveTime;
    private LivingEntity target;

    private final Object workerSignal = new Object();
    private final Thread workerThread = new Thread(this::workerLoop, "Zealot+");
    private volatile SnapshotData pendingSnapshot;
    private volatile SnapshotData latestSnapshot;
    private volatile AsyncResult asyncResult = AsyncResult.EMPTY;
    private volatile PlaceInfo cachedRotationPlaceInfo;
    private volatile PlaceInfo cachedPlaceInfo;
    private volatile BreakPlan cachedRotationBreakPlan;
    private volatile BreakPlan cachedBreakPlan;
    private volatile List<BlockPos> cachedRawPosList = List.of();
    private volatile long rawPosListExpireAt;

    private BlockPos renderBlockPos;
    private Vec3 renderPrevPos;
    private Vec3 renderCurrentPos;
    private Vec3 renderLastRenderedPos;
    private long renderMoveStartTime;
    private long renderFadeStartTime;
    private float renderScale;
    private float renderDamage;
    private float renderSelfDamageValue;
    private boolean renderHasTarget;

    private final Deque<Integer> explosionSamples = new ArrayDeque<>();
    private int explosionsThisWindow;

    // ClientboundAddEntityPacket is dispatched before the entity enters the world,
    // so packet break requests are queued here and flushed on the following tick.
    private final Queue<PendingPacketBreak> pendingPacketBreaks = new ConcurrentLinkedQueue<>();

    // All Level / module state queries for this cache run on the main thread in
    // captureSnapshot(); the worker only reads this concurrent map.
    private final ResistantBlockCache resistantBlockCache = new ResistantBlockCache(true);
    private long resistantCacheExpireAt;

    private Rot2f desiredRotation;
    private Rot2f managedRotation;
    private Rotation appliedRotation;

    private static final int EXPLOSION_SAMPLE_SIZE = 8;
    private static final float DOUBLE_SIZE = 12.0f;
    private static final float DAMAGE_FACTOR = 42.0f;

    private static final String MODE_OFF = "Off";
    private static final String MODE_SINGLE = "Single";
    private static final String MODE_MULTI = "Multi";
    private static final String MODE_TARGET = "Target";
    private static final String MODE_OWN = "Own";
    private static final String MODE_SMART = "Smart";
    private static final String MODE_ALL = "All";
    private static final String MODE_EFFICIENT = "Efficient";
    private static final String MODE_AGGRESSIVE = "Aggressive";
    private static final String MODE_ARMOR_NONE = "None";
    private static final String MODE_ARMOR_PPPP = "PPPP";
    private static final String MODE_ARMOR_PPBP = "PPBP";
    private static final String MODE_PACKET_OFF = "Off";
    private static final String MODE_PACKET_WEAK = "Weak";
    private static final String MODE_PACKET_STRONG = "Strong";
    private static final String MODE_SWITCH_OFF = "Off";
    private static final String MODE_SWITCH_LEGIT = "Legit";
    private static final String MODE_SWITCH_GHOST = "Ghost";
    private static final String MODE_BYPASS_UP = "Up";
    private static final String MODE_BYPASS_DOWN = "Down";
    private static final String MODE_BYPASS_CLOSEST = "Closest";
    private static final String MODE_FEET = "Feet";
    private static final String MODE_EYES = "Eyes";
    private static final String MODE_SWING_NONE = "None";
    private static final String MODE_SWING_CLIENT = "Client";
    private static final String MODE_SWING_PACKET = "Packet";
    private static final String MODE_HAND_AUTO = "Auto";
    private static final String MODE_HAND_OFF = "OffHand";
    private static final String MODE_HAND_MAIN = "MainHand";
    private static final String MODE_HUD_OFF = "Off";
    private static final String MODE_HUD_SPEED = "Speed";
    private static final String MODE_HUD_TARGET = "Target";
    private static final String MODE_HUD_DAMAGE = "Damage";
    private static final String MODE_HUD_CALC = "CalculationTime";

    public EpsilonZealotCrystalPlus() {
        super("Zealot Crystal+", Category.COMBAT);
        INSTANCE = this;
        workerThread.setDaemon(true);
        workerThread.start();
    }

    @Override
    public void onEnable() {
        super.onEnable();
        lastPlaceTime = 0L;
        lastBreakTime = 0L;
        lastSnapshotTime = 0L;
        lastExplosionSampleTime = 0L;
        placedPosMap.clear();
        crystalSpawnMap.clear();
        attackedCrystalMap.clear();
        attackedPosMap.clear();
        explosionSamples.clear();
        explosionsThisWindow = 0;
        pendingPacketBreaks.clear();
        resistantBlockCache.clear();
        resistantCacheExpireAt = 0L;
        lastSwapTime = 0L;
        lastActiveTime = 0L;
        target = null;
        pendingSnapshot = null;
        latestSnapshot = null;
        asyncResult = AsyncResult.EMPTY;
        cachedRotationPlaceInfo = null;
        cachedPlaceInfo = null;
        cachedRotationBreakPlan = null;
        cachedBreakPlan = null;
        clearRotation();
        resetRenderState();
        signalWorker();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        placedPosMap.clear();
        crystalSpawnMap.clear();
        attackedCrystalMap.clear();
        attackedPosMap.clear();
        pendingSnapshot = null;
        latestSnapshot = null;
        asyncResult = AsyncResult.EMPTY;
        cachedRotationPlaceInfo = null;
        cachedPlaceInfo = null;
        cachedRotationBreakPlan = null;
        cachedBreakPlan = null;
        target = null;
        explosionSamples.clear();
        explosionsThisWindow = 0;
        pendingPacketBreaks.clear();
        resistantBlockCache.clear();
        resistantCacheExpireAt = 0L;
        clearRotation();
        resetRenderState();
        signalWorker();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            pendingPacketBreaks.clear();
            return;
        }
        processPendingPacketBreaks();
        updateTimeouts();
        updateExplosionSamples();
        stepDesiredRotation();
        if (isEatingPaused()) return;

        SnapshotData snapshot = captureSnapshotIfNeeded();
        AsyncResult result = asyncResult;
        BreakPlan preBreak = getValidBreakPlan(cachedRotationBreakPlan);
        PlaceInfo prePlace = getValidPlaceInfo(cachedRotationPlaceInfo, false);
        target = resolveCurrentTarget(result, prePlace);

        boolean acted = false;
        BreakPlan actionBreak = getActionBreakPlan();
        if (!breakMode.is(MODE_OFF) && passed(lastBreakTime, breakDelay.getValue().doubleValue()) && actionBreak != null) {
            acted = breakDirect(actionBreak);
        }

        PlaceInfo actionPlace = getActionPlaceInfo();
        if (!acted && !placeMode.is(MODE_OFF) && passed(lastPlaceTime, placeDelay.getValue().doubleValue())
                && actionPlace != null && shouldAttemptPlace(actionPlace)) {
            acted = placeDirect(actionPlace, false);
        }

        if (!acted && (snapshot == null || (preBreak == null && prePlace == null && actionBreak == null && actionPlace == null))) {
            if (System.currentTimeMillis() - lastActiveTime > 250L) {
                deactivateRenderTarget();
                clearRotation();
            }
        }
    }

    private void processPendingPacketBreaks() {
        if (!isEnabled()) {
            pendingPacketBreaks.clear();
            return;
        }
        PendingPacketBreak pending;
        while ((pending = pendingPacketBreaks.poll()) != null) {
            BreakPlan plan = new BreakPlan(null, pending.entityId(), pending.pos(),
                    pending.selfDamage(), pending.targetDamage());
            breakDirect(plan);
        }
    }

    @EventTarget
    public void onReceivePacket(ReceivePacketEvent event) {
        if (mc.player == null || mc.level == null || !isEnabled()) return;

        if (event.getPacket() instanceof ClientboundAddEntityPacket addPacket
                && addPacket.getType() == EntityType.END_CRYSTAL) {
            handleSpawnPacket(addPacket);
        } else if (event.getPacket() instanceof ClientboundSoundPacket soundPacket
                && soundPacket.getSound().value() == SoundEvents.GENERIC_EXPLODE) {
            handleExplosionPacket(soundPacket);
        }
    }

    /** Re-arm the managed rotation after RotationHandler's low-priority tick has run. */
    @EventTarget(0)
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || !isEnabled()) return;
        if (desiredRotation == null || managedRotation == null) return;
        setManagedRotation(managedRotation.getYaw(), managedRotation.getPitch());
    }

    /** Placement and break ray traces must use the same angles as the outgoing packet. */
    @EventTarget(0)
    public void onUseItemRayTrace(UseItemRayTraceEvent event) {
        if (desiredRotation == null || managedRotation == null) return;
        event.setYaw(managedRotation.getYaw());
        event.setPitch(managedRotation.getPitch());
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) return;

        renderTargetPredictions(event.poseStack());

        if (renderPrevPos == null || renderCurrentPos == null) return;

        float moveDelta = toDelta(renderMoveStartTime, movingLength.getValue().intValue());
        Vec3 renderPos = renderPrevPos.add(renderCurrentPos.subtract(renderPrevPos).scale(easeOutQuart(moveDelta)));

        float fadeDelta = toDelta(renderFadeStartTime, fadeLength.getValue().intValue());
        renderScale = renderHasTarget ? easeOutCubic(fadeDelta) : 1.0f - easeInCubic(fadeDelta);
        if (renderScale <= 0.01f) return;

        double halfSize = 0.5 * renderScale;
        AABB box = new AABB(
                renderPos.x - halfSize, renderPos.y - halfSize, renderPos.z - halfSize,
                renderPos.x + halfSize, renderPos.y + halfSize, renderPos.z + halfSize
        );
        Color base = renderColor.getValue();
        Color filled = new Color(base.getRed(), base.getGreen(), base.getBlue(),
                Mth.clamp((int) (filledAlpha.getValue().intValue() * renderScale), 0, 255));
        Color outline = new Color(base.getRed(), base.getGreen(), base.getBlue(),
                Mth.clamp((int) (outlineAlpha.getValue().intValue() * renderScale), 0, 255));

        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        AABB relative = box.move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        if (filledAlpha.getValue().intValue() > 0) {
            RenderUtil.drawFilledColoredBox(relative, event.poseStack(), filled, filled);
        }
        if (outlineAlpha.getValue().intValue() > 0) {
            RenderSystem.lineWidth(Mth.clamp(outlineWidth.getValue().floatValue(), 1.0f, 10.0f));
            RenderUtil.drawColoredBox(relative, event.poseStack(), outline, outline);
            RenderSystem.lineWidth(1.0f);
        }
        renderLastRenderedPos = renderPos;
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (mc.player == null || renderPrevPos == null || renderCurrentPos == null) return;
        if (!renderTargetDamage.getValue() && !renderSelfDamage.getValue()) return;

        float moveDelta = toDelta(renderMoveStartTime, movingLength.getValue().intValue());
        Vec3 renderPos = renderPrevPos.add(renderCurrentPos.subtract(renderPrevPos).scale(easeOutQuart(moveDelta)));
        shit.zen.utils.math.Vector2f screenPos = ProjectionUtil.project(
                renderPos.x, renderPos.y, renderPos.z, event.partialTick());
        if (screenPos == null) return;
        if (screenPos.x < 0.0f || screenPos.y < 0.0f
                || screenPos.x > mc.getWindow().getGuiScaledWidth()
                || screenPos.y > mc.getWindow().getGuiScaledHeight()) {
            return;
        }

        StringBuilder text = new StringBuilder();
        if (renderTargetDamage.getValue()) {
            text.append(String.format(Locale.ROOT, "%.1f", renderDamage));
        }
        if (renderSelfDamage.getValue()) {
            if (!text.isEmpty()) text.append('/');
            text.append(String.format(Locale.ROOT, "%.1f", renderSelfDamageValue));
        }
        if (text.isEmpty()) return;

        String label = text.toString();
        int alpha = Mth.clamp((int) (220 * renderScale), 0, 255);
        int color = (alpha << 24) | 0x00FFFFFF;
        int x = Math.round(screenPos.x - mc.font.width(label) / 2.0f);
        int y = Math.round(screenPos.y - mc.font.lineHeight / 2.0f);
        event.guiGraphics().drawString(mc.font, label, x, y, color, true);
    }

    public String getInfo() {
        switch (hudInfo.getValue()) {
            case MODE_HUD_OFF:
                return "";
            case MODE_HUD_SPEED:
                return String.format(Locale.ROOT, "%.1f", getExplosionSpeed());
            case MODE_HUD_TARGET: {
                LivingEntity currentTarget = target;
                if (currentTarget == null && asyncResult.primaryTarget() != null) {
                    currentTarget = asyncResult.primaryTarget().entity();
                }
                return currentTarget != null ? currentTarget.getName().getString() : "None";
            }
            case MODE_HUD_DAMAGE: {
                PlaceInfo info = getValidPlaceInfo(cachedPlaceInfo, false);
                if (info == null) info = getValidPlaceInfo(cachedRotationPlaceInfo, false);
                return info != null
                        ? String.format(Locale.ROOT, "%.1f/%.1f", info.targetDamage(), info.selfDamage())
                        : "0.0/0.0";
            }
            case MODE_HUD_CALC:
                return String.format(Locale.ROOT, "%.2f ms", asyncResult.calculationNanos() / 1_000_000.0);
            default:
                return "";
        }
    }

    // ---------------------------------------------------------------- rotation

    private void setDesiredRotation(Rot2f rotation) {
        if (rotation == null) return;
        desiredRotation = rotation;
        if (managedRotation == null) {
            managedRotation = currentRotation();
        }
        stepDesiredRotation();
    }

    private void stepDesiredRotation() {
        if (desiredRotation == null || mc.player == null) return;
        if (managedRotation == null) managedRotation = currentRotation();

        float speed = Mth.clamp((float) getRotationSpeed(), 0.0f, 180.0f);
        float yaw = Rotation.moveTowards(managedRotation.getYaw(), desiredRotation.getYaw(), speed);
        float pitch = Rotation.moveTowards(Mth.clamp(managedRotation.getPitch(), -90.0f, 90.0f),
                Mth.clamp(desiredRotation.getPitch(), -90.0f, 90.0f), speed);
        managedRotation = new Rot2f(yaw, pitch);
        setManagedRotation(yaw, pitch);
    }

    private void setManagedRotation(float yaw, float pitch) {
        Rotation rotation = new Rotation(yaw, Mth.clamp(pitch, -90.0f, 90.0f));
        RotationHandler.setTargetRotation(rotation);
        RotationHandler.isRotating = true;
        appliedRotation = rotation;
    }

    private void clearRotation() {
        desiredRotation = null;
        managedRotation = null;
        if (appliedRotation != null && RotationHandler.targetRotation == appliedRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        appliedRotation = null;
    }

    private Rot2f currentRotation() {
        if (managedRotation != null) return managedRotation;
        return new Rot2f(RotationManager.INSTANCE.getYaw(), RotationManager.INSTANCE.getPitch());
    }

    private double getRotationSpeed() {
        return Math.max(1.8, yawSpeed.getValue().doubleValue());
    }

    private float getRotationDelta(Rot2f from, Rot2f to) {
        float yawDiff = Math.abs(Mth.wrapDegrees(to.getYaw() - from.getYaw()));
        float pitchDiff = Math.abs(to.getPitch() - from.getPitch());
        return (float) Math.hypot(yawDiff, pitchDiff);
    }

    // ---------------------------------------------------------------- worker

    private void workerLoop() {
        long lastProcessedId = Long.MIN_VALUE;

        while (!Thread.currentThread().isInterrupted()) {
            try {
                if (!isEnabled()) {
                    waitForSignal(100L, 0);
                    continue;
                }

                SnapshotData snapshot = pendingSnapshot;
                if (snapshot == null) {
                    waitForSignal(50L, 0);
                    continue;
                }
                if (snapshot.id() == lastProcessedId) {
                    waitForSignal(0L, (int) Math.max(1L, snapshot.settings().globalDelayNanos()));
                    continue;
                }

                lastProcessedId = snapshot.id();
                long start = System.nanoTime();
                asyncResult = evaluateSnapshot(snapshot, start);
                cachedRotationPlaceInfo = asyncResult.rotationPlaceInfo();
                cachedPlaceInfo = asyncResult.placeInfo();
                cachedRotationBreakPlan = asyncResult.rotationBreakPlan();
                cachedBreakPlan = asyncResult.breakPlan();
                waitForSignal(0L, (int) Math.max(1L, snapshot.settings().globalDelayNanos()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable t) {
                logger.warn("Error in ZealotCrystalPlus worker loop", t);
                try {
                    waitForSignal(100L, 0);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void waitForSignal(long millis, int nanos) throws InterruptedException {
        long normalizedMillis = Math.max(0L, millis);
        int normalizedNanos = Math.max(0, nanos);
        if (normalizedNanos >= 1_000_000) {
            normalizedMillis += normalizedNanos / 1_000_000L;
            normalizedNanos %= 1_000_000;
        }

        synchronized (workerSignal) {
            if (normalizedMillis > 0L || normalizedNanos > 0) {
                workerSignal.wait(normalizedMillis, normalizedNanos);
            } else {
                workerSignal.wait(1L);
            }
        }
    }

    private void signalWorker() {
        synchronized (workerSignal) {
            workerSignal.notifyAll();
        }
    }

    private SnapshotData captureSnapshotIfNeeded() {
        if (!passed(lastSnapshotTime, updateDelay.getValue().doubleValue()) && latestSnapshot != null) {
            return latestSnapshot;
        }
        lastSnapshotTime = System.currentTimeMillis();
        SnapshotData snapshot = captureSnapshot();
        latestSnapshot = snapshot;
        pendingSnapshot = snapshot;
        signalWorker();
        return snapshot;
    }

    private SnapshotData captureSnapshot() {
        if (mc.player == null || mc.level == null) return SnapshotData.EMPTY;

        long now = System.currentTimeMillis();
        if (now >= resistantCacheExpireAt) {
            resistantBlockCache.clear();
            resistantCacheExpireAt = now + 500L;
        }
        boolean instantMineAssumed = assumeInstantMine.getValue();
        // Level and module state may only be queried on the main thread: resolve
        // the block positions the worker requested since the previous snapshot.
        resistantBlockCache.resolvePending(mc.level, instantMineAssumed);

        SettingsSnapshot settings = new SettingsSnapshot(
                globalDelay.getValue().longValue(),
                noSuicide.getValue().floatValue(),
                placeMaxSelfDamage.getValue().floatValue(),
                breakMaxSelfDamage.getValue().floatValue(),
                placeMinDamage.getValue().floatValue(),
                breakMinDamage.getValue().floatValue(),
                placeBalance.getValue().floatValue(),
                breakBalance.getValue().floatValue(),
                forcePlaceMinDamage.getValue().floatValue(),
                forcePlaceBalance.getValue().floatValue(),
                lethalOverride.getValue(),
                lethalThresholdAddition.getValue().floatValue(),
                lethalMaxSelfDamage.getValue().floatValue(),
                safeMaxTargetDamageReduction.getValue().floatValue(),
                safeMinSelfDamageReduction.getValue().floatValue(),
                collidingCrystalExtraSelfDamageThreshold.getValue().floatValue(),
                damagePriority.getValue(),
                armorMode.getValue(),
                placeSideBypass.getValue(),
                packetPlace.getValue(),
                breakMode.getValue(),
                packetBreak.getValue()
        );

        SelfSnapshot self = captureSelfSnapshot(mc.player, settings.armorMode());
        List<TargetSnapshot> targets = captureTargets(settings.armorMode());
        if (targets.isEmpty()) {
            return new SnapshotData(System.nanoTime(), settings, self, List.of(), List.of(), List.of(),
                    ResistantBlockCache.EMPTY, System.currentTimeMillis());
        }

        List<BlockPos> placePositions = List.copyOf(capturePlacePositions());
        List<CrystalSnapshot> crystals = List.copyOf(captureCrystals());
        // Support blocks gate the player-above-crystal damage branch, so resolve
        // them here rather than leaving them to the worker's deferred lookup.
        for (BlockPos pos : placePositions) {
            resistantBlockCache.resolveNow(pos.asLong(), mc.level, instantMineAssumed);
        }
        for (CrystalSnapshot crystal : crystals) {
            Vec3 pos = crystal.pos();
            resistantBlockCache.resolveNow(
                    BlockPos.containing(pos.x, pos.y - 1.0, pos.z).asLong(), mc.level, instantMineAssumed);
        }

        return new SnapshotData(
                System.nanoTime(),
                settings,
                self,
                List.copyOf(targets),
                placePositions,
                crystals,
                resistantBlockCache,
                System.currentTimeMillis()
        );
    }

    private SelfSnapshot captureSelfSnapshot(Player player, String armorMode) {
        return new SelfSnapshot(
                player,
                player.position(),
                player.getEyePosition(),
                player.getBoundingBox(),
                getTotalHealth(player),
                player.hasEffect(MobEffects.WEAKNESS)
                        && (!player.hasEffect(MobEffects.DAMAGE_BOOST) || player.getEffect(MobEffects.DAMAGE_BOOST) == null
                        || player.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier() <= 0),
                isToolLike(player.getMainHandItem()),
                player.getMainHandItem().is(ItemTags.SWORDS),
                DamageReductionData.fromEntity(player, armorMode),
                mc.level.getLevelData().getDifficulty(),
                currentRotation()
        );
    }

    private List<TargetSnapshot> captureTargets(String armorMode) {
        if (mc.player == null || mc.level == null) return List.of();

        int ticks = motionPredict.getValue() ? predictTicks.getValue().intValue() : 0;
        double rangeSq = targetRange.getValue().doubleValue() * targetRange.getValue().doubleValue();
        List<LivingEntity> acquired = new ArrayList<>();
        if (players.getValue() || mobs.getValue() || animals.getValue()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof LivingEntity living) || living == mc.player) continue;
                if (living instanceof Player player && EpsilonClientSetting.INSTANCE != null
                        && EpsilonClientSetting.INSTANCE.isFriendly(player)) continue;
                boolean allowed;
                if (living instanceof Player) {
                    allowed = players.getValue();
                } else if (living instanceof Animal) {
                    allowed = animals.getValue();
                } else if (living instanceof Mob) {
                    allowed = mobs.getValue();
                } else {
                    allowed = false;
                }
                if (!allowed) continue;
                if (living.position().y <= -64.0) continue;
                if (mc.player.distanceToSqr(living) > rangeSq) continue;
                acquired.add(living);
            }
        }
        acquired.sort(Comparator.comparingDouble(mc.player::distanceToSqr));
        if (acquired.size() > maxTargets.getValue().intValue()) {
            acquired = new ArrayList<>(acquired.subList(0, maxTargets.getValue().intValue()));
        }

        List<TargetSnapshot> list = new ArrayList<>(acquired.size());
        for (LivingEntity living : acquired) {
            list.add(buildTargetSnapshot(living, ticks, armorMode));
        }
        return List.copyOf(list);
    }

    private TargetSnapshot buildTargetSnapshot(LivingEntity entity, int ticks, String armorMode) {
        double motionX = Mth.clamp(entity.getX() - entity.xo, -0.6, 0.6);
        double motionY = Mth.clamp(entity.getY() - entity.yo, -0.5, 0.5);
        double motionZ = Mth.clamp(entity.getZ() - entity.zo, -0.6, 0.6);

        AABB entityBox = entity.getBoundingBox();
        AABB targetBox = entityBox;
        for (int tick = 0; tick <= ticks; tick++) {
            AABB moved = canMove(entity, targetBox, motionX, motionY, motionZ);
            if (moved == null) moved = canMove(entity, targetBox, motionX, 0.0, motionZ);
            if (moved == null) moved = canMove(entity, targetBox, 0.0, motionY, 0.0);
            if (moved == null) break;
            targetBox = moved;
        }

        Vec3 motion = new Vec3(
                targetBox.minX - entityBox.minX,
                targetBox.minY - entityBox.minY,
                targetBox.minZ - entityBox.minZ
        );
        Vec3 currentPos = entity.position();
        return new TargetSnapshot(
                entity,
                currentPos.add(motion),
                targetBox,
                currentPos,
                motion,
                getTotalHealth(entity),
                entity instanceof Player,
                getRealSpeed(entity),
                getMinArmorRate(entity),
                DamageReductionData.fromEntity(entity, armorMode)
        );
    }

    private List<BlockPos> capturePlacePositions() {
        List<BlockPos> rawPosList = getRawPosList();
        if (rawPosList.isEmpty()) return rawPosList;

        List<Entity> collidingEntities = getCollidingEntities();
        List<BlockPos> list = new ArrayList<>();
        for (BlockPos pos : rawPosList) {
            if (!checkPlaceCollision(pos, collidingEntities)) continue;
            list.add(pos);
        }
        return list;
    }

    private List<CrystalSnapshot> captureCrystals() {
        if (mc.player == null || mc.level == null) return List.of();

        long current = System.currentTimeMillis();
        List<CrystalSnapshot> list = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive()) continue;

            boolean breakable = !bbtt.getValue() || current - getSpawnTime(crystal) >= bbttFactor.getValue().longValue();
            breakable = breakable && checkBreakRange(crystal.position());

            list.add(new CrystalSnapshot(
                    crystal,
                    crystal.getId(),
                    crystal.position(),
                    crystal.getBoundingBox(),
                    breakable,
                    placedPosMap.containsKey(toLong(crystal.getX(), crystal.getY() - 1.0, crystal.getZ()))
            ));
        }
        return List.copyOf(list);
    }

    private AsyncResult evaluateSnapshot(SnapshotData snapshot, long startTime) {
        if (snapshot.targets().isEmpty()) {
            return new AsyncResult(snapshot.id(), null, null, null, null, null, System.nanoTime() - startTime);
        }

        PlaceInfo rotationPlaceInfo = evaluatePlace(snapshot, false);
        PlaceInfo placeInfo = evaluatePlace(snapshot, true);
        BreakPlan rotationBreakPlan = evaluateBreak(snapshot, rotationPlaceInfo, false);
        BreakPlan breakPlan = evaluateBreak(snapshot, placeInfo, true);
        TargetSnapshot primary = placeInfo != null
                ? snapshot.targets().stream().filter(info -> info.entity() == placeInfo.target()).findFirst().orElse(snapshot.targets().get(0))
                : (rotationPlaceInfo != null
                ? snapshot.targets().stream().filter(info -> info.entity() == rotationPlaceInfo.target()).findFirst().orElse(snapshot.targets().get(0))
                : snapshot.targets().get(0));

        return new AsyncResult(snapshot.id(), rotationPlaceInfo, placeInfo, rotationBreakPlan, breakPlan,
                primary, System.nanoTime() - startTime);
    }

    private PlaceInfo evaluatePlace(SnapshotData snapshot, boolean requireRotation) {
        if (snapshot.placePositions().isEmpty() || snapshot.self() == null) return null;

        PlaceChoice max = new PlaceChoice();
        PlaceChoice safe = new PlaceChoice();
        PlaceChoice lethal = new PlaceChoice();

        for (BlockPos pos : snapshot.placePositions()) {
            if (requireRotation && !checkPlaceRotation(pos, snapshot.self().currentRotation())) continue;

            AABB placeBox = getCrystalPlaceBox(pos);
            Vec3 crystalPos = getCrystalPos(pos);

            float selfDamage = calcDamage(snapshot.self(), crystalPos, snapshot.resistantBlocks());
            float collidingDamage = calcCollidingCrystalDamage(snapshot, placeBox);
            float adjustedDamage = Math.max(selfDamage,
                    collidingDamage - snapshot.settings().collidingCrystalExtraSelfDamageThreshold());

            if (snapshot.self().totalHealth() - adjustedDamage <= snapshot.settings().noSuicide()) continue;
            if (snapshot.self().totalHealth() - collidingDamage <= snapshot.settings().noSuicide()) continue;
            if (!snapshot.settings().lethalOverride() && adjustedDamage > snapshot.settings().placeMaxSelfDamage())
                continue;

            for (TargetSnapshot targetInfo : snapshot.targets()) {
                if (targetInfo.box().intersects(placeBox)) continue;
                float targetDamage = calcDamage(targetInfo, crystalPos, snapshot.resistantBlocks(),
                        snapshot.self().difficulty());

                if (snapshot.settings().lethalOverride()
                        && targetDamage - targetInfo.totalHealth() > snapshot.settings().lethalThresholdAddition()
                        && selfDamage < lethal.selfDamage
                        && selfDamage <= snapshot.settings().lethalMaxSelfDamage()) {
                    lethal.update(targetInfo.entity(), pos, adjustedDamage, targetDamage);
                }

                if (adjustedDamage > snapshot.settings().placeMaxSelfDamage()) continue;

                float minDamage = shouldForcePlace(snapshot.self(), targetInfo)
                        ? snapshot.settings().forcePlaceMinDamage() : snapshot.settings().placeMinDamage();
                float balance = shouldForcePlace(snapshot.self(), targetInfo)
                        ? snapshot.settings().forcePlaceBalance() : snapshot.settings().placeBalance();

                if (targetDamage < minDamage || targetDamage - adjustedDamage < balance) continue;

                float score = score(snapshot.settings().damagePriority(), adjustedDamage, targetDamage);
                float maxScore = score(snapshot.settings().damagePriority(), max.selfDamage, max.targetDamage);
                if (score > maxScore) {
                    max.update(targetInfo.entity(), pos, adjustedDamage, targetDamage);
                } else if (max.targetDamage - targetDamage <= snapshot.settings().safeMaxTargetDamageReduction()
                        && max.selfDamage - adjustedDamage >= snapshot.settings().safeMinSelfDamageReduction()) {
                    safe.update(targetInfo.entity(), pos, adjustedDamage, targetDamage);
                }
            }
        }

        if (max.targetDamage - safe.targetDamage > snapshot.settings().safeMaxTargetDamageReduction()
                || max.selfDamage - safe.selfDamage <= snapshot.settings().safeMinSelfDamageReduction()) {
            safe.clear();
        }

        PlaceChoice choice = lethal.takeValid();
        if (choice == null) choice = safe.takeValid();
        if (choice == null) choice = max.takeValid();
        if (choice == null) return null;

        Vec3 eyePos = snapshot.self().eyePos();
        Direction side;
        Vec3 hitVec;
        switch (snapshot.settings().placeSideBypass()) {
            case MODE_BYPASS_UP:
                side = Direction.UP;
                hitVec = new Vec3(choice.blockPos.getX() + 0.5, choice.blockPos.getY() + 1.0, choice.blockPos.getZ() + 0.5);
                break;
            case MODE_BYPASS_DOWN:
                side = Direction.DOWN;
                hitVec = new Vec3(choice.blockPos.getX() + 0.5, choice.blockPos.getY(), choice.blockPos.getZ() + 0.5);
                break;
            case MODE_BYPASS_CLOSEST:
                side = calcDirection(eyePos, Vec3.atCenterOf(choice.blockPos));
                hitVec = new Vec3(
                        choice.blockPos.getX() + 0.5 + side.getStepX() * 0.5,
                        choice.blockPos.getY() + 0.5 + side.getStepY() * 0.5,
                        choice.blockPos.getZ() + 0.5 + side.getStepZ() * 0.5
                );
                break;
            default:
                side = Direction.UP;
                hitVec = Vec3.atCenterOf(choice.blockPos).add(0.0, 0.5, 0.0);
                break;
        }
        return new PlaceInfo(choice.target, choice.blockPos, choice.selfDamage, choice.targetDamage,
                side, hitVec, RotationUtils.calculate(hitVec));
    }

    private static float score(String priority, float selfDamage, float targetDamage) {
        if (MODE_AGGRESSIVE.equals(priority)) return targetDamage;
        return targetDamage - selfDamage;
    }

    private BreakPlan evaluateBreak(SnapshotData snapshot, PlaceInfo placeInfo, boolean requireRotation) {
        if (snapshot.crystals().isEmpty() || snapshot.self() == null) return null;

        List<CrystalSnapshot> crystalList = new ArrayList<>();
        for (CrystalSnapshot crystal : snapshot.crystals()) {
            if (!crystal.breakable()) continue;
            if (requireRotation && !checkCrystalRotation(crystal.pos(), breakRotationRange.getValue().doubleValue(),
                    snapshot.self().currentRotation())) continue;
            crystalList.add(crystal);
        }
        if (crystalList.isEmpty()) return null;

        CrystalSnapshot crystal;
        String breakModeValue = snapshot.settings().breakMode();
        if (MODE_OWN.equals(breakModeValue)) {
            CrystalSnapshot targetCrystal = getTargetCrystal(placeInfo, crystalList);
            crystal = targetCrystal != null ? targetCrystal
                    : evaluateBestBreak(snapshot, crystalList.stream().filter(CrystalSnapshot::ownPlaced).toList());
        } else if (MODE_TARGET.equals(breakModeValue)) {
            crystal = getTargetCrystal(placeInfo, crystalList);
        } else if (MODE_SMART.equals(breakModeValue)) {
            CrystalSnapshot targetCrystal = getTargetCrystal(placeInfo, crystalList);
            crystal = targetCrystal != null ? targetCrystal : evaluateBestBreak(snapshot, crystalList);
        } else if (MODE_ALL.equals(breakModeValue)) {
            Entity ref = placeInfo != null ? placeInfo.target() : snapshot.self().player();
            crystal = crystalList.stream().min(Comparator.comparingDouble(info -> ref.distanceToSqr(info.entity()))).orElse(null);
        } else {
            crystal = null;
        }

        if (crystal == null) return null;
        float selfDamage = calcDamage(snapshot.self(), crystal.pos(), snapshot.resistantBlocks());
        float targetDamage = 0.0f;
        if (!snapshot.targets().isEmpty()) {
            targetDamage = calcDamage(snapshot.targets().get(0), crystal.pos(), snapshot.resistantBlocks(),
                    snapshot.self().difficulty());
        }
        return new BreakPlan(crystal.entity(), crystal.id(), crystal.pos(), selfDamage, targetDamage);
    }

    private CrystalSnapshot evaluateBestBreak(SnapshotData snapshot, List<CrystalSnapshot> crystalList) {
        if (crystalList.isEmpty()) return null;

        BreakChoice max = new BreakChoice();
        BreakChoice safe = new BreakChoice();
        BreakChoice lethal = new BreakChoice();

        for (CrystalSnapshot crystal : crystalList) {
            float selfDamage = calcDamage(snapshot.self(), crystal.pos(), snapshot.resistantBlocks());
            if (snapshot.self().totalHealth() - selfDamage <= snapshot.settings().noSuicide()) continue;
            if (!snapshot.settings().lethalOverride() && selfDamage > snapshot.settings().breakMaxSelfDamage())
                continue;

            for (TargetSnapshot targetInfo : snapshot.targets()) {
                float targetDamage = calcDamage(targetInfo, crystal.pos(), snapshot.resistantBlocks(),
                        snapshot.self().difficulty());
                if (snapshot.settings().lethalOverride()
                        && targetDamage - targetInfo.totalHealth() > snapshot.settings().lethalThresholdAddition()
                        && selfDamage < lethal.selfDamage
                        && selfDamage <= snapshot.settings().lethalMaxSelfDamage()) {
                    lethal.update(crystal, selfDamage, targetDamage);
                }

                if (selfDamage > snapshot.settings().breakMaxSelfDamage()) continue;

                float minDamage = shouldForcePlace(snapshot.self(), targetInfo)
                        ? snapshot.settings().forcePlaceMinDamage() : snapshot.settings().breakMinDamage();
                float balance = shouldForcePlace(snapshot.self(), targetInfo)
                        ? snapshot.settings().forcePlaceBalance() : snapshot.settings().breakBalance();
                if (targetDamage < minDamage || targetDamage - selfDamage < balance) continue;

                float score = score(snapshot.settings().damagePriority(), selfDamage, targetDamage);
                float maxScore = score(snapshot.settings().damagePriority(), max.selfDamage, max.targetDamage);
                if (score > maxScore) {
                    max.update(crystal, selfDamage, targetDamage);
                } else if (max.targetDamage - targetDamage <= snapshot.settings().safeMaxTargetDamageReduction()
                        && max.selfDamage - selfDamage >= snapshot.settings().safeMinSelfDamageReduction()) {
                    safe.update(crystal, selfDamage, targetDamage);
                }
            }
        }

        if (max.targetDamage - safe.targetDamage > snapshot.settings().safeMaxTargetDamageReduction()
                || max.selfDamage - safe.selfDamage <= snapshot.settings().safeMinSelfDamageReduction()) {
            safe.clear();
        }

        BreakChoice choice = lethal.takeValid();
        if (choice == null) choice = safe.takeValid();
        if (choice == null) choice = max.takeValid();
        return choice != null ? choice.crystal : null;
    }

    private float calcCollidingCrystalDamage(SnapshotData snapshot, AABB placeBox) {
        float max = 0.0f;
        for (CrystalSnapshot crystal : snapshot.crystals()) {
            if (!placeBox.intersects(crystal.box())) continue;
            float damage = calcDamage(snapshot.self(), crystal.pos(), snapshot.resistantBlocks());
            if (damage > max) max = damage;
        }
        return max;
    }

    private boolean shouldForcePlace(SelfSnapshot self, TargetSnapshot targetInfo) {
        return (!forcePlaceWhileSwording.getValue() || !self.swording())
                && (targetInfo.totalHealth() <= forcePlaceHealth.getValue().floatValue()
                || targetInfo.speed() >= forcePlaceMotion.getValue().doubleValue()
                || targetInfo.minArmorRate() <= forcePlaceArmorRate.getValue().intValue());
    }

    // ---------------------------------------------------------------- actions

    private LivingEntity resolveCurrentTarget(AsyncResult result, PlaceInfo prePlace) {
        LivingEntity candidate = prePlace != null ? prePlace.target()
                : result.primaryTarget() != null ? result.primaryTarget().entity() : null;
        // Snapshot acquisition already excludes allies; re-check here so a stale
        // async result or a newly friended player can never become the active target.
        if (candidate instanceof Player player && EpsilonClientSetting.INSTANCE != null
                && EpsilonClientSetting.INSTANCE.isFriendly(player)) {
            return null;
        }
        return candidate;
    }

    private PlaceInfo getValidPlaceInfo(PlaceInfo placeInfo) {
        return getValidPlaceInfo(placeInfo, true);
    }

    private PlaceInfo getValidPlaceInfo(PlaceInfo placeInfo, boolean requirePlaceable) {
        if (placeInfo == null || mc.player == null || mc.level == null) return null;
        if (placeDistanceSq(mc.player, placeInfo.hitVec().x, placeInfo.hitVec().y, placeInfo.hitVec().z)
                > placeRange.getValue().doubleValue() * placeRange.getValue().doubleValue()) {
            return null;
        }
        if (!isCrystalSupport(placeInfo.blockPos())) return null;
        return !requirePlaceable || isPlaceable(placeInfo.blockPos()) ? placeInfo : null;
    }

    private BreakPlan getValidBreakPlan(BreakPlan breakPlan) {
        if (breakPlan == null || mc.level == null) return null;
        Entity entity = mc.level.getEntity(breakPlan.entityId());
        if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive()) return null;
        if (!checkBreakRange(crystal.position())) return null;
        return new BreakPlan(crystal, crystal.getId(), crystal.position(), breakPlan.selfDamage(), breakPlan.targetDamage());
    }

    private PlaceInfo getActionPlaceInfo() {
        PlaceInfo action = getValidPlaceInfo(cachedPlaceInfo, true);
        if (action != null) return action;

        PlaceInfo fallback = getValidPlaceInfo(cachedRotationPlaceInfo, true);
        if (fallback != null && checkPlaceRotation(fallback.blockPos())) return fallback;
        return null;
    }

    private BreakPlan getActionBreakPlan() {
        BreakPlan action = getValidBreakPlan(cachedBreakPlan);
        if (action != null) return action;

        BreakPlan fallback = getValidBreakPlan(cachedRotationBreakPlan);
        if (fallback != null && checkCrystalRotation(fallback.pos(), breakRotationRange.getValue().doubleValue())) return fallback;
        return null;
    }

    private boolean placeDirect(PlaceInfo placeInfo, boolean ignoreTimer) {
        Player player = mc.player;
        if (player == null) return false;
        if (!ignoreTimer && !passed(lastPlaceTime, placeDelay.getValue().doubleValue())) return false;

        FindItemResult crystals = InvUtils.findInHotbar(Items.END_CRYSTAL);
        if (!crystals.found()) return false;

        InteractionHand hand = crystals.getHand();
        if (hand == InteractionHand.MAIN_HAND && crystals.slot() != player.getInventory().selected && crystals.slot() != 40) {
            switch (placeSwitchMode.getValue()) {
                case MODE_SWITCH_OFF:
                    return false;
                case MODE_SWITCH_LEGIT:
                    InvUtils.swap(crystals.slot(), false);
                    lastSwapTime = System.currentTimeMillis();
                    break;
                case MODE_SWITCH_GHOST:
                    InvUtils.swap(crystals.slot(), true);
                    lastSwapTime = System.currentTimeMillis();
                    break;
                default:
                    return false;
            }
        }

        InteractionHand finalHand = hand;
        BlockHitResult hitResult = new BlockHitResult(placeInfo.hitVec(), placeInfo.side(), placeInfo.blockPos(), false);
        setDesiredRotation(placeInfo.rotation());

        InteractionResult result = mc.gameMode.useItemOn(mc.player, finalHand, hitResult);
        boolean success = result.consumesAction();
        if (success) {
            if (placeSwing.getValue()) doSwing(resolveSwingHand(true));
            placedPosMap.put(placeInfo.blockPos().asLong(), System.currentTimeMillis() + ownTimeout.getValue().longValue());
            lastPlaceTime = System.currentTimeMillis();
            lastActiveTime = System.currentTimeMillis();
            target = placeInfo.target();
            updateRenderTarget(placeInfo.blockPos(), placeInfo.targetDamage(), placeInfo.selfDamage());
        } else {
            clearRotation();
            deactivateRenderTarget();
        }
        InvUtils.swapBack();
        return true;
    }

    private boolean breakDirect(BreakPlan breakPlan) {
        if (breakPlan == null) return false;
        if (!placeSwitchMode.is(MODE_SWITCH_GHOST) && !antiWeakness.is(MODE_SWITCH_GHOST)
                && System.currentTimeMillis() - lastSwapTime < swapDelay.getValue().longValue() * 50L) {
            return false;
        }
        if (mc.player == null || mc.level == null) return false;

        if (mc.player.hasEffect(MobEffects.WEAKNESS) && !isHoldingTool()) {
            switch (antiWeakness.getValue()) {
                case MODE_SWITCH_OFF:
                    return false;
                case MODE_SWITCH_LEGIT:
                case MODE_SWITCH_GHOST:
                    int weaponSlot = findWeaponSlot();
                    if (weaponSlot == -1) return false;
                    InvUtils.swap(weaponSlot, antiWeakness.is(MODE_SWITCH_GHOST));
                    lastSwapTime = System.currentTimeMillis();
                    break;
                default:
                    return false;
            }
        }

        setDesiredRotation(RotationUtils.calculate(breakPlan.pos()));

        Entity current = mc.level.getEntity(breakPlan.entityId());
        if (!(current instanceof EndCrystal currentCrystal) || !currentCrystal.isAlive()
                || !checkBreakRange(currentCrystal.position())) {
            InvUtils.swapBack();
            clearRotation();
            deactivateRenderTarget();
            return true;
        }

        mc.gameMode.attack(mc.player, currentCrystal);
        doSwing(resolveSwingHand(false));
        lastBreakTime = System.currentTimeMillis();
        lastActiveTime = System.currentTimeMillis();
        attackedCrystalMap.put(currentCrystal.getId(), System.currentTimeMillis() + 1000L);
        attackedPosMap.put(BlockPos.containing(currentCrystal.position()).asLong(), System.currentTimeMillis() + 1000L);
        updateRenderTarget(currentCrystal.blockPosition().below(), breakPlan.targetDamage(), breakPlan.selfDamage());

        PlaceInfo placeInfo = getActionPlaceInfo();
        if (MODE_PACKET_STRONG.equals(packetPlace.getValue()) && placeInfo != null
                && crystalPlaceBoxIntersects(placeInfo.blockPos(), currentCrystal.getBoundingBox())) {
            placeDirect(placeInfo, true);
        }
        InvUtils.swapBack();
        return true;
    }

    private void handleSpawnPacket(ClientboundAddEntityPacket packet) {
        crystalSpawnMap.put(packet.getId(), System.currentTimeMillis());
        SnapshotData snapshot = latestSnapshot;
        if (snapshot == null || snapshot.targets().isEmpty() || bbtt.getValue() || snapshot.self() == null) return;

        Vec3 crystalPos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
        if (!checkBreakRange(crystalPos) || !checkCrystalRotation(crystalPos, breakRotationRange.getValue().doubleValue())) return;
        PlaceInfo placeInfo = getActionPlaceInfo();
        if (placeInfo == null) placeInfo = getValidPlaceInfo(cachedRotationPlaceInfo, false);
        if (placeInfo == null) return;

        boolean shouldBreak;
        String packetBreakMode = packetBreak.getValue();
        if (MODE_TARGET.equals(packetBreakMode)) {
            shouldBreak = crystalPlaceBoxIntersects(placeInfo.blockPos(), getCrystalBoundingBox(crystalPos));
        } else if (MODE_OWN.equals(packetBreakMode)) {
            shouldBreak = crystalPlaceBoxIntersects(placeInfo.blockPos(), getCrystalBoundingBox(crystalPos))
                    || (placedPosMap.containsKey(toLong(packet.getX(), packet.getY() - 1.0, packet.getZ()))
                    && checkBreakDamage(snapshot, crystalPos));
        } else if (MODE_SMART.equals(packetBreakMode)) {
            shouldBreak = crystalPlaceBoxIntersects(placeInfo.blockPos(), getCrystalBoundingBox(crystalPos))
                    || checkBreakDamage(snapshot, crystalPos);
        } else if (MODE_ALL.equals(packetBreakMode)) {
            shouldBreak = true;
        } else {
            shouldBreak = false;
        }
        if (!shouldBreak) return;

        float selfDamage = calcDamage(snapshot.self(), crystalPos, snapshot.resistantBlocks());
        float targetDamage = snapshot.targets().isEmpty() ? 0.0f
                : calcDamage(snapshot.targets().get(0), crystalPos, snapshot.resistantBlocks(),
                        snapshot.self().difficulty());
        // ClientboundAddEntityPacket is handled before packet.handle(), so the
        // crystal is not in the world yet. Flush this request on the next tick.
        pendingPacketBreaks.add(new PendingPacketBreak(packet.getId(), crystalPos, selfDamage, targetDamage));
    }

    private void handleExplosionPacket(ClientboundSoundPacket packet) {
        Vec3 soundPos = new Vec3(packet.getX(), packet.getY(), packet.getZ());
        if (attackedPosMap.containsKey(BlockPos.containing(soundPos).asLong())) {
            explosionsThisWindow++;
        }

        PlaceInfo placeInfo = getValidPlaceInfo(cachedPlaceInfo);
        if (placeInfo != null) {
            Vec3 placePos = getCrystalPos(placeInfo.blockPos());
            if (placePos.distanceToSqr(soundPos) <= 144.0) {
                clearSpawnMaps();
                if (MODE_PACKET_WEAK.equals(packetPlace.getValue()) || MODE_PACKET_STRONG.equals(packetPlace.getValue())) {
                    placeDirect(placeInfo, true);
                }
                return;
            }
        }

        if (mc.player != null && mc.player.distanceToSqr(soundPos) <= 144.0) {
            clearSpawnMaps();
        }
    }

    private void clearSpawnMaps() {
        placedPosMap.clear();
        crystalSpawnMap.clear();
        attackedCrystalMap.clear();
        attackedPosMap.clear();
    }

    private boolean checkBreakDamage(SnapshotData snapshot, Vec3 crystalPos) {
        if (snapshot.self() == null) return false;
        float selfDamage = calcDamage(snapshot.self(), crystalPos, snapshot.resistantBlocks());
        if (snapshot.self().totalHealth() - selfDamage <= snapshot.settings().noSuicide()) return false;

        for (TargetSnapshot targetInfo : snapshot.targets()) {
            float targetDamage = calcDamage(targetInfo, crystalPos, snapshot.resistantBlocks(),
                    snapshot.self().difficulty());
            if (snapshot.settings().lethalOverride()
                    && targetDamage - targetInfo.totalHealth() > snapshot.settings().lethalThresholdAddition()
                    && selfDamage <= snapshot.settings().lethalMaxSelfDamage()) {
                return true;
            }
            if (selfDamage > snapshot.settings().breakMaxSelfDamage()) continue;
            float minDamage = shouldForcePlace(snapshot.self(), targetInfo)
                    ? snapshot.settings().forcePlaceMinDamage() : snapshot.settings().breakMinDamage();
            float balance = shouldForcePlace(snapshot.self(), targetInfo)
                    ? snapshot.settings().forcePlaceBalance() : snapshot.settings().breakBalance();
            if (targetDamage >= minDamage && targetDamage - selfDamage >= balance) return true;
        }
        return false;
    }

    private CrystalSnapshot getTargetCrystal(PlaceInfo placeInfo, List<CrystalSnapshot> crystalList) {
        if (placeInfo == null) return null;
        for (CrystalSnapshot crystal : crystalList) {
            if (crystalPlaceBoxIntersects(placeInfo.blockPos(), crystal.box())) return crystal;
        }
        return null;
    }

    // ---------------------------------------------------------------- damage

    private float calcDamage(SelfSnapshot self, Vec3 crystalPos, ResistantBlockCache resistantBlocks) {
        return calcDamage(self.pos(), self.box(), self.reduction(), true, self.difficulty(), crystalPos, resistantBlocks);
    }

    private float calcDamage(TargetSnapshot target, Vec3 crystalPos, ResistantBlockCache resistantBlocks,
                             Difficulty difficulty) {
        return calcDamage(target.pos(), target.box(), target.reduction(), target.player(), difficulty,
                crystalPos, resistantBlocks);
    }

    private float calcDamage(Vec3 entityPos, AABB entityBox, DamageReductionData reduction, boolean playerEntity,
                             Difficulty difficulty, Vec3 crystalPos, ResistantBlockCache resistantBlocks) {
        if (playerEntity && difficulty == Difficulty.PEACEFUL) return 0.0f;

        float damage;
        BlockPos supportPos = BlockPos.containing(crystalPos.x, crystalPos.y - 1.0, crystalPos.z);
        if (playerEntity && crystalPos.y - entityPos.y > 1.5652173822904127 && resistantBlocks.isResistant(supportPos.asLong())) {
            damage = 1.0f;
        } else {
            damage = calcRawDamage(entityPos, entityBox, crystalPos, resistantBlocks);
        }
        if (playerEntity) damage = applyDifficultyDamage(difficulty, damage);
        return reduction.apply(damage);
    }

    private float calcRawDamage(Vec3 entityPos, AABB entityBox, Vec3 crystalPos,
                                ResistantBlockCache resistantBlocks) {
        float scaledDist = (float) (entityPos.distanceTo(crystalPos) / DOUBLE_SIZE);
        if (scaledDist > 1.0f) return 0.0f;

        float factor = (1.0f - scaledDist) * getExposureAmount(entityBox, crystalPos, resistantBlocks);
        return (factor * factor + factor) * DAMAGE_FACTOR + 1.0f;
    }

    private float getExposureAmount(AABB entityBox, Vec3 explosionPos, ResistantBlockCache resistantBlocks) {
        double width = entityBox.maxX - entityBox.minX;
        double height = entityBox.maxY - entityBox.minY;
        double gridMultiplierXZ = 1.0 / (width * 2.0 + 1.0);
        double gridMultiplierY = 1.0 / (height * 2.0 + 1.0);
        double gridXZ = width * gridMultiplierXZ;
        double gridY = height * gridMultiplierY;
        int sizeXZ = Mth.floor(1.0 / gridMultiplierXZ);
        int sizeY = Mth.floor(1.0 / gridMultiplierY);
        double xzOffset = (1.0 - gridMultiplierXZ * sizeXZ) / 2.0;

        int total = 0;
        int count = 0;
        for (int yIndex = 0; yIndex <= sizeY; yIndex++) {
            for (int xIndex = 0; xIndex <= sizeXZ; xIndex++) {
                for (int zIndex = 0; zIndex <= sizeXZ; zIndex++) {
                    double x = gridXZ * xIndex + xzOffset + entityBox.minX;
                    double y = gridY * yIndex + entityBox.minY;
                    double z = gridXZ * zIndex + xzOffset + entityBox.minZ;
                    total++;
                    if (!rayTraceResistant(new Vec3(x, y, z), explosionPos, resistantBlocks)) count++;
                }
            }
        }
        return total == 0 ? 0.0f : count / (float) total;
    }

    private boolean rayTraceResistant(Vec3 from, Vec3 to, ResistantBlockCache resistantBlocks) {
        int x = Mth.floor(from.x);
        int y = Mth.floor(from.y);
        int z = Mth.floor(from.z);
        int endX = Mth.floor(to.x);
        int endY = Mth.floor(to.y);
        int endZ = Mth.floor(to.z);

        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;

        int stepX = dx > 0.0 ? 1 : (dx < 0.0 ? -1 : 0);
        int stepY = dy > 0.0 ? 1 : (dy < 0.0 ? -1 : 0);
        int stepZ = dz > 0.0 ? 1 : (dz < 0.0 ? -1 : 0);

        double tMaxX = intBound(from.x, dx);
        double tMaxY = intBound(from.y, dy);
        double tMaxZ = intBound(from.z, dz);
        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);

        for (int i = 0; i < 200; i++) {
            if (resistantBlocks.isResistant(BlockPos.asLong(x, y, z))) return true;
            if (x == endX && y == endY && z == endZ) break;

            if (tMaxX < tMaxY) {
                if (tMaxX < tMaxZ) {
                    x += stepX;
                    tMaxX += tDeltaX;
                } else {
                    z += stepZ;
                    tMaxZ += tDeltaZ;
                }
            } else {
                if (tMaxY < tMaxZ) {
                    y += stepY;
                    tMaxY += tDeltaY;
                } else {
                    z += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }
        }
        return false;
    }

    private double intBound(double s, double ds) {
        if (ds > 0.0) return (Math.floor(s + 1.0) - s) / ds;
        if (ds < 0.0) return (s - Math.floor(s)) / -ds;
        return Double.POSITIVE_INFINITY;
    }

    private float applyDifficultyDamage(Difficulty difficulty, float damage) {
        switch (difficulty) {
            case PEACEFUL:
                return 0.0f;
            case EASY:
                return Math.min(damage * 0.5f + 1.0f, damage);
            case HARD:
                return damage * 1.5f;
            default:
                return damage;
        }
    }

    // ---------------------------------------------------------------- world queries

    private List<BlockPos> getRawPosList() {
        long now = System.currentTimeMillis();
        List<BlockPos> cached = cachedRawPosList;
        if (now < rawPosListExpireAt) return cached;
        cached = buildRawPosList();
        cachedRawPosList = cached;
        rawPosListExpireAt = now + 60L;
        return cached;
    }

    private List<BlockPos> buildRawPosList() {
        if (mc.player == null || mc.level == null) return List.of();

        List<BlockPos> list = new ArrayList<>();
        double range = placeRange.getValue().doubleValue();
        double rangeSq = range * range;
        double wallRangeSq = wallRange.getValue().doubleValue() * wallRange.getValue().doubleValue();
        int floor = Mth.floor(range);
        int ceil = Mth.ceil(range);
        Vec3 feetPos = mc.player.position();
        Vec3 eyePos = mc.player.getEyePosition();

        int feetX = Mth.floor(feetPos.x);
        int feetY = Mth.floor(feetPos.y);
        int feetZ = Mth.floor(feetPos.z);

        for (int x = feetX - floor; x <= feetX + ceil; x++) {
            for (int z = feetZ - floor; z <= feetZ + ceil; z++) {
                for (int y = feetY - floor; y <= feetY + ceil; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!mc.level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) continue;

                    double crystalX = x + 0.5;
                    double crystalY = y + 1.0;
                    double crystalZ = z + 0.5;
                    if (placeDistanceSq(mc.player, crystalX, crystalY, crystalZ) > rangeSq) continue;
                    if (!isPotentialPlacePosition(pos)) continue;

                    double feetDistSq = feetPos.distanceToSqr(crystalX, crystalY, crystalZ);
                    if (feetDistSq > wallRangeSq
                            && !canSeePointFrom(eyePos, new Vec3(crystalX, crystalY + 1.7, crystalZ))) {
                        continue;
                    }
                    list.add(pos);
                }
            }
        }

        list.sort(Comparator.comparingDouble((BlockPos pos) -> pos.distToCenterSqr(feetX, feetY, feetZ)).reversed());
        return list;
    }

    private List<Entity> getCollidingEntities() {
        if (mc.player == null || mc.level == null) return List.of();

        List<Entity> colliding = new ArrayList<>();
        double rangeSq = placeRange.getValue().doubleValue() * placeRange.getValue().doubleValue();
        int feetX = Mth.floor(mc.player.getX());
        int feetY = Mth.floor(mc.player.getY());
        int feetZ = Mth.floor(mc.player.getZ());
        boolean single = placeMode.is(MODE_SINGLE);

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!entity.isAlive()) continue;
            double adjustedRange = Mth.ceil(rangeSq)
                    - Math.ceil((entity.getBbWidth() / 2.0f) * (entity.getBbWidth() / 2.0f) * 2.0f);
            double dist = entity.distanceToSqr(feetX + 0.5, feetY + 0.5, feetZ + 0.5);
            if (dist > adjustedRange) continue;

            if (!(entity instanceof EndCrystal crystal)) {
                colliding.add(entity);
            } else if (!single || !checkBreakRange(crystal.position())) {
                colliding.add(entity);
            }
        }
        return colliding;
    }

    private boolean checkPlaceCollision(BlockPos pos, List<Entity> collidingEntities) {
        double minX = pos.getX() + 0.001;
        double minY = pos.getY() + 1.0;
        double minZ = pos.getZ() + 0.001;
        double maxX = pos.getX() + 0.999;
        double maxY = pos.getY() + 3.0;
        double maxZ = pos.getZ() + 0.999;

        for (Entity entity : collidingEntities) {
            if (entity.getBoundingBox().intersects(minX, minY, minZ, maxX, maxY, maxZ)) return false;
        }
        return true;
    }

    private boolean checkPlaceRotation(BlockPos pos) {
        return checkPlaceRotation(pos, currentRotation());
    }

    private boolean checkPlaceRotation(BlockPos pos, Rot2f rotation) {
        if (placeRotationRange.getValue().doubleValue() <= 0.0) return true;
        return getRotationDelta(rotation, RotationUtils.calculate(getCrystalPos(pos)))
                <= placeRotationRange.getValue().doubleValue();
    }

    private boolean checkCrystalRotation(Vec3 crystalPos, double range) {
        return checkCrystalRotation(crystalPos, range, currentRotation());
    }

    private boolean checkCrystalRotation(Vec3 crystalPos, double range, Rot2f rotation) {
        if (range <= 0.0) return true;
        return getRotationDelta(rotation, RotationUtils.calculate(crystalPos)) <= range;
    }

    private boolean checkBreakRange(Vec3 crystalPos) {
        if (mc.player == null || mc.level == null) return false;
        double rangeSq = breakRange.getValue().doubleValue() * breakRange.getValue().doubleValue();
        if (breakDistanceSq(mc.player, crystalPos.x, crystalPos.y, crystalPos.z) > rangeSq) return false;

        Vec3 eyePos = mc.player.getEyePosition();
        return eyePos.distanceToSqr(crystalPos) <= wallRange.getValue().doubleValue() * wallRange.getValue().doubleValue()
                || canSeePointFrom(eyePos, new Vec3(crystalPos.x, crystalPos.y + 1.7, crystalPos.z));
    }

    private boolean canSeePointFrom(Vec3 from, Vec3 to) {
        if (mc.player == null || mc.level == null) return false;
        BlockHitResult hit = mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS;
    }

    private AABB canMove(Entity entity, AABB box, double motionX, double motionY, double motionZ) {
        if (mc.level == null) return null;
        AABB moved = box.move(motionX, motionY, motionZ);
        return mc.level.noCollision(entity, moved) ? moved : null;
    }

    private boolean isPlaceable(BlockPos pos) {
        if (!isPotentialPlacePosition(pos)) return false;
        return mc.level.getEntities((Entity) null, getCrystalPlaceBox(pos), entity -> true).isEmpty();
    }

    private boolean isPotentialPlacePosition(BlockPos pos) {
        if (!isCrystalSupport(pos)) return false;
        BlockPos crystalPos = pos.above();
        if (!mc.level.getBlockState(crystalPos).canBeReplaced()) return false;
        return mc.level.getBlockState(crystalPos.above()).canBeReplaced();
    }

    private boolean isCrystalSupport(BlockPos pos) {
        if (mc.level == null) return false;
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
    }

    private double placeDistanceSq(Entity entity, double x, double y, double z) {
        return placeRangeMode.is(MODE_FEET) ? entity.distanceToSqr(x, y, z) : eyeDistanceSq(entity, x, y, z);
    }

    private double breakDistanceSq(Entity entity, double x, double y, double z) {
        return breakRangeMode.is(MODE_FEET) ? entity.distanceToSqr(x, y, z) : eyeDistanceSq(entity, x, y, z);
    }

    private double eyeDistanceSq(Entity entity, double x, double y, double z) {
        double dx = entity.getX() - x;
        double dy = entity.getY() + entity.getEyeHeight() - y;
        double dz = entity.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    private int getMinArmorRate(LivingEntity entity) {
        int minDura = 100;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack armor = entity.getItemBySlot(slot);
            if (!armor.isDamageableItem()) continue;
            int maxDamage = armor.getMaxDamage();
            if (maxDamage <= 0) continue;
            int remaining = maxDamage - armor.getDamageValue();
            int percent = Mth.clamp((int) ((remaining / (double) maxDamage) * 100.0), 0, 100);
            minDura = Math.min(minDura, percent);
        }
        return minDura;
    }

    private double getRealSpeed(LivingEntity entity) {
        return Math.hypot(entity.getX() - entity.xo, entity.getZ() - entity.zo) * 20.0;
    }

    private float getTotalHealth(LivingEntity entity) {
        return entity.getHealth() + entity.getAbsorptionAmount();
    }

    private long getSpawnTime(EndCrystal crystal) {
        return crystalSpawnMap.computeIfAbsent(crystal.getId(),
                ignored -> System.currentTimeMillis() - crystal.tickCount * 50L);
    }

    private boolean isHoldingTool() {
        return mc.player != null && isToolLike(mc.player.getMainHandItem());
    }

    private boolean isToolLike(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES);
    }

    private int findWeaponSlot() {
        if (mc.player == null) return -1;
        for (int i = 0; i < 9; i++) {
            if (isToolLike(mc.player.getInventory().getItem(i))) return i;
        }
        return -1;
    }

    private InteractionHand resolveSwingHand(boolean placing) {
        if (mc.player == null) return InteractionHand.MAIN_HAND;
        switch (swingHand.getValue()) {
            case MODE_HAND_OFF:
                return InteractionHand.OFF_HAND;
            case MODE_HAND_MAIN:
                return InteractionHand.MAIN_HAND;
            case MODE_HAND_AUTO:
                return (placing && mc.player.getOffhandItem().is(Items.END_CRYSTAL))
                        || !mc.player.getOffhandItem().is(Items.GOLDEN_APPLE)
                        ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            default:
                return InteractionHand.MAIN_HAND;
        }
    }

    private void doSwing(InteractionHand hand) {
        if (mc.player == null || mc.getConnection() == null) return;
        switch (swingMode.getValue()) {
            case MODE_SWING_CLIENT:
                mc.player.swing(hand);
                break;
            case MODE_SWING_PACKET:
                mc.getConnection().send(new ServerboundSwingPacket(hand));
                break;
            case MODE_SWING_NONE:
            default:
                break;
        }
    }

    private Vec3 getCrystalPos(BlockPos supportPos) {
        return new Vec3(supportPos.getX() + 0.5, supportPos.getY() + 1.0, supportPos.getZ() + 0.5);
    }

    private AABB getCrystalPlaceBox(BlockPos supportPos) {
        return new AABB(
                supportPos.getX(), supportPos.getY() + 1.0, supportPos.getZ(),
                supportPos.getX() + 1.0, supportPos.getY() + 3.0, supportPos.getZ() + 1.0
        );
    }

    private AABB getCrystalBoundingBox(Vec3 crystalPos) {
        return new AABB(
                crystalPos.x - 1.0, crystalPos.y, crystalPos.z - 1.0,
                crystalPos.x + 1.0, crystalPos.y + 2.0, crystalPos.z + 1.0
        );
    }

    private boolean crystalPlaceBoxIntersects(BlockPos supportPos, AABB crystalBox) {
        return getCrystalPlaceBox(supportPos).intersects(crystalBox);
    }

    private long toLong(double x, double y, double z) {
        return BlockPos.containing(x, y, z).asLong();
    }

    private boolean passed(long lastTime, double delayMs) {
        return System.currentTimeMillis() - lastTime >= delayMs;
    }

    private void updateTimeouts() {
        long current = System.currentTimeMillis();
        placedPosMap.values().removeIf(time -> time < current);
        crystalSpawnMap.values().removeIf(time -> time + 5000L < current);
        attackedCrystalMap.values().removeIf(time -> time < current);
        attackedPosMap.values().removeIf(time -> time < current);
    }

    private boolean isEatingPaused() {
        return eatingPause.getValue() && mc.player != null && mc.player.isUsingItem();
    }

    private void updateExplosionSamples() {
        if (!passed(lastExplosionSampleTime, 250)) return;
        lastExplosionSampleTime = System.currentTimeMillis();
        explosionSamples.addLast(explosionsThisWindow);
        while (explosionSamples.size() > EXPLOSION_SAMPLE_SIZE) {
            explosionSamples.removeFirst();
        }
        explosionsThisWindow = 0;
    }

    private double getExplosionSpeed() {
        if (explosionSamples.isEmpty()) return 0.0;
        int total = 0;
        for (int value : explosionSamples) total += value;
        return total / (double) explosionSamples.size() * 4.0;
    }

    private boolean shouldAttemptPlace(PlaceInfo placeInfo) {
        if (spamPlace.getValue()) return true;
        if (mc.player == null || mc.level == null) return false;

        AABB placeBox = getCrystalPlaceBox(placeInfo.blockPos());
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof EndCrystal crystal) || !crystal.isAlive()) continue;
            if (!placeBox.intersects(crystal.getBoundingBox())) continue;
            if (attackedCrystalMap.containsKey(crystal.getId())) continue;
            return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- render helpers

    private void renderTargetPredictions(PoseStack poseStack) {
        if (renderPredict.is(MODE_OFF) || mc.level == null) return;

        SnapshotData snapshot = latestSnapshot;
        if (snapshot == null || snapshot.targets().isEmpty()) return;

        LivingEntity focus = target;
        if (focus == null && asyncResult.primaryTarget() != null) {
            focus = asyncResult.primaryTarget().entity();
        }

        Color outline = new Color(100, 255, 100, 150);
        Color filled = new Color(100, 255, 100, 28);
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();

        for (TargetSnapshot targetInfo : snapshot.targets()) {
            if (renderPredict.is(MODE_SINGLE) && targetInfo.entity() != focus) continue;
            AABB relative = targetInfo.box().move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
            RenderUtil.drawFilledColoredBox(relative, poseStack, filled, filled);
            RenderSystem.lineWidth(1.5f);
            RenderUtil.drawColoredBox(relative, poseStack, outline, outline);
            RenderSystem.lineWidth(1.0f);
        }
    }

    private void updateRenderTarget(BlockPos pos, float damage, float selfDamage) {
        long now = System.currentTimeMillis();
        if (!pos.equals(renderBlockPos)) {
            renderCurrentPos = Vec3.atCenterOf(pos);
            renderPrevPos = renderLastRenderedPos != null ? renderLastRenderedPos : renderCurrentPos;
            renderMoveStartTime = now;
            if (renderBlockPos == null) renderFadeStartTime = now;
            renderBlockPos = pos;
        }
        if (!renderHasTarget) renderFadeStartTime = now;
        renderHasTarget = true;
        renderDamage = damage;
        renderSelfDamageValue = selfDamage;
    }

    private void deactivateRenderTarget() {
        if (renderHasTarget) {
            renderHasTarget = false;
            renderFadeStartTime = System.currentTimeMillis();
        }
    }

    private void resetRenderState() {
        renderBlockPos = null;
        renderPrevPos = null;
        renderCurrentPos = null;
        renderLastRenderedPos = null;
        renderMoveStartTime = 0L;
        renderFadeStartTime = 0L;
        renderScale = 0.0f;
        renderDamage = 0.0f;
        renderSelfDamageValue = 0.0f;
        renderHasTarget = false;
    }

    private Direction calcDirection(Vec3 eyePos, Vec3 hitVec) {
        double x = eyePos.x - hitVec.x;
        double y = eyePos.y - hitVec.y;
        double z = eyePos.z - hitVec.z;
        Direction best = Direction.NORTH;
        double bestDot = Double.NEGATIVE_INFINITY;
        for (Direction direction : Direction.values()) {
            Vec3 vec = new Vec3(direction.getStepX(), direction.getStepY(), direction.getStepZ());
            double dot = x * vec.x + y * vec.y + z * vec.z;
            if (dot > bestDot) {
                bestDot = dot;
                best = direction;
            }
        }
        return best;
    }

    private static boolean isResistantState(BlockState state) {
        return state.is(Blocks.BEDROCK)
                || state.is(Blocks.OBSIDIAN)
                || state.is(Blocks.CRYING_OBSIDIAN)
                || state.is(Blocks.ENDER_CHEST)
                || state.is(Blocks.RESPAWN_ANCHOR)
                || state.is(Blocks.ENCHANTING_TABLE)
                || state.is(Blocks.ANVIL)
                || state.is(Blocks.CHIPPED_ANVIL)
                || state.is(Blocks.DAMAGED_ANVIL)
                || state.is(Blocks.NETHERITE_BLOCK);
    }

    private static float easeOutQuart(float t) {
        float u = 1.0f - t;
        return 1.0f - u * u * u * u;
    }

    private static float easeOutCubic(float t) {
        float u = 1.0f - t;
        return 1.0f - u * u * u;
    }

    private static float easeInCubic(float t) {
        return t * t * t;
    }

    private static float toDelta(long startTime, int lengthMs) {
        long elapsed = System.currentTimeMillis() - startTime;
        return Mth.clamp((float) elapsed / Math.max(1, lengthMs), 0.0f, 1.0f);
    }

    // ---------------------------------------------------------------- data holders

    private record SettingsSnapshot(
            long globalDelayNanos,
            float noSuicide,
            float placeMaxSelfDamage,
            float breakMaxSelfDamage,
            float placeMinDamage,
            float breakMinDamage,
            float placeBalance,
            float breakBalance,
            float forcePlaceMinDamage,
            float forcePlaceBalance,
            boolean lethalOverride,
            float lethalThresholdAddition,
            float lethalMaxSelfDamage,
            float safeMaxTargetDamageReduction,
            float safeMinSelfDamageReduction,
            float collidingCrystalExtraSelfDamageThreshold,
            String damagePriority,
            String armorMode,
            String placeSideBypass,
            String packetPlaceMode,
            String breakMode,
            String packetBreakMode
    ) {
    }

    private record SelfSnapshot(
            Player player,
            Vec3 pos,
            Vec3 eyePos,
            AABB box,
            float totalHealth,
            boolean weaknessActive,
            boolean holdingTool,
            boolean swording,
            DamageReductionData reduction,
            Difficulty difficulty,
            Rot2f currentRotation
    ) {
    }

    private record TargetSnapshot(
            LivingEntity entity,
            Vec3 pos,
            AABB box,
            Vec3 currentPos,
            Vec3 predictMotion,
            float totalHealth,
            boolean player,
            double speed,
            int minArmorRate,
            DamageReductionData reduction
    ) {
    }

    private record CrystalSnapshot(
            EndCrystal entity,
            int id,
            Vec3 pos,
            AABB box,
            boolean breakable,
            boolean ownPlaced
    ) {
    }

    private record SnapshotData(
            long id,
            SettingsSnapshot settings,
            SelfSnapshot self,
            List<TargetSnapshot> targets,
            List<BlockPos> placePositions,
            List<CrystalSnapshot> crystals,
            ResistantBlockCache resistantBlocks,
            long capturedAt
    ) {
        private static final SnapshotData EMPTY = new SnapshotData(-1L, null, null, List.of(), List.of(),
                List.of(), ResistantBlockCache.EMPTY, 0L);
    }

    private record AsyncResult(
            long snapshotId,
            PlaceInfo rotationPlaceInfo,
            PlaceInfo placeInfo,
            BreakPlan rotationBreakPlan,
            BreakPlan breakPlan,
            TargetSnapshot primaryTarget,
            long calculationNanos
    ) {
        private static final AsyncResult EMPTY = new AsyncResult(-1L, null, null, null, null, null, 0L);
    }

    private record PlaceInfo(
            LivingEntity target,
            BlockPos blockPos,
            float selfDamage,
            float targetDamage,
            Direction side,
            Vec3 hitVec,
            Rot2f rotation
    ) {
    }

    private record BreakPlan(
            EndCrystal crystal,
            int entityId,
            Vec3 pos,
            float selfDamage,
            float targetDamage
    ) {
    }

    private record PendingPacketBreak(int entityId, Vec3 pos, float selfDamage, float targetDamage) {
    }

    private static final class ResistantBlockCache {
        private static final ResistantBlockCache EMPTY = new ResistantBlockCache(false);

        private final boolean mutable;
        private final ConcurrentHashMap<Long, Boolean> resolved = new ConcurrentHashMap<>();
        private final Set<Long> pending = ConcurrentHashMap.newKeySet();

        private ResistantBlockCache(boolean mutable) {
            this.mutable = mutable;
        }

        /** Worker-side lookup: a concurrent map read, no Level or module access. */
        private boolean isResistant(long posLong) {
            Boolean cached = resolved.get(posLong);
            if (cached != null) return cached;
            if (mutable && pending.size() < 8192) pending.add(posLong);
            return false;
        }

        /** Main-thread only: resolve block positions requested by the worker. */
        private void resolvePending(Level level, boolean assumeInstantMine) {
            if (!mutable || level == null) return;
            for (long posLong : pending) {
                resolveNow(posLong, level, assumeInstantMine);
                pending.remove(posLong);
            }
        }

        /** Main-thread only. */
        private void resolveNow(long posLong, Level level, boolean assumeInstantMine) {
            if (!mutable || level == null || resolved.containsKey(posLong)) return;
            BlockPos pos = BlockPos.of(posLong);
            BlockState state = level.getBlockState(pos);
            EpsilonPacketMine packetMine = EpsilonPacketMine.INSTANCE;
            boolean resistant = isResistantState(state)
                    && (!assumeInstantMine || packetMine == null || !packetMine.isInstantMining(pos));
            resolved.put(posLong, resistant);
        }

        private void clear() {
            resolved.clear();
            pending.clear();
        }
    }

    private static final class DamageReductionData {
        private final float armorValue;
        private final float toughness;
        private final float resistanceMultiplier;
        private final float blastReduction;

        private DamageReductionData(float armorValue, float toughness, float resistanceMultiplier, float blastReduction) {
            this.armorValue = armorValue;
            this.toughness = toughness;
            this.resistanceMultiplier = resistanceMultiplier;
            this.blastReduction = blastReduction;
        }

        private static DamageReductionData fromEntity(LivingEntity entity, String armorMode) {
            float armorValue = (float) entity.getAttributeValue(Attributes.ARMOR);
            float toughness = (float) entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
            float resistanceMultiplier = 1.0f;
            if (entity.hasEffect(MobEffects.DAMAGE_RESISTANCE) && entity.getEffect(MobEffects.DAMAGE_RESISTANCE) != null) {
                resistanceMultiplier = Math.max(1.0f
                        - (entity.getEffect(MobEffects.DAMAGE_RESISTANCE).getAmplifier() + 1) * 0.2f, 0.0f);
            }

            int epf;
            if (MODE_ARMOR_PPPP.equals(armorMode)) {
                epf = 16;
            } else if (MODE_ARMOR_PPBP.equals(armorMode)) {
                epf = 20;
            } else {
                epf = 0;
                for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                        EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                    ItemStack stack = entity.getItemBySlot(slot);
                    epf += EnchantmentHelper.getItemEnchantmentLevel(Enchantments.ALL_DAMAGE_PROTECTION, stack);
                    epf += EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLAST_PROTECTION, stack) * 2;
                }
            }

            float blastReduction = 1.0f - Math.min(epf, 20) / 25.0f;
            return new DamageReductionData(armorValue, toughness, resistanceMultiplier, blastReduction);
        }

        private float apply(float damage) {
            float toughnessFactor = 2.0f + toughness / 4.0f;
            float effectiveArmor = Mth.clamp(armorValue - damage / toughnessFactor, armorValue * 0.2f, 20.0f);
            float afterArmor = damage * (1.0f - effectiveArmor / 25.0f);
            return afterArmor * resistanceMultiplier * blastReduction;
        }
    }

    private static final class PlaceChoice {
        private LivingEntity target;
        private BlockPos blockPos;
        private float selfDamage = Float.MAX_VALUE;
        private float targetDamage = Float.NEGATIVE_INFINITY;

        private void update(LivingEntity target, BlockPos blockPos, float selfDamage, float targetDamage) {
            this.target = target;
            this.blockPos = blockPos;
            this.selfDamage = selfDamage;
            this.targetDamage = targetDamage;
        }

        private void clear() {
            target = null;
            blockPos = null;
            selfDamage = Float.MAX_VALUE;
            targetDamage = Float.NEGATIVE_INFINITY;
        }

        private PlaceChoice takeValid() {
            return target != null && blockPos != null && selfDamage != Float.MAX_VALUE
                    && targetDamage > Float.NEGATIVE_INFINITY ? this : null;
        }
    }

    private static final class BreakChoice {
        private CrystalSnapshot crystal;
        private float selfDamage = Float.MAX_VALUE;
        private float targetDamage = Float.NEGATIVE_INFINITY;

        private void update(CrystalSnapshot crystal, float selfDamage, float targetDamage) {
            this.crystal = crystal;
            this.selfDamage = selfDamage;
            this.targetDamage = targetDamage;
        }

        private void clear() {
            crystal = null;
            selfDamage = Float.MAX_VALUE;
            targetDamage = Float.NEGATIVE_INFINITY;
        }

        private BreakChoice takeValid() {
            return crystal != null && selfDamage != Float.MAX_VALUE
                    && targetDamage > Float.NEGATIVE_INFINITY ? this : null;
        }
    }
}
