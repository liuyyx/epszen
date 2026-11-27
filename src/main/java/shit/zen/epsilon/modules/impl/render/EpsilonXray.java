package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;
import shit.zen.utils.game.MovementUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon Xray port. Terrain hiding in 1.20.1 requires a block-render patch, so the ore discovery
 * logic is kept intact and the ores are highlighted as depth-independent outlines/filled boxes in
 * {@link RenderEvent} using OpenZen's {@link RenderUtil}.
 */
public class EpsilonXray extends Module {

    public static EpsilonXray INSTANCE;

    private final ModeSetting plugin = new ModeSetting("Plugin", "Old", "New").withDefault("New");

    public final BooleanSetting wallHack = new BooleanSetting("WallHack", false) {
        @Override
        public void onChanged(Boolean oldValue, Boolean newValue) {
            if (!oldValue.equals(newValue) && EpsilonXray.mc.levelRenderer != null) {
                EpsilonXray.mc.levelRenderer.allChanged();
            }
        }
    };

    private final BooleanSetting brutForce = new BooleanSetting("Ore Deobf", false);
    private final BooleanSetting fast = new BooleanSetting("Fast", false, this.brutForce::getValue);
    private final NumberSetting delay = new NumberSetting("Delay", 25, 1, 100, 1, this.brutForce::getValue);
    private final NumberSetting radius = new NumberSetting("Radius", 5, 1, 64, 1, this.brutForce::getValue);
    private final NumberSetting up = new NumberSetting("Up", 5, 1, 32, 1, this.brutForce::getValue);
    private final NumberSetting down = new NumberSetting("Down", 5, 1, 32, 1, this.brutForce::getValue);
    private final BooleanSetting netherite = new BooleanSetting("Netherite", false);
    private final BooleanSetting diamond = new BooleanSetting("Diamond ", false);
    private final BooleanSetting gold = new BooleanSetting("Gold", false);
    private final BooleanSetting iron = new BooleanSetting("Iron", false);
    private final BooleanSetting emerald = new BooleanSetting("Emerald", false);
    private final BooleanSetting redstone = new BooleanSetting("Redstone", false);
    private final BooleanSetting lapis = new BooleanSetting("Lapis", false);
    private final BooleanSetting coal = new BooleanSetting("Coal", false);
    private final BooleanSetting quartz = new BooleanSetting("Quartz", false);
    private final BooleanSetting water = new BooleanSetting("Water", false);
    private final BooleanSetting lava = new BooleanSetting("Lava", false);

    private final Timer delayTimer = new Timer();
    // ReceivePacketEvent may be dispatched off the render thread; the render/tick loops read this set.
    private final Set<BlockPos> ores = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final ArrayList<BlockPos> toCheck = new ArrayList<>();
    private final ArrayList<BlockMemory> checked = new ArrayList<>();
    private BlockPos displayBlock;
    private int done;
    private int all;
    private AABB area = new AABB(BlockPos.ZERO);

    public EpsilonXray() {
        super("Xray", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.ores.clear();
        this.toCheck.clear();
        this.checked.clear();
        this.all = 0;
        this.done = 0;
        mc.smartCull = false;
        // Settings are loaded before a world exists; defer the first scan until a tick has a player.
        if (mc.player == null || mc.level == null) {
            return;
        }
        this.initScan();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (mc.levelRenderer != null) {
            mc.levelRenderer.allChanged();
        }
        mc.smartCull = true;
    }

    private void initScan() {
        this.toCheck.clear();
        this.toCheck.addAll(this.getBlocks());
        this.all = this.toCheck.size();
        this.done = 0;
        if (mc.levelRenderer != null) {
            mc.levelRenderer.allChanged();
        }
        this.area = this.getArea();
    }

    @EventTarget
    public void onTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (this.all == 0 && this.toCheck.isEmpty()) {
            this.initScan();
        }
        int pruneRadius = this.radius.getValue().intValue() + 6;
        this.ores.removeIf(pos -> Math.abs(pos.getX() - mc.player.getX()) > pruneRadius
                || Math.abs(pos.getY() - mc.player.getY()) > pruneRadius + 8
                || Math.abs(pos.getZ() - mc.player.getZ()) > pruneRadius);
        if (this.plugin.is("New")) {
            for (BlockMemory blockMemory : this.checked) {
                if (blockMemory.isDelayed() && !this.ores.contains(blockMemory.blockPos)) {
                    this.ores.add(blockMemory.blockPos);
                }
            }
        }
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (event.getPacket() instanceof ClientboundBlockUpdatePacket packet
                && this.isCheckableOre(packet.getBlockState().getBlock())) {
            this.ores.add(packet.getPos());
        }
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPre() || mc.player == null || mc.level == null) {
            return;
        }
        if (this.brutForce.getValue()) {
            if (this.all != this.done) {
                event.setX(0);
                event.setZ(0);
                event.setCancelled(true);
                if (mc.player.tickCount % 8 == 0 && MovementUtil.isMoving()) {
                    this.log("Don't move while deobf!");
                }
            } else {
                AABB newArea = this.getArea();
                if (!newArea.intersects(this.area)) {
                    this.area = newArea;
                    this.toCheck.clear();
                    this.toCheck.addAll(this.getBlocks());
                    this.checked.clear();
                    this.all = this.toCheck.size();
                    this.done = 0;
                }
            }
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        PoseStack poseStack = event.poseStack();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            for (BlockPos pos : this.ores) {
                Block block = mc.level.getBlockState(pos).getBlock();
                if ((block == Blocks.DIAMOND_ORE || block == Blocks.DEEPSLATE_DIAMOND_ORE) && this.diamond.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 0, 255, 255);
                }
                if ((block == Blocks.GOLD_ORE || block == Blocks.DEEPSLATE_GOLD_ORE) && this.gold.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 255, 215, 0);
                }
                if (block == Blocks.NETHER_GOLD_ORE && this.gold.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 255, 215, 0);
                }
                if ((block == Blocks.IRON_ORE || block == Blocks.DEEPSLATE_IRON_ORE) && this.iron.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 213, 213, 213);
                }
                if ((block == Blocks.EMERALD_ORE || block == Blocks.DEEPSLATE_EMERALD_ORE) && this.emerald.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 0, 255, 77);
                }
                if ((block == Blocks.REDSTONE_ORE || block == Blocks.DEEPSLATE_REDSTONE_ORE) && this.redstone.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 255, 0, 0);
                }
                if (block == Blocks.COAL_ORE && this.coal.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 0, 0, 0);
                }
                if ((block == Blocks.LAPIS_ORE || block == Blocks.DEEPSLATE_LAPIS_ORE) && this.lapis.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 38, 97, 156);
                }
                if (block == Blocks.ANCIENT_DEBRIS && this.netherite.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 255, 255, 255);
                }
                if (block == Blocks.NETHER_QUARTZ_ORE && this.quartz.getValue()) {
                    this.draw(poseStack, cameraPos, new AABB(pos), 170, 170, 170);
                }
            }

            if (this.displayBlock != null && this.done != this.all) {
                this.draw(poseStack, cameraPos, new AABB(this.displayBlock), 255, 0, 60);
            }

            if (this.brutForce.getValue()) {
                Color areaColor = new Color(149, 149, 149, 100);
                RenderUtil.drawColoredBox(shifted(this.area, cameraPos), poseStack, areaColor, areaColor);
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }

        if (this.toCheck.isEmpty() || !this.brutForce.getValue()) {
            return;
        }
        if (mc.isLocalServer()) {
            this.log("单人游戏你反你老冯呢");
            this.toggle();
            return;
        }
        if (mc.player.getMainHandItem().is(ItemTags.PICKAXES)) {
            if (mc.player.tickCount % 8 == 0) {
                this.log("别在主手放镐子");
                this.toggle();
            }
            return;
        }
        if (this.delayTimer.hasPassedReset(this.delay.getValue().longValue(), true)) {
            int index = this.toCheck.size() - 1 <= 1 ? 0 : ThreadLocalRandom.current().nextInt(0, this.toCheck.size() - 1);
            BlockPos pos = this.toCheck.remove(index);
            mc.gameMode.startDestroyBlock(this.displayBlock = pos, mc.player.getDirection());
            mc.gameMode.stopDestroyBlock();
            mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
            this.checked.add(new BlockMemory(pos));
            ++this.done;
        }
    }

    private static AABB shifted(AABB box, Vec3 cameraPos) {
        return box.move(-cameraPos.x, -cameraPos.y, -cameraPos.z);
    }

    private void draw(PoseStack poseStack, Vec3 cameraPos, AABB box, int r, int g, int b) {
        AABB relative = shifted(box, cameraPos);
        Color fill = new Color(r, g, b, 100);
        Color outline = new Color(r, g, b, 200);
        RenderUtil.drawFilledColoredBox(relative, poseStack, fill, fill);
        RenderUtil.drawColoredBox(relative, poseStack, outline, outline);
    }

    private AABB getArea() {
        int radius = Math.max(0, this.plugin.is("New") ? Math.min(4, this.radius.getValue().intValue()) : this.radius.getValue().intValue());
        int down = Math.max(0, this.plugin.is("New") ? Math.min(3, this.down.getValue().intValue()) : this.down.getValue().intValue());
        int up = Math.max(0, this.plugin.is("New") ? Math.min(4, this.up.getValue().intValue()) : this.up.getValue().intValue());
        return new AABB(
                mc.player.getX() - radius, mc.player.getY() - down, mc.player.getZ() - radius,
                mc.player.getX() + radius, mc.player.getY() + up, mc.player.getZ() + radius);
    }

    /** Whether Epsilon's WallHack see-through pass is active; consumed by the block-render patches. */
    public boolean isWallHackActive() {
        return this.isEnabled() && this.wallHack.getValue();
    }

    public boolean isCheckableOre(Block block) {
        if (this.diamond.getValue() && (block == Blocks.DIAMOND_ORE || block == Blocks.DEEPSLATE_DIAMOND_ORE)) return true;
        if (this.gold.getValue() && (block == Blocks.GOLD_ORE || block == Blocks.DEEPSLATE_GOLD_ORE || block == Blocks.NETHER_GOLD_ORE))
            return true;
        if (this.iron.getValue() && (block == Blocks.IRON_ORE || block == Blocks.DEEPSLATE_IRON_ORE)) return true;
        if (this.emerald.getValue() && (block == Blocks.EMERALD_ORE || block == Blocks.DEEPSLATE_EMERALD_ORE)) return true;
        if (this.redstone.getValue() && (block == Blocks.REDSTONE_ORE || block == Blocks.DEEPSLATE_REDSTONE_ORE))
            return true;
        if (this.coal.getValue() && (block == Blocks.COAL_ORE || block == Blocks.DEEPSLATE_COAL_ORE)) return true;
        if (this.netherite.getValue() && block == Blocks.ANCIENT_DEBRIS) return true;
        if (this.water.getValue() && block == Blocks.WATER) return true;
        if (this.lava.getValue() && block == Blocks.LAVA) return true;
        if (this.quartz.getValue() && block == Blocks.NETHER_QUARTZ_ORE) return true;
        return this.lapis.getValue() && (block == Blocks.LAPIS_ORE || block == Blocks.DEEPSLATE_LAPIS_ORE);
    }

    private ArrayList<BlockPos> getBlocks() {
        int radius = Math.max(0, this.plugin.is("New") ? Math.min(4, this.radius.getValue().intValue()) : this.radius.getValue().intValue());
        int down = Math.max(0, this.plugin.is("New") ? Math.min(3, this.down.getValue().intValue()) : this.down.getValue().intValue());
        int up = Math.max(0, this.plugin.is("New") ? Math.min(4, this.up.getValue().intValue()) : this.up.getValue().intValue());

        ArrayList<BlockPos> positions = new ArrayList<>();
        for (int x = (int) (mc.player.getX() - radius); x < mc.player.getX() + radius; x++) {
            for (int y = (int) (mc.player.getY() - down); y < mc.player.getY() + up; y++) {
                for (int z = (int) (mc.player.getZ() - radius); z < mc.player.getZ() + radius; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (mc.level.getBlockState(pos).isAir()
                            || (this.fast.getValue() && this.plugin.is("Old") && (x % 2 == 0 || y % 2 == 0 || z % 2 == 0))) {
                        continue;
                    }
                    positions.add(pos);
                }
            }
        }
        return positions;
    }

    private void log(String message) {
        EpsilonNotificationManager.INSTANCE.info("Xray", message);
    }

    public static class BlockMemory {

        private final BlockPos blockPos;
        private long time;

        public BlockMemory(BlockPos blockPos) {
            this.blockPos = blockPos;
        }

        private boolean isDelayed() {
            return this.time++ > 10;
        }
    }
}
