package net.minecraft.advancements.critereon;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import javax.annotation.Nullable;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

public class EntityFlagsPredicate {
   public static final EntityFlagsPredicate ANY = new EntityFlagsPredicate.Builder().build();
   @Nullable
   private final Boolean isOnFire;
   @Nullable
   private final Boolean isCrouching;
   @Nullable
   private final Boolean isSprinting;
   @Nullable
   private final Boolean isSwimming;
   @Nullable
   private final Boolean isBaby;

   public EntityFlagsPredicate(
      @Nullable Boolean p_33690_, @Nullable Boolean p_33691_, @Nullable Boolean p_33692_, @Nullable Boolean p_33693_, @Nullable Boolean p_33694_
   ) {
      this.isOnFire = p_33690_;
      this.isCrouching = p_33691_;
      this.isSprinting = p_33692_;
      this.isSwimming = p_33693_;
      this.isBaby = p_33694_;
   }

   public boolean matches(Entity p_33697_) {
      if (this.isOnFire != null && p_33697_.isOnFire() != this.isOnFire) {
         return false;
      } else if (this.isCrouching != null && p_33697_.isCrouching() != this.isCrouching) {
         return false;
      } else if (this.isSprinting != null && p_33697_.isSprinting() != this.isSprinting) {
         return false;
      } else {
         return this.isSwimming != null && p_33697_.isSwimming() != this.isSwimming
            ? false
            : this.isBaby == null || !(p_33697_ instanceof LivingEntity) || ((LivingEntity)p_33697_).isBaby() == this.isBaby;
      }
   }

   @Nullable
   private static Boolean getOptionalBoolean(JsonObject p_33701_, String p_33702_) {
      return p_33701_.has(p_33702_) ? GsonHelper.getAsBoolean(p_33701_, p_33702_) : null;
   }

   public static EntityFlagsPredicate fromJson(@Nullable JsonElement p_33699_) {
      if (p_33699_ != null && !p_33699_.isJsonNull()) {
         JsonObject $$1 = GsonHelper.convertToJsonObject(p_33699_, "entity flags");
         Boolean $$2 = getOptionalBoolean($$1, "is_on_fire");
         Boolean $$3 = getOptionalBoolean($$1, "is_sneaking");
         Boolean $$4 = getOptionalBoolean($$1, "is_sprinting");
         Boolean $$5 = getOptionalBoolean($$1, "is_swimming");
         Boolean $$6 = getOptionalBoolean($$1, "is_baby");
         return new EntityFlagsPredicate($$2, $$3, $$4, $$5, $$6);
      } else {
         return ANY;
      }
   }

   private void addOptionalBoolean(JsonObject p_33704_, String p_33705_, @Nullable Boolean p_33706_) {
      if (p_33706_ != null) {
         p_33704_.addProperty(p_33705_, p_33706_);
      }
   }

   public JsonElement serializeToJson() {
      if (this == ANY) {
         return JsonNull.INSTANCE;
      }

      JsonObject $$0 = new JsonObject();
      this.addOptionalBoolean($$0, "is_on_fire", this.isOnFire);
      this.addOptionalBoolean($$0, "is_sneaking", this.isCrouching);
      this.addOptionalBoolean($$0, "is_sprinting", this.isSprinting);
      this.addOptionalBoolean($$0, "is_swimming", this.isSwimming);
      this.addOptionalBoolean($$0, "is_baby", this.isBaby);
      return $$0;
   }

   public static class Builder {
      @Nullable
      private Boolean isOnFire;
      @Nullable
      private Boolean isCrouching;
      @Nullable
      private Boolean isSprinting;
      @Nullable
      private Boolean isSwimming;
      @Nullable
      private Boolean isBaby;

      public static EntityFlagsPredicate.Builder flags() {
         return new EntityFlagsPredicate.Builder();
      }

      public EntityFlagsPredicate.Builder setOnFire(@Nullable Boolean p_33715_) {
         this.isOnFire = p_33715_;
         return this;
      }

      public EntityFlagsPredicate.Builder setCrouching(@Nullable Boolean p_150058_) {
         this.isCrouching = p_150058_;
         return this;
      }

      public EntityFlagsPredicate.Builder setSprinting(@Nullable Boolean p_150060_) {
         this.isSprinting = p_150060_;
         return this;
      }

      public EntityFlagsPredicate.Builder setSwimming(@Nullable Boolean p_150062_) {
         this.isSwimming = p_150062_;
         return this;
      }

      public EntityFlagsPredicate.Builder setIsBaby(@Nullable Boolean p_33718_) {
         this.isBaby = p_33718_;
         return this;
      }

      public EntityFlagsPredicate build() {
         return new EntityFlagsPredicate(this.isOnFire, this.isCrouching, this.isSprinting, this.isSwimming, this.isBaby);
      }
   }
}
