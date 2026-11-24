package shit.zen.epsilon.modules.impl.movement;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ShaderInstance;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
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
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.RenderEvent;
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
 * Core Epsilon Scaffold rewritten for Minecraft 1.20.1 / OpenZen.
 *
 * <p>Keeps the classic TellyBridge / GodBridge pipeline: target search, managed
 * rotations (Static / Hypixel / Heypixel timing), swap modes, delayed placement,
 * emergency placement and fading placement previews. The 26.2-only subsystem
 * engines (Polar, Uitems, Elowen, RavenB4) are documented as not ported in the
 * delivery report instead of being faked here.</p>
 */
public class EpsilonScaffold extends Module {

    public static EpsilonScaffold INSTANCE;

    private enum Mode {
        TellyBridge,
        GodBridge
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

    private final ModeSetting mode = new ModeSetting("Mode", "TellyBridge", "GodBridge").withDefault("TellyBridge");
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

    public EpsilonScaffold() {
        super("Scaffold", Category.MOVEMENT);
        INSTANCE = this;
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
        SkipTickUtility.reset();
        super.onDisable();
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

        // The source injects a per-tick jump into PlayerTickEvent; OpenZen's
        // KeyboardInputPatch maps StrafeEvent.sprinting onto the jump input.
        if (mode.is("TellyBridge") && mc.player.onGround() && !mc.options.keyJump.isDown()
                && MovementUtil.isMoving()) {
            event.setSprinting(true);
        }
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (mc.screen != null) return;
        emergencyPlacementActive = false;

        if (placeDelayCounter > 0) placeDelayCounter--;

        blockResult = findBlockResult();
        if (blockResult == null || !blockResult.found()) {
            activeRotation = null;
            return;
        }

        if (handleEmergencyPlacement()) return;

        if (mode.is("TellyBridge")) {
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
            placeDelayCounter = placeDelay.getValue().intValue()
                    + (placeDelayRandom.getValue().intValue() > 0
                    ? placeRandom.nextInt(placeDelayRandom.getValue().intValue() + 1) : 0);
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
        if (swingHand.getValue()) mc.player.swing(hand);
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

        return !(block instanceof SlabBlock) && !BLACKLISTED_BLOCKS.contains(block);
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
        SkipTickUtility.reset();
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
