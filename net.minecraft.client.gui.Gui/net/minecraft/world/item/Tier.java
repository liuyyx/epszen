package net.minecraft.world.item;

import net.minecraft.tags.TagKey;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

public interface Tier {
   int getUses();

   float getSpeed();

   float getAttackDamageBonus();

   @Deprecated
   int getLevel();

   int getEnchantmentValue();

   Ingredient getRepairIngredient();

   @Nullable
   default TagKey<Block> getTag() {
      return null;
   }
}
