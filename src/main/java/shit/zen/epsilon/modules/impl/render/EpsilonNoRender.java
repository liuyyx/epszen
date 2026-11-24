package shit.zen.epsilon.modules.impl.render;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.RenderEntityEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.MultiSelectSetting;

/**
 * Port of Epsilon's No Render module.
 *
 * <p>Only the entity-related settings are portable: OpenZen's
 * {@code LivingEntityRendererPatch} exposes a cancellable render event and its
 * {@code ConnectionPatch} exposes a cancellable inbound packet event. The
 * overlay / HUD / world settings of the original were pure Mixin hooks with no
 * 1.20.1 equivalent in OpenZen and are intentionally omitted.</p>
 */
public class EpsilonNoRender extends Module {

    public static EpsilonNoRender INSTANCE;

    /** Entity type resource locations, e.g. {@code minecraft:creeper}. */
    public final MultiSelectSetting entities = new MultiSelectSetting("Entities", entityTypeOptions());
    public final BooleanSetting dropSpawnPacket = new BooleanSetting("Drop Spawn Packet", false);
    public final BooleanSetting noDeadEntities = new BooleanSetting("No Dead Entities", false);
    public final BooleanSetting enchantGlint = new BooleanSetting("Enchant Glint", false);

    public EpsilonNoRender() {
        super("No Render", Category.RENDER);
        INSTANCE = this;
    }

    private static String[] entityTypeOptions() {
        return BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                .map(ResourceLocation::toString)
                .toArray(String[]::new);
    }

    public boolean noEntity(EntityType<?> entityType) {
        if (!isEnabled() || entityType == null) {
            return false;
        }
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(entityType);
        return key != null && this.entities.isSelected(key.toString());
    }

    /**
     * {@code RenderEntityEvent.Post} is the event fired at the HEAD of
     * {@code LivingEntityRenderer.render} by OpenZen's patch and is the one
     * whose cancellation actually suppresses the draw.
     */
    @EventTarget
    public void onRenderEntity(RenderEntityEvent.Post event) {
        Entity entity = event.getEntity();
        // Source checks LivingEntityRenderState.deathTime > 0; 1.20.1 exposes
        // the same counter directly on LivingEntity.
        boolean dead = this.noDeadEntities.getValue()
                && entity instanceof LivingEntity living
                && living.deathTime > 0;
        if (dead || noEntity(entity.getType())) {
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!this.dropSpawnPacket.getValue()) {
            return;
        }
        if (event.getPacket() instanceof ClientboundAddEntityPacket packet && noEntity(packet.getType())) {
            event.setCancelled(true);
        }
    }
}
