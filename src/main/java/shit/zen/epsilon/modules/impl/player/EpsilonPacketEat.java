package shit.zen.epsilon.modules.impl.player;

import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;

public class EpsilonPacketEat extends Module {
    public static EpsilonPacketEat INSTANCE;

    private ItemStack item;

    public EpsilonPacketEat() {
        super("Packet Eat", Category.PLAYER);
        INSTANCE = this;
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (mc.player == null) return;
        if (mc.player.isUsingItem()) {
            this.item = mc.player.getUseItem();
        }
    }

    @EventTarget
    public void onPacketSend(PacketEvent event) {
        if (event.isIncoming() || this.item == null) return;
        if (!(event.getPacket() instanceof ServerboundPlayerActionPacket packet)
                || packet.getAction() != ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
            return;
        }

        FoodProperties food = this.item.getItem().getFoodProperties();
        if (food != null && food.canAlwaysEat()) {
            event.setCancelled(true);
        }
    }
}
