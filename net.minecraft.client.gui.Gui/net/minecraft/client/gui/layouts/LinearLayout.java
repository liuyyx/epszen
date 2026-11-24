package net.minecraft.client.gui.layouts;

import com.mojang.math.Divisor;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class LinearLayout extends AbstractLayout {
   private final LinearLayout.Orientation orientation;
   private final List<LinearLayout.ChildContainer> children = new ArrayList<>();
   private final LayoutSettings defaultChildLayoutSettings = LayoutSettings.defaults();

   public LinearLayout(int p_265093_, int p_265502_, LinearLayout.Orientation p_265112_) {
      this(0, 0, p_265093_, p_265502_, p_265112_);
   }

   public LinearLayout(int p_265489_, int p_265500_, int p_265233_, int p_265301_, LinearLayout.Orientation p_265341_) {
      super(p_265489_, p_265500_, p_265233_, p_265301_);
      this.orientation = p_265341_;
   }

   @Override
   public void arrangeElements() {
      super.arrangeElements();
      if (!this.children.isEmpty()) {
         int $$0 = 0;
         int $$1 = this.orientation.getSecondaryLength(this);

         for (LinearLayout.ChildContainer $$2 : this.children) {
            $$0 += this.orientation.getPrimaryLength($$2);
            $$1 = Math.max($$1, this.orientation.getSecondaryLength($$2));
         }

         int $$3 = this.orientation.getPrimaryLength(this) - $$0;
         int $$4 = this.orientation.getPrimaryPosition(this);
         Iterator<LinearLayout.ChildContainer> $$5 = this.children.iterator();
         LinearLayout.ChildContainer $$6 = $$5.next();
         this.orientation.setPrimaryPosition($$6, $$4);
         $$4 += this.orientation.getPrimaryLength($$6);
         if (this.children.size() >= 2) {
            Divisor $$7 = new Divisor($$3, this.children.size() - 1);

            while ($$7.hasNext()) {
               $$4 += $$7.nextInt();
               LinearLayout.ChildContainer $$8 = $$5.next();
               this.orientation.setPrimaryPosition($$8, $$4);
               $$4 += this.orientation.getPrimaryLength($$8);
            }
         }

         int $$9 = this.orientation.getSecondaryPosition(this);

         for (LinearLayout.ChildContainer $$10 : this.children) {
            this.orientation.setSecondaryPosition($$10, $$9, $$1);
         }

         switch (this.orientation) {
            case HORIZONTAL:
               this.height = $$1;
               break;
            case VERTICAL:
               this.width = $$1;
         }
      }
   }

   @Override
   public void visitChildren(Consumer<LayoutElement> p_265508_) {
      this.children.forEach(p_265178_ -> p_265508_.accept(p_265178_.child));
   }

   public LayoutSettings newChildLayoutSettings() {
      return this.defaultChildLayoutSettings.copy();
   }

   public LayoutSettings defaultChildLayoutSetting() {
      return this.defaultChildLayoutSettings;
   }

   public <T extends LayoutElement> T addChild(T p_265140_) {
      return this.addChild(p_265140_, this.newChildLayoutSettings());
   }

   public <T extends LayoutElement> T addChild(T p_265475_, LayoutSettings p_265684_) {
      this.children.add(new LinearLayout.ChildContainer(p_265475_, p_265684_));
      return p_265475_;
   }

   @OnlyIn(Dist.CLIENT)
   static class ChildContainer extends AbstractLayout.AbstractChildWrapper {
      protected ChildContainer(LayoutElement p_265706_, LayoutSettings p_265131_) {
         super(p_265706_, p_265131_);
      }
   }

   @OnlyIn(Dist.CLIENT)
   public enum Orientation {
      HORIZONTAL,
      VERTICAL;

      int getPrimaryLength(LayoutElement p_265322_) {
         return switch (this) {
            case HORIZONTAL -> p_265322_.getWidth();
            case VERTICAL -> p_265322_.getHeight();
         };
      }

      int getPrimaryLength(LinearLayout.ChildContainer p_265173_) {
         return switch (this) {
            case HORIZONTAL -> p_265173_.getWidth();
            case VERTICAL -> p_265173_.getHeight();
         };
      }

      int getSecondaryLength(LayoutElement p_265570_) {
         return switch (this) {
            case HORIZONTAL -> p_265570_.getHeight();
            case VERTICAL -> p_265570_.getWidth();
         };
      }

      int getSecondaryLength(LinearLayout.ChildContainer p_265345_) {
         return switch (this) {
            case HORIZONTAL -> p_265345_.getHeight();
            case VERTICAL -> p_265345_.getWidth();
         };
      }

      void setPrimaryPosition(LinearLayout.ChildContainer p_265660_, int p_265194_) {
         switch (this) {
            case HORIZONTAL:
               p_265660_.setX(p_265194_, p_265660_.getWidth());
               break;
            case VERTICAL:
               p_265660_.setY(p_265194_, p_265660_.getHeight());
         }
      }

      void setSecondaryPosition(LinearLayout.ChildContainer p_265536_, int p_265313_, int p_265295_) {
         switch (this) {
            case HORIZONTAL:
               p_265536_.setY(p_265313_, p_265295_);
               break;
            case VERTICAL:
               p_265536_.setX(p_265313_, p_265295_);
         }
      }

      int getPrimaryPosition(LayoutElement p_265209_) {
         return switch (this) {
            case HORIZONTAL -> p_265209_.getX();
            case VERTICAL -> p_265209_.getY();
         };
      }

      int getSecondaryPosition(LayoutElement p_265676_) {
         return switch (this) {
            case HORIZONTAL -> p_265676_.getY();
            case VERTICAL -> p_265676_.getX();
         };
      }
   }
}
