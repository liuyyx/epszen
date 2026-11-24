package shit.zen.gui;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.newclickgui.CategoryPanel;
import shit.zen.modules.Category;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * New-style ClickGui: four MD3 category cards laid out in a centred horizontal
 * rail. The screen owns the scrim, the close animation and panel placement;
 * each {@link CategoryPanel} owns its own content and scrolling.
 */
public class NewClickGui extends Screen {

    public static final float PANEL_TOP = 28.0f;
    public static final float EDGE_MARGIN = 8.0f;
    public static final float MIN_GAP = 4.0f;

    private static final double CLOSE_DURATION = 0.2;
    private static final int SCRIM_ALPHA = 150;

    private static final List<CategoryPanel> CATEGORY_PANELS = new ArrayList<>();

    public static CategoryPanel focusedPanel;

    @Getter
    private boolean closing;
    @Getter
    private final SmoothAnimationTimer closeAnim = new SmoothAnimationTimer();

    public NewClickGui() {
        super(Component.literal("ClickGui"));
    }

    @Override
    protected void init() {
        // Static panels survive screen changes: clear every trace of the last
        // open (drag offsets, scroll, tooltips, expansion) before relaying out.
        this.closing = false;
        NewClickGui.focusedPanel = null;
        for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
            categoryPanel.reset();
            categoryPanel.refreshModules();
        }
        layoutPanels();
    }

    private void layoutPanels() {
        int count = CATEGORY_PANELS.size();
        if (count <= 0) {
            return;
        }
        float usableWidth = Math.max(0.0f, this.width - EDGE_MARGIN * 2.0f);
        float panelWidth = Math.max(0.0f, CategoryPanel.WIDTH);
        float gap = Math.max(0.0f, EpsilonGuiTheme.PANEL_GAP);
        if (count > 1) {
            float availableGap = (usableWidth - panelWidth * count) / (count - 1);
            gap = Mth.clamp(gap, MIN_GAP, Math.max(MIN_GAP, availableGap));
        }
        float totalWidth = panelWidth * count + gap * (count - 1);
        float panelX = Math.max(EDGE_MARGIN, (this.width - totalWidth) / 2.0f);
        for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
            categoryPanel.setX(panelX);
            categoryPanel.setY(PANEL_TOP);
            panelX += panelWidth + gap;
        }
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        this.closeAnim.animate(this.closing ? 0.0 : 1.0, CLOSE_DURATION, Easings.EASE_OUT_POW3);
        this.closeAnim.tick();
        float alpha = Mth.clamp(this.closeAnim.getValueF(), 0.0f, 1.0f);
        if (this.closing && Mth.equal(alpha, 0.0f)) {
            this.closing = false;
            super.onClose();
            for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
                categoryPanel.reset();
            }
            return;
        }

        RenderUtil.drawFilledRect(guiGraphics.pose(), 0.0f, 0.0f,
                Math.max(0.0f, this.width), Math.max(0.0f, this.height),
                ColorUtil.fromARGB(ColorUtil.getRed(EpsilonGuiTheme.SCRIM_ARGB),
                        ColorUtil.getGreen(EpsilonGuiTheme.SCRIM_ARGB),
                        ColorUtil.getBlue(EpsilonGuiTheme.SCRIM_ARGB),
                        (int) (SCRIM_ALPHA * alpha)));
        for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
            categoryPanel.render(this, guiGraphics, guiGraphics.pose(), mouseX, mouseY, alpha, partialTicks);
        }
    }

    @Override
    public void onClose() {
        this.closing = true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
            if (!categoryPanel.mouseClicked(mouseX, mouseY, button)) {
                continue;
            }
            NewClickGui.focusedPanel = categoryPanel;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
            if (categoryPanel.mouseReleased(mouseX, mouseY, button)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        for (CategoryPanel categoryPanel : CATEGORY_PANELS) {
            if (categoryPanel.mouseScrolled(mouseX, mouseY, scrollDelta)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    static {
        for (Category category : Category.epsilonValues()) {
            CATEGORY_PANELS.add(new CategoryPanel(category));
        }
    }
}
