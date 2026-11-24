package net.minecraft.core;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import com.mojang.util.UUIDTypeAdapter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.Util;

public final class UUIDUtil {
   public static final Codec<UUID> CODEC = Codec.INT_STREAM
      .comapFlatMap(p_235884_ -> Util.fixedSize(p_235884_, 4).map(UUIDUtil::uuidFromIntArray), p_235888_ -> Arrays.stream(uuidToIntArray(p_235888_)));
   public static final Codec<UUID> STRING_CODEC = Codec.STRING.comapFlatMap(p_274732_ -> {
      try {
         return DataResult.success(UUID.fromString(p_274732_), Lifecycle.stable());
      } catch (IllegalArgumentException $$1) {
         return DataResult.error(() -> "Invalid UUID " + p_274732_ + ": " + $$1.getMessage());
      }
   }, UUID::toString);
   public static Codec<UUID> AUTHLIB_CODEC = Codec.either(CODEC, Codec.STRING.comapFlatMap(p_274735_ -> {
      try {
         return DataResult.success(UUIDTypeAdapter.fromString(p_274735_), Lifecycle.stable());
      } catch (IllegalArgumentException $$1) {
         return DataResult.error(() -> "Invalid UUID " + p_274735_ + ": " + $$1.getMessage());
      }
   }, UUIDTypeAdapter::fromUUID)).xmap(p_253364_ -> (UUID)p_253364_.map(p_253362_ -> p_253362_, p_253361_ -> p_253361_), Either::right);
   public static final int UUID_BYTES = 16;
   private static final String UUID_PREFIX_OFFLINE_PLAYER = "OfflinePlayer:";

   private UUIDUtil() {
   }

   public static UUID uuidFromIntArray(int[] p_235886_) {
      return new UUID((long)p_235886_[0] << 32 | p_235886_[1] & 4294967295L, (long)p_235886_[2] << 32 | p_235886_[3] & 4294967295L);
   }

   public static int[] uuidToIntArray(UUID p_235882_) {
      long $$1 = p_235882_.getMostSignificantBits();
      long $$2 = p_235882_.getLeastSignificantBits();
      return leastMostToIntArray($$1, $$2);
   }

   private static int[] leastMostToIntArray(long p_235873_, long p_235874_) {
      return new int[]{(int)(p_235873_ >> 32), (int)p_235873_, (int)(p_235874_ >> 32), (int)p_235874_};
   }

   public static byte[] uuidToByteArray(UUID p_241285_) {
      byte[] $$1 = new byte[16];
      ByteBuffer.wrap($$1).order(ByteOrder.BIG_ENDIAN).putLong(p_241285_.getMostSignificantBits()).putLong(p_241285_.getLeastSignificantBits());
      return $$1;
   }

   public static UUID readUUID(Dynamic<?> p_235878_) {
      int[] $$1 = p_235878_.asIntStream().toArray();
      if ($$1.length != 4) {
         throw new IllegalArgumentException("Could not read UUID. Expected int-array of length 4, got " + $$1.length + ".");
      } else {
         return uuidFromIntArray($$1);
      }
   }

   public static UUID getOrCreatePlayerUUID(GameProfile p_235876_) {
      UUID $$1 = p_235876_.getId();
      if ($$1 == null) {
         $$1 = createOfflinePlayerUUID(p_235876_.getName());
      }

      return $$1;
   }

   public static UUID createOfflinePlayerUUID(String p_235880_) {
      return UUID.nameUUIDFromBytes(("OfflinePlayer:" + p_235880_).getBytes(StandardCharsets.UTF_8));
   }
}
