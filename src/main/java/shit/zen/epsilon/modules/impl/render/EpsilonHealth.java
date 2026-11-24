package shit.zen.epsilon.modules.impl.render;

import com.mojang.blaze3d.vertex.PoseStack;
import java.awt.Color;
import java.lang.reflect.Field;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Random;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.Render2DEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.render.DrawContext;
import shit.zen.render.FontPresets;
import shit.zen.render.FontRenderer;
import shit.zen.render.Paint;
import shit.zen.utils.misc.ReflectionUtil;
import shit.zen.utils.render.ColorUtil;

/**
 * Port of Epsilon's Health module.
 *
 * <p>Epsilon rendered hearts through 26.2 sprite identifiers and a
 * {@code GuiGraphicsExtractor}. 1.20.1 has neither {@code blitSprite} nor
 * separate heart sprite textures: vanilla draws hearts as 9x9 cells of
 * {@code textures/gui/icons.png}. This port reproduces that atlas layout,
 * including the hardcore row and the blinking columns, while keeping the
 * original state machine, text and container offsets.</p>
 *
 * <p>Text uses {@link FontPresets#epsilonDefault(float)} at the vanilla 9 px
 * size, preserving the original offsets, heart character and colour blend.</p>
 */
public class EpsilonHealth extends Module {

    public static EpsilonHealth INSTANCE;

    private static final ResourceLocation GUI_ICONS = new ResourceLocation("textures/gui/icons.png");
    private static final String HEART_CHARACTER = "\u2764";
    private static final int HEART_COLOR = 0xFFFF5555;
    private static final int ABSORPTION_COLOR = 0xFFFFFF55;
    private static final int ABSORPTION_HEART_COLOR = 0xFFFFAA00;
    private static final int HEART_SIZE = 9;
    private static final int HEART_SPACING = 8;
    private static final int HEARTS_PER_ROW = 10;
    private static final int ROW_HEIGHT = 10;
    private static final int HARDCORE_TEXTURE_ROW = 45;

    private static final float[] HEALTH_COLOR_FRACTIONS = {0.0f, 0.5f, 1.0f};
    private static final int[] HEALTH_COLORS = {
            new Color(255, 37, 0).getRGB(),
            Color.YELLOW.getRGB(),
            Color.GREEN.getRGB()
    };

    private static Field imageHeightField;
    private static boolean imageHeightResolved;

    private final DecimalFormat decimalFormat = new DecimalFormat("0.#", new DecimalFormatSymbols(Locale.ENGLISH));

    private final FontRenderer textFont = FontPresets.epsilonDefault(9.0f);
    private final Random random = new Random();

    private boolean healthStateInitialized;
    private int lastHealth;
    private int displayHealth;
    private int blinkUntilTick = -1;

    public EpsilonHealth() {
        super("Health", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        resetHealthState();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        resetHealthState();
        super.onDisable();
    }

    @EventTarget
    public void onRender2D(Render2DEvent event) {
        if (mc.player == null || mc.level == null || event.guiGraphics() == null) {
            return;
        }
        renderHealth(event.guiGraphics(), event.poseStack());
    }

    private void renderHealth(GuiGraphics graphics, PoseStack poseStack) {
        Player player = mc.player;
        float health = player.getHealth();
        float absorption = player.getAbsorptionAmount();
        float maxHealth = player.getMaxHealth();

        updateHealthState(player);

        int centerX = graphics.guiWidth() / 2;
        int centerY = graphics.guiHeight() / 2;
        int offsetY = getScreenOffsetY(mc.screen);

        DrawContext drawContext = new DrawContext(graphics, poseStack);
        try (Paint paint = new Paint()) {
            drawHealthText(drawContext, paint, health, absorption, maxHealth, centerX, centerY + 25 + offsetY);
            drawHearts(graphics, player, health, maxHealth, centerX, centerY + 15 + offsetY);
        }
    }

    private void updateHealthState(Player player) {
        int currentHealth = Mth.ceil(player.getHealth());

        if (!this.healthStateInitialized) {
            this.lastHealth = currentHealth;
            this.displayHealth = currentHealth;
            this.healthStateInitialized = true;
            return;
        }

        if (currentHealth != this.lastHealth && player.invulnerableTime > 0) {
            this.blinkUntilTick = player.tickCount + (currentHealth < this.lastHealth ? 20 : 10);
        }

        this.lastHealth = currentHealth;

        if (player.tickCount >= this.blinkUntilTick) {
            this.displayHealth = currentHealth;
        }
    }

    private void resetHealthState() {
        this.healthStateInitialized = false;
        this.lastHealth = 0;
        this.displayHealth = 0;
        this.blinkUntilTick = -1;
    }

    private void drawHealthText(DrawContext drawContext, Paint paint, float health, float absorption,
                                float maxHealth, int centerX, int y) {
        float cursorX = (float) centerX - 6.0f - (absorption > 0.0f ? 12.0f : 0.0f);

        String healthText = this.decimalFormat.format(health / 2.0f);
        int healthColor = blendColors(HEALTH_COLOR_FRACTIONS, HEALTH_COLORS, Mth.clamp(health / maxHealth, 0.0f, 1.0f));

        paint.setColor(healthColor);
        drawContext.drawString(healthText, cursorX, (float) y, this.textFont, paint);
        cursorX += Math.max(0.0f, this.textFont.getWidth(healthText));

        paint.setColor(HEART_COLOR);
        drawContext.drawString(HEART_CHARACTER, cursorX, (float) y, this.textFont, paint);
        cursorX += Math.max(0.0f, this.textFont.getWidth(HEART_CHARACTER))
                + Math.max(0.0f, this.textFont.getWidth(" "));

        if (absorption > 0.0f) {
            String absorptionText = this.decimalFormat.format(absorption / 2.0f);
            paint.setColor(ABSORPTION_COLOR);
            drawContext.drawString(absorptionText, cursorX, (float) y, this.textFont, paint);
            cursorX += Math.max(0.0f, this.textFont.getWidth(absorptionText));
            paint.setColor(ABSORPTION_HEART_COLOR);
            drawContext.drawString(HEART_CHARACTER, cursorX, (float) y, this.textFont, paint);
        }
    }

    private void drawHearts(GuiGraphics graphics, Player player, float health, float maxHealth, int centerX, int baseY) {
        int currentHealth = Mth.ceil(health);
        int containerCount = Mth.ceil(maxHealth / 2.0f);
        if (containerCount <= 0) {
            return;
        }

        HeartType heartType = HeartType.forPlayer(player);
        boolean hardcore = player.level().getLevelData().isHardcore();
        boolean blink = player.tickCount < this.blinkUntilTick && (this.blinkUntilTick - player.tickCount) / 3 % 2 == 1;
        int textureRow = hardcore ? HARDCORE_TEXTURE_ROW : 0;

        this.random.setSeed((long) player.tickCount * 312871L);
        int regenOffsetIndex = player.hasEffect(MobEffects.REGENERATION)
                ? player.tickCount % Mth.ceil(maxHealth + 5.0f)
                : -1;

        for (int i = containerCount - 1; i >= 0; --i) {
            int row = i / HEARTS_PER_ROW;
            int column = i % HEARTS_PER_ROW;
            int columnsInRow = Math.min(HEARTS_PER_ROW, containerCount - row * HEARTS_PER_ROW);
            float rowX = centerX - (columnsInRow * HEART_SPACING + 1) / 2.0f;
            float x = rowX + column * HEART_SPACING;
            float y = baseY - row * ROW_HEIGHT;

            if (currentHealth <= 4) {
                y += this.random.nextInt(2);
            }

            if (i == regenOffsetIndex) {
                y -= 2.0f;
            }

            int heartX = (int) x;
            int heartY = (int) y;
            blitHeart(graphics, HeartType.CONTAINER, heartX, heartY, textureRow, false, blink);

            int halves = i * 2;
            if (blink && halves < this.displayHealth) {
                boolean halfHeart = halves + 1 == this.displayHealth;
                blitHeart(graphics, heartType, heartX, heartY, textureRow, halfHeart, true);
            }

            if (halves < currentHealth) {
                boolean halfHeart = halves + 1 == currentHealth;
                blitHeart(graphics, heartType, heartX, heartY, textureRow, halfHeart, false);
            }
        }
    }

    private static void blitHeart(GuiGraphics graphics, HeartType type, int x, int y, int textureRow,
                                  boolean half, boolean blinking) {
        graphics.blit(GUI_ICONS, x, y, type.getX(half, blinking), textureRow, HEART_SIZE, HEART_SIZE);
    }

    private static int getScreenOffsetY(Screen screen) {
        if (screen instanceof InventoryScreen) {
            return 70;
        }
        if (screen instanceof CreativeModeInventoryScreen) {
            return 80;
        }
        if (screen instanceof ContainerScreen container) {
            return containerImageHeight(container) / 2 - 15;
        }
        return 0;
    }

    /**
     * In 1.20.1 the menu has no generic row count; the image height lives on
     * the screen itself. Read it reflectively so every vanilla container keeps
     * its own layout, falling back to the chest row count if the field cannot
     * be resolved (e.g. before the SRG mapping tables are loaded).
     */
    private static int containerImageHeight(ContainerScreen screen) {
        if (!imageHeightResolved) {
            imageHeightResolved = true;
            for (String name : new String[] {
                    ReflectionUtil.getMappedFieldName(AbstractContainerScreen.class, "imageHeight"),
                    "imageHeight",
                    "f_97727_"
            }) {
                try {
                    Field field = AbstractContainerScreen.class.getDeclaredField(name);
                    field.setAccessible(true);
                    imageHeightField = field;
                    break;
                } catch (NoSuchFieldException | SecurityException ignored) {
                    // Try the next spelling.
                }
            }
        }

        Field field = imageHeightField;
        if (field != null) {
            try {
                return field.getInt(screen);
            } catch (IllegalAccessException | IllegalArgumentException ignored) {
                // Fall through to the menu-derived chest height.
            }
        }

        ChestMenu chest = screen.getMenu();
        return 114 + chest.getRowCount() * 18;
    }

    private static int blendColors(float[] fractions, int[] colors, float progress) {
        if (fractions.length == 0 || fractions.length != colors.length) {
            return 0xFFFFFFFF;
        }

        progress = Mth.clamp(progress, 0.0f, 1.0f);

        if (progress <= fractions[0]) {
            return colors[0];
        }
        if (progress >= fractions[fractions.length - 1]) {
            return colors[colors.length - 1];
        }

        for (int i = 0; i < fractions.length - 1; i++) {
            float start = fractions[i];
            float end = fractions[i + 1];
            if (progress >= start && progress <= end) {
                float weight = (progress - start) / (end - start);
                return ColorUtil.interpolateColor(colors[i], colors[i + 1], weight);
            }
        }

        return colors[colors.length - 1];
    }

    /** 1.20.1 heart cells in {@code textures/gui/icons.png}, matching vanilla Gui.HeartType. */
    private enum HeartType {
        CONTAINER(0, false),
        NORMAL(2, true),
        POISONED(4, true),
        WITHERED(6, true),
        ABSORBING(8, false),
        FROZEN(9, false);

        private final int index;
        private final boolean canBlink;

        HeartType(int index, boolean canBlink) {
            this.index = index;
            this.canBlink = canBlink;
        }

        private int getX(boolean half, boolean blinking) {
            int offset;
            if (this == CONTAINER) {
                offset = blinking ? 1 : 0;
            } else {
                offset = (half ? 1 : 0) + (this.canBlink && blinking ? 2 : 0);
            }
            return 16 + (this.index * 2 + offset) * HEART_SIZE;
        }

        private static HeartType forPlayer(Player player) {
            if (player.hasEffect(MobEffects.POISON)) {
                return POISONED;
            }
            if (player.hasEffect(MobEffects.WITHER)) {
                return WITHERED;
            }
            if (player.isFullyFrozen()) {
                return FROZEN;
            }
            return NORMAL;
        }
    }
}
