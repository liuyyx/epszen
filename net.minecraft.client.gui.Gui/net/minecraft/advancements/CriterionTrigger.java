package net.minecraft.advancements;

import com.google.gson.JsonObject;
import net.minecraft.advancements.critereon.DeserializationContext;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.PlayerAdvancements;

public interface CriterionTrigger<T extends CriterionTriggerInstance> {
   ResourceLocation getId();

   void addPlayerListener(PlayerAdvancements p_13674_, CriterionTrigger.Listener<T> p_13675_);

   void removePlayerListener(PlayerAdvancements p_13676_, CriterionTrigger.Listener<T> p_13677_);

   void removePlayerListeners(PlayerAdvancements p_13673_);

   T createInstance(JsonObject p_13671_, DeserializationContext p_13672_);

   class Listener<T extends CriterionTriggerInstance> {
      private final T trigger;
      private final Advancement advancement;
      private final String criterion;

      public Listener(T p_13682_, Advancement p_13683_, String p_13684_) {
         this.trigger = p_13682_;
         this.advancement = p_13683_;
         this.criterion = p_13684_;
      }

      public T getTriggerInstance() {
         return this.trigger;
      }

      public void run(PlayerAdvancements p_13687_) {
         p_13687_.award(this.advancement, this.criterion);
      }

      @Override
      public boolean equals(Object p_13689_) {
         if (this == p_13689_) {
            return true;
         }

         if (p_13689_ != null && this.getClass() == p_13689_.getClass()) {
            CriterionTrigger.Listener<?> $$1 = (CriterionTrigger.Listener<?>)p_13689_;
            if (!this.trigger.equals($$1.trigger)) {
               return false;
            } else {
               return !this.advancement.equals($$1.advancement) ? false : this.criterion.equals($$1.criterion);
            }
         } else {
            return false;
         }
      }

      @Override
      public int hashCode() {
         int $$0 = this.trigger.hashCode();
         $$0 = 31 * $$0 + this.advancement.hashCode();
         return 31 * $$0 + this.criterion.hashCode();
      }
   }
}
