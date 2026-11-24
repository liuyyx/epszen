package shit.zen.epsilon.gui.popup;

import java.awt.Color;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Renderer;
import shit.zen.render.RoundedRectangle;

/**
 * Epsilon 26.2 {@code gui/panel/popup/ColorPickerPopup} 的 1.20.1 重写。
 *
 * <p>布局与配色逐项取自源 ColorPickerPopup：x+8/y+8 的 34px 预览条、
 * 24px 棋盘格色块、x+8/y+50 起每 24px 一条的 RGBA 通道行、4px 滑道与
 * 18x16 数值框；卡片半径 9、阴影模糊 14/alpha112。饱和度/明度面板与色相条
 * 取自同源的 {@code ColorWidget}（48px 渐变面板、6px 水平色相条）。</p>
 *
 * <p>滑杆与取色面板拖动期间只更新待定值，松手后提交；键盘输入立即写回设置。
 * 所有宽高与半径均钳制为非负，保持原有公共 API。</p>
 */
public class EpsilonColorPickerPopup {

    private enum Channel {
        RED("R", new Color(239, 83, 80)),
        GREEN("G", new Color(102, 187, 106)),
        BLUE("B", new Color(66, 165, 245)),
        ALPHA("A", EpsilonGuiTheme.PRIMARY);

        private final String label;
        private final Color accent;

        Channel(String label, Color accent) {
            this.label = label;
            this.accent = accent;
        }
    }

    private enum DragMode { NONE, TRACK, SATURATION_VALUE, HUE }

    private static final Color SHADOW = new Color(0, 0, 0, EpsilonGuiTheme.POPUP_SHADOW_ALPHA);

    private static final float PADDING = 8.0f;
    private static final float PREVIEW_HEIGHT = 34.0f;
    private static final float SWATCH_SIZE = 24.0f;
    private static final float PALETTE_HEIGHT = 48.0f;
    private static final float PALETTE_GAP = 3.0f;
    private static final float HUE_HEIGHT = 6.0f;
    private static final float HUE_TO_ROWS_GAP = 6.0f;
    private static final float ROW_PITCH = 24.0f;
    private static final float ROW_HEIGHT = 20.0f;
    private static final float OPEN_OFFSET = 6.0f;

    private static final float HEX_SCALE = 0.64f;
    private static final float RGB_LABEL_SCALE = 0.52f;
    private static final float CHANNEL_SCALE = 0.58f;
    private static final float VALUE_SCALE = 0.52f;
    private static final float INDICATOR_SCALE = 0.54f;

    private static final FontRenderer HEX_FONT = font(HEX_SCALE);
    private static final FontRenderer RGB_LABEL_FONT = font(RGB_LABEL_SCALE);
    private static final FontRenderer CHANNEL_FONT = font(CHANNEL_SCALE);
    private static final FontRenderer VALUE_FONT = font(VALUE_SCALE);
    private static final FontRenderer INDICATOR_FONT = font(INDICATOR_SCALE);

    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final ColorSetting setting;
    private final boolean allowAlpha;
    private final float[] indicatorProgress = new float[4];

    private Color pendingValue;
    private Channel draggingChannel;
    private Channel focusedChannel;
    private DragMode dragMode = DragMode.NONE;
    private String inputBuffer;
    private int cursorIndex;
    private float openProgress;
    private float cardY;
    private float hue;

    public EpsilonColorPickerPopup(int x, int y, int width, int height, ColorSetting setting) {
        this(x, y, width, height, setting, true);
    }

    public EpsilonColorPickerPopup(int x, int y, int width, int height, ColorSetting setting, boolean allowAlpha) {
        this.x = x;
        this.y = y;
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        this.setting = setting;
        this.allowAlpha = allowAlpha;
        this.cardY = y;
    }

    public int getX() {
        return this.x;
    }

    public int getY() {
        return this.y;
    }

    public int getWidth() {
        return this.width;
    }

    public int getHeight() {
        return this.height;
    }

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (graphics == null) {
            return;
        }
        this.openProgress = approach(this.openProgress, 1.0f, 0.22f);
        final float progress = Mth.clamp(this.openProgress, 0.0f, 1.0f);
        this.cardY = this.y - (1.0f - progress) * OPEN_OFFSET;
        final float cardHeight = popupHeight();
        final float popupY = this.cardY;

        Renderer.render(graphics, context -> {
            context.drawBlurredRoundedRect(
                    RoundedRectangle.ofXYWHR(this.x, popupY, this.width, cardHeight, cardRadius(this.width, cardHeight)),
                    0.0f, 0.0f, EpsilonGuiTheme.POPUP_SHADOW_BLUR, 0.0f, rgba(SHADOW, progress));
            roundRect(context, new Rect(this.x, popupY, this.width, cardHeight),
                    EpsilonGuiTheme.CARD_RADIUS, EpsilonGuiTheme.SURFACE_CONTAINER_LOW, 1.0f);

            drawPreview(context, popupY, progress);
            drawHsv(context, popupY, progress);
            drawChannels(context, popupY, mouseX, mouseY, progress);
        });
    }

    private void drawPreview(DrawContext context, float popupY, float progress) {
        Rect preview = previewBounds(popupY);
        Rect swatch = swatchBounds(popupY);
        Color visible = getVisibleColor();

        roundRect(context, preview, 10.0f, EpsilonGuiTheme.SURFACE_CONTAINER, 1.0f);
        roundRect(context, swatch, 8.0f, EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 1.0f);
        if (this.allowAlpha) {
            drawCheckerboard(context, swatch, 1.0f);
        }
        roundRect(context, swatch, 8.0f, visible, 1.0f);
        roundRect(context, swatch, 8.0f, EpsilonGuiTheme.OUTLINE_SOFT, progress);

        float textX = preview.x + 40.0f;
        text(context, formatHex(visible), textX, preview.y + 8.0f, HEX_FONT,
                EpsilonGuiTheme.TEXT_PRIMARY, progress);
        text(context, this.allowAlpha ? "RGBA" : "RGB", textX, preview.y + 19.0f, RGB_LABEL_FONT,
                EpsilonGuiTheme.TEXT_SECONDARY, progress);
    }

    private void drawHsv(DrawContext context, float popupY, float progress) {
        Color visible = getVisibleColor();
        float[] hsb = Color.RGBtoHSB(visible.getRed(), visible.getGreen(), visible.getBlue(), null);
        if (hsb[1] > 0.02f) {
            this.hue = hsb[0];
        }

        Rect palette = paletteBounds(popupY);
        Rect hueBar = hueBounds(palette);
        Color pureHue = Color.getHSBColor(this.hue, 1.0f, 1.0f);

        fillRect(context, palette.x - 1.0f, palette.y - 1.0f,
                palette.width + 2.0f, palette.height + 2.0f,
                EpsilonGuiTheme.withAlpha(Color.WHITE, 45), progress);
        if (palette.width > 0.0f && palette.height > 0.0f) {
            int columns = Math.max(1, Math.min(64, (int) Math.ceil(palette.width / 2.0f)));
            int rows = 12;
            for (int column = 0; column < columns; column++) {
                Color base = lerp(Color.WHITE, pureHue, (column + 0.5f) / columns);
                float columnX = palette.x + palette.width * column / columns;
                float columnWidth = palette.width / columns + 0.5f;
                for (int row = 0; row < rows; row++) {
                    Color shade = lerp(base, Color.BLACK, (row + 0.5f) / rows);
                    fillRect(context, columnX, palette.y + palette.height * row / rows,
                            columnWidth, palette.height / rows + 0.5f, shade, progress);
                }
            }
        }

        if (hueBar.width > 0.0f && hueBar.height > 0.0f) {
            int bands = Math.max(1, Math.min(180, (int) Math.ceil(hueBar.width)));
            for (int band = 0; band < bands; band++) {
                fillRect(context, hueBar.x + hueBar.width * band / bands, hueBar.y,
                        hueBar.width / bands + 0.5f, hueBar.height,
                        Color.getHSBColor((float) band / bands, 1.0f, 1.0f), progress);
            }
            float hueX = hueBar.x + hueBar.width * Mth.clamp(this.hue, 0.0f, 1.0f);
            fillRect(context, hueX - 2.5f, hueBar.y - 2.0f, 5.0f, hueBar.height + 4.0f,
                    new Color(0, 0, 0, 145), progress);
            fillRect(context, hueX - 1.5f, hueBar.y - 1.0f, 3.0f, hueBar.height + 2.0f,
                    Color.WHITE, progress);
        }

        float cursorX = palette.x + palette.width * Mth.clamp(hsb[1], 0.0f, 1.0f);
        float cursorY = palette.y + palette.height * (1.0f - Mth.clamp(hsb[2], 0.0f, 1.0f));
        fillRect(context, cursorX - 3.0f, cursorY - 3.0f, 6.0f, 6.0f,
                new Color(0, 0, 0, 135), progress);
        fillRect(context, cursorX - 2.0f, cursorY - 2.0f, 4.0f, 4.0f, Color.WHITE, progress);
    }

    private void drawChannels(DrawContext context, float popupY, int mouseX, int mouseY, float progress) {
        Channel[] channels = getChannels();
        for (int i = 0; i < channels.length; i++) {
            Channel channel = channels[i];
            Rect row = channelRowBounds(popupY, i);
            Rect track = trackBounds(row);
            Rect value = valueBounds(row);
            boolean hovered = row.contains(mouseX, mouseY);
            float target = hovered || this.draggingChannel == channel ? 1.0f : 0.0f;
            this.indicatorProgress[i] = approach(this.indicatorProgress[i], target, 0.25f);

            float amount = getChannelValue(channel) / 255.0f;
            Color rowSurface = hovered ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH : EpsilonGuiTheme.SURFACE_CONTAINER;
            roundRect(context, row, 8.0f, rowSurface, progress);
            text(context, channel.label, row.x + 8.0f, row.y + 6.5f,
                    CHANNEL_FONT, EpsilonGuiTheme.TEXT_SECONDARY, progress);

            roundRect(context, track, 2.5f, EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, progress);
            if (track.width > 0.0f && amount > 0.0f) {
                roundRect(context, new Rect(track.x, track.y, track.width * amount, track.height),
                        3.0f, channel.accent, progress);
            }
            float handleX = track.x + track.width * amount - 2.0f;
            roundRect(context, new Rect(handleX, track.y - 4.0f, 4.0f, 12.0f),
                    2.0f, EpsilonGuiTheme.ON_PRIMARY_CONTAINER, progress);

            boolean focused = this.focusedChannel == channel;
            String valueText = focused ? getDisplayBuffer() : Integer.toString(getChannelValue(channel));
            drawValueBox(context, value, valueText, focused, progress);
            if (this.indicatorProgress[i] > 0.01f) {
                drawValueIndicator(context, handleX + 2.0f, row.y - 4.0f,
                        Integer.toString(getChannelValue(channel)), this.indicatorProgress[i] * progress);
            }
        }
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT
                || !contains(this.x, this.cardY, this.width, popupHeight(), mouseX, mouseY)) {
            return false;
        }

        Channel[] channels = getChannels();
        for (int i = 0; i < channels.length; i++) {
            Channel channel = channels[i];
            Rect row = channelRowBounds(this.cardY, i);
            Rect track = trackBounds(row);
            Rect value = valueBounds(row);
            if (value.contains(mouseX, mouseY)) {
                this.dragMode = DragMode.NONE;
                this.draggingChannel = null;
                this.focusedChannel = channel;
                this.inputBuffer = Integer.toString(getChannelValue(channel));
                this.cursorIndex = getCursorIndex(mouseX, value, this.inputBuffer);
                return true;
            }
            Rect interactive = new Rect(track.x, track.y - 5.0f, track.width, track.height + 10.0f);
            if (interactive.contains(mouseX, mouseY)) {
                this.dragMode = DragMode.TRACK;
                this.draggingChannel = channel;
                this.focusedChannel = null;
                this.inputBuffer = null;
                updateChannelFromMouse(channel, mouseX, track);
                return true;
            }
        }

        Rect palette = paletteBounds(this.cardY);
        if (palette.contains(mouseX, mouseY)) {
            this.dragMode = DragMode.SATURATION_VALUE;
            this.draggingChannel = null;
            this.focusedChannel = null;
            this.inputBuffer = null;
            updateFromSaturationValue(mouseX, mouseY, palette);
            return true;
        }
        Rect hueBar = hueBounds(palette);
        if (hueBar.contains(mouseX, mouseY)) {
            this.dragMode = DragMode.HUE;
            this.draggingChannel = null;
            this.focusedChannel = null;
            this.inputBuffer = null;
            updateFromHue(mouseX, hueBar);
            return true;
        }

        this.dragMode = DragMode.NONE;
        this.draggingChannel = null;
        this.focusedChannel = null;
        this.inputBuffer = null;
        return true;
    }

    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean wasDrag = button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.dragMode != DragMode.NONE;
        if (wasDrag) {
            commitPendingColor();
        }
        this.dragMode = DragMode.NONE;
        this.draggingChannel = null;
        return wasDrag;
    }

    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || this.dragMode == DragMode.NONE) {
            return false;
        }
        switch (this.dragMode) {
            case TRACK -> {
                if (this.draggingChannel == null) {
                    return false;
                }
                int index = getChannelIndex(this.draggingChannel);
                updateChannelFromMouse(this.draggingChannel, mouseX,
                        trackBounds(channelRowBounds(this.cardY, index)));
            }
            case SATURATION_VALUE -> updateFromSaturationValue(mouseX, mouseY,
                    paletteBounds(this.cardY));
            case HUE -> updateFromHue(mouseX, hueBounds(paletteBounds(this.cardY)));
            default -> {
                return false;
            }
        }
        return true;
    }

    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.focusedChannel == null) {
            return false;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_ENTER:
            case GLFW.GLFW_KEY_KP_ENTER:
                commitInput();
                this.focusedChannel = null;
                this.inputBuffer = null;
                return true;
            case GLFW.GLFW_KEY_ESCAPE:
                this.focusedChannel = null;
                this.inputBuffer = null;
                return true;
            case GLFW.GLFW_KEY_BACKSPACE:
                if (this.inputBuffer != null && this.cursorIndex > 0) {
                    this.inputBuffer = this.inputBuffer.substring(0, this.cursorIndex - 1)
                            + this.inputBuffer.substring(this.cursorIndex);
                    this.cursorIndex--;
                    applyInputValue();
                }
                return true;
            case GLFW.GLFW_KEY_DELETE:
                if (this.inputBuffer != null && this.cursorIndex < this.inputBuffer.length()) {
                    this.inputBuffer = this.inputBuffer.substring(0, this.cursorIndex)
                            + this.inputBuffer.substring(this.cursorIndex + 1);
                    applyInputValue();
                }
                return true;
            case GLFW.GLFW_KEY_LEFT:
                this.cursorIndex = Math.max(0, this.cursorIndex - 1);
                return true;
            case GLFW.GLFW_KEY_RIGHT:
                this.cursorIndex = Math.min(getDisplayBuffer().length(), this.cursorIndex + 1);
                return true;
            default:
                return false;
        }
    }

    public boolean charTyped(char codePoint, int modifiers) {
        if (this.focusedChannel == null || codePoint < '0' || codePoint > '9') {
            return false;
        }
        String current = getDisplayBuffer();
        if (current.length() >= 3 || this.cursorIndex < 0 || this.cursorIndex > current.length()) {
            return true;
        }
        this.inputBuffer = current.substring(0, this.cursorIndex) + codePoint + current.substring(this.cursorIndex);
        this.cursorIndex++;
        applyInputValue();
        return true;
    }

    /** 释放临时交互状态；不持有原生资源。 */
    public void close() {
        this.pendingValue = null;
        this.draggingChannel = null;
        this.focusedChannel = null;
        this.dragMode = DragMode.NONE;
        this.inputBuffer = null;
        this.cursorIndex = 0;
    }

    private float popupHeight() {
        float required = PADDING + PREVIEW_HEIGHT + PALETTE_GAP + PALETTE_HEIGHT + PALETTE_GAP
                + HUE_HEIGHT + HUE_TO_ROWS_GAP + getChannels().length * ROW_PITCH + PADDING;
        return Math.max(0.0f, Math.max(this.height, required));
    }

    private Rect previewBounds(float popupY) {
        return new Rect(this.x + PADDING, popupY + PADDING,
                this.width - PADDING * 2.0f, PREVIEW_HEIGHT);
    }

    private Rect swatchBounds(float popupY) {
        return new Rect(this.x + PADDING + 6.0f, popupY + PADDING + 5.0f, SWATCH_SIZE, SWATCH_SIZE);
    }

    private Rect paletteBounds(float popupY) {
        Rect preview = previewBounds(popupY);
        return new Rect(preview.x, preview.bottom() + PALETTE_GAP, preview.width, PALETTE_HEIGHT);
    }

    private Rect hueBounds(Rect palette) {
        return new Rect(palette.x, palette.bottom() + PALETTE_GAP, palette.width, HUE_HEIGHT);
    }

    private Rect channelRowBounds(float popupY, int index) {
        Rect hueBar = hueBounds(paletteBounds(popupY));
        return new Rect(this.x + PADDING,
                hueBar.bottom() + HUE_TO_ROWS_GAP + index * ROW_PITCH,
                this.width - PADDING * 2.0f, ROW_HEIGHT);
    }

    private Rect trackBounds(Rect row) {
        return new Rect(row.x + 18.0f, row.y + 8.0f, row.width - 48.0f, 4.0f);
    }

    private Rect valueBounds(Rect row) {
        return new Rect(row.right() - 24.0f, row.y + 2.0f, 18.0f, 16.0f);
    }

    private Channel[] getChannels() {
        return this.allowAlpha
                ? new Channel[]{Channel.RED, Channel.GREEN, Channel.BLUE, Channel.ALPHA}
                : new Channel[]{Channel.RED, Channel.GREEN, Channel.BLUE};
    }

    private int getChannelIndex(Channel channel) {
        Channel[] channels = getChannels();
        for (int i = 0; i < channels.length; i++) {
            if (channels[i] == channel) {
                return i;
            }
        }
        return 0;
    }

    private int getChannelValue(Channel channel) {
        Color color = getVisibleColor();
        switch (channel) {
            case RED:
                return color.getRed();
            case GREEN:
                return color.getGreen();
            case BLUE:
                return color.getBlue();
            default:
                return color.getAlpha();
        }
    }

    private void updateChannelFromMouse(Channel channel, double mouseX, Rect track) {
        double progress = (mouseX - track.x) / Math.max(1.0, track.width);
        int value = Mth.clamp((int) Math.round(Mth.clamp(progress, 0.0, 1.0) * 255.0), 0, 255);
        previewColor(withChannel(getVisibleColor(), channel, value));
    }

    private void updateFromSaturationValue(double mouseX, double mouseY, Rect palette) {
        float saturation = Mth.clamp((float) ((mouseX - palette.x) / Math.max(1.0, palette.width)), 0.0f, 1.0f);
        float brightness = 1.0f - Mth.clamp((float) ((mouseY - palette.y) / Math.max(1.0, palette.height)), 0.0f, 1.0f);
        applyHsv(this.hue, saturation, brightness);
    }

    private void updateFromHue(double mouseX, Rect hueBar) {
        float nextHue = Mth.clamp((float) ((mouseX - hueBar.x) / Math.max(1.0, hueBar.width)), 0.0f, 1.0f);
        Color visible = getVisibleColor();
        float[] hsb = Color.RGBtoHSB(visible.getRed(), visible.getGreen(), visible.getBlue(), null);
        applyHsv(nextHue, hsb[1], hsb[2]);
    }

    private void applyHsv(float nextHue, float saturation, float brightness) {
        Color current = getVisibleColor();
        Color rgb = Color.getHSBColor(Mth.clamp(nextHue, 0.0f, 1.0f),
                Mth.clamp(saturation, 0.0f, 1.0f), Mth.clamp(brightness, 0.0f, 1.0f));
        this.hue = Mth.clamp(nextHue, 0.0f, 1.0f);
        previewColor(new Color(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), current.getAlpha()));
    }

    private String formatHex(Color color) {
        if (this.allowAlpha) {
            return String.format("#%02X%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha());
        }
        return String.format("#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }

    private void drawValueIndicator(DrawContext context, float anchorX, float rowTop,
                                    String valueText, float progress) {
        if (progress <= 0.0f) {
            return;
        }
        float textWidth = GlHelper.getStringWidth(valueText, INDICATOR_FONT);
        float bubbleWidth = textWidth + 12.0f;
        float bubbleHeight = 16.0f;
        float bubbleX = anchorX - bubbleWidth / 2.0f;
        float bubbleY = rowTop - 14.0f - (1.0f - progress) * 4.0f;
        roundRect(context, new Rect(bubbleX, bubbleY, bubbleWidth, bubbleHeight), 8.0f,
                EpsilonGuiTheme.INVERSE_SURFACE, progress);
        text(context, valueText, bubbleX + (bubbleWidth - textWidth) * 0.5f,
                bubbleY + (bubbleHeight - GuiTextMetrics.lineHeight(INDICATOR_FONT)) * 0.5f,
                INDICATOR_FONT, EpsilonGuiTheme.INVERSE_ON_SURFACE, progress);
    }

    private void drawValueBox(DrawContext context, Rect bounds, String valueText,
                              boolean focused, float progress) {
        Color boxColor = focused ? EpsilonGuiTheme.INVERSE_SURFACE
                : lerp(EpsilonGuiTheme.SURFACE_CONTAINER, EpsilonGuiTheme.SURFACE_CONTAINER_HIGHEST, 0.85f);
        Color textColor = focused ? EpsilonGuiTheme.INVERSE_ON_SURFACE : EpsilonGuiTheme.TEXT_PRIMARY;
        roundRect(context, bounds, 6.0f, boxColor, progress);
        float textWidth = GlHelper.getStringWidth(valueText, VALUE_FONT);
        float textX = bounds.x + Math.max(0.0f, (bounds.width - textWidth) * 0.5f);
        float textY = bounds.y + Math.max(0.0f,
                (bounds.height - GuiTextMetrics.lineHeight(VALUE_FONT)) * 0.5f);
        text(context, valueText, textX, textY, VALUE_FONT, textColor, progress);
        if (focused) {
            int prefix = Math.min(this.cursorIndex, valueText.length());
            float caretX = textX + GlHelper.getStringWidth(valueText.substring(0, prefix), VALUE_FONT);
            fillRect(context, caretX, bounds.y + 3.0f, 1.0f,
                    Math.max(0.0f, bounds.height - 6.0f), textColor, progress);
        }
    }

    private void drawCheckerboard(DrawContext context, Rect bounds, float progress) {
        float inset = 2.0f;
        float cell = 4.0f;
        for (float yy = bounds.y + inset; yy < bounds.bottom() - inset; yy += cell) {
            for (float xx = bounds.x + inset; xx < bounds.right() - inset; xx += cell) {
                int ix = (int) Math.floor((xx - bounds.x) / cell);
                int iy = (int) Math.floor((yy - bounds.y) / cell);
                Color color = ((ix + iy) & 1) == 0
                        ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH : EpsilonGuiTheme.SURFACE_CONTAINER;
                fillRect(context, xx, yy, Math.min(cell, bounds.right() - inset - xx),
                        Math.min(cell, bounds.bottom() - inset - yy), color, progress);
            }
        }
    }

    private void commitInput() {
        if (this.focusedChannel == null || this.inputBuffer == null || this.inputBuffer.isBlank()) {
            return;
        }
        int value;
        try {
            value = Mth.clamp(Integer.parseInt(this.inputBuffer), 0, 255);
        } catch (NumberFormatException ignored) {
            value = getChannelValue(this.focusedChannel);
        }
        applyColorNow(withChannel(getVisibleColor(), this.focusedChannel, value));
        this.inputBuffer = Integer.toString(value);
        this.cursorIndex = this.inputBuffer.length();
    }

    /** 键盘编辑过程中立即把合法数值写回设置，不改动光标与缓冲。 */
    private void applyInputValue() {
        if (this.focusedChannel == null || this.inputBuffer == null || this.inputBuffer.isBlank()) {
            return;
        }
        try {
            int value = Mth.clamp(Integer.parseInt(this.inputBuffer), 0, 255);
            applyColorNow(withChannel(getVisibleColor(), this.focusedChannel, value));
        } catch (NumberFormatException ignored) {
            // 空的或非数字缓冲只保留显示，不写回设置。
        }
    }

    private static Color withChannel(Color current, Channel channel, int value) {
        int clamped = Mth.clamp(value, 0, 255);
        switch (channel) {
            case RED:
                return new Color(clamped, current.getGreen(), current.getBlue(), current.getAlpha());
            case GREEN:
                return new Color(current.getRed(), clamped, current.getBlue(), current.getAlpha());
            case BLUE:
                return new Color(current.getRed(), current.getGreen(), clamped, current.getAlpha());
            default:
                return new Color(current.getRed(), current.getGreen(), current.getBlue(), clamped);
        }
    }

    private String getDisplayBuffer() {
        if (this.focusedChannel == null) {
            return "";
        }
        return this.inputBuffer == null ? Integer.toString(getChannelValue(this.focusedChannel)) : this.inputBuffer;
    }

    private int getCursorIndex(double mouseX, Rect fieldBounds, String value) {
        float textWidth = GlHelper.getStringWidth(value, VALUE_FONT);
        float textStart = fieldBounds.x + Math.max(0.0f, (fieldBounds.width - textWidth) * 0.5f);
        for (int i = 0; i <= value.length(); i++) {
            if (mouseX <= textStart + GlHelper.getStringWidth(value.substring(0, i), VALUE_FONT)) {
                return i;
            }
        }
        return value.length();
    }

    private Color getVisibleColor() {
        Color value = this.pendingValue != null ? this.pendingValue : (this.setting == null ? null : this.setting.getValue());
        return value != null ? value : new Color(255, 255, 255, 255);
    }

    private void previewColor(Color color) {
        this.pendingValue = color;
    }

    private void applyColorNow(Color color) {
        this.pendingValue = null;
        if (this.setting != null) {
            this.setting.setValue(color);
        }
    }

    private void commitPendingColor() {
        if (this.pendingValue != null) {
            applyColorNow(this.pendingValue);
        }
    }

    private static FontRenderer font(float scale) {
        return FontPresets.epsilonDefault(GuiTextMetrics.BASE_FONT_SIZE * Math.max(0.0f, scale));
    }

    private static void text(DrawContext context, String value, float x, float y,
                             FontRenderer font, Color color, float progress) {
        GlHelper.drawText(value, x, y, font, rgba(color, progress));
    }

    private static void roundRect(DrawContext context, Rect bounds, float radius, Color color, float progress) {
        float safe = Math.min(Math.max(0.0f, radius), Math.min(bounds.width, bounds.height) * 0.5f);
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(bounds.x, bounds.y, bounds.width, bounds.height, safe),
                GlHelper.toPaint(rgba(color, progress)));
    }

    private static void fillRect(DrawContext context, float x, float y, float width, float height,
                                 Color color, float progress) {
        context.drawRectXYWH(x, y, Math.max(0.0f, width), Math.max(0.0f, height),
                GlHelper.toPaint(rgba(color, progress)));
    }

    private static float cardRadius(float width, float height) {
        return Math.min(EpsilonGuiTheme.CARD_RADIUS, Math.min(width, height) * 0.5f);
    }

    private static int rgba(Color color, float progress) {
        float alpha = Mth.clamp(progress, 0.0f, 1.0f) * Mth.clamp(color.getAlpha() / 255.0f, 0.0f, 1.0f);
        return EpsilonGuiTheme.withAlpha(color, Mth.clamp((int) (alpha * 255.0f), 0, 255)).getRGB();
    }

    private static Color lerp(Color from, Color to, float amount) {
        float t = Mth.clamp(amount, 0.0f, 1.0f);
        return new Color(
                Mth.clamp(Math.round(from.getRed() + (to.getRed() - from.getRed()) * t), 0, 255),
                Mth.clamp(Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * t), 0, 255),
                Mth.clamp(Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * t), 0, 255),
                Mth.clamp(Math.round(from.getAlpha() + (to.getAlpha() - from.getAlpha()) * t), 0, 255));
    }

    private static boolean contains(float x, float y, float width, float height, double px, double py) {
        return px >= x && px <= x + Math.max(0.0f, width)
                && py >= y && py <= y + Math.max(0.0f, height);
    }

    private static float approach(float current, float target, float factor) {
        float next = current + (target - current) * factor;
        return Math.abs(target - next) < 0.005f ? target : next;
    }

    private static final class Rect {
        private final float x;
        private final float y;
        private final float width;
        private final float height;

        private Rect(float x, float y, float width, float height) {
            this.x = x;
            this.y = y;
            this.width = Math.max(0.0f, width);
            this.height = Math.max(0.0f, height);
        }

        private boolean contains(double px, double py) {
            return px >= this.x && px <= this.right() && py >= this.y && py <= this.bottom();
        }

        private float right() {
            return this.x + this.width;
        }

        private float bottom() {
            return this.y + this.height;
        }
    }
}
