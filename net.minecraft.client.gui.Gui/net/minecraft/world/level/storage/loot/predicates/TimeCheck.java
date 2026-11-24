package net.minecraft.world.level.storage.loot.predicates;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.level.storage.loot.IntRange;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;

public class TimeCheck implements LootItemCondition {
   @Nullable
   final Long period;
   final IntRange value;

   TimeCheck(@Nullable Long p_165507_, IntRange p_165508_) {
      this.period = p_165507_;
      this.value = p_165508_;
   }

   @Override
   public LootItemConditionType getType() {
      return LootItemConditions.TIME_CHECK;
   }

   @Override
   public Set<LootContextParam<?>> getReferencedContextParams() {
      return this.value.getReferencedContextParams();
   }

   public boolean test(LootContext p_82033_) {
      ServerLevel $$1 = p_82033_.getLevel();
      long $$2 = $$1.getDayTime();
      if (this.period != null) {
         $$2 %= this.period;
      }

      return this.value.test(p_82033_, (int)$$2);
   }

   public static TimeCheck.Builder time(IntRange p_165510_) {
      return new TimeCheck.Builder(p_165510_);
   }

   public static class Builder implements LootItemCondition.Builder {
      @Nullable
      private Long period;
      private final IntRange value;

      public Builder(IntRange p_165515_) {
         this.value = p_165515_;
      }

      public TimeCheck.Builder setPeriod(long p_165517_) {
         this.period = p_165517_;
         return this;
      }

      public TimeCheck build() {
         return new TimeCheck(this.period, this.value);
      }
   }

   public static class Serializer implements net.minecraft.world.level.storage.loot.Serializer<TimeCheck> {
      public void serialize(JsonObject p_82046_, TimeCheck p_82047_, JsonSerializationContext p_82048_) {
         p_82046_.addProperty("period", p_82047_.period);
         p_82046_.add("value", p_82048_.serialize(p_82047_.value));
      }

      public TimeCheck deserialize(JsonObject p_82054_, JsonDeserializationContext p_82055_) {
         Long $$2 = p_82054_.has("period") ? GsonHelper.getAsLong(p_82054_, "period") : null;
         IntRange $$3 = GsonHelper.getAsObject(p_82054_, "value", p_82055_, IntRange.class);
         return new TimeCheck($$2, $$3);
      }
   }
}
