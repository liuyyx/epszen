package shit.zen.gui.panel;

import java.awt.Color;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;

import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Renderer;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 {@code gui/panel/view} 用户部件在 1.20.1 的 MD3 实现：
 * 头像框、用户名/角色徽标与状态次行。结构与源工程的账号行一致（圆角头像 +
 * 主标题 + 次行徽标/状态），配色与圆角取自 {@link EpsilonGuiTheme}；用户名用
 * {@code epsilonCinzel}，角色与状态用 {@code epsilonDefault}。所有派生宽高、
 * 圆角与插值结果均钳制为非负。头像的拖拽语义沿用现有设置卡片（{@link SettingsPopup}）。
 */
public class ProfileWidget
extends ClientBase {
    private static final float CARD_OFFSET_X = 4.0f;
    private static final float CARD_OFFSET_Y = 2.0f;
    private static final float CARD_PADDING = EpsilonGuiTheme.ROW_CONTENT_INSET;
    private static final float AVATAR_SIZE = 24.0f;
    private static final float AVATAR_RADIUS = Math.min(EpsilonGuiTheme.CARD_RADIUS, AVATAR_SIZE * 0.25f);
    private static final float AVATAR_GAP = 8.0f;
    private static final float LINE_GAP = 3.0f;
    private static final float CHIP_PADDING = 4.0f;
    private static final float CHIP_GAP = 6.0f;
    private static final float STATUS_DOT = 4.0f;
    private static final float STATUS_GAP = 4.0f;
    private static final float STROKE = 1.0f;
    private static final float NAME_FONT_SIZE = 13.0f;
    private static final float SECONDARY_FONT_SIZE = 9.0f;
    private static final String STATUS = "In Game";

    private float hoverAlpha = 0.0f;
    private boolean isHovered = false;
    private final SettingsPopup settingsPopup;

    /**
     * 由实际字体度量推导的卡片几何；{@code scale} 为钳制后的 GUI 缩放。
     */
    private record ProfileLayout(float cardX, float cardY, float cardWidth, float cardHeight,
                                 float cardRadius, float avatarX, float avatarY, float avatarSize,
                                 float avatarRadius, float textX, float textY, float secondaryY,
                                 float nameHeight, float secondaryHeight, float scale) {
    }

    public ProfileWidget(Consumer<Float> scaleChangeCallback) {
        this.settingsPopup = new SettingsPopup(scaleChangeCallback);
    }

    public void render(GuiGraphics guiGraphics, int originX, int originY, int mouseX, int mouseY, float scale, float alpha) {
        if (guiGraphics == null || mc.player == null) {
            return;
        }
        float effectiveAlpha = clamp01(alpha);
        if (effectiveAlpha <= 0.005f) {
            return;
        }
        ProfileLayout layout = layout(originX, originY, scale);
        this.checkHover(layout.avatarX(), layout.avatarY(), layout.avatarSize(), mouseX, mouseY);
        this.updateHoverAlpha();

        float s = layout.scale();
        float stroke = dim(STROKE * s);

        Renderer.renderConsumer(drawContext -> {
            RenderUtil.drawShadow(drawContext.getPoseStack(), layout.cardX(), layout.cardY(),
                    layout.cardWidth(), layout.cardHeight(),
                    Math.max(1, Math.round(EpsilonGuiTheme.POPUP_SHADOW_BLUR * s)),
                    rgba(EpsilonGuiTheme.SHADOW, effectiveAlpha));

            // MD3 rowSurface/stateLayer：hover 时卡片描边由 OUTLINE 过渡到 PRIMARY。
            int cardOutline = lerpColor(rgba(EpsilonGuiTheme.OUTLINE, 0.45f * effectiveAlpha),
                    withAlpha(EpsilonGuiTheme.PRIMARY_ARGB,
                            (int) (204.0f * this.hoverAlpha * effectiveAlpha)), this.hoverAlpha);
            if (stroke > 0.0f) {
                RenderUtil.drawRoundedRect(drawContext.getPoseStack(),
                        layout.cardX() - stroke, layout.cardY() - stroke,
                        layout.cardWidth() + stroke * 2.0f, layout.cardHeight() + stroke * 2.0f,
                        layout.cardRadius() + stroke, cardOutline);
            }
            RenderUtil.drawRoundedRect(drawContext.getPoseStack(), layout.cardX(), layout.cardY(),
                    layout.cardWidth(), layout.cardHeight(), layout.cardRadius(),
                    rgba(EpsilonGuiTheme.SURFACE_CONTAINER, effectiveAlpha));

            int avatarSurface = withAlpha(lerpColor(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB,
                            EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, this.hoverAlpha),
                    (int) (EpsilonGuiTheme.SURFACE_CONTAINER.getAlpha() * effectiveAlpha));
            int avatarOutline = lerpColor(rgba(EpsilonGuiTheme.OUTLINE, 0.7f * effectiveAlpha),
                    withAlpha(EpsilonGuiTheme.PRIMARY_ARGB,
                            (int) (255.0f * this.hoverAlpha * effectiveAlpha)), this.hoverAlpha);
            if (stroke > 0.0f) {
                RenderUtil.drawRoundedRect(drawContext.getPoseStack(),
                        layout.avatarX() - stroke, layout.avatarY() - stroke,
                        layout.avatarSize() + stroke * 2.0f, layout.avatarSize() + stroke * 2.0f,
                        layout.avatarRadius() + stroke, avatarOutline);
            }
            RenderUtil.drawRoundedRect(drawContext.getPoseStack(), layout.avatarX(), layout.avatarY(),
                    layout.avatarSize(), layout.avatarSize(), layout.avatarRadius(), avatarSurface);
            if (mc.player instanceof AbstractClientPlayer) {
                GlHelper.drawPlayerHeadRounded(mc.player, layout.avatarX(), layout.avatarY(),
                        layout.avatarSize(), layout.avatarSize(), effectiveAlpha,
                        Math.max(0.0f, layout.avatarRadius() - stroke));
            }
            if (this.hoverAlpha > 0.01f) {
                RenderUtil.drawRoundedRect(drawContext.getPoseStack(), layout.avatarX(), layout.avatarY(),
                        layout.avatarSize(), layout.avatarSize(), layout.avatarRadius(),
                        withAlpha(EpsilonGuiTheme.PRIMARY_ARGB,
                                (int) (36.0f * this.hoverAlpha * effectiveAlpha)));
            }

            FontRenderer nameFont = FontPresets.epsilonCinzel(fontSize(NAME_FONT_SIZE * s));
            FontRenderer secondaryFont = FontPresets.epsilonDefault(fontSize(SECONDARY_FONT_SIZE * s));
            GlHelper.drawText(getUserId(), layout.textX(), layout.textY(), nameFont,
                    rgba(EpsilonGuiTheme.PRIMARY, effectiveAlpha));

            float chipWidth = dim(GlHelper.getStringWidth(getUserRole(), secondaryFont))
                    + dim(CHIP_PADDING * 2.0f * s);
            float chipHeight = Math.max(1.0f, layout.secondaryHeight() + dim(2.0f * s));
            float chipY = Math.max(layout.cardY(), layout.secondaryY() - dim(1.0f * s));
            RenderUtil.drawRoundedRect(drawContext.getPoseStack(), layout.textX(), chipY,
                    chipWidth, chipHeight, Math.min(chipHeight * 0.5f, dim(EpsilonGuiTheme.CARD_RADIUS * s)),
                    rgba(EpsilonGuiTheme.PRIMARY_CONTAINER, effectiveAlpha));
            float roleTextY = chipY + Math.max(0.0f, (chipHeight - layout.secondaryHeight()) * 0.5f);
            GlHelper.drawText(getUserRole(), layout.textX() + dim(CHIP_PADDING * s), roleTextY,
                    secondaryFont, rgba(EpsilonGuiTheme.ON_PRIMARY_CONTAINER, effectiveAlpha));

            float dotSize = dim(STATUS_DOT * s);
            float dotX = layout.textX() + chipWidth + dim(CHIP_GAP * s);
            float dotY = layout.secondaryY() + Math.max(0.0f, (layout.secondaryHeight() - dotSize) * 0.5f);
            RenderUtil.drawRoundedRect(drawContext.getPoseStack(), dotX, dotY, dotSize, dotSize,
                    dotSize * 0.5f, rgba(EpsilonGuiTheme.PRIMARY, effectiveAlpha));
            GlHelper.drawText(STATUS, dotX + dotSize + dim(STATUS_GAP * s), layout.secondaryY(),
                    secondaryFont, rgba(EpsilonGuiTheme.TEXT_MUTED, effectiveAlpha));
        });

        this.settingsPopup.render(guiGraphics, mouseX, mouseY, s, effectiveAlpha);
    }

    private static ProfileLayout layout(int originX, int originY, float scale) {
        float s = positiveScale(scale);
        float padding = dim(CARD_PADDING * s);
        float cardX = originX + dim(CARD_OFFSET_X * s);
        float cardY = originY + dim(CARD_OFFSET_Y * s);
        float avatarSize = dim(AVATAR_SIZE * s);
        float avatarRadius = Math.min(dim(AVATAR_RADIUS * s), avatarSize * 0.5f);
        float avatarX = cardX + padding;
        float avatarY = cardY + padding;
        float textX = avatarX + avatarSize + dim(AVATAR_GAP * s);

        String userId = getUserId();
        String role = getUserRole();
        FontRenderer nameFont = FontPresets.epsilonCinzel(fontSize(NAME_FONT_SIZE * s));
        FontRenderer roleFont = FontPresets.epsilonDefault(fontSize(SECONDARY_FONT_SIZE * s));
        FontRenderer statusFont = FontPresets.epsilonDefault(fontSize(SECONDARY_FONT_SIZE * s));

        float nameHeight = dim(nameFont.getMetrics().height());
        float secondaryHeight = Math.max(dim(roleFont.getMetrics().height()), dim(statusFont.getMetrics().height()));
        float lineGap = dim(LINE_GAP * s);
        float textBlockHeight = nameHeight + lineGap + secondaryHeight;
        float contentHeight = Math.max(avatarSize, textBlockHeight);
        float textY = cardY + padding + Math.max(0.0f, (contentHeight - textBlockHeight) * 0.5f);
        float secondaryY = textY + nameHeight + lineGap;

        float chipWidth = dim(GlHelper.getStringWidth(role, roleFont)) + dim(CHIP_PADDING * 2.0f * s);
        float statusWidth = dim(STATUS_DOT * s) + dim(STATUS_GAP * s)
                + dim(GlHelper.getStringWidth(STATUS, statusFont));
        float textWidth = Math.max(dim(GlHelper.getStringWidth(userId, nameFont)),
                chipWidth + dim(CHIP_GAP * s) + statusWidth);

        float cardWidth = padding * 2.0f + avatarSize + dim(AVATAR_GAP * s) + textWidth;
        float cardHeight = padding * 2.0f + contentHeight;
        float cardRadius = Math.min(dim(EpsilonGuiTheme.CARD_RADIUS * s),
                Math.min(cardWidth, cardHeight) * 0.5f);
        return new ProfileLayout(cardX, cardY, cardWidth, cardHeight, cardRadius,
                avatarX, avatarY, avatarSize, avatarRadius, textX, textY, secondaryY,
                nameHeight, secondaryHeight, s);
    }

    private static String getUserId() {
        return ZenClient.username != null && !ZenClient.username.isEmpty() ? ZenClient.username : "Unknown";
    }

    private static String getUserRole() {
        return "User";
    }

    public boolean isMouseOverAvatar(int originX, int originY, int mouseX, int mouseY, float scale) {
        ProfileLayout layout = layout(originX, originY, scale);
        return avatarContains(layout.avatarX(), layout.avatarY(), layout.avatarSize(), mouseX, mouseY);
    }

    public boolean onMouseClick(int originX, int originY, int mouseX, int mouseY, float scale) {
        if (this.settingsPopup.isOpen() && this.settingsPopup.onMouseClick(mouseX, mouseY, scale)) {
            return true;
        }
        if (this.isMouseOverAvatar(originX, originY, mouseX, mouseY, scale)) {
            this.settingsPopup.toggleOpen();
            return true;
        }
        return false;
    }

    private void checkHover(float avatarX, float avatarY, float avatarSize, int mouseX, int mouseY) {
        this.isHovered = avatarContains(avatarX, avatarY, avatarSize, mouseX, mouseY);
    }

    private static boolean avatarContains(float avatarX, float avatarY, float avatarSize, int mouseX, int mouseY) {
        return avatarSize > 0.0f && mouseX >= avatarX && mouseX <= avatarX + avatarSize
                && mouseY >= avatarY && mouseY <= avatarY + avatarSize;
    }

    private void updateHoverAlpha() {
        float target = this.isHovered ? 1.0f : 0.0f;
        this.hoverAlpha = Math.abs(target - this.hoverAlpha) > 0.01f
                ? clamp01(LerpUtil.lerp(this.hoverAlpha, target, 0.12f)) : target;
    }

    public void onMouseDrag(int mouseX, int mouseY) {
        this.settingsPopup.onMouseDrag(mouseX, mouseY);
    }

    public void onMouseRelease() {
        this.settingsPopup.stopDrag();
    }

    public boolean isPopupOpen() {
        return this.settingsPopup.isOpen();
    }

    private static float positiveScale(float scale) {
        return Float.isFinite(scale) ? Math.max(0.0f, scale) : 0.0f;
    }

    private static float clamp01(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, Math.min(1.0f, value)) : 0.0f;
    }

    /** 非负的浮点尺寸。 */
    private static float dim(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
    }

    private static float fontSize(float value) {
        return Math.max(1.0f, dim(value));
    }

    private static int withAlpha(int argb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (argb & 0xFFFFFF);
    }

    private static int rgba(Color color, float factor) {
        return withAlpha(color.getRGB(), (int) (color.getAlpha() * clamp01(factor)));
    }

    private static int lerpColor(int from, int to, float progress) {
        float t = clamp01(progress);
        float inverse = 1.0f - t;
        int a = (int) (((from >>> 24) & 0xFF) * inverse + ((to >>> 24) & 0xFF) * t);
        int r = (int) (((from >>> 16) & 0xFF) * inverse + ((to >>> 16) & 0xFF) * t);
        int g = (int) (((from >>> 8) & 0xFF) * inverse + ((to >>> 8) & 0xFF) * t);
        int b = (int) ((from & 0xFF) * inverse + (to & 0xFF) * t);
        return a << 24 | r << 16 | g << 8 | b;
    }
}
