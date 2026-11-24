package shit.zen.epsilon.manager;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import shit.zen.utils.misc.ChatUtil;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;

/**
 * Port of Epsilon's NotificationManager to MC 1.20.1.
 *
 * <p>Producers (including network threads) enqueue entries into concurrent
 * containers; expiration and rendering consumption happen on the client main
 * thread from {@link #update()}, which the HUD calls during rendering.</p>
 */
public final class EpsilonNotificationManager {

    private static final Logger LOGGER = LogManager.getLogger(EpsilonNotificationManager.class);

    public static final EpsilonNotificationManager INSTANCE = new EpsilonNotificationManager();

    private static final int MAX_NOTIFICATIONS = 5;
    private static final long EXIT_ANIMATION_DURATION = 500L;

    private static final ResourceLocation ENABLE_SOUND = new ResourceLocation("epsilon", "enable");
    private static final ResourceLocation DISABLE_SOUND = new ResourceLocation("epsilon", "disable");
    private static final long UI_DEBOUNCE_MS = 40L;
    private static final float UI_VOLUME = 1.0f;
    private static final float UI_PITCH = 1.2f;
    private static final float MIN_PITCH = 0.5f;
    private static final float MAX_PITCH = 2.0f;

    public enum Mode {
        SUCCESS(0xFF21CFB2),
        INFO(0xFFFFFFFF),
        WARNING(0xFFFFCC00),
        ERROR(0xFFEC4330);

        private final int rgb;

        Mode(int rgb) {
            this.rgb = rgb;
        }

        public int rgb() {
            return this.rgb;
        }

        public static Mode fromEnabled(boolean enabled) {
            return enabled ? SUCCESS : ERROR;
        }

        public ChatFormatting chatFormatting() {
            switch (this) {
                case SUCCESS:
                    return ChatFormatting.GREEN;
                case WARNING:
                    return ChatFormatting.YELLOW;
                case ERROR:
                    return ChatFormatting.RED;
                default:
                    return ChatFormatting.WHITE;
            }
        }
    }

    /** A single queued notification; replaceable entries share a stable id. */
    public static final class Entry {
        private final int id;
        private volatile String title;
        private volatile String subTitle;
        private volatile Mode mode;
        private volatile long createTime;
        private final boolean replaceable;
        private volatile boolean skipIntroAnim;
        /** Style-dependent duration read from the HUD element, matching Epsilon's dynamic displayTime. */
        private final Supplier<Integer> displayTimeSupplier;

        private Entry(int id, String title, String subTitle, Mode mode, boolean replaceable,
                      Supplier<Integer> displayTimeSupplier) {
            this.id = id;
            this.title = title;
            this.subTitle = subTitle;
            this.mode = mode;
            this.createTime = System.currentTimeMillis();
            this.replaceable = replaceable;
            this.displayTimeSupplier = displayTimeSupplier;
        }

        public void refresh(String newTitle, String newSubTitle, Mode newMode) {
            this.title = newTitle;
            this.subTitle = newSubTitle;
            this.mode = newMode;
            this.createTime = System.currentTimeMillis();
            this.skipIntroAnim = true;
        }

        public boolean isExpired() {
            return getElapsedTime() > (long) getDisplayTime() + EXIT_ANIMATION_DURATION;
        }

        public boolean isExiting() {
            return getExitTime() >= 0L;
        }

        public long getExitTime() {
            return getElapsedTime() - getDisplayTime();
        }

        public String getTitle() {
            return this.title == null ? "" : this.title;
        }

        public String getSubTitle() {
            return this.subTitle == null ? "" : this.subTitle;
        }

        public Mode getMode() {
            return this.mode;
        }

        public int getId() {
            return this.id;
        }

        public boolean isReplaceable() {
            return this.replaceable;
        }

        public long getCreateTime() {
            return this.createTime;
        }

        public long getElapsedTime() {
            return System.currentTimeMillis() - this.createTime;
        }

        public int getDisplayTime() {
            return this.displayTimeSupplier.get();
        }

        public boolean shouldSkipIntroAnim() {
            return this.skipIntroAnim;
        }

        @Override
        public int hashCode() {
            return this.replaceable ? this.id : System.identityHashCode(this);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (obj == null || getClass() != obj.getClass()) return false;
            Entry that = (Entry) obj;
            return this.replaceable && that.replaceable && this.id == that.id;
        }
    }

    private final Queue<Entry> notifications = new ConcurrentLinkedQueue<>();
    private final Map<Integer, Entry> hashCodeMap = new ConcurrentHashMap<>();
    private volatile Supplier<Integer> displayTimeSupplier = () -> 2000;
    private boolean chatMirror = true;
    private long lastToggleSoundMs;

    private EpsilonNotificationManager() {
    }

    /** Display time is style-dependent, so the HUD element supplies it. */
    public void setDisplayTimeSupplier(Supplier<Integer> supplier) {
        this.displayTimeSupplier = supplier;
    }

    public boolean isChatMirror() {
        return this.chatMirror;
    }

    public void setChatMirror(boolean chatMirror) {
        this.chatMirror = chatMirror;
    }

    public void success(String title, String subTitle) {
        notify(title, subTitle, Mode.SUCCESS);
    }

    public void success(String title, String subTitle, int hash) {
        notifyReplaceable(hash, title, subTitle, Mode.SUCCESS);
        sendChatMessage(message(title, subTitle, Mode.SUCCESS));
    }

    public void info(String title, String subTitle) {
        notify(title, subTitle, Mode.INFO);
    }

    public void info(String title, String subTitle, int hash) {
        notifyReplaceable(hash, title, subTitle, Mode.INFO);
        sendChatMessage(message(title, subTitle, Mode.INFO));
    }

    public void warning(String title, String subTitle) {
        notify(title, subTitle, Mode.WARNING);
    }

    public void warning(String title, String subTitle, int hash) {
        notifyReplaceable(hash, title, subTitle, Mode.WARNING);
        sendChatMessage(message(title, subTitle, Mode.WARNING));
    }

    public void error(String title, String subTitle) {
        notify(title, subTitle, Mode.ERROR);
    }

    public void error(String title, String subTitle, int hash) {
        notifyReplaceable(hash, title, subTitle, Mode.ERROR);
        sendChatMessage(message(title, subTitle, Mode.ERROR));
    }

    /** HUD-only notification; no chat message is produced. */
    public void notifyHud(String title, String subTitle, Mode mode, int hash) {
        notifyReplaceable(hash, title, subTitle, mode);
    }

    /** Creates a non-enqueued notification used by the HUD editor preview. */
    public static Entry preview(String title, String subTitle, Mode mode) {
        Entry entry = new Entry(0, title, subTitle, mode, false, () -> Integer.MAX_VALUE);
        entry.skipIntroAnim = true;
        return entry;
    }

    /** Called by keybinds and ClickGUI toggles so the enable/disable sound and toast fire. */
    public static void moduleToggled(shit.zen.modules.Module module) {
        if (module == null || module instanceof shit.zen.hud.HudElement) {
            return;
        }
        if (INSTANCE != null) {
            INSTANCE.moduleState(module.getName(), module.getName().hashCode(), module.isEnabled());
        }
    }

    public void moduleState(String moduleName, int hash, boolean enabled) {
        String state = enabled ? "Enabled" : "Disabled";
        notifyReplaceable(hash, moduleName, state, Mode.fromEnabled(enabled));
        sendChatMessage(Component.literal(moduleName)
                .append(" ")
                .append(Component.literal("State:"))
                .append(" ")
                .append(Component.literal(state).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
        playToggleSound(enabled);
    }

    /** Called on the client main thread from the HUD's render pass. */
    public void update() {
        List<Entry> expired = new ArrayList<>();
        for (Entry notification : notifications) {
            if (notification.isExpired()) expired.add(notification);
        }
        for (Entry notification : expired) {
            notifications.remove(notification);
            unregister(notification);
        }
    }

    /** Returns an immutable-in-order snapshot; the caller must not mutate the queue. */
    public Queue<Entry> getNotifications() {
        return new ArrayDeque<>(notifications);
    }

    public boolean isEmpty() {
        return notifications.isEmpty();
    }

    public synchronized void clearAll() {
        notifications.clear();
        hashCodeMap.clear();
    }

    private void notify(String title, String subTitle, Mode mode) {
        enqueue(new Entry(0, title, subTitle, mode, false, this.displayTimeSupplier));
        sendChatMessage(message(title, subTitle, mode));
    }

    private synchronized void notifyReplaceable(int hash, String title, String subTitle, Mode mode) {
        Entry existing = hashCodeMap.get(hash);
        if (existing != null) {
            if (!existing.isExiting()) {
                existing.refresh(title, subTitle, mode);
                return;
            }
            notifications.remove(existing);
        }
        Entry notification = new Entry(hash, title, subTitle, mode, true, this.displayTimeSupplier);
        enqueue(notification);
        hashCodeMap.put(hash, notification);
    }

    private synchronized void enqueue(Entry notification) {
        if (notifications.size() >= MAX_NOTIFICATIONS) {
            unregister(notifications.poll());
        }
        notifications.add(notification);
    }

    private void unregister(Entry notification) {
        if (notification != null && notification.isReplaceable()) {
            hashCodeMap.remove(notification.getId(), notification);
        }
    }

    private void playToggleSound(boolean enabled) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || !mc.isSameThread()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastToggleSoundMs < UI_DEBOUNCE_MS) {
            return;
        }
        this.lastToggleSoundMs = now;
        ResourceLocation sound = enabled ? ENABLE_SOUND : DISABLE_SOUND;
        try {
            mc.getSoundManager().play(new SimpleSoundInstance(
                    sound,
                    SoundSource.MASTER,
                    Mth.clamp(UI_VOLUME, 0.0f, 1.0f),
                    Mth.clamp(UI_PITCH, MIN_PITCH, MAX_PITCH),
                    SoundInstance.createUnseededRandom(),
                    false,
                    0,
                    SoundInstance.Attenuation.NONE,
                    0.0,
                    0.0,
                    0.0,
                    true));
        } catch (RuntimeException exception) {
            LOGGER.error("Failed to play Epsilon toggle sound {}", sound, exception);
        }
    }

    private static Component message(String title, String subTitle, Mode mode) {
        return Component.literal(title == null ? "" : title)
                .append(" ")
                .append(Component.literal(subTitle == null ? "" : subTitle).withStyle(mode.chatFormatting()));
    }

    private void sendChatMessage(Component message) {
        if (this.chatMirror) {
            ChatUtil.addMessage(message);
        }
    }
}
