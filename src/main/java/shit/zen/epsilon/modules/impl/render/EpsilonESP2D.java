package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.awt.Color;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import shit.zen.epsilon.modules.impl.EpsilonClientSetting;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's ESP 2D module to MC 1.20.1 / OpenZen.
 *
 * <p>Epsilon used Lumin's {@code RectRenderer}, {@code WorldToScreen} and a
 * friend/health manager. Here the boxes are drawn as one batched
 * {@code POSITION_COLOR} quad pass in {@link Render2DEvent}, using
 * {@link RenderUtil#drawQuad}. World-to-screen projection follows the same
 * matrix conventions as OpenZen's {@code ProjectionUtil}, but keeps the raw
 * camera depth so the original near-plane edge clipping can be reproduced.
 * Scoreboard health overrides are tracked locally from incoming packets.</p>
 */
public class EpsilonESP2D extends Module {

    public static EpsilonESP2D INSTANCE;

    private static final int[][] AABB_EDGES = {
            {0, 1}, {2, 3}, {4, 5}, {6, 7},
            {0, 2}, {1, 3}, {4, 6}, {5, 7},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting friends = new BooleanSetting("Friends", true);
    private final BooleanSetting creatures = new BooleanSetting("Creatures", false);
    private final BooleanSetting monsters = new BooleanSetting("Monsters", false);
    private final BooleanSetting ambients = new BooleanSetting("Ambients", false);
    private final BooleanSetting others = new BooleanSetting("Others", false);
    private final BooleanSetting renderHealth = new BooleanSetting("Render Health", true);
    private final NumberSetting healthBarWidth = new NumberSetting(
            "Health Bar Width", 2.0, 0.5, 6.0, 0.5, () -> renderHealth.getValue());
    private final BooleanSetting healthBarOutline = new BooleanSetting(
            "Health Bar Outline", true, () -> renderHealth.getValue());
    private final NumberSetting healthBarOutlineWidth = new NumberSetting(
            "Health Bar Outline Width", 1.0, 0.5, 3.0, 0.5,
            () -> renderHealth.getValue() && healthBarOutline.getValue());
    private final BooleanSetting renderBox = new BooleanSetting("Render Box", true);
    private final BooleanSetting boxOutline = new BooleanSetting(
            "Box Outline", true, () -> renderBox.getValue());

    private final ColorSetting playersColor = new ColorSetting("Players Color", new Color(0xFF9200));
    private final ColorSetting friendsColor = new ColorSetting("Friends Color", new Color(0x30FF00));
    private final ColorSetting creaturesColor = new ColorSetting("Creatures Color", new Color(0xA0A4A6));
    private final ColorSetting monstersColor = new ColorSetting("Monsters Color", new Color(0xFF0000));
    private final ColorSetting ambientsColor = new ColorSetting("Ambients Color", new Color(0x7B00FF));
    private final ColorSetting othersColor = new ColorSetting("Others Color", new Color(0xFF0062));
    private final ColorSetting healthColor = new ColorSetting(
            "Health Color", new Color(0x2FFF00), () -> renderHealth.getValue());

    private final Matrix4f projectionMatrix = new Matrix4f();
    private final Map<String, Integer> scoreboardHealth = new ConcurrentHashMap<>();
    private float partialTick;

    public EpsilonESP2D() {
        super("ESP 2D", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.scoreboardHealth.clear();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!event.isIncoming() || !(event.getPacket() instanceof ClientboundSetScorePacket packet)) {
            return;
        }
        String objective = packet.getObjectiveName();
        if (!"belowHealth".equalsIgnoreCase(objective) && !"health".equalsIgnoreCase(objective)) {
            return;
        }
        this.scoreboardHealth.put(packet.getOwner(), packet.getScore());
    }

    /** Snapshots the perspective projection while the level matrices are still bound. */
    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        this.projectionMatrix.set(RenderSystem.getProjectionMatrix());
        this.partialTick = event.partialTick();
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        float screenWidth = (float) mc.getWindow().getGuiScaledWidth();
        float screenHeight = (float) mc.getWindow().getGuiScaledHeight();
        Matrix4f matrix = event.guiGraphics().pose().last().pose();

        // Snapshot every state this pass mutates so a mid-frame failure cannot
        // leave the renderer in a broken state for subsequent frames.
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int prevBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int prevBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int prevBlendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int prevBlendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float[] prevShaderColor = RenderSystem.getShaderColor().clone();
        ShaderInstance prevShader = RenderSystem.getShader();

        BufferBuilder builder = Tesselator.getInstance().getBuilder();
        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

            for (Entity entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof LivingEntity livingEntity) || !shouldRender(livingEntity)) {
                    continue;
                }
                Vec3 renderPosition = livingEntity.getPosition(this.partialTick);
                AABB box = livingEntity.getBoundingBox()
                        .move(renderPosition.subtract(livingEntity.position()));
                float[] screenBounds = projectBox(box, screenWidth, screenHeight);
                if (screenBounds == null) {
                    continue;
                }
                float x = screenBounds[0];
                float y = screenBounds[1];
                float endX = screenBounds[2];
                float endY = screenBounds[3];

                if (renderBox.getValue()) {
                    if (boxOutline.getValue()) {
                        Color black = Color.BLACK;
                        addRect(builder, matrix, x - 1.0f, y, 1.5f, endY - y + 0.5f, black);
                        addRect(builder, matrix, x - 1.0f, y - 0.5f, endX - x + 1.5f, 1.0f, black);
                        addRect(builder, matrix, endX - 1.0f, y, 1.5f, endY - y + 0.5f, black);
                        addRect(builder, matrix, x - 1.0f, endY - 1.0f, endX - x + 1.5f, 1.5f, black);
                    }
                    drawSolidBox(builder, matrix, x, y, endX, endY, getEntityColor(livingEntity));
                }
                if (renderHealth.getValue()) {
                    drawHealthBar(builder, matrix, livingEntity, x, y, endY);
                }
            }

            BufferUploader.drawWithShader(builder.end());
        } finally {
            if (builder.building()) {
                builder.end().release();
            }
            if (prevBlend) {
                RenderSystem.enableBlend();
            } else {
                RenderSystem.disableBlend();
            }
            RenderSystem.blendFuncSeparate(
                    prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            RenderSystem.setShaderColor(
                    prevShaderColor[0], prevShaderColor[1], prevShaderColor[2], prevShaderColor[3]);
            RenderSystem.setShader(() -> prevShader);
        }
    }

    /** Returns {screenX, screenY, depth} for a world point, or null when behind the camera. */
    private float[] projectRaw(Vec3 world) {
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        Quaternionf inverseRotation = new Quaternionf(camera.rotation()).conjugate();
        Vector3f relative = new Vector3f(
                (float) (world.x - cameraPos.x),
                (float) (world.y - cameraPos.y),
                (float) (world.z - cameraPos.z));
        relative.rotate(inverseRotation);

        // OpenGL camera space looks down -Z; OpenZen's projection convention also flips X.
        float depth = relative.z();
        Vector4f clip = new Vector4f(-relative.x(), relative.y(), -depth, 1.0f);
        this.projectionMatrix.transform(clip);
        if (!(clip.w() > 0.0f)) {
            return null;
        }
        float ndcX = clip.x() / clip.w();
        float ndcY = clip.y() / clip.w();
        if (!Float.isFinite(ndcX) || !Float.isFinite(ndcY)) {
            return null;
        }
        float screenWidth = (float) mc.getWindow().getGuiScaledWidth();
        float screenHeight = (float) mc.getWindow().getGuiScaledHeight();
        return new float[]{
                (1.0f + ndcX) * 0.5f * screenWidth,
                (1.0f - ndcY) * 0.5f * screenHeight,
                depth
        };
    }

    private float[] projectBox(AABB box, float screenWidth, float screenHeight) {
        Vec3[] vertices = new Vec3[8];
        float[][] projected = new float[8][];
        float[] bounds = {
                Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY
        };

        for (int vertex = 0; vertex < 8; vertex++) {
            Vec3 worldVertex = new Vec3(
                    (vertex & 1) == 0 ? box.minX : box.maxX,
                    (vertex & 2) == 0 ? box.minY : box.maxY,
                    (vertex & 4) == 0 ? box.minZ : box.maxZ);
            float[] point = projectRaw(worldVertex);
            vertices[vertex] = worldVertex;
            projected[vertex] = point;
            if (point != null && point[2] >= GameRenderer.PROJECTION_Z_NEAR) {
                includeProjected(bounds, point);
            }
        }

        // An AABB close to the camera crosses the near plane; include edge intersections.
        for (int[] edge : AABB_EDGES) {
            float[] first = projected[edge[0]];
            float[] second = projected[edge[1]];
            if (first == null || second == null) {
                continue;
            }
            boolean firstVisible = first[2] >= GameRenderer.PROJECTION_Z_NEAR;
            boolean secondVisible = second[2] >= GameRenderer.PROJECTION_Z_NEAR;
            if (firstVisible == secondVisible) {
                continue;
            }
            float deltaDepth = second[2] - first[2];
            if (deltaDepth == 0.0f) {
                continue;
            }
            double progress = (GameRenderer.PROJECTION_Z_NEAR - first[2]) / deltaDepth;
            Vec3 clipped = vertices[edge[0]].lerp(vertices[edge[1]], progress);
            includeProjected(bounds, projectRaw(clipped));
        }

        if (!Float.isFinite(bounds[0])
                || bounds[2] < 0.0f || bounds[3] < 0.0f
                || bounds[0] > screenWidth || bounds[1] > screenHeight) {
            return null;
        }
        bounds[0] = Mth.clamp(bounds[0], 0.0f, screenWidth);
        bounds[1] = Mth.clamp(bounds[1], 0.0f, screenHeight);
        bounds[2] = Mth.clamp(bounds[2], 0.0f, screenWidth);
        bounds[3] = Mth.clamp(bounds[3], 0.0f, screenHeight);
        return bounds;
    }

    private void includeProjected(float[] bounds, float[] projected) {
        if (projected == null || !Float.isFinite(projected[0]) || !Float.isFinite(projected[1])) {
            return;
        }
        bounds[0] = Math.min(bounds[0], projected[0]);
        bounds[1] = Math.min(bounds[1], projected[1]);
        bounds[2] = Math.max(bounds[2], projected[0]);
        bounds[3] = Math.max(bounds[3], projected[1]);
    }

    private boolean shouldRender(Entity entity) {
        if (mc.player == null || !entity.isAlive() || entity.isSpectator()) {
            return false;
        }
        if (entity instanceof Player player) {
            if (entity == mc.player) {
                return false;
            }
            // Epsilon routes friend OR same-team players through the Friends setting.
            // getEntityColor keeps the raw friend list, exactly as upstream does.
            if (EpsilonClientSetting.INSTANCE != null
                    && EpsilonClientSetting.INSTANCE.isFriendly(player)) {
                return friends.getValue();
            }
            return players.getValue();
        }
        MobCategory category = entity.getType().getCategory();
        return switch (category) {
            case CREATURE, WATER_CREATURE, AXOLOTLS, UNDERGROUND_WATER_CREATURE -> creatures.getValue();
            case MONSTER -> monsters.getValue();
            case AMBIENT, WATER_AMBIENT -> ambients.getValue();
            default -> others.getValue();
        };
    }

    private Color getEntityColor(LivingEntity entity) {
        if (entity instanceof Player player) {
            if (isAlly(player)) {
                return friendsColor.getValue();
            }
            return playersColor.getValue();
        }
        MobCategory category = entity.getType().getCategory();
        return switch (category) {
            case CREATURE, WATER_CREATURE, AXOLOTLS, UNDERGROUND_WATER_CREATURE -> creaturesColor.getValue();
            case MONSTER -> monstersColor.getValue();
            case AMBIENT, WATER_AMBIENT -> ambientsColor.getValue();
            default -> othersColor.getValue();
        };
    }

    /** Allies are players registered in Epsilon's friend list. */
    private boolean isAlly(Player player) {
        return EpsilonFriendManager.isFriend(player);
    }

    private float getHealth(LivingEntity entity) {
        Integer scoreHealth = this.scoreboardHealth.get(entity.getName().getString());
        return scoreHealth == null
                ? entity.getHealth() + entity.getAbsorptionAmount()
                : scoreHealth.floatValue();
    }

    private void addRect(BufferBuilder builder, Matrix4f matrix, float x, float y,
                         float width, float height, Color color) {
        RenderUtil.drawQuad(builder, matrix, x, y, x + width, y + height, color);
    }

    private void drawSolidBox(BufferBuilder builder, Matrix4f matrix,
                              float x, float y, float endX, float endY, Color color) {
        addRect(builder, matrix, x - 0.5f, y, 0.5f, endY - y, color);
        addRect(builder, matrix, x, endY - 0.5f, endX - x, 0.5f, color);
        addRect(builder, matrix, x - 0.5f, y, endX - x + 0.5f, 0.5f, color);
        addRect(builder, matrix, endX - 0.5f, y, 0.5f, endY - y, color);
    }

    private void drawHealthBar(BufferBuilder builder, Matrix4f matrix,
                               LivingEntity entity, float x, float y, float endY) {
        float height = endY - y;
        if (height <= 0.0f) {
            return;
        }
        float maxHealth = Math.max(1.0f,
                entity.getMaxHealth() + Math.max(0.0f, entity.getAbsorptionAmount()));
        float healthRatio = Mth.clamp(getHealth(entity) / maxHealth, 0.0f, 1.0f);
        float fillY = endY - height * healthRatio;

        float distanceScale = height / 45.0f;
        float width = this.healthBarWidth.getValue().floatValue() * distanceScale;
        float gap = 3.0f * distanceScale;
        float outlineWidth = this.healthBarOutline.getValue()
                ? this.healthBarOutlineWidth.getValue().floatValue() * distanceScale : 0.0f;
        float barX = x - gap - outlineWidth - width;

        if (this.healthBarOutline.getValue()) {
            addRect(builder, matrix, barX - outlineWidth, y - outlineWidth,
                    width + outlineWidth * 2.0f, height + outlineWidth * 2.0f, Color.BLACK);
        } else {
            addRect(builder, matrix, barX, y, width, height, Color.BLACK);
        }
        addRect(builder, matrix, barX, fillY, width, endY - fillY, this.healthColor.getValue());
    }
}
