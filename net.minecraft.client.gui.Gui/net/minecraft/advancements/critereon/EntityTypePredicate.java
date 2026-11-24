package net.minecraft.advancements.critereon;

import com.google.common.base.Joiner;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.entity.EntityType;

public abstract class EntityTypePredicate {
   public static final EntityTypePredicate ANY = new EntityTypePredicate() {
      @Override
      public boolean matches(EntityType<?> p_37652_) {
         return true;
      }

      @Override
      public JsonElement serializeToJson() {
         return JsonNull.INSTANCE;
      }
   };
   private static final Joiner COMMA_JOINER = Joiner.on(", ");

   public abstract boolean matches(EntityType<?> p_37642_);

   public abstract JsonElement serializeToJson();

   public static EntityTypePredicate fromJson(@Nullable JsonElement p_37644_) {
      if (p_37644_ != null && !p_37644_.isJsonNull()) {
         String $$1 = GsonHelper.convertToString(p_37644_, "type");
         if ($$1.startsWith("#")) {
            ResourceLocation $$2 = new ResourceLocation($$1.substring(1));
            return new EntityTypePredicate.TagPredicate(TagKey.create(Registries.ENTITY_TYPE, $$2));
         } else {
            ResourceLocation $$3 = new ResourceLocation($$1);
            EntityType<?> $$4 = BuiltInRegistries.ENTITY_TYPE
               .getOptional($$3)
               .orElseThrow(
                  () -> new JsonSyntaxException(
                     "Unknown entity type '" + $$3 + "', valid types are: " + COMMA_JOINER.join(BuiltInRegistries.ENTITY_TYPE.keySet())
                  )
               );
            return new EntityTypePredicate.TypePredicate($$4);
         }
      } else {
         return ANY;
      }
   }

   public static EntityTypePredicate of(EntityType<?> p_37648_) {
      return new EntityTypePredicate.TypePredicate(p_37648_);
   }

   public static EntityTypePredicate of(TagKey<EntityType<?>> p_204082_) {
      return new EntityTypePredicate.TagPredicate(p_204082_);
   }

   static class TagPredicate extends EntityTypePredicate {
      private final TagKey<EntityType<?>> tag;

      public TagPredicate(TagKey<EntityType<?>> p_204084_) {
         this.tag = p_204084_;
      }

      @Override
      public boolean matches(EntityType<?> p_37658_) {
         return p_37658_.is(this.tag);
      }

      @Override
      public JsonElement serializeToJson() {
         return new JsonPrimitive("#" + this.tag.location());
      }
   }

   static class TypePredicate extends EntityTypePredicate {
      private final EntityType<?> type;

      public TypePredicate(EntityType<?> p_37661_) {
         this.type = p_37661_;
      }

      @Override
      public boolean matches(EntityType<?> p_37664_) {
         return this.type == p_37664_;
      }

      @Override
      public JsonElement serializeToJson() {
         return new JsonPrimitive(BuiltInRegistries.ENTITY_TYPE.getKey(this.type).toString());
      }
   }
}
