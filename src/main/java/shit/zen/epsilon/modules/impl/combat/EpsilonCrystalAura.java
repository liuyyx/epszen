package shit.zen.epsilon.modules.impl.combat;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import shit.zen.epsilon.util.FindItemResult;
import shit.zen.epsilon.util.InvUtils;
import shit.zen.epsilon.util.KeybindUtils;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of Epsilon's Crystal Aura.
 *
 * <p>Placement and breaking are driven by the client crosshair ({@code mc.hitResult}),
 * exactly as in the source module. Epsilon's {@code RightClickEvent} does not exist in
 * OpenZen, so the vanilla use-item packets are cancelled on {@link PacketEvent} instead;
 * packets produced by this module's own placement are excluded via {@code placingCrystal}.</p>
 */
public class EpsilonCrystalAura extends Module {

    public static EpsilonCrystalAura INSTANCE;

    private final NumberSetting activateKey = new NumberSetting("Activate Key", GLFW.GLFW_KEY_UNKNOWN, -8, 348, 1);
    private final NumberSetting placeDelay = new NumberSetting("Place Delay", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting breakDelay = new NumberSetting("Break Delay", 0.0, 0.0, 20.0, 1.0);
    private final NumberSetting placeChance = new NumberSetting("Place Chance", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting breakChance = new NumberSetting("Break Chance", 100.0, 0.0, 100.0, 1.0);
    private final BooleanSetting stopOnKill = new BooleanSetting("Stop on Kill", false);
    private final BooleanSetting fakePunch = new BooleanSetting("Fake Punch", false);
    private final BooleanSetting clickSimulation = new BooleanSetting("Click Simulation", false);
    private final BooleanSetting damageTick = new BooleanSetting("Damage Tick", false);
    private final BooleanSetting antiWeakness = new BooleanSetting("Anti-Weakness", false);
    private final BooleanSetting strictAirCheck = new BooleanSetting("Strict Air Check", false);
    private final NumberSetting particleChance = new NumberSetting("Particle Chance", 20.0, 0.0, 100.0, 1.0);
    private final BooleanSetting swingHand = new BooleanSetting("Swing Hand", true);

    private int placeClock;
    private int breakClock;
    private boolean placingCrystal;
    public boolean crystalling;

    public EpsilonCrystalAura() {
        super("Crystal Aura", Category.COMBAT);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetClocks();
        crystalling = false;
        placingCrystal = false;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetClocks();
        crystalling = false;
        placingCrystal = false;
    }

    public void resetClocks() {
        this.placeClock = 0;
        this.breakClock = 0;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) return;

        boolean dontPlace = this.placeClock != 0;
        boolean dontBreak = this.breakClock != 0;

        if (stopOnKill.getValue() && isDeadBodyNearby()) return;

        int randomInt = randomInt(1, 100);

        if (dontPlace) --this.placeClock;
        if (dontBreak) --this.breakClock;

        if (mc.player.isUsingItem()) return;
        if (damageTick.getValue() && damageTickCheck()) return;

        if (activateKey.getValue().intValue() != KeybindUtils.NONE
                && !KeybindUtils.isPressed(activateKey.getValue().intValue())) {
            resetClocks();
            crystalling = false;
            return;
        }

        crystalling = true;
        if (!mc.player.getMainHandItem().is(Items.END_CRYSTAL)) return;

        HitResult crosshair = mc.hitResult;

        if (crosshair instanceof BlockHitResult hit) {
            BlockPos supportPos = hit.getBlockPos();
            boolean validSupport = mc.level.getBlockState(supportPos).is(Blocks.OBSIDIAN)
                    || mc.level.getBlockState(supportPos).is(Blocks.BEDROCK);
            if (!dontPlace
                    && randomInt <= placeChance.getValue().intValue()
                    && validSupport
                    && canPlaceCrystalAssumeObsidian(supportPos)) {

                if (clickSimulation.getValue()) {
                    KeyMapping.click(mc.options.keyUse.getDefaultKey());
                }

                BlockHitResult placeHit = hit;
                if (hit.getDirection() != Direction.UP) {
                    placeHit = new BlockHitResult(
                            Vec3.atCenterOf(supportPos).add(0.0, 0.5, 0.0),
                            Direction.UP,
                            supportPos,
                            false
                    );
                }

                InteractionResult result;
                this.placingCrystal = true;
                try {
                    result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, placeHit);
                } finally {
                    this.placingCrystal = false;
                }
                if (result.consumesAction()) {
                    swing(InteractionHand.MAIN_HAND);
                }

                if (fakePunch.getValue() && randomInt <= particleChance.getValue().intValue()
                        && hit.getDirection() == Direction.UP) {
                    mc.player.swing(InteractionHand.MAIN_HAND);
                }

                this.placeClock = placeDelay.getValue().intValue();
            }
        }

        randomInt = randomInt(1, 100);

        if (crosshair instanceof EntityHitResult hit) {
            if (!dontBreak && randomInt <= breakChance.getValue().intValue()) {
                Entity entity = hit.getEntity();

                if (!(fakePunch.getValue() || entity instanceof EndCrystal || entity instanceof Slime)) {
                    return;
                }

                int prevSlot = mc.player.getInventory().selected;
                boolean swappedForWeakness = false;

                if ((entity instanceof EndCrystal || entity instanceof Slime)
                        && antiWeakness.getValue() && cantBreakCrystal()) {
                    swappedForWeakness = selectSword();
                }

                if (clickSimulation.getValue()) {
                    KeyMapping.click(mc.options.keyAttack.getDefaultKey());
                }
                mc.gameMode.attack(mc.player, entity);
                swing(InteractionHand.MAIN_HAND);

                this.breakClock = breakDelay.getValue().intValue();

                if (antiWeakness.getValue() && swappedForWeakness) {
                    InvUtils.swap(prevSlot, false);
                }
            }
        }
    }

    /**
     * OpenZen has no right-click event; cancelling the outgoing use-item packets is the
     * 1.20.1 equivalent of the source module's {@code RightClickEvent.cancel()}.
     */
    @EventTarget
    public void onPacket(PacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null) return;
        if (event.isCancelled() || event.isIncoming() || this.placingCrystal) return;

        Packet<?> packet = event.getPacket();
        if (!(packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundUseItemOnPacket)) return;
        if (!mc.mouseHandler.isRightPressed()) return;
        if (!mc.player.getMainHandItem().is(Items.END_CRYSTAL)) return;

        if (mc.hitResult instanceof BlockHitResult hit) {
            BlockPos supportPos = hit.getBlockPos();
            if ((mc.level.getBlockState(supportPos).is(Blocks.OBSIDIAN)
                    || mc.level.getBlockState(supportPos).is(Blocks.BEDROCK))
                    && canPlaceCrystalAssumeObsidian(supportPos)) {
                event.setCancelled(true);
            }
        }
    }

    private void swing(InteractionHand hand) {
        if (swingHand.getValue()) {
            mc.player.swing(hand);
        } else if (mc.getConnection() != null) {
            mc.getConnection().send(new ServerboundSwingPacket(hand));
        }
    }

    private boolean selectSword() {
        FindItemResult sword = InvUtils.findInHotbar(stack -> stack.is(ItemTags.SWORDS));
        if (!sword.found()) return false;
        InvUtils.swap(sword.slot(), false);
        return true;
    }

    private boolean canPlaceCrystalAssumeObsidian(BlockPos supportPos) {
        BlockPos crystalPos = supportPos.above();
        if (!mc.level.getBlockState(crystalPos).isAir()) return false;
        if (strictAirCheck.getValue() && !mc.level.getBlockState(crystalPos.above()).isAir()) return false;
        AABB box = new AABB(
                crystalPos.getX(), crystalPos.getY(), crystalPos.getZ(),
                crystalPos.getX() + 1, crystalPos.getY() + 2, crystalPos.getZ() + 1
        );
        return mc.level.getEntities(null, box).isEmpty();
    }

    private boolean cantBreakCrystal() {
        MobEffectInstance weakness = mc.player.getEffect(MobEffects.WEAKNESS);
        MobEffectInstance strength = mc.player.getEffect(MobEffects.DAMAGE_BOOST);

        return weakness != null
                && (strength == null || strength.getAmplifier() <= weakness.getAmplifier())
                && !isToolLike(mc.player.getMainHandItem());
    }

    private boolean isToolLike(ItemStack stack) {
        return stack.is(ItemTags.SWORDS)
                || stack.is(ItemTags.AXES)
                || stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.SHOVELS)
                || stack.is(ItemTags.HOES);
    }

    private boolean isDeadBodyNearby() {
        for (Player player : mc.level.players()) {
            if (player == mc.player) continue;
            if (player.distanceToSqr(mc.player) > 36.0) continue;
            if (!player.isAlive() || player.deathTime > 0) {
                return true;
            }
        }
        return false;
    }

    private boolean damageTickCheck() {
        boolean found = mc.level.players().stream()
                .filter(p -> p != mc.player)
                .filter(p -> p.distanceToSqr(mc.player) < 36.0)
                .filter(p -> !p.onGround())
                .anyMatch(p -> p.hurtTime >= 2);

        if (!found) return false;

        return !(mc.hitResult instanceof EntityHitResult ehr && ehr.getEntity() instanceof Player);
    }

    private static int randomInt(int min, int max) {
        return min >= max ? min : ThreadLocalRandom.current().nextInt(min, max + 1);
    }
}
