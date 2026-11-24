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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.ZenClient;
import shit.zen.event.EventPriority;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.StrafeEvent;
import shit.zen.manager.ModuleManager;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.rotation.Rotation;
import shit.zen.utils.rotation.RotationHandler;

/**
 * Epsilon Target Strafe rewritten against the OpenZen 1.20.1 APIs.
 * The target is supplied by KillAura, steering goes through OpenZen's
 * StrafeEvent/RotationHandler pipeline instead of Epsilon's rotation manager.
 */
public class EpsilonTargetStrafe extends Module {

    public static EpsilonTargetStrafe INSTANCE;

    private final NumberSetting radius = new NumberSetting("Radius", 1.0, 0.0, 6.0, 0.1);
    private final NumberSetting points = new NumberSetting("Points", 6, 3, 24, 1);
    private final BooleanSetting requireJump = new BooleanSetting("Require Jump", true);
    private final BooleanSetting speedOnly = new BooleanSetting("Speed Only", true);
    private final BooleanSetting drawRadius = new BooleanSetting("Draw Radius", true);

    private LivingEntity target;
    private float targetYaw = Float.NaN;
    private int direction = 1;
    private boolean rotationOwned;
    private float appliedYaw = Float.NaN;
    private float appliedPitch = Float.NaN;

    public EpsilonTargetStrafe() {
        super("Target Strafe", Category.MOVEMENT);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetTarget();
    }

    @EventTarget(value = EventPriority.HIGHEST)
    public void onStrafe(StrafeEvent event) {
        if (mc.player == null || mc.level == null) return;

        boolean left = mc.options.keyLeft.isDown();
        boolean right = mc.options.keyRight.isDown();
        if (left ^ right) {
            direction = left ? 1 : -1;
        }

        if (speedOnly.getValue() && !isSpeedActive()) {
            resetTarget();
            return;
        }

        if (requireJump.getValue() && (mc.screen != null || !mc.options.keyJump.isDown())) {
            resetTarget();
            return;
        }

        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        if (killAura != null && killAura.isEnabled()
                && (EpsilonScaffold.INSTANCE == null || !EpsilonScaffold.INSTANCE.isEnabled())
                && !mc.player.isUsingItem()
                && !mc.player.isBlocking()
                && killAura.target != null) {
            target = killAura.target;
        } else {
            resetTarget();
        }

        if (target == null) {
            targetYaw = Float.NaN;
            return;
        }

        int pointCount = points.getValue().intValue();
        double orbitRadius = radius.getValue().doubleValue();
        int closestIndex = findClosestIndex(pointCount, orbitRadius);
        if (closestIndex < 0) {
            resetTarget();
            return;
        }

        if (mc.player.horizontalCollision) {
            direction = -direction;
        }

        int nextIndex = wrapIndex(closestIndex + direction, pointCount);
        double nextX = orbitX(nextIndex, orbitRadius, pointCount);
        double nextZ = orbitZ(nextIndex, orbitRadius, pointCount);
        if (isOverVoid(nextX, nextZ)) {
            direction = -direction;
            nextIndex = wrapIndex(closestIndex + direction, pointCount);
            nextX = orbitX(nextIndex, orbitRadius, pointCount);
            nextZ = orbitZ(nextIndex, orbitRadius, pointCount);
        }

        double deltaX = nextX - mc.player.getX();
        double deltaZ = nextZ - mc.player.getZ();
        targetYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(deltaZ, deltaX)) - 90.0f);

        // OpenZen has no per-module rotation priority. RotationHandler picks the
        // active rotation on TickEvent; only claim it when nothing else owns it,
        // so an enabled KillAura still keeps its (higher priority) rotation.
        if (!RotationHandler.isRotating) {
            float pitch = mc.player.getXRot();
            RotationHandler.targetRotation = new Rotation(targetYaw, pitch);
            RotationHandler.isRotating = true;
            appliedYaw = targetYaw;
            appliedPitch = pitch;
            rotationOwned = true;
        }

        if (event.getForward() == 0.0f && event.getStrafe() == 0.0f) return;
        event.setStrafe(0.0f);
        event.setForward(1.0f);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (!drawRadius.getValue() || target == null || mc.player == null || mc.level == null) return;
        Color color = getTargetColor(target);
        drawCircle(event, darken(color, 0.2f), 3.0f);
        drawCircle(event, color, 1.5f);
    }

    private int findClosestIndex(int pointCount, double orbitRadius) {
        double closestDistance = Double.MAX_VALUE;
        int closestIndex = -1;
        for (int i = 0; i < pointCount; i++) {
            double offsetX = orbitRadius * Math.cos(i * (Math.PI * 2.0 / pointCount));
            double offsetZ = orbitRadius * Math.sin(i * (Math.PI * 2.0 / pointCount));
            double distance = mc.player.distanceToSqr(
                    target.getX() + offsetX, mc.player.getY(), target.getZ() + offsetZ);
            if (distance < closestDistance) {
                closestDistance = distance;
                closestIndex = i;
            }
        }
        return closestIndex;
    }

    private double orbitX(int index, double orbitRadius, int pointCount) {
        return target.getX() + orbitRadius * Math.cos(index * (Math.PI * 2.0 / pointCount));
    }

    private double orbitZ(int index, double orbitRadius, int pointCount) {
        return target.getZ() + orbitRadius * Math.sin(index * (Math.PI * 2.0 / pointCount));
    }

    private boolean isOverVoid(double x, double z) {
        if (mc.player.isInWater() || mc.player.isInLava()) return false;

        int minY = Mth.floor(mc.player.getY());
        if (minY < mc.level.getMinBuildHeight()) return true;

        int minX = Mth.floor(x - 0.015);
        int maxX = Mth.floor(x + 0.015 + 1.0);
        int minZ = Mth.floor(z - 0.015);
        int maxZ = Mth.floor(z + 0.015 + 1.0);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int blockX = minX; blockX < maxX; blockX++) {
            for (int blockZ = minZ; blockZ < maxZ; blockZ++) {
                for (int blockY = minY; blockY >= mc.level.getMinBuildHeight(); blockY--) {
                    BlockState state = mc.level.getBlockState(pos.set(blockX, blockY, blockZ));
                    if (!state.canBeReplaced()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private int wrapIndex(int index, int size) {
        if (index < 0) return size - 1;
        return index >= size ? 0 : index;
    }

    private Color getTargetColor(LivingEntity entity) {
        if (entity instanceof Player) {
            int teamColor = entity.getTeamColor();
            if (teamColor != 0xFFFFFF) {
                return new Color(teamColor, true);
            }
        }
        return Color.WHITE;
    }

    private Color darken(Color color, float amount) {
        float factor = 1.0f - Mth.clamp(amount, 0.0f, 1.0f);
        return new Color(
                Math.round(color.getRed() * factor),
                Math.round(color.getGreen() * factor),
                Math.round(color.getBlue() * factor),
                color.getAlpha());
    }

    private void drawCircle(RenderEvent event, Color color, float width) {
        float partialTick = event.partialTick();
        double x = Mth.lerp(partialTick, target.xOld, target.getX());
        double y = Mth.lerp(partialTick, target.yOld, target.getY());
        double z = Mth.lerp(partialTick, target.zOld, target.getZ());
        int pointCount = points.getValue().intValue();
        double orbitRadius = radius.getValue().doubleValue();

        PoseStack poseStack = event.poseStack();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();

        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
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
            Matrix4f matrix = poseStack.last().pose();

            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.lineWidth(width);

            builder.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            try {
                for (int i = 0; i < pointCount; i++) {
                    double angle = i * (Math.PI * 2.0 / pointCount);
                    double nextAngle = (i + 1) * (Math.PI * 2.0 / pointCount);
                    builder.vertex(matrix,
                            (float) (x + Math.cos(angle) * orbitRadius), (float) y,
                            (float) (z + Math.sin(angle) * orbitRadius))
                            .color(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha())
                            .endVertex();
                    builder.vertex(matrix,
                            (float) (x + Math.cos(nextAngle) * orbitRadius), (float) y,
                            (float) (z + Math.sin(nextAngle) * orbitRadius))
                            .color(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha())
                            .endVertex();
                }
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

    /**
     * "Speed Only" has no direct OpenZen equivalent: check the enabled speed and
     * flight modules by their display names so ports are picked up as well.
     */
    private boolean isSpeedActive() {
        ZenClient client = ZenClient.getInstance();
        if (client == null) return false;
        ModuleManager manager = client.getModuleManager();
        if (manager == null) return false;
        for (Module module : manager.getModules()) {
            if (!module.isEnabled()) continue;
            String name = module.getName();
            if ("Speed".equalsIgnoreCase(name) || "CollisionSpeed".equalsIgnoreCase(name)
                    || "Flight".equalsIgnoreCase(name) || "Fly".equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private void resetTarget() {
        clearRotationIfOwned();
        target = null;
        targetYaw = Float.NaN;
    }

    /** Only release a target rotation that is still the one this module wrote. */
    private void clearRotationIfOwned() {
        if (!rotationOwned || RotationHandler.targetRotation == null) return;
        Rotation targetRotation = RotationHandler.targetRotation;
        if (Math.abs(targetRotation.getYaw() - appliedYaw) < 1.0E-3F
                && Math.abs(targetRotation.getPitch() - appliedPitch) < 1.0E-3F) {
            RotationHandler.targetRotation = null;
            RotationHandler.isRotating = false;
        }
        rotationOwned = false;
    }
}
