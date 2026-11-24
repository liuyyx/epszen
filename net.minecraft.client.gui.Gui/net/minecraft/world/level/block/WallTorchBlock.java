package net.minecraft.world.level.block;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Maps;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class WallTorchBlock extends TorchBlock {
   public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
   protected static final float AABB_OFFSET = 2.5F;
   private static final Map<Direction, VoxelShape> AABBS = Maps.newEnumMap(
      ImmutableMap.of(
         Direction.NORTH,
         Block.box(5.5, 3.0, 11.0, 10.5, 13.0, 16.0),
         Direction.SOUTH,
         Block.box(5.5, 3.0, 0.0, 10.5, 13.0, 5.0),
         Direction.WEST,
         Block.box(11.0, 3.0, 5.5, 16.0, 13.0, 10.5),
         Direction.EAST,
         Block.box(0.0, 3.0, 5.5, 5.0, 13.0, 10.5)
      )
   );

   public WallTorchBlock(BlockBehaviour.Properties p_58123_, ParticleOptions p_58124_) {
      super(p_58123_, p_58124_);
      this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
   }

   @Override
   public String getDescriptionId() {
      return this.asItem().getDescriptionId();
   }

   @Override
   public VoxelShape getShape(BlockState p_58152_, BlockGetter p_58153_, BlockPos p_58154_, CollisionContext p_58155_) {
      return getShape(p_58152_);
   }

   public static VoxelShape getShape(BlockState p_58157_) {
      return AABBS.get(p_58157_.getValue(FACING));
   }

   @Override
   public boolean canSurvive(BlockState p_58133_, LevelReader p_58134_, BlockPos p_58135_) {
      Direction $$3 = p_58133_.getValue(FACING);
      BlockPos $$4 = p_58135_.relative($$3.getOpposite());
      BlockState $$5 = p_58134_.getBlockState($$4);
      return $$5.isFaceSturdy(p_58134_, $$4, $$3);
   }

   @Nullable
   @Override
   public BlockState getStateForPlacement(BlockPlaceContext p_58126_) {
      BlockState $$1 = this.defaultBlockState();
      LevelReader $$2 = p_58126_.getLevel();
      BlockPos $$3 = p_58126_.getClickedPos();
      Direction[] $$4 = p_58126_.getNearestLookingDirections();

      for (Direction $$5 : $$4) {
         if ($$5.getAxis().isHorizontal()) {
            Direction $$6 = $$5.getOpposite();
            $$1 = $$1.setValue(FACING, $$6);
            if ($$1.canSurvive($$2, $$3)) {
               return $$1;
            }
         }
      }

      return null;
   }

   @Override
   public BlockState updateShape(BlockState p_58143_, Direction p_58144_, BlockState p_58145_, LevelAccessor p_58146_, BlockPos p_58147_, BlockPos p_58148_) {
      return p_58144_.getOpposite() == p_58143_.getValue(FACING) && !p_58143_.canSurvive(p_58146_, p_58147_) ? Blocks.AIR.defaultBlockState() : p_58143_;
   }

   @Override
   public void animateTick(BlockState p_222660_, Level p_222661_, BlockPos p_222662_, RandomSource p_222663_) {
      Direction $$4 = p_222660_.getValue(FACING);
      double $$5 = p_222662_.getX() + 0.5;
      double $$6 = p_222662_.getY() + 0.7;
      double $$7 = p_222662_.getZ() + 0.5;
      double $$8 = 0.22;
      double $$9 = 0.27;
      Direction $$10 = $$4.getOpposite();
      p_222661_.addParticle(ParticleTypes.SMOKE, $$5 + 0.27 * $$10.getStepX(), $$6 + 0.22, $$7 + 0.27 * $$10.getStepZ(), 0.0, 0.0, 0.0);
      p_222661_.addParticle(this.flameParticle, $$5 + 0.27 * $$10.getStepX(), $$6 + 0.22, $$7 + 0.27 * $$10.getStepZ(), 0.0, 0.0, 0.0);
   }

   @Override
   public BlockState rotate(BlockState p_58140_, Rotation p_58141_) {
      return p_58140_.setValue(FACING, p_58141_.rotate(p_58140_.getValue(FACING)));
   }

   @Override
   public BlockState mirror(BlockState p_58137_, Mirror p_58138_) {
      return p_58137_.rotate(p_58138_.getRotation(p_58137_.getValue(FACING)));
   }

   @Override
   protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> p_58150_) {
      p_58150_.add(FACING);
   }
}
