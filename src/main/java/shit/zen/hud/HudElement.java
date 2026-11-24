package shit.zen.hud;

import lombok.Getter;
import lombok.Setter;
import net.minecraft.util.Mth;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.epsilon.gui.hudeditor.EpsilonHudLayoutHelper;
import shit.zen.epsilon.gui.hudeditor.EpsilonHudLayoutHelper.HorizontalAnchor;
import shit.zen.epsilon.gui.hudeditor.EpsilonHudLayoutHelper.VerticalAnchor;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.utils.render.RenderUtil;

public abstract class HudElement
extends Module {
    protected float x;
    protected float y;
    @Getter
    protected float width;
    @Getter
    protected float height;
    @Getter @Setter
    private boolean dragging = false;
    @Getter @Setter
    private float dragOffsetX;
    @Getter @Setter
    private float dragOffsetY;

    private HorizontalAnchor horizontalAnchor = HorizontalAnchor.Left;
    private VerticalAnchor verticalAnchor = VerticalAnchor.Top;
    private float anchorX;
    private float anchorY;
    private float renderX;
    private float renderY;
    private boolean layoutDirty = true;
    private int layoutScreenWidth = -1;
    private int layoutScreenHeight = -1;
    private float layoutWidth = Float.NaN;
    private float layoutHeight = Float.NaN;

    public HudElement(String string) {
        super(string, Category.RENDER);
    }

    public abstract void onRender2D(Render2DEvent var1, float var2, float var3);

    public abstract void onGlRender(GlRenderEvent var1, float var2, float var3);

    public void setX(float x) {
        this.x = nonNegative(x);
        this.layoutDirty = true;
    }

    public void setY(float y) {
        this.y = nonNegative(y);
        this.layoutDirty = true;
    }

    public void setWidth(float width) {
        float clamped = nonNegative(width);
        if (clamped == this.width) {
            return;
        }
        this.width = clamped;
        this.updateLayout();
    }

    public void setHeight(float height) {
        float clamped = nonNegative(height);
        if (clamped == this.height) {
            return;
        }
        this.height = clamped;
        this.updateLayout();
    }

    /** 配置坐标与编辑器拖拽共用同一渲染坐标；读取时同步锚点推导结果。 */
    public float getX() {
        this.updateLayout();
        return this.x;
    }

    /** 配置坐标与编辑器拖拽共用同一渲染坐标；读取时同步锚点推导结果。 */
    public float getY() {
        this.updateLayout();
        return this.y;
    }

    /**
     * 按当前屏幕尺寸从锚点换算实际渲染 X，并钳制到屏幕内。
     */
    public float getRenderX() {
        this.updateLayout();
        return this.renderX;
    }

    /**
     * 按当前屏幕尺寸从锚点换算实际渲染 Y，并钳制到屏幕内。
     */
    public float getRenderY() {
        this.updateLayout();
        return this.renderY;
    }

    private void updateLayout() {
        int screenWidth = screenWidth();
        int screenHeight = screenHeight();
        float width = this.width;
        float height = this.height;
        float maxX = Math.max(0.0f, (float) screenWidth - width);
        float maxY = Math.max(0.0f, (float) screenHeight - height);
        if (screenWidth <= 0 || screenHeight <= 0) {
            this.renderX = nonNegative(this.x);
            this.renderY = nonNegative(this.y);
            this.layoutScreenWidth = screenWidth;
            this.layoutScreenHeight = screenHeight;
            this.layoutWidth = width;
            this.layoutHeight = height;
            return;
        }
        if (!this.layoutDirty && screenWidth == this.layoutScreenWidth
                && screenHeight == this.layoutScreenHeight
                && width == this.layoutWidth && height == this.layoutHeight) {
            return;
        }
        if (this.layoutDirty) {
            // 与源 HudModule.applyRenderPosition 一致：先钳制渲染坐标，再推导锚点与锚点偏移。
            float configX = Mth.clamp(this.x, 0.0f, maxX);
            float configY = Mth.clamp(this.y, 0.0f, maxY);
            this.horizontalAnchor = EpsilonHudLayoutHelper.resolveHorizontalAnchor(configX, width, screenWidth);
            this.verticalAnchor = EpsilonHudLayoutHelper.resolveVerticalAnchor(configY, height, screenHeight);
            this.anchorX = EpsilonHudLayoutHelper.toAnchorX(this.horizontalAnchor, configX, width, screenWidth);
            this.anchorY = EpsilonHudLayoutHelper.toAnchorY(this.verticalAnchor, configY, height, screenHeight);
            this.layoutDirty = false;
        }
        float anchoredX = EpsilonHudLayoutHelper.getRenderX(this.horizontalAnchor, this.anchorX, width, screenWidth);
        float anchoredY = EpsilonHudLayoutHelper.getRenderY(this.verticalAnchor, this.anchorY, height, screenHeight);
        this.renderX = Mth.clamp(anchoredX, 0.0f, maxX);
        this.renderY = Mth.clamp(anchoredY, 0.0f, maxY);
        // 源实现中 x/y 即钳制后的渲染坐标，编辑器框与配置保存都以此为准。
        this.x = this.renderX;
        this.y = this.renderY;
        this.layoutScreenWidth = screenWidth;
        this.layoutScreenHeight = screenHeight;
        this.layoutWidth = width;
        this.layoutHeight = height;
    }

    private static float nonNegative(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, value) : 0.0f;
    }

    private static int screenWidth() {
        return mc != null && mc.getWindow() != null ? mc.getWindow().getGuiScaledWidth() : 0;
    }

    private static int screenHeight() {
        return mc != null && mc.getWindow() != null ? mc.getWindow().getGuiScaledHeight() : 0;
    }

    public boolean mousePressed(int mouseX, int mouseY, int button) {
        if (this.isHovered(mouseX, mouseY) && button == 0) {
            this.dragging = true;
            this.dragOffsetX = (float)mouseX - this.getRenderX();
            this.dragOffsetY = (float)mouseY - this.getRenderY();
            return true;
        }
        return false;
    }

    public void mouseDragged(int mouseX, int mouseY) {
        this.setX((float)mouseX - this.dragOffsetX);
        this.setY((float)mouseY - this.dragOffsetY);
    }

    public boolean isHovered(int mouseX, int mouseY) {
        return RenderUtil.isHovered(this.getRenderX(), this.getRenderY(), this.width, this.height, mouseX, mouseY);
    }

    public void stopDragging() {
        this.dragging = false;
    }
}