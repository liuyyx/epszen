package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.RenderEntityEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon Chams port.
 *
 * <p>Epsilon 26.2 replaced the renderer's submit nodes with a custom Lumin
 * pipeline (depth func GREATER_THAN_OR_EQUAL, no cull, alpha cutout). 1.20.1 has
 * no submit-node API, so this port reproduces the visible result instead: the
 * normal living-entity draw is cancelled through {@link RenderEntityEvent.Post}
 * and the entity model is submitted again in {@link RenderEvent} with a custom
 * {@link RenderType} whose depth test is GEQUAL (visible through geometry) and
 * whose culling is disabled. The original entity texture is kept, so models keep
 * their vanilla look, exactly like the source module's ENTITY_SNIPPET pipeline.</p>
 */
public class EpsilonChams extends Module {

    public static EpsilonChams INSTANCE;

    public final BooleanSetting players = new BooleanSetting("Players", true);
    public final BooleanSetting self = new BooleanSetting("Self", true, players::getValue);
    public final BooleanSetting friends = new BooleanSetting("Friends", true);
    public final BooleanSetting crystals = new BooleanSetting("Crystals", true);
    public final BooleanSetting chests = new BooleanSetting("Chests", true);
    public final BooleanSetting creatures = new BooleanSetting("Creatures", false);
    public final BooleanSetting monsters = new BooleanSetting("Monsters", false);
    public final BooleanSetting ambients = new BooleanSetting("Ambients", false);
    public final BooleanSetting others = new BooleanSetting("Others", false);

    private static final Color CRYSTAL_TOP = new Color(190, 240, 255, 140);
    private static final Color CRYSTAL_BOTTOM = new Color(80, 140, 255, 90);

    private final Map<ResourceLocation, RenderType> renderTypes = new HashMap<>();
    private final Set<RenderType> createdTypes = Collections.newSetFromMap(new IdentityHashMap<>());

    public EpsilonChams() {
        super("Chams", Category.RENDER);
        INSTANCE = this;
    }

    /** Memoized equivalent of the source module's {@code TYPE.apply(texture)}. */
    public RenderType getRenderType(ResourceLocation texture) {
        RenderType type = renderTypes.get(texture);
        if (type == null) {
            type = createChamsRenderType(texture);
            renderTypes.put(texture, type);
            createdTypes.add(type);
        }
        return type;
    }

    /** 1.20.1 has no pipeline field, so identity of our own created types is used. */
    public boolean isChamsRenderType(RenderType renderType) {
        return createdTypes.contains(renderType);
    }

    /**
     * Same target filter as the source module, with allies resolved through
     * EpsilonClientSetting.isFriendly (friend list or the Teams setting).
     */
    public boolean isValidEntity(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (entity instanceof Player player) {
            if (player == mc.player && !self.getValue()) {
                return false;
            }
            if (isFriendly(player)) {
                return friends.getValue();
            }
            return players.getValue();
        }
        if (entity instanceof EndCrystal) {
            return crystals.getValue();
        }

        MobCategory category = entity.getType().getCategory();
        if (category == MobCategory.CREATURE || category == MobCategory.WATER_CREATURE
                || category == MobCategory.AXOLOTLS || category == MobCategory.UNDERGROUND_WATER_CREATURE) {
            return creatures.getValue();
        }
        if (category == MobCategory.MONSTER) {
            return monsters.getValue();
        }
        if (category == MobCategory.AMBIENT || category == MobCategory.WATER_AMBIENT) {
            return ambients.getValue();
        }
        return others.getValue();
    }

    private boolean isFriendly(Player player) {
        return EpsilonClientSetting.INSTANCE != null && EpsilonClientSetting.INSTANCE.isFriendly(player);
    }

    /**
     * {@code RenderEntityEvent.Post} fires at the HEAD of LivingEntityRenderer.render
     * and is the event whose cancellation suppresses the vanilla draw.
     */
    @EventTarget
    public void onRenderEntity(RenderEntityEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity instanceof LivingEntity && isValidEntity(entity)
                && event.getEntityRenderer() instanceof LivingEntityRenderer) {
            event.setCancelled(true);
        }
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        PoseStack poseStack = event.poseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        float partialTick = event.partialTick();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!isValidEntity(entity)) {
                continue;
            }
            if (entity instanceof LivingEntity living) {
                renderLiving(living, partialTick, camera, poseStack, buffer);
            } else if (entity instanceof EndCrystal crystal) {
                renderCrystal(crystal, camera, poseStack);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void renderLiving(LivingEntity entity, float partialTick, Vec3 camera,
                              PoseStack poseStack, MultiBufferSource.BufferSource buffer) {
        if (!(mc.getEntityRenderDispatcher().getRenderer(entity) instanceof LivingEntityRenderer renderer)) {
            return;
        }
        EntityModel<LivingEntity> model = (EntityModel<LivingEntity>) renderer.getModel();
        RenderType type = getRenderType(renderer.getTextureLocation(entity));
        VertexConsumer consumer = buffer.getBuffer(type);

        Vec3 position = entity.getPosition(partialTick);
        float bodyYaw = Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
        float headYawDelta = Mth.rotLerp(partialTick, entity.yHeadRotO, entity.yHeadRot) - bodyYaw;
        float pitch = Mth.lerp(partialTick, entity.xRotO, entity.getXRot());
        float limbSwing = entity.walkAnimation.position(partialTick);
        float limbSpeed = entity.walkAnimation.speed(partialTick);

        poseStack.pushPose();
        poseStack.translate(position.x - camera.x, position.y - camera.y, position.z - camera.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0f - bodyYaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.scale(-1.0f, -1.0f, 1.0f);
        poseStack.translate(0.0f, -1.501f, 0.0f);

        model.prepareMobModel(entity, limbSwing, limbSpeed, partialTick);
        model.attackTime = entity.getAttackAnim(partialTick);
        model.setupAnim(entity, limbSwing, limbSpeed, entity.tickCount + partialTick, headYawDelta, pitch);
        model.renderToBuffer(poseStack, consumer, 0xF000F0,
                LivingEntityRenderer.getOverlayCoords(entity, 0.0f), 1.0f, 1.0f, 1.0f, 1.0f);

        poseStack.popPose();
        buffer.endBatch(type);
    }

    /**
     * EndCrystalRenderer keeps its model parts private and 1.20.1 has no submit
     * hook to replace them, so crystals get a depth-independent coloured volume
     * instead of the textured Lumin pipeline.
     */
    private void renderCrystal(EndCrystal crystal, Vec3 camera, PoseStack poseStack) {
        AABB box = crystal.getBoundingBox().move(-camera.x, -camera.y, -camera.z);
        RenderSystem.disableDepthTest();
        try {
            RenderUtil.drawFilledColoredBox(box, poseStack, CRYSTAL_TOP, CRYSTAL_BOTTOM);
        } finally {
            RenderSystem.enableDepthTest();
        }
    }

    private static RenderType createChamsRenderType(ResourceLocation texture) {
        return RenderType.create(
                "epsilon_entity_chams",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.TRIANGLES,
                256,
                true,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(
                                GameRenderer::getRendertypeEntityCutoutNoCullShader))
                        .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                        .setLightmapState(new RenderStateShard.LightmapStateShard(true))
                        .setOverlayState(new RenderStateShard.OverlayStateShard(true))
                        .setDepthTestState(new RenderStateShard.DepthTestStateShard("gequal", GL11.GL_GEQUAL))
                        .setCullState(new RenderStateShard.CullStateShard(false))
                        .setWriteMaskState(new RenderStateShard.WriteMaskStateShard(true, true))
                        .createCompositeState(true));
    }
}
