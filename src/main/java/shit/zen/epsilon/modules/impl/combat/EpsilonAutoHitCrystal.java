package shit.zen.epsilon.modules.impl.combat;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * 1.20.1 port of Epsilon's Auto Hit Crystal module.
 *
 * <p>Epsilon fires a dedicated {@code RightClickEvent}; OpenZen has no such
 * event, so the right-click branch is driven by the outgoing use-item packets
 * ({@link ServerboundUseItemPacket} / {@link ServerboundUseItemOnPacket}) on
 * {@link PacketEvent}. Cancelling those packets is the 1.20.1 equivalent of
 * cancelling the original right-click event.</p>
 */
public class EpsilonAutoHitCrystal extends Module {

    public static EpsilonAutoHitCrystal INSTANCE;

    private final NumberSetting activateKey = new NumberSetting("Activate Key", GLFW.GLFW_KEY_UNKNOWN, -8, 348, 1);
    private final BooleanSetting checkPlace = new BooleanSetting("Check Place", false);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting switchChance = new NumberSetting("Switch Chance", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting placeChance = new NumberSetting("Place Chance", 100.0, 0.0, 100.0, 1.0);
    private final BooleanSetting workWithTotem = new BooleanSetting("Work With Totem", false);
    private final BooleanSetting workWithCrystal = new BooleanSetting("Work With Crystal", false);
    private final BooleanSetting workWithPickaxe = new BooleanSetting("Work With Pickaxe", false);
    private final BooleanSetting swordSwap = new BooleanSetting("Sword Swap", true);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true);

    private final BooleanSetting render = new BooleanSetting("Render", true);
    private final NumberSetting fadeTime = new NumberSetting("Fade Time", 500, 0, 3000, 50, () -> render.getValue());
    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(255, 183, 197, 100), () -> render.getValue());
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(255, 105, 180), () -> render.getValue());

    private int placeClock = 0;
    private int switchClock = 0;
    private boolean active;
    private boolean crystalling;
    private boolean placingBlock;

    private boolean useKeyOverridden;

    private final List<RenderBox> renderBoxes = new ArrayList<>();

    public EpsilonAutoHitCrystal() {
        super("Auto Hit Crystal", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetState();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetState();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) return;
        if (mc.screen != null) return;

        if (this.switchClock > 0) --this.switchClock;
        if (this.placeClock > 0) --this.placeClock;

        boolean pressed = KeybindUtils.isPressed(activateKey.getValue().intValue());
        if (pressed) {
            HitResult hitResult = mc.hitResult;
            if (hitResult instanceof BlockHitResult blockHit) {
                if (hitResult.getType() == HitResult.Type.BLOCK && !this.active
                        && !mc.level.getBlockState(blockHit.getBlockPos()).canBeReplaced()
                        && this.checkPlace.getValue()) {
                    return;
                }
            }

            ItemStack mainHandStack = mc.player.getMainHandItem();
            if (!(mainHandStack.is(ItemTags.SWORDS)
                    || (this.workWithTotem.getValue() && mainHandStack.is(Items.TOTEM_OF_UNDYING))
                    || (this.workWithCrystal.getValue() && mainHandStack.is(Items.END_CRYSTAL))
                    || (this.workWithPickaxe.getValue() && mainHandStack.is(ItemTags.PICKAXES))
                    || this.active)) {
                return;
            }

            this.active = true;

            if (!this.crystalling && hitResult instanceof BlockHitResult hit) {
                if (hit.getType() == HitResult.Type.MISS) return;

                BlockPos renderPos = hit.getBlockPos().relative(hit.getDirection());
                BlockState hitState = mc.level.getBlockState(hit.getBlockPos());

                if (hitState.is(Blocks.BEDROCK) || hitState.is(Blocks.OBSIDIAN)) {
                    this.active = true;
                    this.crystalling = true;
                } else if (!mc.level.getBlockState(renderPos).is(Blocks.OBSIDIAN)) {
                    BlockState state = mc.level.getBlockState(hit.getBlockPos());
                    if (state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) > 0) {
                        return;
                    }

                    this.releaseUseKey();

                    if (!mc.player.isHolding(Items.OBSIDIAN)) {
                        if (this.switchClock > 0) return;
                        if (randomInt(1, 100) <= this.switchChance.getValue().intValue()) {
                            this.switchClock = this.switchDelay.getValue().intValue();
                            selectItemFromHotbar(Items.OBSIDIAN);
                        }
                    }

                    if (mc.player.isHolding(Items.OBSIDIAN)) {
                        if (this.placeClock > 0) return;
                        if (randomInt(1, 100) <= this.placeChance.getValue().intValue()) {
                            placeBlock(hit, renderPos);
                            this.placeClock = this.placeDelay.getValue().intValue();
                            this.crystalling = true;
                        }
                    }
                }
            }

            if (this.crystalling) {
                if (!mc.player.isHolding(Items.END_CRYSTAL)) {
                    if (this.switchClock > 0) return;
                    if (randomInt(1, 100) <= this.switchChance.getValue().intValue()) {
                        if (selectItemFromHotbar(Items.END_CRYSTAL)) {
                            this.switchClock = this.switchDelay.getValue().intValue();
                        }
                    }
                }

                if (EpsilonCrystalAura.INSTANCE != null && mc.player.isHolding(Items.END_CRYSTAL)
                        && !EpsilonCrystalAura.INSTANCE.isEnabled()) {
                    // Epsilon's CrystalAura.onTick places and attacks in one call, so the
                    // ported module needs this single invocation to retain that behaviour
                    // when CrystalAura itself is disabled.
                    EpsilonCrystalAura.INSTANCE.onTick(null);
                }
            }
        } else {
            this.resetState();
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null || !this.active) return;
        if (event.isCancelled() || event.isIncoming()) return;
        if (this.placingBlock) return;

        Packet<?> packet = event.getPacket();
        if (!(packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundUseItemOnPacket)) return;

        ItemStack mainHandStack = mc.player.getMainHandItem();
        HitResult crosshairTarget = mc.hitResult;

        if (this.swordSwap.getValue() && mainHandStack.is(ItemTags.SWORDS) && crosshairTarget instanceof BlockHitResult hit) {
            if (mc.level.getBlockState(hit.getBlockPos()).is(Blocks.OBSIDIAN) && !mc.player.isHolding(Items.END_CRYSTAL)) {
                if (selectItemFromHotbar(Items.END_CRYSTAL)) {
                    this.crystalling = true;
                }
            }
        }

        if (KeybindUtils.isPressed(activateKey.getValue().intValue())) {
            if (mainHandStack.is(Items.END_CRYSTAL) || mainHandStack.is(Items.OBSIDIAN)) {
                event.setCancelled(true);
                return;
            }
        }

        if (mainHandStack.is(Items.END_CRYSTAL) && !mc.mouseHandler.isLeftPressed()) {
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (!render.getValue() || renderBoxes.isEmpty()) return;
        if (mc == null || mc.gameRenderer == null) return;

        long time = System.currentTimeMillis();
        long fadeTimeValue = Math.max(1L, this.fadeTime.getValue().longValue());

        renderBoxes.removeIf(box -> time - box.startTime() > fadeTimeValue);
        if (renderBoxes.isEmpty()) return;

        PoseStack poseStack = event.poseStack();
        poseStack.pushPose();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        poseStack.translate(-cameraPos.x(), -cameraPos.y(), -cameraPos.z());

        for (RenderBox box : renderBoxes) {
            long age = time - box.startTime();
            float progress = Mth.clamp((float) age / fadeTimeValue, 0.0f, 1.0f);
            float alphaFactor = Mth.clamp(1.0f - progress, 0.0f, 1.0f);

            Color sideColorValue = box.sideColor();
            Color lineColorValue = box.lineColor();
            Color side = new Color(sideColorValue.getRed(), sideColorValue.getGreen(), sideColorValue.getBlue(),
                    (int) (sideColorValue.getAlpha() * alphaFactor));
            Color line = new Color(lineColorValue.getRed(), lineColorValue.getGreen(), lineColorValue.getBlue(),
                    (int) (lineColorValue.getAlpha() * alphaFactor));

            RenderUtil.drawFilledColoredBox(box.aabb(), poseStack, side, side);
            RenderUtil.drawColoredBox(box.aabb(), poseStack, line, line);
        }
        poseStack.popPose();
    }

    private boolean selectItemFromHotbar(Item item) {
        FindItemResult result = InvUtils.findInHotbar(item);
        if (result.found()) {
            InvUtils.swap(result.slot(), false);
            return true;
        }
        return false;
    }

    private void placeBlock(BlockHitResult hit, BlockPos renderPos) {
        InteractionHand hand = mc.player.getOffhandItem().is(Items.OBSIDIAN)
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        InteractionResult result;
        this.placingBlock = true;
        try {
            result = mc.gameMode.useItemOn(mc.player, hand, hit);
        } finally {
            this.placingBlock = false;
        }
        if (result.consumesAction()) {
            if (swingHand.getValue()) {
                mc.player.swing(hand);
            } else if (mc.getConnection() != null) {
                mc.getConnection().send(new ServerboundSwingPacket(hand));
            }
            renderBoxes.add(new RenderBox(new AABB(renderPos), lineColor.getValue(), sideColor.getValue(),
                    System.currentTimeMillis()));
        }
    }

    private void resetState() {
        this.restoreUseKey();
        this.switchClock = 0;
        this.placeClock = 0;
        this.active = false;
        this.crystalling = false;
        this.placingBlock = false;
    }

    private static int randomInt(int min, int max) {
        return min >= max ? min : (int) ThreadLocalRandom.current().nextLong(min, (long) max + 1L);
    }

    private void releaseUseKey() {
        if (this.useKeyOverridden || isPhysicalUseDown()) return;
        mc.options.keyUse.setDown(false);
        this.useKeyOverridden = true;
    }

    private void restoreUseKey() {
        if (!this.useKeyOverridden) return;
        this.useKeyOverridden = false;
        if (mc == null) return;
        mc.options.keyUse.setDown(isPhysicalUseDown());
    }

    private boolean isPhysicalUseDown() {
        if (mc == null || mc.options == null || mc.getWindow() == null) return false;
        InputConstants.Key bound = mc.options.keyUse.getKey();
        if (bound.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), bound.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(mc.getWindow().getWindow(), bound.getValue());
    }

    private record RenderBox(AABB aabb, Color lineColor, Color sideColor, long startTime) {
    }
}
