package net.minecraft.client.player;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.ForgeHooks;

@OnlyIn(Dist.CLIENT)
public class RemotePlayer extends AbstractClientPlayer {
   private Vec3 lerpDeltaMovement = Vec3.ZERO;
   private int lerpDeltaMovementSteps;

   public RemotePlayer(ClientLevel p_252213_, GameProfile p_250471_) {
      super(p_252213_, p_250471_);
      this.setMaxUpStep(1.0F);
      this.noPhysics = true;
   }

   @Override
   public boolean shouldRenderAtSqrDistance(double p_108770_) {
      double d0 = this.getBoundingBox().getSize() * 10.0;
      if (Double.isNaN(d0)) {
         d0 = 1.0;
      }

      d0 *= 64.0 * getViewScale();
      return p_108770_ < d0 * d0;
   }

   @Override
   public boolean hurt(DamageSource p_108772_, float p_108773_) {
      ForgeHooks.onPlayerAttack(this, p_108772_, p_108773_);
      return true;
   }

   @Override
   public void tick() {
      super.tick();
      this.calculateEntityAnimation(false);
   }

   @Override
   public void aiStep() {
      if (this.lerpSteps > 0) {
         double d0 = this.getX() + (this.lerpX - this.getX()) / this.lerpSteps;
         double d1 = this.getY() + (this.lerpY - this.getY()) / this.lerpSteps;
         double d2 = this.getZ() + (this.lerpZ - this.getZ()) / this.lerpSteps;
         this.setYRot(this.getYRot() + (float)Mth.wrapDegrees(this.lerpYRot - this.getYRot()) / this.lerpSteps);
         this.setXRot(this.getXRot() + (float)(this.lerpXRot - this.getXRot()) / this.lerpSteps);
         this.lerpSteps--;
         this.setPos(d0, d1, d2);
         this.setRot(this.getYRot(), this.getXRot());
      }

      if (this.lerpHeadSteps > 0) {
         this.yHeadRot = this.yHeadRot + (float)(Mth.wrapDegrees(this.lyHeadRot - this.yHeadRot) / this.lerpHeadSteps);
         this.lerpHeadSteps--;
      }

      if (this.lerpDeltaMovementSteps > 0) {
         this.addDeltaMovement(
            new Vec3(
               (this.lerpDeltaMovement.x - this.getDeltaMovement().x) / this.lerpDeltaMovementSteps,
               (this.lerpDeltaMovement.y - this.getDeltaMovement().y) / this.lerpDeltaMovementSteps,
               (this.lerpDeltaMovement.z - this.getDeltaMovement().z) / this.lerpDeltaMovementSteps
            )
         );
         this.lerpDeltaMovementSteps--;
      }

      this.oBob = this.bob;
      this.updateSwingTime();
      float f;
      if (this.onGround() && !this.isDeadOrDying()) {
         f = (float)Math.min(0.1, this.getDeltaMovement().horizontalDistance());
      } else {
         f = 0.0F;
      }

      this.bob = this.bob + (f - this.bob) * 0.4F;
      this.level().getProfiler().push("push");
      this.pushEntities();
      this.level().getProfiler().pop();
   }

   @Override
   public void lerpMotion(double p_273090_, double p_272647_, double p_273555_) {
      this.lerpDeltaMovement = new Vec3(p_273090_, p_272647_, p_273555_);
      this.lerpDeltaMovementSteps = this.getType().updateInterval() + 1;
   }

   @Override
   protected void updatePlayerPose() {
   }

   @Override
   public void sendSystemMessage(Component p_234163_) {
      Minecraft minecraft = Minecraft.getInstance();
      minecraft.gui.getChat().addMessage(p_234163_);
   }
}
