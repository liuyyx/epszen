package net.minecraft.client.gui.screens;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.UnmodifiableIterator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.FormattedText;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class PopupScreen extends Screen {
   private static final int BUTTON_PADDING = 20;
   private static final int BUTTON_MARGIN = 5;
   private static final int BUTTON_HEIGHT = 20;
   private final Component narrationMessage;
   private final FormattedText message;
   private final ImmutableList<PopupScreen.ButtonOption> buttonOptions;
   private MultiLineLabel messageLines = MultiLineLabel.EMPTY;
   private int contentTop;
   private int buttonWidth;

   protected PopupScreen(Component p_96345_, List<Component> p_96346_, ImmutableList<PopupScreen.ButtonOption> p_96347_) {
      super(p_96345_);
      this.message = FormattedText.composite(p_96346_);
      this.narrationMessage = CommonComponents.joinForNarration(p_96345_, ComponentUtils.formatList(p_96346_, CommonComponents.EMPTY));
      this.buttonOptions = p_96347_;
   }

   @Override
   public Component getNarrationMessage() {
      return this.narrationMessage;
   }

   @Override
   public void init() {
      UnmodifiableIterator $$1 = this.buttonOptions.iterator();

      while ($$1.hasNext()) {
         PopupScreen.ButtonOption $$0 = (PopupScreen.ButtonOption)$$1.next();
         this.buttonWidth = Math.max(this.buttonWidth, 20 + this.font.width($$0.message) + 20);
      }

      int $$1x = 5 + this.buttonWidth + 5;
      int $$2 = $$1x * this.buttonOptions.size();
      this.messageLines = MultiLineLabel.create(this.font, this.message, $$2);
      int $$3 = this.messageLines.getLineCount() * 9;
      this.contentTop = (int)(this.height / 2.0 - $$3 / 2.0);
      int $$4 = this.contentTop + $$3 + 9 * 2;
      int $$5 = (int)(this.width / 2.0 - $$2 / 2.0);

      for (UnmodifiableIterator var6 = this.buttonOptions.iterator(); var6.hasNext(); $$5 += $$1x) {
         PopupScreen.ButtonOption $$6 = (PopupScreen.ButtonOption)var6.next();
         this.addRenderableWidget(Button.builder($$6.message, $$6.onPress).bounds($$5, $$4, this.buttonWidth, 20).build());
      }
   }

   @Override
   public void render(GuiGraphics p_283167_, int p_96350_, int p_96351_, float p_96352_) {
      this.renderDirtBackground(p_283167_);
      p_283167_.drawCenteredString(this.font, this.title, this.width / 2, this.contentTop - 9 * 2, -1);
      this.messageLines.renderCentered(p_283167_, this.width / 2, this.contentTop);
      super.render(p_283167_, p_96350_, p_96351_, p_96352_);
   }

   @Override
   public boolean shouldCloseOnEsc() {
      return false;
   }

   @OnlyIn(Dist.CLIENT)
   public static final class ButtonOption {
      final Component message;
      final Button.OnPress onPress;

      public ButtonOption(Component p_96362_, Button.OnPress p_96363_) {
         this.message = p_96362_;
         this.onPress = p_96363_;
      }
   }
}
