package shit.zen.epsilon.gui.screen;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.client.gui.ModListScreen;
import org.lwjgl.glfw.GLFW;

import shit.zen.epsilon.gui.EpsilonGuiIntegration;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.epsilon.util.EpsilonI18n;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.utils.render.RenderUtil;

/**
 * Epsilon 主菜单的 1.20.1 重写。
 *
 * <p>只还原参考图中的 GUI 元素：右上角艺术字标题与版本行、右侧六个纯文字菜单项、
 * 右下角装饰水印，以及深色渐变背景；原图的大型角色插画不属于 GUI，不予绘制。
 * 所有位置以 854x480 基准截图度量后按窗口比例缩放，菜单项沿基准图中的弧线排布。</p>
 */
public final class EpsilonMainMenuScreen extends Screen {

    public static final EpsilonMainMenuScreen INSTANCE = new EpsilonMainMenuScreen();

    private static final String TITLE = "EPSILON";
    private static final String VERSION = "COLUMBINA / 2026.12.0-ca93624";
    private static final String WATERMARK = "6908";
    private static final String ACCOUNT_HINT = "账号管理界面在此移植版本中不可用";

    private static final FontRenderer TITLE_FONT = FontPresets.epsilonCinzel(16.0f);

    private static final float REFERENCE_WIDTH = 854.0f;
    private static final float REFERENCE_HEIGHT = 480.0f;
    private static final float MIN_SCALE = 0.5f;
    private static final float MAX_SCALE = 2.5f;

    // Fonts 把 TTF 的 awtSize 减半（size=16 实际按 8px 出字形），实测需要独立横纵缩放
    private static final float TITLE_SCALE_X = 6.0f;
    private static final float TITLE_SCALE_Y = 4.0f;
    private static final float TITLE_RIGHT = 824.0f;
    private static final float TITLE_ORIGIN_TOP = 81.5f;
    private static final float VERSION_RIGHT = 783.0f;
    private static final float VERSION_TOP = 109.0f;
    private static final float VERSION_TEXT_SCALE = 0.69f;
    private static final float WATERMARK_LEFT = 813.0f;
    private static final float WATERMARK_TEXT_SCALE = 0.45f;
    private static final float WATERMARK_TOP = 458.0f;

    // 基准图实测：序号与标题各自沿一条向右凸出的弧线排布，行距 43~45px
    private static final float[] ENTRY_NUMBER_X = {622.0f, 668.0f, 686.0f, 681.0f, 666.0f, 630.0f};
    private static final float[] ENTRY_LABEL_X = {646.0f, 694.0f, 711.0f, 706.0f, 688.0f, 655.0f};
    private static final float[] ENTRY_RIGHT_X = {717.0f, 764.0f, 746.0f, 736.0f, 725.0f, 723.0f};
    private static final float[] ENTRY_TOP_Y = {156.0f, 201.0f, 245.0f, 290.0f, 331.0f, 374.0f};

    // 标题字高约 16px、序号约 10px；两者在基准图中并非同一字号
    private static final float LABEL_SCALE = 1.9f;
    private static final float NUMBER_SCALE = 1.4f;
    private static final float NUMBER_OFFSET_Y = 3.0f;

    private static final long INTRO_DURATION_MS = 520L;
    private static final long HINT_DURATION_MS = 3200L;

    private static final int BACKGROUND_TOP = 0xFF0B0E1F;
    private static final int BACKGROUND_MIDDLE = 0xFF080C1C;
    private static final int BACKGROUND_BOTTOM = 0xFF04060F;
    private static final int TEXT_TITLE = 0xFFDBE5F6;
    private static final int TEXT_VERSION = 0xFF717D8F;
    private static final int TEXT_LABEL = 0xFF91A1BB;
    private static final int TEXT_NUMBER = 0xFF7E8CA8;
    private static final int TEXT_WATERMARK = 0xFF7E8DA3;
    private static final int TEXT_HOVER = 0xFFDCE6F7;

    private final List<MenuEntry> entries = new ArrayList<>();

    private long openedAtMs;
    private long hintUntilMs;
    private String hint;

    private EpsilonMainMenuScreen() {
        super(Component.literal("Epsilon Main Menu"));
        this.entries.add(new MenuEntry("epsilon.gui.mainmenu.singleplayer", "单人游戏", () -> this.minecraft.setScreen(new SelectWorldScreen(this))));
        this.entries.add(new MenuEntry("epsilon.gui.mainmenu.multiplayer", "多人游戏", () -> this.minecraft.setScreen(
                this.minecraft.options.skipMultiplayerWarning
                        ? new JoinMultiplayerScreen(this)
                        : new SafetyScreen(this))));
        this.entries.add(new MenuEntry("epsilon.gui.mainmenu.accounts", "账号", () -> {
            this.hint = ACCOUNT_HINT;
            this.hintUntilMs = Util.getMillis() + HINT_DURATION_MS;
        }));
        this.entries.add(new MenuEntry("epsilon.gui.mainmenu.gui", "GUI", EpsilonGuiIntegration::openClickGui));
        this.entries.add(new MenuEntry("epsilon.gui.mainmenu.options", "选项", () -> this.minecraft.setScreen(
                new OptionsScreen(this, this.minecraft.options))));
        this.entries.add(new MenuEntry("epsilon.gui.mainmenu.quit", "退出游戏", () -> this.minecraft.stop()));
    }

    @Override
    protected void init() {
        super.init();
        this.openedAtMs = Util.getMillis();
        this.hint = null;
        this.hintUntilMs = 0L;
        for (MenuEntry entry : this.entries) {
            entry.hover = 0.0f;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float scale = layoutScale();
        float reveal = Mth.clamp((float) (Util.getMillis() - this.openedAtMs) / INTRO_DURATION_MS, 0.0f, 1.0f);
        drawBackground(graphics);
        drawTitle(graphics, scale, reveal);
        drawEntries(graphics, mouseX, mouseY, scale, reveal);
        drawHint(graphics, scale);
        drawWatermark(graphics, scale, reveal);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int index = 0; index < this.entries.size(); index++) {
                int[] bounds = entryBounds(index, layoutScale());
                if (mouseX >= bounds[0] && mouseX <= bounds[0] + bounds[2]
                        && mouseY >= bounds[1] && mouseY <= bounds[1] + bounds[3]) {
                    this.entries.get(index).action.run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_M) {
            this.minecraft.setScreen(new ModListScreen(this));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void drawBackground(GuiGraphics graphics) {
        int width = Math.max(0, this.width);
        int height = Math.max(0, this.height);
        graphics.fill(0, 0, width, height, BACKGROUND_MIDDLE);
        RenderUtil.drawGradientV(graphics.pose(), 0.0f, 0.0f, width, height * 0.62f,
                BACKGROUND_TOP, BACKGROUND_MIDDLE);
        RenderUtil.drawGradientV(graphics.pose(), 0.0f, height * 0.45f, width, height * 0.55f,
                BACKGROUND_MIDDLE, BACKGROUND_BOTTOM);
    }

    private void drawTitle(GuiGraphics graphics, float scale, float reveal) {
        float titleScaleX = TITLE_SCALE_X * scale;
        float titleScaleY = TITLE_SCALE_Y * scale;
        float titleWidth = TITLE_FONT.getWidth(TITLE) * titleScaleX;
        float x = offsetX(scale) + TITLE_RIGHT * scale - titleWidth;
        float y = offsetY(scale) + TITLE_ORIGIN_TOP * scale;

        DrawContext context = new DrawContext(graphics, graphics.pose());
        Paint paint = new Paint().setColor(withAlpha(TEXT_TITLE, reveal));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0f);
        graphics.pose().scale(titleScaleX, titleScaleY, 1.0f);
        // 字形本身直立；横纵独立缩放只为匹配基准墨迹 220x51 的实测比例
        context.drawString(TITLE, 0.0f, -TITLE_FONT.getMetrics().ascent(), TITLE_FONT, paint);
        graphics.pose().popPose();

        drawRefString(graphics, VERSION,
                VERSION_RIGHT - this.font.width(VERSION) * VERSION_TEXT_SCALE, VERSION_TOP,
                VERSION_TEXT_SCALE, scale, withAlpha(TEXT_VERSION, reveal));
    }

    private void drawEntries(GuiGraphics graphics, int mouseX, int mouseY, float scale, float reveal) {
        float labelScale = LABEL_SCALE * scale;
        float numberScale = NUMBER_SCALE * scale;

        for (int index = 0; index < this.entries.size(); index++) {
            MenuEntry entry = this.entries.get(index);
            int[] bounds = entryBounds(index, scale);
            boolean hovered = mouseX >= bounds[0] && mouseX <= bounds[0] + bounds[2]
                    && mouseY >= bounds[1] && mouseY <= bounds[1] + bounds[3];
            entry.hover = Mth.lerp(0.2f, entry.hover, hovered ? 1.0f : 0.0f);

            if (entry.hover > 0.01f) {
                float barX = offsetX(scale) + (ENTRY_NUMBER_X[index] - 8.0f) * scale;
                float barY = offsetY(scale) + (ENTRY_TOP_Y[index] + 1.0f) * scale;
                graphics.fill(Math.round(barX), Math.round(barY),
                        Math.round(barX + Math.max(2.0f, 2.0f * scale)),
                        Math.round(barY + 18.0f * scale),
                        withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, 0.85f * entry.hover * reveal));
            }

            String number = "0" + (index + 1);
            drawScaledString(graphics, number,
                    refX(ENTRY_NUMBER_X[index], scale),
                    refY(ENTRY_TOP_Y[index] + NUMBER_OFFSET_Y, scale),
                    numberScale,
                    withAlpha(mix(TEXT_NUMBER, TEXT_HOVER, 0.5f * entry.hover), reveal));
            drawScaledString(graphics, EpsilonI18n.get(entry.key, entry.fallback),
                    refX(ENTRY_LABEL_X[index], scale),
                    refY(ENTRY_TOP_Y[index], scale),
                    labelScale,
                    withAlpha(mix(TEXT_LABEL, TEXT_HOVER, entry.hover), reveal));
        }
    }

    private void drawScaledString(GuiGraphics graphics, String text, int x, int y, float scale, int color) {
        graphics.pose().pushPose();
        graphics.pose().scale(scale, scale, 1.0f);
        graphics.drawString(this.font, text, Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }

    private void drawHint(GuiGraphics graphics, float scale) {
        if (this.hint == null || Util.getMillis() >= this.hintUntilMs) {
            return;
        }
        long remaining = this.hintUntilMs - Util.getMillis();
        float alpha = Mth.clamp((float) remaining / (HINT_DURATION_MS * 0.35f), 0.0f, 1.0f);
        int x = refX(ENTRY_LABEL_X[this.entries.size() - 1], scale);
        int y = refY(410.0f, scale);
        graphics.drawString(this.font, this.hint, x, y,
                withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB, 0.85f * alpha), false);
    }

    private void drawWatermark(GuiGraphics graphics, float scale, float reveal) {
        drawRefString(graphics, WATERMARK, WATERMARK_LEFT, WATERMARK_TOP,
                WATERMARK_TEXT_SCALE, scale, withAlpha(TEXT_WATERMARK, reveal));
    }

    /** 以基准坐标和小字号绘制文本，用于版本行与右下角标记。 */
    private void drawRefString(GuiGraphics graphics, String text, float referenceX, float referenceY,
            float textScale, float scale, int color) {
        float s = Math.max(0.01f, textScale * scale);
        graphics.pose().pushPose();
        graphics.pose().scale(s, s, 1.0f);
        float x = (offsetX(scale) + referenceX * scale) / s;
        float y = (offsetY(scale) + referenceY * scale) / s;
        graphics.drawString(this.font, text, Math.round(x), Math.round(y), color, false);
        graphics.pose().popPose();
    }

    private float layoutScale() {
        return Mth.clamp(Math.min((float) this.width / REFERENCE_WIDTH,
                (float) this.height / REFERENCE_HEIGHT), MIN_SCALE, MAX_SCALE);
    }

    /** 基准画面右边缘始终贴齐窗口右边缘，多余空间留在左侧。 */
    private float offsetX(float scale) {
        return Math.max(0.0f, (float) this.width - REFERENCE_WIDTH * scale);
    }

    /** 基准画面在窗口中垂直居中。 */
    private float offsetY(float scale) {
        return Math.max(0.0f, (float) this.height - REFERENCE_HEIGHT * scale) * 0.5f;
    }

    private int refX(float referenceX, float scale) {
        return Math.round(offsetX(scale) + referenceX * scale);
    }

    private int refY(float referenceY, float scale) {
        return Math.round(offsetY(scale) + referenceY * scale);
    }

    /** Text-row hit box; every returned width and height is non-negative. */
    private int[] entryBounds(int index, float scale) {
        float left = ENTRY_NUMBER_X[index] - 8.0f;
        float right = ENTRY_RIGHT_X[index];
        float top = ENTRY_TOP_Y[index] - 4.0f;
        float bottom = ENTRY_TOP_Y[index] + 22.0f;
        return new int[]{
                refX(left, scale),
                refY(top, scale),
                Math.max(8, Math.round((right - left) * scale)),
                Math.max(8, Math.round((bottom - top) * scale))
        };
    }

    private static int withAlpha(int argb, float factor) {
        int alpha = Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(factor, 0.0f, 1.0f));
        return (Mth.clamp(alpha, 0, 255) << 24) | (argb & 0xFFFFFF);
    }

    private static int mix(int from, int to, float delta) {
        float t = Mth.clamp(delta, 0.0f, 1.0f);
        int a = Math.round(Mth.lerp(t, (float) ((from >>> 24) & 0xFF), (float) ((to >>> 24) & 0xFF)));
        int r = Math.round(Mth.lerp(t, (float) ((from >>> 16) & 0xFF), (float) ((to >>> 16) & 0xFF)));
        int g = Math.round(Mth.lerp(t, (float) ((from >>> 8) & 0xFF), (float) ((to >>> 8) & 0xFF)));
        int b = Math.round(Mth.lerp(t, (float) (from & 0xFF), (float) (to & 0xFF)));
        return (Mth.clamp(a, 0, 255) << 24) | (Mth.clamp(r, 0, 255) << 16)
                | (Mth.clamp(g, 0, 255) << 8) | Mth.clamp(b, 0, 255);
    }

    private static final class MenuEntry {
        private final String key;
        private final String fallback;
        private final Runnable action;
        private float hover;

        private MenuEntry(String key, String fallback, Runnable action) {
            this.key = key;
            this.fallback = fallback;
            this.action = action;
        }
    }
}
