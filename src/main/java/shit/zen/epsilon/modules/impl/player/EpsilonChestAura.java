package shit.zen.epsilon.modules.impl.player;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import shit.zen.epsilon.util.Rot2f;
import shit.zen.epsilon.util.RotationUtility;
import shit.zen.epsilon.util.RotationUtils;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Automatically opens nearby containers. OpenZen has no Epsilon-style rotation
 * manager, so the smoothed rotation is applied through RotationHandler with the
 * same semantics as Epsilon's lowest priority rotation request.
 */
public class EpsilonChestAura extends Module {

    public static EpsilonChestAura INSTANCE;

    public final BooleanSetting chests = new BooleanSetting("Chests", true);
    public final BooleanSetting furnaces = new BooleanSetting("Furnaces", false);
    public final BooleanSetting blastFurnaces = new BooleanSetting("Blast Furnaces", false);
    public final BooleanSetting smokers = new BooleanSetting("Smokers", false);
    public final BooleanSetting brewingStands = new BooleanSetting("Brewing Stands", false);
    public final BooleanSetting swing = new BooleanSetting("Swing", true);
    public final BooleanSetting pauseOnEat = new BooleanSetting("Pause On Eat", true);
    public final BooleanSetting requireStealer = new BooleanSetting("Require Stealer", true);
    public final BooleanSetting ignoreOtherOpened = new BooleanSetting("Ignore Other Opened", false);
    public final NumberSetting range = new NumberSetting("Range", 4.5, 0.0, 7.0, 0.1);
    public final NumberSetting throughWallRange = new NumberSetting("Through Wall Range", 4.5, 0.0, 7.0, 0.1);
    public final NumberSetting cancelRange = new NumberSetting("Cancel Range", 0.0, 0.0, 20.0, 0.1);
    public final NumberSetting delay = new NumberSetting("Delay", 400, 0, 1000, 1);
    public final NumberSetting turnSpeed = new NumberSetting("Turn Speed", 180.0, 0.0, 180.0, 0.1);
    public final BooleanSetting disableInHypixelLobby = new BooleanSetting("Disable In Hypixel Lobby", false);

    private final Timer timer = new Timer();
    private final Set<BlockPos> clickedContainers = new HashSet<>();
    private final Set<BlockPos> playerClickedContainers = new HashSet<>();
    private final Rot2f currentRotation = new Rot2f(0.0F, 0.0F);

    private Predicate<Rot2f> rotationCheck;
    private boolean rotationReady;
    private ClientLevel trackedLevel;
    private boolean opening;
    private long openingStartedAt;

    public EpsilonChestAura() {
        super("Chest Aura", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        opening = false;
        openingStartedAt = 0L;
        clearRotationRequest();
        currentRotation.set(mc != null && mc.player != null ? mc.player.getYRot() : 0.0F,
                mc != null && mc.player != null ? mc.player.getXRot() : 0.0F);
        timer.reset();
        updateTrackedLevel();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        opening = false;
        openingStartedAt = 0L;
        clearRotationRequest();
    }

    @EventTarget(value = 4)
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;
        updateTrackedLevel();

        if (opening) {
            if (mc.screen instanceof AbstractContainerScreen<?>) return;
            if (System.currentTimeMillis() - openingStartedAt < 1000L) return;
            opening = false;
            timer.reset();
        }

        if (shouldPause() || !timer.hasPassedOrEqual(delay.getValue().longValue())) return;

        if (hasNearbyPlayer()) {
            if (mc.screen instanceof AbstractContainerScreen<?>) {
                mc.player.closeContainer();
            }
            return;
        }

        if (mc.screen instanceof AbstractContainerScreen<?>) return;

        Target target = findTarget();
        if (target == null) return;

        Rot2f targetRotation = RotationUtils.calculate(mc.player.getEyePosition(), target.hit().getLocation());
        setRotations(targetRotation, turnSpeed.getValue().doubleValue(), rotation -> hitsTarget(rotation, target));
        if (!rotationReady) return;

        BlockHitResult hit = raycastTarget(currentRotation, target.pos(), target.throughWalls());
        if (hit == null || !hit.getBlockPos().equals(target.pos())) return;

        if (mc.gameMode == null || mc.getConnection() == null) return;
        InteractionResult result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        if (!result.consumesAction()) return;

        playerClickedContainers.add(target.pos());
        clickedContainers.add(target.pos());
        opening = true;
        openingStartedAt = System.currentTimeMillis();
        if (swing.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else {
            mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) return;

        if (event.isIncoming()) {
            if (event.getPacket() instanceof ClientboundBlockEventPacket packet) {
                markContainerOpened(packet.getPos());
            } else if (event.getPacket() instanceof ClientboundSoundPacket packet) {
                markContainerOpened(BlockPos.containing(packet.getX(), packet.getY(), packet.getZ()));
            } else if (event.getPacket() instanceof ClientboundContainerClosePacket) {
                finishOpening();
            }
        } else {
            if (event.getPacket() instanceof ServerboundUseItemOnPacket packet) {
                BlockPos pos = packet.getHitResult().getBlockPos();
                if (isSelectedContainer(mc.level.getBlockEntity(pos))) {
                    clickedContainers.add(pos.immutable());
                    playerClickedContainers.add(pos.immutable());
                }
            } else if (event.getPacket() instanceof ServerboundContainerClosePacket) {
                finishOpening();
            }
        }
    }

    private void setRotations(Rot2f target, double speed, Predicate<Rot2f> check) {
        rotationCheck = check;

        double maxStep = Mth.clamp(speed, 0.0, 180.0);
        if (maxStep >= 180.0) {
            currentRotation.set(target);
        } else if (maxStep > 0.0) {
            float yawDiff = Mth.wrapDegrees(target.getYaw() - currentRotation.getYaw());
            float pitchDiff = target.getPitch() - currentRotation.getPitch();
            double distance = Math.sqrt(yawDiff * yawDiff + pitchDiff * pitchDiff);
            if (distance <= maxStep) {
                currentRotation.set(target);
            } else {
                currentRotation.set(
                        Mth.wrapDegrees(currentRotation.getYaw() + (float) (yawDiff / distance * maxStep)),
                        Mth.clamp(currentRotation.getPitch() + (float) (pitchDiff / distance * maxStep), -90.0F, 90.0F));
            }
        }

        rotationReady = rotationCheck == null || rotationCheck.test(currentRotation);

        // Lowest priority: never take the rotation away from an OpenZen module
        // that has already claimed it this tick.
        if (!RotationHandler.isRotating) {
            RotationHandler.setTargetRotation(new Rotation(currentRotation.getYaw(), currentRotation.getPitch()));
            RotationHandler.isRotating = true;
        }
    }

    private void clearRotationRequest() {
        rotationCheck = null;
        rotationReady = false;
    }

    private boolean shouldPause() {
        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        if (scaffold != null && scaffold.isEnabled()) return true;

        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        if (killAura != null && killAura.isEnabled() && killAura.target != null) return true;

        if (pauseOnEat.getValue() && isEating()) return true;

        EpsilonStealer stealer = EpsilonStealer.INSTANCE;
        if (this.requireStealer.getValue() && (stealer == null || !stealer.isEnabled())) return true;

        return disableInHypixelLobby.getValue() && isInLobby();
    }

    private boolean isEating() {
        return mc.player.isUsingItem()
                && (mc.player.getMainHandItem().isEdible() || mc.player.getOffhandItem().isEdible());
    }

    private boolean hasNearbyPlayer() {
        double distance = cancelRange.getValue().doubleValue();
        if (distance <= 0.0) return false;

        double distanceSq = distance * distance;
        for (Player player : mc.level.players()) {
            if (player != mc.player && player.distanceToSqr(mc.player) <= distanceSq) {
                return true;
            }
        }
        return false;
    }

    private Target findTarget() {
        int radius = (int) Math.ceil(range.getValue().doubleValue());
        BlockPos origin = mc.player.blockPosition();
        Vec3 eyes = mc.player.getEyePosition();

        return BlockPos.betweenClosedStream(origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius))
                .map(BlockPos::immutable)
                .filter(pos -> isSelectedContainer(mc.level.getBlockEntity(pos)))
                .filter(pos -> !isBlockedChest(pos))
                .filter(pos -> !wasAlreadyOpened(pos))
                .map(pos -> createTarget(pos, eyes))
                .filter(Objects::nonNull)
                .min(Comparator.comparingDouble(target -> eyes.distanceToSqr(Vec3.atCenterOf(target.pos()))))
                .orElse(null);
    }

    private Target createTarget(BlockPos pos, Vec3 eyes) {
        double distanceSq = eyes.distanceToSqr(Vec3.atCenterOf(pos));
        double maxRange = range.getValue().doubleValue();
        if (distanceSq > maxRange * maxRange) return null;

        BlockHitResult visibleHit = mc.level.clip(new ClipContext(
                eyes,
                Vec3.atCenterOf(pos),
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                mc.player
        ));
        if (visibleHit.getType() == HitResult.Type.BLOCK && visibleHit.getBlockPos().equals(pos)) {
            return new Target(pos, visibleHit, false);
        }

        double wallRange = throughWallRange.getValue().doubleValue();
        if (distanceSq > wallRange * wallRange) return null;

        Rot2f rotation = RotationUtils.calculate(eyes, Vec3.atCenterOf(pos));
        BlockHitResult throughWallHit = raycastTarget(rotation, pos, true);
        return throughWallHit == null ? null : new Target(pos, throughWallHit, true);
    }

    private boolean hitsTarget(Rot2f rotation, Target target) {
        BlockHitResult hit = raycastTarget(rotation, target.pos(), target.throughWalls());
        return hit != null && hit.getBlockPos().equals(target.pos());
    }

    private BlockHitResult raycastTarget(Rot2f rotation, BlockPos pos, boolean throughWalls) {
        Vec3 start = mc.player.getEyePosition(1.0F);
        Vec3 direction = RotationUtility.getRotationVector(rotation.getPitch(), rotation.getYaw());
        Vec3 end = start.add(direction.scale(range.getValue().doubleValue()));

        if (!throughWalls) {
            BlockHitResult hit = mc.level.clip(new ClipContext(
                    start,
                    end,
                    ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE,
                    mc.player
            ));
            return hit.getType() == HitResult.Type.BLOCK ? hit : null;
        }

        BlockState state = mc.level.getBlockState(pos);
        VoxelShape shape = state.getShape(mc.level, pos);
        return shape.isEmpty() ? null : shape.clip(start, end, pos);
    }

    private boolean isSelectedContainer(BlockEntity blockEntity) {
        if (blockEntity instanceof ChestBlockEntity) return chests.getValue();
        if (blockEntity instanceof BlastFurnaceBlockEntity) return blastFurnaces.getValue();
        if (blockEntity instanceof SmokerBlockEntity) return smokers.getValue();
        if (blockEntity instanceof FurnaceBlockEntity) return furnaces.getValue();
        return blockEntity instanceof BrewingStandBlockEntity && brewingStands.getValue();
    }

    private boolean isBlockedChest(BlockPos pos) {
        BlockPos above = pos.above();
        return mc.level.getBlockEntity(pos) instanceof ChestBlockEntity
                && mc.level.getBlockState(above).isRedstoneConductor(mc.level, above);
    }

    private boolean wasAlreadyOpened(BlockPos pos) {
        return ignoreOtherOpened.getValue()
                ? playerClickedContainers.contains(pos)
                : clickedContainers.contains(pos);
    }

    private void markContainerOpened(BlockPos pos) {
        if (isSelectedContainer(mc.level.getBlockEntity(pos))) {
            clickedContainers.add(pos.immutable());
        }
    }

    private void finishOpening() {
        if (!opening) return;
        opening = false;
        openingStartedAt = 0L;
        timer.reset();
    }

    private void updateTrackedLevel() {
        if (trackedLevel == mc.level) return;
        trackedLevel = mc.level;
        clickedContainers.clear();
        playerClickedContainers.clear();
        opening = false;
        openingStartedAt = 0L;
    }

    private boolean isInLobby() {
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity.getName().getString().contains("\u00a7e\u00a7lCLICK TO PLAY")) {
                return true;
            }
        }
        return mc.player.getInventory().getItem(8).is(Items.NETHER_STAR)
                && mc.player.getInventory().getItem(0).is(Items.COMPASS);
    }

    private record Target(BlockPos pos, BlockHitResult hit, boolean throughWalls) {
    }
}
