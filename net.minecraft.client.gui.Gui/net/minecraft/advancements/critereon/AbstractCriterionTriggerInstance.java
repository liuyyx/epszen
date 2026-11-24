package net.minecraft.advancements.critereon;

import com.google.gson.JsonObject;
import net.minecraft.advancements.CriterionTriggerInstance;
import net.minecraft.resources.ResourceLocation;

public abstract class AbstractCriterionTriggerInstance implements CriterionTriggerInstance {
   private final ResourceLocation criterion;
   private final ContextAwarePredicate player;

   public AbstractCriterionTriggerInstance(ResourceLocation p_286357_, ContextAwarePredicate p_286466_) {
      this.criterion = p_286357_;
      this.player = p_286466_;
   }

   @Override
   public ResourceLocation getCriterion() {
      return this.criterion;
   }

   protected ContextAwarePredicate getPlayerPredicate() {
      return this.player;
   }

   @Override
   public JsonObject serializeToJson(SerializationContext p_16979_) {
      JsonObject $$1 = new JsonObject();
      $$1.add("player", this.player.toJson(p_16979_));
      return $$1;
   }

   @Override
   public String toString() {
      return "AbstractCriterionInstance{criterion=" + this.criterion + "}";
   }
}
