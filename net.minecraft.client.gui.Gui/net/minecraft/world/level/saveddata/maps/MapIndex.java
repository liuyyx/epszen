package net.minecraft.world.level.saveddata.maps;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Object2IntMap.Entry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;

public class MapIndex extends SavedData {
   public static final String FILE_NAME = "idcounts";
   private final Object2IntMap<String> usedAuxIds = new Object2IntOpenHashMap();

   public MapIndex() {
      this.usedAuxIds.defaultReturnValue(-1);
   }

   public static MapIndex load(CompoundTag p_164763_) {
      MapIndex $$1 = new MapIndex();

      for (String $$2 : p_164763_.getAllKeys()) {
         if (p_164763_.contains($$2, 99)) {
            $$1.usedAuxIds.put($$2, p_164763_.getInt($$2));
         }
      }

      return $$1;
   }

   @Override
   public CompoundTag save(CompoundTag p_77884_) {
      ObjectIterator var2 = this.usedAuxIds.object2IntEntrySet().iterator();

      while (var2.hasNext()) {
         Entry<String> $$1 = (Entry<String>)var2.next();
         p_77884_.putInt((String)$$1.getKey(), $$1.getIntValue());
      }

      return p_77884_;
   }

   public int getFreeAuxValueForMap() {
      int $$0 = this.usedAuxIds.getInt("map") + 1;
      this.usedAuxIds.put("map", $$0);
      this.setDirty();
      return $$0;
   }
}
