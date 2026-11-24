package shit.zen.epsilon.modules.impl.player;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.network.chat.Component;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

/**
 * 1.20.1 port of Epsilon's Auto Ban module.
 */
public class EpsilonAutoBan extends Module {

    public static EpsilonAutoBan INSTANCE;

    private final ModeSetting order = new ModeSetting("Order", "Sequential", "Random").withDefault("Sequential");
    private final NumberSetting delay = new NumberSetting("Delay", 1000, 100, 10000, 100);

    private final List<String> words = new ArrayList<>();
    private final Random random = new Random();

    private int countdownTicks = 0;
    private long lastSendTime = 0L;
    private int currentIndex = 0;

    public EpsilonAutoBan() {
        super("Auto Ban", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        loadWords();
        countdownTicks = 60;
        currentIndex = 0;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        words.clear();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        if (countdownTicks > 0) {
            if (countdownTicks == 60) {
                sendMessage("保护机制: 3秒后开始发送违禁词");
                sendMessage("3");
            } else if (countdownTicks == 40) {
                sendMessage("2");
            } else if (countdownTicks == 20) {
                sendMessage("1");
            }
            countdownTicks--;
            if (countdownTicks == 0) {
                sendMessage("开始发送!");
                lastSendTime = System.currentTimeMillis();
            }
            return;
        }

        if (System.currentTimeMillis() - lastSendTime >= delay.getValue().longValue()) {
            sendNextWord();
            lastSendTime = System.currentTimeMillis();
        }
    }

    private void sendNextWord() {
        if (words.isEmpty()) {
            sendMessage("词库为空，请检查文件");
            setEnabled(false);
            return;
        }

        String word;
        if (order.is("Random")) {
            word = words.get(random.nextInt(words.size()));
        } else {
            if (currentIndex >= words.size()) {
                currentIndex = 0;
            }
            word = words.get(currentIndex);
            currentIndex++;
        }

        sendChatMessage(word);
    }

    private void loadWords() {
        words.clear();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("assets/epsilon/autoban.txt")) {
            if (is == null) {
                sendMessage("无法找到默认词库文件");
                return;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) {
                    words.add(line);
                }
            }
            sendMessage("已加载 " + words.size() + " 个违禁词");
        } catch (Exception e) {
            sendMessage("加载词库失败: " + e.getMessage());
        }
    }

    private void sendChatMessage(String message) {
        if (mc.player != null && !message.isEmpty()) {
            if (message.length() > 256) {
                message = message.substring(0, 256);
            }
            mc.player.connection.sendChat(message);
        }
    }

    private void sendMessage(String message) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("[AutoBan] " + message));
        }
    }
}
