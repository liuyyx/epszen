package net.minecraft.util.valueproviders;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.RandomSource;

public class ConstantFloat extends FloatProvider {
   public static final ConstantFloat ZERO = new ConstantFloat(0.0F);
   public static final Codec<ConstantFloat> CODEC = Codec.either(
         Codec.FLOAT,
         RecordCodecBuilder.create(
            p_146465_ -> p_146465_.group(Codec.FLOAT.fieldOf("value").forGetter(p_146473_ -> p_146473_.value)).apply(p_146465_, ConstantFloat::new)
         )
      )
      .xmap(p_146463_ -> (ConstantFloat)p_146463_.map(ConstantFloat::of, p_146470_ -> p_146470_), p_146461_ -> Either.left(p_146461_.value));
   private final float value;

   public static ConstantFloat of(float p_146459_) {
      return p_146459_ == 0.0F ? ZERO : new ConstantFloat(p_146459_);
   }

   private ConstantFloat(float p_146456_) {
      this.value = p_146456_;
   }

   public float getValue() {
      return this.value;
   }

   @Override
   public float sample(RandomSource p_216852_) {
      return this.value;
   }

   @Override
   public float getMinValue() {
      return this.value;
   }

   @Override
   public float getMaxValue() {
      return this.value + 1.0F;
   }

   @Override
   public FloatProviderType<?> getType() {
      return FloatProviderType.CONSTANT;
   }

   @Override
   public String toString() {
      return Float.toString(this.value);
   }
}
