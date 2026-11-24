package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.UseAnim;
import org.joml.Vector3f;
import shit.zen.epsilon.modules.impl.combat.EpsilonKillAura;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.SettingVisibility;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Hand View module.
 *
 * <p>The original module is a state holder: its own event handlers only forward
 * {@code HeldItemRenderEvent}/{@code ArmRenderEvent} pose stacks into the
 * transform settings, while the blocking/swing visuals live in Epsilon's
 * renderer mixins. OpenZen has neither of those events nor the arm-pose
 * redirects, and core patches may not be changed by a module port. All
 * settings, blocking predicates and pose algorithms are therefore kept intact
 * and exposed as integration points (see {@link #applyHeldItemTransform},
 * {@link #applyArmTransform}, {@link #applyBlockingTransform}) so a hand-render
 * hook can call them without touching this module again.</p>
 */
public class EpsilonHandView extends Module {

    public static EpsilonHandView INSTANCE;

    public enum SwingMode {
        Vanilla,
        Flux
    }

    private static final String V1_7 = "V1_7";
    private static final String PUSHDOWN = "Pushdown";
    private static final String SCALE = "Scale";
    private static final String LEAKED = "Leaked";
    private static final String NINJA = "Ninja";
    private static final String NEW_EXHIBITION = "NewExhibition";
    private static final String OLD_EXHIBITION = "OldExhibition";

    public final BooleanSetting disableSwapMain = new BooleanSetting("Disable Swap Main", true);
    public final BooleanSetting disableSwapOff = new BooleanSetting("Disable Swap Off", true);

    private final BooleanSetting blockingAnimation = new BooleanSetting("Blocking Animation", true);
    private final ModeSetting blockingMode = new ModeSetting("Blocking Mode",
            V1_7, PUSHDOWN, SCALE, LEAKED, NINJA, NEW_EXHIBITION, OLD_EXHIBITION)
            .withDefault(NEW_EXHIBITION)
            .withVisibility(blockingAnimation::getValue);

    public final ModeSetting swingMode = new ModeSetting("Swing Mode", "Vanilla", "Flux").withDefault("Vanilla");
    public final BooleanSetting onlyWeapon = new BooleanSetting("Only Weapon", true, () -> swingMode.is("Flux"));

    public final BooleanSetting modifySwingDuration = new BooleanSetting("Modify Swing Duration", false);
    public final NumberSetting swingDuration = new NumberSetting("Swing Duration", 6, 0, 20, 1, modifySwingDuration::getValue);

    public final BooleanSetting swingWhileUsing = new BooleanSetting("Visual Swing On Use", true);
    public final BooleanSetting onlyOnBlock = new BooleanSetting("Only On Block", true, swingWhileUsing::getValue);

    private final BooleanSetting customTransform = new BooleanSetting("Custom Transform", false);
    private final TransformSettings mainHandTransform;
    private final TransformSettings offHandTransform;
    private final TransformSettings armTransform;

    public EpsilonHandView() {
        super("Hand View", Category.RENDER);
        SettingVisibility transformVisible = customTransform::getValue;
        this.mainHandTransform = new TransformSettings("Main Hand", transformVisible);
        this.offHandTransform = new TransformSettings("Off Hand", transformVisible);
        this.armTransform = new TransformSettings("Arm", transformVisible);
        INSTANCE = this;
    }

    /** Integration point for a first-person held-item render hook. */
    public void applyHeldItemTransform(InteractionHand hand, PoseStack poseStack) {
        if (!isEnabled() || !customTransform.getValue() || poseStack == null) {
            return;
        }
        TransformSettings transform = hand == InteractionHand.MAIN_HAND ? mainHandTransform : offHandTransform;
        transform.apply(poseStack);
    }

    /** Integration point for a first-person/arm render hook. */
    public void applyArmTransform(PoseStack poseStack) {
        if (!isEnabled() || !customTransform.getValue() || poseStack == null) {
            return;
        }
        armTransform.apply(poseStack);
    }

    public boolean isBlocking() {
        if (mc == null || mc.player == null) {
            return false;
        }
        EpsilonKillAura killAura = EpsilonKillAura.INSTANCE;
        boolean usingMainHand = mc.player.isUsingItem()
                && mc.player.getUsedItemHand() == InteractionHand.MAIN_HAND;
        return (killAura != null && killAura.isEnabled() && killAura.target != null)
                || (isBlockableWeapon(mc.player.getMainHandItem())
                    && (mc.options.keyUse.isDown() || usingMainHand));
    }

    public boolean shouldApplyBlockingAnimation(InteractionHand hand, ItemStack itemStack) {
        return hand == InteractionHand.MAIN_HAND && canRenderMainHand(itemStack) && isBlocking();
    }

    public boolean shouldApplyThirdPersonBlockingAnim(Player player, HumanoidArm arm) {
        if (player == null || mc == null || mc.player == null) {
            return false;
        }
        ItemStack itemStack = player.getItemInHand(InteractionHand.MAIN_HAND);
        return player == mc.player
                && player.getMainArm() == arm
                && canRenderMainHand(itemStack)
                && isBlocking();
    }

    private boolean canRenderMainHand(ItemStack itemStack) {
        return isEnabled() && blockingAnimation.getValue()
                && isBlockableWeapon(itemStack) && !isOffhandBlocking();
    }

    private boolean isBlockableWeapon(ItemStack itemStack) {
        // 1.20.1 has no #enchantable/weapon tag; #swords is the closest match to
        // Epsilon's melee_weapon tag. Items with a real right-click use
        // animation must stay vanilla (no fake block pose for them).
        return !itemStack.isEmpty()
                && itemStack.is(ItemTags.SWORDS)
                && itemStack.getUseAnimation() == UseAnim.NONE;
    }

    private boolean isOffhandBlocking() {
        if (mc == null || mc.player == null || !mc.options.keyUse.isDown()
                || !mc.player.getOffhandItem().is(Items.SHIELD)) {
            return false;
        }
        return !mc.player.isUsingItem()
                ? mc.player.getMainHandItem().getUseAnimation() == UseAnim.NONE
                : mc.player.getUsedItemHand() == InteractionHand.OFF_HAND;
    }

    public void applyBlockingTransform(PoseStack poseStack, HumanoidArm arm, float attack, float inverseArmHeight) {
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float progress = Mth.sin(Mth.sqrt(attack) * (float) Math.PI);

        switch (blockingMode.getValue()) {
            case V1_7 -> {
                poseStack.translate(-side * 0.1F, 0.1F, 0.0F);
                applyAttackTransform(poseStack, side, attack, 0.9F);
                applyBlockPose(poseStack, side, 0.0F, 0.0F, 0.0F, -102.25F, 13.365F, 78.05F);
            }
            case PUSHDOWN -> {
                poseStack.translate(-side * 0.1F, 0.1F, 0.0F);
                poseStack.mulPose(Axis.ZP.rotationDegrees(side * progress * 10.0F));
                poseStack.mulPose(Axis.XP.rotationDegrees(progress * -35.0F));
                applyBlockPose(poseStack, side, 0.0F, 0.0F, 0.0F, -102.25F, 13.365F, 78.05F);
            }
            case SCALE -> {
                poseStack.translate(-side * 0.16F, 0.12F, 0.16F);
                poseStack.scale(0.85F, 0.85F, 0.85F);
                applyAttackTransform(poseStack, side, attack, 0.35F);
                applyBlockPose(poseStack, side, 0.0F, 0.0F, 0.0F, -100.0F, 18.0F, 72.0F);
            }
            case LEAKED -> {
                applyAttackTransform(poseStack, side, attack, 0.6F);
                applyBlockPose(poseStack, side, -0.18F, 0.18F, 0.1F, -96.0F, 24.0F, 68.0F);
            }
            case NINJA -> {
                applyAttackTransform(poseStack, side, attack, 0.25F);
                applyBlockPose(poseStack, side, -0.05F, 0.22F, 0.2F, -88.0F, 35.0F, 82.0F);
            }
            case NEW_EXHIBITION -> {
                applySourceBaseTransform(poseStack, side, -0.01F, attack);
                poseStack.mulPose(Axis.of(new Vector3f(-0.3F, 1.0F, 1.3F)).rotationDegrees(side * progress * -40.0F));
                poseStack.mulPose(Axis.of(new Vector3f(progress / 2.0F, 0.0F, 4.0F)).rotationDegrees(side * progress * 50.0F));
                poseStack.mulPose(Axis.of(new Vector3f(1.0F, progress / 2.0F, 0.0F)).rotationDegrees(side * progress * 40.0F));
                poseStack.mulPose(Axis.of(new Vector3f(0.3F, 0.1F, 0.4F)).rotationDegrees(side * progress * -20.7F));
                poseStack.scale(0.9F, 0.9F, 0.9F);
                applySourceBlockTransform(poseStack);
            }
            case OLD_EXHIBITION -> {
                applySourceBaseTransform(poseStack, side, inverseArmHeight * 0.6F - 0.07F, 1.0F);
                poseStack.mulPose(Axis.of(new Vector3f(progress / 2.0F, 0.0F, 4.0F)).rotationDegrees(-progress * 50.0F / 2.0F));
                poseStack.mulPose(Axis.of(new Vector3f(1.0F, progress / 2.0F, 0.0F)).rotationDegrees(-progress * 30.0F));
                applySourceBlockTransform(poseStack);
            }
        }
    }

    private void applySourceBaseTransform(PoseStack poseStack, int side, float y, float swingProgress) {
        poseStack.translate(side * 0.29F, y, -0.18F);
        poseStack.mulPose(Axis.YP.rotationDegrees(45.0F));
        applySourceSwingTransform(poseStack, side, swingProgress);
    }

    private void applySourceSwingTransform(PoseStack poseStack, float side, float swingProgress) {
        float ySwing = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        float xzSwing = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        poseStack.mulPose(Axis.YP.rotationDegrees(side * ySwing * -20.0F));
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * xzSwing * -20.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(side * xzSwing * -80.0F));
    }

    private void applySourceBlockTransform(PoseStack poseStack) {
        poseStack.translate(-0.5F, 0.2F, 0.0F);
        poseStack.mulPose(Axis.YP.rotationDegrees(30.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(-80.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(60.0F));
    }

    private void applyAttackTransform(PoseStack poseStack, int side, float attack, float scale) {
        float ySwingRotation = Mth.sin(attack * attack * (float) Math.PI);
        poseStack.mulPose(Axis.YP.rotationDegrees(side * (45.0F + ySwingRotation * -20.0F * scale)));
        float xzSwingRotation = Mth.sin(Mth.sqrt(attack) * (float) Math.PI);
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * xzSwingRotation * -20.0F * scale));
        poseStack.mulPose(Axis.XP.rotationDegrees(xzSwingRotation * -80.0F * scale));
        poseStack.mulPose(Axis.YP.rotationDegrees(side * -45.0F));
    }

    private void applyBlockPose(PoseStack poseStack, int side, float translateX, float translateY, float translateZ,
                                float rotateX, float rotateY, float rotateZ) {
        poseStack.translate(side * translateX, translateY, translateZ);
        poseStack.mulPose(Axis.XP.rotationDegrees(rotateX));
        poseStack.mulPose(Axis.YP.rotationDegrees(side * rotateY));
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * rotateZ));
    }

    private static final class TransformSettings {
        private final NumberSetting scaleX;
        private final NumberSetting scaleY;
        private final NumberSetting scaleZ;
        private final NumberSetting positionX;
        private final NumberSetting positionY;
        private final NumberSetting positionZ;
        private final NumberSetting rotationX;
        private final NumberSetting rotationY;
        private final NumberSetting rotationZ;

        private TransformSettings(String prefix, SettingVisibility enabled) {
            scaleX = new NumberSetting(prefix + " Scale X", 1.0, 0.0, 5.0, 0.1, enabled);
            scaleY = new NumberSetting(prefix + " Scale Y", 1.0, 0.0, 5.0, 0.1, enabled);
            scaleZ = new NumberSetting(prefix + " Scale Z", 1.0, 0.0, 5.0, 0.1, enabled);
            positionX = new NumberSetting(prefix + " Position X", 0.0, -3.0, 3.0, 0.1, enabled);
            positionY = new NumberSetting(prefix + " Position Y", 0.0, -3.0, 3.0, 0.1, enabled);
            positionZ = new NumberSetting(prefix + " Position Z", 0.0, -3.0, 3.0, 0.1, enabled);
            rotationX = new NumberSetting(prefix + " Rotation X", 0.0, -180.0, 180.0, 1.0, enabled);
            rotationY = new NumberSetting(prefix + " Rotation Y", 0.0, -180.0, 180.0, 1.0, enabled);
            rotationZ = new NumberSetting(prefix + " Rotation Z", 0.0, -180.0, 180.0, 1.0, enabled);
        }

        private void apply(PoseStack poseStack) {
            poseStack.mulPose(Axis.XP.rotationDegrees(rotationX.getValue().floatValue()));
            poseStack.mulPose(Axis.YP.rotationDegrees(rotationY.getValue().floatValue()));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rotationZ.getValue().floatValue()));
            poseStack.scale(scaleX.getValue().floatValue(), scaleY.getValue().floatValue(), scaleZ.getValue().floatValue());
            poseStack.translate(positionX.getValue().doubleValue(), positionY.getValue().doubleValue(), positionZ.getValue().doubleValue());
        }
    }
}
