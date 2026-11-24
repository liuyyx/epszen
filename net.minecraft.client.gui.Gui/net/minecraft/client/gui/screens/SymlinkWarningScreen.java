package net.minecraft.client.gui.screens;

import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class SymlinkWarningScreen extends Screen {
   private static final Component TITLE = Component.translatable("symlink_warning.title").withStyle(ChatFormatting.BOLD);
   private static final Component MESSAGE_TEXT = Component.translatable("symlink_warning.message", "https://aka.ms/MinecraftSymLinks");
   @Nullable
   private final Screen callbackScreen;
   private final GridLayout layout = new GridLayout().rowSpacing(10);

   public SymlinkWarningScreen(@Nullable Screen p_289989_) {
      super(TITLE);
      this.callbackScreen = p_289989_;
   }

   @Override
   protected void init() {
      super.init();
      this.layout.defaultCellSetting().alignHorizontallyCenter();
      GridLayout.RowHelper $$0 = this.layout.createRowHelper(1);
      $$0.addChild(new StringWidget(this.title, this.font));
      $$0.addChild(new MultiLineTextWidget(MESSAGE_TEXT, this.font).setMaxWidth(this.width - 50).setCentered(true));
      int $$1 = 120;
      GridLayout $$2 = new GridLayout().columnSpacing(5);
      GridLayout.RowHelper $$3 = $$2.createRowHelper(3);
      $$3.addChild(
         Button.builder(CommonComponents.GUI_OPEN_IN_BROWSER, p_289977_ -> Util.getPlatform().openUri("https://aka.ms/MinecraftSymLinks"))
            .size(120, 20)
            .build()
      );
      $$3.addChild(
         Button.builder(
               CommonComponents.GUI_COPY_LINK_TO_CLIPBOARD, p_289939_ -> this.minecraft.keyboardHandler.setClipboard("https://aka.ms/MinecraftSymLinks")
            )
            .size(120, 20)
            .build()
      );
      $$3.addChild(Button.builder(CommonComponents.GUI_BACK, p_289963_ -> this.onClose()).size(120, 20).build());
      $$0.addChild($$2);
      this.repositionElements();
      this.layout.visitWidgets(this::addRenderableWidget);
   }

   @Override
   protected void repositionElements() {
      this.layout.arrangeElements();
      FrameLayout.centerInRectangle(this.layout, this.getRectangle());
   }

   @Override
   public void render(GuiGraphics p_289954_, int p_289981_, int p_289931_, float p_289925_) {
      this.renderBackground(p_289954_);
      super.render(p_289954_, p_289981_, p_289931_, p_289925_);
   }

   @Override
   public Component getNarrationMessage() {
      return CommonComponents.joinForNarration(super.getNarrationMessage(), MESSAGE_TEXT);
   }

   @Override
   public void onClose() {
      this.minecraft.setScreen(this.callbackScreen);
   }
}
