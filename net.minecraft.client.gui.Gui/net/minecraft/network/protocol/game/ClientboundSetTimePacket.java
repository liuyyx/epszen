package net.minecraft.network.protocol.game;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;

public class ClientboundSetTimePacket implements Packet<ClientGamePacketListener> {
   private final long gameTime;
   private final long dayTime;

   public ClientboundSetTimePacket(long p_133349_, long p_133350_, boolean p_133351_) {
      this.gameTime = p_133349_;
      long $$3 = p_133350_;
      if (!p_133351_) {
         $$3 = -$$3;
         if ($$3 == 0L) {
            $$3 = -1L;
         }
      }

      this.dayTime = $$3;
   }

   public ClientboundSetTimePacket(FriendlyByteBuf p_179387_) {
      this.gameTime = p_179387_.readLong();
      this.dayTime = p_179387_.readLong();
   }

   @Override
   public void write(FriendlyByteBuf p_133360_) {
      p_133360_.writeLong(this.gameTime);
      p_133360_.writeLong(this.dayTime);
   }

   public void handle(ClientGamePacketListener p_133357_) {
      p_133357_.handleSetTime(this);
   }

   public long getGameTime() {
      return this.gameTime;
   }

   public long getDayTime() {
      return this.dayTime;
   }
}
