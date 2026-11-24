package net.minecraft.client.gui.screens.worldselection;

import com.mojang.datafixers.DataFixer;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenCustomHashMap;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.WorldStem;
import net.minecraft.util.Mth;
import net.minecraft.util.worldupdate.WorldUpgrader;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.WorldData;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;

@OnlyIn(Dist.CLIENT)
public class OptimizeWorldScreen extends Screen {
   private static final Logger LOGGER = LogUtils.getLogger();
   private static final Object2IntMap<ResourceKey<Level>> DIMENSION_COLORS = Util.make(new Object2IntOpenCustomHashMap(Util.identityStrategy()), p_101324_ -> {
      p_101324_.put(Level.OVERWORLD, -13408734);
      p_101324_.put(Level.NETHER, -10075085);
      p_101324_.put(Level.END, -8943531);
      p_101324_.defaultReturnValue(-2236963);
   });
   private final BooleanConsumer callback;
   private final WorldUpgrader upgrader;

   @Nullable
   public static OptimizeWorldScreen create(
      Minecraft p_101316_, BooleanConsumer p_101317_, DataFixer p_101318_, LevelStorageSource.LevelStorageAccess p_101319_, boolean p_101320_
   ) {
      try (WorldStem $$5 = p_101316_.createWorldOpenFlows().loadWorldStem(p_101319_, false)) {
         WorldData $$6 = $$5.worldData();
         RegistryAccess.Frozen $$7 = $$5.registries().compositeAccess();
         p_101319_.saveDataTag($$7, $$6);
         return new OptimizeWorldScreen(p_101317_, p_101318_, p_101319_, $$6.getLevelSettings(), p_101320_, $$7.registryOrThrow(Registries.LEVEL_STEM));
      } catch (Exception $$8) {
         LOGGER.warn("Failed to load datapacks, can't optimize world", $$8);
         return null;
      }
   }

   private OptimizeWorldScreen(
      BooleanConsumer p_251295_,
      DataFixer p_250489_,
      LevelStorageSource.LevelStorageAccess p_248781_,
      LevelSettings p_251180_,
      boolean p_250358_,
      Registry<LevelStem> p_248690_
   ) {
      super(Component.translatable("optimizeWorld.title", p_251180_.levelName()));
      this.callback = p_251295_;
      this.upgrader = new WorldUpgrader(p_248781_, p_250489_, p_248690_, p_250358_);
   }

   @Override
   protected void init() {
      super.init();
      this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, p_101322_ -> {
         this.upgrader.cancel();
         this.callback.accept(false);
      }).bounds(this.width / 2 - 100, this.height / 4 + 150, 200, 20).build());
   }

   @Override
   public void tick() {
      if (this.upgrader.isFinished()) {
         this.callback.accept(true);
      }
   }

   @Override
   public void onClose() {
      this.callback.accept(false);
   }

   @Override
   public void removed() {
      this.upgrader.cancel();
   }

   @Override
   public void render(GuiGraphics p_281829_, int p_101312_, int p_101313_, float p_101314_) {
      this.renderBackground(p_281829_);
      p_281829_.drawCenteredString(this.font, this.title, this.width / 2, 20, 16777215);
      int $$4 = this.width / 2 - 150;
      int $$5 = this.width / 2 + 150;
      int $$6 = this.height / 4 + 100;
      int $$7 = $$6 + 10;
      p_281829_.drawCenteredString(this.font, this.upgrader.getStatus(), this.width / 2, $$6 - 9 - 2, 10526880);
      if (this.upgrader.getTotalChunks() > 0) {
         p_281829_.fill($$4 - 1, $$6 - 1, $$5 + 1, $$7 + 1, -16777216);
         p_281829_.drawString(this.font, Component.translatable("optimizeWorld.info.converted", this.upgrader.getConverted()), $$4, 40, 10526880);
         p_281829_.drawString(this.font, Component.translatable("optimizeWorld.info.skipped", this.upgrader.getSkipped()), $$4, 40 + 9 + 3, 10526880);
         p_281829_.drawString(this.font, Component.translatable("optimizeWorld.info.total", this.upgrader.getTotalChunks()), $$4, 40 + (9 + 3) * 2, 10526880);
         int $$8 = 0;

         for (ResourceKey<Level> $$9 : this.upgrader.levels()) {
            int $$10 = Mth.floor(this.upgrader.dimensionProgress($$9) * ($$5 - $$4));
            p_281829_.fill($$4 + $$8, $$6, $$4 + $$8 + $$10, $$7, DIMENSION_COLORS.getInt($$9));
            $$8 += $$10;
         }

         int $$11 = this.upgrader.getConverted() + this.upgrader.getSkipped();
         p_281829_.drawCenteredString(this.font, $$11 + " / " + this.upgrader.getTotalChunks(), this.width / 2, $$6 + 2 * 9 + 2, 10526880);
         p_281829_.drawCenteredString(this.font, Mth.floor(this.upgrader.getProgress() * 100.0F) + "%", this.width / 2, $$6 + ($$7 - $$6) / 2 - 9 / 2, 10526880);
      }

      super.render(p_281829_, p_101312_, p_101313_, p_101314_);
   }
}
