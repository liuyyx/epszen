package shit.zen.epsilon.hud;

import java.awt.Color;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.util.Mth;
import shit.zen.ClientBase;
import shit.zen.ZenClient;
import shit.zen.epsilon.gui.GuiTextMetrics;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.epsilon.util.EpsilonI18n;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.hud.HudElement;
import shit.zen.manager.ModuleManager;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.FontRenderer;
import shit.zen.render.FontPresets;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.utils.math.Easings;
import shit.zen.utils.render.ColorUtil;

/**
 * Port of Epsilon's Hotkey HUD element to OpenZen 1.20.1.
 *
 * <p>Epsilon drew every row through {@code UiTree.Scope} and used a 26.2 GPU backdrop blur shader
 * behind the icon/text panels. OpenZen supplies a {@link DrawContext} in {@link GlRenderEvent};
 * this port draws the rounded panels, their soft shadows and the text there, with fonts provided by
 * {@link FontPresets}. The backdrop blur is expressed as OpenZen's blurred rounded-rectangle pass with a
 * translucent fill because 1.20.1 has no equivalent of the 26.2 main-target blur shader.</p>
 */
public class EpsilonHotkey extends HudElement {

    public static EpsilonHotkey INSTANCE;

    private static final String COLOR_SINGLE = "Single";
    private static final String COLOR_DOUBLE = "Double";
    private static final String SHADOW_BLACK = "Black";
    private static final String SHADOW_FOLLOW = "Follow";

    private static final float BASE_FONT_SIZE = GuiTextMetrics.BASE_FONT_SIZE;
    private static final float TEXT_SCALE = 0.65f;
    private static final float ICON_SCALE = 0.72f;

    private static final float ICON_SIZE = 16.0f;
    private static final float ROW_HEIGHT = 16.0f;
    private static final float ROW_GAP = 2.0f;
    private static final float TEXT_PADDING = 4.0f;
    private static final float ICON_TEXT_GAP = 2.0f;
    private static final float BLUR_STRENGTH = 8.0f;
    private static final float CORNER_RADIUS = 3.0f;
    private static final float SHADOW_BLUR = 10.0f;
    // The source BlurShader tints nothing; drawBlurredRoundedRect needs a fill colour, so keep it faint.
    private static final Color BLUR_PANEL_COLOR = new Color(0, 0, 0, 32);
    private static final Color SHADOW_COLOR = new Color(0, 0, 0, 110);
    private static final Color SUFFIX_COLOR = new Color(170, 170, 170);
    private static final int ANIMATION_DURATION_MS = 200;

    private final ModeSetting colorMode = new ModeSetting("Color Mode", COLOR_SINGLE, COLOR_DOUBLE).withDefault(COLOR_SINGLE);
    private final ColorSetting singleColor = new ColorSetting("Color", Color.WHITE, () -> this.colorMode.is(COLOR_SINGLE));
    private final ColorSetting doubleColor1 = new ColorSetting("Color 1", Color.WHITE, () -> this.colorMode.is(COLOR_DOUBLE));
    private final ColorSetting doubleColor2 = new ColorSetting("Color 2", Color.RED, () -> this.colorMode.is(COLOR_DOUBLE));
    private final ModeSetting shadowColorMode = new ModeSetting("Shadow Color", SHADOW_BLACK, SHADOW_FOLLOW).withDefault(SHADOW_BLACK);
    private final BooleanSetting showSuffix = new BooleanSetting("Show Suffix", true);

    private final Map<Module, ToggleAnimation> moduleAnimations = new HashMap<>();
    private static final Map<Class<?>, Method> INFO_METHODS = new HashMap<>();

    public EpsilonHotkey() {
        super("Hotkey");
        INSTANCE = this;
        setX(0.0f);
        setY(0.0f);
        setWidth(96.0f);
        setHeight(ROW_HEIGHT);
        setEnabled(true);
    }

    /** Rendering happens in {@link #onGlRender} where OpenZen supplies a DrawContext. */
    @Override
    public void onRender2D(Render2DEvent event, float x, float y) {
    }

    /** This element has no custom editor beyond the settings registered by Module.registerSettings(). */
    public void onSettings() {
    }

    @Override
    public void onGlRender(GlRenderEvent event, float x, float y) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        DrawContext drawContext = event.drawContext();
        if (drawContext == null) {
            return;
        }

        ModuleManager moduleManager = ZenClient.getInstance().getModuleManager();
        List<Module> modules = moduleManager.getModules();
        Set<Module> liveModules = new HashSet<>(modules);
        moduleAnimations.keySet().removeIf(module -> !liveModules.contains(module));

        long now = System.currentTimeMillis();
        for (Module module : modules) {
            if (!isVisible(module)) {
                continue;
            }
            moduleAnimations.computeIfAbsent(module, ignored -> new ToggleAnimation(now)).update(true, now);
        }

        Iterator<Map.Entry<Module, ToggleAnimation>> iterator = moduleAnimations.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Module, ToggleAnimation> animationEntry = iterator.next();
            if (isVisible(animationEntry.getKey())) {
                continue;
            }
            if (animationEntry.getValue().update(false, now) <= 0.0f) {
                iterator.remove();
            }
        }

        FontRenderer textFont = FontPresets.epsilonDefault(BASE_FONT_SIZE * TEXT_SCALE);
        FontRenderer iconFont = FontPresets.epsilonIcons(BASE_FONT_SIZE * ICON_SCALE);
        List<Entry> entries = new ArrayList<>();
        for (Map.Entry<Module, ToggleAnimation> animationEntry : moduleAnimations.entrySet()) {
            float animation = animationEntry.getValue().progress();
            if (animation <= 0.001f) {
                continue;
            }

            Module module = animationEntry.getKey();
            Category category = module.getCategory();
            if (category == null || module.getName().isEmpty()) {
                continue;
            }

            String name = EpsilonI18n.moduleName(module);
            String info = showSuffix.getValue() ? normalizeInfo(infoOf(module)) : "";
            float nameWidth = textFont.getWidth(name);
            float suffixWidth = info.isEmpty() ? 0.0f : textFont.getWidth(" " + info);
            entries.add(new Entry(module, name, info, iconFor(category), nameWidth, nameWidth + suffixWidth, animation));
        }
        entries.sort(Comparator.comparingDouble(Entry::textWidth).reversed());

        float maxRowWidth = 0.0f;
        float contentHeight = 0.0f;
        for (Entry entry : entries) {
            maxRowWidth = Math.max(maxRowWidth, ICON_SIZE + ICON_TEXT_GAP + entry.textWidth() + TEXT_PADDING * 2.0f);
            contentHeight += (ROW_HEIGHT + ROW_GAP) * entry.animation();
        }
        if (!entries.isEmpty()) {
            contentHeight -= ROW_GAP * entries.get(entries.size() - 1).animation();
        }
        setWidth(Math.max(ICON_SIZE, maxRowWidth));
        setHeight(Math.max(ROW_HEIGHT, contentHeight));
        if (entries.isEmpty()) {
            return;
        }

        int blurPanelColor = BLUR_PANEL_COLOR.getRGB();
        float rowY = y;
        for (Entry entry : entries) {
            float animation = entry.animation();
            float rowWidth = ICON_SIZE + ICON_TEXT_GAP + entry.textWidth() + TEXT_PADDING * 2.0f;
            float rowX = x - rowWidth * (1.0f - animation);
            float animatedHeight = ROW_HEIGHT * animation;
            float animatedRadius = Math.min(CORNER_RADIUS, animatedHeight * 0.5f);
            float textBackgroundX = rowX + ICON_SIZE + ICON_TEXT_GAP;
            float textBackgroundWidth = entry.textWidth() + TEXT_PADDING * 2.0f;

            drawContext.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(rowX, rowY, ICON_SIZE, animatedHeight, animatedRadius),
                    0.0f, 0.0f, BLUR_STRENGTH, 0.0f, blurPanelColor);
            drawContext.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(textBackgroundX, rowY, textBackgroundWidth, animatedHeight, animatedRadius),
                    0.0f, 0.0f, BLUR_STRENGTH, 0.0f, blurPanelColor);
            rowY += (ROW_HEIGHT + ROW_GAP) * animation;
        }

        rowY = y;
        int colorIndex = 0;
        for (Entry entry : entries) {
            float animation = entry.animation();
            float rowWidth = ICON_SIZE + ICON_TEXT_GAP + entry.textWidth() + TEXT_PADDING * 2.0f;
            float rowX = x - rowWidth * (1.0f - animation);
            float animatedHeight = ROW_HEIGHT * animation;
            float animatedRadius = Math.min(CORNER_RADIUS, animatedHeight * 0.5f);
            float textBackgroundX = rowX + ICON_SIZE + ICON_TEXT_GAP;
            float textBackgroundWidth = entry.textWidth() + TEXT_PADDING * 2.0f;

            int rowColor = resolveTextColor(colorIndex++);
            int shadowColor = resolveShadowColor(rowColor, animation);
            drawContext.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(rowX, rowY, ICON_SIZE, animatedHeight, animatedRadius),
                    0.0f, 0.0f, SHADOW_BLUR, 1.0f, shadowColor);
            drawContext.drawBlurredRoundedRect(RoundedRectangle.ofXYWHR(textBackgroundX, rowY, textBackgroundWidth, animatedHeight, animatedRadius),
                    0.0f, 0.0f, SHADOW_BLUR, 1.0f, shadowColor);

            float iconHeight = iconFont.getBounds(entry.icon()).getHeight();
            float iconWidth = iconFont.getWidth(entry.icon());
            float textHeight = textFont.getBounds(entry.name()).getHeight();
            int textColor = ColorUtil.withAlpha(rowColor, animation);
            drawContext.drawString(entry.icon(), rowX + (ICON_SIZE - iconWidth) * 0.5f,
                    rowY + (animatedHeight - iconHeight) * 0.5f, iconFont, new Paint().setColor(textColor));
            drawContext.drawString(entry.name(), textBackgroundX + TEXT_PADDING,
                    rowY + (animatedHeight - textHeight) * 0.5f, textFont, new Paint().setColor(textColor));
            if (!entry.info().isEmpty()) {
                drawContext.drawString(" " + entry.info(), textBackgroundX + TEXT_PADDING + entry.nameWidth(),
                        rowY + (animatedHeight - textHeight) * 0.5f, textFont,
                        new Paint().setColor(ColorUtil.withAlpha(SUFFIX_COLOR.getRGB(), animation)));
            }
            rowY += (ROW_HEIGHT + ROW_GAP) * animation;
        }
    }

    private int resolveTextColor(int index) {
        if (this.colorMode.is(COLOR_SINGLE)) {
            return this.singleColor.getValue().getRGB();
        }
        return ColorUtil.animateColorOffset(this.doubleColor1.getValue().getRGB(), this.doubleColor2.getValue().getRGB(), index * 100L);
    }

    private int resolveShadowColor(int textColor, float animation) {
        Color color = this.shadowColorMode.is(SHADOW_FOLLOW)
                ? new Color(ColorUtil.getRed(textColor), ColorUtil.getGreen(textColor), ColorUtil.getBlue(textColor), SHADOW_COLOR.getAlpha())
                : SHADOW_COLOR;
        return ColorUtil.withAlpha(color.getRGB(), animation);
    }

    private boolean isVisible(Module module) {
        return module.isEnabled()
                && !(module instanceof HudElement)
                && module.getCategory() != null
                && !module.getName().isEmpty();
    }

    private static String normalizeInfo(String info) {
        return info == null || info.isBlank() ? "" : info;
    }

    /** Epsilon's Category.icon has no OpenZen equivalent; use the same Material glyphs in a local map. */
    private static String iconFor(Category category) {
        switch (category) {
            case COMBAT:
                return "\uF889";
            case PLAYER:
                return "\uF0D3";
            case MOVEMENT:
                return "\uE566";
            case RENDER:
                return "\uE3AE";
            case EXPLOIT:
                return "\uE8B8";
            case WORLD:
                return "\uE80B";
            default:
                return "\uE8FD";
        }
    }

    /** Ported Epsilon modules expose their suffix through a public no-arg getInfo() method. */
    private static String infoOf(Module module) {
        Class<?> type = module.getClass();
        if (!INFO_METHODS.containsKey(type)) {
            Method found = null;
            for (Method candidate : type.getMethods()) {
                if (candidate.getName().equals("getInfo") && candidate.getParameterCount() == 0
                        && candidate.getReturnType() == String.class) {
                    found = candidate;
                    break;
                }
            }
            INFO_METHODS.put(type, found);
        }
        Method method = INFO_METHODS.get(type);
        if (method == null) {
            return "";
        }
        try {
            Object value = method.invoke(module);
            return value instanceof String ? (String) value : "";
        } catch (ReflectiveOperationException exception) {
            ClientBase.logger.debug("Could not read getInfo() from " + type.getSimpleName(), exception);
            return "";
        }
    }

    private static final class ToggleAnimation {
        private boolean target;
        private float progress;
        private long startedAt;

        private ToggleAnimation(long now) {
            target = true;
            startedAt = now;
        }

        private float update(boolean target, long now) {
            if (this.target != target) {
                long elapsed = Math.max(0L, Math.min(now - startedAt, (long) ANIMATION_DURATION_MS));
                this.target = target;
                this.startedAt = now - (ANIMATION_DURATION_MS - elapsed);
            }

            float elapsed = Mth.clamp((now - startedAt) / (float) ANIMATION_DURATION_MS, 0.0f, 1.0f);
            float eased = (float) Easings.easeInOut(2).ease(elapsed);
            progress = target ? eased : 1.0f - eased;
            return progress;
        }

        private float progress() {
            return progress;
        }
    }

    private record Entry(Module module, String name, String info, String icon, float nameWidth, float textWidth,
                         float animation) {
    }
}
