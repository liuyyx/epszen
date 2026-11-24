package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.util.List;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.util.Mth;
import shit.zen.ZenClient;
import shit.zen.epsilon.util.ColorSetting;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.GlRenderEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.Paint;
import shit.zen.render.RoundedRectangle;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.math.Easing;
import shit.zen.utils.math.Easings;
import shit.zen.utils.misc.ReflectionUtil;
import shit.zen.utils.render.RenderUtil;

/**
 * Port of Epsilon's Better Chat module.
 *
 * <p>Epsilon read the chat HUD's per-line visibility through an injected ChatComponent accessor and
 * drew the panel before the chat text. 1.20.1 has no such accessor; the same visibility data is
 * reconstructed here from ChatComponent's message list and the vanilla fade formula. Blur, drop
 * shadow and rounded fills use OpenZen's RenderUtil / DrawContext. OpenZen posts its 2D render
 * events after Gui.render, so the panel is drawn over the already-rendered chat text; changing that
 * layering (and scissoring/fading the chat text itself) would require core-class patches.</p>
 */
public class EpsilonBetterChat extends Module {

    public static EpsilonBetterChat INSTANCE;

    private final ColorSetting backgroundColor = new ColorSetting("Background Color", new Color(16, 17, 20, 150));
    private final ColorSetting inputBackgroundColor = new ColorSetting("Input Background Color", new Color(16, 17, 20, 185));
    private final NumberSetting chatRadius = new NumberSetting("Chat Radius", 4.5, 0.0, 12.0, 0.5);
    private final NumberSetting inputRadius = new NumberSetting("Input Radius", 3.5, 0.0, 12.0, 0.5);
    private final NumberSetting blurStrength = new NumberSetting("Blur Strength", 8.0, 1.0, 20.0, 0.5);
    private final BooleanSetting dropShadow = new BooleanSetting("Drop Shadow", true);
    private final NumberSetting shadowBlur = new NumberSetting("Shadow Blur", 10.0, 2.0, 24.0, 1.0, this.dropShadow::getValue);
    private final ColorSetting shadowColor = new ColorSetting("Shadow Color", new Color(255, 255, 255, 110), this.dropShadow::getValue);

    private static final float CHAT_BOTTOM_OFFSET = 40.0f;
    private static final float CHAT_HORIZONTAL_PADDING = 4.0f;
    private static final float CHAT_VERTICAL_PADDING = 3.0f;
    private static final float INPUT_X = 2.0f;
    private static final float INPUT_BOTTOM_OFFSET = 2.0f;
    private static final float INPUT_HEIGHT = 12.0f;
    private static final float CHAT_SLIDE_DISTANCE = 3.0f;
    private static final float INPUT_SLIDE_DISTANCE = 2.0f;
    private static final long CHAT_VISIBILITY_DURATION_MS = 180L;
    private static final long CHAT_RESIZE_DURATION_MS = 210L;
    private static final long INPUT_VISIBILITY_DURATION_MS = 150L;

    private final Animation chatVisibilityAnimation = new Animation(Easings.EASE_OUT_POW3, CHAT_VISIBILITY_DURATION_MS);
    private final Animation chatHeightAnimation = new Animation(Easings.EASE_OUT_POW3, CHAT_RESIZE_DURATION_MS);
    private final Animation inputVisibilityAnimation = new Animation(Easings.EASE_OUT_POW3, INPUT_VISIBILITY_DURATION_MS);

    private float lastChatBottom;
    private float lastPanelOpacity = 1.0f;

    public EpsilonBetterChat() {
        super("Better Chat", Category.RENDER);
        INSTANCE = this;
        if (ZenClient.isReady()) {
            setEnabled(true);
        }
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetAnimations();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        resetAnimations();
    }

    @EventTarget
    public void onGlRender(GlRenderEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.gui == null) {
            return;
        }
        boolean focused = mc.screen instanceof ChatScreen;
        float screenWidth = event.guiGraphics().guiWidth();
        float screenHeight = event.guiGraphics().guiHeight();
        if (screenWidth <= 4.0f || screenHeight <= CHAT_BOTTOM_OFFSET) {
            return;
        }

        float chatScale = mc.options.chatScale().get().floatValue();
        float contentWidth = ChatComponent.getWidth(mc.options.chatWidth().get());
        float chatBottom = screenHeight - CHAT_BOTTOM_OFFSET;
        Visibility visibility = getVisibility(mc.gui.getGuiTicks(), focused);
        boolean hasQueue = mc.getChatListener().queueSize() > 0L;
        boolean drawChatPanel = visibility.lineCount() > 0 || hasQueue;

        float lineHeight = (int) (9.0 * (mc.options.chatLineSpacing().get() + 1.0)) * chatScale;
        float contentHeight = visibility.heightFactor() * lineHeight;
        float contentBelowChat = hasQueue ? 9.0f * chatScale : 0.0f;
        float panelOpacity = hasQueue ? 1.0f : visibility.opacity();
        float verticalPadding = CHAT_VERTICAL_PADDING * (focused || hasQueue ? 1.0f : panelOpacity);

        float chatX = INPUT_X;
        float chatWidth = Math.min(screenWidth - INPUT_X * 2.0f,
                contentWidth + CHAT_HORIZONTAL_PADDING * 2.0f * chatScale);
        float targetChatY = Math.max(0.0f, chatBottom - contentHeight - verticalPadding);
        float targetChatHeight = Math.min(screenHeight - targetChatY,
                contentHeight + contentBelowChat + verticalPadding * 2.0f);
        if (drawChatPanel) {
            lastChatBottom = targetChatY + targetChatHeight;
            lastPanelOpacity = panelOpacity;
        } else if (lastChatBottom == 0.0f) {
            lastChatBottom = chatBottom + CHAT_VERTICAL_PADDING;
        }

        chatVisibilityAnimation.run(drawChatPanel ? 1.0f : 0.0f);
        chatHeightAnimation.run(drawChatPanel ? targetChatHeight : 0.0f);
        inputVisibilityAnimation.run(focused ? 1.0f : 0.0f);

        float chatProgress = chatVisibilityAnimation.getValue();
        float inputProgress = inputVisibilityAnimation.getValue();
        float animatedChatHeight = chatHeightAnimation.getValue();
        boolean renderChatPanel = chatProgress > 0.01f && animatedChatHeight > 0.01f;
        boolean renderInputPanel = inputProgress > 0.01f;
        if (!renderChatPanel && !renderInputPanel) {
            return;
        }

        float chatY = lastChatBottom - animatedChatHeight + (1.0f - chatProgress) * CHAT_SLIDE_DISTANCE;
        float animatedPanelOpacity = chatProgress * (drawChatPanel ? panelOpacity : lastPanelOpacity);
        float inputY = screenHeight - INPUT_BOTTOM_OFFSET - INPUT_HEIGHT
                + (1.0f - inputProgress) * INPUT_SLIDE_DISTANCE;
        float inputWidth = screenWidth - INPUT_X * 2.0f;

        float chatRadius = Math.min(this.chatRadius.getValue().floatValue(), animatedChatHeight * 0.5f);
        float inputRadius = this.inputRadius.getValue().floatValue();
        float blur = this.blurStrength.getValue().floatValue();

        PoseStack poseStack = event.drawContext().getPoseStack();

        // Read the main render target before the panels are added, exactly as Epsilon's blur shader did.
        if (renderChatPanel) {
            RenderUtil.drawBlurredRect(poseStack, chatX, chatY, chatWidth, animatedChatHeight,
                    chatRadius, blur * animatedPanelOpacity, 1.0f, 0);
        }
        if (renderInputPanel) {
            RenderUtil.drawBlurredRect(poseStack, INPUT_X, inputY, inputWidth, INPUT_HEIGHT,
                    inputRadius, blur * inputProgress, 1.0f, 0);
        }

        if (this.dropShadow.getValue()) {
            float shadowRadius = this.shadowBlur.getValue().floatValue();
            if (renderChatPanel) {
                event.drawContext().drawBlurredRoundedRect(
                        RoundedRectangle.ofXYWHR(chatX, chatY, chatWidth, animatedChatHeight, chatRadius),
                        0.0f, 0.0f, shadowRadius, 0.0f,
                        withOpacity(this.shadowColor.getValue(), animatedPanelOpacity));
            }
            if (renderInputPanel) {
                event.drawContext().drawBlurredRoundedRect(
                        RoundedRectangle.ofXYWHR(INPUT_X, inputY, inputWidth, INPUT_HEIGHT, inputRadius),
                        0.0f, 0.0f, shadowRadius, 0.0f,
                        withOpacity(this.shadowColor.getValue(), inputProgress));
            }
        }

        if (renderChatPanel) {
            try (Paint paint = new Paint().setColor(
                    withOpacity(this.backgroundColor.getValue(), animatedPanelOpacity))) {
                event.drawContext().drawRoundedRect(
                        RoundedRectangle.ofXYWHR(chatX, chatY, chatWidth, animatedChatHeight, chatRadius), paint);
            }
        }
        if (renderInputPanel) {
            try (Paint paint = new Paint().setColor(
                    withOpacity(this.inputBackgroundColor.getValue(), inputProgress))) {
                event.drawContext().drawRoundedRect(
                        RoundedRectangle.ofXYWHR(INPUT_X, inputY, inputWidth, INPUT_HEIGHT, inputRadius), paint);
            }
        }
    }

    /** Mirrors Epsilon's ChatComponent visibility accessor using 1.20.1's fields and fade formula. */
    @SuppressWarnings("unchecked")
    private static Visibility getVisibility(int currentTick, boolean focused) {
        ChatComponent chat = mc.gui.getChat();
        List<GuiMessage.Line> trimmed = (List<GuiMessage.Line>) ReflectionUtil.getStaticField(
                chat, "trimmedMessages", "net/minecraft/client/gui/components/ChatComponent");
        int scrollPos = (Integer) ReflectionUtil.getStaticField(
                chat, "chatScrollbarPos", "net/minecraft/client/gui/components/ChatComponent");

        int availableLines = Math.max(0, trimmed.size() - scrollPos);
        int checkedLines = Math.min(availableLines, chat.getLinesPerPage());
        int visibleLines = 0;
        float maxOpacity = 0.0f;
        float heightFactor = 0.0f;
        for (int i = 0; i < checkedLines; i++) {
            GuiMessage.Line line = trimmed.get(i + scrollPos);
            float opacity = focused ? 1.0f : unfocusedOpacity(currentTick - line.addedTime());
            if (opacity > 1.0E-5f) {
                visibleLines++;
                maxOpacity = Math.max(maxOpacity, opacity);
                heightFactor += opacity;
            }
        }
        return new Visibility(visibleLines, maxOpacity, heightFactor);
    }

    /** 1.20.1 ChatComponent.getTimeFactor: full opacity for 20 ticks, quadratic fade over 200. */
    private static float unfocusedOpacity(int ageTicks) {
        double progress = 1.0 - (double) ageTicks / 200.0;
        progress = Mth.clamp(progress * 10.0, 0.0, 1.0);
        return (float) (progress * progress);
    }

    private record Visibility(int lineCount, float opacity, float heightFactor) {
    }

    private void resetAnimations() {
        this.chatVisibilityAnimation.reset();
        this.chatHeightAnimation.reset();
        this.inputVisibilityAnimation.reset();
        this.lastChatBottom = 0.0f;
        this.lastPanelOpacity = 1.0f;
    }

    private static int withOpacity(Color color, float opacity) {
        float scaled = Math.max(0.0f, Math.min(1.0f, opacity));
        return new Color(color.getRed(), color.getGreen(), color.getBlue(),
                Math.round(color.getAlpha() * scaled)).getRGB();
    }

    /** Epsilon's Animation with EASE_OUT_CUBIC, expressed with OpenZen's Easing. */
    private static final class Animation {
        private final Easing easing;
        private final long duration;
        private long startTime = System.currentTimeMillis();
        private float startValue;
        private float destinationValue;
        private float value;

        private Animation(Easing easing, long duration) {
            this.easing = easing;
            this.duration = duration;
        }

        private void run(float destination) {
            long now = System.currentTimeMillis();
            if (this.destinationValue != destination) {
                this.destinationValue = destination;
                this.startValue = this.value;
                this.startTime = now;
            }
            float progress = (float) (now - this.startTime) / (float) this.duration;
            progress = Math.max(0.0f, Math.min(1.0f, progress));
            float result = (float) this.easing.ease(progress);
            this.value = this.startValue + (this.destinationValue - this.startValue) * result;
            if (!Float.isFinite(this.value)) {
                this.value = this.destinationValue;
            }
        }

        private float getValue() {
            return this.value;
        }

        private void reset() {
            this.startTime = System.currentTimeMillis();
            this.startValue = 0.0f;
            this.destinationValue = 0.0f;
            this.value = 0.0f;
        }
    }
}
