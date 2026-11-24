package net.minecraft.world.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class BrushItem extends Item {
   public static final int ANIMATION_DURATION = 10;
   private static final int USE_DURATION = 200;
   private static final double MAX_BRUSH_DISTANCE = Math.sqrt(ServerGamePacketListenerImpl.MAX_INTERACTION_DISTANCE) - 1.0;

   public BrushItem(Item.Properties p_272907_) {
      super(p_272907_);
   }

   @Override
   public InteractionResult useOn(UseOnContext p_272607_) {
      Player $$1 = p_272607_.getPlayer();
      if ($$1 != null && this.calculateHitResult($$1).getType() == HitResult.Type.BLOCK) {
         $$1.startUsingItem(p_272607_.getHand());
      }

      return InteractionResult.CONSUME;
   }

   @Override
   public UseAnim getUseAnimation(ItemStack p_273490_) {
      return UseAnim.BRUSH;
   }

   @Override
   public int getUseDuration(ItemStack p_272765_) {
      return 200;
   }

   @Override
   public void onUseTick(Level p_273467_, LivingEntity p_273619_, ItemStack p_273316_, int p_273101_) {
      if (p_273101_ >= 0 && p_273619_ instanceof Player $$4) {
         HitResult $$6 = this.calculateHitResult(p_273619_);
         if ($$6 instanceof BlockHitResult $$7 && $$6.getType() == HitResult.Type.BLOCK) {
            int $$9 = this.getUseDuration(p_273316_) - p_273101_ + 1;
            boolean $$10 = $$9 % 10 == 5;
            if ($$10) {
               BlockPos $$11 = $$7.getBlockPos();
               BlockState $$12 = p_273467_.getBlockState($$11);
               HumanoidArm $$13 = p_273619_.getUsedItemHand() == InteractionHand.MAIN_HAND ? $$4.getMainArm() : $$4.getMainArm().getOpposite();
               this.spawnDustParticles(p_273467_, $$7, $$12, p_273619_.getViewVector(0.0F), $$13);
               SoundEvent $$15;
               if ($$12.getBlock() instanceof BrushableBlock $$14) {
                  $$15 = $$14.getBrushSound();
               } else {
                  $$15 = SoundEvents.BRUSH_GENERIC;
               }

               p_273467_.playSound($$4, $$11, $$15, SoundSource.BLOCKS);
               if (!p_273467_.isClientSide() && p_273467_.getBlockEntity($$11) instanceof BrushableBlockEntity $$17) {
                  boolean $$18 = $$17.brush(p_273467_.getGameTime(), $$4, $$7.getDirection());
                  if ($$18) {
                     EquipmentSlot $$19 = p_273316_.equals($$4.getItemBySlot(EquipmentSlot.OFFHAND)) ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
                     p_273316_.hurtAndBreak(1, p_273619_, p_279044_ -> p_279044_.broadcastBreakEvent($$19));
                  }
               }
            }
         } else {
            p_273619_.releaseUsingItem();
         }
      } else {
         p_273619_.releaseUsingItem();
      }
   }

   private HitResult calculateHitResult(LivingEntity p_281264_) {
      return ProjectileUtil.getHitResultOnViewVector(p_281264_, p_281111_ -> !p_281111_.isSpectator() && p_281111_.isPickable(), MAX_BRUSH_DISTANCE);
   }

   public void spawnDustParticles(Level p_278327_, BlockHitResult p_278272_, BlockState p_278235_, Vec3 p_278337_, HumanoidArm p_285071_) {
      double $$5 = 3.0;
      int $$6 = p_285071_ == HumanoidArm.RIGHT ? 1 : -1;
      int $$7 = p_278327_.getRandom().nextInt(7, 12);
      BlockParticleOption $$8 = new BlockParticleOption(ParticleTypes.BLOCK, p_278235_);
      Direction $$9 = p_278272_.getDirection();
      BrushItem.DustParticlesDelta $$10 = BrushItem.DustParticlesDelta.fromDirection(p_278337_, $$9);
      Vec3 $$11 = p_278272_.getLocation();

      for (int $$12 = 0; $$12 < $$7; $$12++) {
         p_278327_.addParticle(
            $$8,
            $$11.x - ($$9 == Direction.WEST ? 1.0E-6F : 0.0F),
            $$11.y,
            $$11.z - ($$9 == Direction.NORTH ? 1.0E-6F : 0.0F),
            $$10.xd() * $$6 * 3.0 * p_278327_.getRandom().nextDouble(),
            0.0,
            $$10.zd() * $$6 * 3.0 * p_278327_.getRandom().nextDouble()
         );
      }
   }

   record DustParticlesDelta(double xd, double yd, double zd) {
      private static final double ALONG_SIDE_DELTA = 1.0;
      private static final double OUT_FROM_SIDE_DELTA = 0.1;

      public static BrushItem.DustParticlesDelta fromDirection(Vec3 p_273421_, Direction p_272987_) {
         double $$2 = 0.0;

         return switch (p_272987_) {
            case DOWN, UP -> new BrushItem.DustParticlesDelta(p_273421_.z(), 0.0, -p_273421_.x());
            case NORTH -> new BrushItem.DustParticlesDelta(1.0, 0.0, -0.1);
            case SOUTH -> new BrushItem.DustParticlesDelta(-1.0, 0.0, 0.1);
            case WEST -> new BrushItem.DustParticlesDelta(-0.1, 0.0, -1.0);
            case EAST -> new BrushItem.DustParticlesDelta(0.1, 0.0, 1.0);
         };
      }
   }
}
