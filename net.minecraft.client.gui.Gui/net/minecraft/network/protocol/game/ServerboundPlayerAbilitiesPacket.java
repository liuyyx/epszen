package net.minecraft.network.protocol.game;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.player.Abilities;

public class ServerboundPlayerAbilitiesPacket implements Packet<ServerGamePacketListener> {
   private static final int FLAG_FLYING = 2;
   private final boolean isFlying;

   public ServerboundPlayerAbilitiesPacket(Abilities p_134257_) {
      this.isFlying = p_134257_.flying;
   }

   public ServerboundPlayerAbilitiesPacket(FriendlyByteBuf p_179709_) {
      byte $$1 = p_179709_.readByte();
      this.isFlying = ($$1 & 2) != 0;
   }

   @Override
   public void write(FriendlyByteBuf p_134266_) {
      byte $$1 = 0;
      if (this.isFlying) {
         $$1 = (byte)($$1 | 2);
      }

      p_134266_.writeByte($$1);
   }

   public void handle(ServerGamePacketListener p_134263_) {
      p_134263_.handlePlayerAbilities(this);
   }

   public boolean isFlying() {
      return this.isFlying;
   }
}
