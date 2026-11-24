package net.minecraft.client.renderer.debug;

import com.google.common.collect.Maps;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class StructureRenderer implements DebugRenderer.SimpleDebugRenderer {
   private final Minecraft minecraft;
   private final Map<DimensionType, Map<String, BoundingBox>> postMainBoxes = Maps.newIdentityHashMap();
   private final Map<DimensionType, Map<String, BoundingBox>> postPiecesBoxes = Maps.newIdentityHashMap();
   private final Map<DimensionType, Map<String, Boolean>> startPiecesMap = Maps.newIdentityHashMap();
   private static final int MAX_RENDER_DIST = 500;

   public StructureRenderer(Minecraft p_113680_) {
      this.minecraft = p_113680_;
   }

   @Override
   public void render(PoseStack p_113688_, MultiBufferSource p_113689_, double p_113690_, double p_113691_, double p_113692_) {
      Camera $$5 = this.minecraft.gameRenderer.getMainCamera();
      LevelAccessor $$6 = this.minecraft.level;
      DimensionType $$7 = $$6.dimensionType();
      BlockPos $$8 = BlockPos.containing($$5.getPosition().x, 0.0, $$5.getPosition().z);
      VertexConsumer $$9 = p_113689_.getBuffer(RenderType.lines());
      if (this.postMainBoxes.containsKey($$7)) {
         for (BoundingBox $$10 : this.postMainBoxes.get($$7).values()) {
            if ($$8.closerThan($$10.getCenter(), 500.0)) {
               LevelRenderer.renderLineBox(
                  p_113688_,
                  $$9,
                  $$10.minX() - p_113690_,
                  $$10.minY() - p_113691_,
                  $$10.minZ() - p_113692_,
                  $$10.maxX() + 1 - p_113690_,
                  $$10.maxY() + 1 - p_113691_,
                  $$10.maxZ() + 1 - p_113692_,
                  1.0F,
                  1.0F,
                  1.0F,
                  1.0F,
                  1.0F,
                  1.0F,
                  1.0F
               );
            }
         }
      }

      if (this.postPiecesBoxes.containsKey($$7)) {
         for (Entry<String, BoundingBox> $$11 : this.postPiecesBoxes.get($$7).entrySet()) {
            String $$12 = $$11.getKey();
            BoundingBox $$13 = $$11.getValue();
            Boolean $$14 = this.startPiecesMap.get($$7).get($$12);
            if ($$8.closerThan($$13.getCenter(), 500.0)) {
               if ($$14) {
                  LevelRenderer.renderLineBox(
                     p_113688_,
                     $$9,
                     $$13.minX() - p_113690_,
                     $$13.minY() - p_113691_,
                     $$13.minZ() - p_113692_,
                     $$13.maxX() + 1 - p_113690_,
                     $$13.maxY() + 1 - p_113691_,
                     $$13.maxZ() + 1 - p_113692_,
                     0.0F,
                     1.0F,
                     0.0F,
                     1.0F,
                     0.0F,
                     1.0F,
                     0.0F
                  );
               } else {
                  LevelRenderer.renderLineBox(
                     p_113688_,
                     $$9,
                     $$13.minX() - p_113690_,
                     $$13.minY() - p_113691_,
                     $$13.minZ() - p_113692_,
                     $$13.maxX() + 1 - p_113690_,
                     $$13.maxY() + 1 - p_113691_,
                     $$13.maxZ() + 1 - p_113692_,
                     0.0F,
                     0.0F,
                     1.0F,
                     1.0F,
                     0.0F,
                     0.0F,
                     1.0F
                  );
               }
            }
         }
      }
   }

   public void addBoundingBox(BoundingBox p_113683_, List<BoundingBox> p_113684_, List<Boolean> p_113685_, DimensionType p_113686_) {
      if (!this.postMainBoxes.containsKey(p_113686_)) {
         this.postMainBoxes.put(p_113686_, Maps.newHashMap());
      }

      if (!this.postPiecesBoxes.containsKey(p_113686_)) {
         this.postPiecesBoxes.put(p_113686_, Maps.newHashMap());
         this.startPiecesMap.put(p_113686_, Maps.newHashMap());
      }

      this.postMainBoxes.get(p_113686_).put(p_113683_.toString(), p_113683_);

      for (int $$4 = 0; $$4 < p_113684_.size(); $$4++) {
         BoundingBox $$5 = p_113684_.get($$4);
         Boolean $$6 = p_113685_.get($$4);
         this.postPiecesBoxes.get(p_113686_).put($$5.toString(), $$5);
         this.startPiecesMap.get(p_113686_).put($$5.toString(), $$6);
      }
   }

   @Override
   public void clear() {
      this.postMainBoxes.clear();
      this.postPiecesBoxes.clear();
      this.startPiecesMap.clear();
   }
}
