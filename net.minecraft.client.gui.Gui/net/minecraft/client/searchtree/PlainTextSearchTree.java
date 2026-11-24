package net.minecraft.client.searchtree;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public interface PlainTextSearchTree<T> {
   static <T> PlainTextSearchTree<T> empty() {
      return p_235196_ -> List.of();
   }

   static <T> PlainTextSearchTree<T> create(List<T> p_235198_, Function<T, Stream<String>> p_235199_) {
      if (p_235198_.isEmpty()) {
         return empty();
      }

      SuffixArray<T> $$2 = new SuffixArray<>();

      for (T $$3 : p_235198_) {
         p_235199_.apply($$3).forEach(p_235194_ -> $$2.add($$3, p_235194_.toLowerCase(Locale.ROOT)));
      }

      $$2.generate();
      return $$2::search;
   }

   List<T> search(String p_235201_);
}
