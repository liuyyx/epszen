package shit.zen.epsilon.modules.impl.movement;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ShaderInstance;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.EnchantmentTableBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.manager.SkipTickUtility;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.RaycastUtility;
import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.settings.impl.RegistryListSetting;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.MotionSimulator;
import shit.zen.utils.game.MovementUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Scaffold for Minecraft 1.20.1 / OpenZen.
 *
 * <p>Keeps the aligned Classic TellyBridge / GodBridge pipeline and adds two real placement
 * engines: the Polar GodBridge variant (predicted-line target search, ledge/eagle actions,
 * click rhythm, sigmoid rotation smoothing and explicit server-rotation sync) and the Elowen
 * engine (11x11 nearest-shape target search, 4 place modes x 5 rotation models). Uitems and
 * Raven B4 are reduced-fidelity branches; their settings are preserved but the 26.2 state
 * machines (SkipTick cancel, FastScaffold, Tower) have no 1.20.1 hook and are documented in
 * the corresponding methods instead of being faked.</p>
 */
public class EpsilonScaffold extends Module {

    public static EpsilonScaffold INSTANCE;

    private enum Mode {
        TellyBridge,
        GodBridge,
        /** OpenPal Uitems 搭路（Heypixel / Hypixel），精简分支：沿用 Classic 搜索 + Uitems 节奏。 */
        Heypixel,
        Hypixel,
        /** Elowen 完整放置/旋转引擎。 */
        Elowen,
        /** Raven B4 精简分支：无 FastScaffold/Tower 状态机，见 handleRaven()。 */
        RavenB4
    }

    private enum RotationMode {
        Static,
        Hypixel,
        Heypixel
    }

    private enum RaytraceMode {
        Normal,
        Strict
    }

    private enum SwapMode {
        None,
        Normal,
        Silent,
        InvSwitch
    }

    /** 神桥实现变体。Polar 走移植的 LiquidBounce GodBridge 链路。 */
    private enum GodBridgeVariant {
        Classic,
        Polar
    }

    /** LB {@code ScaffoldRotationValueGroup.RotationTiming}。 */
    private enum RotationTiming {
        Normal,
        OnTick,
        OnTickSnap
    }

    private enum AngleSmoothMode {
        Linear,
        Sigmoid
    }

    /** 挥手发给谁（LB {@code utils/block/SwingMode}）。 */
    private enum SwingMode {
        DoNotHide,
        HideForBoth,
        HideForClient,
        HideForServer
    }

    private enum MovementCorrection {
        Off,
        Strict,
        Silent,
        ChangeLook
    }

    private enum ClickTechnique {
        Stabilized,
        Efficient,
        Spamming,
        DoubleClick,
        Drag,
        Butterfly,
        NormalDistribution
    }

    private enum SelfRescueMode {
        Disabled,
        SkipTick
    }

    private enum ElowenPlaceMode {
        Normal,
        Snap,
        TellyBridge,
        KeepY
    }

    private enum ElowenRotationMode {
        Linear,
        ACA,
        None,
        Curve,
        Heypixel
    }

    private enum RavenRotation {
        None,
        Strict,
        Smooth,
        Simple,
        Lazy,
        Offset
    }

    private enum RavenFastScaffold {
        Disabled,
        Vanilla,
        Constant_A,
        Constant_B,
        Float_A,
        Float_B,
        Jump_A,
        Jump_B,
        Jump_C,
        Jump_D,
        Keep_Y_A,
        Keep_Y_B,
        Side
    }

    private enum RavenMultiPlace {
        Disabled,
        Extra1,
        Extra2
    }

    private enum RavenPrecision {
        Low,
        Medium,
        High,
        VeryHigh
    }

    /** Fixed replacement for the 26.2 registry-backed blacklist setting. */
    private static final Set<Block> BLACKLISTED_BLOCKS = Set.of(
            Blocks.AIR, Blocks.WATER, Blocks.LAVA, Blocks.ENCHANTING_TABLE,
            Blocks.GLASS_PANE, Blocks.IRON_BARS, Blocks.SNOW, Blocks.COAL_ORE,
            Blocks.DIAMOND_ORE, Blocks.EMERALD_ORE, Blocks.CHEST, Blocks.TRAPPED_CHEST,
            Blocks.TORCH, Blocks.ANVIL, Blocks.NOTE_BLOCK, Blocks.JUKEBOX,
            Blocks.TNT, Blocks.GOLD_ORE, Blocks.IRON_ORE, Blocks.LAPIS_ORE,
            Blocks.STONE_PRESSURE_PLATE, Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE,
            Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE, Blocks.STONE_BUTTON, Blocks.LEVER,
            Blocks.TALL_GRASS, Blocks.TRIPWIRE, Blocks.TRIPWIRE_HOOK, Blocks.RAIL,
            Blocks.CORNFLOWER, Blocks.RED_MUSHROOM, Blocks.BROWN_MUSHROOM,
            Blocks.VINE, Blocks.SUNFLOWER, Blocks.LADDER, Blocks.FURNACE,
            Blocks.SAND, Blocks.CACTUS, Blocks.DISPENSER, Blocks.DROPPER,
            Blocks.CRAFTING_TABLE, Blocks.COBWEB, Blocks.PUMPKIN,
            Blocks.COBBLESTONE_WALL, Blocks.OAK_FENCE, Blocks.REDSTONE_TORCH,
            Blocks.FLOWER_POT, Blocks.SCAFFOLDING
    );

    private static final Direction[] DIRECTIONS = Direction.values();

    private final ModeSetting mode = new ModeSetting("Mode", "TellyBridge", "GodBridge", "Heypixel", "Hypixel", "Elowen", "RavenB4").withDefault("TellyBridge");
    private final BooleanSetting toggleOnTeleport = new BooleanSetting("Toggle On Teleport", false);
    private final ModeSetting swapMode = new ModeSetting("Swap Mode", "None", "Normal", "Silent", "InvSwitch").withDefault("Normal");
    private final BooleanSetting swapBack = new BooleanSetting("Swap Back", true, () -> swapMode.is("Normal"));
    private final BooleanSetting snap = new BooleanSetting("Snap", false, () -> mode.is("GodBridge"));
    private final BooleanSetting degrees45 = new BooleanSetting("45 Degrees", false);
    private final ModeSetting rotationMode = new ModeSetting("Rotation Mode", "Static", "Hypixel", "Heypixel").withDefault("Static");
    private final ModeSetting raytrace = new ModeSetting("Raytrace Mode", "Normal", "Strict").withDefault("Normal");
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 127, 10, 180, 10,
            () -> !rotationMode.is("Hypixel"));
    private final NumberSetting rotationSpeed2 = new NumberSetting("Rotation Speed 2", 36, 10, 180, 10,
            () -> rotationMode.is("Heypixel"));
    private final NumberSetting rotationBackSpeed = new NumberSetting("Rotation Back Speed", 180, 10, 180, 10,
            () -> mode.is("TellyBridge"));
    private final NumberSetting tellyTicks = new NumberSetting("Telly Ticks", 1, 0, 6, 1,
            () -> mode.is("TellyBridge"));
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", 1, 0, 5, 1);
    private final NumberSetting placeDelayRandom = new NumberSetting("Place Delay Random", 2, 0, 5, 1);
    private final BooleanSetting emergencyPlacement = new BooleanSetting("Emergency Placement", true);

    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true);
    private final BooleanSetting render = new BooleanSetting("Render", true);
    private final BooleanSetting fade = new BooleanSetting("Fade", true, render::getValue);
    private final NumberSetting fadeTime = new NumberSetting("Fade Time", 500, 0, 3000, 50,
            () -> render.getValue() && fade.getValue());
    private final BooleanSetting shrink = new BooleanSetting("Shrink", false, render::getValue);
    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(255, 183, 197, 100), render::getValue);
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(255, 105, 180), render::getValue);

    /** 与源 26.2 的同名设置共用默认值；动态增删会立即影响方块过滤。 */
    private final RegistryListSetting<Block> blacklistedBlocks = new RegistryListSetting<>(
            "Blacklisted Blocks", BLACKLISTED_BLOCKS, RegistryListSetting.Type.BLOCK);

    // ===== 神桥 Polar（LiquidBounce GodBridge 链路）=====
    private final ModeSetting godBridgeVariant = new ModeSetting("God Bridge Variant", "Classic", "Polar")
            .withDefault("Classic").withVisibility(() -> mode.is("GodBridge"));
    private final BooleanSetting polarModesJump = new BooleanSetting("Modes Jump", true, () -> isPolarActive());
    private final BooleanSetting polarModesSneak = new BooleanSetting("Modes Sneak", false, () -> isPolarActive());
    private final BooleanSetting polarModesStopInput = new BooleanSetting("Modes Stop Input", false, () -> isPolarActive());
    private final BooleanSetting polarModesStepBack = new BooleanSetting("Modes Step Back", false, () -> isPolarActive());
    private final NumberSetting polarForceSneakBelow = new NumberSetting("Force Sneak Below Count", 5, 0, 10, 1, () -> isPolarActive());
    private final NumberSetting polarSneakTimeMin = new NumberSetting("Sneak Time Min", 1, 1, 10, 1, () -> isPolarActive());
    private final NumberSetting polarSneakTimeMax = new NumberSetting("Sneak Time Max", 1, 1, 10, 1, () -> isPolarActive());
    private final ModeSetting polarRotationTiming = new ModeSetting("Rotation Timing", "Normal", "OnTick", "OnTickSnap")
            .withDefault("Normal").withVisibility(() -> isPolarActive());
    private final BooleanSetting polarConsiderInventory = new BooleanSetting("Consider Inventory", false, () -> isPolarActive());
    private final NumberSetting polarDelayMin = new NumberSetting("Delay Min", 1, 0, 40, 1, () -> isPolarActive());
    private final NumberSetting polarDelayMax = new NumberSetting("Delay Max", 1, 0, 40, 1, () -> isPolarActive());
    private final NumberSetting polarMinDist = new NumberSetting("Min Dist", 0.0, 0.0, 0.25, 0.01, () -> isPolarActive());
    private final BooleanSetting polarLedge = new BooleanSetting("Ledge", true, () -> isPolarActive());
    private final BooleanSetting polarSneakWhileBridging = new BooleanSetting("Sneak While Bridging", true, () -> isPolarActive());
    private final BooleanSetting polarDebug = new BooleanSetting("Debug Log", true, () -> isPolarActive());
    private final ModeSetting polarSwing = new ModeSetting("Swing", "DoNotHide", "HideForBoth", "HideForClient", "HideForServer")
            .withDefault("HideForClient").withVisibility(() -> isPolarActive());

    // ===== Polar 假点击节奏（单击路径：节奏闸门与真实放置合并，避免同刻双放）=====
    private final BooleanSetting polarSimulatePlacements = new BooleanSetting("Simulate Placement Attempts", true, () -> isPolarActive());
    private final NumberSetting polarClickCpsMin = new NumberSetting("Click CPS Min", 11, 1, 60, 1, () -> isPolarActive());
    private final NumberSetting polarClickCpsMax = new NumberSetting("Click CPS Max", 12, 1, 60, 1, () -> isPolarActive());
    private final ModeSetting polarClickTechnique = new ModeSetting("Click Technique", "Stabilized", "Efficient",
            "Spamming", "DoubleClick", "Drag", "Butterfly", "NormalDistribution")
            .withDefault("Stabilized").withVisibility(() -> isPolarActive());
    private final BooleanSetting polarFailedAttemptsOnly = new BooleanSetting("Failed Attempts Only", false, () -> isPolarActive());

    // ===== Polar 旋转模型（线性 / Sigmoid）=====
    private final ModeSetting polarAngleSmooth = new ModeSetting("Angle Smooth", "Linear", "Sigmoid")
            .withDefault("Sigmoid").withVisibility(() -> isPolarActive());
    private final NumberSetting polarHorizontalTurnSpeedMin = new NumberSetting("Horizontal Turn Speed Min", 19.8, 0.0, 180.0, 0.1, () -> isPolarActive());
    private final NumberSetting polarHorizontalTurnSpeedMax = new NumberSetting("Horizontal Turn Speed Max", 40.5, 0.0, 180.0, 0.1, () -> isPolarActive());
    private final NumberSetting polarVerticalTurnSpeedMin = new NumberSetting("Vertical Turn Speed Min", 8.1, 0.0, 180.0, 0.1, () -> isPolarActive());
    private final NumberSetting polarVerticalTurnSpeedMax = new NumberSetting("Vertical Turn Speed Max", 30.6, 0.0, 180.0, 0.1, () -> isPolarActive());
    private final NumberSetting polarSteepness = new NumberSetting("Steepness", 10.0, 0.0, 20.0, 0.1, () -> isPolarActive());
    private final NumberSetting polarMidpoint = new NumberSetting("Midpoint", 0.3, 0.0, 1.0, 0.01, () -> isPolarActive());
    private final NumberSetting polarResetThreshold = new NumberSetting("Reset Threshold", 1.0, 1.0, 180.0, 0.1, () -> isPolarActive());
    private final NumberSetting polarTicksUntilReset = new NumberSetting("Ticks Until Reset", 20, 1, 30, 1, () -> isPolarActive());
    private final ModeSetting polarMovementCorrection = new ModeSetting("Movement Correction", "Off", "Strict", "Silent", "ChangeLook")
            .withDefault("Silent").withVisibility(() -> isPolarActive());

    // ===== Polar 边缘动作 / Eagle =====
    private final BooleanSetting polarEagleEnabled = new BooleanSetting("Eagle Enabled", false, () -> isPolarActive());
    private final NumberSetting polarBlocksToEagleMin = new NumberSetting("Blocks To Eagle Min", 0, 0, 10, 1, () -> isPolarActive());
    private final NumberSetting polarBlocksToEagleMax = new NumberSetting("Blocks To Eagle Max", 0, 0, 10, 1, () -> isPolarActive());
    private final NumberSetting polarEdgeDistanceMin = new NumberSetting("Edge Distance Min", 0.01, 0.01, 1.3, 0.01, () -> isPolarActive());
    private final NumberSetting polarEdgeDistanceMax = new NumberSetting("Edge Distance Max", 0.05, 0.01, 1.3, 0.01, () -> isPolarActive());
    private final BooleanSetting polarOnlyOnGround = new BooleanSetting("Only On Ground", true, () -> isPolarActive());

    // ===== Uitems（Heypixel / Hypixel）——精简分支，见 handleUitems() =====
    private final BooleanSetting uitemsTelly = new BooleanSetting("Uitems Telly", true, () -> mode.is("Heypixel"));
    private final NumberSetting uitemsTellyTicks = new NumberSetting("Uitems Telly Ticks", 5, 0, 10, 1, () -> mode.is("Heypixel"));
    private final NumberSetting uitemsRotationSpeed = new NumberSetting("Uitems Rotation Speed", 180, 10, 180, 10, () -> mode.is("Heypixel"));
    private final NumberSetting uitemsRotationBackSpeed = new NumberSetting("Uitems Rotation Back Speed", 180, 10, 180, 10, () -> mode.is("Heypixel"));
    private final BooleanSetting uitemsDuplicateRotPlace = new BooleanSetting("Duplicate Rot Place", false, () -> isUitemsMode());
    private final BooleanSetting uitemsOverrideRaycast = new BooleanSetting("Override raycast", true, () -> isUitemsMode());
    private final BooleanSetting uitemsInteractBeforePlace = new BooleanSetting("Interact before place", false, () -> isUitemsMode());
    private final BooleanSetting uitemsSafeWalk = new BooleanSetting("SafeWalk", true, () -> isUitemsMode());
    private final ModeSetting uitemsSelfRescueMode = new ModeSetting("Self rescue mode", "Disabled", "SkipTick")
            .withDefault("Disabled").withVisibility(() -> isUitemsMode());

    // ===== Elowen（放置模式 x 旋转模型完整引擎）=====
    private final ModeSetting elowenPlaceMode = new ModeSetting("Elowen Mode", "Normal", "Snap", "Telly Bridge", "Keep Y")
            .withDefault("Normal").withVisibility(() -> isElowenMode());
    private final ModeSetting elowenRotationMode = new ModeSetting("Elowen Rotation Mode", "Linear", "ACA", "None", "Curve", "Heypixel")
            .withDefault("Linear").withVisibility(() -> isElowenMode());
    private final BooleanSetting elowenEagle = new BooleanSetting("Elowen Eagle", false,
            () -> isElowenMode() && (elowenPlaceMode.is("Normal") || elowenPlaceMode.is("Snap")));
    private final BooleanSetting elowenSneak = new BooleanSetting("Elowen Sneak", true, () -> isElowenMode());
    private final BooleanSetting elowenJumpSprint = new BooleanSetting("Elowen Jump Sprint", false,
            () -> isElowenMode() && elowenPlaceMode.is("Normal"));
    private final NumberSetting elowenRotationSpeed = new NumberSetting("Elowen Rotation Speed", 50, 30, 180, 1,
            () -> isElowenMode() && !elowenRotationMode.is("Heypixel")
                    && (!elowenRotationMode.is("None") || elowenRotationMode.is("Curve")));
    private final NumberSetting elowenBackRotationSpeed = new NumberSetting("Elowen Back Rotation Speed", 180, 30, 180, 1,
            () -> isElowenMode() && (!elowenPlaceMode.is("Snap") && !elowenPlaceMode.is("Telly Bridge")));
    private final NumberSetting elowenPlaceDelay = new NumberSetting("Elowen Place Delay", 0, 0, 2, 1, () -> isElowenMode());
    private final BooleanSetting elowenSwing = new BooleanSetting("Elowen Swing", false, () -> isElowenMode());
    private final BooleanSetting elowenPacketOrderN = new BooleanSetting("Elowen Packet Order N", false, () -> isElowenMode());
    private final BooleanSetting elowenBlockCount = new BooleanSetting("Elowen Block Count", true, () -> isElowenMode());
    private final NumberSetting elowenHudY = new NumberSetting("Elowen HUD Y", -50, -500, 500, 1,
            () -> isElowenMode() && elowenBlockCount.getValue());
    private final BooleanSetting elowenSidewayRotation = new BooleanSetting("Elowen Sideway Rotation", false,
            () -> isElowenMode() && (!elowenPlaceMode.is("Snap") && !elowenPlaceMode.is("Telly Bridge")));

    // ===== Raven B4——精简分支，见 handleRaven() =====
    private final ModeSetting ravenRotationMode = new ModeSetting("Raven Rotation Mode",
            "None", "Strict", "Smooth", "Simple", "Lazy", "Offset")
            .withDefault("Strict").withVisibility(() -> isRavenMode());
    private final ModeSetting ravenFastScaffold = new ModeSetting("Raven Fast Scaffold",
            "Disabled", "Vanilla", "Constant_A", "Constant_B", "Float_A", "Float_B", "Jump_A", "Jump_B",
            "Jump_C", "Jump_D", "Keep_Y_A", "Keep_Y_B", "Side")
            .withDefault("Disabled").withVisibility(() -> isRavenMode());
    private final ModeSetting ravenFastScaffoldRmb = new ModeSetting("Raven Fast Scaffold RMB",
            "Disabled", "Vanilla", "Constant_A", "Constant_B", "Float_A", "Float_B", "Jump_A", "Jump_B",
            "Jump_C", "Jump_D", "Keep_Y_A", "Keep_Y_B", "Side")
            .withDefault("Disabled").withVisibility(() -> isRavenMode());
    private final ModeSetting ravenMultiPlace = new ModeSetting("Raven Multi Place", "Disabled", "Extra1", "Extra2")
            .withDefault("Disabled").withVisibility(() -> isRavenMode());
    private final ModeSetting ravenPrecision = new ModeSetting("Raven Precision", "Low", "Medium", "High", "VeryHigh")
            .withDefault("High").withVisibility(() -> isRavenMode());
    private final NumberSetting ravenMotion = new NumberSetting("Raven Motion", 0.95, 0.1, 1.2, 0.01, () -> isRavenMode());
    private final NumberSetting ravenFastScaffoldMotion = new NumberSetting("Raven Fast Scaffold Motion", 0.95, 0.1, 1.2, 0.01, () -> isRavenMode());
    private final NumberSetting ravenSneakEvery = new NumberSetting("Raven Sneak Every", 0, 0, 20, 1, () -> isRavenMode());
    private final NumberSetting ravenSpeedBoost = new NumberSetting("Raven Speed Boost", 0.0, 0.0, 1.0, 0.05, () -> isRavenMode());
    private final BooleanSetting ravenLegitMotion = new BooleanSetting("Raven Legit Motion", false, () -> isRavenMode());
    private final BooleanSetting ravenSafeWalk = new BooleanSetting("Raven Safe Walk", false, () -> isRavenMode());
    private final BooleanSetting ravenJumpFacingForward = new BooleanSetting("Raven Jump Facing Forward", false, () -> isRavenMode());
    private final BooleanSetting ravenAutoSwap = new BooleanSetting("Raven Auto Swap", true, () -> isRavenMode());
    private final BooleanSetting ravenSilentSwing = new BooleanSetting("Raven Silent Swing", false, () -> isRavenMode());
    private final BooleanSetting ravenSlowOnEnable = new BooleanSetting("Raven Slow On Enable", false, () -> isRavenMode());
    private final BooleanSetting ravenSlowSpeedPotion = new BooleanSetting("Raven Slow Speed Potion", false, () -> isRavenMode());
    private final BooleanSetting ravenHighlightBlocks = new BooleanSetting("Raven Highlight Blocks", false, () -> isRavenMode());
    private final BooleanSetting ravenTower = new BooleanSetting("Raven Tower", false, () -> isRavenMode());
    private final BooleanSetting ravenMovementFix = new BooleanSetting("Raven Movement Fix", true, () -> isRavenMode());

    private int airTicks;
    private int yLevel;
    private BlockPos blockPos;
    private Direction direction;
    private Rot2f rotation;
    private Rot2f activeRotation;
    private Rot2f lastEmergencyRotation;
    private final Rotation appliedRotation = new Rotation(0.0F, 0.0F);
    private boolean ownsAppliedRotation;
    private int rotateCount;
    private float forwardInput;
    private float strafeInput;
    private float inputYaw;
    private float rawInputYaw;
    private double lengthSqr = 4.5 * 4.5;

    private FindItemResult blockResult;
    private boolean shouldSwapBack;
    private boolean emergencyPlacementActive;
    private boolean pearlUsePacketSent;
    private int placeDelayCounter;
    private final Random placeRandom = new Random();

    private final List<RenderInfo> renderBoxes = new ArrayList<>();

    // ===== 引擎状态（onEnable/onDisable/onWorldChange 统一复位）=====
    private int engineTick;
    private boolean engineSneakIntent;
    private int engineSneakTicks;
    private boolean engineJumpIntent;
    private boolean engineStopInput;
    private boolean engineStepBack;

    // Polar / GodBridge
    private int polarWaitTicks;
    private int polarDebugLines;
    private int polarPlaced;
    private int polarEagleCountdown;
    private double polarEdgeDistance = 0.05;
    private int[] polarClickSlots;
    private int polarClickGeneration = -1;
    private int polarLastClickSlot = -1;
    private float polarServerYaw;
    private float polarServerPitch;
    private Rot2f polarLastApplied;
    private BlockPos polarTarget;
    private int polarSneakActionTicks;

    // Elowen
    private Rot2f elowenCurrent;
    private int elowenTick;
    private int elowenLastPlacedTick = -1;
    private int elowenPostPlaceGate;
    private int elowenMotionCooldown;
    private int elowenSneakCounter;
    private int elowenHotbarCount;
    private boolean elowenJumpPhysicallyDown;
    private int elowenStillTicks;
    private boolean elowenWasAligned;
    private int elowenGroundTicks;
    private int elowenAirTicks;
    private float elowenCurveStep;
    private boolean elowenCurveArrived = true;
    private BlockPos elowenTarget;

    private int polarRotationAge;
    private float polarLastTargetYaw;
    private float polarLastTargetPitch;
    // Raven
    private int ravenPlaced;
    private boolean silentSwingNow;
    private String activeEngineMode;

    public EpsilonScaffold() {
        super("Scaffold", Category.MOVEMENT);
        INSTANCE = this;
    }

    private void resetEngineState() {
        engineTick = 0;
        engineSneakIntent = false;
        engineSneakTicks = 0;
        engineJumpIntent = false;
        engineStopInput = false;
        engineStepBack = false;
        polarWaitTicks = 0;
        polarDebugLines = 0;
        polarPlaced = 0;
        polarEagleCountdown = 0;
        polarEdgeDistance = 0.05;
        polarClickSlots = null;
        polarClickGeneration = -1;
        polarLastClickSlot = -1;
        polarServerYaw = mc.player == null ? 0.0F : mc.player.getYRot();
        polarServerPitch = mc.player == null ? 0.0F : mc.player.getXRot();
        polarLastApplied = null;
        polarTarget = null;
        polarSneakActionTicks = 0;
        elowenCurrent = null;
        elowenTick = 0;
        elowenLastPlacedTick = -1;
        elowenPostPlaceGate = 0;
        elowenMotionCooldown = 0;
        elowenSneakCounter = 0;
        elowenHotbarCount = 0;
        elowenJumpPhysicallyDown = false;
        elowenStillTicks = 0;
        elowenWasAligned = false;
        elowenGroundTicks = 0;
        elowenAirTicks = 0;
        elowenCurveStep = 0.0F;
        elowenCurveArrived = true;
        elowenTarget = null;
        ravenPlaced = 0;
        silentSwingNow = false;
        polarRotationAge = 0;
        polarLastTargetYaw = 0.0F;
        polarLastTargetPitch = 0.0F;
    }

    private boolean isPolarActive() {
        return mode.is("GodBridge") && godBridgeVariant.is("Polar");
    }

    private boolean isUitemsMode() {
        return mode.is("Heypixel") || mode.is("Hypixel");
    }

    private boolean isElowenMode() {
        return mode.is("Elowen");
    }

    private boolean isRavenMode() {
        return mode.is("RavenB4");
    }

    private boolean hasEngine() {
        return isPolarActive() || isUitemsMode() || isElowenMode() || isRavenMode();
    }

    private static double clampSetting(NumberSetting setting, double min, double max) {
        return Mth.clamp(setting.getValue().doubleValue(), min, max);
    }

    private static int intSetting(NumberSetting setting) {
        return setting.getValue().intValue();
    }

    private static float floatSetting(NumberSetting setting) {
        return setting.getValue().floatValue();
    }

    @Override
    public void onEnable() {
        airTicks = 0;
        blockPos = null;
        direction = null;
        rotation = null;
        activeRotation = null;
        lastEmergencyRotation = null;
        ownsAppliedRotation = false;
        rotateCount = 0;
        blockResult = null;
        shouldSwapBack = false;
        emergencyPlacementActive = false;
        pearlUsePacketSent = false;
        placeDelayCounter = 0;
        renderBoxes.clear();
        resetEngineState();
        SkipTickUtility.reset();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        emergencyPlacementActive = false;
        pearlUsePacketSent = false;
        if (shouldSwapBack) {
            InvUtils.swapBack();
            shouldSwapBack = false;
        }
        releaseAppliedRotation();
        activeRotation = null;
        renderBoxes.clear();
        engineSneakTicks = 0;
        engineJumpIntent = false;
        engineStopInput = false;
        engineStepBack = false;
        resetEngineState();
        activeEngineMode = null;
        SkipTickUtility.reset();
        disableStuckForSkipTick();
        super.onDisable();
    }

    /** Epsilon disables Stuck around skip-tick recovery: skipped player ticks and
     *  Stuck's packet stashing would otherwise fight over the same movement. */
    private void disableStuckForSkipTick() {
        EpsilonStuck stuck = EpsilonStuck.INSTANCE;
        if (stuck != null && stuck.isEnabled()) {
            stuck.setEnabled(false);
        }
    }

    /** Release the submission only when the handler still holds our angles. */
    private void releaseAppliedRotation() {
        Rotation target = RotationHandler.targetRotation;
        if (ownsAppliedRotation && target != null
                && Math.abs(Mth.wrapDegrees(target.getYaw() - appliedRotation.getYaw())) < 1.0E-3F
                && Math.abs(target.getPitch() - appliedRotation.getPitch()) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        ownsAppliedRotation = false;
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null) return;
        forwardInput = event.getForward();
        strafeInput = event.getStrafe();
        inputYaw = Mth.wrapDegrees(Math.round((mc.player.getYRot()
                + (float) Math.toDegrees(Math.atan2(-strafeInput, forwardInput))) / 45.0F) * 45.0F);
        rawInputYaw = Mth.wrapDegrees(Math.round(mc.player.getYRot()
                + (float) Math.toDegrees(Math.atan2(-strafeInput, forwardInput))));

        if (activeRotation != null) {
            // RotationHandler.onTickHigh (LOWEST) clears this when no core module is aiming.
            RotationHandler.isRotating = true;
        }

        // MovementCorrection.Off / Raven Movement Fix 关闭时不参与托管角修正。
        if ((isPolarActive() && polarMovementCorrection.is("Off"))
                || (isRavenMode() && !ravenMovementFix.getValue())) {
            RotationHandler.isRotating = false;
        }

        // 引擎每刻瞬时输入。KeyboardInputPatch 只在 TAIL 暴露 StrafeEvent.sprinting（映射为 jump），
        // 没有 sneak 注入点：强制潜行以 0.3 的输入系数近似，不写 KeyMapping，关模块后无残留。
        float moveForward = event.getForward();
        float moveStrafe = event.getStrafe();
        if (engineStopInput) {
            moveForward = 0.0F;
            moveStrafe = 0.0F;
        } else if (engineStepBack) {
            moveForward = -moveForward;
            moveStrafe = -moveStrafe;
        }
        if (engineSneakTicks > 0 || engineSneakIntent) {
            moveForward *= 0.3F;
            moveStrafe *= 0.3F;
        }
        if (isRavenMode()) {
            if (!ravenLegitMotion.getValue()) {
                float factor = event.isSprinting() && ravenFastScaffold.is("Disabled")
                        ? floatSetting(ravenMotion)
                        : floatSetting(ravenFastScaffoldMotion);
                moveForward *= factor;
                moveStrafe *= factor;
            }
            if (ravenSpeedBoost.getValue().doubleValue() > 0.0
                    && mc.player.hasEffect(MobEffects.MOVEMENT_SPEED)) {
                float boost = 1.0F + floatSetting(ravenSpeedBoost);
                moveForward *= boost;
                moveStrafe *= boost;
            }
        }
        event.setForward(moveForward);
        event.setStrafe(moveStrafe);

        // The source injects a per-tick jump into PlayerTickEvent; OpenZen's
        // KeyboardInputPatch maps StrafeEvent.sprinting onto the jump input.
        if ((mode.is("TellyBridge") && mc.player.onGround() && !mc.options.keyJump.isDown()
                && MovementUtil.isMoving()) || engineJumpIntent) {
            event.setSprinting(true);
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.screen != null) return;
        emergencyPlacementActive = false;
        String engineKey = mode.getValue() + "/" + godBridgeVariant.getValue();
        if (activeEngineMode == null || !activeEngineMode.equals(engineKey)) {
            activeEngineMode = engineKey;
            resetEngineState();
            releaseAppliedRotation();
        }
        engineTick++;
        if (engineSneakTicks > 0) engineSneakTicks--;
        engineJumpIntent = false;
        engineStopInput = false;
        engineStepBack = false;

        // Elowen 自己推进共享冷却与放块节奏（见 handleElowen）。
        if (isElowenMode()) {
            handleElowen();
            return;
        }

        if (placeDelayCounter > 0) placeDelayCounter--;

        blockResult = findBlockResult();
        if (blockResult == null || !blockResult.found()) {
            activeRotation = null;
            return;
        }

        if (handleEmergencyPlacement()) return;

        if (isPolarActive()) {
            handlePolar();
        } else if (isUitemsMode()) {
            handleUitems();
        } else if (isRavenMode()) {
            handleRaven();
        } else if (mode.is("TellyBridge")) {
            handleTelly();
        } else {
            handleNormal();
        }

    }
    /**
     * Arms the managed rotation immediately before RotationHandler's LOWEST-priority
     * post-motion listener consumes it, so the scaffold rotation reaches the
     * movement packet, use-item ray trace and StrafeEvent correction alike.
     */
    @EventTarget(value = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (!event.isPost() || mc.player == null) return;
        if (activeRotation == null) {
            releaseAppliedRotation();
            return;
        }
        appliedRotation.setYawPitch(activeRotation.getYaw(), activeRotation.getPitch());
        RotationHandler.setTargetRotation(appliedRotation);
        RotationHandler.isRotating = true;
        ownsAppliedRotation = true;
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onUseItemRayTrace(shit.zen.event.impl.UseItemRayTraceEvent event) {
        if (activeRotation == null) return;
        event.setYaw(activeRotation.getYaw());
        event.setPitch(activeRotation.getPitch());
    }

    // =====================================================================
    // Polar / LiquidBounce GodBridge 引擎
    // =====================================================================

    /** 源 tickPolar() 的本地等价：预测 → 目标 → 旋转 → 边缘动作 → 节奏闸门 → 服务端同步 → 放置。 */
    private void handlePolar() {
        if (polarClickGeneration != engineTick / 20) fillPolarClicks();
        if (polarWaitTicks > 0) {
            polarWaitTicks--;
            return;
        }
        if (polarSneakActionTicks > 0) polarSneakActionTicks--;
        if (mc.player.onGround()) {
            yLevel = mc.player.blockPosition().getY() - 1;
        }

        // LB ScaffoldMovementPrediction：一格前瞻的落点；getTargetedPosition 的塔/下沉/天花板/SameY 全关，
        // 因此落点方块下方一格就是本刻搜索中心。
        Vec3 predicted = mc.player.position().add(mc.player.getDeltaMovement().x, 0.0, mc.player.getDeltaMovement().z);
        BlockPos predictedBlock = BlockPos.containing(predicted.x, yLevel, predicted.z);
        polarTarget = findPolarTarget(predictedBlock.below(), predicted);

        if (polarConsiderInventory.getValue() && (blockResult == null || !blockResult.found())) {
            activeRotation = null;
            return;
        }

        Rot2f aim = polarGodBridgeRotation(polarTarget);
        if (aim == null) {
            activeRotation = null;
            return;
        }
        activeRotation = polarSmooth(aim);
        if (polarLedge.getValue()) {
            updatePolarEdgeActions();
        } else {
            if (polarSneakWhileBridging.getValue() && MovementUtil.isMoving()) engineSneakIntent = true;
        }

        if (polarDebug.getValue() && polarDebugLines < 300 && (polarDebugLines < 40 || engineTick % 10 == 0)) {
            polarDebugLines++;
            System.out.println("[ScaffoldPolar] t=" + engineTick + " target=" + polarTarget
                    + " yaw=" + String.format("%.1f", activeRotation.getYaw())
                    + " pitch=" + String.format("%.1f", activeRotation.getPitch())
                    + " ledge=" + engineSneakIntent + " click=" + isPolarClickTick()
                    + " wait=" + polarWaitTicks);
        }

        // LB FakeClick 与真实放置共用同一节奏闸门：1.20.1 没有点击/按键事件注入点，
        // 把假点击折进真实交互，避免同刻放置两块。
        if (polarSimulatePlacements.getValue()
                && (!polarFailedAttemptsOnly.getValue() || !raytraceOverTarget())
                && !consumePolarClick()) return;

        if (polarRotationTiming.is("OnTick") || polarRotationTiming.is("OnTickSnap")) {
            if (!sameRotation(activeRotation, polarServerYaw, polarServerPitch)) {
                sendPlacementRotation(activeRotation);
            }
        }
        if (!rotationSyncedForPlacement()) return;

        if (!onAir() || blockPos == null || direction == null || !canUseBlockResult() || placeDelayCounter > 0) return;
        if (!raytraceOverTarget()) return;
        if (!validPolarCrosshair()) return;

        BlockHitResult hit = new BlockHitResult(getVec3(blockPos, direction), direction, blockPos, false);
        InteractionHand hand = blockResult.getHand();
        swap();
        InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
        if (result.consumesAction()) {
            polarWaitTicks = Math.min(polarRandomDelay(), nextPlaceDelayTicks());
            placeDelayCounter = Math.max(placeDelayCounter, polarWaitTicks);
            swingPolar(hand);
            addPlacedBox(polarTarget);
            polarPlaced++;
        }
        swapBack();

        // LB OnTick：放置后把服务端的 yaw 还给玩家真实朝向；OnTickSnap 保留托管角。
        if (polarRotationTiming.is("OnTick") && !sameRotation(new Rot2f(polarServerYaw, polarServerPitch),
                mc.player.getYRot(), mc.player.getXRot())) {
            sendPlacementRotation(new Rot2f(
                    Mth.wrapDegrees(mc.player.getYRot()), mc.player.getXRot()));
        }
    }

    /** 18 个 (x,0|-1,z) 候选，按眼睛到候选中心的距离取最近；与源 BlockPosOffsets.NORMAL 一致。 */
    private BlockPos findPolarTarget(BlockPos center, Vec3 predicted) {
        double best = Double.MAX_VALUE;
        BlockPos bestAir = null;
        BlockPos bestSupport = null;
        Direction bestFace = null;
        int[] xz = {0, -1, 1};
        Vec3 eye = mc.player.getEyePosition();
        for (int dx : xz) {
            for (int dz : xz) {
                for (int dy : new int[]{0, -1}) {
                    BlockPos air = center.offset(dx, dy, dz);
                    BlockState airState = mc.level.getBlockState(air);
                    if (!airState.canBeReplaced() || !airState.getFluidState().isEmpty()) continue;
                    double dist = air.distToCenterSqr(predicted.x, predicted.y, predicted.z);
                    if (dist >= best) continue;
                    for (Direction side : DIRECTIONS) {
                        BlockPos support = air.relative(side);
                        BlockState state = mc.level.getBlockState(support);
                        if (state.getCollisionShape(mc.level, support).isEmpty()
                                || state.getMenuProvider(mc.level, support) != null) continue;
                        Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
                        Vec3 hit = Vec3.atBottomCenterOf(air).add(normal.scale(0.5));
                        Vec3 relevant = hit.subtract(eye);
                        if (relevant.lengthSqr() > 20.25 || relevant.dot(normal) < 0.0) continue;
                        // 上表面按源 truncateY(0.6) 处理：只允许命中高度 >= 0.6 的部分。
                        if (side == Direction.UP && hit.y - air.getY() < 0.6) continue;
                        best = dist;
                        bestAir = air;
                        bestSupport = support;
                        bestFace = side.getOpposite();
                    }
                }
            }
        }
        if (bestAir == null) {
            blockPos = null;
            direction = null;
            return null;
        }
        blockPos = bestSupport;
        direction = bestFace;
        return bestAir;
    }

    /** LB GodBridgeTechnique.getRotations：无输入吸附 45°，直走左右侧 ±45°，斜走保持 45° 网格。 */
    private Rot2f polarGodBridgeRotation(BlockPos target) {
        if (target == null) {
            return new Rot2f(Mth.wrapDegrees(mc.player.getYRot() - 135.0F), 82.0F);
        }
        if (forwardInput == 0.0F && strafeInput == 0.0F) {
            Rot2f calculated = RotationUtils.calculate(target, direction == null ? Direction.UP : direction);
            float axis = (float) Math.floor(calculated.getYaw() / 90.0) * 90.0F;
            return new Rot2f(axis + 45.0F, 75.0F);
        }
        float movingYaw = Mth.wrapDegrees((float) Math.rint((inputYaw + 180.0) / 45.0) * 45.0F);
        boolean straight = Math.abs(Mth.wrapDegrees(movingYaw)) % 90.0F < 0.01F;
        if (straight) {
            Vec3 right = Vec3.directionFromRotation(0.0F, inputYaw + 90.0F).scale(0.45);
            BlockPos side = BlockPos.containing(mc.player.getX() + right.x, mc.player.getY() - 0.5,
                    mc.player.getZ() + right.z);
            boolean onRightSide = mc.level.isEmptyBlock(side);
            return new Rot2f(movingYaw + (onRightSide ? 45.0F : -45.0F), 75.7F);
        }
        return new Rot2f(movingYaw, 75.6F);
    }

    /** RotationsValueGroup：Sigmoid（默认）或线性速度 × 角度差，逐轴钳制在 [-speed, speed]。 */
    private Rot2f polarSmooth(Rot2f target) {
        Rot2f current = activeRotation == null
                ? new Rot2f(mc.player.getYRot(), mc.player.getXRot()) : activeRotation;
        if (Math.abs(Mth.wrapDegrees(target.getYaw() - polarLastTargetYaw)) > 0.1F
                || Math.abs(target.getPitch() - polarLastTargetPitch) > 0.1F) {
            polarLastTargetYaw = target.getYaw();
            polarLastTargetPitch = target.getPitch();
            polarRotationAge = 0;
        } else {
            polarRotationAge++;
        }
        float yawDiff = Mth.wrapDegrees(target.getYaw() - current.getYaw());
        float pitchDiff = target.getPitch() - current.getPitch();
        float threshold = floatSetting(polarResetThreshold);
        if (polarRotationAge >= intSetting(polarTicksUntilReset)
                && (Math.abs(yawDiff) > threshold || Math.abs(pitchDiff) > threshold)) {
            return new Rot2f(target.getYaw(), Mth.clamp(target.getPitch(), -90.0F, 90.0F));
        }
        float yawSpeed = polarAxisSpeed(yawDiff, polarHorizontalTurnSpeedMin, polarHorizontalTurnSpeedMax);
        float pitchSpeed = polarAxisSpeed(pitchDiff, polarVerticalTurnSpeedMin, polarVerticalTurnSpeedMax);
        float yaw = current.getYaw() + Mth.clamp(yawDiff, -yawSpeed, yawSpeed);
        float pitch = Mth.clamp(current.getPitch() + Mth.clamp(pitchDiff, -pitchSpeed, pitchSpeed), -90.0F, 90.0F);
        return new Rot2f(Mth.wrapDegrees(yaw), pitch);
    }

    private float polarAxisSpeed(double delta, NumberSetting min, NumberSetting max) {
        float lo = Math.min(floatSetting(min), floatSetting(max));
        float hi = Math.max(floatSetting(min), floatSetting(max));
        float speed = lo + (hi - lo) * placeRandom.nextFloat();
        if (polarAngleSmooth.is("Sigmoid")) {
            double steep = clampSetting(polarSteepness, 0.0, 20.0);
            double mid = clampSetting(polarMidpoint, 0.0, 1.0);
            double sigmoid = 1.0 / (1.0 + Math.exp(-steep * (delta / 120.0 - mid)));
            speed = (float) Mth.clamp(sigmoid * speed, 0.0, 180.0);
        }
        return speed;
    }

    /** LB ScaffoldLedgeFeature + ScaffoldEagleFeature：边缘动作与低方块数强制潜行。 */
    private void updatePolarEdgeActions() {
        double minEdge = clampSetting(polarEdgeDistanceMin, 0.01, 1.3);
        double maxEdge = Math.max(minEdge, clampSetting(polarEdgeDistanceMax, 0.01, 1.3));
        float edge = (float) (minEdge + (maxEdge - minEdge) * placeRandom.nextDouble());
        boolean nearEdge = isCloseToEdge(edge);

        if (polarEagleEnabled.getValue()) {
            if (polarEagleCountdown <= 0) {
                polarEagleCountdown = polarRandomInt(intSetting(polarBlocksToEagleMin),
                        intSetting(polarBlocksToEagleMax));
            }
            if (polarPlaced >= polarEagleCountdown) {
                polarPlaced = 0;
                polarEagleCountdown = polarRandomInt(intSetting(polarBlocksToEagleMin),
                        intSetting(polarBlocksToEagleMax));
            }
            if (polarPlaced == 0 && nearEdge && (!polarOnlyOnGround.getValue() || mc.player.onGround())) {
                engineSneakIntent = true;
            }
        }

        if (nearEdge) {
            if (getBlockCount() < intSetting(polarForceSneakBelow)) {
                engineSneakIntent = true;
            } else if (polarSneakActionTicks <= 0) {
                boolean jump = polarModesJump.getValue();
                boolean sneak = polarModesSneak.getValue();
                boolean stop = polarModesStopInput.getValue();
                boolean back = polarModesStepBack.getValue();
                int total = (jump ? 1 : 0) + (sneak ? 1 : 0) + (stop ? 1 : 0) + (back ? 1 : 0);
                if (total > 0) {
                    int pick = placeRandom.nextInt(total);
                    if (pick-- == 0 && jump) {
                        engineJumpIntent = true;
                    } else if (pick-- == 0 && sneak) {
                        polarSneakActionTicks = polarRandomInt(
                                intSetting(polarSneakTimeMin), intSetting(polarSneakTimeMax));
                        engineSneakTicks = polarSneakActionTicks;
                    } else if (pick-- == 0 && stop) {
                        engineStopInput = true;
                    } else if (back) {
                        engineStepBack = true;
                    }
                }
            }
        }
        if (polarSneakWhileBridging.getValue() && MovementUtil.isMoving()) engineSneakIntent = true;
    }

    private boolean isCloseToEdge(float distance) {
        Vec3 ahead = Vec3.directionFromRotation(0.0F, inputYaw).scale(
                Mth.clamp(distance, 0.01F, 1.3F));
        BlockPos pos = BlockPos.containing(mc.player.getX() + ahead.x, mc.player.getY() - 0.5,
                mc.player.getZ() + ahead.z);
        return mc.level.isEmptyBlock(pos);
    }

    private int polarRandomInt(int min, int max) {
        int lo = Math.max(0, Math.min(min, max));
        int hi = Math.max(lo, max);
        return lo >= hi ? lo : ThreadLocalRandom.current().nextInt(lo, hi + 1);
    }

    private int polarRandomDelay() {
        int lo = Math.max(0, intSetting(polarDelayMin));
        int hi = Math.max(lo, intSetting(polarDelayMax));
        return lo >= hi ? lo : ThreadLocalRandom.current().nextInt(lo, hi + 1);
    }

    /** Shared placement cooldown: base Place Delay plus the optional random jitter. */
    private int nextPlaceDelayTicks() {
        int jitter = placeDelayRandom.getValue().intValue();
        return Math.max(0, placeDelay.getValue().intValue())
                + (jitter > 0 ? placeRandom.nextInt(jitter + 1) : 0);
    }

    /** 20 刻双缓冲节奏表（40 槽）的本地等价：每 20 刻按 CPS/Technique 重填。 */
    private void fillPolarClicks() {
        int lo = Math.max(1, Math.min(intSetting(polarClickCpsMin), intSetting(polarClickCpsMax)));
        int hi = Math.max(lo, Math.max(intSetting(polarClickCpsMin), intSetting(polarClickCpsMax)));
        int clicks = lo == hi ? lo : ThreadLocalRandom.current().nextInt(lo, hi + 1);
        int[] slots = new int[40];
        String technique = polarClickTechnique.getValue();
        if ("Efficient".equals(technique) && clicks >= 10) {
            for (int i = 0; i < clicks; i++) slots[(i * 2) % 20]++;
        } else if ("Spamming".equals(technique)) {
            for (int i = 0; i < clicks; i++) slots[placeRandom.nextInt(20)]++;
        } else if ("DoubleClick".equals(technique)) {
            for (int i = 0; i < clicks; i++) {
                int slot = (i * 20) / Math.max(1, clicks);
                slots[Math.min(19, slot)]++;
                slots[Math.min(19, slot + 1)]++;
            }
        } else if ("Drag".equals(technique)) {
            for (int i = 0; i < Math.min(18, clicks); i++) slots[placeRandom.nextInt(18)]++;
        } else if ("Butterfly".equals(technique)) {
            for (int i = 0; i < clicks; i++) {
                int slot = placeRandom.nextInt(20);
                slots[slot] = 1 + placeRandom.nextInt(2);
            }
        } else if ("NormalDistribution".equals(technique)) {
            for (int i = 0; i < clicks; i++) {
                double band = placeRandom.nextGaussian();
                int slot = (int) Mth.clamp(10.0 + band * (band < 0.0 ? 3.0 : 2.0), 0.0, 19.0);
                slots[slot]++;
            }
        } else {
            for (int i = 0; i < clicks; i++) slots[Math.min(19, (i * 20) / Math.max(1, clicks))]++;
        }
        System.arraycopy(slots, 0, slots, 20, 20);
        polarClickSlots = slots;
        polarClickGeneration = engineTick / 20;
    }

    private boolean isPolarClickTick() {
        if (polarClickSlots == null || polarClickGeneration != engineTick / 20) return true;
        return polarClickSlots[engineTick % 40] > 0;
    }

    private boolean consumePolarClick() {
        if (!isPolarClickTick()) return false;
        if (polarClickSlots != null && polarClickGeneration == engineTick / 20
                && polarLastClickSlot != engineTick % 40) {
            polarLastClickSlot = engineTick % 40;
        }
        return true;
    }

    /** LB isValidCrosshairTarget：水平面方向额外要求 |距离| >= Min Dist。 */
    private boolean validPolarCrosshair() {
        HitResult result = RaycastUtility.raycastBlock(mc.gameMode.getPickRange(), false,
                activeRotation.getYaw(), activeRotation.getPitch(), mc.player.getEyePosition());
        if (result == null || result.getType() != HitResult.Type.BLOCK) return false;
        BlockHitResult hit = (BlockHitResult) result;
        if (!hit.getBlockPos().equals(blockPos)) return false;
        if (hit.getDirection().getAxis() == Direction.Axis.Y) return true;
        Vec3 diff = hit.getLocation().subtract(mc.player.getEyePosition());
        double dist = (hit.getDirection() == Direction.NORTH || hit.getDirection() == Direction.SOUTH)
                ? diff.z : diff.x;
        return Math.abs(dist) >= clampSetting(polarMinDist, 0.0, 0.25);
    }

    private void swingPolar(InteractionHand hand) {
        switch (polarSwing.getValue()) {
            case "DoNotHide" -> mc.player.swing(hand);
            case "HideForBoth" -> { }
            case "HideForClient" -> mc.player.connection.send(new ServerboundSwingPacket(hand));
            case "HideForServer" -> mc.player.swing(hand, false);
            default -> mc.player.swing(hand);
        }
    }

    private boolean sameRotation(Rot2f rotation, float yaw, float pitch) {
        return Math.abs(Mth.wrapDegrees(rotation.getYaw() - yaw)) < 0.1F
                && Math.abs(rotation.getPitch() - pitch) < 0.1F;
    }

    /** OnTick 时机：在 useItemOn 前把托管角同步给服务端，避免客户端预测与服务端命中不一致。 */
    private void sendPlacementRotation(Rot2f rotation) {
        if (mc.player.connection == null) return;
        rot2fClamp(rotation);
        mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(
                rotation.getYaw(), rotation.getPitch(), mc.player.onGround()));
        polarServerYaw = rotation.getYaw();
        polarServerPitch = rotation.getPitch();
    }

    private static void rot2fClamp(Rot2f rotation) {
        rotation.setYaw(Mth.wrapDegrees(rotation.getYaw()));
        rotation.setPitch(Mth.clamp(rotation.getPitch(), -90.0F, 90.0F));
    }

    /** 只有实际发给服务端的角度与本刻射线角一致时才交互，防止预测错位。 */
    private boolean rotationSyncedForPlacement() {
        if (activeRotation == null) return false;
        if (!hasEngine() || !ownsAppliedRotation) return true;
        shit.zen.utils.rotation.Rotation sent = RotationHandler.sentRotation;
        if (sent == null) return false;
        return Math.abs(Mth.wrapDegrees(sent.getYaw() - activeRotation.getYaw())) <= 5.0F
                && Math.abs(sent.getPitch() - activeRotation.getPitch()) <= 5.0F;
    }

    private void addPlacedBox(BlockPos placed) {
        if (!render.getValue() || placed == null) return;
        if (isRavenMode() && !ravenHighlightBlocks.getValue()) return;
        renderBoxes.add(new RenderInfo(new AABB(placed),
                lineColor.getValue(), sideColor.getValue(), System.currentTimeMillis(),
                fade.getValue(), shrink.getValue()));
    }

    // =====================================================================
    // Elowen 引擎：4 个放置模式 x 5 个旋转模型
    // =====================================================================

    /** elowen Scaffold.onPreTick 的本地等价（SkipTick 清算见下方平台限制说明）。 */
    private void handleElowen() {
        elowenTick++;
        engineSneakIntent = false;
        engineJumpIntent = false;
        if (placeDelayCounter > 0) placeDelayCounter--;
        if (elowenCurrent == null) elowenCurrent = new Rot2f(mc.player.getYRot(), mc.player.getXRot());
        elowenJumpPhysicallyDown = mc.options.keyJump.isDown();

        if (mc.player.onGround()) {
            elowenAirTicks = 0;
        } else {
            elowenAirTicks++;
        }
        countElowenBlocks();

        if (mc.screen != null) {
            elowenCurrent.set(mc.player.getYRot(), mc.player.getXRot());
            activeRotation = new Rot2f(elowenCurrent.getYaw(), elowenCurrent.getPitch());
            return;
        }

        // 源每 21 刻潜行一次（18..20 刻）：1.20.1 没有 KeyboardInput 的 sneak 注入点，
        // 因此用 engineSneakIntent 的 0.3 输入系数表达，不写 KeyMapping。
        if (elowenSneak.getValue()) {
            int sneakTicks = ++elowenSneakCounter;
            if (sneakTicks == 18 && mc.player.isSprinting()) mc.player.setSprinting(false);
            if (sneakTicks >= 18 && sneakTicks < 21) engineSneakIntent = true;
            if (elowenSneakCounter >= 21) elowenSneakCounter = 0;
        }

        elowenTarget = findElowenTarget();
        String placeMode = elowenPlaceMode.getValue();
        if ("Snap".equals(placeMode)) {
            elowenSnapTick();
        } else if ("Telly Bridge".equals(placeMode)) {
            elowenTellyTick();
        } else if ("Keep Y".equals(placeMode)) {
            elowenKeepYTick();
        } else {
            elowenNormalTick();
        }

        rot2fClamp(elowenCurrent);
        activeRotation = new Rot2f(elowenCurrent.getYaw(), elowenCurrent.getPitch());
        if (elowenMotionCooldown > 0) elowenMotionCooldown--;
        if (elowenPostPlaceGate > 0) elowenPostPlaceGate--;

        // 源在 stuck 时 addSkipTicks(1) 并由 ClientLevel mixin 取消玩家 tick。
        // 本目标的 TickEvent 不可取消（EventMarker 无 cancelled 字段），也没有 ClientLevel 重定向，
        // 所以无法等价实现跳刻自救；这里不排队无效计数，改为在 elowenTryPlace 的冷却/可达闸门上重试。
    }

    private void elowenNormalTick() {
        if (elowenEagle.getValue() && mc.player.onGround() && elowenNoCollisionBelow(0.3F)) {
            engineSneakIntent = true;
        }
        if (mc.player.onGround() && MovementUtil.isMoving() && elowenJumpPhysicallyDown
                && elowenJumpSprint.getValue() && !engineSneakIntent) {
            elowenCurrent.setYaw(stepTo(elowenCurrent.getYaw(), mc.player.getYRot(),
                    floatSetting(elowenBackRotationSpeed)));
            return;
        }
        elowenCurrent = elowenApplyRotation(elowenComputeTargetRotation(),
                floatSetting(elowenRotationSpeed));
        elowenPlaceOrGuard();
    }

    private void elowenTellyTick() {
        if (mc.player.onGround() && MovementUtil.isMoving()) {
            float cameraYaw = mc.player.getYRot();
            elowenCurrent = elowenApplyRotation(
                    new Rot2f(cameraYaw, elowenCurrent.getPitch()), floatSetting(elowenBackRotationSpeed));
            float delta = Math.abs(Mth.wrapDegrees(elowenCurrent.getYaw() - cameraYaw)) - 1.0F;
            boolean aligned = delta >= 0.0F;
            engineJumpIntent = (aligned || elowenNoCollisionBelow(0.1F))
                    && (MovementUtil.isMoving() || elowenJumpPhysicallyDown);
            return;
        }
        engineJumpIntent = MovementUtil.isMoving() || elowenJumpPhysicallyDown;
        elowenCurrent = elowenApplyRotation(elowenComputeTargetRotation(),
                floatSetting(elowenRotationSpeed));
        elowenPlaceOrGuard();
    }

    private void elowenKeepYTick() {
        engineJumpIntent = MovementUtil.isMoving() || elowenJumpPhysicallyDown;
        elowenCurrent = elowenApplyRotation(elowenComputeTargetRotation(),
                floatSetting(elowenRotationSpeed));
        elowenPlaceOrGuard();
    }

    private void elowenSnapTick() {
        if (elowenEagle.getValue() && mc.player.onGround() && elowenNoCollisionBelow(0.3F)) {
            engineSneakIntent = true;
        }
        if (mc.options.keyUse.isDown() && elowenTarget != null) {
            HitResult hit = elowenRaycast(elowenCurrent);
            boolean lookingAtTarget = hit != null && hit.getType() == HitResult.Type.BLOCK
                    && ((BlockHitResult) hit).getBlockPos().equals(elowenTarget)
                    && ((BlockHitResult) hit).getDirection() != Direction.UP;
            if (lookingAtTarget) {
                elowenCurrent.setYaw(Mth.wrapDegrees(mc.player.getYRot() - 180.0F));
            } else {
                elowenCurrent.setYaw(Mth.wrapDegrees(mc.player.getYRot()
                        + (float) (placeRandom.nextDouble() * 0.5 - 0.25)));
            }
        } else {
            elowenCurrent.set(mc.player.getYRot(), mc.player.getXRot());
        }
        elowenPlaceOrGuard();
    }

    /** 11x11xN 邻域里按眼睛距离取最近的合法方块，坐标点落在碰撞盒内并钳制在方块范围内。 */
    private BlockPos findElowenTarget() {
        Vec3 eye = mc.player.getEyePosition();
        BlockPos playerBlock = BlockPos.containing(mc.player.getX(), mc.player.getY() - 1.0, mc.player.getZ());
        int dropDistance = 0;
        double fallSpeed = Math.abs(mc.player.getDeltaMovement().y);
        if (fallSpeed - 0.6 > 0.0) dropDistance = Math.min(6, (int) Math.ceil((fallSpeed - 0.6) / 0.2));
        int minY = Math.max(playerBlock.getY() - 1 - dropDistance,
                (int) Math.floor(mc.player.getEyeY() - 5.0));
        double best = Double.MAX_VALUE;
        BlockPos bestPos = null;
        for (int x = playerBlock.getX() - 5; x <= playerBlock.getX() + 5; x++) {
            for (int y = minY; y <= playerBlock.getY(); y++) {
                for (int z = playerBlock.getZ() - 5; z <= playerBlock.getZ() + 5; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!isValidElowenBlock(pos)) continue;
                    BlockState state = mc.level.getBlockState(pos);
                    VoxelShape shape = state.getShape(mc.level, pos);
                    if (shape.isEmpty()) continue;
                    Vec3 point = new Vec3(
                            Mth.clamp(eye.x, pos.getX(), pos.getX() + shape.max(Direction.Axis.X)),
                            Mth.clamp(eye.y, pos.getY(), pos.getY() + shape.max(Direction.Axis.Y)),
                            Mth.clamp(eye.z, pos.getZ(), pos.getZ() + shape.max(Direction.Axis.Z)));
                    double dist = point.distanceToSqr(eye);
                    if (dist < best) {
                        best = dist;
                        bestPos = pos;
                    }
                }
            }
        }
        return bestPos;
    }

    private boolean isValidElowenBlock(BlockPos pos) {
        Block block = mc.level.getBlockState(pos).getBlock();
        return !(block instanceof LiquidBlock || block instanceof AirBlock
                || block instanceof ChestBlock || block instanceof FurnaceBlock
                || block instanceof EnderChestBlock || block instanceof TallGrassBlock
                || block instanceof SnowLayerBlock || block instanceof EnchantmentTableBlock
                || block instanceof AnvilBlock || block instanceof CraftingTableBlock);
    }

    private boolean elowenNoCollisionBelow(float shrink) {
        BlockPos below = BlockPos.containing(mc.player.getX(),
                mc.player.getY() - mc.player.getEyeHeight() - shrink, mc.player.getZ());
        return mc.level.getBlockState(below).getCollisionShape(mc.level, below).isEmpty();
    }

    private void countElowenBlocks() {
        elowenHotbarCount = 0;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (isValidStack(stack)) elowenHotbarCount += stack.getCount();
        }
        ItemStack offhand = mc.player.getOffhandItem();
        if (isValidStack(offhand)) elowenHotbarCount += offhand.getCount();
    }

    private InteractionHand elowenHand() {
        if (isValidStack(mc.player.getMainHandItem())) return InteractionHand.MAIN_HAND;
        if (isValidStack(mc.player.getOffhandItem())) return InteractionHand.OFF_HAND;
        return null;
    }

    /** elowen computeTargetRotation：WASD 决定的 yaw 网格 + Sideway 钳制 + pitch 扫描。 */
    private Rot2f elowenComputeTargetRotation() {
        float yaw = mc.player.getYRot() - 180.0F + (float) (placeRandom.nextDouble() * 0.5 - 0.25);
        if (!mc.options.keyDown.isDown()) yaw += 180.0F;
        if (!mc.options.keyLeft.isDown()) yaw += 45.0F;
        if (mc.options.keyRight.isDown()) yaw -= 45.0F;
        if (!mc.options.keyUp.isDown()) yaw -= 45.0F;
        if (mc.options.keyRight.isDown()) yaw += 45.0F;
        if (!mc.options.keyRight.isDown()) yaw += 90.0F;
        if (mc.options.keyLeft.isDown()) yaw -= 90.0F;
        yaw = Mth.wrapDegrees(yaw - 180.0F);
        if (elowenSidewayRotation.getValue()) {
            float low = yaw - 45.0F;
            float high = yaw + 45.0F;
            yaw = Math.abs(Mth.wrapDegrees(low - elowenCurrent.getYaw()))
                    <= Math.abs(Mth.wrapDegrees(high - elowenCurrent.getYaw())) ? low : high;
        }
        Rot2f result = new Rot2f(yaw, 82.0F);
        if (elowenTarget == null || elowenHand() == null) return result;
        BlockPos below = BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.5, mc.player.getZ());
        if (!mc.level.isEmptyBlock(below)) return result;

        if (elowenIsValidFace(elowenRaycast(result))) return result;
        float bestPitch = Float.NaN;
        double bestDistance = Double.MAX_VALUE;
        for (float pitch = Math.max(elowenCurrent.getPitch() - 30.0F, -90.0F);
             pitch < Math.min(elowenCurrent.getPitch() + 20.0F, 90.0F); pitch += 0.3F) {
            Rot2f candidate = new Rot2f(yaw, pitch);
            if (!elowenIsValidFace(elowenRaycast(candidate))) continue;
            double distance = Math.abs(pitch - elowenCurrent.getPitch());
            if (distance < bestDistance) {
                bestDistance = distance;
                bestPitch = pitch;
            }
        }
        if (!Float.isNaN(bestPitch)) {
            result.setPitch(bestPitch);
            return result;
        }
        for (float offset = 0.0F; offset < 180.0F; offset += 1.0F) {
            for (int sign = -1; sign <= 1; sign += 2) {
                for (int direction = 0; direction < 2; direction++) {
                    float pitch = Mth.clamp(elowenCurrent.getPitch()
                            + direction * offset * (sign < 0 ? 1.0F : -1.0F), -90.0F, 90.0F);
                    Rot2f candidate = new Rot2f(yaw + sign * offset, pitch);
                    if (elowenIsValidFace(elowenRaycast(candidate))) return candidate;
                }
            }
        }
        return result;
    }

    private HitResult elowenRaycast(Rot2f rotation) {
        if (rotation == null) return null;
        return RaycastUtility.raycastBlock(mc.gameMode.getPickRange(), false,
                rotation.getYaw(), rotation.getPitch(), mc.player.getEyePosition());
    }

    private boolean elowenIsValidFace(HitResult hit) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || elowenTarget == null) return false;
        BlockHitResult blockHit = (BlockHitResult) hit;
        if (!blockHit.getBlockPos().equals(elowenTarget)) return false;
        if (blockHit.getDirection() == Direction.UP || blockHit.getDirection() == Direction.DOWN) return false;
        if (mc.player.onGround()) return true;
        for (int x = elowenTarget.getX() - 1; x <= elowenTarget.getX() + 1; x++) {
            for (int z = elowenTarget.getZ() - 1; z <= elowenTarget.getZ() + 1; z++) {
                if (blockHit.getBlockPos().equals(new BlockPos(x, elowenTarget.getY(), z))) return true;
            }
        }
        return false;
    }

    /** 五个旋转模型：纯公式（Linear/ACA/Curve/Heypixel/None），不写玩家真实视角。 */
    private Rot2f elowenApplyRotation(Rot2f target, float maxStep) {
        Rot2f current = elowenCurrent;
        String model = elowenRotationMode.getValue();
        if ("None".equals(model)) {
            shit.zen.utils.rotation.Rotation sent = RotationHandler.sentRotation;
            return sent != null ? new Rot2f(sent.getYaw(), sent.getPitch())
                    : new Rot2f(mc.player.getYRot(), mc.player.getXRot());
        }
        if ("ACA".equals(model)) {
            float yawStep = Mth.wrapDegrees(target.getYaw() - current.getYaw()) * 0.35F;
            float pitchStep = (target.getPitch() - current.getPitch()) * 0.35F;
            double length = Math.sqrt(yawStep * yawStep + pitchStep * pitchStep);
            if (length > 12.0) {
                double factor = 12.0 / length;
                yawStep *= (float) factor;
                pitchStep *= (float) factor;
            }
            float yaw = current.getYaw() + yawStep;
            float pitch = current.getPitch() + pitchStep;
            if (Math.abs(Mth.wrapDegrees(yaw - target.getYaw())) < 0.5F) yaw = target.getYaw();
            if (Math.abs(pitch - target.getPitch()) < 0.5F) pitch = target.getPitch();
            return new Rot2f(yaw, pitch);
        }
        if ("Curve".equals(model)) {
            if (elowenCurveArrived) {
                elowenCurveStep = maxStep;
                elowenCurveArrived = false;
            }
            if (elowenCurveStep <= 0.0F) elowenCurveStep = maxStep;
            float dx = Mth.wrapDegrees(target.getYaw() - current.getYaw());
            float dy = target.getPitch() - current.getPitch();
            if (Math.abs(dx) < 0.5F && Math.abs(dy) < 0.5F) {
                elowenCurveArrived = true;
                return new Rot2f(target.getYaw(), target.getPitch());
            }
            float yaw = current.getYaw() + Math.max(-elowenCurveStep, Math.min(elowenCurveStep, dx));
            float pitch = current.getPitch() + Math.max(-elowenCurveStep, Math.min(elowenCurveStep, dy));
            elowenCurveStep = Math.max(5.0F, elowenCurveStep * 0.85F);
            return new Rot2f(yaw, pitch);
        }
        if ("Heypixel".equals(model)) {
            if (mc.player.onGround()) {
                elowenGroundTicks++;
                elowenAirTicks = 0;
            } else {
                elowenAirTicks++;
                elowenGroundTicks = 0;
            }
            if (elowenStillTicks-- > 0) return current;
            if (mc.player.onGround()) {
                float yaw = stepTo(current.getYaw(), target.getYaw(), maxStep);
                float pitch = stepTo(current.getPitch(), 90.0F, maxStep);
                boolean aligned = Math.abs(Mth.wrapDegrees(yaw - target.getYaw())) < 1.0F
                        && Math.abs(pitch - 90.0F) < 1.0F;
                if (aligned && !elowenWasAligned) elowenStillTicks = 2;
                elowenWasAligned = aligned;
                return new Rot2f(Mth.wrapDegrees(yaw), pitch);
            }
            elowenWasAligned = false;
            if (elowenAirTicks >= 3) return target;
            float limit = (elowenAirTicks == 1 ? 80.0F : 50.0F)
                    - (float) (0.001 + placeRandom.nextDouble() * 0.004);
            return new Rot2f(Mth.wrapDegrees(stepTo(current.getYaw(), target.getYaw(), limit)),
                    target.getPitch());
        }
        return new Rot2f(stepTo(current.getYaw(), target.getYaw(), maxStep),
                stepTo(current.getPitch(), target.getPitch(), maxStep));
    }

    private static float stepTo(float from, float to, float maxStep) {
        return from + Mth.clamp(Mth.wrapDegrees(to - from), -maxStep, maxStep);
    }

    private void elowenPlaceOrGuard() {
        if (!mc.options.keyUse.isDown() || elowenTarget == null) return;
        int delay = intSetting(elowenPlaceDelay);
        if (delay > 0 && elowenLastPlacedTick >= 0 && elowenTick - elowenLastPlacedTick < delay) return;
        if (elowenTryPlace()) elowenLastPlacedTick = elowenTick;
    }

    private boolean elowenTryPlace() {
        if (placeDelayCounter > 0 || elowenMotionCooldown > 0 || elowenPostPlaceGate > 0) return false;
        InteractionHand hand = elowenHand();
        if (hand == null || elowenTarget == null || elowenCurrent == null) return false;
        HitResult ray = elowenRaycast(elowenCurrent);
        if (ray == null || ray.getType() != HitResult.Type.BLOCK) return false;
        BlockHitResult hit = (BlockHitResult) ray;
        if (!hit.getBlockPos().equals(elowenTarget) || hit.getDirection() == Direction.DOWN) return false;
        if (elowenPacketOrderN.getValue() && (hit.getDirection() != Direction.UP
                || mc.player.onGround() || MovementUtil.isMoving() || elowenJumpPhysicallyDown)) {
            mc.gameMode.useItem(mc.player, hand);
        }
        InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
        if (!result.consumesAction()) return false;
        if (elowenSwing.getValue()) {
            mc.player.swing(hand, false);
            mc.player.connection.send(new ServerboundSwingPacket(hand));
        } else {
            swing(hand);
        }
        placeDelayCounter = Math.max(nextPlaceDelayTicks(), 2);
        elowenPostPlaceGate = 3;
        addPlacedBox(elowenTarget);
        return true;
    }

    /** Epsilon's falling / out-of-reach forced placement retry. */
    private boolean handleEmergencyPlacement() {
        if (mc.player.onGround()) {
            airTicks = 0;
            yLevel = Mth.floor(mc.player.getY()) - 1;
        } else {
            airTicks++;
        }

        getBlockInfo();

        boolean reachable = true;
        if (mc.player.getDeltaMovement().y < -0.1 && blockPos != null) {
            MotionSimulator sim = new MotionSimulator(mc.player);
            sim.simulateWithFriction(2);
            if (blockPos.getY() > sim.y) {
                reachable = false;
            }
        }

        double strength = Math.sqrt(mc.player.getDeltaMovement().x * mc.player.getDeltaMovement().x
                + mc.player.getDeltaMovement().z * mc.player.getDeltaMovement().z);
        if (strength >= 1.5) {
            EpsilonNotificationManager.INSTANCE.warning("Scaffold", "Flying warning", hashCode());
        }

        if (emergencyPlacement.getValue() && (!reachable || strength >= 1.5)
                && rotateCount <= 8 && getBlockCount() >= 1 && canUseBlockResult()) {
            if (blockPos == null) {
                rotateCount = 0;
                lastEmergencyRotation = null;
                return false;
            }
            emergencyPlacementActive = true;
            boolean firstAttempt = rotateCount == 0 || lastEmergencyRotation == null;
            rotateCount++;

            Rot2f forced = getRotation(blockPos, direction);
            activeRotation = forced;
            if (firstAttempt
                    || Math.abs(Mth.wrapDegrees(forced.getYaw() - lastEmergencyRotation.getYaw())) > 1.0E-3F
                    || Math.abs(forced.getPitch() - lastEmergencyRotation.getPitch()) > 1.0E-3F) {
                mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(
                        forced.getYaw(), forced.getPitch(), mc.player.onGround()));
            }
            lastEmergencyRotation = new Rot2f(forced.getYaw(), forced.getPitch());

            swap();
            InteractionHand hand = blockResult.getHand();
            InteractionResult result = mc.gameMode.useItemOn(mc.player, hand,
                    new BlockHitResult(getVec3(blockPos, direction), direction, blockPos, false));
            if (result.consumesAction()) {
                swing(hand);
                if (render.getValue()) {
                    renderBoxes.add(new RenderInfo(new AABB(blockPos.relative(direction)),
                            lineColor.getValue(), sideColor.getValue(), System.currentTimeMillis(),
                            fade.getValue(), shrink.getValue()));
                }
            }
            swapBack();
            return true;
        }

        rotateCount = 0;
        lastEmergencyRotation = null;
        return false;
    }

    private void handleTelly() {
        if (mc.player.onGround() && (strafeInput != 0 || forwardInput != 0)) {
            // Source feeds rawInputYaw through RotationManager.setRotations(..., Rotation Back Speed),
            // i.e. the managed rotation turns back at the configured speed instead of snapping.
            activeRotation = approach(activeRotation,
                    new Rot2f(rawInputYaw, rotation == null ? mc.player.getXRot() : rotation.getPitch()),
                    rotationBackSpeed.getValue().floatValue());
            return;
        }

        rotation = getRotation(blockPos, direction);
        float speed = rotationSpeed.getValue().floatValue();
        if (rotationMode.is("Hypixel")) {
            speed = airTicks <= 1 ? 127.0F : 35.0F;
        } else if (rotationMode.is("Heypixel")) {
            speed = airTicks <= 1 ? rotationSpeed.getValue().floatValue() : rotationSpeed2.getValue().floatValue();
        }
        activeRotation = approach(activeRotation, rotation, speed);

        if (airTicks > tellyTicks.getValue().intValue()) {
            place();
        }
    }

    /** GodBridge Classic uses the normal placement pipeline. */
    private void handleNormal() {
        boolean eagleOverEdge = EpsilonEagle.INSTANCE != null && EpsilonEagle.INSTANCE.isEnabled()
                && EpsilonEagle.INSTANCE.isOverEdge();
        if (eagleOverEdge || !snap.getValue() || !mc.player.onGround()) {
            rotation = getRotation(blockPos, direction);
            activeRotation = approach(activeRotation, rotation, rotationSpeed.getValue().floatValue());
        }
        place();
    }

    /**
     * Uitems（Heypixel / Hypixel）精简分支：沿用 Classic 的方块搜索与旋转求解，
     * 但节奏/速度/右键顺序由 Uitems 设置驱动。26.2 的 SlotHelper/两刻包伪装与
     * SkipTick 自救依赖 1.21 的输入与 tick 取消钩子，这里不伪造。
     */
    private void handleUitems() {
        getBlockInfo();
        boolean heypixel = mode.is("Heypixel");
        boolean telly = heypixel ? uitemsTelly.getValue() : true;
        float backSpeed = heypixel ? floatSetting(uitemsRotationBackSpeed) : 180.0F;
        float speed = heypixel ? floatSetting(uitemsRotationSpeed) : 180.0F;
        int ticks = heypixel ? intSetting(uitemsTellyTicks) : 5;

        if (mc.player.onGround() && MovementUtil.isMoving() && telly) {
            activeRotation = approach(activeRotation, new Rot2f(rawInputYaw,
                    rotation == null ? mc.player.getXRot() : rotation.getPitch()), backSpeed);
        } else {
            rotation = getRotation(blockPos, direction);
            activeRotation = approach(activeRotation, rotation, speed);
        }
        if (uitemsSafeWalk.getValue() && EpsilonEagle.INSTANCE != null
                && EpsilonEagle.INSTANCE.isEnabled() && EpsilonEagle.INSTANCE.isOverEdge()) {
            engineSneakIntent = true;
        }
        // Self rescue mode = SkipTick 需要 ClientLevel 的实体 tick 重定向；本目标无该钩子，
        // 设置仍保留/持久化，但不排队无法被消费的跳刻。
        if (airTicks > ticks) {
            if (uitemsSelfRescueMode.is("SkipTick")) {
                disableStuckForSkipTick();
            }


            if (uitemsInteractBeforePlace.getValue() && blockResult != null && blockResult.found()) {
                mc.gameMode.useItem(mc.player, blockResult.getHand());
            }
            if (!uitemsOverrideRaycast.getValue() || raytraceOverTarget()) place();
            if (uitemsDuplicateRotPlace.getValue() && activeRotation != null) {
                Rot2f original = activeRotation;
                activeRotation = new Rot2f(original.getYaw() + 0.001F, original.getPitch());
                place();
                activeRotation = original;
            }
        }
    }

    /**
     * Raven B4 精简分支：真正的方块搜索/旋转/放置仍然执行，FastScaffold 13 档状态机、
     * Tower 联动与 skip-tick 自救没有 1.20.1 对应钩子，因此不伪造这些状态。
     * ravenSlowOnEnable / ravenSlowSpeedPotion 也刻意不改 TimerManager：EpsilonTimer
     * 每刻重申自己的基准倍率，抢 timer 槽位只会让两边的计时互相打架。
     */
    private void handleRaven() {
        getBlockInfo();
        rotation = getRotation(blockPos, direction);
        if (rotation == null) {
            activeRotation = null;
            return;
        }
        if (ravenRotationMode.is("None") || ravenSafeWalk.getValue()) {
            activeRotation = new Rot2f(mc.player.getYRot(), mc.player.getXRot());
        } else {
            float precision = switch (ravenPrecision.getValue()) {
                case "Low" -> 40.0F;
                case "Medium" -> 20.0F;
                case "VeryHigh" -> 1.5F;
                default -> 5.0F;
            };
            activeRotation = approach(activeRotation, rotation, precision);
        }
        if (ravenJumpFacingForward.getValue() && mc.player.onGround() && MovementUtil.isMoving()) {
            engineJumpIntent = true;
        }
        int every = intSetting(ravenSneakEvery);
        if (every > 0 && ravenPlaced % every == 0) engineSneakIntent = true;
        if (!ravenAutoSwap.getValue() && (blockResult == null || !blockResult.found())) return;

        silentSwingNow = ravenSilentSwing.getValue();
        int before = placeDelayCounter;
        place();
        if (placeDelayCounter > before) ravenPlaced++;
        silentSwingNow = false;
        // MultiPlace 源实现会在同一刻追放 Extra1/Extra2 块；共享冷却会拒绝重复交互，
        // 因此这里保留设置但不绕过冷却（绕过等于同刻放置多块，必被反作弊记录）。
    }

    /** Step-limited rotation update, matching RotationManager.setRotations(rotation, speed). */
    private Rot2f approach(Rot2f current, Rot2f target, float speed) {
        if (target == null) return current;
        if (current == null) return new Rot2f(target.getYaw(), target.getPitch());
        float yawDiff = Mth.wrapDegrees(target.getYaw() - current.getYaw());
        float pitchDiff = target.getPitch() - current.getPitch();
        float yawStep = Mth.clamp(yawDiff, -speed, speed);
        float pitchStep = Mth.clamp(pitchDiff, -speed, speed);
        return new Rot2f(current.getYaw() + yawStep, current.getPitch() + pitchStep);
    }

    private boolean raytraceOverTarget() {
        if (blockPos == null || direction == null || activeRotation == null) return false;
        return raytrace.is("Strict")
                ? RaycastUtility.overBlock(activeRotation, blockPos, direction, true)
                : RaycastUtility.overBlock(activeRotation, blockPos, null, false);
    }

    private void place() {
        if (!onAir() || blockPos == null || direction == null || !canUseBlockResult()) return;
        if (placeDelayCounter > 0) return;
        if (!rotationSyncedForPlacement()) return;
        if (!raytraceOverTarget()) return;

        placeOn(new BlockHitResult(getVec3(blockPos, direction), direction, blockPos, false), true);
    }

    private boolean placeOn(BlockHitResult hit, boolean renderPlacement) {
        if (!canUseBlockResult()) return false;

        swap();
        InteractionHand hand = blockResult.getHand();
        InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
        boolean placed = result.consumesAction();

        if (placed) {
            placeDelayCounter = nextPlaceDelayTicks();
            swing(hand);
            if (renderPlacement && render.getValue()) {
                renderBoxes.add(new RenderInfo(new AABB(hit.getBlockPos().relative(hit.getDirection())),
                        lineColor.getValue(), sideColor.getValue(), System.currentTimeMillis(),
                        fade.getValue(), shrink.getValue()));
            }
        }

        swapBack();
        return placed;
    }

    private void swing(InteractionHand hand) {
        if (silentSwingNow) {
            mc.player.connection.send(new ServerboundSwingPacket(hand));
        } else if (swingHand.getValue()) {
            mc.player.swing(hand);
        }
    }

    private int getYLevel() {
        if (!mc.options.keyJump.isDown() && MovementUtil.isMoving() && mode.is("TellyBridge")
                && Math.abs(yLevel - (Mth.floor(mc.player.getY()) - 1)) <= 1.25) {
            return yLevel;
        }
        return Mth.floor(mc.player.getY()) - 1;
    }

    private void getBlockInfo() {
        lengthSqr = 4.5 * 4.5;
        blockPos = null;
        direction = null;

        Vec3 baseVec = mc.player.getEyePosition();
        BlockPos base = BlockPos.containing(baseVec.x, getYLevel(), baseVec.z);
        int baseX = base.getX();
        int baseZ = base.getZ();

        if (!onAir()) return;
        if (checkBlock(baseVec, base)) return;

        for (int d = 1; d <= 6; d++) {
            if (checkBlock(baseVec, new BlockPos(baseX, getYLevel() - d, baseZ))) return;

            for (int x = 0; x <= d; x++) {
                for (int z = 0; z <= d - x; z++) {
                    int y = d - x - z;
                    for (int rev1 = 0; rev1 <= 1; rev1++) {
                        for (int rev2 = 0; rev2 <= 1; rev2++) {
                            BlockPos pos = new BlockPos(
                                    baseX + (rev1 == 0 ? x : -x),
                                    getYLevel() - y,
                                    baseZ + (rev2 == 0 ? z : -z));
                            checkBlock(baseVec, pos);
                        }
                    }
                }
            }
        }
    }

    private boolean checkBlock(Vec3 baseVec, BlockPos pos) {
        if (!onAir() || pos.getY() > getYLevel()) return false;

        Vec3 center = Vec3.atBottomCenterOf(pos);
        for (Direction dir : DIRECTIONS) {
            Vec3 normal = new Vec3(dir.getNormal().getX(), dir.getNormal().getY(), dir.getNormal().getZ());
            Vec3 hit = center.add(normal.scale(0.5));
            BlockPos baseBlockPos = pos.relative(dir);

            BlockState state = mc.level.getBlockState(baseBlockPos);
            if (state.getCollisionShape(mc.level, baseBlockPos).isEmpty()
                    || state.getMenuProvider(mc.level, baseBlockPos) != null) {
                continue;
            }

            Direction face = dir.getOpposite();
            Vec3 relevant = hit.subtract(baseVec);

            if (relevant.lengthSqr() > lengthSqr || relevant.dot(normal) < 0.0) continue;
            if (face == Direction.UP && MovementUtil.isMoving() && !mc.options.keyJump.isDown()) continue;

            lengthSqr = relevant.lengthSqr();
            blockPos = baseBlockPos;
            direction = face;
            return true;
        }
        return false;
    }

    private Rot2f getRotation(BlockPos pos, Direction dir) {
        if (rotation == null) {
            return new Rot2f(Mth.wrapDegrees(mc.player.getYRot() - 135.0F), 82.0F);
        }
        if (!onAir() || pos == null || dir == null) {
            return rotation;
        }

        Rot2f calculated = RotationUtils.calculate(pos, dir);
        float[] yawArray = {-135F, -90F, -45F, 0F, 45F, 90F, 135F, 180F};
        float baseYaw = Mth.wrapDegrees(inputYaw - 180);

        for (int i = 1; i < yawArray.length; i++) {
            float key = yawArray[i];
            int j = i - 1;
            while (j >= 0 && Math.abs(Mth.wrapDegrees(baseYaw - yawArray[j]))
                    > Math.abs(Mth.wrapDegrees(baseYaw - key))) {
                yawArray[j + 1] = yawArray[j];
                j--;
            }
            yawArray[j + 1] = key;
        }

        float[] pitchArray = {75.0F, 82.0F, 87.0F};
        float[] finalYawArray = new float[yawArray.length + 1];
        System.arraycopy(yawArray, 0, finalYawArray, 0, yawArray.length);
        finalYawArray[yawArray.length] = calculated.getYaw();

        for (float yaw : finalYawArray) {
            if (degrees45.getValue() && yaw % 90 == 0) continue;
            for (float pitch : pitchArray) {
                Rot2f candidate = new Rot2f(yaw + random(-0.3F, 0.3F), pitch + random(-0.3F, 0.3F));
                if (overBlock(candidate, pos, dir)) return candidate;
            }
            for (int pitch = -90; pitch < 90; pitch++) {
                Rot2f candidate = new Rot2f(yaw, pitch);
                if (overBlock(candidate, pos, dir)) return candidate;
            }
        }

        return calculated;
    }

    private boolean overBlock(Rot2f candidate, BlockPos pos, Direction dir) {
        return raytrace.is("Strict")
                ? RaycastUtility.overBlock(candidate, pos, dir, true)
                : RaycastUtility.overBlock(candidate, pos, null, false);
    }

    private boolean onAir() {
        Vec3 baseVec = mc.player.getEyePosition();
        BlockPos base = BlockPos.containing(baseVec.x, getYLevel(), baseVec.z);
        return mc.level.getBlockState(base).canBeReplaced();
    }

    private Vec3 getVec3(BlockPos pos, Direction face) {
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;

        if (face != Direction.UP && face != Direction.DOWN) {
            y += 0.08;
        } else {
            x += random(-0.3, 0.3);
            z += random(-0.3, 0.3);
        }
        if (face == Direction.WEST || face == Direction.EAST) {
            z += random(-0.3, 0.3);
        }
        if (face == Direction.SOUTH || face == Direction.NORTH) {
            x += random(-0.3, 0.3);
        }
        return new Vec3(x, y, z);
    }

    private static float random(float min, float max) {
        return min + placeRandomFloat(max - min);
    }

    private static double random(double min, double max) {
        return min + Math.random() * (max - min);
    }

    private static float placeRandomFloat(float range) {
        return (float) (Math.random() * range);
    }

    private FindItemResult findBlockResult() {
        ItemStack offhand = mc.player.getOffhandItem();
        if (isValidStack(offhand)) {
            return new FindItemResult(40, offhand.getCount(), offhand.getMaxStackSize());
        }
        return swapMode.is("InvSwitch")
                ? InvUtils.find(this::isValidStack)
                : InvUtils.findInHotbar(this::isValidStack);
    }

    private boolean canUseBlockResult() {
        if (blockResult == null) return false;
        if (blockResult.isOffhand()) return isValidStack(mc.player.getOffhandItem());
        return !swapMode.is("None") || isValidStack(mc.player.getInventory().getItem(mc.player.getInventory().selected));
    }

    private void swap() {
        if (blockResult.isOffhand()) return;

        if (swapMode.is("Normal")) {
            int selectedSlot = mc.player.getInventory().selected;
            InvUtils.swap(blockResult.slot(), true);
            if (swapBack.getValue() && blockResult.slot() != selectedSlot) {
                shouldSwapBack = true;
            }
        } else if (swapMode.is("Silent")) {
            InvUtils.swap(blockResult.slot(), true);
        } else if (swapMode.is("InvSwitch")) {
            InvUtils.invSwap(blockResult.slot());
        }
    }

    private void swapBack() {
        if (blockResult.isOffhand()) return;
        if (swapMode.is("Silent")) {
            InvUtils.swapBack();
        } else if (swapMode.is("InvSwitch")) {
            InvUtils.invSwapBack();
        }
    }

    public boolean isValidStack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem)) return false;

        String name = stack.getDisplayName().getString();
        if (name.contains("Click") || name.contains("点击")) return false;
        if (stack.getItem() instanceof StandingAndWallBlockItem) return false;

        Block block = ((BlockItem) stack.getItem()).getBlock();
        if (block instanceof FlowerBlock || block instanceof BushBlock
                || block instanceof FungusBlock || block instanceof CropBlock) return false;

        return !(block instanceof SlabBlock) && !BLACKLISTED_BLOCKS.contains(block)
                && !blacklistedBlocks.getValue().contains(block);
    }

    public int getBlockCount() {
        if (mc.player == null) return 91;

        int total = 0;
        if (isValidStack(mc.player.getOffhandItem())) {
            total += mc.player.getOffhandItem().getCount();
        }
        int maxSlot = swapMode.is("InvSwitch") ? 36 : 9;
        for (int i = 0; i < maxSlot; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (isValidStack(stack)) total += stack.getCount();
        }
        return total;
    }

    public boolean isEmergencyPlacementActive() {
        return isEnabled() && emergencyPlacementActive;
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc.isSameThread()) {
            handlePacket(event);
        } else {
            PacketEvent copy = new PacketEvent(event.getPacket(), event.isIncomingRaw());
            mc.execute(() -> handlePacket(copy));
        }
    }

    private void handlePacket(PacketEvent event) {
        if (mc.player == null) return;
        if (event.isIncomingRaw()) {
            if (toggleOnTeleport.getValue() && pearlUsePacketSent
                    && event.getPacket() instanceof ClientboundPlayerPositionPacket) {
                pearlUsePacketSent = false;
                setEnabled(false);
            }
        } else if (event.getPacket() instanceof ServerboundUseItemPacket packet) {
            ItemStack used = mc.player.getItemInHand(packet.getHand());
            if (used.is(Items.ENDER_PEARL)
                    || used.isEmpty() && mc.player.getCooldowns().isOnCooldown(Items.ENDER_PEARL)) {
                pearlUsePacketSent = true;
            }
        } else if (event.getPacket() instanceof ServerboundMovePlayerPacket movePacket) {
            // 记录真正发给服务端的角度，供 Polar 的 OnTick 同步闸门使用。
            polarServerYaw = movePacket.getYRot(mc.player.getYRot());
            polarServerPitch = movePacket.getXRot(mc.player.getXRot());
    }
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        airTicks = 0;
        yLevel = 0;
        blockPos = null;
        direction = null;
        rotation = null;
        activeRotation = null;
        lastEmergencyRotation = null;
        releaseAppliedRotation();
        rotateCount = 0;
        placeDelayCounter = 0;
        renderBoxes.clear();
        resetEngineState();
        SkipTickUtility.reset();
        disableStuckForSkipTick();
    }

    /** Elowen 的 Block HUD：屏幕中央药丸，文字与 Y 偏移由 Elowen 设置决定。 */
    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (!isEnabled() || !isElowenMode() || !elowenBlockCount.getValue()
                || mc.player == null || mc.getWindow() == null) return;
        countElowenBlocks();
        String label = "Block: " + elowenHotbarCount;
        GuiGraphics graphics = event.guiGraphics();
        int screenWidth = mc.getWindow().getGuiScaledWidth();
        int screenHeight = mc.getWindow().getGuiScaledHeight();
        int textWidth = mc.font.width(label);
        int width = textWidth + 10;
        int height = 20;
        int x = Mth.clamp((screenWidth - width) / 2, 0, Math.max(0, screenWidth - width));
        int y = Mth.clamp((int) (screenHeight / 2.0F - floatSetting(elowenHudY)), 0,
                Math.max(0, screenHeight - height));
        graphics.fill(x, y, x + width, y + height, 0xB0141414);
        graphics.fill(x, y, x + width, y + 3, 0xFF06B0F1);
        graphics.drawString(mc.font, label, x + 5, y + 5, 0xFFFFFFFF);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (!isEnabled() || !render.getValue() || renderBoxes.isEmpty() || mc.gameRenderer == null) return;

        long time = System.currentTimeMillis();
        long fadeTimeValue = Math.max(1L, fadeTime.getValue().longValue());
        renderBoxes.removeIf(box -> time - box.startTime() > fadeTimeValue);
        if (renderBoxes.isEmpty()) return;

        PoseStack poseStack = event.poseStack();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();

        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float prevLineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH);
        ShaderInstance prevShader = RenderSystem.getShader();
        float[] shaderColor = RenderSystem.getShaderColor();
        float prevRed = shaderColor[0];
        float prevGreen = shaderColor[1];
        float prevBlue = shaderColor[2];
        float prevAlpha = shaderColor[3];

        poseStack.pushPose();
        try {
            poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            // Render3DScheduler.addOutlineBox defaults to 2px; OpenZen's helper leaves the width at 1.
            RenderSystem.lineWidth(2.0F);

            for (RenderInfo box : renderBoxes) {
                float progress = Mth.clamp((float) (time - box.startTime()) / fadeTimeValue, 0.0F, 1.0F);
                double scale = 1.0;
                if (box.shrink()) {
                    scale = 1.0 - easeInOutExpo(progress);
                    if (scale <= 1.0e-4) continue;
                }
                float alphaFactor = box.fade() ? Mth.clamp(1.0F - progress, 0.0F, 1.0F) : 1.0F;

                Color side = withAlpha(box.sideColor(), alphaFactor);
                Color line = withAlpha(box.lineColor(), alphaFactor);
                AABB renderBox = box.aabb();
                if (box.shrink()) {
                    renderBox = AABB.ofSize(renderBox.getCenter(),
                            renderBox.getXsize() * scale, renderBox.getYsize() * scale, renderBox.getZsize() * scale);
                }

                RenderSystem.setShaderColor(side.getRed() / 255.0F, side.getGreen() / 255.0F,
                        side.getBlue() / 255.0F, side.getAlpha() / 255.0F);
                shit.zen.utils.render.RenderUtil.drawSolidBox(renderBox, poseStack);
                RenderSystem.setShaderColor(line.getRed() / 255.0F, line.getGreen() / 255.0F,
                        line.getBlue() / 255.0F, line.getAlpha() / 255.0F);
                shit.zen.utils.render.RenderUtil.drawOutlineBox(renderBox, poseStack);
            }
        } finally {
            RenderSystem.setShaderColor(prevRed, prevGreen, prevBlue, prevAlpha);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.depthMask(prevDepthMask);
            if (prevDepthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb,
                    prevBlendSrcAlpha, prevBlendDstAlpha);
            RenderSystem.lineWidth(prevLineWidth);
            poseStack.popPose();
        }
    }

    private static Color withAlpha(Color color, float factor) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                (int) (color.getAlpha() * factor));
    }

    /** Easing.EASE_IN_OUT_EXPO.getFunction() in 1.20.1-compatible form. */
    private static double easeInOutExpo(double progress) {
        if (progress <= 0.0) return 0.0;
        if (progress >= 1.0) return 1.0;
        return progress < 0.5
                ? Math.pow(2.0, 20.0 * progress - 10.0) / 2.0
                : (2.0 - Math.pow(2.0, -20.0 * progress + 10.0)) / 2.0;
    }

    private record RenderInfo(AABB aabb, Color lineColor, Color sideColor,
                              long startTime, boolean fade, boolean shrink) {
    }
}
