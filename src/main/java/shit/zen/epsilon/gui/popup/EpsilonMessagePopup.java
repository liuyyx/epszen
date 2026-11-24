package shit.zen.epsilon.gui.popup;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectangle;

/**
 * Epsilon 26.2 {@code gui/panel/popup/MessagePopup} 的 1.20.1 实现。
 *
 * <p>视觉参数逐项对齐源实现：MD3 卡片（圆角 9、模糊阴影 alpha 112）、遮罩
 * rgba(0, 0, 0, 50)、标题/消息/详情三行文本、单确认按钮以 PRIMARY 高亮；
 * 入场 160ms / 按钮悬停 120ms 均为 EASE_OUT_CUBIC，入场时从目标位置上方 6px 滑入。
 * 源弹窗由宿主统一绘制遮罩并在按钮点击后关闭，这里在自身绘制中补上遮罩，并额外
 * 提供自动消失计时与淡出动画（1.20.1 宿主不实现 PanelPopupHost 生命周期）。
 *
 * <p>公共 API 保持不变：宿主每帧调用 {@link #render}，按需转发
 * {@link #mouseClicked}，{@link #tick} 可手动推进计时，{@link #isFinished}
 * 为 true 后停止显示；{@link #dismiss} 可立即开始淡出。
 */
public final class EpsilonMessagePopup {

    /** 源 UiTree 文本缩放；字号为默认字体基准尺寸乘以该缩放。 */
    private static final float TITLE_SCALE = 0.66F;
    private static final float MESSAGE_SCALE = 0.56F;
    private static final float DETAIL_SCALE = 0.52F;
    private static final float BUTTON_LABEL_SCALE = 0.56F;

    private static final FontRenderer TITLE_FONT =
            FontPresets.epsilonDefault(GuiTextMetrics.BASE_FONT_SIZE * TITLE_SCALE);
    private static final FontRenderer MESSAGE_FONT =
            FontPresets.epsilonDefault(GuiTextMetrics.BASE_FONT_SIZE * MESSAGE_SCALE);
    private static final FontRenderer DETAIL_FONT =
            FontPresets.epsilonDefault(GuiTextMetrics.BASE_FONT_SIZE * DETAIL_SCALE);
    private static final FontRenderer BUTTON_FONT =
            FontPresets.epsilonDefault(GuiTextMetrics.BASE_FONT_SIZE * BUTTON_LABEL_SCALE);

    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final long OPEN_DURATION_MS = 160L;
    private static final long CLOSE_DURATION_MS = 200L;
    private static final long HOVER_DURATION_MS = 120L;
    private static final long DEFAULT_VISIBLE_MS = 6000L;
    private static final float SLIDE_DISTANCE = 6.0F;

    private static final float CARD_RADIUS = Math.max(0.0F, EpsilonGuiTheme.CARD_RADIUS);
    private static final float SHADOW_BLUR = Math.max(0.0F, EpsilonGuiTheme.POPUP_SHADOW_BLUR);

    private static final float TEXT_INSET = 12.0F;
    private static final float TITLE_Y = 10.0F;
    private static final float MESSAGE_Y = 25.0F;
    private static final float DETAIL_Y = 38.0F;

    private static final float BUTTON_WIDTH = 68.0F;
    private static final float BUTTON_HEIGHT = 24.0F;
    private static final float BUTTON_RIGHT_INSET = 12.0F;
    private static final float BUTTON_BOTTOM_INSET = 10.0F;

    private final float x;
    private final float y;
    private final float width;
    private final float height;
    private final Supplier<String> titleSupplier;
    private final Supplier<String> messageSupplier;
    private final String detail;
    private final Supplier<String> buttonLabelSupplier;
    private final long visibleMs;
    private final long createdNanos;

    private final Paint fillPaint = new Paint();
    private final Paint scrimPaint = new Paint();
    private final Paint textPaint = new Paint();

    private long dismissNanos = -1L;
    private boolean finished;

    private float buttonX;
    private float buttonY;
    private float buttonWidth;
    private float buttonHeight;

    private float hoverValue;
    private float hoverStartValue;
    private float hoverTarget;
    private long hoverStartNanos;

    public EpsilonMessagePopup(float x, float y, float width, float height, String message) {
        this(x, y, width, height, "", message, null, "OK", DEFAULT_VISIBLE_MS);
    }

    public EpsilonMessagePopup(float x, float y, float width, float height,
                               String title, String message, String detail,
                               String buttonLabel, long visibleMs) {
        this(x, y, width, height,
                () -> title, () -> message, detail, () -> buttonLabel, visibleMs);
    }

    public EpsilonMessagePopup(float x, float y, float width, float height,
                               Supplier<String> titleSupplier,
                               Supplier<String> messageSupplier,
                               String detail,
                               Supplier<String> buttonLabelSupplier,
                               long visibleMs) {
        this.x = x;
        this.y = y;
        this.width = Math.max(0.0F, width);
        this.height = Math.max(0.0F, height);
        this.titleSupplier = titleSupplier;
        this.messageSupplier = messageSupplier;
        this.detail = detail;
        this.buttonLabelSupplier = buttonLabelSupplier;
        this.visibleMs = Math.max(0L, visibleMs);
        this.createdNanos = System.nanoTime();
        this.hoverStartNanos = createdNanos;
        updateButtonLayout(y);
    }

    /** 超时并播完淡出动画后返回 true。 */
    public boolean isFinished() {
        return finished;
    }

    /** 手动推进计时；渲染时也会自动调用。 */
    public void tick() {
        updateState(System.nanoTime());
    }

    /** 立即开始淡出。 */
    public void dismiss() {
        if (dismissNanos < 0L) {
            dismissNanos = System.nanoTime();
        }
    }

    /**
     * 转发 1.20.1 屏幕的左键点击；点击落在卡片内即消费，落在按钮上则关闭。
     */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || finished) {
            return false;
        }
        if (!contains(x, y, width, height, mouseX, mouseY)) {
            return false;
        }
        updateButtonLayout(getRenderY(System.nanoTime()));
        if (contains(buttonX, buttonY, buttonWidth, buttonHeight, mouseX, mouseY)) {
            dismiss();
        }
        return true;
    }

    public void render(GuiGraphics graphics, PoseStack poseStack,
                       int mouseX, int mouseY, float partialTick) {
        render(new DrawContext(graphics, poseStack), mouseX, mouseY, partialTick);
    }

    /** 渲染到宿主已有的绘制上下文。 */
    public void render(DrawContext context, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        updateState(now);
        if (finished || width <= 0.0F || height <= 0.0F) {
            return;
        }

        float open = easeOutCubic(progress(now - createdNanos, OPEN_DURATION_MS));
        float close = dismissNanos < 0L
                ? 0.0F
                : easeOutCubic(progress(now - dismissNanos, CLOSE_DURATION_MS));
        float alpha = clamp01(open * (1.0F - close));
        if (alpha <= 0.0F) {
            return;
        }

        float popupY = y - (1.0F - open) * SLIDE_DISTANCE;
        updateButtonLayout(popupY);
        updateHover(now, contains(buttonX, buttonY, buttonWidth, buttonHeight, mouseX, mouseY));

        int contentAlpha = (int) (255.0F * alpha + 0.5F);
        context.save();
        try {
            drawScrim(context, alpha);

            context.drawBlurredRoundedRect(
                    RoundedRectangle.ofXYWHR(x, popupY, width, height, CARD_RADIUS),
                    0.0F, 0.0F, SHADOW_BLUR, 0.0F,
                    EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SHADOW,
                            (int) (EpsilonGuiTheme.POPUP_SHADOW_ALPHA * alpha)).getRGB());

            context.drawRoundedRect(
                    RoundedRectangle.ofXYWHR(x, popupY, width, height, CARD_RADIUS),
                    fillPaint.setColor(EpsilonGuiTheme.withAlpha(
                            EpsilonGuiTheme.SURFACE_CONTAINER_LOW, contentAlpha).getRGB()));

            context.drawString(textOf(titleSupplier), x + TEXT_INSET, popupY + TITLE_Y,
                    TITLE_FONT, textPaint.setColor(EpsilonGuiTheme.withAlpha(
                            EpsilonGuiTheme.TEXT_PRIMARY, contentAlpha).getRGB()));
            context.drawString(textOf(messageSupplier), x + TEXT_INSET, popupY + MESSAGE_Y,
                    MESSAGE_FONT, textPaint.setColor(EpsilonGuiTheme.withAlpha(
                            EpsilonGuiTheme.TEXT_SECONDARY, contentAlpha).getRGB()));
            if (detail != null && !detail.isBlank()) {
                context.drawString(detail, x + TEXT_INSET, popupY + DETAIL_Y,
                        DETAIL_FONT, textPaint.setColor(EpsilonGuiTheme.withAlpha(
                                EpsilonGuiTheme.TEXT_MUTED, contentAlpha).getRGB()));
            }

            Color buttonFill = lerp(EpsilonGuiTheme.PRIMARY_CONTAINER,
                    EpsilonGuiTheme.PRIMARY, hoverValue * 0.35F);
            context.drawRoundedRect(RoundedRectangle.ofXYWHR(buttonX, buttonY,
                            buttonWidth, buttonHeight, Math.max(0.0F, buttonHeight * 0.5F)),
                    fillPaint.setColor(EpsilonGuiTheme.withAlpha(buttonFill,
                            (int) (buttonFill.getAlpha() * alpha)).getRGB()));

            String buttonLabel = textOf(buttonLabelSupplier);
            float labelX = buttonX + Math.max(0.0F, (buttonWidth - BUTTON_FONT.getWidth(buttonLabel)) * 0.5F);
            float labelY = buttonY + Math.max(0.0F, (buttonHeight - BUTTON_FONT.getHeight()) * 0.5F);
            context.drawString(buttonLabel, labelX, labelY, BUTTON_FONT,
                    textPaint.setColor(EpsilonGuiTheme.withAlpha(
                            EpsilonGuiTheme.ON_PRIMARY_CONTAINER, contentAlpha).getRGB()));
        } finally {
            context.restore();
        }
    }

    /** 源实现中遮罩由宿主绘制；此处按当前淡入淡出进度绘制全屏 rgba(0,0,0,50)。 */
    private void drawScrim(DrawContext context, float alpha) {
        GuiGraphics guiGraphics = context.getGuiGraphics();
        int screenWidth = guiGraphics != null ? Math.max(0, guiGraphics.guiWidth()) : 0;
        int screenHeight = guiGraphics != null ? Math.max(0, guiGraphics.guiHeight()) : 0;
        if (screenWidth <= 0 || screenHeight <= 0) {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.getWindow() != null) {
                screenWidth = Math.max(0, client.getWindow().getGuiScaledWidth());
                screenHeight = Math.max(0, client.getWindow().getGuiScaledHeight());
            }
        }
        if (screenWidth <= 0 || screenHeight <= 0) {
            return;
        }
        int scrimAlpha = (int) (EpsilonGuiTheme.SCRIM.getAlpha() * alpha);
        if (scrimAlpha <= 0) {
            return;
        }
        context.drawRectXYWH(0.0F, 0.0F, screenWidth, screenHeight,
                scrimPaint.setColor(EpsilonGuiTheme.withAlpha(
                        EpsilonGuiTheme.SCRIM, scrimAlpha).getRGB()));
    }

    private void updateState(long now) {
        if (dismissNanos < 0L && now - createdNanos >= visibleMs * NANOS_PER_MILLI) {
            dismissNanos = now;
        }
        if (dismissNanos >= 0L && now - dismissNanos >= CLOSE_DURATION_MS * NANOS_PER_MILLI) {
            finished = true;
        }
    }

    private void updateHover(long now, boolean overButton) {
        float target = overButton ? 1.0F : 0.0F;
        if (target != hoverTarget) {
            hoverStartValue = hoverValue;
            hoverTarget = target;
            hoverStartNanos = now;
        }
        float eased = easeOutCubic(progress(now - hoverStartNanos, HOVER_DURATION_MS));
        hoverValue = clamp01(hoverStartValue + (hoverTarget - hoverStartValue) * eased);
    }

    private float getRenderY(long now) {
        float open = easeOutCubic(progress(now - createdNanos, OPEN_DURATION_MS));
        return y - (1.0F - open) * SLIDE_DISTANCE;
    }

    private void updateButtonLayout(float popupY) {
        buttonWidth = Math.max(0.0F, Math.min(BUTTON_WIDTH, width));
        buttonHeight = Math.max(0.0F, Math.min(BUTTON_HEIGHT, height));
        buttonX = x + Math.max(0.0F, width - BUTTON_WIDTH - BUTTON_RIGHT_INSET);
        buttonY = popupY + Math.max(0.0F, height - BUTTON_HEIGHT - BUTTON_BOTTOM_INSET);
    }

    private static float progress(long elapsedNanos, long durationMs) {
        if (elapsedNanos <= 0L) {
            return 0.0F;
        }
        if (durationMs <= 0L) {
            return 1.0F;
        }
        float value = (float) elapsedNanos / (float) (durationMs * NANOS_PER_MILLI);
        return clamp01(value);
    }

    private static float easeOutCubic(float value) {
        float inverted = 1.0F - clamp01(value);
        return 1.0F - inverted * inverted * inverted;
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static Color lerp(Color from, Color to, float amount) {
        float t = clamp01(amount);
        int r = (int) (from.getRed() + (to.getRed() - from.getRed()) * t);
        int g = (int) (from.getGreen() + (to.getGreen() - from.getGreen()) * t);
        int b = (int) (from.getBlue() + (to.getBlue() - from.getBlue()) * t);
        int a = (int) (from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t);
        return new Color(r, g, b, Math.max(0, Math.min(255, a)));
    }

    private static boolean contains(float x, float y, float width, float height,
                                    double pointX, double pointY) {
        return pointX >= x && pointX <= x + width && pointY >= y && pointY <= y + height;
    }

    private static String textOf(Supplier<String> supplier) {
        if (supplier == null) {
            return "";
        }
        String value = supplier.get();
        return value == null ? "" : value;
    }
}
