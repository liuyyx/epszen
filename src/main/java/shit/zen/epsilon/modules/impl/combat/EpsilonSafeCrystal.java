package shit.zen.epsilon.modules.impl.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of Epsilon's Safe Crystal module.
 *
 * <p>Epsilon's {@code PlayerTickEvent.Pre} is mapped to OpenZen's {@link TickEvent}.
 * The original module already uses 1.20.1-compatible Minecraft APIs, so the
 * settings, cooldowns and attack/place branches are preserved as-is.</p>
 */
public class EpsilonSafeCrystal extends Module {

    public static EpsilonSafeCrystal INSTANCE;

    private final BooleanSetting autoBreak = new BooleanSetting("Auto Break", true);
    private final BooleanSetting autoPlace = new BooleanSetting("Auto Place", true);
    private final NumberSetting antiSuicide = new NumberSetting("Anti Suicide", 2.0, 1.0, 20.0, 0.5);

    private int attackCooldown = 0;
    private int placeCooldown = 0;

    private static final double MAX_ATTACK_DISTANCE = 3.6;

    public EpsilonSafeCrystal() {
        super("Safe Crystal", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        attackCooldown = 0;
        placeCooldown = 0;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        attackCooldown = 0;
        placeCooldown = 0;
        super.onDisable();
    }

    public String getInfo() {
        if (autoBreak.getValue() && autoPlace.getValue()) return "Break+Place";
        if (autoBreak.getValue()) return "Break";
        if (autoPlace.getValue()) return "Place";
        return "None";
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) return;

        if (autoBreak.getValue()) {
            handleAutoCrystalBreak();
        }

        if (autoPlace.getValue()) {
            handleAutoCrystalPlace();
        }
    }

    private void handleAutoCrystalBreak() {
        if (mc.player.getHealth() < antiSuicide.getValue().floatValue()) return;
        if (attackCooldown > 0) {
            attackCooldown--;
            return;
        }

        HitResult hit = mc.hitResult;
        if (!(hit instanceof EntityHitResult ehr)) return;

        if (!(ehr.getEntity() instanceof EndCrystal crystal)) return;

        if (mc.player.distanceTo(crystal) > MAX_ATTACK_DISTANCE) return;

        boolean playerHigherOrEqual = mc.player.getY() >= crystal.getY();

        if (playerHigherOrEqual) {
            Vec3 start = mc.player.getEyePosition();
            Vec3 end = crystal.position();

            BlockHitResult blockHit = mc.level.clip(new ClipContext(
                    start,
                    end,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    mc.player
            ));

            // A MISS means the ray hit no block (line of sight is clear); hitting a
            // block means the crystal is occluded. Return only when occluded.
            if (blockHit.getType() != HitResult.Type.MISS) {
                return;
            }
        }

        mc.gameMode.attack(mc.player, crystal);
        mc.player.swing(InteractionHand.MAIN_HAND);

        attackCooldown = 1 + (int) (Math.random() * 2);
    }

    private void handleAutoCrystalPlace() {
        if (placeCooldown > 0) {
            placeCooldown--;
            return;
        }

        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult bhr)) return;

        BlockPos base = bhr.getBlockPos();

        if (!mc.level.getBlockState(base).is(Blocks.OBSIDIAN)
                && !mc.level.getBlockState(base).is(Blocks.BEDROCK)) {
            return;
        }

        BlockPos above = base.above();

        if (!mc.level.getBlockState(above).isAir()) return;

        AABB box = new AABB(
                above.getX(), above.getY(), above.getZ(),
                above.getX() + 1, above.getY() + 2, above.getZ() + 1
        );

        if (!mc.level.getEntities(null, box).isEmpty()) {
            return;
        }

        InteractionHand crystalHand = getCrystalHand();
        if (crystalHand == null) return;

        mc.gameMode.useItemOn(
                mc.player,
                crystalHand,
                bhr
        );

        mc.player.swing(crystalHand);

        placeCooldown = 1 + (int) (Math.random() * 2);
    }

    private InteractionHand getCrystalHand() {
        if (mc.player.getMainHandItem().is(Items.END_CRYSTAL))
            return InteractionHand.MAIN_HAND;

        if (mc.player.getOffhandItem().is(Items.END_CRYSTAL))
            return InteractionHand.OFF_HAND;

        return null;
    }
}
