package shit.zen.epsilon.modules.impl.player;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import shit.zen.event.EventTarget;
import shit.zen.event.impl.EntityRemoveEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.animation.Timer;

/**
 * Port of Epsilon's Sound FX module.
 *
 * <p>Epsilon played one of five custom {@code SoundKey} clips (uwu, nya,
 * moan1..4) from its own SoundManager whenever {@code AttackEntityEvent} fired.
 * The attack notification is OpenZen's {@link EntityRemoveEvent} with
 * {@code dead() == false}, dispatched at the head of {@code Player.attack};
 * EntityHurtEvent is not usable here because it reports damage rather than the
 * player's attack.
 *
 * <p>The ogg clips ship with the mod under assets/epsilon/sounds and are played
 * by resource location through {@link SimpleSoundInstance}, matching Epsilon's
 * SoundManager: pitch 1.0, volume clamped to 0..1, random Moan
 * variant, 40 ms UI debounce and tick-based delay. Playback stays on the
 * client main thread and failures are logged instead of being swallowed.
 */
public class EpsilonSoundFX extends Module {

    private static final Logger LOGGER = LogManager.getLogger(EpsilonSoundFX.class);

    public static EpsilonSoundFX INSTANCE;

    private static final String UWU = "UwU";
    private static final String NYA = "Nya";
    private static final String MOAN = "Moan";
    private static final String OFF = "OFF";

    private static final ResourceLocation UWU_SOUND = new ResourceLocation("epsilon", "uwu");
    private static final ResourceLocation NYA_SOUND = new ResourceLocation("epsilon", "nya");
    private static final ResourceLocation[] MOAN_SOUNDS = {
            new ResourceLocation("epsilon", "moan1"),
            new ResourceLocation("epsilon", "moan2"),
            new ResourceLocation("epsilon", "moan3"),
            new ResourceLocation("epsilon", "moan4")
    };

    private static final long UI_DEBOUNCE_MS = 40L;
    private static final long MILLIS_PER_TICK = 50L;
    private static final float PITCH = 1.0f;
    private static final float MIN_PITCH = 0.5f;
    private static final float MAX_PITCH = 2.0f;

    private final NumberSetting volume = new NumberSetting("Volume", 100, 1, 100, 5);
    private final NumberSetting delay = new NumberSetting("Delay", 0, 0, 20, 1);
    private final ModeSetting hitSound = new ModeSetting("Hit Sound", UWU, NYA, MOAN, OFF).withDefault(OFF);

    private final Timer timer = new Timer();
    private final Timer uiDebounce = new Timer();

    public EpsilonSoundFX() {
        super("Sound FX", Category.PLAYER);
        INSTANCE = this;
    }

    @EventTarget
    public void onAttack(EntityRemoveEvent event) {
        if (event.dead() || mc == null || mc.player == null || mc.level == null) {
            return;
        }
        long delayMs = this.delay.getValue().longValue() * MILLIS_PER_TICK;
        if (this.timer.hasPassedOrEqual(delayMs)) {
            playHitSound();
            this.timer.reset();
        }
    }

    private void playHitSound() {
        if (this.hitSound.is(UWU)) {
            playSound(UWU_SOUND);
        } else if (this.hitSound.is(NYA)) {
            playSound(NYA_SOUND);
        } else if (this.hitSound.is(MOAN)) {
            playSound(MOAN_SOUNDS[ThreadLocalRandom.current().nextInt(MOAN_SOUNDS.length)]);
        }
    }

    private void playSound(ResourceLocation sound) {
        if (mc == null || !mc.isSameThread()) {
            return;
        }
        if (!this.uiDebounce.hasPassedOrEqual(UI_DEBOUNCE_MS)) {
            return;
        }
        this.uiDebounce.reset();
        float volumeScale = Mth.clamp(this.volume.getValue().floatValue() / 100.0f, 0.0f, 1.0f);
        float pitch = Mth.clamp(PITCH, MIN_PITCH, MAX_PITCH);
        try {
            mc.getSoundManager().play(new SimpleSoundInstance(
                    sound,
                    SoundSource.MASTER,
                    volumeScale,
                    pitch,
                    SoundInstance.createUnseededRandom(),
                    false,
                    0,
                    SoundInstance.Attenuation.NONE,
                    0.0,
                    0.0,
                    0.0,
                    true));
        } catch (RuntimeException exception) {
            LOGGER.error("Failed to play Epsilon sound {}", sound, exception);
        }
    }
}
