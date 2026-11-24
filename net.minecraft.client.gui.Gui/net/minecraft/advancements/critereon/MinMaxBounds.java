package net.minecraft.advancements.critereon;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.util.GsonHelper;

public abstract class MinMaxBounds<T extends Number> {
   public static final SimpleCommandExceptionType ERROR_EMPTY = new SimpleCommandExceptionType(Component.translatable("argument.range.empty"));
   public static final SimpleCommandExceptionType ERROR_SWAPPED = new SimpleCommandExceptionType(Component.translatable("argument.range.swapped"));
   @Nullable
   protected final T min;
   @Nullable
   protected final T max;

   protected MinMaxBounds(@Nullable T p_55303_, @Nullable T p_55304_) {
      this.min = p_55303_;
      this.max = p_55304_;
   }

   @Nullable
   public T getMin() {
      return this.min;
   }

   @Nullable
   public T getMax() {
      return this.max;
   }

   public boolean isAny() {
      return this.min == null && this.max == null;
   }

   public JsonElement serializeToJson() {
      if (this.isAny()) {
         return JsonNull.INSTANCE;
      }

      if (this.min != null && this.min.equals(this.max)) {
         return new JsonPrimitive(this.min);
      }

      JsonObject $$0 = new JsonObject();
      if (this.min != null) {
         $$0.addProperty("min", this.min);
      }

      if (this.max != null) {
         $$0.addProperty("max", this.max);
      }

      return $$0;
   }

   protected static <T extends Number, R extends MinMaxBounds<T>> R fromJson(
      @Nullable JsonElement p_55307_, R p_55308_, BiFunction<JsonElement, String, T> p_55309_, MinMaxBounds.BoundsFactory<T, R> p_55310_
   ) {
      if (p_55307_ == null || p_55307_.isJsonNull()) {
         return p_55308_;
      } else if (GsonHelper.isNumberValue(p_55307_)) {
         T $$4 = (T)p_55309_.apply(p_55307_, "value");
         return p_55310_.create($$4, $$4);
      } else {
         JsonObject $$5 = GsonHelper.convertToJsonObject(p_55307_, "value");
         T $$6 = $$5.has("min") ? p_55309_.apply($$5.get("min"), "min") : null;
         T $$7 = $$5.has("max") ? p_55309_.apply($$5.get("max"), "max") : null;
         return p_55310_.create($$6, $$7);
      }
   }

   protected static <T extends Number, R extends MinMaxBounds<T>> R fromReader(
      StringReader p_55314_,
      MinMaxBounds.BoundsFromReaderFactory<T, R> p_55315_,
      Function<String, T> p_55316_,
      Supplier<DynamicCommandExceptionType> p_55317_,
      Function<T, T> p_55318_
   ) throws CommandSyntaxException {
      if (!p_55314_.canRead()) {
         throw ERROR_EMPTY.createWithContext(p_55314_);
      }

      int $$5 = p_55314_.getCursor();

      try {
         T $$6 = (T)optionallyFormat(readNumber(p_55314_, p_55316_, p_55317_), p_55318_);
         T $$7;
         if (p_55314_.canRead(2) && p_55314_.peek() == '.' && p_55314_.peek(1) == '.') {
            p_55314_.skip();
            p_55314_.skip();
            $$7 = (T)optionallyFormat(readNumber(p_55314_, p_55316_, p_55317_), p_55318_);
            if ($$6 == null && $$7 == null) {
               throw ERROR_EMPTY.createWithContext(p_55314_);
            }
         } else {
            $$7 = $$6;
         }

         if ($$6 == null && $$7 == null) {
            throw ERROR_EMPTY.createWithContext(p_55314_);
         } else {
            return p_55315_.create(p_55314_, $$6, $$7);
         }
      } catch (CommandSyntaxException $$9) {
         p_55314_.setCursor($$5);
         throw new CommandSyntaxException($$9.getType(), $$9.getRawMessage(), $$9.getInput(), $$5);
      }
   }

   @Nullable
   private static <T extends Number> T readNumber(StringReader p_55320_, Function<String, T> p_55321_, Supplier<DynamicCommandExceptionType> p_55322_) throws CommandSyntaxException {
      int $$3 = p_55320_.getCursor();

      while (p_55320_.canRead() && isAllowedInputChat(p_55320_)) {
         p_55320_.skip();
      }

      String $$4 = p_55320_.getString().substring($$3, p_55320_.getCursor());
      if ($$4.isEmpty()) {
         return null;
      }

      try {
         return p_55321_.apply($$4);
      } catch (NumberFormatException $$5) {
         throw p_55322_.get().createWithContext(p_55320_, $$4);
      }
   }

   private static boolean isAllowedInputChat(StringReader p_55312_) {
      char $$1 = p_55312_.peek();
      if (($$1 < '0' || $$1 > '9') && $$1 != '-') {
         return $$1 != '.' ? false : !p_55312_.canRead(2) || p_55312_.peek(1) != '.';
      } else {
         return true;
      }
   }

   @Nullable
   private static <T> T optionallyFormat(@Nullable T p_55324_, Function<T, T> p_55325_) {
      return p_55324_ == null ? null : p_55325_.apply(p_55324_);
   }

   @FunctionalInterface
   protected interface BoundsFactory<T extends Number, R extends MinMaxBounds<T>> {
      R create(@Nullable T p_55330_, @Nullable T p_55331_);
   }

   @FunctionalInterface
   protected interface BoundsFromReaderFactory<T extends Number, R extends MinMaxBounds<T>> {
      R create(StringReader p_55333_, @Nullable T p_55334_, @Nullable T p_55335_) throws CommandSyntaxException;
   }

   public static class Doubles extends MinMaxBounds<Double> {
      public static final MinMaxBounds.Doubles ANY = new MinMaxBounds.Doubles(null, null);
      @Nullable
      private final Double minSq;
      @Nullable
      private final Double maxSq;

      private static MinMaxBounds.Doubles create(StringReader p_154796_, @Nullable Double p_154797_, @Nullable Double p_154798_) throws CommandSyntaxException {
         if (p_154797_ != null && p_154798_ != null && p_154797_ > p_154798_) {
            throw ERROR_SWAPPED.createWithContext(p_154796_);
         } else {
            return new MinMaxBounds.Doubles(p_154797_, p_154798_);
         }
      }

      @Nullable
      private static Double squareOpt(@Nullable Double p_154803_) {
         return p_154803_ == null ? null : p_154803_ * p_154803_;
      }

      private Doubles(@Nullable Double p_154784_, @Nullable Double p_154785_) {
         super(p_154784_, p_154785_);
         this.minSq = squareOpt(p_154784_);
         this.maxSq = squareOpt(p_154785_);
      }

      public static MinMaxBounds.Doubles exactly(double p_154787_) {
         return new MinMaxBounds.Doubles(p_154787_, p_154787_);
      }

      public static MinMaxBounds.Doubles between(double p_154789_, double p_154790_) {
         return new MinMaxBounds.Doubles(p_154789_, p_154790_);
      }

      public static MinMaxBounds.Doubles atLeast(double p_154805_) {
         return new MinMaxBounds.Doubles(p_154805_, null);
      }

      public static MinMaxBounds.Doubles atMost(double p_154809_) {
         return new MinMaxBounds.Doubles(null, p_154809_);
      }

      public boolean matches(double p_154811_) {
         return this.min != null && this.min > p_154811_ ? false : this.max == null || !(this.max < p_154811_);
      }

      public boolean matchesSqr(double p_154813_) {
         return this.minSq != null && this.minSq > p_154813_ ? false : this.maxSq == null || !(this.maxSq < p_154813_);
      }

      public static MinMaxBounds.Doubles fromJson(@Nullable JsonElement p_154792_) {
         return fromJson(p_154792_, ANY, GsonHelper::convertToDouble, MinMaxBounds.Doubles::new);
      }

      public static MinMaxBounds.Doubles fromReader(StringReader p_154794_) throws CommandSyntaxException {
         return fromReader(p_154794_, p_154807_ -> p_154807_);
      }

      public static MinMaxBounds.Doubles fromReader(StringReader p_154800_, Function<Double, Double> p_154801_) throws CommandSyntaxException {
         return fromReader(
            p_154800_, MinMaxBounds.Doubles::create, Double::parseDouble, CommandSyntaxException.BUILT_IN_EXCEPTIONS::readerInvalidDouble, p_154801_
         );
      }
   }

   public static class Ints extends MinMaxBounds<Integer> {
      public static final MinMaxBounds.Ints ANY = new MinMaxBounds.Ints(null, null);
      @Nullable
      private final Long minSq;
      @Nullable
      private final Long maxSq;

      private static MinMaxBounds.Ints create(StringReader p_55378_, @Nullable Integer p_55379_, @Nullable Integer p_55380_) throws CommandSyntaxException {
         if (p_55379_ != null && p_55380_ != null && p_55379_ > p_55380_) {
            throw ERROR_SWAPPED.createWithContext(p_55378_);
         } else {
            return new MinMaxBounds.Ints(p_55379_, p_55380_);
         }
      }

      @Nullable
      private static Long squareOpt(@Nullable Integer p_55385_) {
         return p_55385_ == null ? null : p_55385_.longValue() * p_55385_.longValue();
      }

      private Ints(@Nullable Integer p_55369_, @Nullable Integer p_55370_) {
         super(p_55369_, p_55370_);
         this.minSq = squareOpt(p_55369_);
         this.maxSq = squareOpt(p_55370_);
      }

      public static MinMaxBounds.Ints exactly(int p_55372_) {
         return new MinMaxBounds.Ints(p_55372_, p_55372_);
      }

      public static MinMaxBounds.Ints between(int p_154815_, int p_154816_) {
         return new MinMaxBounds.Ints(p_154815_, p_154816_);
      }

      public static MinMaxBounds.Ints atLeast(int p_55387_) {
         return new MinMaxBounds.Ints(p_55387_, null);
      }

      public static MinMaxBounds.Ints atMost(int p_154820_) {
         return new MinMaxBounds.Ints(null, p_154820_);
      }

      public boolean matches(int p_55391_) {
         return this.min != null && this.min > p_55391_ ? false : this.max == null || this.max >= p_55391_;
      }

      public boolean matchesSqr(long p_154818_) {
         return this.minSq != null && this.minSq > p_154818_ ? false : this.maxSq == null || this.maxSq >= p_154818_;
      }

      public static MinMaxBounds.Ints fromJson(@Nullable JsonElement p_55374_) {
         return fromJson(p_55374_, ANY, GsonHelper::convertToInt, MinMaxBounds.Ints::new);
      }

      public static MinMaxBounds.Ints fromReader(StringReader p_55376_) throws CommandSyntaxException {
         return fromReader(p_55376_, p_55389_ -> p_55389_);
      }

      public static MinMaxBounds.Ints fromReader(StringReader p_55382_, Function<Integer, Integer> p_55383_) throws CommandSyntaxException {
         return fromReader(p_55382_, MinMaxBounds.Ints::create, Integer::parseInt, CommandSyntaxException.BUILT_IN_EXCEPTIONS::readerInvalidInt, p_55383_);
      }
   }
}
