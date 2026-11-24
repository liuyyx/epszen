package net.minecraftforge.network.simple;

import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectArrayMap;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.HandshakeHandler;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkInstance;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.MarkerManager;

public class IndexedMessageCodec {
   private static final Logger LOGGER = LogManager.getLogger();
   private static final Marker SIMPLENET = MarkerManager.getMarker("SIMPLENET");
   private final Short2ObjectArrayMap<IndexedMessageCodec.MessageHandler<?>> indicies = new Short2ObjectArrayMap();
   private final Object2ObjectArrayMap<Class<?>, IndexedMessageCodec.MessageHandler<?>> types = new Object2ObjectArrayMap();
   private final NetworkInstance networkInstance;

   public IndexedMessageCodec() {
      this(null);
   }

   public IndexedMessageCodec(NetworkInstance instance) {
      this.networkInstance = instance;
   }

   public <MSG> IndexedMessageCodec.MessageHandler<MSG> findMessageType(MSG msgToReply) {
      return (IndexedMessageCodec.MessageHandler<MSG>)this.types.get(msgToReply.getClass());
   }

   <MSG> IndexedMessageCodec.MessageHandler<MSG> findIndex(short i) {
      return (IndexedMessageCodec.MessageHandler<MSG>)this.indicies.get(i);
   }

   private static <M> void tryDecode(
      FriendlyByteBuf payload, Supplier<NetworkEvent.Context> context, int payloadIndex, IndexedMessageCodec.MessageHandler<M> codec
   ) {
      codec.decoder.<Object>map(d -> d.apply(payload)).map(p -> {
         if (payloadIndex != Integer.MIN_VALUE) {
            codec.getLoginIndexSetter().ifPresent(f -> f.accept((M)p, payloadIndex));
         }

         return (Object)p;
      }).ifPresent(m -> codec.messageConsumer.accept((M)m, context));
   }

   private static <M> int tryEncode(FriendlyByteBuf target, M message, IndexedMessageCodec.MessageHandler<M> codec) {
      codec.encoder.ifPresent(encoder -> {
         target.writeByte(codec.index & 0xFF);
         encoder.accept(message, target);
      });
      return codec.loginIndexGetter.orElse(m -> Integer.MIN_VALUE).apply(message);
   }

   public <MSG> int build(MSG message, FriendlyByteBuf target) {
      IndexedMessageCodec.MessageHandler<MSG> messageHandler = (IndexedMessageCodec.MessageHandler<MSG>)this.types.get(message.getClass());
      if (messageHandler == null) {
         LOGGER.error(
            SIMPLENET,
            "Received invalid message {} on channel {}",
            message.getClass().getName(),
            Optional.ofNullable(this.networkInstance).map(NetworkInstance::getChannelName).map(Objects::toString).orElse("MISSING CHANNEL")
         );
         throw new IllegalArgumentException("Invalid message " + message.getClass().getName());
      } else {
         return tryEncode(target, message, messageHandler);
      }
   }

   void consume(FriendlyByteBuf payload, int payloadIndex, Supplier<NetworkEvent.Context> context) {
      if (payload != null && payload.isReadable()) {
         short discriminator = payload.readUnsignedByte();
         IndexedMessageCodec.MessageHandler<?> messageHandler = (IndexedMessageCodec.MessageHandler<?>)this.indicies.get(discriminator);
         if (messageHandler == null) {
            LOGGER.error(
               SIMPLENET,
               "Received invalid discriminator byte {} on channel {}",
               discriminator,
               Optional.ofNullable(this.networkInstance).map(NetworkInstance::getChannelName).map(Objects::toString).orElse("MISSING CHANNEL")
            );
         } else {
            NetworkHooks.validatePacketDirection(context.get().getDirection(), messageHandler.networkDirection, context.get().getNetworkManager());
            tryDecode(payload, context, payloadIndex, messageHandler);
         }
      } else {
         LOGGER.error(
            SIMPLENET,
            "Received empty payload on channel {}",
            Optional.ofNullable(this.networkInstance).map(NetworkInstance::getChannelName).map(Objects::toString).orElse("MISSING CHANNEL")
         );
         if (!HandshakeHandler.packetNeedsResponse(context.get().getNetworkManager(), payloadIndex)) {
            context.get().setPacketHandled(true);
         }
      }
   }

   <MSG> IndexedMessageCodec.MessageHandler<MSG> addCodecIndex(
      int index,
      Class<MSG> messageType,
      BiConsumer<MSG, FriendlyByteBuf> encoder,
      Function<FriendlyByteBuf, MSG> decoder,
      BiConsumer<MSG, Supplier<NetworkEvent.Context>> messageConsumer,
      Optional<NetworkDirection> networkDirection
   ) {
      return new IndexedMessageCodec.MessageHandler<>(index, messageType, encoder, decoder, messageConsumer, networkDirection);
   }

   class MessageHandler<MSG> {
      private final Optional<BiConsumer<MSG, FriendlyByteBuf>> encoder;
      private final Optional<Function<FriendlyByteBuf, MSG>> decoder;
      private final int index;
      private final BiConsumer<MSG, Supplier<NetworkEvent.Context>> messageConsumer;
      private final Class<MSG> messageType;
      private final Optional<NetworkDirection> networkDirection;
      private Optional<BiConsumer<MSG, Integer>> loginIndexSetter;
      private Optional<Function<MSG, Integer>> loginIndexGetter;

      public MessageHandler(
         int index,
         Class<MSG> messageType,
         BiConsumer<MSG, FriendlyByteBuf> encoder,
         Function<FriendlyByteBuf, MSG> decoder,
         BiConsumer<MSG, Supplier<NetworkEvent.Context>> messageConsumer,
         Optional<NetworkDirection> networkDirection
      ) {
         this.index = index;
         this.messageType = messageType;
         this.encoder = Optional.ofNullable(encoder);
         this.decoder = Optional.ofNullable(decoder);
         this.messageConsumer = messageConsumer;
         this.networkDirection = networkDirection;
         this.loginIndexGetter = Optional.empty();
         this.loginIndexSetter = Optional.empty();
         IndexedMessageCodec.this.indicies.put((short)(index & 0xFF), this);
         IndexedMessageCodec.this.types.put(messageType, this);
      }

      void setLoginIndexSetter(BiConsumer<MSG, Integer> loginIndexSetter) {
         this.loginIndexSetter = Optional.of(loginIndexSetter);
      }

      Optional<BiConsumer<MSG, Integer>> getLoginIndexSetter() {
         return this.loginIndexSetter;
      }

      void setLoginIndexGetter(Function<MSG, Integer> loginIndexGetter) {
         this.loginIndexGetter = Optional.of(loginIndexGetter);
      }

      public Optional<Function<MSG, Integer>> getLoginIndexGetter() {
         return this.loginIndexGetter;
      }

      MSG newInstance() {
         try {
            return this.messageType.newInstance();
         } catch (InstantiationException | IllegalAccessException e) {
            IndexedMessageCodec.LOGGER.error("Invalid login message", e);
            throw new RuntimeException(e);
         }
      }
   }
}
