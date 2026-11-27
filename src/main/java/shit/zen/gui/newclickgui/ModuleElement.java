package shit.zen.gui.newclickgui;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;
import shit.zen.epsilon.gui.EpsilonGuiTheme;
import shit.zen.gui.NewClickGui;
import shit.zen.modules.Module;
import shit.zen.settings.Setting;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.MultiSelectSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.SmoothAnimationTimer;
import shit.zen.utils.math.Easings;
import shit.zen.utils.misc.CursorUtil;
import shit.zen.utils.render.ColorUtil;
import shit.zen.utils.render.RenderHelper;
import shit.zen.utils.render.RenderUtil;
import shit.zen.render.CustomFont;

/** Numbered two-line module row with an inline 26x16 switch and settings drawer. */
public class ModuleElement extends UIElement {

    public static final float ROW_HEIGHT = 36.0f;

    private static final float PADDING = 5.0f;
    private static final float NUMBER_WIDTH = 18.0f;
    private static final float CONTENT_WIDTH = CategoryPanel.CONTENT_WIDTH;
    private static final float KEYBIND_VISIBLE_WIDTH = 34.0f;
    private static final long MARQUEE_PERIOD_MS = 5000L;
    private static final long MARQUEE_PAUSE_MS = 800L;

    @Getter
    private final List<SettingElement<?>> settingElements = new ArrayList<>();
    @Getter
    private final CategoryPanel parentPanel;
    @Getter
    private final Module module;
    @Getter
    private final SmoothAnimationTimer enabledTimer = new SmoothAnimationTimer();
    private final SmoothAnimationTimer hoveredTimer = new SmoothAnimationTimer();
    private final SmoothAnimationTimer expandTimer = new SmoothAnimationTimer();
    private final SmoothAnimationTimer settingsHeightTimer = new SmoothAnimationTimer();
    private float posX;
    private float posY;
    private float totalHeight = ROW_HEIGHT;
    @Getter @Setter
    private float scrollOffset;
    @Getter @Setter
    private boolean isHovered;
    @Getter @Setter
    private boolean isExpanded;

    public ModuleElement(CategoryPanel categoryPanel, Module module) {
        this.parentPanel = categoryPanel;
        this.module = module;
        for (Setting setting : module.getSettings()) {
            if (setting instanceof BooleanSetting booleanSetting) {
                this.settingElements.add(new BooleanSettingElement(categoryPanel, booleanSetting));
                continue;
            }
            if (setting instanceof ModeSetting modeSetting) {
                this.settingElements.add(new ModeSettingElement(categoryPanel, modeSetting));
                continue;
            }
            if (setting instanceof MultiSelectSetting multiSelectSetting) {
                this.settingElements.add(new MultiSelectSettingElement(categoryPanel, multiSelectSetting));
                continue;
            }
            if (!(setting instanceof NumberSetting numberSetting)) {
                continue;
            }
            this.settingElements.add(new NumberSettingElement(categoryPanel, numberSetting));
        }
    }

    @Override
    public void render(NewClickGui clickGui, GuiGraphics guiGraphics, PoseStack poseStack, int mouseX, int mouseY,
                       float alpha, float partialTicks) {
        float settingsTotalHeight = 0.0f;
        for (SettingElement<?> settingElement : this.settingElements) {
            if (!settingElement.getSetting().getVisibility().displayable()) {
                continue;
            }
            settingsTotalHeight += Math.max(0.0f, settingElement.getAnimatedHeight());
        }
        this.settingsHeightTimer.animate(settingsTotalHeight, 0.2, Easings.EASE_OUT_POW3);
        this.settingsHeightTimer.tick();
        this.parentPanel.setCollapsed(!this.settingsHeightTimer.isDone());
        this.hoveredTimer.animate(this.isHovered ? 1.0 : 0.0, 0.16, Easings.EASE_OUT_POW3);
        this.hoveredTimer.tick();
        this.enabledTimer.animate(this.module.isEnabled() ? 1.0 : 0.0, 0.2, Easings.EASE_OUT_POW3);
        this.enabledTimer.tick();
        this.expandTimer.animate(this.isExpanded ? 1.0 : 0.0, 0.18, Easings.EASE_OUT_POW3);
        this.expandTimer.tick();

        float expandAmount = Mth.clamp(this.expandTimer.getValueF(), 0.0f, 1.0f);
        float enabledAmount = Mth.clamp(this.enabledTimer.getValueF(), 0.0f, 1.0f);
        float hoverAmount = Mth.clamp(this.hoveredTimer.getValueF(), 0.0f, 1.0f);
        float settingsHeight = Math.max(0.0f, this.settingsHeightTimer.getValueF());
        this.totalHeight = Math.max(0.0f, ROW_HEIGHT + expandAmount * (settingsHeight + 2.0f));
        this.isHovered = this.parentPanel == NewClickGui.focusedPanel
                && CursorUtil.isInBounds(mouseX, mouseY, this.posX, this.posY, CONTENT_WIDTH, this.totalHeight);

        boolean hasSettings = !this.module.getSettings().isEmpty();
        if (expandAmount > 0.01f && hasSettings) {
            RenderUtil.drawRoundedRect(poseStack, this.posX + 1.0f, this.posY + ROW_HEIGHT,
                    Math.max(0.0f, CONTENT_WIDTH - 2.0f), Math.max(0.0f, settingsHeight + 1.0f),
                    CategoryPanel.radius(EpsilonGuiTheme.SECTION_RADIUS,
                            CONTENT_WIDTH - 2.0f, settingsHeight + 1.0f),
                    ColorUtil.withAlpha(EpsilonGuiTheme.SURFACE_CONTAINER_LOW_ARGB, alpha * 0.85f * expandAmount));
        }

        int rowSurface = CategoryPanel.blend(EpsilonGuiTheme.SURFACE_CONTAINER_ARGB,
                EpsilonGuiTheme.SURFACE_CONTAINER_HIGH_ARGB, hoverAmount);
        RenderUtil.drawRoundedRect(poseStack, this.posX, this.posY, CONTENT_WIDTH, ROW_HEIGHT,
                CategoryPanel.radius(EpsilonGuiTheme.CARD_RADIUS, CONTENT_WIDTH, ROW_HEIGHT),
                ColorUtil.withAlpha(rowSurface, alpha));
        if (enabledAmount > 0.01f) {
            RenderUtil.drawRoundedRect(poseStack, this.posX, this.posY, CONTENT_WIDTH, ROW_HEIGHT,
                    CategoryPanel.radius(EpsilonGuiTheme.CARD_RADIUS, CONTENT_WIDTH, ROW_HEIGHT),
                    ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.12f * enabledAmount));
            float accentHeight = Math.max(0.0f, ROW_HEIGHT - 10.0f);
            RenderUtil.drawRoundedRect(poseStack, this.posX + 1.0f, this.posY + 5.0f,
                    2.0f, accentHeight, 1.0f,
                    ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * 0.9f * enabledAmount));
        }
        RenderUtil.drawFilledRect(poseStack, this.posX + 4.0f, this.posY + ROW_HEIGHT - 1.0f,
                Math.max(0.0f, CONTENT_WIDTH - 8.0f), 1.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.OUTLINE_SOFT_ARGB, alpha * 0.65f));

        float switchX = switchX();
        float switchY = this.posY + Math.max(0.0f, (ROW_HEIGHT - EpsilonGuiTheme.SWITCH_HEIGHT) / 2.0f);
        boolean switchHovered = CursorUtil.isInBounds(mouseX, mouseY, switchX, switchY,
                EpsilonGuiTheme.SWITCH_WIDTH, EpsilonGuiTheme.SWITCH_HEIGHT);
        if (switchHovered && hoverAmount > 0.0f) {
            RenderUtil.drawRoundedRect(poseStack, switchX, switchY,
                    EpsilonGuiTheme.SWITCH_WIDTH, EpsilonGuiTheme.SWITCH_HEIGHT,
                    CategoryPanel.radius(EpsilonGuiTheme.SWITCH_HEIGHT / 2.0f,
                            EpsilonGuiTheme.SWITCH_WIDTH, EpsilonGuiTheme.SWITCH_HEIGHT),
                    ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_PRIMARY_ARGB, alpha * 0.08f * hoverAmount));
        }
        CategoryPanel.drawSwitch(poseStack, switchX, switchY, enabledAmount, alpha);

        int index = Math.max(0, this.parentPanel.getModuleElements().indexOf(this)) + 1;
        String number = String.format(Locale.ROOT, "%02d", index);
        float textLeft = this.posX + PADDING + NUMBER_WIDTH;
        float keyRight = switchX - (hasSettings ? 16.0f : 5.0f);
        String keyText = formatKey(this.module.getKey());
        float fullKeyWidth = keyText.isEmpty() ? 0.0f
                : Math.max(0.0f, CategoryPanel.FONT_SMALL.getStringWidth(keyText));
        String fittedKey = CategoryPanel.fit(CategoryPanel.FONT_SMALL, keyText, KEYBIND_VISIBLE_WIDTH);
        float keyAvailable = Math.min(Math.max(0.0f, CategoryPanel.FONT_SMALL.getStringWidth(fittedKey)),
                Math.max(0.0f, keyRight - textLeft - 4.0f));
        float textRight = keyRight - (keyAvailable > 0.0f ? keyAvailable + 4.0f : 0.0f);
        float textWidth = Math.max(1.0f, textRight - textLeft);

        CategoryPanel.FONT_SMALL.drawString(poseStack, number, this.posX + PADDING, this.posY + 4.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.PRIMARY_ARGB, alpha * (0.55f + 0.4f * enabledAmount)));
        String title = CategoryPanel.fit(CategoryPanel.FONT_BODY, this.module.getName(), textWidth);
        String subtitle = this.module.getCategory().displayName.toUpperCase(Locale.ROOT);
        if (hasSettings) {
            subtitle = subtitle + "  ·  " + this.settingElements.size();
        }
        subtitle = CategoryPanel.fit(CategoryPanel.FONT_SMALL, subtitle, textWidth);
        int titleColor = CategoryPanel.blend(EpsilonGuiTheme.TEXT_PRIMARY_ARGB,
                EpsilonGuiTheme.PRIMARY_ARGB, enabledAmount * 0.85f);
        CategoryPanel.FONT_BODY.drawString(poseStack, title, textLeft, this.posY + 3.0f,
                ColorUtil.withAlpha(titleColor, alpha));
        CategoryPanel.FONT_SMALL.drawString(poseStack, subtitle, textLeft, this.posY + 17.0f,
                ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB, alpha * 0.95f));

        if (keyAvailable > 0.0f) {
            int keyColor = ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_SECONDARY_ARGB, alpha * 0.85f);
            if (fullKeyWidth <= keyAvailable + 0.5f) {
                CategoryPanel.FONT_SMALL.drawString(poseStack, keyText, keyRight - fullKeyWidth,
                        this.posY + 4.0f, keyColor);
            } else {
                float overflow = Math.max(0.0f, fullKeyWidth - keyAvailable);
                float offset = Math.max(0.0f, Math.min(overflow, overflow * marqueePhase()));
                CategoryPanel.FONT_SMALL.drawString(poseStack,
                        visibleSlice(CategoryPanel.FONT_SMALL, keyText, keyAvailable, offset),
                        keyRight - keyAvailable, this.posY + 4.0f, keyColor);
            }
        }
        if (hasSettings) {
            String marker = this.isExpanded ? "-" : "+";
            CategoryPanel.FONT_SMALL.drawString(poseStack, marker, switchX - 12.0f, this.posY + 4.0f,
                    ColorUtil.withAlpha(EpsilonGuiTheme.TEXT_MUTED_ARGB,
                            alpha * (0.65f + 0.35f * expandAmount)));
        }

        if (this.isExpanded && expandAmount > 0.01f) {
            float settingY = this.posY + ROW_HEIGHT + 2.0f;
            for (SettingElement<?> settingElement : this.settingElements) {
                settingElement.setX(this.posX);
                settingElement.setY(settingY);
                settingElement.render(clickGui, guiGraphics, poseStack, mouseX, mouseY, alpha * expandAmount, partialTicks);
                settingY += Math.max(0.0f, settingElement.getAnimatedHeight())
                        * Mth.clamp(settingElement.getVisibilityTimer().getValueF(), 0.0f, 1.0f);
            }
        }
    }

    private float switchX() {
        return this.posX + CONTENT_WIDTH - PADDING - EpsilonGuiTheme.SWITCH_WIDTH;
    }

    private static String formatKey(int keyCode) {
        if (keyCode == 0) {
            return "";
        }
        String name = GLFW.glfwGetKeyName(keyCode, 0);
        if (name == null || name.isEmpty()) {
            name = String.valueOf(keyCode);
        }
        return name.toUpperCase(Locale.ROOT);
    }

    /** 源 ModuleRow 的 5000ms 跑马灯：两端各停 800ms，单程 1700ms。 */
    private static float marqueePhase() {
        long elapsed = Math.floorMod(System.nanoTime() / 1_000_000L, MARQUEE_PERIOD_MS);
        long travel = (MARQUEE_PERIOD_MS - 2L * MARQUEE_PAUSE_MS) / 2L;
        if (elapsed < MARQUEE_PAUSE_MS) {
            return 0.0f;
        }
        if (elapsed < MARQUEE_PAUSE_MS + travel) {
            return (elapsed - MARQUEE_PAUSE_MS) / (float) travel;
        }
        if (elapsed < 2L * MARQUEE_PAUSE_MS + travel) {
            return 1.0f;
        }
        return Math.max(0.0f, 1.0f - (elapsed - 2L * MARQUEE_PAUSE_MS - travel) / (float) travel);
    }

    private static String visibleSlice(CustomFont font, String text, float maxWidth, float scroll) {
        if (text == null || text.isEmpty() || maxWidth <= 0.0f) {
            return "";
        }
        int length = text.length();
        float skip = Math.max(0.0f, scroll);
        int start = 0;
        while (start < length && font.getStringWidth(text.substring(0, start + 1)) < skip) {
            start++;
        }
        int end = start;
        while (end < length && font.getStringWidth(text.substring(start, end + 1)) <= maxWidth) {
            end++;
        }
        if (end == start) {
            end = Math.min(length, start + 1);
        }
        return text.substring(start, end);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.isHovered) {
            return false;
        }
        boolean hasSettings = !this.module.getSettings().isEmpty();
        float switchX = switchX();
        if (CursorUtil.isInBounds((float) mouseX, (float) mouseY, this.posX, this.posY, CONTENT_WIDTH, ROW_HEIGHT)) {
            if (button == 0 && hasSettings
                    && CursorUtil.isInBounds((float) mouseX, (float) mouseY, switchX - 14.0f, this.posY,
                            12.0f, ROW_HEIGHT)) {
                this.isExpanded = !this.isExpanded;
                return true;
            }
            if (button == 0) {
                this.module.setEnabled(!this.module.isEnabled());
                shit.zen.epsilon.manager.EpsilonNotificationManager.moduleToggled(this.module);
            } else if (button == 1 && hasSettings) {
                this.isExpanded = !this.isExpanded;
            }
            return true;
        }
        if (CursorUtil.isInBounds((float) mouseX, (float) mouseY, this.posX, this.posY + ROW_HEIGHT,
                CONTENT_WIDTH, Math.max(0.0f, this.totalHeight - ROW_HEIGHT))) {
            for (SettingElement<?> settingElement : this.settingElements) {
                if (settingElement.getSetting().getVisibility().displayable()
                        && settingElement.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        for (SettingElement<?> settingElement : this.settingElements) {
            if (settingElement.mouseReleased(mouseX, mouseY, button)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public float getX() {
        return this.posX;
    }

    @Override
    public float getY() {
        return this.posY;
    }

    @Override
    public float getHeight() {
        return this.totalHeight;
    }

    @Override
    public void setX(float x) {
        this.posX = x;
    }

    @Override
    public void setY(float y) {
        this.posY = y;
    }

    @Override
    public void setHeight(float height) {
        this.totalHeight = Math.max(0.0f, height);
    }
}
