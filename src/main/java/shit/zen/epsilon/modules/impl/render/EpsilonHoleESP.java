package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon HoleESP port. Hole discovery is rewritten against the 1.20.1 level/block-state API;
 * the fills and outlines are drawn in {@link RenderEvent} through OpenZen's {@link RenderUtil}.
 */
public class EpsilonHoleESP extends Module {

    public static EpsilonHoleESP INSTANCE;

    private final NumberSetting startFade = new NumberSetting("Start Fade", 5.0, 1.0, 20.0, 0.1);
    private final NumberSetting distance = new NumberSetting("Distance", 6.0, 1.0, 20.0, 0.1);
    private final NumberSetting height = new NumberSetting("Height", 1.0, -3.0, 3.0, 0.1);
    private final NumberSetting updateDelay = new NumberSetting("Update Delay", 50, 0, 1000, 10);

    private final NumberSetting airHeight = new NumberSetting("Air Height", 1.0, -3.0, 3.0, 0.01);
    private final BooleanSetting airYCheck = new BooleanSetting("Air Y Check", true);
    private final BooleanSetting airFill = new BooleanSetting("Air Fill", true);
    private final ColorSetting airFillColor = new ColorSetting("Air Fill Color", new Color(148, 0, 0, 100), this.airFill::getValue);
    private final BooleanSetting airFade = new BooleanSetting("Air Fade", true, this.airFill::getValue);
    private final ColorSetting airFadeColor = new ColorSetting("Air Fade Color", new Color(148, 0, 0, 0), () -> this.airFill.getValue() && this.airFade.getValue());
    private final BooleanSetting airBox = new BooleanSetting("Air Box", true);
    private final ColorSetting airBoxColor = new ColorSetting("Air Box Color", new Color(148, 0, 0, 100), this.airBox::getValue);

    private final BooleanSetting unsafeFill = new BooleanSetting("Unsafe Fill", true);
    private final ColorSetting unsafeFillColor = new ColorSetting("Unsafe Fill Color", new Color(255, 0, 0, 50), this.unsafeFill::getValue);
    private final BooleanSetting unsafeFade = new BooleanSetting("Unsafe Fade", true, this.unsafeFill::getValue);
    private final ColorSetting unsafeFadeColor = new ColorSetting("Unsafe Fade Color", new Color(255, 0, 0, 0), () -> this.unsafeFill.getValue() && this.unsafeFade.getValue());
    private final BooleanSetting unsafeBox = new BooleanSetting("Unsafe Box", true);
    private final ColorSetting unsafeBoxColor = new ColorSetting("Unsafe Box Color", new Color(255, 0, 0, 100), this.unsafeBox::getValue);

    private final BooleanSetting safeFill = new BooleanSetting("Safe Fill", true);
    private final ColorSetting safeFillColor = new ColorSetting("Safe Fill Color", new Color(8, 255, 79, 50), this.safeFill::getValue);
    private final BooleanSetting safeFade = new BooleanSetting("Safe Fade", true, this.safeFill::getValue);
    private final ColorSetting safeFadeColor = new ColorSetting("Safe Fade Color", new Color(8, 255, 79, 100), () -> this.safeFill.getValue() && this.safeFade.getValue());
    private final BooleanSetting safeBox = new BooleanSetting("Safe Box", true);
    private final ColorSetting safeBoxColor = new ColorSetting("Safe Box Color", new Color(8, 255, 79, 100), this.safeBox::getValue);

    private final NumberSetting wallHeight = new NumberSetting("Wall Height", 3.0, -3.0, 3.0, 0.1);
    private final BooleanSetting sideCheck = new BooleanSetting("Side Check", true);
    private final BooleanSetting wallFill = new BooleanSetting("Wall Fill", true);
    private final ColorSetting wallFillColor = new ColorSetting("Wall Fill Color", new Color(0, 255, 255, 128), this.wallFill::getValue);
    private final BooleanSetting wallFade = new BooleanSetting("Wall Fade", true, this.wallFill::getValue);
    private final ColorSetting wallFadeColor = new ColorSetting("Wall Fade Color", new Color(0, 255, 255, 64), () -> this.wallFill.getValue() && this.wallFade.getValue());
    private final BooleanSetting wallBox = new BooleanSetting("Wall Box", true);
    private final ColorSetting wallBoxColor = new ColorSetting("Wall Box Color", new Color(0, 225, 255, 255), this.wallBox::getValue);

    private final BooleanSetting wallSideFill = new BooleanSetting("Wall Side Fill", true);
    private final ColorSetting wallSideFillColor = new ColorSetting("Wall Side Fill Color", new Color(0, 255, 255, 128), this.wallSideFill::getValue);
    private final BooleanSetting wallSideFade = new BooleanSetting("Wall Side Fade", true, this.wallSideFill::getValue);
    private final ColorSetting wallSideFadeColor = new ColorSetting("Wall Side Fade Color", new Color(0, 255, 255, 64), () -> this.wallSideFill.getValue() && this.wallSideFade.getValue());
    private final BooleanSetting wallSideBox = new BooleanSetting("Wall Side Box", true);
    private final ColorSetting wallSideBoxColor = new ColorSetting("Wall Side Box Color", new Color(0, 225, 255, 255), this.wallSideBox::getValue);

    private List<Hole> unsafeHoles = List.of();
    private List<Hole> safeHoles = List.of();
    private List<BlockPos> airBlocks = List.of();
    private List<BlockPos> walls = List.of();
    private List<BlockPos> wallSides = List.of();
    private ClientLevel scannedLevel;

    private final Timer updateTimer = new Timer();

    private static final Direction[] HORIZONTAL_DIRECTIONS = {
            Direction.NORTH,
            Direction.SOUTH,
            Direction.WEST,
            Direction.EAST
    };

    public EpsilonHoleESP() {
        super("Hole ESP", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        clearResults();
        this.updateTimer.setTimeMs(System.currentTimeMillis() - this.updateDelay.getValue().longValue());
        super.onEnable();
    }

    @Override
    public void onDisable() {
        clearResults();
        super.onDisable();
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null) {
            clearResults();
            return;
        }
        long delay = this.updateDelay.getValue().longValue();
        if (this.scannedLevel != mc.level) {
            this.updateTimer.setTimeMs(System.currentTimeMillis() - delay);
        }
        if (!this.updateTimer.hasPassedOrEqual(delay)) return;
        this.updateTimer.reset();

        ScanResult result = scan();
        this.unsafeHoles = result.unsafeHoles();
        this.safeHoles = result.safeHoles();
        this.airBlocks = result.airBlocks();
        this.walls = result.walls();
        this.wallSides = result.wallSides();
        this.scannedLevel = mc.level;
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null || mc.gameRenderer == null || this.scannedLevel != mc.level) return;

        PoseStack poseStack = event.poseStack();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        boolean prevDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();
        poseStack.pushPose();
        try {
            // RenderEvent's pose stack is camera-relative; scan results are world-space block bounds.
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            drawHoles(poseStack, this.safeHoles, this.safeFill, this.safeFillColor, this.safeFade,
                    this.safeFadeColor, this.safeBox, this.safeBoxColor, this.height.getValue().doubleValue());
            draw(poseStack, this.airBlocks, this.airFill, this.airFillColor, this.airFade,
                    this.airFadeColor, this.airBox, this.airBoxColor, this.airHeight.getValue().doubleValue());
            drawHoles(poseStack, this.unsafeHoles, this.unsafeFill, this.unsafeFillColor, this.unsafeFade,
                    this.unsafeFadeColor, this.unsafeBox, this.unsafeBoxColor, this.height.getValue().doubleValue());
            draw(poseStack, this.walls, this.wallFill, this.wallFillColor, this.wallFade,
                    this.wallFadeColor, this.wallBox, this.wallBoxColor, this.wallHeight.getValue().doubleValue());
            draw(poseStack, this.wallSides, this.wallSideFill, this.wallSideFillColor, this.wallSideFade,
                    this.wallSideFadeColor, this.wallSideBox, this.wallSideBoxColor, this.height.getValue().doubleValue());
        } finally {
            poseStack.popPose();
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.setShaderColor(prevShaderColor[0], prevShaderColor[1],
                    prevShaderColor[2], prevShaderColor[3]);
            if (prevCull) {
                RenderSystem.enableCull();
            } else {
                RenderSystem.disableCull();
            }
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
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
        }
    }

    private ScanResult scan() {
        List<Hole> unsafe = new ArrayList<>();
        List<Hole> safe = new ArrayList<>();
        List<BlockPos> air = new ArrayList<>();
        List<BlockPos> wall = new ArrayList<>();
        List<BlockPos> wallSide = new ArrayList<>();
        Set<BlockPos> processedHoleCells = new HashSet<>();

        Vec3 center = mc.player.position();
        double radius = this.distance.getValue().doubleValue();
        double radiusSquared = radius * radius;
        int minX = Mth.floor(center.x - radius);
        int maxX = Mth.floor(center.x + radius);
        int minY = Math.max(mc.level.getMinBuildHeight() + 1, Mth.floor(center.y - radius));
        int maxY = Math.min(mc.level.getMaxBuildHeight() - 2, Mth.floor(center.y + radius));
        int minZ = Mth.floor(center.z - radius);
        int maxZ = Mth.floor(center.z + radius);

        for (int y = maxY; y >= minY; y--) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!mc.level.isLoaded(pos)) continue;
                    double dx = center.x - (pos.getX() + 0.5);
                    double dy = center.y - (pos.getY() + 0.5);
                    double dz = center.z - (pos.getZ() + 0.5);
                    if (dx * dx + dy * dy + dz * dz > radiusSquared) continue;

                    if (isBedrock(pos) && isBedrock(pos.above(2)) && isBedrock(pos.below())) {
                        Direction side = getWallSide(pos);
                        if (side != null || !this.sideCheck.getValue()) wall.add(pos);
                        if (side != null) wallSide.add(pos.relative(side));
                    }

                    if (isAirMarker(pos)) air.add(pos);

                    if (!processedHoleCells.contains(pos)) {
                        Hole hole = findHole(pos);
                        if (hole != null) {
                            processedHoleCells.addAll(hole.positions());
                            if (hole.safe()) {
                                safe.add(hole);
                            } else {
                                unsafe.add(hole);
                            }
                        }
                    }
                }
            }
        }

        return new ScanResult(List.copyOf(unsafe), List.copyOf(safe), List.copyOf(air), List.copyOf(wall), List.copyOf(wallSide));
    }

    private boolean isAirMarker(BlockPos pos) {
        return isAir(pos)
                && (!this.airYCheck.getValue() || pos.getY() == mc.player.getBlockY() - 1 || pos.getY() == mc.player.getBlockY())
                && isHard(pos.above());
    }

    private Hole findHole(BlockPos origin) {
        if (!isHoleCell(origin)) return null;

        Hole hole = createHole(origin, HoleShape.Quad);
        if (hole != null) return hole;

        hole = createHole(origin, HoleShape.DoubleX);
        if (hole != null) return hole;

        hole = createHole(origin, HoleShape.DoubleZ);
        if (hole != null) return hole;

        return createHole(origin, HoleShape.Single);
    }

    private Hole createHole(BlockPos origin, HoleShape shape) {
        List<BlockPos> positions;
        BlockPos oppositeCorner;
        switch (shape) {
            case Single -> {
                positions = List.of(origin);
                oppositeCorner = origin;
            }
            case DoubleX -> {
                positions = List.of(origin, origin.east());
                oppositeCorner = origin.east();
            }
            case DoubleZ -> {
                positions = List.of(origin, origin.south());
                oppositeCorner = origin.south();
            }
            default -> {
                positions = List.of(origin, origin.east(), origin.south(), origin.south().east());
                oppositeCorner = origin.south().east();
            }
        }

        for (int i = 1; i < positions.size(); i++) {
            if (!isHoleCell(positions.get(i))) return null;
        }

        for (BlockPos pos : positions) {
            for (Direction direction : HORIZONTAL_DIRECTIONS) {
                BlockPos side = pos.relative(direction);
                if (!positions.contains(side) && !isHard(side)) return null;
            }
        }

        // 26.2 用 AABB.encapsulatingFullBlocks；1.20.1 的 AABB(BlockPos, BlockPos) 把两个
        // 位置当作裸角点，所以必须把对角块展开成完整方块，否则单格洞会退化成零体积。
        AABB bounds = new AABB(
                origin.getX(), origin.getY(), origin.getZ(),
                oppositeCorner.getX() + 1.0, oppositeCorner.getY() + 1.0, oppositeCorner.getZ() + 1.0);
        return new Hole(shape, positions, bounds, isSafeHole(positions));
    }

    private boolean isHoleCell(BlockPos pos) {
        return isHard(pos.below())
                && hasCollision(pos.below())
                && isAir(pos)
                && isAir(pos.above())
                && isAir(pos.above(2));
    }

    private boolean isSafeHole(List<BlockPos> positions) {
        for (BlockPos pos : positions) {
            if (!isBedrock(pos.below())) return false;

            for (Direction direction : HORIZONTAL_DIRECTIONS) {
                BlockPos side = pos.relative(direction);
                if (!positions.contains(side) && !isBedrock(side)) return false;
            }
        }
        return true;
    }

    private Direction getWallSide(BlockPos pos) {
        Direction closestSide = null;
        double closestDistanceSquared = Double.MAX_VALUE;
        Vec3 eyePosition = mc.player.getEyePosition();

        for (Direction direction : HORIZONTAL_DIRECTIONS) {
            BlockPos side = pos.relative(direction);
            if (!hasCollision(side.below()) || hasCollision(side) || hasCollision(side.above())) continue;

            double distanceSquared = eyePosition.distanceToSqr(Vec3.atCenterOf(side));
            if (distanceSquared < closestDistanceSquared) {
                closestDistanceSquared = distanceSquared;
                closestSide = direction;
            }
        }
        return closestSide;
    }

    private boolean isAir(BlockPos pos) {
        return mc.level.isLoaded(pos) && mc.level.getBlockState(pos).isAir();
    }

    private boolean isBedrock(BlockPos pos) {
        return mc.level.isLoaded(pos) && mc.level.getBlockState(pos).is(Blocks.BEDROCK);
    }

    private boolean isHard(BlockPos pos) {
        if (!mc.level.isLoaded(pos)) return false;

        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.BEDROCK)
                || state.is(Blocks.OBSIDIAN)
                || state.is(Blocks.ENDER_CHEST)
                || state.is(Blocks.NETHERITE_BLOCK)
                || state.is(Blocks.CRYING_OBSIDIAN)
                || state.is(Blocks.RESPAWN_ANCHOR)
                || state.is(Blocks.ANCIENT_DEBRIS)
                || state.is(Blocks.ANVIL);
    }

    private boolean hasCollision(BlockPos pos) {
        return mc.level.isLoaded(pos) && !mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty();
    }

    private void draw(
            PoseStack poseStack,
            List<BlockPos> positions,
            BooleanSetting fill, ColorSetting fillColor,
            BooleanSetting fade, ColorSetting fadeColor,
            BooleanSetting box, ColorSetting boxColor,
            double boxHeight
    ) {
        if (!fill.getValue() && !box.getValue()) return;

        for (BlockPos pos : positions) {
            AABB bounds = new AABB(
                    pos.getX(), pos.getY(), pos.getZ(),
                    pos.getX() + 1.0, pos.getY() + boxHeight, pos.getZ() + 1.0
            );
            drawBox(poseStack, bounds, Vec3.atCenterOf(pos), fill, fillColor, fade, fadeColor, box, boxColor);
        }
    }

    private void drawHoles(
            PoseStack poseStack,
            List<Hole> holes,
            BooleanSetting fill, ColorSetting fillColor,
            BooleanSetting fade, ColorSetting fadeColor,
            BooleanSetting box, ColorSetting boxColor,
            double boxHeight
    ) {
        if (!fill.getValue() && !box.getValue()) return;

        for (Hole hole : holes) {
            AABB baseBounds = hole.bounds();
            AABB bounds = new AABB(
                    baseBounds.minX, baseBounds.minY, baseBounds.minZ,
                    baseBounds.maxX, baseBounds.minY + boxHeight, baseBounds.maxZ
            );
            drawBox(poseStack, bounds, baseBounds.getCenter(), fill, fillColor, fade, fadeColor, box, boxColor);
        }
    }

    private void drawBox(
            PoseStack poseStack,
            AABB bounds, Vec3 fadePosition,
            BooleanSetting fill, ColorSetting fillColor,
            BooleanSetting fade, ColorSetting fadeColor,
            BooleanSetting box, ColorSetting boxColor
    ) {
        double alpha = getDistanceAlpha(fadePosition);
        if (alpha <= 0.0) return;

        if (fill.getValue()) {
            Color bottomColor = withAlpha(fillColor.getValue(), alpha);
            Color topColor = fade.getValue() ? withAlpha(fadeColor.getValue(), alpha) : bottomColor;
            RenderUtil.drawFilledColoredBox(bounds, poseStack, topColor, bottomColor);
        }
        if (box.getValue()) {
            Color outline = withAlpha(boxColor.getValue(), alpha);
            EpsilonRenderLines.boxOutline(poseStack, bounds, outline, 2.0f);
        }
    }

    private double getDistanceAlpha(Vec3 position) {
        double renderDistance = this.distance.getValue().doubleValue();
        double fadeStart = Math.min(this.startFade.getValue().doubleValue(), renderDistance);
        double blockDistance = mc.player.position().distanceTo(position);
        if (blockDistance <= fadeStart || fadeStart >= renderDistance) return 1.0;
        return Mth.clamp((renderDistance - blockDistance) / (renderDistance - fadeStart), 0.0, 1.0);
    }

    private static Color withAlpha(Color color, double multiplier) {
        int alpha = Mth.clamp((int) Math.round(color.getAlpha() * multiplier), 0, 255);
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }

    private void clearResults() {
        this.unsafeHoles = List.of();
        this.safeHoles = List.of();
        this.airBlocks = List.of();
        this.walls = List.of();
        this.wallSides = List.of();
        this.scannedLevel = null;
    }

    private enum HoleShape {
        Single,
        DoubleX,
        DoubleZ,
        Quad
    }

    private record Hole(
            HoleShape shape,
            List<BlockPos> positions,
            AABB bounds,
            boolean safe
    ) {
    }

    private record ScanResult(
            List<Hole> unsafeHoles,
            List<Hole> safeHoles,
            List<BlockPos> airBlocks,
            List<BlockPos> walls,
            List<BlockPos> wallSides
    ) {
    }
}
