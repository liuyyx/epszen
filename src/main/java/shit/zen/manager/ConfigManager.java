package shit.zen.manager;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import shit.zen.ZenClient;
import shit.zen.config.Config;
import shit.zen.config.ModulesConfig;
import shit.zen.config.ValuesConfig;
import shit.zen.epsilon.util.EpsilonFriendManager;

public class ConfigManager {
    public static final Logger LOGGER = LogManager.getLogger("ConfigManager");
    public static final File CONFIG_DIR = new File(ZenClient.configDir, "configs");
    private static final String FRIENDS_FILE_NAME = "friends.json";
    private final List<Config> configs;
    private boolean friendsLoadFailed = false;

    public ConfigManager() {
        this.configs = new ArrayList<>();
        if (!CONFIG_DIR.exists() && CONFIG_DIR.mkdir()) {
            LOGGER.info("Created config directory");
        }
        this.configs.add(new ModulesConfig());
        this.configs.add(new ValuesConfig());
    }

    public void loadAll() {
        for (Config config : this.configs) {
            try {
                File file = config.getFile();
                if (file.exists()) {
                    readConfigFile(config, file);
                }
            } catch (IOException e) {
                LOGGER.error("Failed to load config " + config.getName(), e);
            }
        }
        loadFriends();
    }

    private void readConfigFile(Config config, File file) throws IOException {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(Files.newInputStream(file.toPath()), StandardCharsets.UTF_8))) {
            config.read(reader);
        }
    }

    public void saveAll() {
        for (Config config : this.configs) {
            this.saveConfig(config);
        }
        saveFriends();
        LOGGER.info("Saved all configs");
    }

    private void saveConfig(Config config) {
        try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(Files.newOutputStream(config.getFile().toPath()), StandardCharsets.UTF_8))) {
            config.save(writer);
        } catch (IOException e) {
            LOGGER.error("Failed to save config " + config.getName(), e);
        }
    }

    /** Reads friends.json. A parse failure keeps the in-memory list and blocks write-back this session. */
    private synchronized void loadFriends() {
        Path friendFile = CONFIG_DIR.toPath().resolve(FRIENDS_FILE_NAME);
        if (!Files.exists(friendFile)) {
            EpsilonFriendManager.clear();
            this.friendsLoadFailed = false;
            return;
        }
        List<String> loaded = new ArrayList<>();
        try {
            String json = Files.readString(friendFile, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(json);
            if (parsed == null || !parsed.isJsonArray()) {
                throw new IOException("friends.json does not contain a JSON array");
            }
            for (JsonElement element : parsed.getAsJsonArray()) {
                if (element.isJsonPrimitive()) {
                    String name = element.getAsString();
                    if (name != null && !name.isEmpty()) {
                        loaded.add(name);
                    }
                }
            }
        } catch (Exception e) {
            this.friendsLoadFailed = true;
            LOGGER.error("Failed to read friends file (will not write back this session): {}", friendFile, e);
            return;
        }
        EpsilonFriendManager.clear();
        for (String name : loaded) {
            EpsilonFriendManager.add(name);
        }
        this.friendsLoadFailed = false;
    }

    /** Writes friends.json, unless a previous load failed and the on-disk data must be preserved. */
    private synchronized void saveFriends() {
        if (this.friendsLoadFailed) {
            LOGGER.warn("Friends file failed to load earlier; skipping write-back to avoid overwriting original data");
            return;
        }
        Path friendFile = CONFIG_DIR.toPath().resolve(FRIENDS_FILE_NAME);
        JsonArray array = new JsonArray();
        for (String name : EpsilonFriendManager.names()) {
            array.add(name);
        }
        try {
            Files.createDirectories(friendFile.getParent());
            Files.writeString(friendFile, array.toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (IOException e) {
            LOGGER.error("Failed to save friends file: {}", friendFile, e);
        }
    }
}
