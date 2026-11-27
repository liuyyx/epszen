package shit.zen.epsilon.modules.impl.movement;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.SlowdownEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.utils.misc.PacketUtil;

public class EpsilonNoSlowdown extends Module {
    public static EpsilonNoSlowdown INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode", "Vanilla", "GrimBlink", "Grim1_2", "Grim1_3").withDefault("Vanilla");
    private final BooleanSetting food = new BooleanSetting("Food", true);
    private final BooleanSetting bow = new BooleanSetting("Bow", true, () -> !this.mode.is("GrimBlink"));
    private final BooleanSetting crossbow = new BooleanSetting("Crossbow", true, () -> !this.mode.is("GrimBlink"));
    private final BooleanSetting cobweb = new BooleanSetting("Cobweb", true, () -> this.mode.is("Vanilla"));

    private int ticks;
    private boolean eating;
    private int useDuration = 32;

    private boolean useKeyOverridden;

    private final Queue<Packet<?>> packets = new LinkedBlockingQueue<>();

    public EpsilonNoSlowdown() {
        super("No Slowdown", Category.MOVEMENT);
        INSTANCE = this;
    }

    public boolean isWorking() {
        return this.isEnabled() && this.mode.is("GrimBlink") && this.eating;
    }

    public void stop() {
        if (mc.player == null || mc.gameMode == null) return;
        mc.gameMode.releaseUsingItem(mc.player);
    }

    @Override
    public void onDisable() {
        this.restoreUseKey();
        this.flush();
        this.eating = false;
        this.ticks = 0;
        this.useDuration = 32;
        super.onDisable();
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (!event.isPost()) return;
        if (!this.mode.is("GrimBlink")) return;
        if (mc.player == null || mc.level == null) return;

        if (this.eating) {
            this.ticks++;
            long transactions = this.packets.stream().filter(packet -> packet instanceof ClientboundPingPacket).count();
            if (transactions > 150 && this.ticks > 1) {
                EpsilonNotificationManager.INSTANCE.error(this.getName(), "Transaction count too high");
                this.releaseUseKey();
                this.setEnabled(false);
            }
        }

        if (mc.player.isUsingItem() && this.isFoodOrDrink(mc.player.getUseItem()) && !this.eating) {
            this.eating = true;
            this.ticks = 0;
            ItemStack useItem = mc.player.getUseItem();
            this.useDuration = useItem.getItem().getUseDuration(useItem);
        }

        if (this.eating) {
            if (this.ticks == 1) {
                PacketUtil.sendQueued(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
                PacketUtil.sendQueued(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
            }
            if (this.ticks == 2) {
                InteractionHand hand = mc.player.getUsedItemHand() == InteractionHand.OFF_HAND
                        ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                PacketUtil.sendPredictiveDirect(seq -> new ServerboundUseItemPacket(hand, seq));
            }
            if (this.ticks > this.useDuration + 3) {
                PacketUtil.sendQueued(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
                this.releaseUseKey();
                this.ticks = 0;
                this.eating = false;
            }
        }
    }

    @EventTarget
    public void onPacketReceive(PacketEvent event) {
        if (!event.isIncoming()) return;
        if (mc.player == null || mc.level == null) return;
        if (mc.player.tickCount < 30 || !this.eating || !this.mode.is("GrimBlink")) return;

        Packet<?> packet = event.getPacket();

        if (packet instanceof ClientboundPlayerPositionPacket) {
            this.flush();
            return;
        }

        if (packet instanceof ClientboundSetHealthPacket
                || packet instanceof ClientboundSystemChatPacket
                || packet instanceof ClientboundMoveEntityPacket
                || packet instanceof ClientboundTeleportEntityPacket
                || packet instanceof ClientboundEntityEventPacket
                || packet instanceof ClientboundAddEntityPacket
                || packet instanceof ClientboundBlockUpdatePacket
                || packet instanceof ClientboundBlockEventPacket) {
            return;
        }

        event.setCancelled(true);
        this.packets.add(packet);
    }

    @EventTarget
    public void onPacketSend(PacketEvent event) {
        if (event.isIncoming()) return;
        if (!this.mode.is("GrimBlink") || !this.eating) return;
        if (!(event.getPacket() instanceof ServerboundPlayerActionPacket packet)
                || packet.getAction() != ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) return;

        this.eating = false;
        this.ticks = 0;
        this.flush();
        PacketUtil.sendQueued(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
    }

    @EventTarget
    public void onSlowdown(SlowdownEvent event) {
        if (mc.player == null) return;
        ItemStack useItem = mc.player.getUseItem();
        if (!this.food.getValue() && useItem.isEdible()) return;
        if ((!this.bow.getValue() || this.mode.is("GrimBlink")) && useItem.is(Items.BOW)) return;
        if ((!this.crossbow.getValue() || this.mode.is("GrimBlink")) && useItem.is(Items.CROSSBOW)) return;

        if (this.mode.is("Vanilla")) {
            event.setSlowDown(false);
        } else if (this.mode.is("GrimBlink")) {
            this.grimBlink(event);
        } else if (this.mode.is("Grim1_2")) {
            this.grim50(event);
        } else if (this.mode.is("Grim1_3")) {
            this.grim33(event);
        }
    }

    private void grimBlink(SlowdownEvent event) {
        if (mc.player.isUsingItem()
                && mc.player.getUseItemRemainingTicks() < 30
                && !(this.isFoodOrDrink(mc.player.getMainHandItem()) && this.isFoodOrDrink(mc.player.getOffhandItem()))
                && this.isFoodOrDrink(mc.player.getUseItem())) {
            event.setSlowDown(false);
            mc.player.setSprinting(true);
        }
    }

    private void grim50(SlowdownEvent event) {
        if (mc.player.getUseItemRemainingTicks() % 2 == 0 && mc.player.getUseItemRemainingTicks() <= 30) {
            event.setSlowDown(false);
        }
    }

    private void grim33(SlowdownEvent event) {
        if (mc.player.getUseItemRemainingTicks() % 3 == 0 && mc.player.getUseItemRemainingTicks() <= 30) {
            event.setSlowDown(false);
        }
    }

    private boolean isFoodOrDrink(ItemStack stack) {
        UseAnim anim = stack.getUseAnimation();
        return anim == UseAnim.EAT || anim == UseAnim.DRINK;
    }

    private void flush() {
        if (mc.getConnection() == null) {
            this.packets.clear();
            return;
        }
        Packet<?> packet;
        while ((packet = this.packets.poll()) != null) {
            try {
                @SuppressWarnings("unchecked")
                Packet<ClientGamePacketListener> clientPacket = (Packet<ClientGamePacketListener>) packet;
                clientPacket.handle(mc.getConnection());
            } catch (Exception e) {
                this.packets.clear();
                logger.error("Failed to flush packet", e);
                return;
            }
        }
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

    public boolean noWeb() {
        return this.isEnabled() && this.mode.is("Vanilla") && this.cobweb.getValue();
    }
}
