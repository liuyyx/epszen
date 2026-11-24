package shit.zen.epsilon.gui.popup;

import java.awt.Color;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.Renderer;
import shit.zen.render.RoundedRectangle;

/**
 * Epsilon 26.2 {@code gui/panel/popup/ConfirmActionPopup} 的 1.20.1 实现。
 *
 * <p>布局、文本缩放与动画逐项对齐源实现：卡片圆角 9、阴影模糊 14/alpha 112，
 * 标题/消息/详情位于 (12,10)/(12,24)/(12,37)，确认按钮在右、取消按钮在左，
 * 尺寸 68×24、间距 6、右边距 12、下边距 10。入场 160ms（上方 6px 滑入）与
 * 按钮悬停 120ms 均为 EASE_OUT_CUBIC。源实现由宿主绘制遮罩，这里按移植版
 * 弹窗的惯例自行绘制 rgba(0,0,0,50) scrim。</p>
 *
 * <p>配色全部取自 {@link EpsilonGuiTheme}：卡片 SURFACE_CONTAINER_LOW，
 * 标题/消息 TEXT_PRIMARY / TEXT_SECONDARY，详情 PRIMARY；确认按钮以 MD3
 * PRIMARY 高亮并使用 ON_PRIMARY 文字，取消按钮使用 SURFACE_CONTAINER(HIGH)
 * 与 TEXT_PRIMARY。字体统一为 {@code epsilonDefault}。所有宽高与半径均钳制
 * 为非负，文本按可用宽度截断并追加省略号。</p>
 */
public final class EpsilonConfirmPopup {

    /** 源 UiTree 文本缩放；字号为 epsilonDefault 基准尺寸乘以该缩放。 */
    private static final float TITLE_SCALE = 0.66F;
    private static final float MESSAGE_SCALE = 0.56F;
    private static final float DETAIL_SCALE = 0.60F;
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
    private static final long HOVER_DURATION_MS = 120L;
    private static final float SLIDE_DISTANCE = 6.0F;

    private static final float CARD_RADIUS = Math.max(0.0F, EpsilonGuiTheme.CARD_RADIUS);
    private static final float SHADOW_BLUR = Math.max(0.0F, EpsilonGuiTheme.POPUP_SHADOW_BLUR);

    private static final float TEXT_INSET = 12.0F;
    private static final float TITLE_Y = 10.0F;
    private static final float MESSAGE_Y = 24.0F;
    private static final float DETAIL_Y = 37.0F;

    private static final float BUTTON_WIDTH = 68.0F;
    private static final float BUTTON_HEIGHT = 24.0F;
    private static final float BUTTON_GAP = 6.0F;
    private static final float BUTTON_RIGHT_INSET = 12.0F;
    private static final float BUTTON_BOTTOM_INSET = 10.0F;
    private static final float BUTTON_LABEL_INSET = 8.0F;

    private static Color confirmBase() {
        return EpsilonGuiTheme.PRIMARY;
    }

    private static Color confirmHover() {
        return lerp(EpsilonGuiTheme.PRIMARY, EpsilonGuiTheme.ON_PRIMARY_CONTAINER, 0.6F);
    }

    private static Color confirmText() {
        return EpsilonGuiTheme.ON_PRIMARY;
    }

    private static Color cancelBase() {
        return EpsilonGuiTheme.SURFACE_CONTAINER_HIGH;
    }

    private static Color cancelHover() {
        return EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST;
    }

    private static Color cancelText() {
        return EpsilonGuiTheme.TEXT_PRIMARY;
    }

    /** Callback issued by the popup; only confirmation is mandatory. */
    @FunctionalInterface
    public interface Callback {
        void onConfirm();

        default void onCancel() {
        }
    }

    private final float x;
    private final float y;
    private final float width;
    private final float height;
    private final Supplier<String> titleSupplier;
    private final Supplier<String> messageSupplier;
    private final String detail;
    private final Supplier<String> confirmLabelSupplier;
    private final Supplier<String> cancelLabelSupplier;
    private final Callback callback;
    private final long createdNanos;

    private final Paint fillPaint = new Paint();
    private final Paint scrimPaint = new Paint();
    private final Paint textPaint = new Paint();
    private final HoverState confirmHover = new HoverState();
    private final HoverState cancelHover = new HoverState();

    private float cardY;
    private float confirmX;
    private float cancelX;
    private float buttonY;
    private float buttonWidth;
    private float buttonHeight;
    private boolean closeAfterClick;

    public EpsilonConfirmPopup(float x, float y, float width, float height,
                               Supplier<String> titleSupplier, Supplier<String> messageSupplier,
                               String detail, Supplier<String> confirmLabelSupplier,
                               Supplier<String> cancelLabelSupplier, Callback callback) {
        this.x = x;
        this.y = y;
        this.width = Math.max(0.0F, width);
        this.height = Math.max(0.0F, height);
        this.titleSupplier = Objects.requireNonNull(titleSupplier, "titleSupplier");
        this.messageSupplier = Objects.requireNonNull(messageSupplier, "messageSupplier");
        this.detail = detail;
        this.confirmLabelSupplier = Objects.requireNonNull(confirmLabelSupplier, "confirmLabelSupplier");
        this.cancelLabelSupplier = Objects.requireNonNull(cancelLabelSupplier, "cancelLabelSupplier");
        this.callback = Objects.requireNonNull(callback, "callback");
        this.createdNanos = System.nanoTime();
        updateLayout(y);
    }

    public EpsilonConfirmPopup(float x, float y, float width, float height,
                               String title, String message, String detail,
                               String confirmLabel, String cancelLabel, Callback callback) {
        this(x, y, width, height,
                constantSupplier(title), constantSupplier(message), detail,
                constantSupplier(confirmLabel), constantSupplier(cancelLabel), callback);
    }

    public EpsilonConfirmPopup(float x, float y, float width, float height,
                               String title, String message, String detail,
                               String confirmLabel, String cancelLabel, Runnable onConfirm) {
        this(x, y, width, height, title, message, detail, confirmLabel, cancelLabel,
                callbackFor(Objects.requireNonNull(onConfirm, "onConfirm")));
    }

    private static Supplier<String> constantSupplier(String value) {
        String text = value == null ? "" : value;
        return () -> text;
    }

    private static Callback callbackFor(Runnable onConfirm) {
        return new Callback() {
            @Override
            public void onConfirm() {
                onConfirm.run();
            }
        };
    }

    /**
     * Renders the popup. Safe to call both inside and outside an existing
     * {@link Renderer#render(GuiGraphics, java.util.function.Consumer)} block.
     */
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float open = easeOutCubic(progress(now - createdNanos, OPEN_DURATION_MS));
        cardY = y - (1.0F - open) * SLIDE_DISTANCE;
        updateLayout(cardY);

        confirmHover.update(now, contains(confirmX, buttonY, buttonWidth, buttonHeight, mouseX, mouseY));
        cancelHover.update(now, contains(cancelX, buttonY, buttonWidth, buttonHeight, mouseX, mouseY));

        final float alpha = open;
        Renderer.render(guiGraphics, context -> draw(context, alpha));
    }

    private void draw(DrawContext context, float alpha) {
        if (width <= 0.0F || height <= 0.0F || alpha <= 0.0F) {
            return;
        }
        int contentAlpha = (int) (255.0F * alpha + 0.5F);
        context.save();
        try {
            drawScrim(context, alpha);

            RoundedRectangle card = RoundedRectangle.ofXYWHR(x, cardY, width, height, CARD_RADIUS);
            context.drawBlurredRoundedRect(card, 0.0F, 0.0F, SHADOW_BLUR, 0.0F,
                    EpsilonGuiTheme.withAlpha(EpsilonGuiTheme.SHADOW,
                            (int) (EpsilonGuiTheme.POPUP_SHADOW_ALPHA * alpha)).getRGB());
            context.drawRoundedRect(card, fillPaint.setColor(EpsilonGuiTheme.withAlpha(
                    EpsilonGuiTheme.SURFACE_CONTAINER_LOW, contentAlpha).getRGB()));

            float textMaxWidth = Math.max(0.0F, width - TEXT_INSET * 2.0F);
            float textX = x + TEXT_INSET;
            context.drawString(GuiTextMetrics.trimToWidth(textOf(titleSupplier), textMaxWidth, TITLE_FONT),
                    textX, cardY + TITLE_Y, TITLE_FONT,
                    textPaint.setColor(EpsilonGuiTheme.withAlpha(
                            EpsilonGuiTheme.TEXT_PRIMARY, contentAlpha).getRGB()));
            context.drawString(GuiTextMetrics.trimToWidth(textOf(messageSupplier), textMaxWidth, MESSAGE_FONT),
                    textX, cardY + MESSAGE_Y, MESSAGE_FONT,
                    textPaint.setColor(EpsilonGuiTheme.withAlpha(
                            EpsilonGuiTheme.TEXT_SECONDARY, contentAlpha).getRGB()));
            if (detail != null && !detail.isBlank()) {
                context.drawString(GuiTextMetrics.trimToWidth(detail, textMaxWidth, DETAIL_FONT),
                        textX, cardY + DETAIL_Y, DETAIL_FONT,
                        textPaint.setColor(EpsilonGuiTheme.withAlpha(
                                EpsilonGuiTheme.PRIMARY, contentAlpha).getRGB()));
            }

            drawButton(context, cancelX, textOf(cancelLabelSupplier), cancelBase(), cancelHover(),
                    cancelText(), cancelHover.value, contentAlpha, alpha);
            drawButton(context, confirmX, textOf(confirmLabelSupplier), confirmBase(), confirmHover(),
                    confirmText(), confirmHover.value, contentAlpha, alpha);
        } finally {
            context.restore();
        }
    }

    private void drawButton(DrawContext context, float buttonX, String label,
                            Color base, Color hovered, Color textColor,
                            float hover, int contentAlpha, float alpha) {
        if (buttonWidth <= 0.0F || buttonHeight <= 0.0F) {
            return;
        }
        Color fill = lerp(base, hovered, hover * 0.35F);
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(buttonX, buttonY, buttonWidth, buttonHeight,
                        Math.max(0.0F, buttonHeight * 0.5F)),
                fillPaint.setColor(EpsilonGuiTheme.withAlpha(fill,
                        (int) (fill.getAlpha() * alpha + 0.5F)).getRGB()));

        String text = GuiTextMetrics.trimToWidth(label,
                Math.max(0.0F, buttonWidth - BUTTON_LABEL_INSET), BUTTON_FONT);
        float labelX = buttonX + Math.max(0.0F, (buttonWidth - BUTTON_FONT.getWidth(text)) * 0.5F);
        float labelY = buttonY + Math.max(0.0F, (buttonHeight - BUTTON_FONT.getHeight()) * 0.5F);
        context.drawString(text, labelX, labelY, BUTTON_FONT,
                textPaint.setColor(EpsilonGuiTheme.withAlpha(textColor, contentAlpha).getRGB()));
    }

    /** 源弹窗的遮罩由宿主绘制；这里按当前入场进度补上全屏 rgba(0,0,0,50)。 */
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
        int scrimAlpha = (int) (EpsilonGuiTheme.SCRIM.getAlpha() * alpha);
        if (screenWidth <= 0 || screenHeight <= 0 || scrimAlpha <= 0) {
            return;
        }
        context.drawRectXYWH(0.0F, 0.0F, screenWidth, screenHeight,
                scrimPaint.setColor(EpsilonGuiTheme.withAlpha(
                        EpsilonGuiTheme.SCRIM, scrimAlpha).getRGB()));
    }

    /** Handles a left click; returns true when the popup consumed the click. */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        closeAfterClick = false;
        if (button != 0 || !contains(x, y, width, height, mouseX, mouseY)) {
            return false;
        }
        long now = System.nanoTime();
        float open = easeOutCubic(progress(now - createdNanos, OPEN_DURATION_MS));
        updateLayout(y - (1.0F - open) * SLIDE_DISTANCE);
        if (contains(confirmX, buttonY, buttonWidth, buttonHeight, mouseX, mouseY)) {
            callback.onConfirm();
            closeAfterClick = true;
        } else if (contains(cancelX, buttonY, buttonWidth, buttonHeight, mouseX, mouseY)) {
            callback.onCancel();
            closeAfterClick = true;
        }
        return true;
    }

    public boolean shouldCloseAfterClick() {
        return closeAfterClick;
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    public float getWidth() {
        return width;
    }

    public float getHeight() {
        return height;
    }

    private void updateLayout(float popupY) {
        buttonWidth = Math.max(0.0F, Math.min(BUTTON_WIDTH, width));
        buttonHeight = Math.max(0.0F, Math.min(BUTTON_HEIGHT, height));
        confirmX = x + Math.max(0.0F, width - BUTTON_WIDTH - BUTTON_RIGHT_INSET);
        cancelX = x + Math.max(0.0F, width - BUTTON_WIDTH * 2.0F - BUTTON_GAP - BUTTON_RIGHT_INSET);
        buttonY = popupY + Math.max(0.0F, height - BUTTON_HEIGHT - BUTTON_BOTTOM_INSET);
    }

    private static float progress(long elapsedNanos, long durationMs) {
        if (elapsedNanos <= 0L) {
            return 0.0F;
        }
        if (durationMs <= 0L) {
            return 1.0F;
        }
        return clamp01((float) elapsedNanos / (float) (durationMs * NANOS_PER_MILLI));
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

    private static boolean contains(float rectX, float rectY, float rectWidth, float rectHeight,
                                    double pointX, double pointY) {
        return pointX >= rectX && pointX <= rectX + rectWidth
                && pointY >= rectY && pointY <= rectY + rectHeight;
    }

    private static String textOf(Supplier<String> supplier) {
        if (supplier == null) {
            return "";
        }
        String value = supplier.get();
        return value == null ? "" : value;
    }

    /** 120ms EASE_OUT_CUBIC 悬停过渡，目标变化时从当前值重新起步。 */
    private static final class HoverState {
        private float value;
        private float startValue;
        private float target;
        private long startNanos;

        private void update(long now, boolean hovered) {
            float nextTarget = hovered ? 1.0F : 0.0F;
            if (nextTarget != target) {
                startValue = value;
                target = nextTarget;
                startNanos = now;
            }
            float eased = easeOutCubic(progress(now - startNanos, HOVER_DURATION_MS));
            value = clamp01(startValue + (target - startValue) * eased);
        }
    }
}
