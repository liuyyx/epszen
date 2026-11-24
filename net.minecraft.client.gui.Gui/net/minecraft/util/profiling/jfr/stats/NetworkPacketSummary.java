package net.minecraft.util.profiling.jfr.stats;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableMap.Builder;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import jdk.jfr.consumer.RecordedEvent;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

public final class NetworkPacketSummary {
   private final NetworkPacketSummary.PacketCountAndSize totalPacketCountAndSize;
   private final List<Pair<NetworkPacketSummary.PacketIdentification, NetworkPacketSummary.PacketCountAndSize>> largestSizeContributors;
   private final Duration recordingDuration;

   public NetworkPacketSummary(Duration p_185738_, List<Pair<NetworkPacketSummary.PacketIdentification, NetworkPacketSummary.PacketCountAndSize>> p_185739_) {
      this.recordingDuration = p_185738_;
      this.totalPacketCountAndSize = p_185739_.stream()
         .<NetworkPacketSummary.PacketCountAndSize>map(Pair::getSecond)
         .reduce(NetworkPacketSummary.PacketCountAndSize::add)
         .orElseGet(() -> new NetworkPacketSummary.PacketCountAndSize(0L, 0L));
      this.largestSizeContributors = p_185739_.stream()
         .sorted(Comparator.comparing(Pair::getSecond, NetworkPacketSummary.PacketCountAndSize.SIZE_THEN_COUNT))
         .limit(10L)
         .toList();
   }

   public double getCountsPerSecond() {
      return (double)this.totalPacketCountAndSize.totalCount / this.recordingDuration.getSeconds();
   }

   public double getSizePerSecond() {
      return (double)this.totalPacketCountAndSize.totalSize / this.recordingDuration.getSeconds();
   }

   public long getTotalCount() {
      return this.totalPacketCountAndSize.totalCount;
   }

   public long getTotalSize() {
      return this.totalPacketCountAndSize.totalSize;
   }

   public List<Pair<NetworkPacketSummary.PacketIdentification, NetworkPacketSummary.PacketCountAndSize>> largestSizeContributors() {
      return this.largestSizeContributors;
   }

   public record PacketCountAndSize(long totalCount, long totalSize) {
      static final Comparator<NetworkPacketSummary.PacketCountAndSize> SIZE_THEN_COUNT = Comparator.comparing(
            NetworkPacketSummary.PacketCountAndSize::totalSize
         )
         .thenComparing(NetworkPacketSummary.PacketCountAndSize::totalCount)
         .reversed();

      NetworkPacketSummary.PacketCountAndSize add(NetworkPacketSummary.PacketCountAndSize p_185755_) {
         return new NetworkPacketSummary.PacketCountAndSize(this.totalCount + p_185755_.totalCount, this.totalSize + p_185755_.totalSize);
      }
   }

   public record PacketIdentification(PacketFlow direction, int protocolId, int packetId) {
      private static final Map<NetworkPacketSummary.PacketIdentification, String> PACKET_NAME_BY_ID;

      public String packetName() {
         return PACKET_NAME_BY_ID.getOrDefault(this, "unknown");
      }

      public static NetworkPacketSummary.PacketIdentification from(RecordedEvent p_185778_) {
         return new NetworkPacketSummary.PacketIdentification(
            p_185778_.getEventType().getName().equals("minecraft.PacketSent") ? PacketFlow.CLIENTBOUND : PacketFlow.SERVERBOUND,
            p_185778_.getInt("protocolId"),
            p_185778_.getInt("packetId")
         );
      }

      static {
         Builder<NetworkPacketSummary.PacketIdentification, String> $$0 = ImmutableMap.builder();

         for (ConnectionProtocol $$1 : ConnectionProtocol.values()) {
            for (PacketFlow $$2 : PacketFlow.values()) {
               Int2ObjectMap<Class<? extends Packet<?>>> $$3 = $$1.getPacketsByIds($$2);
               $$3.forEach(
                  (p_185775_, p_185776_) -> $$0.put(new NetworkPacketSummary.PacketIdentification($$2, $$1.getId(), p_185775_), p_185776_.getSimpleName())
               );
            }
         }

         PACKET_NAME_BY_ID = $$0.build();
      }
   }
}
