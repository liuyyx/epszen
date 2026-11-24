package net.minecraft.world.level.chunk;

import com.google.common.base.Suppliers;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.ints.IntArraySet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.objects.ObjectArraySet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.SharedConstants;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.DebugPackets;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.apache.commons.lang3.mutable.MutableBoolean;

public abstract class ChunkGenerator {
   public static final Codec<ChunkGenerator> CODEC = BuiltInRegistries.CHUNK_GENERATOR.byNameCodec().dispatchStable(ChunkGenerator::codec, Function.identity());
   protected final BiomeSource biomeSource;
   private final Supplier<List<FeatureSorter.StepFeatureData>> featuresPerStep;
   private final Function<Holder<Biome>, BiomeGenerationSettings> generationSettingsGetter;

   public ChunkGenerator(BiomeSource p_256133_) {
      this(p_256133_, p_223234_ -> p_223234_.value().getGenerationSettings());
   }

   public ChunkGenerator(BiomeSource p_255838_, Function<Holder<Biome>, BiomeGenerationSettings> p_256216_) {
      this.biomeSource = p_255838_;
      this.generationSettingsGetter = p_256216_;
      this.featuresPerStep = Suppliers.memoize(
         () -> FeatureSorter.buildFeaturesPerStep(List.copyOf(p_255838_.possibleBiomes()), p_223216_ -> p_256216_.apply(p_223216_).features(), true)
      );
   }

   protected abstract Codec<? extends ChunkGenerator> codec();

   public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> p_256405_, RandomState p_256101_, long p_256018_) {
      return ChunkGeneratorStructureState.createForNormal(p_256101_, p_256018_, this.biomeSource, p_256405_);
   }

   public Optional<ResourceKey<Codec<? extends ChunkGenerator>>> getTypeNameForDataFixer() {
      return BuiltInRegistries.CHUNK_GENERATOR.getResourceKey(this.codec());
   }

   public CompletableFuture<ChunkAccess> createBiomes(
      Executor p_223159_, RandomState p_223160_, Blender p_223161_, StructureManager p_223162_, ChunkAccess p_223163_
   ) {
      return CompletableFuture.supplyAsync(Util.wrapThreadWithTaskName("init_biomes", () -> {
         p_223163_.fillBiomesFromNoise(this.biomeSource, p_223160_.sampler());
         return p_223163_;
      }), Util.backgroundExecutor());
   }

   public abstract void applyCarvers(
      WorldGenRegion p_223043_,
      long p_223044_,
      RandomState p_223045_,
      BiomeManager p_223046_,
      StructureManager p_223047_,
      ChunkAccess p_223048_,
      GenerationStep.Carving p_223049_
   );

   @Nullable
   public Pair<BlockPos, Holder<Structure>> findNearestMapStructure(
      ServerLevel p_223038_, HolderSet<Structure> p_223039_, BlockPos p_223040_, int p_223041_, boolean p_223042_
   ) {
      ChunkGeneratorStructureState $$5 = p_223038_.getChunkSource().getGeneratorState();
      Map<StructurePlacement, Set<Holder<Structure>>> $$6 = new Object2ObjectArrayMap();

      for (Holder<Structure> $$7 : p_223039_) {
         for (StructurePlacement $$8 : $$5.getPlacementsForStructure($$7)) {
            $$6.computeIfAbsent($$8, p_223127_ -> new ObjectArraySet()).add($$7);
         }
      }

      if ($$6.isEmpty()) {
         return null;
      }

      Pair<BlockPos, Holder<Structure>> $$9 = null;
      double $$10 = Double.MAX_VALUE;
      StructureManager $$11 = p_223038_.structureManager();
      List<Entry<StructurePlacement, Set<Holder<Structure>>>> $$12 = new ArrayList<>($$6.size());

      for (Entry<StructurePlacement, Set<Holder<Structure>>> $$13 : $$6.entrySet()) {
         StructurePlacement $$14 = $$13.getKey();
         if ($$14 instanceof ConcentricRingsStructurePlacement $$15) {
            Pair<BlockPos, Holder<Structure>> $$16 = this.getNearestGeneratedStructure($$13.getValue(), p_223038_, $$11, p_223040_, p_223042_, $$15);
            if ($$16 != null) {
               BlockPos $$17 = (BlockPos)$$16.getFirst();
               double $$18 = p_223040_.distSqr($$17);
               if ($$18 < $$10) {
                  $$10 = $$18;
                  $$9 = $$16;
               }
            }
         } else if ($$14 instanceof RandomSpreadStructurePlacement) {
            $$12.add($$13);
         }
      }

      if (!$$12.isEmpty()) {
         int $$19 = SectionPos.blockToSectionCoord(p_223040_.getX());
         int $$20 = SectionPos.blockToSectionCoord(p_223040_.getZ());

         for (int $$21 = 0; $$21 <= p_223041_; $$21++) {
            boolean $$22 = false;

            for (Entry<StructurePlacement, Set<Holder<Structure>>> $$23 : $$12) {
               RandomSpreadStructurePlacement $$24 = (RandomSpreadStructurePlacement)$$23.getKey();
               Pair<BlockPos, Holder<Structure>> $$25 = getNearestGeneratedStructure(
                  $$23.getValue(), p_223038_, $$11, $$19, $$20, $$21, p_223042_, $$5.getLevelSeed(), $$24
               );
               if ($$25 != null) {
                  $$22 = true;
                  double $$26 = p_223040_.distSqr((Vec3i)$$25.getFirst());
                  if ($$26 < $$10) {
                     $$10 = $$26;
                     $$9 = $$25;
                  }
               }
            }

            if ($$22) {
               return $$9;
            }
         }
      }

      return $$9;
   }

   @Nullable
   private Pair<BlockPos, Holder<Structure>> getNearestGeneratedStructure(
      Set<Holder<Structure>> p_223182_,
      ServerLevel p_223183_,
      StructureManager p_223184_,
      BlockPos p_223185_,
      boolean p_223186_,
      ConcentricRingsStructurePlacement p_223187_
   ) {
      List<ChunkPos> $$6 = p_223183_.getChunkSource().getGeneratorState().getRingPositionsFor(p_223187_);
      if ($$6 == null) {
         throw new IllegalStateException("Somehow tried to find structures for a placement that doesn't exist");
      }

      Pair<BlockPos, Holder<Structure>> $$7 = null;
      double $$8 = Double.MAX_VALUE;
      BlockPos.MutableBlockPos $$9 = new BlockPos.MutableBlockPos();

      for (ChunkPos $$10 : $$6) {
         $$9.set(SectionPos.sectionToBlockCoord($$10.x, 8), 32, SectionPos.sectionToBlockCoord($$10.z, 8));
         double $$11 = $$9.distSqr(p_223185_);
         boolean $$12 = $$7 == null || $$11 < $$8;
         if ($$12) {
            Pair<BlockPos, Holder<Structure>> $$13 = getStructureGeneratingAt(p_223182_, p_223183_, p_223184_, p_223186_, p_223187_, $$10);
            if ($$13 != null) {
               $$7 = $$13;
               $$8 = $$11;
            }
         }
      }

      return $$7;
   }

   @Nullable
   private static Pair<BlockPos, Holder<Structure>> getNearestGeneratedStructure(
      Set<Holder<Structure>> p_223189_,
      LevelReader p_223190_,
      StructureManager p_223191_,
      int p_223192_,
      int p_223193_,
      int p_223194_,
      boolean p_223195_,
      long p_223196_,
      RandomSpreadStructurePlacement p_223197_
   ) {
      int $$9 = p_223197_.spacing();

      for (int $$10 = -p_223194_; $$10 <= p_223194_; $$10++) {
         boolean $$11 = $$10 == -p_223194_ || $$10 == p_223194_;

         for (int $$12 = -p_223194_; $$12 <= p_223194_; $$12++) {
            boolean $$13 = $$12 == -p_223194_ || $$12 == p_223194_;
            if ($$11 || $$13) {
               int $$14 = p_223192_ + $$9 * $$10;
               int $$15 = p_223193_ + $$9 * $$12;
               ChunkPos $$16 = p_223197_.getPotentialStructureChunk(p_223196_, $$14, $$15);
               Pair<BlockPos, Holder<Structure>> $$17 = getStructureGeneratingAt(p_223189_, p_223190_, p_223191_, p_223195_, p_223197_, $$16);
               if ($$17 != null) {
                  return $$17;
               }
            }
         }
      }

      return null;
   }

   @Nullable
   private static Pair<BlockPos, Holder<Structure>> getStructureGeneratingAt(
      Set<Holder<Structure>> p_223199_, LevelReader p_223200_, StructureManager p_223201_, boolean p_223202_, StructurePlacement p_223203_, ChunkPos p_223204_
   ) {
      for (Holder<Structure> $$6 : p_223199_) {
         StructureCheckResult $$7 = p_223201_.checkStructurePresence(p_223204_, $$6.value(), p_223202_);
         if ($$7 != StructureCheckResult.START_NOT_PRESENT) {
            if (!p_223202_ && $$7 == StructureCheckResult.START_PRESENT) {
               return Pair.of(p_223203_.getLocatePos(p_223204_), $$6);
            }

            ChunkAccess $$8 = p_223200_.getChunk(p_223204_.x, p_223204_.z, ChunkStatus.STRUCTURE_STARTS);
            StructureStart $$9 = p_223201_.getStartForStructure(SectionPos.bottomOf($$8), $$6.value(), $$8);
            if ($$9 != null && $$9.isValid() && (!p_223202_ || tryAddReference(p_223201_, $$9))) {
               return Pair.of(p_223203_.getLocatePos($$9.getChunkPos()), $$6);
            }
         }
      }

      return null;
   }

   private static boolean tryAddReference(StructureManager p_223060_, StructureStart p_223061_) {
      if (p_223061_.canBeReferenced()) {
         p_223060_.addReference(p_223061_);
         return true;
      } else {
         return false;
      }
   }

   public void applyBiomeDecoration(WorldGenLevel p_223087_, ChunkAccess p_223088_, StructureManager p_223089_) {
      ChunkPos $$3 = p_223088_.getPos();
      if (!SharedConstants.debugVoidTerrain($$3)) {
         SectionPos $$4 = SectionPos.of($$3, p_223087_.getMinSection());
         BlockPos $$5 = $$4.origin();
         Registry<Structure> $$6 = p_223087_.registryAccess().registryOrThrow(Registries.STRUCTURE);
         Map<Integer, List<Structure>> $$7 = $$6.stream().collect(Collectors.groupingBy(p_223103_ -> p_223103_.step().ordinal()));
         List<FeatureSorter.StepFeatureData> $$8 = this.featuresPerStep.get();
         WorldgenRandom $$9 = new WorldgenRandom(new XoroshiroRandomSource(RandomSupport.generateUniqueSeed()));
         long $$10 = $$9.setDecorationSeed(p_223087_.getSeed(), $$5.getX(), $$5.getZ());
         Set<Holder<Biome>> $$11 = new ObjectArraySet();
         ChunkPos.rangeClosed($$4.chunk(), 1).forEach(p_223093_ -> {
            ChunkAccess $$3x = p_223087_.getChunk(p_223093_.x, p_223093_.z);

            for (LevelChunkSection $$4x : $$3x.getSections()) {
               $$4x.getBiomes().getAll($$11::add);
            }
         });
         $$11.retainAll(this.biomeSource.possibleBiomes());
         int $$12 = $$8.size();

         try {
            Registry<PlacedFeature> $$13 = p_223087_.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
            int $$14 = Math.max(GenerationStep.Decoration.values().length, $$12);

            for (int $$15 = 0; $$15 < $$14; $$15++) {
               int $$16 = 0;
               if (p_223089_.shouldGenerateStructures()) {
                  for (Structure $$18 : $$7.getOrDefault($$15, Collections.emptyList())) {
                     $$9.setFeatureSeed($$10, $$16, $$15);
                     Supplier<String> $$19 = () -> $$6.getResourceKey($$18).map(Object::toString).orElseGet($$18::toString);

                     try {
                        p_223087_.setCurrentlyGenerating($$19);
                        p_223089_.startsForStructure($$4, $$18)
                           .forEach(p_223086_ -> p_223086_.placeInChunk(p_223087_, p_223089_, this, $$9, getWritableArea(p_223088_), $$3));
                     } catch (Exception $$20) {
                        CrashReport $$21 = CrashReport.forThrowable($$20, "Feature placement");
                        $$21.addCategory("Feature").setDetail("Description", $$19::get);
                        throw new ReportedException($$21);
                     }

                     $$16++;
                  }
               }

               if ($$15 < $$12) {
                  IntSet $$22 = new IntArraySet();

                  for (Holder<Biome> $$23 : $$11) {
                     List<HolderSet<PlacedFeature>> $$24 = this.generationSettingsGetter.apply($$23).features();
                     if ($$15 < $$24.size()) {
                        HolderSet<PlacedFeature> $$25 = $$24.get($$15);
                        FeatureSorter.StepFeatureData $$26 = $$8.get($$15);
                        $$25.stream().map(Holder::value).forEach(p_223174_ -> $$22.add($$26.indexMapping().applyAsInt(p_223174_)));
                     }
                  }

                  int $$27 = $$22.size();
                  int[] $$28 = $$22.toIntArray();
                  Arrays.sort($$28);
                  FeatureSorter.StepFeatureData $$29 = $$8.get($$15);

                  for (int $$30 = 0; $$30 < $$27; $$30++) {
                     int $$31 = $$28[$$30];
                     PlacedFeature $$32 = $$29.features().get($$31);
                     Supplier<String> $$33 = () -> $$13.getResourceKey($$32).map(Object::toString).orElseGet($$32::toString);
                     $$9.setFeatureSeed($$10, $$31, $$15);

                     try {
                        p_223087_.setCurrentlyGenerating($$33);
                        $$32.placeWithBiomeCheck(p_223087_, this, $$9, $$5);
                     } catch (Exception $$34) {
                        CrashReport $$35 = CrashReport.forThrowable($$34, "Feature placement");
                        $$35.addCategory("Feature").setDetail("Description", $$33::get);
                        throw new ReportedException($$35);
                     }
                  }
               }
            }

            p_223087_.setCurrentlyGenerating(null);
         } catch (Exception $$36) {
            CrashReport $$37 = CrashReport.forThrowable($$36, "Biome decoration");
            $$37.addCategory("Generation").setDetail("CenterX", $$3.x).setDetail("CenterZ", $$3.z).setDetail("Seed", $$10);
            throw new ReportedException($$37);
         }
      }
   }

   private static BoundingBox getWritableArea(ChunkAccess p_187718_) {
      ChunkPos $$1 = p_187718_.getPos();
      int $$2 = $$1.getMinBlockX();
      int $$3 = $$1.getMinBlockZ();
      LevelHeightAccessor $$4 = p_187718_.getHeightAccessorForGeneration();
      int $$5 = $$4.getMinBuildHeight() + 1;
      int $$6 = $$4.getMaxBuildHeight() - 1;
      return new BoundingBox($$2, $$5, $$3, $$2 + 15, $$6, $$3 + 15);
   }

   public abstract void buildSurface(WorldGenRegion p_223050_, StructureManager p_223051_, RandomState p_223052_, ChunkAccess p_223053_);

   public abstract void spawnOriginalMobs(WorldGenRegion p_62167_);

   public int getSpawnHeight(LevelHeightAccessor p_156157_) {
      return 64;
   }

   public BiomeSource getBiomeSource() {
      return this.biomeSource;
   }

   public abstract int getGenDepth();

   public WeightedRandomList<MobSpawnSettings.SpawnerData> getMobsAt(
      Holder<Biome> p_223134_, StructureManager p_223135_, MobCategory p_223136_, BlockPos p_223137_
   ) {
      Map<Structure, LongSet> $$4 = p_223135_.getAllStructuresAt(p_223137_);

      for (Entry<Structure, LongSet> $$5 : $$4.entrySet()) {
         Structure $$6 = $$5.getKey();
         StructureSpawnOverride $$7 = $$6.spawnOverrides().get(p_223136_);
         if ($$7 != null) {
            MutableBoolean $$8 = new MutableBoolean(false);
            Predicate<StructureStart> $$9 = $$7.boundingBox() == StructureSpawnOverride.BoundingBoxType.PIECE
               ? p_223065_ -> p_223135_.structureHasPieceAt(p_223137_, p_223065_)
               : p_223130_ -> p_223130_.getBoundingBox().isInside(p_223137_);
            p_223135_.fillStartsForStructure($$6, $$5.getValue(), p_223220_ -> {
               if ($$8.isFalse() && $$9.test(p_223220_)) {
                  $$8.setTrue();
               }
            });
            if ($$8.isTrue()) {
               return $$7.spawns();
            }
         }
      }

      return p_223134_.value().getMobSettings().getMobs(p_223136_);
   }

   public void createStructures(
      RegistryAccess p_255835_, ChunkGeneratorStructureState p_256505_, StructureManager p_255934_, ChunkAccess p_255767_, StructureTemplateManager p_255832_
   ) {
      ChunkPos $$5 = p_255767_.getPos();
      SectionPos $$6 = SectionPos.bottomOf(p_255767_);
      RandomState $$7 = p_256505_.randomState();
      p_256505_.possibleStructureSets().forEach(p_255564_ -> {
         StructurePlacement $$9 = p_255564_.value().placement();
         List<StructureSet.StructureSelectionEntry> $$10 = p_255564_.value().structures();

         for (StructureSet.StructureSelectionEntry $$11 : $$10) {
            StructureStart $$12 = p_255934_.getStartForStructure($$6, $$11.structure().value(), p_255767_);
            if ($$12 != null && $$12.isValid()) {
               return;
            }
         }

         if ($$9.isStructureChunk(p_256505_, $$5.x, $$5.z)) {
            if ($$10.size() == 1) {
               this.tryGenerateStructure($$10.get(0), p_255934_, p_255835_, $$7, p_255832_, p_256505_.getLevelSeed(), p_255767_, $$5, $$6);
            } else {
               ArrayList<StructureSet.StructureSelectionEntry> $$13 = new ArrayList<>($$10.size());
               $$13.addAll($$10);
               WorldgenRandom $$14 = new WorldgenRandom(new LegacyRandomSource(0L));
               $$14.setLargeFeatureSeed(p_256505_.getLevelSeed(), $$5.x, $$5.z);
               int $$15 = 0;

               for (StructureSet.StructureSelectionEntry $$16 : $$13) {
                  $$15 += $$16.weight();
               }

               while (!$$13.isEmpty()) {
                  int $$17 = $$14.nextInt($$15);
                  int $$18 = 0;

                  for (StructureSet.StructureSelectionEntry $$19 : $$13) {
                     $$17 -= $$19.weight();
                     if ($$17 < 0) {
                        break;
                     }

                     $$18++;
                  }

                  StructureSet.StructureSelectionEntry $$20 = $$13.get($$18);
                  if (this.tryGenerateStructure($$20, p_255934_, p_255835_, $$7, p_255832_, p_256505_.getLevelSeed(), p_255767_, $$5, $$6)) {
                     return;
                  }

                  $$13.remove($$18);
                  $$15 -= $$20.weight();
               }
            }
         }
      });
   }

   private boolean tryGenerateStructure(
      StructureSet.StructureSelectionEntry p_223105_,
      StructureManager p_223106_,
      RegistryAccess p_223107_,
      RandomState p_223108_,
      StructureTemplateManager p_223109_,
      long p_223110_,
      ChunkAccess p_223111_,
      ChunkPos p_223112_,
      SectionPos p_223113_
   ) {
      Structure $$9 = p_223105_.structure().value();
      int $$10 = fetchReferences(p_223106_, p_223111_, p_223113_, $$9);
      HolderSet<Biome> $$11 = $$9.biomes();
      Predicate<Holder<Biome>> $$12 = $$11::contains;
      StructureStart $$13 = $$9.generate(p_223107_, this, this.biomeSource, p_223108_, p_223109_, p_223110_, p_223112_, $$10, p_223111_, $$12);
      if ($$13.isValid()) {
         p_223106_.setStartForStructure(p_223113_, $$9, $$13, p_223111_);
         return true;
      } else {
         return false;
      }
   }

   private static int fetchReferences(StructureManager p_223055_, ChunkAccess p_223056_, SectionPos p_223057_, Structure p_223058_) {
      StructureStart $$4 = p_223055_.getStartForStructure(p_223057_, p_223058_, p_223056_);
      return $$4 != null ? $$4.getReferences() : 0;
   }

   public void createReferences(WorldGenLevel p_223077_, StructureManager p_223078_, ChunkAccess p_223079_) {
      int $$3 = 8;
      ChunkPos $$4 = p_223079_.getPos();
      int $$5 = $$4.x;
      int $$6 = $$4.z;
      int $$7 = $$4.getMinBlockX();
      int $$8 = $$4.getMinBlockZ();
      SectionPos $$9 = SectionPos.bottomOf(p_223079_);

      for (int $$10 = $$5 - 8; $$10 <= $$5 + 8; $$10++) {
         for (int $$11 = $$6 - 8; $$11 <= $$6 + 8; $$11++) {
            long $$12 = ChunkPos.asLong($$10, $$11);

            for (StructureStart $$13 : p_223077_.getChunk($$10, $$11).getAllStarts().values()) {
               try {
                  if ($$13.isValid() && $$13.getBoundingBox().intersects($$7, $$8, $$7 + 15, $$8 + 15)) {
                     p_223078_.addReferenceForStructure($$9, $$13.getStructure(), $$12, p_223079_);
                     DebugPackets.sendStructurePacket(p_223077_, $$13);
                  }
               } catch (Exception $$14) {
                  CrashReport $$15 = CrashReport.forThrowable($$14, "Generating structure reference");
                  CrashReportCategory $$16 = $$15.addCategory("Structure");
                  Optional<? extends Registry<Structure>> $$17 = p_223077_.registryAccess().registry(Registries.STRUCTURE);
                  $$16.setDetail("Id", () -> $$17.<String>map(p_258977_ -> p_258977_.getKey($$13.getStructure()).toString()).orElse("UNKNOWN"));
                  $$16.setDetail("Name", () -> BuiltInRegistries.STRUCTURE_TYPE.getKey($$13.getStructure().type()).toString());
                  $$16.setDetail("Class", () -> $$13.getStructure().getClass().getCanonicalName());
                  throw new ReportedException($$15);
               }
            }
         }
      }
   }

   public abstract CompletableFuture<ChunkAccess> fillFromNoise(
      Executor p_223209_, Blender p_223210_, RandomState p_223211_, StructureManager p_223212_, ChunkAccess p_223213_
   );

   public abstract int getSeaLevel();

   public abstract int getMinY();

   public abstract int getBaseHeight(int p_223032_, int p_223033_, Heightmap.Types p_223034_, LevelHeightAccessor p_223035_, RandomState p_223036_);

   public abstract NoiseColumn getBaseColumn(int p_223028_, int p_223029_, LevelHeightAccessor p_223030_, RandomState p_223031_);

   public int getFirstFreeHeight(int p_223222_, int p_223223_, Heightmap.Types p_223224_, LevelHeightAccessor p_223225_, RandomState p_223226_) {
      return this.getBaseHeight(p_223222_, p_223223_, p_223224_, p_223225_, p_223226_);
   }

   public int getFirstOccupiedHeight(int p_223236_, int p_223237_, Heightmap.Types p_223238_, LevelHeightAccessor p_223239_, RandomState p_223240_) {
      return this.getBaseHeight(p_223236_, p_223237_, p_223238_, p_223239_, p_223240_) - 1;
   }

   public abstract void addDebugScreenInfo(List<String> p_223175_, RandomState p_223176_, BlockPos p_223177_);

   @Deprecated
   public BiomeGenerationSettings getBiomeGenerationSettings(Holder<Biome> p_223132_) {
      return this.generationSettingsGetter.apply(p_223132_);
   }
}
