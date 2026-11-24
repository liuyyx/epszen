package shit.zen.gui.panel;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiGraphics;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.PanelClickGui;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.GlHelper;
import shit.zen.render.Rectangle;
import shit.zen.render.Renderer;
import shit.zen.render.TextGlow;
import shit.zen.utils.math.LerpUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 26.2 弹窗风格的个人设置卡片（1.20.1 实现）。
 *
 * <p>卡片采用 MD3 CARD_RADIUS=9 的圆角、POPUP_SHADOW_ALPHA=112 投影与
 * rgba(0,0,0,50) 全屏 scrim；下拉面板使用 DropdownTheme 的 130 宽、
 * 19 项高与 3 间距。配色取 {@link EpsilonGuiTheme}，字体取
 * {@code FontPresets.epsilonDefault}/{@code epsilonIcons}。所有派生宽高、
 * 半径均钳制为非负。
 */
public class SettingsPopup extends ClientBase {

    /** EpsilonGuiTheme 未导出的两项 MD3 色值，与 EpsilonEnumPopup 保持一致。 */
    private static final Color SHADOW = new Color(0, 0, 0, EpsilonGuiTheme.POPUP_SHADOW_ALPHA);
    private static final Color SECONDARY_CONTAINER = new Color(74, 68, 88, 236);
    private static final Color ON_SECONDARY_CONTAINER = new Color(232, 222, 248);

    private static final float POPUP_WIDTH = 260.0f;
    private static final float POPUP_BASE_HEIGHT = 200.0f;
    private static final float FIRST_ROW_TOP = 108.0f;
    private static final float ROW_HEIGHT = 18.0f;
    private static final float SLIDE_DISTANCE = 6.0f;
    private static final float DROPDOWN_RADIUS = 5.0f;
    private static final float ITEM_RADIUS = 3.0f;
    private static final float ITEM_PADDING_X = 6.0f;
    private static final float INDICATOR_SIZE = 3.0f;
    private static final float CLOSE_ICON = 18.0f;
    private static final float BODY_FONT = 13.0f;

    private static final String[] LANGUAGES = new String[]{"English", "Chinese"};
    private static final String[] SCALES = new String[]{"50%", "75%", "100%", "125%", "150%"};

    private boolean isOpen = false;
    private boolean isDragging = false;
    private int lastDragX = 0;
    private int lastDragY = 0;
    private int offsetX = 0;
    private int offsetY = 0;
    private float openAlpha = 0.0f;
    private float closeButtonHoverAlpha = 0.0f;
    private boolean isCloseButtonHovered = false;
    private final Map<String, Boolean> dropdownOpen = new HashMap<>();
    private final Map<String, Float> dropdownAlpha = new HashMap<>();
    private final Map<String, Map<String, Float>> dropdownItemHover = new HashMap<>();
    private String selectedLanguage = LANGUAGES[0];
    private String selectedScale = "100%";
    private final Consumer<Float> scaleChangeCallback;

    public SettingsPopup(Consumer<Float> scaleChangeCallback) {
        this.scaleChangeCallback = scaleChangeCallback;
        for (String key : new String[]{"language", "scale"}) {
            this.dropdownOpen.put(key, false);
            this.dropdownAlpha.put(key, 0.0f);
            this.dropdownItemHover.put(key, new HashMap<>());
        }
    }

    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float scale, float alpha) {
        if (guiGraphics == null) {
            return;
        }
        float safeScale = positiveScale(scale);
        this.updatePopupPosition(mouseX, mouseY, safeScale);
        this.updateOpenAlpha();
        this.updateCloseButtonHover();
        this.updateDropdownAlpha();
        if (this.openAlpha <= 0.01f) {
            return;
        }
        this.clampPopupPosition(safeScale);
        this.renderPopupContent(guiGraphics, mouseX, mouseY, safeScale, clamp01(alpha));
    }

    private void renderPopupContent(GuiGraphics guiGraphics, int mouseX, int mouseY, float scale, float alpha) {
        int popupWidth = dimInt(POPUP_WIDTH * scale);
        int popupHeight = this.calculatePopupHeight(scale);
        int screenWidth = Math.max(0, mc.getWindow().getGuiScaledWidth());
        int screenHeight = Math.max(0, mc.getWindow().getGuiScaledHeight());
        int popupX = (screenWidth - popupWidth) / 2 + this.offsetX;
        int popupY = (screenHeight - dimInt(POPUP_BASE_HEIGHT * scale)) / 2 + this.offsetY;
        float effectiveAlpha = this.openAlpha * alpha;
        float slideY = -(1.0f - this.easeOut(this.openAlpha)) * SLIDE_DISTANCE * scale;
        float cardY = popupY + slideY;

        RenderUtil.drawFilledRect(guiGraphics.pose(), 0.0f, 0.0f, screenWidth, screenHeight,
                withAlpha(EpsilonGuiTheme.SCRIM, (int) (EpsilonGuiTheme.SCRIM.getAlpha() * effectiveAlpha)));
        RenderUtil.drawShadow(guiGraphics.pose(), popupX, cardY, popupWidth, popupHeight,
                Math.max(1, Math.round(EpsilonGuiTheme.POPUP_SHADOW_BLUR * scale)),
                withAlpha(SHADOW, (int) (SHADOW.getAlpha() * effectiveAlpha)));
        RenderUtil.drawRoundedRect(guiGraphics.pose(), popupX, cardY, popupWidth, popupHeight,
                dim(EpsilonGuiTheme.CARD_RADIUS * scale),
                withAlpha(EpsilonGuiTheme.SURFACE, (int) (EpsilonGuiTheme.SURFACE.getAlpha() * effectiveAlpha)));

        int roundedX = Math.round(popupX);
        int roundedY = Math.round(cardY);
        Renderer.renderConsumer(drawContext -> this.drawPopupBody(drawContext, roundedX, roundedY,
                mouseX, mouseY, popupHeight, effectiveAlpha, scale, popupWidth));
    }

    private void drawPopupBody(DrawContext drawContext, int popupX, int popupY,
                               int mouseX, int mouseY, int popupHeight, float alpha, float scale, int popupWidth) {
        int primaryColor = textColor(EpsilonGuiTheme.PRIMARY, alpha);
        int textColor = textColor(EpsilonGuiTheme.TEXT_PRIMARY, alpha);
        int secondaryColor = textColor(EpsilonGuiTheme.TEXT_SECONDARY, alpha);

        FontRenderer iconFont = FontPresets.epsilonIcons(fontSize(CLOSE_ICON * scale));
        GlHelper.drawText("\uE8B8", popupX + dim(15.0f * scale), popupY + dim(16.0f * scale),
                iconFont, primaryColor);

        FontRenderer titleFont = FontPresets.epsilonDefault(fontSize(22.0f * scale));
        String title = "ZENLESS.ZONE";
        float titleWidth = GlHelper.getStringWidth(title, titleFont);
        GlHelper.drawText(title, popupX + Math.max(0.0f, (popupWidth - titleWidth) * 0.5f),
                popupY + dim(35.0f * scale), titleFont, textColor);
        this.drawCloseButton(popupX, popupY, iconFont, alpha, scale, popupWidth);

        FontRenderer labelFont = FontPresets.epsilonDefault(fontSize(BODY_FONT * scale));
        int rowHeight = Math.max(1, dimInt(ROW_HEIGHT * scale));
        int rowY = Math.round(popupY + dim(65.0f * scale));
        int rightEdge = Math.round(popupX + popupWidth - dim(15.0f * scale));
        GlHelper.drawText("Username:", popupX + dim(15.0f * scale), rowY, labelFont, secondaryColor);
        String userId = this.getUserId();
        GlHelper.drawText(userId, rightEdge - GlHelper.getStringWidth(userId, labelFont), rowY, labelFont, textColor);
        rowY += rowHeight;
        GlHelper.drawText("Branch:", popupX + dim(15.0f * scale), rowY, labelFont, secondaryColor);
        String branch = "User";
        GlHelper.drawText(branch, rightEdge - GlHelper.getStringWidth(branch, labelFont), rowY, labelFont, textColor);
        rowY += rowHeight;
        GlHelper.drawText("Updated:", popupX + dim(15.0f * scale), rowY, labelFont, secondaryColor);
        String updated = "Aug 4 2025";
        GlHelper.drawText(updated, rightEdge - GlHelper.getStringWidth(updated, labelFont), rowY, labelFont, textColor);

        int dropdownY = Math.round(popupY + dim(FIRST_ROW_TOP * scale));
        dropdownY += this.drawDropdown(drawContext, "Language", this.selectedLanguage,
                LANGUAGES, "language", popupX, dropdownY, mouseX, mouseY, alpha, scale, popupWidth);
        dropdownY += Math.max(0, dim(EpsilonGuiTheme.SETTING_GAP * scale));
        this.drawDropdown(drawContext, "Menu Scale", this.selectedScale,
                SCALES, "scale", popupX, dropdownY, mouseX, mouseY, alpha, scale, popupWidth);

        String footer = "7unknown \u00a9 2024-2025";
        float footerWidth = GlHelper.getStringWidth(footer, labelFont);
        GlHelper.drawText(footer, popupX + Math.max(0.0f, (popupWidth - footerWidth) * 0.5f),
                popupY + Math.max(0, popupHeight - dim(15.0f * scale)), labelFont, secondaryColor);
    }

    private void drawCloseButton(int popupX, int popupY, FontRenderer iconFont,
                                 float alpha, float scale, int popupWidth) {
        float btnX = popupX + popupWidth - dim(25.0f * scale);
        float btnY = popupY + dim(16.0f * scale);
        int textColor = textColor(EpsilonGuiTheme.TEXT_PRIMARY, alpha);
        int glowAlpha = (int) (180.0f * this.closeButtonHoverAlpha * this.openAlpha * alpha);
        int glowColor = withAlpha(EpsilonGuiTheme.PRIMARY.getRGB(), glowAlpha);
        TextGlow.drawGlowText("\uE5CD", btnX, btnY, iconFont, textColor, glowColor, dim(10.0f * scale));
    }

    private int drawDropdown(DrawContext drawContext, String label, String selectedValue,
                             String[] items, String key, int popupX, int rowY, int mouseX, int mouseY,
                             float alpha, float scale, int popupWidth) {
        FontRenderer textFont = FontPresets.epsilonDefault(fontSize(BODY_FONT * scale));
        int labelColor = textColor(EpsilonGuiTheme.TEXT_SECONDARY, alpha);
        int valueColor = textColor(EpsilonGuiTheme.TEXT_PRIMARY, alpha);

        int dropdownWidth = dimInt(EpsilonGuiTheme.PANEL_WIDTH * scale);
        int dropdownX = Math.round(popupX + popupWidth - dropdownWidth - dim(15.0f * scale));
        int headerHeight = Math.max(1, dimInt(EpsilonGuiTheme.SETTING_HEIGHT * scale));
        int itemHeight = Math.max(1, dimInt(EpsilonGuiTheme.MODULE_HEIGHT * scale));
        float openFactor = clamp01(this.dropdownAlpha.getOrDefault(key, 0.0f));
        int expandedHeight = dimInt(items.length * (float) itemHeight * openFactor);
        int totalHeight = headerHeight + expandedHeight;

        float labelY = rowY + Math.max(0.0f, (headerHeight - textFont.getMetrics().capHeight()) * 0.5f);
        GlHelper.drawText(label, popupX + dim(15.0f * scale), labelY, textFont, labelColor);

        RenderUtil.drawRoundedRect(drawContext.getPoseStack(), dropdownX, rowY, dropdownWidth, totalHeight,
                dim(DROPDOWN_RADIUS * scale),
                withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER, (int) (EpsilonGuiTheme.SURFACE_CONTAINER.getAlpha() * alpha)));
        RenderUtil.drawFilledRect(drawContext.getPoseStack(), dropdownX, rowY + headerHeight, dropdownWidth,
                expandedHeight > 0 ? 1 : 0,
                withAlpha(EpsilonGuiTheme.OUTLINE, (int) (24 * alpha)));

        float valueY = rowY + Math.max(0.0f, (headerHeight - textFont.getMetrics().capHeight()) * 0.5f);
        GlHelper.drawText(selectedValue, dropdownX + dim(ITEM_PADDING_X * scale), valueY, textFont, valueColor);

        FontRenderer arrowFont = FontPresets.epsilonIcons(fontSize(CLOSE_ICON * scale));
        float arrowX = dropdownX + dropdownWidth - dim(18.0f * scale);
        float arrowY = rowY + Math.max(0.0f, (headerHeight - arrowFont.getMetrics().capHeight()) * 0.5f);
        GlHelper.drawText(openFactor > 0.5f ? "\uE5C7" : "\uE5CF", arrowX, arrowY, arrowFont, valueColor);

        if (openFactor > 0.01f && expandedHeight > 0) {
            drawContext.save();
            drawContext.clip(Rectangle.ofXYWH(dropdownX, rowY + headerHeight, dropdownWidth, expandedHeight));
            Map<String, Float> itemHovers = this.dropdownItemHover.get(key);
            for (int i = 0; i < items.length; i++) {
                String item = items[i];
                int itemY = rowY + headerHeight + i * itemHeight;
                boolean hovered = this.isPointInBounds(mouseX, mouseY, dropdownX, itemY, dropdownWidth, itemHeight);
                this.updateItemHover(itemHovers, item, hovered && openFactor > 0.5f);
                float hover = itemHovers.getOrDefault(item, 0.0f);
                boolean selected = Objects.equals(item, selectedValue);

                Color rowSurface = selected ? SECONDARY_CONTAINER : EpsilonGuiTheme.SURFACE_CONTAINER_HIGH;
                int rowAlpha = (int) ((selected ? rowSurface.getAlpha() : 200.0f * hover) * openFactor * alpha);
                if (rowAlpha > 0) {
                    RenderUtil.drawRoundedRect(drawContext.getPoseStack(), dropdownX, itemY,
                            dropdownWidth, itemHeight, dim(ITEM_RADIUS * scale),
                            withAlpha(rowSurface.getRGB(), rowAlpha));
                }
                int indicator = dimInt(INDICATOR_SIZE * scale);
                if (selected && indicator > 0) {
                    RenderUtil.drawRoundedRect(drawContext.getPoseStack(), dropdownX + dim(2.0f * scale),
                            itemY + Math.max(0.0f, (itemHeight - indicator) * 0.5f),
                            indicator, indicator, indicator * 0.5f,
                            textColor(EpsilonGuiTheme.PRIMARY, alpha * openFactor));
                }
                int itemTextColor = selected
                        ? textColor(ON_SECONDARY_CONTAINER, alpha * openFactor)
                        : textColor(hover > 0.5f ? EpsilonGuiTheme.TEXT_PRIMARY : EpsilonGuiTheme.TEXT_SECONDARY,
                                alpha * openFactor);
                float itemTextX = dropdownX + dim(ITEM_PADDING_X * scale) + (selected ? dim(6.0f * scale) : 0.0f);
                float itemTextY = itemY + Math.max(0.0f, (itemHeight - textFont.getMetrics().capHeight()) * 0.5f);
                GlHelper.drawText(item, itemTextX, itemTextY, textFont, itemTextColor);
            }
            drawContext.restore();
        }
        return totalHeight;
    }

    private String getUserId() {
        return ZenClient.username != null && !ZenClient.username.isEmpty() ? ZenClient.username : "Unknown";
    }

    public boolean onMouseClick(int mouseX, int mouseY, float scale) {
        if (!this.isOpen) {
            return false;
        }
        float safeScale = positiveScale(scale);
        int popupWidth = dimInt(POPUP_WIDTH * safeScale);
        int popupHeight = this.calculatePopupHeight(safeScale);
        int screenWidth = Math.max(0, mc.getWindow().getGuiScaledWidth());
        int screenHeight = Math.max(0, mc.getWindow().getGuiScaledHeight());
        int popupX = (screenWidth - popupWidth) / 2 + this.offsetX;
        int popupY = (screenHeight - dimInt(POPUP_BASE_HEIGHT * safeScale)) / 2 + this.offsetY;

        if (this.isMouseOverCloseButton(mouseX, mouseY, popupX, popupY, safeScale, popupWidth)) {
            this.toggleOpen();
            return true;
        }
        if (this.isDragging) {
            return true;
        }
        if (this.isMouseInRect(mouseX, mouseY, popupX, popupY, safeScale, popupWidth)) {
            this.beginDrag(mouseX, mouseY);
            return true;
        }

        int dropdownWidth = dimInt(EpsilonGuiTheme.PANEL_WIDTH * safeScale);
        int dropdownX = Math.round(popupX + popupWidth - dropdownWidth - dim(15.0f * safeScale));
        int languageY = Math.round(popupY + dim(FIRST_ROW_TOP * safeScale));
        boolean langHandled = this.handleDropdownClick(mouseX, mouseY, dropdownX, languageY, dropdownWidth,
                LANGUAGES, this.selectedLanguage, "language", value -> this.selectedLanguage = value, safeScale);
        int scaleY = languageY + Math.max(1, dimInt(EpsilonGuiTheme.SETTING_HEIGHT * safeScale))
                + dimInt(LANGUAGES.length * (float) Math.max(1, dimInt(EpsilonGuiTheme.MODULE_HEIGHT * safeScale))
                        * this.dropdownAlpha.getOrDefault("language", 0.0f))
                + Math.max(0, dimInt(EpsilonGuiTheme.SETTING_GAP * safeScale));
        boolean scaleHandled = this.handleDropdownClick(mouseX, mouseY, dropdownX, scaleY, dropdownWidth,
                SCALES, this.selectedScale, "scale", value -> {
                    this.selectedScale = value;
                    this.applyScale(value);
                }, safeScale);
        if (langHandled || scaleHandled) {
            return true;
        }
        if (this.isPointInBounds(mouseX, mouseY, popupX, popupY, popupWidth, popupHeight)) {
            this.dropdownOpen.put("language", false);
            this.dropdownOpen.put("scale", false);
            return true;
        }
        return false;
    }

    /** 解析 Menu Scale；解析失败或数值非法时给出 Toast，不打断 GUI。 */
    private void applyScale(String value) {
        try {
            float parsed = Float.parseFloat(value.replace("%", "").trim()) / 100.0f;
            if (!Float.isFinite(parsed)) {
                throw new NumberFormatException(value);
            }
            if (this.scaleChangeCallback != null) {
                this.scaleChangeCallback.accept(parsed);
            }
        } catch (NumberFormatException | NullPointerException exception) {
            if (PanelClickGui.panelClickGui != null) {
                PanelClickGui.panelClickGui.addToast("Invalid menu scale: " + value);
            }
        }
    }

    private boolean handleDropdownClick(int mouseX, int mouseY, int dropdownX, int dropdownY,
                                        int dropdownWidth, String[] items, String selectedValue, String key,
                                        Consumer<String> onSelect, float scale) {
        boolean open = this.dropdownOpen.getOrDefault(key, false);
        int itemHeight = Math.max(1, dimInt(EpsilonGuiTheme.MODULE_HEIGHT * scale));
        int headerHeight = Math.max(1, dimInt(EpsilonGuiTheme.SETTING_HEIGHT * scale));
        if (this.isPointInBounds(mouseX, mouseY, dropdownX, dropdownY, dropdownWidth, headerHeight)) {
            this.dropdownOpen.put(key, !open);
            for (String otherKey : this.dropdownOpen.keySet()) {
                if (!otherKey.equals(key)) {
                    this.dropdownOpen.put(otherKey, false);
                }
            }
            return true;
        }
        if (open) {
            for (int i = 0; i < items.length; i++) {
                if (!this.isPointInBounds(mouseX, mouseY, dropdownX, dropdownY + headerHeight + i * itemHeight,
                        dropdownWidth, itemHeight)) {
                    continue;
                }
                if (!Objects.equals(items[i], selectedValue)) {
                    onSelect.accept(items[i]);
                }
                this.dropdownOpen.put(key, false);
                return true;
            }
        }
        return false;
    }

    private boolean isMouseInRect(int mouseX, int mouseY, int popupX, int popupY, float scale, int popupWidth) {
        float closeBtnX = popupX + popupWidth - dim(25.0f * scale);
        boolean overCloseBtn = mouseX >= closeBtnX - dim(10.0f * scale) && mouseX <= closeBtnX + dim(15.0f * scale);
        return mouseX >= popupX && mouseX <= popupX + popupWidth
                && mouseY >= popupY && mouseY <= popupY + dim(30.0f * scale) && !overCloseBtn;
    }

    private boolean isMouseOverCloseButton(int mouseX, int mouseY, int popupX, int popupY,
                                           float scale, int popupWidth) {
        float closeBtnX = popupX + popupWidth - dim(25.0f * scale);
        float closeBtnY = popupY + dim(16.0f * scale);
        float hit = dim(10.0f * scale);
        return mouseX >= closeBtnX - hit && mouseX <= closeBtnX + hit
                && mouseY >= closeBtnY - hit && mouseY <= closeBtnY + hit;
    }

    private void beginDrag(int mouseX, int mouseY) {
        this.isDragging = true;
        this.lastDragX = mouseX;
        this.lastDragY = mouseY;
    }

    public void onMouseDrag(int mouseX, int mouseY) {
        if (this.isDragging) {
            this.offsetX += mouseX - this.lastDragX;
            this.offsetY += mouseY - this.lastDragY;
            this.lastDragX = mouseX;
            this.lastDragY = mouseY;
        }
    }

    public void stopDrag() {
        this.isDragging = false;
    }

    public boolean isOpen() {
        return this.isOpen;
    }

    public void toggleOpen() {
        this.isOpen = !this.isOpen;
    }

    private void updateOpenAlpha() {
        float target = this.isOpen ? 1.0f : 0.0f;
        this.openAlpha = Math.abs(target - this.openAlpha) > 0.01f
                ? clamp01(LerpUtil.lerp(this.openAlpha, target, 0.1f)) : target;
        if (!this.isOpen && this.openAlpha < 0.01f) {
            this.dropdownOpen.put("language", false);
            this.dropdownOpen.put("scale", false);
        }
    }

    private void updateDropdownAlpha() {
        for (String key : this.dropdownOpen.keySet()) {
            float current = this.dropdownAlpha.getOrDefault(key, 0.0f);
            float target = this.dropdownOpen.getOrDefault(key, false) ? 1.0f : 0.0f;
            this.dropdownAlpha.put(key, Math.abs(current - target) > 0.01f
                    ? clamp01(LerpUtil.smoothLerp(current, target, 0.22f)) : target);
        }
    }

    private void updatePopupPosition(int mouseX, int mouseY, float scale) {
        if (this.isOpen) {
            int popupWidth = dimInt(POPUP_WIDTH * scale);
            int screenWidth = Math.max(0, mc.getWindow().getGuiScaledWidth());
            int screenHeight = Math.max(0, mc.getWindow().getGuiScaledHeight());
            int popupX = (screenWidth - popupWidth) / 2 + this.offsetX;
            int popupY = (screenHeight - dimInt(POPUP_BASE_HEIGHT * scale)) / 2 + this.offsetY;
            this.isCloseButtonHovered = this.isMouseOverCloseButton(mouseX, mouseY, popupX, popupY, scale, popupWidth);
        } else {
            this.isCloseButtonHovered = false;
        }
    }

    private void updateCloseButtonHover() {
        this.closeButtonHoverAlpha = clamp01(LerpUtil.lerp(this.closeButtonHoverAlpha,
                this.isCloseButtonHovered ? 1.0f : 0.0f, 0.16f));
    }

    private void updateItemHover(Map<String, Float> hoverMap, String key, boolean hovered) {
        float current = hoverMap.getOrDefault(key, 0.0f);
        float target = hovered ? 1.0f : 0.0f;
        hoverMap.put(key, Math.abs(current - target) > 0.01f
                ? clamp01(LerpUtil.smoothLerp(current, target, 0.28f)) : target);
    }

    private boolean isPointInBounds(int pointX, int pointY, int boxX, int boxY, int boxWidth, int boxHeight) {
        return pointX >= boxX && pointX <= boxX + boxWidth && pointY >= boxY && pointY <= boxY + boxHeight;
    }

    private int calculatePopupHeight(float scale) {
        float baseHeight = POPUP_BASE_HEIGHT * scale;
        float langExpanded = LANGUAGES.length * (float) Math.max(1, dim(EpsilonGuiTheme.MODULE_HEIGHT * scale))
                * this.dropdownAlpha.getOrDefault("language", 0.0f);
        float scaleExpanded = SCALES.length * (float) Math.max(1, dim(EpsilonGuiTheme.MODULE_HEIGHT * scale))
                * this.dropdownAlpha.getOrDefault("scale", 0.0f);
        return dimInt(baseHeight + langExpanded + scaleExpanded);
    }

    private void clampPopupPosition(float scale) {
        int screenWidth = Math.max(0, mc.getWindow().getGuiScaledWidth());
        int screenHeight = Math.max(0, mc.getWindow().getGuiScaledHeight());
        int popupHeight = this.calculatePopupHeight(scale);
        int popupWidth = dimInt(POPUP_WIDTH * scale);
        int maxOffsetX = Math.max(0, (screenWidth - popupWidth) / 2);
        int maxOffsetY = Math.max(0, (screenHeight - popupHeight) / 2);
        int minOffsetY = -Math.max(0, (screenHeight - dimInt(POPUP_BASE_HEIGHT * scale)) / 2);
        this.offsetX = Math.max(-maxOffsetX, Math.min(this.offsetX, maxOffsetX));
        this.offsetY = Math.max(minOffsetY, Math.min(this.offsetY, maxOffsetY));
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
    private static int dimInt(float value) {
        return (int) dim(value);
    }


    private static float fontSize(float value) {
        return Math.max(1.0f, dim(value));
    }

    private static int withAlpha(Color color, int alpha) {
        return withAlpha(color.getRGB(), alpha);
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0xFFFFFF);
    }

    private static int textColor(Color color, float alpha) {
        return withAlpha(color.getRGB(), (int) (color.getAlpha() * clamp01(alpha)));
    }

    private float easeOut(float progress) {
        float clamped = clamp01(progress);
        return 1.0f - (float) Math.pow(1.0 - clamped, 3.0);
    }
}
