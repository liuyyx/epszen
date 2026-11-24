package shit.zen.epsilon.modules.impl.render;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.awt.Color;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.model.EntityModel;
import com.mojang.math.Axis;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.RenderEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.epsilon.modules.impl.combat.EpsilonAntiBot;
import shit.zen.render.FontRenderer;
import shit.zen.render.Fonts;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.utils.math.Vector2f;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.render.ProjectionUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Logout Spots module.
 *
 * <p>The receive-packet event records the last known position of every player when the server
 * removes them from the tab list, and removes that record when they join again. The snapshot is a
 * detached {@link RemotePlayer}; its frozen walk/attack pose is fed straight into the 1.20.1 player
 * model so the original "frozen last frame" look survives without a walk-animation mixin.</p>
 */
public class EpsilonLogoutSpots extends Module {

    public static EpsilonLogoutSpots INSTANCE;

    private enum RenderMode {
        Model,
        Box
    }

    private final BooleanSetting notifications = new BooleanSetting("Notifications", true);
    private final BooleanSetting ignoreBots = new BooleanSetting("Ignore Bots", true);
    private final ModeSetting renderMode = new ModeSetting("Render Mode",
            RenderMode.Model.name(), RenderMode.Box.name()).withDefault(RenderMode.Model.name());

    // Same Epsilon colour settings: the adapter persists the packed ARGB value.
    private final ColorSetting sideColor = new ColorSetting("Side Color", new Color(255, 255, 255, 25));
    private final ColorSetting lineColor = new ColorSetting("Line Color", new Color(255, 255, 255, 127));

    private final Map<UUID, CachedPlayer> playerCache = new ConcurrentHashMap<>();
    private final Map<UUID, LogoutPlayer> logoutCache = new ConcurrentHashMap<>();
    private final Map<UUID, Label> labels = new ConcurrentHashMap<>();

    // Keeps a snapshot usable across the entity-removal / player-info-removal packet batch,
    // while expiring players that left tracking range long before they logged out.
    private static final long CACHE_GRACE_MS = 200L;

    private final FontRenderer fontRenderer = Fonts.getRenderer("pingfang_sc_regular.ttf", 16.0f);
    private final Paint labelPaint = new Paint();

    private static final int LABEL_BACKGROUND = new Color(0, 0, 0, 153).getRGB();

    private static final float REFERENCE_PIXELS_PER_WORLD_UNIT = 20.0f;

    public EpsilonLogoutSpots() {
        super("Logout Spots", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        this.clearCaches();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        this.clearCaches();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        this.clearCaches();
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        this.clearCaches();
    }

    private void clearCaches() {
        this.playerCache.clear();
        this.logoutCache.clear();
        this.labels.clear();
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        Packet<?> packet = event.getPacket();
        if (!mc.isSameThread()) {
            mc.execute(() -> {
                if (mc.player == null || mc.level == null) {
                    return;
                }
                this.handlePacket(packet);
            });
            return;
        }
        this.handlePacket(packet);
    }

    private void handlePacket(Packet<?> packet) {
        if (packet instanceof ClientboundPlayerInfoUpdatePacket update) {
            if (update.actions().contains(Action.ADD_PLAYER)) {
                for (Entry entry : update.entries()) {
                    LogoutPlayer loggedOut = this.logoutCache.get(entry.profileId());
                    if (loggedOut == null) {
                        continue;
                    }
                    if (this.ignoreBots.getValue() && loggedOut.bot) {
                        continue;
                    }
                    if (this.notifications.getValue()) {
                        this.notify("logged back at", loggedOut);
                    }
                    this.logoutCache.remove(entry.profileId());
                }
            }
            this.playerCache.clear();
            return;
        }

        if (packet instanceof ClientboundPlayerInfoRemovePacket remove) {
            for (UUID profileId : remove.profileIds()) {
                CachedPlayer cached = this.playerCache.get(profileId);
                if (cached == null
                        || System.currentTimeMillis() - cached.lastSeenMillis() > CACHE_GRACE_MS) {
                    continue;
                }
                Player player = cached.player();
                boolean bot = isBot(player);
                if (this.ignoreBots.getValue() && bot) {
                    continue;
                }
                if (this.notifications.getValue()) {
                    this.notify("logged out at", player);
                }
                this.logoutCache.computeIfAbsent(profileId, ignored -> new LogoutPlayer(player, bot));
            }
            this.playerCache.clear();
        }
    }

    @EventTarget
    public void onTick(GameTickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Player player : mc.level.players()) {
            if (player == mc.player) {
                continue;
            }
            this.playerCache.put(player.getGameProfile().getId(), new CachedPlayer(player, now));
        }
        this.playerCache.entrySet().removeIf(entry -> now - entry.getValue().lastSeenMillis() > CACHE_GRACE_MS);
    }

    @EventTarget
    public void onRender(RenderEvent event) {
        if (mc.player == null || mc.level == null) {
            this.labels.clear();
            return;
        }
        this.labels.clear();
        ProjectionUtil.updateMatrices();

        PoseStack poseStack = event.poseStack();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        boolean boxMode = this.renderMode.is(RenderMode.Box.name());

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            for (Map.Entry<UUID, LogoutPlayer> entry : this.logoutCache.entrySet()) {
                LogoutPlayer ghost = entry.getValue();
                AABB bounds = ghost.getBoundingBox().move(-camera.x, -camera.y, -camera.z);
                if (boxMode) {
                    RenderUtil.drawFilledColoredBox(bounds, poseStack, this.sideColor.getValue(), this.sideColor.getValue());
                    RenderUtil.drawColoredBox(bounds, poseStack, this.lineColor.getValue(), this.lineColor.getValue());
                } else {
                    this.renderGhostModel(ghost, poseStack, this.sideColor.getValue(), event.partialTick());
                    RenderUtil.drawColoredBox(bounds, poseStack, this.lineColor.getValue(), this.lineColor.getValue());
                }

                Vec3 anchor = ghost.getPosition(event.partialTick())
                        .add(0.0, ghost.getBbHeight() + (ghost.isCrouching() ? 0.1 : 0.2), 0.0);
                Vector2f screen = ProjectionUtil.project(anchor.x, anchor.y, anchor.z);
                if (screen == null || !Float.isFinite(screen.x) || !Float.isFinite(screen.y)) {
                    continue;
                }
                Quaternionf viewRotation = new Quaternionf(mc.gameRenderer.getMainCamera().rotation()).conjugate();
                Vector3f cameraRelative = new Vector3f(
                        (float) (anchor.x - camera.x),
                        (float) (anchor.y - camera.y),
                        (float) (anchor.z - camera.z)).rotate(viewRotation);
                float depth = -cameraRelative.z();
                if (depth <= 0.05f) {
                    continue;
                }
                float projectionYScale = 1.0f / (float) Math.tan(Math.toRadians(mc.options.fov().get()) * 0.5f);
                float textScale = Mth.clamp(
                        mc.getWindow().getGuiScaledHeight() * projectionYScale
                                / (2.0f * depth * REFERENCE_PIXELS_PER_WORLD_UNIT) * 0.4f,
                        0.35f, 1.5f);
                String text = ghost.playerName + " "
                        + String.format(Locale.ROOT, "%.1f", ghost.getHealth() + ghost.getAbsorptionAmount())
                        + " X: " + (int) ghost.getX() + " Z: " + (int) ghost.getZ();
                this.labels.put(entry.getKey(), new Label(screen, text, textScale));
            }
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void renderGhostModel(LogoutPlayer ghost, PoseStack poseStack, Color tint, float partialTick) {
        EntityRenderer renderer = mc.getEntityRenderDispatcher().getRenderer(ghost);
        if (!(renderer instanceof LivingEntityRenderer livingRenderer)) {
            return;
        }
        EntityModel model = livingRenderer.getModel();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        RenderType renderType = RenderType.entityTranslucentEmissive(livingRenderer.getTextureLocation(ghost));

        poseStack.pushPose();
        try {
            poseStack.translate(ghost.getX() - camera.x, ghost.getY() - camera.y, ghost.getZ() - camera.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0f - ghost.getYRot()));
            poseStack.mulPose(Axis.XP.rotationDegrees(ghost.getXRot()));
            poseStack.scale(-1.0f, -1.0f, 1.0f);
            poseStack.translate(0.0f, -1.501f, 0.0f);

            model.prepareMobModel(ghost, ghost.walkPosition, ghost.walkSpeed, partialTick);
            model.attackTime = ghost.attackAnimation;
            model.setupAnim(ghost, ghost.walkPosition, ghost.walkSpeed,
                    ghost.tickCount, ghost.headYawDelta, ghost.pitch);
            VertexConsumer consumer = bufferSource.getBuffer(renderType);
            model.renderToBuffer(poseStack, consumer, 0xF000F0,
                    LivingEntityRenderer.getOverlayCoords(ghost, 0.0f),
                    tint.getRed() / 255.0f, tint.getGreen() / 255.0f,
                    tint.getBlue() / 255.0f, tint.getAlpha() / 255.0f);
        } finally {
            poseStack.popPose();
            bufferSource.endBatch(renderType);
        }
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (this.labels.isEmpty()) {
            return;
        }
        float screenWidth = mc.getWindow().getGuiScaledWidth();
        float screenHeight = mc.getWindow().getGuiScaledHeight();
        float ascent = this.fontRenderer.getMetrics().ascent();
        float lineHeight = this.fontRenderer.getMetrics().getLineHeight();

        for (Label label : this.labels.values()) {
            float boxWidth = this.fontRenderer.getWidth(label.text()) * label.scale() + 4.0f * label.scale();
            float boxHeight = lineHeight * label.scale() + 4.0f * label.scale();
            float boxX = label.position().x - boxWidth * 0.5f;
            float boxY = label.position().y - boxHeight - 2.0f * label.scale();
            if (boxX + boxWidth < 0.0f || boxY + boxHeight < 0.0f
                    || boxX > screenWidth || boxY > screenHeight) {
                continue;
            }
            RenderUtil.drawFilledRect(event.poseStack(), boxX, boxY, boxWidth, boxHeight, LABEL_BACKGROUND);
        }

        Renderer.render(event.guiGraphics(), drawContext -> {
            this.labelPaint.setColor(Color.WHITE.getRGB());
            for (Label label : this.labels.values()) {
                float boxWidth = this.fontRenderer.getWidth(label.text()) * label.scale() + 4.0f * label.scale();
                float boxHeight = lineHeight * label.scale() + 4.0f * label.scale();
                float boxX = label.position().x - boxWidth * 0.5f;
                float boxY = label.position().y - boxHeight - 2.0f * label.scale();
                if (boxX + boxWidth < 0.0f || boxY + boxHeight < 0.0f
                        || boxX > screenWidth || boxY > screenHeight) {
                    continue;
                }
                drawContext.save();
                drawContext.translate(boxX + 2.0f * label.scale(), boxY + 2.0f * label.scale());
                drawContext.scale(label.scale(), label.scale());
                drawContext.drawString(label.text(), 0.0f, 1.0f - ascent, this.fontRenderer, this.labelPaint);
                drawContext.restore();
            }
        });
    }

    private void notify(String action, Player player) {
        String message = player.getName().getString() + " " + action + "  X: " + (int) player.getX()
                + " Y: " + (int) player.getY() + " Z: " + (int) player.getZ();
        ChatUtil.addMessage(Component.literal(message));
    }

    private static boolean isBot(Player player) {
        EpsilonAntiBot antiBot = EpsilonAntiBot.INSTANCE;
        return antiBot != null && antiBot.isBot(player);
    }

    private record CachedPlayer(Player player, long lastSeenMillis) {
    }

    private record Label(Vector2f position, String text, float scale) {
    }

    private static final class LogoutPlayer extends RemotePlayer {
        private final String playerName;
        private final boolean bot;
        private final float walkPosition;
        private final float walkSpeed;
        private final float attackAnimation;
        private final int tickCount;
        private final float headYawDelta;
        private final float pitch;

        private LogoutPlayer(Player player, boolean bot) {
            super(mc.level, new GameProfile(player.getGameProfile().getId(), player.getGameProfile().getName()));

            this.playerName = player.getName().getString();
            this.bot = bot;
            float tickDelta = mc.getPartialTick();
            this.walkPosition = player.walkAnimation.position(tickDelta);
            this.walkSpeed = player.walkAnimation.speed(tickDelta);
            this.attackAnimation = player.getAttackAnim(tickDelta);
            this.tickCount = player.tickCount;
            this.headYawDelta = player.yHeadRot - player.yHeadRotO;
            this.pitch = player.getXRot();

            this.copyPosition(player);
            this.setOldPosAndRot();
            this.yHeadRot = player.yHeadRot;
            this.yHeadRotO = this.yHeadRot;
            this.yBodyRot = player.yBodyRot;
            this.yBodyRotO = this.yBodyRot;
            this.getAttributes().assignValues(player.getAttributes());
            this.setPose(player.getPose());
            this.setHealth(player.getHealth());
            this.setAbsorptionAmount(player.getAbsorptionAmount());
            this.swingingArm = player.swingingArm;
        }

        @Override
        public boolean shouldShowName() {
            return false;
        }
    }
}
