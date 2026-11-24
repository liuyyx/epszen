package net.minecraft.client.gui.components;

import com.google.common.collect.Lists;
import java.util.Iterator;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class SubtitleOverlay implements SoundEventListener {
   private static final long DISPLAY_TIME = 3000L;
   private final Minecraft minecraft;
   private final List<SubtitleOverlay.Subtitle> subtitles = Lists.newArrayList();
   private boolean isListening;

   public SubtitleOverlay(Minecraft p_94641_) {
      this.minecraft = p_94641_;
   }

   public void render(GuiGraphics p_282562_) {
      if (!this.isListening && this.minecraft.options.showSubtitles().get()) {
         this.minecraft.getSoundManager().addListener(this);
         this.isListening = true;
      } else if (this.isListening && !this.minecraft.options.showSubtitles().get()) {
         this.minecraft.getSoundManager().removeListener(this);
         this.isListening = false;
      }

      if (this.isListening && !this.subtitles.isEmpty()) {
         Vec3 $$1 = new Vec3(this.minecraft.player.getX(), this.minecraft.player.getEyeY(), this.minecraft.player.getZ());
         Vec3 $$2 = new Vec3(0.0, 0.0, -1.0)
            .xRot(-this.minecraft.player.getXRot() * (float) (Math.PI / 180.0))
            .yRot(-this.minecraft.player.getYRot() * (float) (Math.PI / 180.0));
         Vec3 $$3 = new Vec3(0.0, 1.0, 0.0)
            .xRot(-this.minecraft.player.getXRot() * (float) (Math.PI / 180.0))
            .yRot(-this.minecraft.player.getYRot() * (float) (Math.PI / 180.0));
         Vec3 $$4 = $$2.cross($$3);
         int $$5 = 0;
         int $$6 = 0;
         double $$7 = this.minecraft.options.notificationDisplayTime().get();
         Iterator<SubtitleOverlay.Subtitle> $$8 = this.subtitles.iterator();

         while ($$8.hasNext()) {
            SubtitleOverlay.Subtitle $$9 = $$8.next();
            if ($$9.getTime() + 3000.0 * $$7 <= Util.getMillis()) {
               $$8.remove();
            } else {
               $$6 = Math.max($$6, this.minecraft.font.width($$9.getText()));
            }
         }

         $$6 += this.minecraft.font.width("<") + this.minecraft.font.width(" ") + this.minecraft.font.width(">") + this.minecraft.font.width(" ");

         for (SubtitleOverlay.Subtitle $$10 : this.subtitles) {
            int $$11 = 255;
            Component $$12 = $$10.getText();
            Vec3 $$13 = $$10.getLocation().subtract($$1).normalize();
            double $$14 = -$$4.dot($$13);
            double $$15 = -$$2.dot($$13);
            boolean $$16 = $$15 > 0.5;
            int $$17 = $$6 / 2;
            int $$18 = 9;
            int $$19 = $$18 / 2;
            float $$20 = 1.0F;
            int $$21 = this.minecraft.font.width($$12);
            int $$22 = Mth.floor(Mth.clampedLerp(255.0F, 75.0F, (float)(Util.getMillis() - $$10.getTime()) / (float)(3000.0 * $$7)));
            int $$23 = $$22 << 16 | $$22 << 8 | $$22;
            p_282562_.pose().pushPose();
            p_282562_.pose().translate(p_282562_.guiWidth() - $$17 * 1.0F - 2.0F, p_282562_.guiHeight() - 35 - $$5 * ($$18 + 1) * 1.0F, 0.0F);
            p_282562_.pose().scale(1.0F, 1.0F, 1.0F);
            p_282562_.fill(-$$17 - 1, -$$19 - 1, $$17 + 1, $$19 + 1, this.minecraft.options.getBackgroundColor(0.8F));
            int $$24 = $$23 + -16777216;
            if (!$$16) {
               if ($$14 > 0.0) {
                  p_282562_.drawString(this.minecraft.font, ">", $$17 - this.minecraft.font.width(">"), -$$19, $$24);
               } else if ($$14 < 0.0) {
                  p_282562_.drawString(this.minecraft.font, "<", -$$17, -$$19, $$24);
               }
            }

            p_282562_.drawString(this.minecraft.font, $$12, -$$21 / 2, -$$19, $$24);
            p_282562_.pose().popPose();
            $$5++;
         }
      }
   }

   @Override
   public void onPlaySound(SoundInstance p_94645_, WeighedSoundEvents p_94646_) {
      if (p_94646_.getSubtitle() != null) {
         Component $$2 = p_94646_.getSubtitle();
         if (!this.subtitles.isEmpty()) {
            for (SubtitleOverlay.Subtitle $$3 : this.subtitles) {
               if ($$3.getText().equals($$2)) {
                  $$3.refresh(new Vec3(p_94645_.getX(), p_94645_.getY(), p_94645_.getZ()));
                  return;
               }
            }
         }

         this.subtitles.add(new SubtitleOverlay.Subtitle($$2, new Vec3(p_94645_.getX(), p_94645_.getY(), p_94645_.getZ())));
      }
   }

   @OnlyIn(Dist.CLIENT)
   public static class Subtitle {
      private final Component text;
      private long time;
      private Vec3 location;

      public Subtitle(Component p_169072_, Vec3 p_169073_) {
         this.text = p_169072_;
         this.location = p_169073_;
         this.time = Util.getMillis();
      }

      public Component getText() {
         return this.text;
      }

      public long getTime() {
         return this.time;
      }

      public Vec3 getLocation() {
         return this.location;
      }

      public void refresh(Vec3 p_94657_) {
         this.location = p_94657_;
         this.time = Util.getMillis();
      }
   }
}
