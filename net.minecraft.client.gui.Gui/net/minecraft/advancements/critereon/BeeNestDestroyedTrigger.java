package net.minecraft.advancements.critereon;

import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public class BeeNestDestroyedTrigger extends SimpleCriterionTrigger<BeeNestDestroyedTrigger.TriggerInstance> {
   static final ResourceLocation ID = new ResourceLocation("bee_nest_destroyed");

   @Override
   public ResourceLocation getId() {
      return ID;
   }

   public BeeNestDestroyedTrigger.TriggerInstance createInstance(JsonObject p_286717_, ContextAwarePredicate p_286621_, DeserializationContext p_286840_) {
      Block $$3 = deserializeBlock(p_286717_);
      ItemPredicate $$4 = ItemPredicate.fromJson(p_286717_.get("item"));
      MinMaxBounds.Ints $$5 = MinMaxBounds.Ints.fromJson(p_286717_.get("num_bees_inside"));
      return new BeeNestDestroyedTrigger.TriggerInstance(p_286621_, $$3, $$4, $$5);
   }

   @Nullable
   private static Block deserializeBlock(JsonObject p_17488_) {
      if (p_17488_.has("block")) {
         ResourceLocation $$1 = new ResourceLocation(GsonHelper.getAsString(p_17488_, "block"));
         return BuiltInRegistries.BLOCK.getOptional($$1).orElseThrow(() -> new JsonSyntaxException("Unknown block type '" + $$1 + "'"));
      } else {
         return null;
      }
   }

   public void trigger(ServerPlayer p_146652_, BlockState p_146653_, ItemStack p_146654_, int p_146655_) {
      this.trigger(p_146652_, p_146660_ -> p_146660_.matches(p_146653_, p_146654_, p_146655_));
   }

   public static class TriggerInstance extends AbstractCriterionTriggerInstance {
      @Nullable
      private final Block block;
      private final ItemPredicate item;
      private final MinMaxBounds.Ints numBees;

      public TriggerInstance(ContextAwarePredicate p_286609_, @Nullable Block p_286264_, ItemPredicate p_286572_, MinMaxBounds.Ints p_286574_) {
         super(BeeNestDestroyedTrigger.ID, p_286609_);
         this.block = p_286264_;
         this.item = p_286572_;
         this.numBees = p_286574_;
      }

      public static BeeNestDestroyedTrigger.TriggerInstance destroyedBeeNest(Block p_17513_, ItemPredicate.Builder p_17514_, MinMaxBounds.Ints p_17515_) {
         return new BeeNestDestroyedTrigger.TriggerInstance(ContextAwarePredicate.ANY, p_17513_, p_17514_.build(), p_17515_);
      }

      public boolean matches(BlockState p_146662_, ItemStack p_146663_, int p_146664_) {
         if (this.block != null && !p_146662_.is(this.block)) {
            return false;
         } else {
            return !this.item.matches(p_146663_) ? false : this.numBees.matches(p_146664_);
         }
      }

      @Override
      public JsonObject serializeToJson(SerializationContext p_17517_) {
         JsonObject $$1 = super.serializeToJson(p_17517_);
         if (this.block != null) {
            $$1.addProperty("block", BuiltInRegistries.BLOCK.getKey(this.block).toString());
         }

         $$1.add("item", this.item.serializeToJson());
         $$1.add("num_bees_inside", this.numBees.serializeToJson());
         return $$1;
      }
   }
}
