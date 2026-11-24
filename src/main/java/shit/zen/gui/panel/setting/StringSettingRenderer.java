package shit.zen.gui.panel.setting;

import java.awt.Color;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import shit.zen.ClientBase;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.StringSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Text field for {@link StringSetting}: a rounded filled field on the trailing
 * side of the row with a blinking caret, selection and live
 * {@link StringSetting#preview(String)} updates. Enter commits through
 * {@link StringSetting#commit(String)}; Escape restores the value captured when
 * editing began because {@link StringSetting#cancelPreview()} only drops the
 * preview buffer.
 */
public final class StringSettingRenderer extends ClientBase implements SettingRenderer {
    private static final float ROW_HEIGHT = 24.0f;
    private static final float FIELD_WIDTH = 120.0f;
    private static final float FIELD_HEIGHT = 18.0f;
    private static final float FIELD_TOP = 3.0f;
    private static final float FIELD_RADIUS = EpsilonGuiTheme.INPUT_RADIUS;
    private static final float FIELD_INSET = 4.0f;
    private static final float LABEL_SCALE = 0.68f;
    private static final float TEXT_SCALE = 0.60f;
    private static final float PLACEHOLDER_SCALE = 0.52f;
    private static final long CARET_PERIOD_MS = 1000L;

    private StringSetting focused;
    private String buffer;
    private String committedValue;
    private int cursor;
    private int selectionAnchor = -1;

    @Override
    public int render(GuiGraphics guiGraphics, Setting<?> setting, int x, int y, int width,
                      int mouseX, int mouseY, float alpha, float scale) {
        if (!(setting instanceof StringSetting stringSetting)) {
            return 0;
        }
        int rowHeight = dim(ROW_HEIGHT, scale);
        FontRenderer nameFont = font(LABEL_SCALE, scale);
        float nameY = y + (rowHeight - nameFont.getMetrics().capHeight()) * 0.5f;
        GlHelper.drawText(stringSetting.getName(), x, nameY, nameFont,
                withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha));

        int fieldWidth = Math.max(1, Math.min(dim(FIELD_WIDTH, scale), Math.max(1, width / 2)));
        int fieldHeight = Math.max(1, dim(FIELD_HEIGHT, scale));
        int fieldX = x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale) - fieldWidth);
        int fieldY = y + dim(FIELD_TOP, scale);
        boolean active = focused == stringSetting;
        int radius = Math.max(0, Math.min(dim(FIELD_RADIUS, scale), Math.min(fieldWidth, fieldHeight) / 2));
        rounded(guiGraphics, fieldX, fieldY, fieldWidth, fieldHeight, radius,
                withAlpha(active ? EpsilonGuiTheme.PRIMARY_ARGB : EpsilonGuiTheme.OUTLINE_SOFT_ARGB, alpha));
        int inset = Math.max(1, dim(FIELD_INSET, scale) / 2);
        rounded(guiGraphics, fieldX + inset, fieldY + inset,
                Math.max(0, fieldWidth - inset * 2), Math.max(0, fieldHeight - inset * 2),
                Math.max(0, radius - inset),
                withAlpha(active ? EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB
                        : EpsilonGuiTheme.SURFACE_CONTAINER_ARGB, alpha));

        drawField(guiGraphics, stringSetting, fieldX + inset, fieldY,
                Math.max(0, fieldWidth - inset * 2), fieldHeight, active, alpha, scale);
        return rowHeight;
    }

    @Override
    public boolean onClick(Setting<?> setting, int x, int y, int width, int mouseX, int mouseY,
                           int button, float scale) {
        if (!(setting instanceof StringSetting stringSetting) || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (inBounds(mouseX, mouseY, fieldX(x, width, scale), y + dim(FIELD_TOP, scale),
                fieldWidth(width, scale), Math.max(1, dim(FIELD_HEIGHT, scale)))) {
            beginEditing(stringSetting);
            return true;
        }
        if (focused != null) {
            endEditing(true);
        }
        return false;
    }

    @Override
    public boolean supports(Setting<?> setting) {
        return setting instanceof StringSetting;
    }

    @Override
    public int getHeight(Setting<?> setting, float scale) {
        return dim(ROW_HEIGHT, scale);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (focused == null) {
            return false;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            endEditing(true);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            endEditing(false);
            return true;
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_A -> {
                    selectionAnchor = 0;
                    cursor = buffer.length();
                    return true;
                }
                case GLFW.GLFW_KEY_C -> {
                    int[] range = selectionRange();
                    if (range[0] < range[1]) {
                        Minecraft.getInstance().keyboardHandler.setClipboard(buffer.substring(range[0], range[1]));
                    }
                    return true;
                }
                case GLFW.GLFW_KEY_V -> {
                    String clipboard = Minecraft.getInstance().keyboardHandler.getClipboard();
                    if (clipboard != null && !clipboard.isEmpty()) {
                        replaceSelection(StringSetting.normalize(clipboard));
                        previewBuffer();
                    }
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                int[] range = selectionRange();
                if (range[0] < range[1]) {
                    replaceSelection("");
                } else if (cursor > 0) {
                    buffer = buffer.substring(0, cursor - 1) + buffer.substring(cursor);
                    cursor--;
                }
                previewBuffer();
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                int[] range = selectionRange();
                if (range[0] < range[1]) {
                    replaceSelection("");
                } else if (cursor < buffer.length()) {
                    buffer = buffer.substring(0, cursor) + buffer.substring(cursor + 1);
                }
                previewBuffer();
                return true;
            }
            case GLFW.GLFW_KEY_LEFT -> {
                int[] range = selectionRange();
                cursor = range[0] < range[1] && selectionAnchor >= 0 ? range[0]
                        : Math.max(0, cursor - 1);
                selectionAnchor = -1;
                return true;
            }
            case GLFW.GLFW_KEY_RIGHT -> {
                int[] range = selectionRange();
                cursor = range[0] < range[1] && selectionAnchor >= 0 ? range[1]
                        : Math.min(buffer.length(), cursor + 1);
                selectionAnchor = -1;
                return true;
            }
            case GLFW.GLFW_KEY_HOME -> {
                cursor = 0;
                selectionAnchor = -1;
                return true;
            }
            case GLFW.GLFW_KEY_END -> {
                cursor = buffer.length();
                selectionAnchor = -1;
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (focused == null || c < ' ' || buffer.length() >= StringSetting.MAX_LENGTH) {
            return false;
        }
        replaceSelection(Character.toString(c));
        previewBuffer();
        return true;
    }

    @Override
    public void onFocusLost() {
        if (focused != null) {
            endEditing(true);
        }
    }

    @Override
    public void onMouseRelease(double mouseX, double mouseY, int button) {
    }

    private void beginEditing(StringSetting setting) {
        if (focused != null && focused != setting) {
            endEditing(true);
        }
        focused = setting;
        committedValue = setting.getValue() == null ? "" : setting.getValue();
        buffer = StringSetting.normalize(committedValue);
        cursor = buffer.length();
        selectionAnchor = -1;
    }

    private void endEditing(boolean commit) {
        StringSetting setting = focused;
        if (setting == null) {
            return;
        }
        focused = null;
        selectionAnchor = -1;
        if (commit) {
            setting.commit(buffer);
        } else {
            setting.cancelPreview();
            setting.commit(committedValue);
        }
        buffer = null;
        committedValue = null;
    }

    private void previewBuffer() {
        String text = StringSetting.normalize(buffer);
        if (text.length() > StringSetting.MAX_LENGTH) {
            text = text.substring(0, StringSetting.MAX_LENGTH);
        }
        buffer = text;
        cursor = Math.min(cursor, text.length());
        selectionAnchor = Math.min(selectionAnchor, text.length());
        focused.preview(text);
    }

    private void replaceSelection(String replacement) {
        int[] range = selectionRange();
        buffer = buffer.substring(0, range[0]) + replacement + buffer.substring(range[1]);
        cursor = range[0] + replacement.length();
        selectionAnchor = -1;
    }

    private int[] selectionRange() {
        if (selectionAnchor < 0) {
            return new int[]{cursor, cursor};
        }
        return new int[]{Math.min(selectionAnchor, cursor), Math.max(selectionAnchor, cursor)};
    }

    private static void drawCaret(GuiGraphics guiGraphics, float caretX, float textY,
                                  FontRenderer font, float alpha, float scale) {
        long cycle = System.currentTimeMillis() % CARET_PERIOD_MS;
        float pulse = 0.5f + 0.5f * (float) Math.sin(cycle * Math.PI * 2.0 / CARET_PERIOD_MS);
        RenderUtil.drawFilledRect(guiGraphics.pose(), caretX, textY,
                Math.max(1.0f, scale), Math.max(1.0f, font.getMetrics().capHeight()),
                withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * pulse));
    }

    private void drawField(GuiGraphics guiGraphics, StringSetting setting, float textX, float fieldY,
                           float fieldWidth, float fieldHeight, boolean active, float alpha, float scale) {
        FontRenderer font = font(TEXT_SCALE, scale);
        String text = active ? buffer : setting.getPreview();
        if (text == null) {
            text = "";
        }
        float textY = fieldY + Math.max(0.0f, (fieldHeight - font.getMetrics().capHeight()) * 0.5f);
        float available = Math.max(0.0f, fieldWidth - dim(2.0f, scale));
        if (text.isEmpty()) {
            FontRenderer placeholderFont = font(PLACEHOLDER_SCALE, scale);
            GlHelper.drawText("Empty", textX, fieldY + Math.max(0.0f,
                            (fieldHeight - placeholderFont.getMetrics().capHeight()) * 0.5f),
                    placeholderFont, withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB, alpha));
            if (active) {
                drawCaret(guiGraphics, textX, textY, font, alpha, scale);
            }
            return;
        }

        int start = 0;
        while (start < cursor) {
            float prefixWidth = GlHelper.getStringWidth(text.substring(start, cursor), font);
            if (prefixWidth <= available) {
                break;
            }
            start++;
        }
        String visible = GuiTextMetrics.trimToWidth(text.substring(start), available, font);
        int visibleLength = Math.min(visible.length(), text.length() - start);
        if (active && selectionAnchor >= 0) {
            int[] range = selectionRange();
            int from = Math.max(start, range[0]);
            int to = Math.min(start + visibleLength, range[1]);
            if (from < to) {
                float x1 = textX + GlHelper.getStringWidth(text.substring(start, from), font);
                float x2 = textX + GlHelper.getStringWidth(text.substring(start, to), font);
                RenderUtil.drawFilledRect(guiGraphics.pose(), x1, textY,
                        Math.max(0.0f, x2 - x1), font.getMetrics().capHeight(),
                        withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.32f));
            }
        }
        GlHelper.drawText(visible, textX, textY, font,
                withAlpha(active ? EpsilonGuiTheme.ON_PRIMARY_CONTAINER_ARGB
                        : EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha));
        if (active) {
            int caretIndex = Math.max(0, Math.min(visibleLength, cursor - start));
            float caretX = textX + GlHelper.getStringWidth(visible.substring(0, caretIndex), font);
            drawCaret(guiGraphics, Math.min(caretX, textX + available), textY, font, alpha, scale);
        }
    }

    private static int fieldWidth(int width, float scale) {
        return Math.max(1, Math.min(dim(FIELD_WIDTH, scale), Math.max(1, width / 2)));
    }

    private static int fieldX(int x, int width, float scale) {
        return x + Math.max(0, width - dim(EpsilonGuiTheme.ROW_TRAILING_INSET, scale)
                - fieldWidth(width, scale));
    }

    private static FontRenderer font(float baseScale, float uiScale) {
        return FontPresets.epsilonDefault(Math.max(1.0f,
                GuiTextMetrics.BASE_FONT_SIZE * baseScale * Math.max(0.0f, uiScale)));
    }

    private static boolean inBounds(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
    }

    private static int dim(float value, float scale) {
        return Math.max(0, Math.round(value * Math.max(0.0f, scale)));
    }

    private static int withAlpha(int color, float alpha) {
        int original = (color >>> 24) & 0xFF;
        int combined = Math.round(original * Math.max(0.0f, Math.min(1.0f, alpha)));
        return (combined << 24) | (color & 0xFFFFFF);
    }

    private static void rounded(GuiGraphics guiGraphics, float x, float y, float width,
                                float height, float radius, int color) {
        float safeWidth = Math.max(0.0f, width);
        float safeHeight = Math.max(0.0f, height);
        float safeRadius = Math.max(0.0f, Math.min(radius, Math.min(safeWidth, safeHeight) * 0.5f));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), x, y, safeWidth, safeHeight, safeRadius, color);
    }
}
