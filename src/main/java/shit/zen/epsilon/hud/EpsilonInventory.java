package shit.zen.epsilon.hud;

import java.awt.Color;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's {@code Inventory HUD} to OpenZen 1.20.1.
 *
 * <p>Epsilon drew the panel through a {@code UiTree.Scope} and the item bodies in a separate
 * {@code renderOverlay} pass backed by {@code GuiGraphicsExtractor}. OpenZen's {@link HudElement}
 * lifecycle splits the same work into {@link #onRender2D} (panel, fired with the GUI pass) and
 * {@link #onGlRender} (items, fired afterwards with a live {@link GuiGraphics}); the latter is the
 * 1.20.1 equivalent of the overlay pass, so item rendering deliberately stays there. Slots are
 * sampled from the main inventory rows (indices 9..35), exactly as in the source element.</p>
 */
public class EpsilonInventory extends HudElement {

    public static EpsilonInventory INSTANCE;

    private final NumberSetting scale = new NumberSetting("Scale", 1.0, 0.5, 2.0, 0.1);
    private final NumberSetting cornerRadius = new NumberSetting("Corner Radius", 3.0, 0.0, 14.0, 0.5);
    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(15, 15, 15, 90));
    private final ColorSetting slotColor = new ColorSetting("Slot Color", new Color(0, 0, 0, 0));
    private final BooleanSetting drawShadow = new BooleanSetting("Drop Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 9.0, 2.0, 32.0, 1.0, drawShadow::getValue);
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 110), drawShadow::getValue);
    private final BooleanSetting backgroundBlur = new BooleanSetting("Background Blur", true);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 5, 1, 16, 1);
    private final BooleanSetting showCount = new BooleanSetting("Show Count", true);

    private static final float SLOT_SIZE = 17.0f;
    private static final float SLOT_GAP = 1.5f;
    private static final float PADDING = 4.5f;
    /** Source vanilla mc.font is 9 px; keep that ratio against the 14 px Epsilon base. */
    private static final float COUNT_FONT_SIZE = GuiTextMetrics.BASE_FONT_SIZE * (9.0f / 14.0f);

    private final Paint backgroundPaint = new Paint();
    private final Paint slotPaint = new Paint();
    private final FontRenderer countFont = FontPresets.epsilonDefault(COUNT_FONT_SIZE);
    private final Paint countPaint = new Paint();

    public EpsilonInventory() {
        super("Inventory HUD");
        INSTANCE = this;
        setX(0.0f);
        setY(0.0f);
        setWidth(180.0f);
        setHeight(80.0f);
        setEnabled(true);
    }

    /** Background, shadow and slot frames: the equivalent of the source element's {@code render}. */
    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
        if (mc.player == null || mc.level == null || event.guiGraphics() == null) {
            return;
        }

        DrawContext context = new DrawContext(event.guiGraphics(), event.poseStack());
        float scale = Math.max(0.01f, this.scale.getValue().floatValue());
        float slotSize = SLOT_SIZE * scale;
        float gap = SLOT_GAP * scale;
        float padding = PADDING * scale;
        float radius = Math.max(0.0f, this.cornerRadius.getValue().floatValue() * scale);

        float totalWidth = Math.max(0.0f, padding * 2.0f + 9.0f * slotSize + 8.0f * gap);
        float totalHeight = Math.max(0.0f, padding * 2.0f + 3.0f * slotSize + 2.0f * gap);

        if (this.backgroundBlur.getValue()) {
            RenderUtil.drawBlurredRect(event.poseStack(), x, y, totalWidth, totalHeight, radius,
                    Math.max(0.0f, this.blurStrength.getValue().floatValue()), 1.0f, 0xFFFFFFFF);
        }

        if (this.drawShadow.getValue()) {
            context.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(x, y, totalWidth, totalHeight, radius),
                    0.0f, 0.0f, Math.max(0.0f, this.shadowBlur.getValue().floatValue() * scale), 0.0f,
                    this.shadowColor.getValue().getRGB());
        }

        this.backgroundPaint.setColor(this.backgroundColor.getValue().getRGB());
        context.drawRoundedRect(RoundedRectangle.ofXYWHR(x, y, totalWidth, totalHeight, radius), this.backgroundPaint);

        this.slotPaint.setColor(this.slotColor.getValue().getRGB());
        float slotRadius = Math.max(0.0f, 2.0f * scale);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                float slotX = x + padding + col * (slotSize + gap);
                float slotY = y + padding + row * (slotSize + gap);
                context.drawRoundedRect(RoundedRectangle.ofXYWHR(slotX, slotY, slotSize, slotSize, slotRadius), this.slotPaint);
            }
        }

        setWidth(totalWidth);
        setHeight(totalHeight);
    }

    /** Item bodies: the equivalent of the source element's {@code renderOverlay} pass. */
    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc.player == null || mc.level == null || event.guiGraphics() == null) {
            return;
        }
        GuiGraphics graphics = event.guiGraphics();
        // The event's DrawContext may hold a different PoseStack in the world pass; bind the
        // GuiGraphics pose stack so the count text follows the same scaled slot transform.
        DrawContext context = new DrawContext(graphics, event.poseStack());
        float scale = Math.max(0.01f, this.scale.getValue().floatValue());
        float slotSize = SLOT_SIZE * scale;
        float gap = SLOT_GAP * scale;
        float padding = PADDING * scale;

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                ItemStack stack = mc.player.getInventory().getItem(9 + row * 9 + col);
                if (stack.isEmpty()) {
                    continue;
                }
                float slotX = x + padding + col * (slotSize + gap);
                float slotY = y + padding + row * (slotSize + gap);
                graphics.pose().pushPose();
                graphics.pose().translate(slotX + scale, slotY + scale, 0.0f);
                graphics.pose().scale(scale, scale, 1.0f);
                graphics.renderItem(stack, 0, 0);
                if (this.showCount.getValue() && stack.getCount() > 1) {
                    // Blank the vanilla count glyph and draw it with the Epsilon UI font instead,
                    // mirroring the source element's itemDecorations(count) call.
                    graphics.renderItemDecorations(mc.font, stack, 0, 0, " ");
                    String countText = String.valueOf(stack.getCount());
                    float countX = 19.0f - this.countFont.getWidth(countText);
                    this.countPaint.setColor(0xFF000000);
                    context.drawString(countText, countX + 0.5f, 9.5f, this.countFont, this.countPaint);
                    this.countPaint.setColor(0xFFFFFFFF);
                    context.drawString(countText, countX, 9.0f, this.countFont, this.countPaint);
                }
                graphics.pose().popPose();
            }
        }
        graphics.flush();
    }

    public void onSettings() {
    }
}
