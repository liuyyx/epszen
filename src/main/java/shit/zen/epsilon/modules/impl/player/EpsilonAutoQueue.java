package shit.zen.epsilon.modules.impl.player;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;

/**
 * Port of Epsilon's Auto Queue module.
 *
 * <p>The question/regex bank is the same bundled resource Epsilon uses,
 * {@code assets/epsilon/xinqueue_questions.json}, loaded from the classpath so
 * the module works out of the box. The source exposes only "Queue Mode"; this
 * port deliberately keeps one extra setting, "Queue Rules", because it has a
 * live consumer ({@link #patternFor(String)} overrides the bundled bank) and
 * lets operators update queue answers without a rebuild. It uses the same
 * single-line format ({@code question=>answerRegex;...}); "NONE" leaves the
 * bundled bank active. Each regex needs one capturing group whose first match
 * is the answer to send.</p>
 *
 * <p>OpenZen's {@link ReceivePacketEvent} is already dispatched on the client
 * thread, but the source module's null/thread guards are kept for safety.</p>
 */
public class EpsilonAutoQueue extends Module {
    private static final Logger LOGGER = LogManager.getLogger(EpsilonAutoQueue.class);
    private static final String QUESTIONS_RESOURCE = "assets/epsilon/xinqueue_questions.json";

    private final Map<String, Pattern> questionBank = new LinkedHashMap<>();

    public static EpsilonAutoQueue INSTANCE;

    private final ModeSetting mode = new ModeSetting("Queue Mode", "XIN_2B2T").withDefault("XIN_2B2T");
    private final ModeSetting rules = new ModeSetting("Queue Rules").withDefault("NONE");

    private String parsedRules;
    private final Map<String, Pattern> answerPatterns = new LinkedHashMap<>();

    public EpsilonAutoQueue() {
        super("Auto Queue", Category.PLAYER);
        INSTANCE = this;
        this.questionBank.putAll(loadQuestionBank());
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null || mc.player.connection == null) {
            return;
        }
        if (!mc.isSameThread()) {
            mc.execute(() -> this.handle(event));
            return;
        }
        this.handle(event);
    }

    private void handle(ReceivePacketEvent event) {
        if (!this.mode.is("XIN_2B2T")) {
            return;
        }
        if (!(event.getPacket() instanceof ClientboundSystemChatPacket packet)) {
            return;
        }

        String message = packet.content().getString();
        if (!message.contains("丨")) {
            return;
        }

        String[] parts = message.split("丨");
        if (parts.length != 2) {
            return;
        }

        String question = parts[0].replaceAll("<[^>]*>", "").trim();
        String options = parts[1].trim();

        Pattern pattern = this.patternFor(question);
        if (pattern == null) {
            return;
        }

        Matcher matcher = pattern.matcher(options);
        if (!matcher.find()) {
            return;
        }

        mc.player.connection.sendChat(matcher.group(1));
    }

    private Pattern patternFor(String question) {
        String configured = this.rules.getValue();
        if (!Objects.equals(configured, this.parsedRules)) {
            this.parseRules(configured);
        }
        Pattern pattern = this.answerPatterns.get(question);
        return pattern != null ? pattern : this.questionBank.get(question);
    }

    private static Map<String, Pattern> loadQuestionBank() {
        Map<String, Pattern> bank = new LinkedHashMap<>();
        try (InputStream stream = EpsilonAutoQueue.class.getClassLoader().getResourceAsStream(QUESTIONS_RESOURCE)) {
            if (stream == null) {
                LOGGER.warn("Auto Queue: missing resource {}", QUESTIONS_RESOURCE);
                return bank;
            }
            StringBuilder content = new StringBuilder();
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                char[] buffer = new char[4096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    content.append(buffer, 0, read);
                }
            }
            JsonElement parsed = JsonParser.parseString(content.toString());
            if (!parsed.isJsonObject()) {
                LOGGER.warn("Auto Queue: {} is not a JSON object", QUESTIONS_RESOURCE);
                return bank;
            }
            for (Map.Entry<String, JsonElement> entry : parsed.getAsJsonObject().entrySet()) {
                if (!entry.getValue().isJsonPrimitive()) {
                    continue;
                }
                try {
                    bank.put(entry.getKey(), Pattern.compile(entry.getValue().getAsString()));
                } catch (PatternSyntaxException exception) {
                    LOGGER.warn("Invalid Auto Queue bank regex for '{}': {}", entry.getKey(), exception.getDescription());
                }
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("Failed to load xinqueue questions", exception);
        }
        return bank;
    }

    private void parseRules(String configured) {
        this.parsedRules = configured;
        this.answerPatterns.clear();
        if (configured == null || configured.isEmpty() || configured.equals("NONE")) {
            return;
        }

        for (String entry : configured.split(";")) {
            if (entry.isBlank()) {
                continue;
            }
            String[] pair = entry.split("=>", 2);
            if (pair.length != 2 || pair[0].isBlank() || pair[1].isBlank()) {
                LOGGER.warn("Invalid Auto Queue rule '{}': expected question=>answerRegex", entry);
                continue;
            }
            String question = pair[0].trim();
            Pattern pattern;
            try {
                pattern = Pattern.compile(pair[1].trim());
            } catch (PatternSyntaxException exception) {
                LOGGER.warn("Invalid Auto Queue regex for '{}': {}", question, exception.getDescription());
                continue;
            }
            if (pattern.matcher("").groupCount() < 1) {
                LOGGER.warn("Auto Queue regex for '{}' has no capturing group", question);
                continue;
            }
            this.answerPatterns.put(question, pattern);
        }
    }
}
