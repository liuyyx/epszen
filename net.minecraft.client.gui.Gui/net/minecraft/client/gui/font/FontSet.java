package net.minecraft.client.gui.font;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.SpecialGlyphs;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class FontSet implements AutoCloseable {
   private static final RandomSource RANDOM = RandomSource.create();
   private static final float LARGE_FORWARD_ADVANCE = 32.0F;
   private final TextureManager textureManager;
   private final ResourceLocation name;
   private BakedGlyph missingGlyph;
   private BakedGlyph whiteGlyph;
   private final List<GlyphProvider> providers = Lists.newArrayList();
   private final CodepointMap<BakedGlyph> glyphs = new CodepointMap<>(BakedGlyph[]::new, BakedGlyph[][]::new);
   private final CodepointMap<FontSet.GlyphInfoFilter> glyphInfos = new CodepointMap<>(FontSet.GlyphInfoFilter[]::new, FontSet.GlyphInfoFilter[][]::new);
   private final Int2ObjectMap<IntList> glyphsByWidth = new Int2ObjectOpenHashMap();
   private final List<FontTexture> textures = Lists.newArrayList();

   public FontSet(TextureManager p_95062_, ResourceLocation p_95063_) {
      this.textureManager = p_95062_;
      this.name = p_95063_;
   }

   public void reload(List<GlyphProvider> p_95072_) {
      this.closeProviders();
      this.closeTextures();
      this.glyphs.clear();
      this.glyphInfos.clear();
      this.glyphsByWidth.clear();
      this.missingGlyph = SpecialGlyphs.MISSING.bake(this::stitch);
      this.whiteGlyph = SpecialGlyphs.WHITE.bake(this::stitch);
      IntSet $$1 = new IntOpenHashSet();

      for (GlyphProvider $$2 : p_95072_) {
         $$1.addAll($$2.getSupportedGlyphs());
      }

      Set<GlyphProvider> $$3 = Sets.newHashSet();
      $$1.forEach(p_232561_ -> {
         for (GlyphProvider $$3x : p_95072_) {
            GlyphInfo $$4 = $$3x.getGlyph(p_232561_);
            if ($$4 != null) {
               $$3.add($$3x);
               if ($$4 != SpecialGlyphs.MISSING) {
                  ((IntList)this.glyphsByWidth.computeIfAbsent(Mth.ceil($$4.getAdvance(false)), p_232567_ -> new IntArrayList())).add(p_232561_);
               }
               break;
            }
         }
      });
      p_95072_.stream().filter($$3::contains).forEach(this.providers::add);
   }

   @Override
   public void close() {
      this.closeProviders();
      this.closeTextures();
   }

   private void closeProviders() {
      for (GlyphProvider $$0 : this.providers) {
         $$0.close();
      }

      this.providers.clear();
   }

   private void closeTextures() {
      for (FontTexture $$0 : this.textures) {
         $$0.close();
      }

      this.textures.clear();
   }

   private static boolean hasFishyAdvance(GlyphInfo p_243323_) {
      float $$1 = p_243323_.getAdvance(false);
      if (!($$1 < 0.0F) && !($$1 > 32.0F)) {
         float $$2 = p_243323_.getAdvance(true);
         return $$2 < 0.0F || $$2 > 32.0F;
      } else {
         return true;
      }
   }

   private FontSet.GlyphInfoFilter computeGlyphInfo(int p_243321_) {
      GlyphInfo $$1 = null;

      for (GlyphProvider $$2 : this.providers) {
         GlyphInfo $$3 = $$2.getGlyph(p_243321_);
         if ($$3 != null) {
            if ($$1 == null) {
               $$1 = $$3;
            }

            if (!hasFishyAdvance($$3)) {
               return new FontSet.GlyphInfoFilter($$1, $$3);
            }
         }
      }

      return $$1 != null ? new FontSet.GlyphInfoFilter($$1, SpecialGlyphs.MISSING) : FontSet.GlyphInfoFilter.MISSING;
   }

   public GlyphInfo getGlyphInfo(int p_243235_, boolean p_243251_) {
      return this.glyphInfos.computeIfAbsent(p_243235_, this::computeGlyphInfo).select(p_243251_);
   }

   private BakedGlyph computeBakedGlyph(int p_232565_) {
      for (GlyphProvider $$1 : this.providers) {
         GlyphInfo $$2 = $$1.getGlyph(p_232565_);
         if ($$2 != null) {
            return $$2.bake(this::stitch);
         }
      }

      return this.missingGlyph;
   }

   public BakedGlyph getGlyph(int p_95079_) {
      return this.glyphs.computeIfAbsent(p_95079_, this::computeBakedGlyph);
   }

   private BakedGlyph stitch(SheetGlyphInfo p_232557_) {
      for (FontTexture $$1 : this.textures) {
         BakedGlyph $$2 = $$1.add(p_232557_);
         if ($$2 != null) {
            return $$2;
         }
      }

      ResourceLocation $$3 = this.name.withSuffix("/" + this.textures.size());
      boolean $$4 = p_232557_.isColored();
      GlyphRenderTypes $$5 = $$4 ? GlyphRenderTypes.createForColorTexture($$3) : GlyphRenderTypes.createForIntensityTexture($$3);
      FontTexture $$6 = new FontTexture($$5, $$4);
      this.textures.add($$6);
      this.textureManager.register($$3, $$6);
      BakedGlyph $$7 = $$6.add(p_232557_);
      return $$7 == null ? this.missingGlyph : $$7;
   }

   public BakedGlyph getRandomGlyph(GlyphInfo p_95068_) {
      IntList $$1 = (IntList)this.glyphsByWidth.get(Mth.ceil(p_95068_.getAdvance(false)));
      return $$1 != null && !$$1.isEmpty() ? this.getGlyph($$1.getInt(RANDOM.nextInt($$1.size()))) : this.missingGlyph;
   }

   public BakedGlyph whiteGlyph() {
      return this.whiteGlyph;
   }

   @OnlyIn(Dist.CLIENT)
   record GlyphInfoFilter(GlyphInfo glyphInfo, GlyphInfo glyphInfoNotFishy) {
      static final FontSet.GlyphInfoFilter MISSING = new FontSet.GlyphInfoFilter(SpecialGlyphs.MISSING, SpecialGlyphs.MISSING);

      GlyphInfo select(boolean p_243218_) {
         return p_243218_ ? this.glyphInfoNotFishy : this.glyphInfo;
      }
   }
}
