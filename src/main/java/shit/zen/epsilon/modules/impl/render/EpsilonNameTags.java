package shit.zen.epsilon.modules.impl.render;
import com.mojang.blaze3d.vertex.PoseStack;

import java.lang.reflect.Method;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.util.EpsilonColorSetting;
import shit.zen.epsilon.util.EpsilonFriendManager;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.ChatEvent;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.event.impl.WorldChangeEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.utils.misc.ReflectionUtil;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.Vector2f;
import shit.zen.utils.misc.ChatUtil;
import shit.zen.utils.render.ProjectionUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Name Tags module. It keeps the original setting names,
 * defaults, layout and render order while using OpenZen's projection and
 * renderer primitives instead of the Lumin rendering system.
 */
public class EpsilonNameTags extends Module {

    private static final String FRIEND_ICON = "\uebcb";
    private static final String TEAM_ICON = "\uf233";
    private static final String HEART_ICON = "\ue87e";
    private static final float FONT_SIZE = GuiTextMetrics.BASE_FONT_SIZE;
    private static final float REFERENCE_PIXELS_PER_WORLD_UNIT = 20.0f;
    private static final float MAX_RENDER_SCALE = 3.0f;
    private static final int MAX_SHADOW_BLUR_RADIUS = 32;
    private static final String FRIEND_COMMAND = ".friend";

    public static EpsilonNameTags INSTANCE;

    private final NumberSetting range = new NumberSetting("Range", 128.0, 8.0, 256.0, 1.0);
    private final NumberSetting scale = new NumberSetting("Scale", 0.75, 0.4, 1.4, 0.05);
    private final NumberSetting heightOffset = new NumberSetting("Height Offset", 0.5, 0.0, 1.5, 0.05);
    private final BooleanSetting showSelf = new BooleanSetting("Show Self", false);
    private final BooleanSetting friendStatus = new BooleanSetting("Friend Status", true);
    private final BooleanSetting teamStatus = new BooleanSetting("Team Status", true);
    private final BooleanSetting showHealth = new BooleanSetting("Show Health", true);
    private final BooleanSetting outline = new BooleanSetting("Outline", true);
    private final EpsilonColorSetting nameColor = new EpsilonColorSetting("Name Color", new Color(247, 249, 252, 245));
    private final EpsilonColorSetting friendColor = new EpsilonColorSetting("Friend Color", new Color(105, 229, 166, 245), friendStatus::getValue);
    private final EpsilonColorSetting teamColor = new EpsilonColorSetting("Team Color", new Color(116, 210, 150, 245), teamStatus::getValue);
    private final EpsilonColorSetting healthColor = new EpsilonColorSetting("Health Color", new Color(215, 220, 228, 245), showHealth::getValue);
    private final EpsilonColorSetting heartColor = new EpsilonColorSetting("Heart Color", new Color(255, 91, 105, 250), showHealth::getValue);
    private final EpsilonColorSetting backgroundColor = new EpsilonColorSetting("Background Color", new Color(13, 16, 20, 165));
    private final EpsilonColorSetting outlineColor = new EpsilonColorSetting("Outline Color", new Color(255, 255, 255, 28), outline::getValue);
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 6, 1, 16, 1, backgroundBlur::getValue);
    private final BooleanSetting dropShadow = new BooleanSetting("Drop Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 8.0, 2.0, 24.0, 0.5, dropShadow::getValue);
    private final EpsilonColorSetting shadowColor = new EpsilonColorSetting("Shadow Color", new Color(0, 0, 0, 135), dropShadow::getValue);

    private final FontRenderer textFont = FontPresets.epsilonDefault(FONT_SIZE);
    private final FontRenderer iconFont = FontPresets.epsilonIcons(FONT_SIZE);
    private final Map<String, Integer> scoreboardHealth = new ConcurrentHashMap<>();

    public EpsilonNameTags() {
        super("Name Tags", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        scoreboardHealth.clear();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        scoreboardHealth.clear();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (!event.isIncoming() || mc.player == null || mc.level == null) {
            return;
        }
        if (event.getPacket() instanceof ClientboundPlayerInfoRemovePacket removePacket) {
            removeLeftPlayers(removePacket);
            return;
        }
        if (!(event.getPacket() instanceof ClientboundSetScorePacket packet)) {
            return;
        }
        String objective = packet.getObjectiveName();
        // REMOVE packets may carry no objective; their score field is always meaningless.
        if (objective != null && !"belowHealth".equalsIgnoreCase(objective)
                && !"health".equalsIgnoreCase(objective)) {
            return;
        }
        String owner = packet.getOwner();
        if (owner == null) {
            return;
        }
        if (packet.getMethod() == ServerScoreboard.Method.REMOVE) {
            scoreboardHealth.remove(owner);
            return;
        }
        if (packet.getMethod() != ServerScoreboard.Method.CHANGE || objective == null) {
            return;
        }
        scoreboardHealth.put(owner, packet.getScore());
    }

    private void removeLeftPlayers(ClientboundPlayerInfoRemovePacket packet) {
        for (UUID id : packet.profileIds()) {
            String name = null;
            Player player = mc.level.getPlayerByUUID(id);
            if (player != null) {
                name = player.getName().getString();
            }
            if (name == null && mc.getConnection() != null) {
                PlayerInfo info = mc.getConnection().getPlayerInfo(id);
                if (info != null) {
                    name = info.getProfile().getName();
                }
            }
            if (name != null) {
                scoreboardHealth.remove(name);
            }
        }
    }

    @EventTarget
    public void onWorldChange(WorldChangeEvent event) {
        scoreboardHealth.clear();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        scoreboardHealth.clear();
    }

    @EventTarget
    public void onChat(ChatEvent event) {
        String message = event.getMessage();
        if (message == null) {
            return;
        }
        String trimmed = message.trim();
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith(FRIEND_COMMAND + " ")) {
            return;
        }
        event.setCancelled(true);
        String[] parts = trimmed.substring(FRIEND_COMMAND.length()).trim().split("\\s+");
        String action = parts.length == 0 ? "" : parts[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> {
                if (parts.length < 2) {
                    ChatUtil.print("Usage: " + FRIEND_COMMAND + " add <name>");
                    return;
                }
                EpsilonFriendManager.add(parts[1]);
                ChatUtil.print("Added " + parts[1] + " to friends.");
            }
            case "remove", "del" -> {
                if (parts.length < 2) {
                    ChatUtil.print("Usage: " + FRIEND_COMMAND + " remove <name>");
                    return;
                }
                EpsilonFriendManager.remove(parts[1]);
                ChatUtil.print("Removed " + parts[1] + " from friends.");
            }
            case "clear" -> {
                EpsilonFriendManager.clear();
                ChatUtil.print("Friend list cleared.");
            }
            case "list" -> ChatUtil.print("Friends: " + String.join(", ", EpsilonFriendManager.names()));
            default -> ChatUtil.print("Usage: " + FRIEND_COMMAND + " <add|remove|clear|list>");
        }
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        List<TagLayout> tags = collectTags(event.partialTick());
        if (tags.isEmpty()) {
            return;
        }

        if (backgroundBlur.getValue()) {
            float strength = nonNegative(blurStrength.getValue().floatValue());
            for (TagLayout tag : tags) {
                for (SegmentLayout segment : tag.segments()) {
                    RenderUtil.drawBlurredRect(event.poseStack(), segment.x, segment.y,
                            segment.width, segment.height, segment.radius, strength, 1.0f, 0);
                }
            }
        }

        PoseStack poseStack = event.poseStack();
        Renderer.render(event.guiGraphics(), ctx -> {
            for (TagLayout tag : tags) {
                renderTag(ctx, tag, poseStack);
            }
        });
    }

    private List<TagLayout> collectTags(float partialTick) {
        float screenWidth = mc.getWindow().getGuiScaledWidth();
        float screenHeight = mc.getWindow().getGuiScaledHeight();
        double maxDistanceSquared = Mth.square(range.getValue().doubleValue());
        List<TagLayout> tags = new ArrayList<>();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Player player) || !shouldRender(player, maxDistanceSquared)) {
                continue;
            }

            Vec3 anchor = player.getPosition(partialTick)
                    .add(0.0, player.getBbHeight() + heightOffset.getValue().doubleValue(), 0.0);
            Vector2f projected = ProjectionUtil.project(anchor.x, anchor.y, anchor.z, partialTick);
            if (projected == null || !Float.isFinite(projected.x) || !Float.isFinite(projected.y)) {
                continue;
            }

            float perspectiveScale = perspectiveScale(anchor, partialTick);
            if (!Float.isFinite(perspectiveScale) || perspectiveScale <= 0.0f) {
                continue;
            }

            float renderScale = Math.min(perspectiveScale * scale.getValue().floatValue(), MAX_RENDER_SCALE);
            TagLayout tag = createLayout(player, projected.x, projected.y, renderScale);
            if (tag.x + tag.width < 0.0f || tag.y + tag.height < 0.0f
                    || tag.x > screenWidth || tag.y > screenHeight) {
                continue;
            }
            tags.add(tag);
        }

        tags.sort(Comparator.comparingDouble(TagLayout::distanceSquared).reversed());
        return tags;
    }

    private static Method fovMethod;

    /** 1.20.1 的 GameRenderer.getFov 是私有方法；沿用 OpenZen ProjectionUtil 的映射反射方式取值。 */
    private double fovDegrees(Camera camera, float partialTick) {
        try {
            if (fovMethod == null) {
                fovMethod = GameRenderer.class.getDeclaredMethod(
                        ReflectionUtil.getMappedMethodName(GameRenderer.class, "getFov", "(Lnet/minecraft/client/Camera;FZ)D"),
                        Camera.class, float.class, boolean.class);
                fovMethod.setAccessible(true);
            }
            return ((Number) fovMethod.invoke(mc.gameRenderer, camera, partialTick, true)).doubleValue();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to read the vanilla FOV", exception);
        }
    }

    private float perspectiveScale(Vec3 anchor, float partialTick) {
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        Vector3f look = camera.getLookVector();
        float depth = (float) ((anchor.x - cameraPos.x) * look.x
                + (anchor.y - cameraPos.y) * look.y
                + (anchor.z - cameraPos.z) * look.z);
        if (depth <= 0.05f) {
            return 0.0f;
        }
        double fov = fovDegrees(camera, partialTick);
        float projectionYScale = (float) (1.0 / Math.tan(Math.toRadians(fov) * 0.5));
        return mc.getWindow().getGuiScaledHeight() * projectionYScale
                / (2.0f * depth * REFERENCE_PIXELS_PER_WORLD_UNIT);
    }

    private boolean shouldRender(Player player, double maxDistanceSquared) {
        if (!player.isAlive() || player.isRemoved()) {
            return false;
        }
        if (player.getName().getString().startsWith("CIT-")) {
            return false;
        }
        if (player == mc.player) {
            return showSelf.getValue() && !mc.options.getCameraType().isFirstPerson();
        }
        return mc.player.distanceToSqr(player) <= maxDistanceSquared;
    }

    private TagLayout createLayout(Player player, float centerX, float anchorY, float renderScale) {
        float paddingX = nonNegative(5.0f * renderScale);
        float paddingY = nonNegative(3.0f * renderScale);
        float segmentGap = nonNegative(3.0f * renderScale);
        float iconGap = nonNegative(2.25f * renderScale);
        float radius = nonNegative(4.25f * renderScale);

        List<Segment> contents = new ArrayList<>(4);
        if (friendStatus.getValue() && EpsilonFriendManager.isFriend(player)) {
            contents.add(new Segment(FRIEND_ICON, "Friend", true, friendColor.getValue(), friendColor.getValue()));
        }
        if (teamStatus.getValue() && isSameTeam(player)) {
            contents.add(new Segment(TEAM_ICON, "Team", true, teamColor.getValue(), teamColor.getValue()));
        }
        contents.add(new Segment(null, player.getName().getString(), true, nameColor.getValue(), nameColor.getValue()));
        if (showHealth.getValue()) {
            contents.add(new Segment(HEART_ICON, String.valueOf(healthOf(player)), false,
                    heartColor.getValue(), healthColor.getValue()));
        }

        List<MeasuredSegment> measured = new ArrayList<>(contents.size());
        float totalWidth = 0.0f;
        float tagHeight = 0.0f;
        for (Segment content : contents) {
            float textWidth = GuiTextMetrics.measure(content.text(), textFont, renderScale);
            float textHeight = GuiTextMetrics.lineHeight(textFont, renderScale);
            float iconWidth = content.icon() == null ? 0.0f
                    : GuiTextMetrics.measure(content.icon(), iconFont, renderScale);
            float iconHeight = content.icon() == null ? 0.0f
                    : GuiTextMetrics.lineHeight(iconFont, renderScale);
            float contentWidth = nonNegative(textWidth + iconWidth + (content.icon() == null ? 0.0f : iconGap));
            float width = nonNegative(contentWidth + paddingX * 2.0f);
            float height = nonNegative(Math.max(textHeight, iconHeight) + paddingY * 2.0f);
            measured.add(new MeasuredSegment(content, width, height, textWidth, textHeight, iconWidth, iconHeight));
            totalWidth += width;
            tagHeight = Math.max(tagHeight, height);
        }
        totalWidth = nonNegative(totalWidth + segmentGap * Math.max(0, measured.size() - 1));

        float startX = centerX - totalWidth * 0.5f;
        float startY = anchorY - tagHeight - 2.0f * renderScale;
        float currentX = startX;
        List<SegmentLayout> segments = new ArrayList<>(measured.size());
        for (MeasuredSegment segment : measured) {
            float y = startY + nonNegative(tagHeight - segment.height()) * 0.5f;
            segments.add(new SegmentLayout(segment.content(), currentX, y,
                    nonNegative(segment.width()), nonNegative(segment.height()),
                    radius, paddingX, iconGap, segment.textWidth(), segment.textHeight(),
                    segment.iconWidth(), segment.iconHeight()));
            currentX += segment.width() + segmentGap;
        }

        return new TagLayout(startX, startY, nonNegative(totalWidth), nonNegative(tagHeight), radius, renderScale,
                mc.player.distanceToSqr(player), List.copyOf(segments));
    }

    private boolean isSameTeam(Player player) {
        if (mc.player == null || mc.getConnection() == null) {
            return false;
        }
        String ownTeam = getTeamName(mc.player);
        String otherTeam = getTeamName(player);
        return ownTeam != null && ownTeam.equals(otherTeam);
    }

    private static String getTeamName(Player player) {
        if (mc.getConnection() == null) {
            return null;
        }
        PlayerInfo info = mc.getConnection().getPlayerInfo(player.getUUID());
        return info == null || info.getTeam() == null ? null : info.getTeam().getName();
    }

    private float healthOf(Player player) {
        Integer score = scoreboardHealth.get(player.getName().getString());
        return score == null ? player.getHealth() + player.getAbsorptionAmount() : score;
    }

    private void renderTag(DrawContext ctx, TagLayout tag, PoseStack poseStack) {
        if (dropShadow.getValue()) {
            int blurRadius = Math.min(MAX_SHADOW_BLUR_RADIUS,
                    Math.max(1, Math.round(shadowBlur.getValue().floatValue() * tag.scale)));
            RenderUtil.drawShadow(poseStack, tag.x, tag.y, tag.width, tag.height,
                    blurRadius, shadowColor.argb());
        }

        Color base = backgroundColor.getValue();
        Color top = mix(base, Color.WHITE, 0.065f);
        Color bottom = mix(base, Color.BLACK, 0.055f);
        for (SegmentLayout segment : tag.segments()) {
            Paint paint = new Paint().setGradCoords(new Paint.GradientCoords(
                    segment.x, segment.y, segment.x, segment.y + segment.height, top.getRGB(), bottom.getRGB()));
            ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(segment.x, segment.y, segment.width, segment.height, segment.radius), paint);

            if (outline.getValue()) {
                Paint outlinePaint = new Paint()
                        .setColor(outlineColor.argb())
                        .setStrokeCap(Paint.StrokeCap.STROKE)
                        .setStrokeWidth(Math.max(0.45f, 0.55f * tag.scale));
                ctx.drawRoundedRect(RoundedRectangle.ofXYWHR(segment.x, segment.y, segment.width, segment.height, segment.radius), outlinePaint);
            }

            renderSegmentContent(ctx, segment, tag.scale);
        }
    }

    private void renderSegmentContent(DrawContext ctx, SegmentLayout segment, float renderScale) {
        Segment content = segment.content();
        Paint paint = new Paint();
        float inverseScale = 1.0f / renderScale;
        float cursorX = (segment.x + segment.paddingX) * inverseScale;
        float textTop = segment.y + (segment.height - segment.textHeight) * 0.5f;
        float iconTop = segment.y + (segment.height - segment.iconHeight) * 0.5f + renderScale;

        // DrawContext.drawString adds the (negative) font ascent to y for the baseline and
        // CustomFont steps one more pixel up before emitting glyphs. Convert the source
        // module's scaled top-left coordinates into this unscaled font's space.
        float textY = textTop * inverseScale - textFont.getMetrics().ascent() + 1.0f;
        float iconY = iconTop * inverseScale - iconFont.getMetrics().ascent() + 1.0f;
        float iconAdvance = (segment.iconWidth() + segment.iconGap()) * inverseScale;
        float textAdvance = segment.textWidth() * inverseScale;

        PoseStack poseStack = ctx.getPoseStack();
        poseStack.pushPose();
        poseStack.scale(renderScale, renderScale, 1.0f);
        try {
            if (content.icon() != null && content.iconFirst()) {
                paint.setColor(content.iconColor().getRGB());
                ctx.drawString(content.icon(), cursorX, iconY, iconFont, paint);
                cursorX += iconAdvance;
            }

            paint.setColor(content.textColor().getRGB());
            ctx.drawString(content.text(), cursorX, textY, textFont, paint);
            cursorX += textAdvance;

            if (content.icon() != null && !content.iconFirst()) {
                paint.setColor(content.iconColor().getRGB());
                ctx.drawString(content.icon(), cursorX + segment.iconGap() * inverseScale, iconY, iconFont, paint);
            }
        } finally {
            poseStack.popPose();
        }
    }

    private static float nonNegative(float value) {
        return !Float.isFinite(value) || value < 0.0f ? 0.0f : value;
    }

    private static Color mix(Color first, Color second, float amount) {
        float clamped = Mth.clamp(amount, 0.0f, 1.0f);
        float inverse = 1.0f - clamped;
        return new Color(
                Math.round(first.getRed() * inverse + second.getRed() * clamped),
                Math.round(first.getGreen() * inverse + second.getGreen() * clamped),
                Math.round(first.getBlue() * inverse + second.getBlue() * clamped),
                first.getAlpha()
        );
    }

    private record Segment(String icon, String text, boolean iconFirst, Color iconColor, Color textColor) {
    }

    private record MeasuredSegment(
            Segment content,
            float width,
            float height,
            float textWidth,
            float textHeight,
            float iconWidth,
            float iconHeight
    ) {
    }

    private record SegmentLayout(
            Segment content,
            float x,
            float y,
            float width,
            float height,
            float radius,
            float paddingX,
            float iconGap,
            float textWidth,
            float textHeight,
            float iconWidth,
            float iconHeight
    ) {
    }

    private record TagLayout(
            float x,
            float y,
            float width,
            float height,
            float radius,
            float scale,
            double distanceSquared,
            List<SegmentLayout> segments
    ) {
    }
}
