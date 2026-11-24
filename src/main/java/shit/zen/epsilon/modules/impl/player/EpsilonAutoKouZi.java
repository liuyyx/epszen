package shit.zen.epsilon.modules.impl.player;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.ChatUtil;

/**
 * 1.20.1 port of Epsilon's Auto KouZi module.
 */
public class EpsilonAutoKouZi extends Module {

    public static EpsilonAutoKouZi INSTANCE;

    private static final String DEFAULT_RESOURCE = "assets/epsilon/kouzi.txt";
    private static final String MESSAGE_PREFIX = "[AutoKouZi] ";

    private static final List<String> TEMPLATES = List.of(
            "我$verb了你的$family",
            "你$family被我$verb了",
            "$adjective的$family",
            "你个$adjective$family",
            "我$verb你$family",
            "$family被我$verb了",
            "你$family真$adjective",
            "$adjective$family被我$verb",
            "我$adjective$family",
            "$family$verb了你"
    );

    private static final List<String> VERBS = List.of(
            "操", "日", "干", "草", "艹", "强奸", "上了", "爆了", "插了", "弄了"
    );

    private static final List<String> FAMILIES = List.of(
            "妈", "母亲", "老母", "妈妈", "妈逼", "母亲逼",
            "爹", "爸", "父亲", "老爹",
            "奶奶", "爷爷", "祖宗",
            "全家", "一家老小"
    );

    private static final List<String> ADJECTIVES = List.of(
            "傻逼", "脑瘫", "废物", "垃圾", "贱货", "婊子",
            "狗", "猪", "畜生", "杂种", "野种",
            "死", "烂", "臭", "脏"
    );

    private final ModeSetting mode = new ModeSetting("Mode", "TXT", "SENTENCE").withDefault("TXT");
    private final NumberSetting delay = new NumberSetting("Delay", 1000, 100, 10000, 100);
    // OpenZen has no text-field setting; a ModeSetting keeps the name/default and persists
    // arbitrary path strings through the config file.
    private final ModeSetting customPath = new ModeSetting("Custom Path", "").withDefault("");

    private final List<String> allSentences = new ArrayList<>();
    private final Set<String> sentSentences = new HashSet<>();
    private final Random random = new Random();
    private long lastSendTime;

    public EpsilonAutoKouZi() {
        super("Auto KouZi", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        loadSentences();
        sentSentences.clear();
        lastSendTime = System.currentTimeMillis();
        sendMessage("已加载 " + allSentences.size() + " 条句子");
    }

    @Override
    public void onDisable() {
        allSentences.clear();
        sentSentences.clear();
        super.onDisable();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null || !canSend()) return;

        if (mode.is("TXT")) {
            sendTxtMode();
        } else {
            sendSentenceMode();
        }

        lastSendTime = System.currentTimeMillis();
    }

    private boolean canSend() {
        return System.currentTimeMillis() - lastSendTime >= delay.getValue().longValue();
    }

    private void sendTxtMode() {
        if (allSentences.isEmpty()) {
            sendMessage("句子列表为空，请检查文件");
            setEnabled(false);
            return;
        }

        List<String> available = new ArrayList<>();
        for (String sentence : allSentences) {
            if (!sentSentences.contains(sentence)) {
                available.add(sentence);
            }
        }

        if (available.isEmpty()) {
            sentSentences.clear();
            sendMessage("所有句子已发送完毕，重新开始");
            available.addAll(allSentences);
        }

        String selected = available.get(random.nextInt(available.size()));
        sentSentences.add(selected);

        sendChatMessage(selected);
    }

    private void sendSentenceMode() {
        if (allSentences.isEmpty()) {
            sendMessage("关键词列表为空，请检查文件");
            setEnabled(false);
            return;
        }

        sendChatMessage(generateSentence());
    }

    private String generateSentence() {
        String template = TEMPLATES.get(random.nextInt(TEMPLATES.size()));
        String verb = VERBS.get(random.nextInt(VERBS.size()));
        String family = FAMILIES.get(random.nextInt(FAMILIES.size()));
        String adjective = ADJECTIVES.get(random.nextInt(ADJECTIVES.size()));

        template = template.replace("$verb", verb);
        template = template.replace("$family", family);
        template = template.replace("$adjective", adjective);

        if (random.nextBoolean() && !allSentences.isEmpty()) {
            String extraWord = allSentences.get(random.nextInt(Math.min(20, allSentences.size())));
            if (extraWord.length() < 20) {
                template = template + "，" + extraWord;
            }
        }

        return template;
    }

    private void loadSentences() {
        allSentences.clear();

        String path = customPath.getValue();
        if (path != null && !path.isEmpty()) {
            loadFromCustomPath(path);
        } else {
            loadFromDefaultPath();
        }
    }

    private void loadFromDefaultPath() {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(DEFAULT_RESOURCE)) {
            if (stream == null) {
                sendMessage("无法找到默认文件");
                return;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && line.length() <= 100) {
                        allSentences.add(line);
                    }
                }
            }
        } catch (IOException exception) {
            sendMessage("加载默认文件失败: " + exception.getMessage());
        }
    }

    private void loadFromCustomPath(String path) {
        try (BufferedReader reader = Files.newBufferedReader(Paths.get(path), StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty() && line.length() <= 100) {
                    allSentences.add(line);
                }
            }
        } catch (IOException | RuntimeException exception) {
            sendMessage("加载自定义文件失败: " + exception.getMessage());
            loadFromDefaultPath();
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
        ChatUtil.print(false, MESSAGE_PREFIX + message);
    }
}
