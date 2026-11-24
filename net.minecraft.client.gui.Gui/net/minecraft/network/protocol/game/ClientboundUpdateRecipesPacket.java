package net.minecraft.network.protocol.game;

import com.google.common.collect.Lists;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;

public class ClientboundUpdateRecipesPacket implements Packet<ClientGamePacketListener> {
   private final List<Recipe<?>> recipes;

   public ClientboundUpdateRecipesPacket(Collection<Recipe<?>> p_133632_) {
      this.recipes = Lists.newArrayList(p_133632_);
   }

   public ClientboundUpdateRecipesPacket(FriendlyByteBuf p_179468_) {
      this.recipes = p_179468_.readList(ClientboundUpdateRecipesPacket::fromNetwork);
   }

   @Override
   public void write(FriendlyByteBuf p_133646_) {
      p_133646_.writeCollection(this.recipes, ClientboundUpdateRecipesPacket::toNetwork);
   }

   public void handle(ClientGamePacketListener p_133641_) {
      p_133641_.handleUpdateRecipes(this);
   }

   public List<Recipe<?>> getRecipes() {
      return this.recipes;
   }

   public static Recipe<?> fromNetwork(FriendlyByteBuf p_133648_) {
      ResourceLocation $$1 = p_133648_.readResourceLocation();
      ResourceLocation $$2 = p_133648_.readResourceLocation();
      return BuiltInRegistries.RECIPE_SERIALIZER
         .getOptional($$1)
         .orElseThrow(() -> new IllegalArgumentException("Unknown recipe serializer " + $$1))
         .fromNetwork($$2, p_133648_);
   }

   public static <T extends Recipe<?>> void toNetwork(FriendlyByteBuf p_179470_, T p_179471_) {
      p_179470_.writeResourceLocation(BuiltInRegistries.RECIPE_SERIALIZER.getKey(p_179471_.getSerializer()));
      p_179470_.writeResourceLocation(p_179471_.getId());
      ((RecipeSerializer<T>)p_179471_.getSerializer()).toNetwork(p_179470_, p_179471_);
   }
}
