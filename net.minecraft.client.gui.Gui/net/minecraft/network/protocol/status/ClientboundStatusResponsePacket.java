package net.minecraft.network.protocol.status;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import org.jetbrains.annotations.Nullable;

public record ClientboundStatusResponsePacket(ServerStatus status, @Nullable String cachedStatus) implements Packet<ClientStatusPacketListener> {
   public ClientboundStatusResponsePacket(ServerStatus status) {
      this(status, null);
   }

   public ClientboundStatusResponsePacket(FriendlyByteBuf p_179834_) {
      this(p_179834_.readJsonWithCodec(ServerStatus.CODEC));
   }

   @Override
   public void write(FriendlyByteBuf p_134899_) {
      if (this.cachedStatus != null) {
         p_134899_.writeUtf(this.cachedStatus);
      } else {
         p_134899_.writeJsonWithCodec(ServerStatus.CODEC, this.status);
      }
   }

   public void handle(ClientStatusPacketListener p_134896_) {
      p_134896_.handleStatusResponse(this);
   }
}
