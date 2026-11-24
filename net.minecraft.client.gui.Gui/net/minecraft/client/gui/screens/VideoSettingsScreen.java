package net.minecraft.client.gui.screens;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.renderer.GpuWarnlistManager;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class VideoSettingsScreen extends OptionsSubScreen {
   private static final Component FABULOUS = Component.translatable("options.graphics.fabulous").withStyle(ChatFormatting.ITALIC);
   private static final Component WARNING_MESSAGE = Component.translatable("options.graphics.warning.message", FABULOUS, FABULOUS);
   private static final Component WARNING_TITLE = Component.translatable("options.graphics.warning.title").withStyle(ChatFormatting.RED);
   private static final Component BUTTON_ACCEPT = Component.translatable("options.graphics.warning.accept");
   private static final Component BUTTON_CANCEL = Component.translatable("options.graphics.warning.cancel");
   private OptionsList list;
   private final GpuWarnlistManager gpuWarnlistManager;
   private final int oldMipmaps;

   private static OptionInstance<?>[] options(Options p_232812_) {
      return new OptionInstance[]{
         p_232812_.graphicsMode(),
         p_232812_.renderDistance(),
         p_232812_.prioritizeChunkUpdates(),
         p_232812_.simulationDistance(),
         p_232812_.ambientOcclusion(),
         p_232812_.framerateLimit(),
         p_232812_.enableVsync(),
         p_232812_.bobView(),
         p_232812_.guiScale(),
         p_232812_.attackIndicator(),
         p_232812_.gamma(),
         p_232812_.cloudStatus(),
         p_232812_.fullscreen(),
         p_232812_.particles(),
         p_232812_.mipmapLevels(),
         p_232812_.entityShadows(),
         p_232812_.screenEffectScale(),
         p_232812_.entityDistanceScaling(),
         p_232812_.fovEffectScale(),
         p_232812_.showAutosaveIndicator(),
         p_232812_.glintSpeed(),
         p_232812_.glintStrength()
      };
   }

   public VideoSettingsScreen(Screen p_96806_, Options p_96807_) {
      super(p_96806_, p_96807_, Component.translatable("options.videoTitle"));
      this.gpuWarnlistManager = p_96806_.minecraft.getGpuWarnlistManager();
      this.gpuWarnlistManager.resetWarnings();
      if (p_96807_.graphicsMode().get() == GraphicsStatus.FABULOUS) {
         this.gpuWarnlistManager.dismissWarning();
      }

      this.oldMipmaps = p_96807_.mipmapLevels().get();
   }

   @Override
   protected void init() {
      this.list = new OptionsList(this.minecraft, this.width, this.height, 32, this.height - 32, 25);
      int $$0 = -1;
      Window $$1 = this.minecraft.getWindow();
      Monitor $$2 = $$1.findBestMonitor();
      int $$3;
      if ($$2 == null) {
         $$3 = -1;
      } else {
         Optional<VideoMode> $$4 = $$1.getPreferredFullscreenVideoMode();
         $$3 = $$4.map($$2::getVideoModeIndex).orElse(-1);
      }

      OptionInstance<Integer> $$6 = new OptionInstance<>(
         "options.fullscreen.resolution",
         OptionInstance.noTooltip(),
         (p_232806_, p_232807_) -> {
            if ($$2 == null) {
               return Component.translatable("options.fullscreen.unavailable");
            } else {
               return p_232807_ == -1
                  ? Options.genericValueLabel(p_232806_, Component.translatable("options.fullscreen.current"))
                  : Options.genericValueLabel(p_232806_, Component.literal($$2.getMode(p_232807_).toString()));
            }
         },
         new OptionInstance.IntRange(-1, $$2 != null ? $$2.getModeCount() - 1 : -1),
         $$3,
         p_232803_ -> {
            if ($$2 != null) {
               $$1.setPreferredFullscreenVideoMode(p_232803_ == -1 ? Optional.empty() : Optional.of($$2.getMode(p_232803_)));
            }
         }
      );
      this.list.addBig($$6);
      this.list.addBig(this.options.biomeBlendRadius());
      this.list.addSmall(options(this.options));
      this.addWidget(this.list);
      this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, p_280842_ -> {
         this.minecraft.options.save();
         $$1.changeFullscreenVideoMode();
         this.minecraft.setScreen(this.lastScreen);
      }).bounds(this.width / 2 - 100, this.height - 27, 200, 20).build());
   }

   @Override
   public void removed() {
      if (this.options.mipmapLevels().get() != this.oldMipmaps) {
         this.minecraft.updateMaxMipLevel(this.options.mipmapLevels().get());
         this.minecraft.delayTextureReload();
      }

      super.removed();
   }

   @Override
   public boolean mouseClicked(double p_96809_, double p_96810_, int p_96811_) {
      int $$3 = this.options.guiScale().get();
      if (super.mouseClicked(p_96809_, p_96810_, p_96811_)) {
         if (this.options.guiScale().get() != $$3) {
            this.minecraft.resizeDisplay();
         }

         if (this.gpuWarnlistManager.isShowingWarning()) {
            List<Component> $$4 = Lists.newArrayList(new Component[]{WARNING_MESSAGE, CommonComponents.NEW_LINE});
            String $$5 = this.gpuWarnlistManager.getRendererWarnings();
            if ($$5 != null) {
               $$4.add(CommonComponents.NEW_LINE);
               $$4.add(Component.translatable("options.graphics.warning.renderer", $$5).withStyle(ChatFormatting.GRAY));
            }

            String $$6 = this.gpuWarnlistManager.getVendorWarnings();
            if ($$6 != null) {
               $$4.add(CommonComponents.NEW_LINE);
               $$4.add(Component.translatable("options.graphics.warning.vendor", $$6).withStyle(ChatFormatting.GRAY));
            }

            String $$7 = this.gpuWarnlistManager.getVersionWarnings();
            if ($$7 != null) {
               $$4.add(CommonComponents.NEW_LINE);
               $$4.add(Component.translatable("options.graphics.warning.version", $$7).withStyle(ChatFormatting.GRAY));
            }

            this.minecraft.setScreen(new PopupScreen(WARNING_TITLE, $$4, ImmutableList.of(new PopupScreen.ButtonOption(BUTTON_ACCEPT, p_280839_ -> {
               this.options.graphicsMode().set(GraphicsStatus.FABULOUS);
               Minecraft.getInstance().levelRenderer.allChanged();
               this.gpuWarnlistManager.dismissWarning();
               this.minecraft.setScreen(this);
            }), new PopupScreen.ButtonOption(BUTTON_CANCEL, p_280840_ -> {
               this.gpuWarnlistManager.dismissWarningAndSkipFabulous();
               this.minecraft.setScreen(this);
            }))));
         }

         return true;
      } else {
         return false;
      }
   }

   @Override
   public boolean mouseScrolled(double p_278332_, double p_278334_, double p_278285_) {
      if (Screen.hasControlDown()) {
         OptionInstance<Integer> $$3 = this.options.guiScale();
         int $$4 = $$3.get() + (int)Math.signum(p_278285_);
         if ($$4 != 0) {
            $$3.set($$4);
            if ($$3.get() == $$4) {
               this.minecraft.resizeDisplay();
               return true;
            }
         }

         return false;
      } else {
         return super.mouseScrolled(p_278332_, p_278334_, p_278285_);
      }
   }

   @Override
   public void render(GuiGraphics p_282311_, int p_283219_, int p_282352_, float p_283266_) {
      this.basicListRender(p_282311_, this.list, p_283219_, p_282352_, p_283266_);
   }
}
