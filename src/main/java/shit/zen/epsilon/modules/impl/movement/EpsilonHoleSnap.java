package shit.zen.epsilon.modules.impl.movement;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.manager.TimerManager;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PreTickEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Epsilon Hole Snap, rewritten against the Minecraft 1.20.1 level and movement APIs.
 *
 * <p>Epsilon's HoleUtils does not exist here, so the same single/double/quad hole
 * detection is performed in this class with level block-state scans. Epsilon's
 * cancellable MoveEvent delta is expressed as a delta written to the local player
 * from PreTickEvent, which OpenZen fires after input acceleration and before the
 * player actually moves.</p>
 */
public class EpsilonHoleSnap extends Module {

    public static EpsilonHoleSnap INSTANCE;

    private final BooleanSetting useStep = new BooleanSetting("Use Step", true);
    private final BooleanSetting toggleStep = new BooleanSetting("Toggle Step", true);
    private final BooleanSetting jump = new BooleanSetting("Jump", false);
    private final NumberSetting jumpCooldown = new NumberSetting("Jump Cooldown", 5, 0, 100, 1, jump::getValue);
    private final NumberSetting range = new NumberSetting("Range", 3, 0, 10, 1);
    private final NumberSetting downRange = new NumberSetting("Down Range", 3, 0, 5, 1);
    private final NumberSetting collisionLimit = new NumberSetting("Collisions To Disable", 15, 0, 100, 1);
    private final NumberSetting rubberbandLimit = new NumberSetting("Rubberbands To Disable", 1, 0, 100, 1);

    private final NumberSetting speed = new NumberSetting("Speed", 0.2873, 0.0, 1.0, 0.0001);
    private final BooleanSetting boost = new BooleanSetting("Speed Boost", false);
    private final NumberSetting boostedSpeed = new NumberSetting("Boosted Speed", 0.5, 0.0, 1.0, 0.01, boost::getValue);
    private final NumberSetting boostTicks = new NumberSetting("Boost Ticks", 3, 1, 10, 1, boost::getValue);
    private final NumberSetting timer = new NumberSetting("Timer", 1.5, 0.1, 100.0, 0.1);

    private final BooleanSetting singleTarget = new BooleanSetting("Single Target", true);
    private final NumberSetting depth = new NumberSetting("Hole Depth", 3, 1, 5, 1);
    private final BooleanSetting singleHoles = new BooleanSetting("Single Holes", true);
    private final BooleanSetting doubleHoles = new BooleanSetting("Double Holes", true);
    private final BooleanSetting quadHoles = new BooleanSetting("Quad Holes", true);

    private final BooleanSetting render = new BooleanSetting("Render", true);
    private final NumberSetting lineWidth = new NumberSetting("Line Width", 2.0, 1.0, 4.0, 0.1, render::getValue);
    private final ColorSetting color = new ColorSetting("Color", Color.WHITE, render::getValue);

    private Hole singleHole;
    private Hole targetHole;
    private int collisions;
    private int rubberbands;
    private int jumpTicks;
    private int boostLeft;
    private int lastMovementTick = -1;
    private boolean stepApplied;
    private boolean stepModuleManaged;

    public EpsilonHoleSnap() {
        super("Hole Snap", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        singleHole = mc.player == null || mc.level == null ? null : findHole();
        targetHole = singleHole;
        collisions = 0;
        rubberbands = 0;
        jumpTicks = 0;
        boostLeft = boost.getValue() ? boostTicks.getValue().intValue() : 0;
        lastMovementTick = -1;
        if (useStep.getValue()) {
            applyStep();
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (toggleStep.getValue()) {
            restoreStep();
        }
        TimerManager.INSTANCE.reset();
        singleHole = null;
        targetHole = null;
    }

    /** Rubberband detection: 1.20.1 carries rotation corrections in the position packet. */
    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (rubberbandLimit.getValue().intValue() <= 0) return;
        if (!(event.getPacket() instanceof ClientboundPlayerPositionPacket)) return;

        rubberbands++;
        if (rubberbands >= rubberbandLimit.getValue().intValue()) {
            setEnabled(false);
        }
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onPreTick(PreTickEvent event) {
        if (mc.player == null || mc.level == null) return;
        if (lastMovementTick == mc.player.tickCount) return;
        lastMovementTick = mc.player.tickCount;

        Hole hole = singleTarget.getValue() ? singleHole : findHole();
        targetHole = hole;

        if (hole == null || singleBlocked()) {
            setEnabled(false);
            return;
        }

        TimerManager.INSTANCE.set(timer.getValue().doubleValue());

        double yaw = Math.cos(Math.toRadians(getAngle(hole.middle) + 90.0f));
        double pitch = Math.sin(Math.toRadians(getAngle(hole.middle) + 90.0f));

        Vec3 playerPos = mc.player.position();
        if (playerPos.x == hole.middle.x && playerPos.z == hole.middle.z) {
            if (playerPos.y == hole.middle.y) {
                mc.player.setDeltaMovement(0.0, 0.0, 0.0);
                setEnabled(false);
            } else if (!hasCollision(0.0, -0.05, 0.0)) {
                setEnabled(false);
            } else {
                mc.player.setDeltaMovement(0.0, mc.player.getDeltaMovement().y, 0.0);
            }
            return;
        }

        if (useStep.getValue()) {
            applyStep();
        }

        double motionX = getSpeed() * yaw;
        double distanceX = hole.middle.x - playerPos.x;
        double motionZ = getSpeed() * pitch;
        double distanceZ = hole.middle.z - playerPos.z;

        if (!hasCollision(motionX, 0.0, motionZ)) {
            collisions++;
            if (collisionLimit.getValue().intValue() > 0 && collisions >= collisionLimit.getValue().intValue()) {
                setEnabled(false);
                return;
            }
        } else {
            collisions = 0;
        }

        double motionY = mc.player.getDeltaMovement().y;
        if (jumpTicks > 0) {
            jumpTicks--;
        } else if (jump.getValue() && !hasCollision(0.0, -0.05, 0.0)) {
            jumpTicks = jumpCooldown.getValue().intValue();
            motionY = 0.42;
        }

        boostLeft--;
        mc.player.setDeltaMovement(
                Math.abs(motionX) < Math.abs(distanceX) ? motionX : distanceX,
                motionY,
                Math.abs(motionZ) < Math.abs(distanceZ) ? motionZ : distanceZ);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (!render.getValue() || targetHole == null || mc.player == null || mc.level == null) return;

        Vec3 playerPos = mc.player.getPosition(event.partialTick());
        Vec3 topEdge = getTopEdge(targetHole, playerPos);
        float width = lineWidth.getValue().floatValue();
        Color lineColor = color.getValue();

        PoseStack poseStack = event.poseStack();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();

        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float prevLineWidth = GL11.glGetFloat(GL11.GL_LINE_WIDTH);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        ShaderInstance prevShader = RenderSystem.getShader();
        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        float[] shaderColor = RenderSystem.getShaderColor();
        float prevRed = shaderColor[0];
        float prevGreen = shaderColor[1];
        float prevBlue = shaderColor[2];
        float prevAlpha = shaderColor[3];

        poseStack.pushPose();
        try {
            poseStack.translate(-camera.x, -camera.y, -camera.z);

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.lineWidth(width);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

            Matrix4f matrix = poseStack.last().pose();
            float red = lineColor.getRed() / 255.0f;
            float green = lineColor.getGreen() / 255.0f;
            float blue = lineColor.getBlue() / 255.0f;
            float alpha = lineColor.getAlpha() / 255.0f;
            builder.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR);
            try {
                addVertex(builder, matrix, playerPos, red, green, blue, alpha);
                addVertex(builder, matrix, topEdge, red, green, blue, alpha);
                addVertex(builder, matrix, topEdge, red, green, blue, alpha);
                addVertex(builder, matrix, targetHole.middle, red, green, blue, alpha);
            } finally {
                BufferUploader.drawWithShader(builder.end());
            }
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            RenderSystem.setShaderColor(prevRed, prevGreen, prevBlue, prevAlpha);
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.lineWidth(prevLineWidth);
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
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
            poseStack.popPose();
        }
    }

    private static void addVertex(BufferBuilder builder, Matrix4f matrix, Vec3 pos,
                                  float red, float green, float blue, float alpha) {
        builder.vertex(matrix, (float) pos.x, (float) pos.y, (float) pos.z)
                .color(red, green, blue, alpha)
                .endVertex();
    }

    private Vec3 getTopEdge(Hole hole, Vec3 playerPos) {
        double minX = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;

        for (BlockPos pos : hole.positions) {
            minX = Math.min(minX, pos.getX());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX() + 1.0);
            maxZ = Math.max(maxZ, pos.getZ() + 1.0);
        }

        double deltaX = playerPos.x - hole.middle.x;
        double deltaZ = playerPos.z - hole.middle.z;
        double xRatio = Math.abs(deltaX) / ((maxX - minX) * 0.5);
        double zRatio = Math.abs(deltaZ) / ((maxZ - minZ) * 0.5);
        double ratio = Math.max(xRatio, zRatio);
        double scale = ratio > 1.0 ? 1.0 / ratio : 1.0;

        return new Vec3(
                hole.middle.x + deltaX * scale,
                hole.middle.y + 1.0,
                hole.middle.z + deltaZ * scale);
    }

    private boolean hasCollision(double dx, double dy, double dz) {
        AABB box = mc.player.getBoundingBox().move(dx, dy, dz);
        return !mc.level.noCollision(mc.player, box);
    }

    private boolean singleBlocked() {
        if (!singleTarget.getValue() || singleHole == null) return false;
        for (BlockPos pos : singleHole.positions) {
            if (isBlock(pos)) return true;
        }
        return false;
    }

    private Hole findHole() {
        Hole closest = null;
        Vec3 playerPos = mc.player.position();
        BlockPos playerBlockPos = mc.player.blockPosition();
        int horizontalRange = range.getValue().intValue();
        int verticalRange = downRange.getValue().intValue();

        for (int x = -horizontalRange; x <= horizontalRange; x++) {
            for (int y = -verticalRange; y <= 0; y++) {
                for (int z = -horizontalRange; z <= horizontalRange; z++) {
                    BlockPos pos = playerBlockPos.offset(x, y, z);
                    Hole hole = getHole(pos, singleHoles.getValue(), doubleHoles.getValue(),
                            quadHoles.getValue(), depth.getValue().intValue(), true);

                    if (hole.type == HoleType.NotHole) continue;
                    if (y == 0 && inHole(hole)) return hole;

                    if (closest == null || hole.middle.distanceTo(playerPos) < closest.middle.distanceTo(playerPos)) {
                        closest = hole;
                    }
                }
            }
        }

        return closest;
    }

    private boolean inHole(Hole hole) {
        BlockPos playerPos = mc.player.blockPosition();
        for (BlockPos pos : hole.positions) {
            if (playerPos.equals(pos)) return true;
        }
        return false;
    }

    /** 1.20.1 equivalent of HoleUtils.getHole, using level block-state scans. */
    private Hole getHole(BlockPos pos, boolean single, boolean doubles, boolean quad, int holeDepth, boolean floor) {
        if (!isHole(pos, holeDepth, floor)) {
            return new Hole(pos, HoleType.NotHole);
        }

        if (!isBlock(pos.west()) || !isBlock(pos.north())) {
            return new Hole(pos, HoleType.NotHole);
        }

        boolean x = isHole(pos.east(), holeDepth, floor) && isBlock(pos.east().north()) && isBlock(pos.east(2));
        boolean z = isHole(pos.south(), holeDepth, floor) && isBlock(pos.south().west()) && isBlock(pos.south(2));

        if (single && !x && !z && isBlock(pos.east()) && isBlock(pos.south())) {
            return new Hole(pos, HoleType.Single);
        }

        if (quad && x && z && isHole(pos.south().east(), holeDepth, floor)
                && isBlock(pos.east().east().south()) && isBlock(pos.south().south().east())) {
            return new Hole(pos, HoleType.Quad);
        }

        if (!doubles) {
            return new Hole(pos, HoleType.NotHole);
        }

        if (x && !z && isBlock(pos.south()) && isBlock(pos.south().east())) {
            return new Hole(pos, HoleType.DoubleX);
        }

        if (z && !x && isBlock(pos.east()) && isBlock(pos.south().east())) {
            return new Hole(pos, HoleType.DoubleZ);
        }

        return new Hole(pos, HoleType.NotHole);
    }

    /** Whether the block at {@code pos} is a loaded, solid hole wall. */
    private boolean isBlock(BlockPos pos) {
        return mc.level != null
                && mc.level.isLoaded(pos)
                && !mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty();
    }

    private boolean isHole(BlockPos pos, int holeDepth, boolean floor) {
        if (floor && !isBlock(pos.below())) {
            return false;
        }

        for (int i = 0; i < holeDepth; i++) {
            if (isBlock(pos.above(i))) {
                return false;
            }
        }
        return true;
    }

    private float getAngle(Vec3 pos) {
        double deltaX = pos.x - mc.player.getX();
        double deltaZ = pos.z - mc.player.getZ();
        float targetYaw = (float) Math.toDegrees(Math.atan2(deltaZ, deltaX)) - 90.0f;
        return mc.player.getYRot() + Mth.wrapDegrees(targetYaw - mc.player.getYRot());
    }

    private double getSpeed() {
        return boostLeft > 0 ? boostedSpeed.getValue().doubleValue() : speed.getValue().doubleValue();
    }

    /** Epsilon toggles the Step module while snapping; when that module is
     *  available it owns step height, so keep the player-field path as a
     *  fallback only and never drive both at once. */
    private void applyStep() {
        EpsilonStep stepModule = EpsilonStep.INSTANCE;
        if (stepModule != null) {
            if (!stepModule.isEnabled()) {
                stepModule.setEnabled(true);
            }
            stepModuleManaged = true;
            return;
        }
        if (stepApplied || mc.player == null) return;
        mc.player.setMaxUpStep(1.0f);
        stepApplied = true;
    }

    private void restoreStep() {
        if (stepModuleManaged) {
            EpsilonStep stepModule = EpsilonStep.INSTANCE;
            if (toggleStep.getValue() && stepModule != null && stepModule.isEnabled()) {
                stepModule.setEnabled(false);
            }
            stepModuleManaged = false;
            return;
        }
        if (!stepApplied || mc.player == null) return;
        mc.player.setMaxUpStep(0.6f);
        stepApplied = false;
    }

    private enum HoleType {
        NotHole,
        Single,
        DoubleX,
        DoubleZ,
        Quad
    }

    private static final class Hole {
        private final BlockPos pos;
        private final HoleType type;
        private final BlockPos[] positions;
        private final Vec3 middle;

        private Hole(BlockPos pos, HoleType type) {
            this.pos = pos;
            this.type = type;
            switch (type) {
                case Single -> {
                    this.positions = new BlockPos[]{pos};
                    this.middle = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                }
                case DoubleX -> {
                    this.positions = new BlockPos[]{pos, pos.offset(1, 0, 0)};
                    this.middle = new Vec3(pos.getX() + 1, pos.getY(), pos.getZ() + 0.5);
                }
                case DoubleZ -> {
                    this.positions = new BlockPos[]{pos, pos.offset(0, 0, 1)};
                    this.middle = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 1);
                }
                case Quad -> {
                    this.positions = new BlockPos[]{pos, pos.offset(1, 0, 0), pos.offset(0, 0, 1), pos.offset(1, 0, 1)};
                    this.middle = new Vec3(pos.getX() + 1, pos.getY(), pos.getZ() + 1);
                }
                default -> {
                    this.positions = new BlockPos[]{};
                    this.middle = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                }
            }
        }
    }
}
