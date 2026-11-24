package net.minecraft.client.renderer.blockentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.datafixers.util.Pair;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public class BannerRenderer implements BlockEntityRenderer<BannerBlockEntity> {
   private static final int BANNER_WIDTH = 20;
   private static final int BANNER_HEIGHT = 40;
   private static final int MAX_PATTERNS = 16;
   public static final String FLAG = "flag";
   private static final String POLE = "pole";
   private static final String BAR = "bar";
   private final ModelPart flag;
   private final ModelPart pole;
   private final ModelPart bar;

   public BannerRenderer(BlockEntityRendererProvider.Context p_173521_) {
      ModelPart $$1 = p_173521_.bakeLayer(ModelLayers.BANNER);
      this.flag = $$1.getChild("flag");
      this.pole = $$1.getChild("pole");
      this.bar = $$1.getChild("bar");
   }

   public static LayerDefinition createBodyLayer() {
      MeshDefinition $$0 = new MeshDefinition();
      PartDefinition $$1 = $$0.getRoot();
      $$1.addOrReplaceChild("flag", CubeListBuilder.create().texOffs(0, 0).addBox(-10.0F, 0.0F, -2.0F, 20.0F, 40.0F, 1.0F), PartPose.ZERO);
      $$1.addOrReplaceChild("pole", CubeListBuilder.create().texOffs(44, 0).addBox(-1.0F, -30.0F, -1.0F, 2.0F, 42.0F, 2.0F), PartPose.ZERO);
      $$1.addOrReplaceChild("bar", CubeListBuilder.create().texOffs(0, 42).addBox(-10.0F, -32.0F, -1.0F, 20.0F, 2.0F, 2.0F), PartPose.ZERO);
      return LayerDefinition.create($$0, 64, 64);
   }

   public void render(BannerBlockEntity p_112052_, float p_112053_, PoseStack p_112054_, MultiBufferSource p_112055_, int p_112056_, int p_112057_) {
      List<Pair<Holder<BannerPattern>, DyeColor>> $$6 = p_112052_.getPatterns();
      float $$7 = 0.6666667F;
      boolean $$8 = p_112052_.getLevel() == null;
      p_112054_.pushPose();
      long $$9;
      if ($$8) {
         $$9 = 0L;
         p_112054_.translate(0.5F, 0.5F, 0.5F);
         this.pole.visible = true;
      } else {
         $$9 = p_112052_.getLevel().getGameTime();
         BlockState $$11 = p_112052_.getBlockState();
         if ($$11.getBlock() instanceof BannerBlock) {
            p_112054_.translate(0.5F, 0.5F, 0.5F);
            float $$12 = -RotationSegment.convertToDegrees($$11.getValue(BannerBlock.ROTATION));
            p_112054_.mulPose(Axis.YP.rotationDegrees($$12));
            this.pole.visible = true;
         } else {
            p_112054_.translate(0.5F, -0.16666667F, 0.5F);
            float $$13 = -$$11.getValue(WallBannerBlock.FACING).toYRot();
            p_112054_.mulPose(Axis.YP.rotationDegrees($$13));
            p_112054_.translate(0.0F, -0.3125F, -0.4375F);
            this.pole.visible = false;
         }
      }

      p_112054_.pushPose();
      p_112054_.scale(0.6666667F, -0.6666667F, -0.6666667F);
      VertexConsumer $$14 = ModelBakery.BANNER_BASE.buffer(p_112055_, RenderType::entitySolid);
      this.pole.render(p_112054_, $$14, p_112056_, p_112057_);
      this.bar.render(p_112054_, $$14, p_112056_, p_112057_);
      BlockPos $$15 = p_112052_.getBlockPos();
      float $$16 = ((float)Math.floorMod($$15.getX() * 7 + $$15.getY() * 9 + $$15.getZ() * 13 + $$9, 100L) + p_112053_) / 100.0F;
      this.flag.xRot = (-0.0125F + 0.01F * Mth.cos((float) (Math.PI * 2) * $$16)) * (float) Math.PI;
      this.flag.y = -32.0F;
      renderPatterns(p_112054_, p_112055_, p_112056_, p_112057_, this.flag, ModelBakery.BANNER_BASE, true, $$6);
      p_112054_.popPose();
      p_112054_.popPose();
   }

   public static void renderPatterns(
      PoseStack p_112066_,
      MultiBufferSource p_112067_,
      int p_112068_,
      int p_112069_,
      ModelPart p_112070_,
      Material p_112071_,
      boolean p_112072_,
      List<Pair<Holder<BannerPattern>, DyeColor>> p_112073_
   ) {
      renderPatterns(p_112066_, p_112067_, p_112068_, p_112069_, p_112070_, p_112071_, p_112072_, p_112073_, false);
   }

   public static void renderPatterns(
      PoseStack p_112075_,
      MultiBufferSource p_112076_,
      int p_112077_,
      int p_112078_,
      ModelPart p_112079_,
      Material p_112080_,
      boolean p_112081_,
      List<Pair<Holder<BannerPattern>, DyeColor>> p_112082_,
      boolean p_112083_
   ) {
      p_112079_.render(p_112075_, p_112080_.buffer(p_112076_, RenderType::entitySolid, p_112083_), p_112077_, p_112078_);

      for (int $$9 = 0; $$9 < 17 && $$9 < p_112082_.size(); $$9++) {
         Pair<Holder<BannerPattern>, DyeColor> $$10 = p_112082_.get($$9);
         float[] $$11 = ((DyeColor)$$10.getSecond()).getTextureDiffuseColors();
         ((Holder)$$10.getFirst())
            .unwrapKey()
            .map(
               p_234428_ -> p_112081_
                  ? Sheets.getBannerMaterial((ResourceKey<BannerPattern>)p_234428_)
                  : Sheets.getShieldMaterial((ResourceKey<BannerPattern>)p_234428_)
            )
            .ifPresent(
               p_234425_ -> p_112079_.render(
                  p_112075_, p_234425_.buffer(p_112076_, RenderType::entityNoOutline), p_112077_, p_112078_, $$11[0], $$11[1], $$11[2], 1.0F
               )
            );
      }
   }
}
