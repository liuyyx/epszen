package shit.zen.epsilon.gui.hudeditor;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import shit.zen.ZenClient;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.epsilon.gui.EpsilonGuiIntegration;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectangle;

/**
 * Epsilon HUD 编辑器的 1.20.1 / OpenZen 重写。
 *
 * <p>按源工程 {@code HudEditorScreen} 的视觉语义实现：半透明 SURFACE_DIM 遮罩、细线网格与
 * 中轴、紫色 PRIMARY 选中态、带序号的小字名称标签、锚点方块以及 MD3 填充式标题栏。
 * 源工程依赖的 Lumin 离屏渲染、UiScene/UiTree、MD3Theme 与设置面板在 26.2 才存在，
 * 这里直接使用 1.20.1 的 {@link GuiGraphics} 和 OpenZen 的 {@link DrawContext} 绘制，
 * HUD 预览仍来自 {@link HudElement} 的 2D/Gl 渲染入口。</p>
 */
public class EpsilonHudEditorScreen extends Screen {

    public static final EpsilonHudEditorScreen INSTANCE = new EpsilonHudEditorScreen();

    private static int scrim() {
        return argb(EpsilonGuiTheme.SURFACE_DIM, 72);
    }

    private static int gridLine() {
        return argb(EpsilonGuiTheme.OUTLINE, 22);
    }

    private static int centerGuide() {
        return argb(EpsilonGuiTheme.OUTLINE, 52);
    }

    private static int snapGuide() {
        return argb(EpsilonGuiTheme.PRIMARY, 95);
    }

    private static int frameFill() {
        return argb(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, 24);
    }

    private static int hoverFill() {
        return argb(EpsilonGuiTheme.SURFACE_CONTAINER_HIGH, 48);
    }

    private static int selectedFill() {
        return argb(EpsilonGuiTheme.PRIMARY_CONTAINER, 44);
    }

    private static int frameOutline() {
        return argb(EpsilonGuiTheme.OUTLINE, 150);
    }

    private static int hoverOutline() {
        return argb(EpsilonGuiTheme.PRIMARY, 200);
    }

    private static int selectedOutline() {
        return EpsilonGuiTheme.PRIMARY.getRGB();
    }

    private static int labelFill() {
        return argb(EpsilonGuiTheme.SURFACE_CONTAINER, 238);
    }

    private static int labelText() {
        return EpsilonGuiTheme.TEXT_SECONDARY.getRGB();
    }

    private static int labelSelectedFill() {
        return EpsilonGuiTheme.PRIMARY_CONTAINER.getRGB();
    }

    private static int labelSelectedText() {
        return EpsilonGuiTheme.ON_PRIMARY_CONTAINER.getRGB();
    }

    private static int headerFill() {
        return argb(EpsilonGuiTheme.SURFACE_CONTAINER, 238);
    }

    private static int headerShadow() {
        return argb(EpsilonGuiTheme.SURFACE_DIM, 160);
    }

    private static int headerOutline() {
        return argb(EpsilonGuiTheme.OUTLINE, 96);
    }

    private static final float SNAP_DISTANCE = 6.0f;
    private static final float ELEMENT_PADDING = 3.0f;
    private static final float MIN_BOX_WIDTH = 24.0f;
    private static final float MIN_BOX_HEIGHT = 12.0f;
    private static final float GRID_STEP = 40.0f;
    private static final float LABEL_HEIGHT = 13.0f;
    private static final float HEADER_HEIGHT = 32.0f;

    private final FontRenderer titleFont = FontPresets.epsilonCinzel(11.0f);
    private final FontRenderer font = FontPresets.epsilonDefault(7.5f);
    private final FontRenderer indexFont = FontPresets.epsilonDefault(7.0f);
    private final Paint fillPaint = new Paint();
    private final Paint strokePaint = new Paint();

    private HudElement selectedElement;
    private HudElement draggingElement;
    private float dragOffsetX;
    private float dragOffsetY;
    private float snapVerticalX = Float.NaN;
    private float snapHorizontalY = Float.NaN;
    private float headerX;
    private float headerY;
    private float headerWidth;
    private float headerHeight;

    public EpsilonHudEditorScreen() {
        super(Component.literal("HUD Editor"));
        this.fillPaint.setStrokeCap(Paint.StrokeCap.FILL);
        this.strokePaint.setStrokeCap(Paint.StrokeCap.STROKE);
        this.strokePaint.setStrokeWidth(0.8f);
        this.strokePaint.setAntialias(true);
    }

    @Override
    public void render(@Nonnull GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        DrawContext context = new DrawContext(guiGraphics, guiGraphics.pose());
        int screenWidth = guiGraphics.guiWidth();
        int screenHeight = guiGraphics.guiHeight();

        validateSelection();

        drawScrim(context, screenWidth, screenHeight);
        drawGrid(context, screenWidth, screenHeight);
        drawSnapGuides(context, screenWidth, screenHeight);

        HudElement hovered = isOverHeader(mouseX, mouseY) ? null : findElementAt(mouseX, mouseY);
        List<HudElement> elements = enabledElements();

        Render2DEvent render2DEvent = new Render2DEvent(guiGraphics.pose(), guiGraphics, partialTick);
        GlRenderEvent glRenderEvent = new GlRenderEvent(guiGraphics, guiGraphics.pose(),
                new DrawContext(guiGraphics, guiGraphics.pose()));
        for (HudElement element : elements) {
            element.onRender2D(render2DEvent, element.getX(), element.getY());
            element.onGlRender(glRenderEvent, element.getX(), element.getY());
        }

        for (int i = 0; i < elements.size(); i++) {
            HudElement element = elements.get(i);
            drawElementFrame(context, element, i + 1, element == this.selectedElement,
                    element == hovered, screenWidth);
        }

        drawHeader(context, screenWidth);
    }

    private void drawScrim(DrawContext context, int screenWidth, int screenHeight) {
        this.fillPaint.setColor(scrim());
        context.drawRectXYWH(0.0f, 0.0f, screenWidth, screenHeight, this.fillPaint);
    }

    private void drawGrid(DrawContext context, int screenWidth, int screenHeight) {
        this.fillPaint.setColor(gridLine());
        for (float x = GRID_STEP; x < screenWidth; x += GRID_STEP) {
            context.drawRectXYWH(x - 0.5f, 0.0f, 1.0f, screenHeight, this.fillPaint);
        }
        for (float y = GRID_STEP; y < screenHeight; y += GRID_STEP) {
            context.drawRectXYWH(0.0f, y - 0.5f, screenWidth, 1.0f, this.fillPaint);
        }

        this.fillPaint.setColor(centerGuide());
        context.drawRectXYWH(screenWidth / 2.0f - 0.5f, 0.0f, 1.0f, screenHeight, this.fillPaint);
        context.drawRectXYWH(0.0f, screenHeight / 2.0f - 0.5f, screenWidth, 1.0f, this.fillPaint);
    }

    private void drawSnapGuides(DrawContext context, int screenWidth, int screenHeight) {
        this.fillPaint.setColor(snapGuide());
        if (!Float.isNaN(this.snapVerticalX)) {
            context.drawRectXYWH(this.snapVerticalX - 0.5f, 0.0f, 1.0f, screenHeight, this.fillPaint);
        }
        if (!Float.isNaN(this.snapHorizontalY)) {
            context.drawRectXYWH(0.0f, this.snapHorizontalY - 0.5f, screenWidth, 1.0f, this.fillPaint);
        }
    }

    private void drawElementFrame(DrawContext context, HudElement element, int index,
                                  boolean selected, boolean hovered, int screenWidth) {
        float x = element.getX() - ELEMENT_PADDING;
        float y = element.getY() - ELEMENT_PADDING;
        float w = boxWidth(element);
        float h = boxHeight(element);

        this.fillPaint.setColor(selected ? selectedFill() : hovered ? hoverFill() : frameFill());
        context.drawRectXYWH(x, y, w, h, this.fillPaint);

        this.strokePaint.setColor(selected ? selectedOutline() : hovered ? hoverOutline() : frameOutline());
        this.strokePaint.setStrokeWidth(selected ? 1.2f : 0.8f);
        context.drawRectXYWH(x, y, w, h, this.strokePaint);

        if (selected) {
            drawAnchorMarker(context, element);
        }
        drawElementLabel(context, element, index, x, y, selected || hovered, screenWidth);
    }

    /** 源工程 drawAnchorMarker：用 5px 方块标出元素的实际布局锚点。 */
    private void drawAnchorMarker(DrawContext context, HudElement element) {
        int screenWidth = screenWidth();
        int screenHeight = screenHeight();
        float anchorX = EpsilonHudLayoutHelper.getAnchorPointX(
                EpsilonHudLayoutHelper.resolveHorizontalAnchor(element.getX(), element.getWidth(), screenWidth),
                element.getX(), element.getWidth());
        float anchorY = EpsilonHudLayoutHelper.getAnchorPointY(
                EpsilonHudLayoutHelper.resolveVerticalAnchor(element.getY(), element.getHeight(), screenHeight),
                element.getY(), element.getHeight());
        this.fillPaint.setColor(selectedOutline());
        context.drawRectXYWH(anchorX - 2.5f, anchorY - 2.5f, 5.0f, 5.0f, this.fillPaint);
    }

    private void drawElementLabel(DrawContext context, HudElement element, int index, float frameX, float frameY,
                                  boolean emphasized, int screenWidth) {
        String name = element.getName();
        if (name == null || name.isEmpty()) {
            name = "Element";
        }
        String number = index < 10 ? "0" + index : Integer.toString(index);
        float numberWidth = this.indexFont.getWidth(number);
        float nameWidth = this.font.getWidth(name);
        float labelWidth = numberWidth + nameWidth + 18.0f;
        float labelX = Mth.clamp(frameX, 2.0f, Math.max(2.0f, screenWidth - labelWidth - 2.0f));
        float labelY = frameY - LABEL_HEIGHT - 3.0f;
        if (labelY < 2.0f) {
            labelY = frameY + 2.0f;
        }

        this.fillPaint.setColor(emphasized ? labelSelectedFill() : labelFill());
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(labelX, labelY, labelWidth, LABEL_HEIGHT, 6.5f),
                this.fillPaint);

        this.fillPaint.setColor(emphasized ? labelSelectedText() : labelText());
        context.drawString(number, labelX + 6.0f, centeredTextY(this.indexFont, labelY, LABEL_HEIGHT),
                this.indexFont, this.fillPaint);
        context.drawString(name, labelX + numberWidth + 12.0f, centeredTextY(this.font, labelY, LABEL_HEIGHT),
                this.font, this.fillPaint);
    }

    private void drawHeader(DrawContext context, int screenWidth) {
        String title = "HUD Editor";
        String subtitle = this.selectedElement == null
                ? "Select and drag an element" : this.selectedElement.getName();
        if (subtitle == null || subtitle.isEmpty()) {
            subtitle = "Element";
        }

        float boxWidth = Math.max(this.titleFont.getWidth(title), this.font.getWidth(subtitle)) + 24.0f;
        float x = (screenWidth - boxWidth) * 0.5f;
        float y = 8.0f;
        this.headerX = x;
        this.headerY = y;
        this.headerWidth = boxWidth;
        this.headerHeight = HEADER_HEIGHT;

        RoundedRectangle bounds = RoundedRectangle.ofXYWHR(x, y, boxWidth, HEADER_HEIGHT, 8.0f);
        this.fillPaint.setColor(headerShadow());
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(x + 2.0f, y + 3.0f, boxWidth, HEADER_HEIGHT, 8.0f),
                this.fillPaint);
        this.fillPaint.setColor(headerFill());
        context.drawRoundedRect(bounds, this.fillPaint);
        this.strokePaint.setColor(headerOutline());
        this.strokePaint.setStrokeWidth(0.8f);
        context.drawRoundedRect(bounds, this.strokePaint);

        this.fillPaint.setColor(selectedOutline());
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(x + 5.0f, y + 7.0f, 2.0f, HEADER_HEIGHT - 14.0f, 1.0f),
                this.fillPaint);

        float titleHeight = this.titleFont.getMetrics().height();
        float subtitleHeight = this.font.getMetrics().height();
        float textHeight = titleHeight + 3.0f + subtitleHeight;
        float textX = x + 13.0f;
        float titleY = y + (HEADER_HEIGHT - textHeight) * 0.5f;

        this.fillPaint.setColor(EpsilonGuiTheme.TEXT_PRIMARY.getRGB());
        context.drawString(title, textX, titleY, this.titleFont, this.fillPaint);
        this.fillPaint.setColor(EpsilonGuiTheme.TEXT_MUTED.getRGB());
        context.drawString(subtitle, textX, titleY + titleHeight + 3.0f, this.font, this.fillPaint);
    }

    private static float centeredTextY(FontRenderer font, float top, float height) {
        return top + Math.max(0.0f, (height - font.getMetrics().height()) * 0.5f);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (isOverHeader(mouseX, mouseY)) {
            return true;
        }
        HudElement hit = findElementAt(mouseX, mouseY);
        if (hit == null) {
            this.selectedElement = null;
            clearDragging();
            return true;
        }
        this.selectedElement = hit;
        this.draggingElement = hit;
        hit.setDragging(true);
        this.dragOffsetX = (float) mouseX - hit.getX();
        this.dragOffsetY = (float) mouseY - hit.getY();
        this.snapVerticalX = Float.NaN;
        this.snapHorizontalY = Float.NaN;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (this.draggingElement == null) {
            return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
        }
        moveElementTo(this.draggingElement, (float) mouseX - this.dragOffsetX,
                (float) mouseY - this.dragOffsetY, true);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.draggingElement != null) {
            clearDragging();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (this.selectedElement == null) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        float step = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? 10.0f : 1.0f;
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> moveElementTo(this.selectedElement,
                    this.selectedElement.getX() - step, this.selectedElement.getY(), false);
            case GLFW.GLFW_KEY_RIGHT -> moveElementTo(this.selectedElement,
                    this.selectedElement.getX() + step, this.selectedElement.getY(), false);
            case GLFW.GLFW_KEY_UP -> moveElementTo(this.selectedElement,
                    this.selectedElement.getX(), this.selectedElement.getY() - step, false);
            case GLFW.GLFW_KEY_DOWN -> moveElementTo(this.selectedElement,
                    this.selectedElement.getX(), this.selectedElement.getY() + step, false);
            case GLFW.GLFW_KEY_DELETE, GLFW.GLFW_KEY_BACKSPACE -> {
                this.selectedElement.setEnabled(false);
                this.selectedElement = null;
                clearDragging();
            }
            default -> {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        clearDragging();
        this.selectedElement = null;
        super.onClose();
        EpsilonGuiIntegration.openClickGui();
    }

    @Override
    public void removed() {
        clearDragging();
        this.selectedElement = null;
        super.removed();
    }

    private void moveElementTo(HudElement element, float targetX, float targetY, boolean snap) {
        float x = targetX;
        float y = targetY;
        this.snapVerticalX = Float.NaN;
        this.snapHorizontalY = Float.NaN;

        if (snap) {
            int screenWidth = screenWidth();
            int screenHeight = screenHeight();
            float width = snapWidth(element);
            float height = snapHeight(element);

            float leftDelta = Math.abs(targetX);
            float centerDelta = Math.abs(targetX + width / 2.0f - screenWidth / 2.0f);
            float rightDelta = Math.abs(targetX + width - screenWidth);
            float best = leftDelta;
            int bestIndex = 0;
            if (centerDelta < best) {
                best = centerDelta;
                bestIndex = 1;
            }
            if (rightDelta < best) {
                best = rightDelta;
                bestIndex = 2;
            }
            if (best <= SNAP_DISTANCE) {
                if (bestIndex == 0) {
                    x = 0.0f;
                    this.snapVerticalX = 0.0f;
                } else if (bestIndex == 1) {
                    x = screenWidth / 2.0f - width / 2.0f;
                    this.snapVerticalX = screenWidth / 2.0f;
                } else {
                    x = screenWidth - width;
                    this.snapVerticalX = screenWidth;
                }
            }

            float topDelta = Math.abs(targetY);
            float middleDelta = Math.abs(targetY + height / 2.0f - screenHeight / 2.0f);
            float bottomDelta = Math.abs(targetY + height - screenHeight);
            best = topDelta;
            bestIndex = 0;
            if (middleDelta < best) {
                best = middleDelta;
                bestIndex = 1;
            }
            if (bottomDelta < best) {
                best = bottomDelta;
                bestIndex = 2;
            }
            if (best <= SNAP_DISTANCE) {
                if (bestIndex == 0) {
                    y = 0.0f;
                    this.snapHorizontalY = 0.0f;
                } else if (bestIndex == 1) {
                    y = screenHeight / 2.0f - height / 2.0f;
                    this.snapHorizontalY = screenHeight / 2.0f;
                } else {
                    y = screenHeight - height;
                    this.snapHorizontalY = screenHeight;
                }
            }
        }
        clampToScreen(element, x, y);
    }

    private void clampToScreen(HudElement element, float x, float y) {
        float maxX = Math.max(0.0f, screenWidth() - boxWidth(element));
        float maxY = Math.max(0.0f, screenHeight() - boxHeight(element));
        element.setX(Mth.clamp(x, 0.0f, maxX));
        element.setY(Mth.clamp(y, 0.0f, maxY));
    }

    private void clearDragging() {
        if (this.draggingElement != null) {
            this.draggingElement.setDragging(false);
        }
        this.draggingElement = null;
        this.snapVerticalX = Float.NaN;
        this.snapHorizontalY = Float.NaN;
    }

    private void validateSelection() {
        if (this.selectedElement != null && !this.selectedElement.isEnabled()) {
            this.selectedElement = null;
            clearDragging();
        }
    }

    private boolean isOverHeader(double mouseX, double mouseY) {
        return this.headerWidth > 0.0f
                && mouseX >= this.headerX && mouseX <= this.headerX + this.headerWidth
                && mouseY >= this.headerY && mouseY <= this.headerY + this.headerHeight;
    }

    private HudElement findElementAt(double mouseX, double mouseY) {
        List<HudElement> elements = new ArrayList<>(hudElements());
        for (int i = elements.size() - 1; i >= 0; i--) {
            HudElement element = elements.get(i);
            if (element.isEnabled() && isOver(mouseX, mouseY, element)) {
                return element;
            }
        }
        return null;
    }

    private static boolean isOver(double mouseX, double mouseY, HudElement element) {
        float x = element.getX() - ELEMENT_PADDING;
        float y = element.getY() - ELEMENT_PADDING;
        return mouseX >= x && mouseX <= x + boxWidth(element)
                && mouseY >= y && mouseY <= y + boxHeight(element);
    }

    private static float boxWidth(HudElement element) {
        return snapWidth(element) + ELEMENT_PADDING * 2.0f;
    }

    private static float boxHeight(HudElement element) {
        return snapHeight(element) + ELEMENT_PADDING * 2.0f;
    }

    private static float snapWidth(HudElement element) {
        return Math.max(element.getWidth(), MIN_BOX_WIDTH);
    }

    private static float snapHeight(HudElement element) {
        return Math.max(element.getHeight(), MIN_BOX_HEIGHT);
    }

    private static List<HudElement> enabledElements() {
        List<HudElement> enabled = new ArrayList<>();
        for (HudElement element : hudElements()) {
            if (element.isEnabled()) {
                enabled.add(element);
            }
        }
        return enabled;
    }

    private static Collection<HudElement> hudElements() {
        if (!ZenClient.isReady()) {
            return Collections.emptyList();
        }
        return ZenClient.getInstance().getHudManager().getHudElements();
    }

    private static int screenWidth() {
        Minecraft client = Minecraft.getInstance();
        return client != null && client.getWindow() != null ? client.getWindow().getGuiScaledWidth() : 0;
    }

    private static int screenHeight() {
        Minecraft client = Minecraft.getInstance();
        return client != null && client.getWindow() != null ? client.getWindow().getGuiScaledHeight() : 0;
    }

    private static int argb(Color color, int alpha) {
        return EpsilonGuiTheme.withAlpha(color, alpha).getRGB();
    }
}
