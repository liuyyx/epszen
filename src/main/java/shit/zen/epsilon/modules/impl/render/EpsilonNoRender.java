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
 * Port of Epsilon 26.2's No Render. Setting names and defaults match the source class.
 *
 * <p>Supported settings are wired to real 1.20.1 suppressions: cancellable HEAD
 * injections into vanilla Gui / renderer methods, {@code @WrapInvoke} handlers
 * that discard one specific call, or the existing entity/packet events. The
 * hooks live in {@code shit.zen.patch} and are registered in {@code ZenClient}.</p>
 *
 * <p>Not portable to 1.20.1 (kept as settings for config parity, with no fake
 * implementation):</p>
 * <ul>
 *   <li>{@code caveCulling}: 26.2 calls {@code LevelExtractor.allChanged()} to rebuild
 *       every chunk section when its cave-culling state changes. 1.20.1 has no
 *       LevelExtractor, no cave-visibility state machine and no chunk-section
 *       invalidation entry point that could reproduce it.</li>
 *   <li>{@code textureRotations}: also driven solely by {@code allChanged()} in 26.2;
 *       1.20.1 has no per-block texture-rotation renderer or state to invalidate.</li>
 *   <li>{@code liquidOverlay}: vanilla water screens are suppressed; arbitrary
 *       Forge fluid-type overlays are extension-driven and have no common
 *       cancellable hook in 1.20.1.</li>
 *   <li>{@code title}: incoming title/subtitle packets are blocked, and enabling the
 *       setting clears any title already on screen via {@code Gui.clear()}.</li>
 * </ul>
 */
public class EpsilonNoRender extends Module {

    public static EpsilonNoRender INSTANCE;

    // Overlay
    public final BooleanSetting portalOverlay = new BooleanSetting("Portal Overlay", false);
    public final BooleanSetting spyglassOverlay = new BooleanSetting("Spyglass Overlay", false);
    public final BooleanSetting nausea = new BooleanSetting("Nausea", false);
    public final BooleanSetting fireOverlay = new BooleanSetting("Fire Overlay", false);
    public final BooleanSetting liquidOverlay = new BooleanSetting("Liquid Overlay", false);
    public final BooleanSetting blockOverlay = new BooleanSetting("Block Overlay", true);
    public final BooleanSetting vignette = new BooleanSetting("Vignette", false);
    public final BooleanSetting totemAnimation = new BooleanSetting("Totem Animation", false);
    public final BooleanSetting eatParticles = new BooleanSetting("Eat Particles", false);
    public final BooleanSetting enchantGlint = new BooleanSetting("Enchant Glint", false);

    // HUD
    public final BooleanSetting bossBar = new BooleanSetting("Boss Bar", false);
    public final BooleanSetting scoreboard = new BooleanSetting("Scoreboard", false);
    public final BooleanSetting chat = new BooleanSetting("Chat", false);
    public final BooleanSetting crosshair = new BooleanSetting("Crosshair", false);
    public final BooleanSetting title = new BooleanSetting("Title", false) {
        @Override
        public void onChanged(Boolean previous, Boolean current) {
            super.onChanged(previous, current);
            if (Boolean.TRUE.equals(current) && isEnabled()) {
                clearTitles();
            }
        }
    };
    public final BooleanSetting heldItemName = new BooleanSetting("Held Item Name", false);
    public final BooleanSetting obfuscation = new BooleanSetting("Obfuscation", false);
    public final BooleanSetting potionIcons = new BooleanSetting("Potion Icons", false);

    // World
    public final BooleanSetting weather = new BooleanSetting("Weather", false);
    public final BooleanSetting worldBorder = new BooleanSetting("World Border", false);
    public final BooleanSetting blindness = new BooleanSetting("Blindness", false);
    public final BooleanSetting darkness = new BooleanSetting("Darkness", false);
    public final BooleanSetting fog = new BooleanSetting("Fog", false);
    public final BooleanSetting enchTableBook = new BooleanSetting("Ench Table Book", false);
    public final BooleanSetting signText = new BooleanSetting("Sign Text", false);
    public final BooleanSetting blockBreakOverlay = new BooleanSetting("Block Break Overlay", false);
    public final BooleanSetting beaconBeams = new BooleanSetting("Beacon Beams", false);
    public final BooleanSetting fallingBlocks = new BooleanSetting("Falling Blocks", false);
    public final BooleanSetting caveCulling = new BooleanSetting("Cave Culling", false);
    public final BooleanSetting mapMarkers = new BooleanSetting("Map Markers", false);
    public final BooleanSetting mapContents = new BooleanSetting("Map Contents", false);
    public final BooleanSetting bannerRender = new BooleanSetting("Banners", false);
    public final BooleanSetting fireworkExplosions = new BooleanSetting("Firework Explosions", false);
    public final BooleanSetting barrierInvis = new BooleanSetting("Barrier Invisibility", false);
    public final BooleanSetting textureRotations = new BooleanSetting("Texture Rotations", false);

    // Entity
    /** Entity type resource locations, e.g. {@code minecraft:creeper}. */
    public final MultiSelectSetting entities = new MultiSelectSetting("Entities", entityTypeOptions());
    public final BooleanSetting dropSpawnPacket = new BooleanSetting("Drop Spawn Packet", false);
    public final BooleanSetting noArmor = new BooleanSetting("No Armor", false);
    public final BooleanSetting noMobInSpawner = new BooleanSetting("No Mob In Spawner", false);
    public final BooleanSetting noDeadEntities = new BooleanSetting("No Dead Entities", false);
    public final BooleanSetting noNametags = new BooleanSetting("No Nametags", false);

    public EpsilonNoRender() {
        super("No Render", Category.RENDER);
        INSTANCE = this;
    }

    /** Clears a title that was already displayed before suppression began. */
    private void clearTitles() {
        if (mc != null && mc.gui != null) {
            mc.gui.clear();
        }
    }

    @Override
    protected void onEnable() {
        if (title.getValue()) {
            clearTitles();
        }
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
        if (!isEnabled()) {
            return;
        }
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
        if (!isEnabled() || !this.dropSpawnPacket.getValue()) {
            return;
        }
        if (event.getPacket() instanceof ClientboundAddEntityPacket packet && noEntity(packet.getType())) {
            event.setCancelled(true);
        }
    }
}
