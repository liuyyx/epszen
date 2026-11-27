package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.BarrierBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.MultiSelectSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Block ESP to MC 1.20.1 / OpenZen.
 * <p>The scan algorithm, block list, illegal-block rules and double-chest shape merging are kept
 * from the original. The original queued draw commands into a renderer that does not exist in
 * 1.20.1; this port draws the same boxes directly in {@link RenderEvent} through
 * {@link RenderUtil}. Coordinates are camera-relative, as in OpenZen's chest ESP and Xray.</p>
 *
 * <p>Epsilon's {@code addBlurredBox} used a 3D Gaussian blur shader. 1.20.1 has no world-space
 * blur pass, so Blur/Blur Strength instead drive four nested translucent shells around each box;
 * the original shader effect itself cannot be expressed (see the port report).</p>
 */
public class EpsilonBlockESP extends Module {

    public static EpsilonBlockESP INSTANCE;

    private final MultiSelectSetting blockListValue = new MultiSelectSetting("Block List", blockNames())
            .withDefaults(defaultBlockNames());
    private final BooleanSetting illegals = new BooleanSetting("Illegals", false);
    private final NumberSetting range = new NumberSetting("Range", 64.0, 1.0, 128.0, 1.0);
    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(160, 210, 255, 30));
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(160, 210, 255, 180));
    private final BooleanSetting blur = new BooleanSetting("Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 8.0, 0.0, 16.0, 0.5,
            this.blur::getValue);

    private final ExecutorService searchThread = Executors.newSingleThreadExecutor();
    private final Timer searchTimer = new Timer();
    private boolean canContinue;
    private volatile CompletableFuture<List<AABB>> scanFuture;
    private volatile long currentGeneration;
    private volatile List<AABB> boxes = new ArrayList<>();

    public EpsilonBlockESP() {
        super("Block ESP", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.currentGeneration++;
        this.boxes.clear();
        this.canContinue = true;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.canContinue = false;
        // Invalidate in-flight work before releasing the event bus: no callback may publish after this.
        this.currentGeneration++;
        CompletableFuture<List<AABB>> future = this.scanFuture;
        if (future != null) {
            future.cancel(false);
        }
        this.boxes.clear();
    }

    @EventTarget
    public void onTick(GameTickEvent event) {
        if (!this.isEnabled() || !this.canContinue || !this.searchTimer.hasPassedReset(1000, true)) {
            return;
        }
        this.canContinue = false;
        // Snapshot mutable settings on the client thread; the worker must never iterate them.
        List<String> blockNames = List.copyOf(this.blockListValue.getValue());
        double range = this.range.getValue().doubleValue();
        boolean illegals = this.illegals.getValue();
        long generation = ++this.currentGeneration;
        CompletableFuture<List<AABB>> future = new CompletableFuture<>();
        this.scanFuture = future;
        CompletableFuture.supplyAsync(
                () -> scan(blockNames, range, illegals, future, generation), this.searchThread)
                .whenComplete((result, error) -> {
                    if (error == null) {
                        future.complete(result);
                    } else {
                        future.completeExceptionally(error);
                    }
                });
        // Success, failure and cancellation all release the gate on the client thread, but only
        // the generation that is still current is allowed to publish its result.
        future.whenCompleteAsync((newBoxes, error) -> {
            if (!this.isEnabled() || generation != this.currentGeneration) {
                return;
            }
            if (error == null && newBoxes != null) {
                this.boxes = newBoxes;
            }
            this.canContinue = true;
        }, mc);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        List<AABB> current = this.boxes;
        if (current.isEmpty()) {
            return;
        }
        if (mc.getFps() < 8 && mc.player != null && mc.player.tickCount > 150) {
            ChatUtil.print(false, "你的 FPS 太低了，我帮你给 BlockESP 关掉了。");
            this.toggle();
            return;
        }
        if (mc.player == null || mc.level == null || mc.gameRenderer == null) {
            return;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera == null) {
            return;
        }

        PoseStack poseStack = event.poseStack();
        Vec3 cameraPos = camera.getPosition();
        Color side = this.sideColor.getValue();
        Color line = this.lineColor.getValue();
        double blurRadius = Math.max(0.0, this.blurStrength.getValue().doubleValue() * 0.015);
        boolean drawHalo = this.blur.getValue() && blurRadius > 0.0;

        ShaderInstance prevShader = RenderSystem.getShader();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            // 26.2 的 Render3DScheduler 按模糊→填充→描边分批提交；这里同样分三遍绘制，
            // 保证模糊始终在最底，后一个盒子的填充不会盖住前一个盒子的描边。
            for (AABB box : current) {
                AABB relative = box.move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
                if (drawHalo) {
                    for (int layer = 0; layer < EpsilonHalo.LAYERS; layer++) {
                        double expand = blurRadius * EpsilonHalo.radiusFactor(layer);
                        if (expand <= 0.0) {
                            continue;
                        }
                        Color halo = EpsilonHalo.color(side, layer);
                        RenderUtil.drawFilledColoredBox(
                                relative.expandTowards(expand, expand, expand), poseStack, halo, halo);
                    }
                }
            }
            for (AABB box : current) {
                AABB relative = box.move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
                RenderUtil.drawFilledColoredBox(relative, poseStack, side, side);
            }
            for (AABB box : current) {
                AABB relative = box.move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
                EpsilonRenderLines.boxOutline(poseStack, relative, line, 2.0f);
            }
        } finally {
            RenderSystem.setShader(() -> prevShader);
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        }
    }

    private List<AABB> scan(List<String> blockNames, double range, boolean illegals,
                            CompletableFuture<List<AABB>> future, long generation) {
        List<AABB> found = new ArrayList<>();
        // Capture the player and level once: a world switch must not mix blocks from both worlds.
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || Thread.currentThread().isInterrupted()) {
            return found;
        }
        Set<Block> selected = selectedBlocks(blockNames);
        Set<BlockPos> processed = new HashSet<>();

        int startX = Mth.floor(player.getX() - range);
        int endX = Mth.ceil(player.getX() + range);
        int startY = level.getMinBuildHeight() + 1;
        int endY = level.getMaxBuildHeight();
        int startZ = Mth.floor(player.getZ() - range);
        int endZ = Mth.ceil(player.getZ() + range);

        for (int x = startX; x <= endX; x++) {
            if (shouldAbort(future, generation, level)) {
                return found;
            }
            for (int y = startY; y <= endY; y++) {
                if (shouldAbort(future, generation, level)) {
                    return found;
                }
                for (int z = startZ; z <= endZ; z++) {
                    BlockPos blockPos = new BlockPos(x, y, z);
                    if (processed.contains(blockPos)) {
                        continue;
                    }
                    BlockState blockState = level.getBlockState(blockPos);
                    if (shouldAdd(blockState.getBlock(), blockPos, selected, illegals, level)) {
                        found.add(this.getConnectedShapeAABB(blockPos, blockState, processed,
                                selected, illegals, level));
                    }
                }
            }
        }
        return found;
    }

    private boolean shouldAbort(CompletableFuture<List<AABB>> future, long generation, Level level) {
        return future.isCancelled() || generation != this.currentGeneration
                || Thread.currentThread().isInterrupted() || mc.level != level;
    }

    /** Maps the registry names held by the multi-select setting back to 1.20.1 blocks. */
    private Set<Block> selectedBlocks(List<String> blockNames) {
        Set<Block> result = new HashSet<>();
        for (String name : blockNames) {
            ResourceLocation id = ResourceLocation.tryParse(name);
            if (id == null) {
                continue;
            }
            Optional<Block> block = BuiltInRegistries.BLOCK.getOptional(id);
            block.ifPresent(result::add);
        }
        return result;
    }

    private boolean shouldAdd(Block block, BlockPos pos, Set<Block> selected, boolean illegals, Level level) {
        if (block instanceof AirBlock) {
            return false;
        }
        if (selected.contains(block)) {
            return true;
        }
        return illegals && this.isIllegal(block, pos, level);
    }

    private boolean isIllegal(Block block, BlockPos pos, Level level) {
        if (block instanceof CommandBlock || block instanceof BarrierBlock) {
            return true;
        }
        if (block == Blocks.BEDROCK) {
            if (!Level.NETHER.equals(level.dimension())) {
                return pos.getY() > 4;
            }
            return pos.getY() > 127 || (pos.getY() < 123 && pos.getY() > 4);
        }
        return false;
    }

    private AABB getConnectedShapeAABB(BlockPos blockPos, BlockState state, Set<BlockPos> processed,
                                       Set<Block> selected, boolean illegals, Level level) {
        processed.add(blockPos);
        AABB box = this.getShapeAABB(blockPos, state, level);

        // 1.20.1 has no ChestBlock.getConnectedBlockPos; getConnectedDirection is the
        // equivalent accessor for both halves of a double chest.
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos connectedPos = blockPos.relative(ChestBlock.getConnectedDirection(state));
            BlockState connectedState = level.getBlockState(connectedPos);
            if (this.isConnectedChestPart(blockPos, state, connectedState, connectedPos,
                    selected, illegals, level)) {
                processed.add(connectedPos);
                box = box.minmax(this.getShapeAABB(connectedPos, connectedState, level));
            }
        }
        return box;
    }

    private boolean isConnectedChestPart(BlockPos blockPos, BlockState state, BlockState connectedState,
                                         BlockPos connectedPos, Set<Block> selected, boolean illegals,
                                         Level level) {
        if (!(state.getBlock() instanceof ChestBlock) || !(connectedState.getBlock() instanceof ChestBlock)) {
            return false;
        }
        if (!connectedState.hasProperty(ChestBlock.TYPE) || !connectedState.hasProperty(ChestBlock.FACING)) {
            return false;
        }
        if (connectedState.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
            return false;
        }
        if (connectedState.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)) {
            return false;
        }
        if (!connectedPos.relative(ChestBlock.getConnectedDirection(connectedState)).equals(blockPos)) {
            return false;
        }
        return this.shouldAdd(connectedState.getBlock(), connectedPos, selected, illegals, level);
    }

    private AABB getShapeAABB(BlockPos blockPos, BlockState state, Level level) {
        return state.getShape(level, blockPos).bounds().move(blockPos);
    }

    private static List<Block> defaultBlocks() {
        return List.of(
                Blocks.CHEST,
                Blocks.TRAPPED_CHEST,
                Blocks.ENDER_CHEST,
                Blocks.BARREL,
                Blocks.SHULKER_BOX,
                Blocks.WHITE_SHULKER_BOX,
                Blocks.ORANGE_SHULKER_BOX,
                Blocks.MAGENTA_SHULKER_BOX,
                Blocks.LIGHT_BLUE_SHULKER_BOX,
                Blocks.YELLOW_SHULKER_BOX,
                Blocks.LIME_SHULKER_BOX,
                Blocks.PINK_SHULKER_BOX,
                Blocks.GRAY_SHULKER_BOX,
                Blocks.LIGHT_GRAY_SHULKER_BOX,
                Blocks.CYAN_SHULKER_BOX,
                Blocks.PURPLE_SHULKER_BOX,
                Blocks.BLUE_SHULKER_BOX,
                Blocks.BROWN_SHULKER_BOX,
                Blocks.GREEN_SHULKER_BOX,
                Blocks.RED_SHULKER_BOX,
                Blocks.BLACK_SHULKER_BOX);
    }

    private static String[] blockNames() {
        return BuiltInRegistries.BLOCK.keySet().stream().map(ResourceLocation::toString)
                .sorted().toArray(String[]::new);
    }

    private static String[] defaultBlockNames() {
        return defaultBlocks().stream().map(BuiltInRegistries.BLOCK::getKey).map(ResourceLocation::toString)
                .toArray(String[]::new);
    }
}
