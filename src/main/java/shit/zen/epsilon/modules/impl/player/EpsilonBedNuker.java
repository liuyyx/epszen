package shit.zen.epsilon.modules.impl.player;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ShaderInstance;
import java.awt.Color;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.epsilon.modules.impl.movement.EpsilonScaffold;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.game.RayTraceUtil;
import shit.zen.utils.game.RotationUtil;
import shit.zen.utils.render.RenderUtil;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

public class EpsilonBedNuker extends Module {

    public static EpsilonBedNuker INSTANCE;

    private final NumberSetting range = new NumberSetting("Range", 4.5, 1.0, 6.0, 0.1);
    private final BooleanSetting throughWalls = new BooleanSetting("Through Walls", false);
    private final BooleanSetting rotate = new BooleanSetting("Rotate", true);
    private final NumberSetting rotationSpeed = new NumberSetting("Rotation Speed", 180, 10, 180, 10, rotate::getValue);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true);
    private final BooleanSetting esp = new BooleanSetting("ESP", true);

    private BlockPos currentTarget;
    private Direction currentFace;
    private boolean startedBreaking;
    private BlockPos trackedBedPos;
    private Direction trackedBedFace;
    private Rotation appliedRotation;

    public EpsilonBedNuker() {
        super("Bed Nuker", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetBreaking();
        trackedBedPos = null;
        trackedBedFace = null;
        clearRotation();
    }

    @EventTarget
    public void onTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            return;
        }

        if (shouldPauseBreaking()) {
            clearBreakingState();
            clearRotation();
            return;
        }

        double maxRange = range.getValue().doubleValue();
        Vec3 eyes = mc.player.getEyePosition(1.0F);
        boolean bedTargetNow;

        if (isCurrentBreakStillValid(eyes, maxRange)) {
            bedTargetNow = isBedBlock(currentTarget);
        } else {
            TargetData nextTarget = findTarget();
            if (nextTarget == null) {
                resetBreaking();
                clearRotation();
                return;
            }
            resetBreaking();
            currentTarget = nextTarget.pos();
            currentFace = nextTarget.face();
            trackedBedPos = nextTarget.sourceBedPos();
            trackedBedFace = nextTarget.sourceBedFace();
            bedTargetNow = nextTarget.bedTarget();
        }

        if (rotate.getValue()) {
            Rotation target = RotationUtil.exactRotation(eyes, currentAimPoint(bedTargetNow));
            if (!bedTargetNow || isBedHit(target, maxRange)) {
                applyRotation(target);
            } else {
                clearRotation();
            }
        } else {
            clearRotation();
        }

        if (!startedBreaking) {
            mc.gameMode.startDestroyBlock(currentTarget, currentFace);
            startedBreaking = true;
        }
        mc.gameMode.continueDestroyBlock(currentTarget, currentFace);

        if (swingHand.getValue()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        } else {
            mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        }

        if (mc.level.getBlockState(currentTarget).isAir()) {
            resetBreaking();
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (!esp.getValue() || currentTarget == null || mc.level == null || mc.gameRenderer == null) {
            return;
        }
        VoxelShape shape = mc.level.getBlockState(currentTarget).getShape(mc.level, currentTarget);
        AABB box = shape.isEmpty() ? new AABB(currentTarget) : shape.bounds().move(currentTarget);
        Color color = new Color(255, 0, 0, 50);
        PoseStack poseStack = event.poseStack();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        boolean previousBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean previousDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean previousDepthMask = GL11.glGetInteger(GL11.GL_DEPTH_WRITEMASK) != 0;
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        ShaderInstance prevShader = RenderSystem.getShader();
        poseStack.pushPose();
        try {
            poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderUtil.drawFilledColoredBox(box, poseStack, color, color);
        } finally {
            RenderSystem.depthMask(previousDepthMask);
            RenderSystem.setShader(() -> prevShader);
            if (previousDepthTest) {
                RenderSystem.enableDepthTest();
            } else {
                RenderSystem.disableDepthTest();
            }
            if (previousBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb,
                    prevBlendSrcAlpha, prevBlendDstAlpha);
            poseStack.popPose();
        }
    }

    public BlockPos getCurrentTarget() {
        return currentTarget;
    }

    public boolean isBreakingTarget() {
        return isEnabled() && startedBreaking && currentTarget != null;
    }

    private boolean isCurrentBreakStillValid(Vec3 eyes, double maxRange) {
        if (currentTarget == null || currentFace == null) {
            return false;
        }
        BlockState state = mc.level.getBlockState(currentTarget);
        if (state.isAir()) {
            return false;
        }
        if (eyes.distanceToSqr(Vec3.atCenterOf(currentTarget)) > maxRange * maxRange + 1.0) {
            return false;
        }
        return trackedBedPos == null || isBedBlock(currentTarget) || isBedBlock(trackedBedPos);
    }

    private Vec3 currentAimPoint(boolean bedTarget) {
        if (bedTarget) {
            return getFaceAimPoint(currentTarget, currentFace);
        }
        Vec3 center = Vec3.atCenterOf(currentTarget);
        return center.add(
                currentFace.getStepX() * 0.5,
                currentFace.getStepY() * 0.5,
                currentFace.getStepZ() * 0.5
        );
    }

    private void resetBreaking() {
        if (startedBreaking && mc.gameMode != null) {
            mc.gameMode.stopDestroyBlock();
        }
        clearBreakingState();
    }

    private void clearBreakingState() {
        currentTarget = null;
        currentFace = null;
        startedBreaking = false;
        trackedBedPos = null;
        trackedBedFace = null;
    }

    private boolean shouldPauseBreaking() {
        if (mc.options.keyAttack.isDown()) {
            return true;
        }
        EpsilonScaffold scaffold = EpsilonScaffold.INSTANCE;
        if (scaffold != null && scaffold.isEnabled()) {
            return true;
        }
        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        return killAura != null && killAura.isEnabled() && killAura.target != null;
    }

    private TargetData findTarget() {
        TargetData followUpTarget = getTrackedBedTarget();
        if (followUpTarget != null) {
            return followUpTarget;
        }

        double maxRange = range.getValue().doubleValue();
        double maxRangeSq = maxRange * maxRange;
        Vec3 eyes = mc.player.getEyePosition(1.0F);
        BlockPos playerPos = mc.player.blockPosition();
        int radius = Mth.ceil(maxRange);
        TargetData best = null;

        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    BlockPos pos = playerPos.offset(x, y, z);
                    if (!(mc.level.getBlockState(pos).getBlock() instanceof BedBlock)) {
                        continue;
                    }
                    if (eyes.distanceToSqr(Vec3.atCenterOf(pos)) > maxRangeSq) {
                        continue;
                    }
                    TargetData candidate = getTargetData(pos, maxRange, eyes);
                    if (candidate == null) {
                        continue;
                    }
                    if (best == null
                            || candidate.priority() < best.priority()
                            || (candidate.priority() == best.priority() && candidate.distanceSq() < best.distanceSq())) {
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    private TargetData getTrackedBedTarget() {
        if (trackedBedPos == null || trackedBedFace == null) {
            return null;
        }
        if (!(mc.level.getBlockState(trackedBedPos).getBlock() instanceof BedBlock)) {
            trackedBedPos = null;
            trackedBedFace = null;
            return null;
        }
        Vec3 eyes = mc.player.getEyePosition(1.0F);
        TargetData target = getBedFaceTarget(trackedBedPos, trackedBedFace, range.getValue().doubleValue(), eyes);
        return target != null && target.bedTarget() ? target : null;
    }

    private TargetData getTargetData(BlockPos bedPos, double maxRange, Vec3 eyes) {
        TargetData directTarget = getDirectBedTarget(bedPos, maxRange, eyes);
        if (directTarget != null) {
            return directTarget;
        }

        TargetData coveredFaceTarget = null;
        for (Direction bedFace : Direction.values()) {
            TargetData candidate = getBedFaceTarget(bedPos, bedFace, maxRange, eyes);
            if (candidate == null) {
                continue;
            }
            if (coveredFaceTarget == null || candidate.distanceSq() < coveredFaceTarget.distanceSq()) {
                coveredFaceTarget = candidate;
            }
        }
        return coveredFaceTarget;
    }

    private TargetData getDirectBedTarget(BlockPos bedPos, double maxRange, Vec3 eyes) {
        TargetData best = null;
        for (Direction face : Direction.values()) {
            if (face == Direction.DOWN) {
                continue;
            }
            BlockPos adjacentPos = bedPos.relative(face);
            if (!mc.level.getBlockState(adjacentPos).isAir()) {
                continue;
            }
            Vec3 aimPoint = getFaceAimPoint(bedPos, face);
            double distanceSq = eyes.distanceToSqr(aimPoint);
            if (distanceSq > maxRange * maxRange) {
                continue;
            }
            TargetData candidate = new TargetData(
                    bedPos,
                    face,
                    RotationUtil.exactRotation(eyes, aimPoint),
                    distanceSq,
                    0,
                    true,
                    bedPos,
                    face
            );
            if (best == null || candidate.distanceSq() < best.distanceSq()) {
                best = candidate;
            }
        }
        return best;
    }

    private TargetData getBedFaceTarget(BlockPos bedPos, Direction bedFace, double maxRange, Vec3 eyes) {
        BlockPos adjacentPos = bedPos.relative(bedFace);
        if (mc.level.getBlockState(adjacentPos).isAir()) {
            return null;
        }
        Direction face = getClosestFace(adjacentPos, eyes);
        // Both branches of the source module produce the same blocker target; parity is intentional.
        if (!throughWalls.getValue()) {
            return new TargetData(
                    adjacentPos,
                    face,
                    faceRotation(adjacentPos, face, eyes),
                    eyes.distanceToSqr(Vec3.atCenterOf(adjacentPos)),
                    1,
                    false,
                    bedPos,
                    bedFace
            );
        }
        return new TargetData(
                adjacentPos,
                face,
                faceRotation(adjacentPos, face, eyes),
                eyes.distanceToSqr(Vec3.atCenterOf(adjacentPos)),
                1,
                false,
                bedPos,
                bedFace
        );
    }

    private Rotation faceRotation(BlockPos pos, Direction face, Vec3 eyes) {
        Vec3 faceCenter = Vec3.atCenterOf(pos).add(
                face.getStepX() * 0.5,
                face.getStepY() * 0.5,
                face.getStepZ() * 0.5
        );
        return RotationUtil.exactRotation(eyes, faceCenter);
    }

    private Vec3 getFaceAimPoint(BlockPos bedPos, Direction bedFace) {
        Vec3 center = Vec3.atCenterOf(bedPos);
        if (bedFace == Direction.UP) {
            return new Vec3(center.x, bedPos.getY() + 0.5625D, center.z);
        }
        return center.add(
                bedFace.getStepX() * 0.42D,
                -0.10D,
                bedFace.getStepZ() * 0.42D
        );
    }

    private Direction getClosestFace(BlockPos pos, Vec3 eyes) {
        Vec3 center = Vec3.atCenterOf(pos);
        Direction bestFace = Direction.UP;
        double bestDistance = Double.MAX_VALUE;
        for (Direction direction : Direction.values()) {
            Vec3 facePoint = center.add(
                    direction.getStepX() * 0.5,
                    direction.getStepY() * 0.5,
                    direction.getStepZ() * 0.5
            );
            double distance = eyes.distanceToSqr(facePoint);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestFace = direction;
            }
        }
        return bestFace;
    }

    private boolean isBedHit(Rotation rotation, double rayRange) {
        HitResult result = RayTraceUtil.rayTrace(rayRange, 1.0F, false, rotation);
        return result instanceof BlockHitResult blockHitResult && isBedBlock(blockHitResult.getBlockPos());
    }

    private boolean isBedBlock(BlockPos pos) {
        return mc.level != null && mc.level.getBlockState(pos).getBlock() instanceof BedBlock;
    }

    private void applyRotation(Rotation target) {
        Rotation from = RotationHandler.sentRotation != null
                ? RotationHandler.sentRotation
                : new Rotation(mc.player.getYRot(), mc.player.getXRot());
        Rotation desired = target;
        double maxStep = rotationSpeed.getValue().doubleValue();
        if (maxStep < 180.0D) {
            float yawDiff = Mth.wrapDegrees(target.getYaw() - from.getYaw());
            float pitchDiff = target.getPitch() - from.getPitch();
            double distance = Math.sqrt(yawDiff * yawDiff + pitchDiff * pitchDiff);
            if (distance > maxStep) {
                float scale = (float) (maxStep / distance);
                desired = new Rotation(from.getYaw() + yawDiff * scale, from.getPitch() + pitchDiff * scale);
            }
        }
        appliedRotation = desired;
        RotationHandler.setTargetRotation(desired);
        RotationHandler.isRotating = true;
    }

    private void clearRotation() {
        if (appliedRotation != null && RotationHandler.targetRotation == appliedRotation) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        appliedRotation = null;
    }

    private record TargetData(
            BlockPos pos,
            Direction face,
            Rotation rotation,
            double distanceSq,
            int priority,
            boolean bedTarget,
            BlockPos sourceBedPos,
            Direction sourceBedFace
    ) {
    }
}
