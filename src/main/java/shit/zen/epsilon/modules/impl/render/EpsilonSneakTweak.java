package shit.zen.epsilon.modules.impl.render;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.world.entity.Entity;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * Port of Epsilon's Sneak Tweak module to MC 1.20.1 / OpenZen.
 *
 * <p>The original module is a state holder for three Epsilon mixins: one
 * overrides the crouching eye height on {@code Avatar.getDefaultDimensions},
 * one rewrites the {@code Camera.tick} eye-height smoothing constant and snaps
 * the camera on pose transitions, and one strips the server's POSE value from
 * incoming {@code ClientboundSetEntityDataPacket}s for the local player.</p>
 *
 * <p>Only the last one has a 1.20.1 OpenZen equivalent: {@link ReceivePacketEvent}
 * is dispatched on the client thread, so the packet can be filtered and applied
 * exactly as in the original. OpenZen has no hook for {@code getDefaultDimensions},
 * {@code Camera.tick}, or the eye-height lerp constant; its {@code SneakEvent} is
 * fired from {@code Entity.push} for entity-push cancellation and carries no eye
 * data. The dimension/camera half of the module is therefore deliberately not
 * emulated with field reflection — see the port report.</p>
 *
 * <p>The settings and the three original accessors are kept verbatim so that a
 * future patch can consume them without another config migration.</p>
 */
public class EpsilonSneakTweak extends Module {

    public static EpsilonSneakTweak INSTANCE;

    private static final String MODE_DEFAULT = "Default";
    private static final String MODE_CUSTOM = "Custom";
    private static final String MODE_PRE_1_14 = "Pre_1_14";
    private static final String MODE_PRE_1_9 = "Pre_1_9";

    public final BooleanSetting smoothing = new BooleanSetting("Smoothing", true);

    public final NumberSetting speedPercentage = new NumberSetting(
            "Speed Percentage", 100, 25, 300, 1,
            () -> smoothing.getValue()
    );

    public final ModeSetting sneakingEyeHeight = new ModeSetting(
            "Sneaking Eye Height", MODE_DEFAULT, MODE_CUSTOM, MODE_PRE_1_14, MODE_PRE_1_9
    ) {
        @Override
        public void onChanged(String previous, String current) {
            super.onChanged(previous, current);
            refreshPlayerDimensions();
        }
    }.withDefault(MODE_DEFAULT);

    public final NumberSetting customSneakingEyeHeight = new NumberSetting(
            "Custom Sneaking Eye Height", 1.27, 0.0, 1.8, 0.01,
            () -> sneakingEyeHeight.is(MODE_CUSTOM)
    ) {
        @Override
        public void onChanged(Number previous, Number current) {
            super.onChanged(previous, current);
            refreshPlayerDimensions();
        }
    };

    public final BooleanSetting thirdPersonEyeHeight = new BooleanSetting("Third Person Eye Height", false) {
        @Override
        public void onChanged(Boolean previous, Boolean current) {
            super.onChanged(previous, current);
            refreshPlayerDimensions();
        }
    };

    public EpsilonSneakTweak() {
        super("Sneak Tweak", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        refreshPlayerDimensions();
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        refreshPlayerDimensions();
    }

    /**
     * Original accessor for the modified {@code Camera.tick} lerp constant.
     * No OpenZen patch currently consumes it.
     */
    public float getCameraSmoothingModifier(float defaultModifier) {
        if (this.isEnabled() && this.smoothing.getValue()) {
            return defaultModifier * (this.speedPercentage.getValue().floatValue() / 100.0f);
        }
        return defaultModifier;
    }

    /** Original accessor for the camera snap on standing/crouching transitions. */
    public boolean shouldSnapCameraEyeHeight() {
        return this.isEnabled() && !this.smoothing.getValue();
    }

    /** Original accessor for the crouching eye-height override. */
    public float modifySneakingEyeHeight(float height) {
        if (mc != null && mc.options != null
                && (mc.options.getCameraType().isFirstPerson() || this.thirdPersonEyeHeight.getValue())) {
            if (this.sneakingEyeHeight.is(MODE_CUSTOM)) {
                return this.customSneakingEyeHeight.getValue().floatValue();
            }
            if (this.sneakingEyeHeight.is(MODE_PRE_1_14)) {
                return 1.42f;
            }
            if (this.sneakingEyeHeight.is(MODE_PRE_1_9)) {
                return 1.54f;
            }
        }
        return height;
    }

    private void refreshPlayerDimensions() {
        if (mc != null && mc.player != null) {
            mc.player.refreshDimensions();
        }
    }

    /**
     * Equivalent of Epsilon's {@code hookSneakTweakSetEntityData}: drop the
     * server-synced pose of the local player so it cannot override the client's
     * crouch pose while the eye-height override is active.
     */
    @EventTarget
    public void onReceivePacket(ReceivePacketEvent event) {
        if (!this.isEnabled() || event.isCancelled()
                || mc == null || mc.player == null || mc.level == null) {
            return;
        }

        Packet<ClientGamePacketListener> packet = event.getPacket();
        if (!(packet instanceof ClientboundSetEntityDataPacket entityDataPacket)
                || entityDataPacket.id() != mc.player.getId()) {
            return;
        }

        List<DataValue<?>> items = entityDataPacket.packedItems();
        List<DataValue<?>> filtered = new ArrayList<>(items.size());
        boolean removedPose = false;
        for (DataValue<?> item : items) {
            if (item.serializer() == EntityDataSerializers.POSE) {
                removedPose = true;
                continue;
            }
            filtered.add(item);
        }
        if (!removedPose) {
            return;
        }

        Entity entity = mc.level.getEntity(entityDataPacket.id());
        if (entity != null && !filtered.isEmpty()) {
            entity.getEntityData().assignValues(filtered);
        }
        event.setCancelled(true);
    }
}
