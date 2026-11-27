package shit.zen.epsilon.util;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Singleton manager for the bundled AI rotation models, ported from Epsilon's
 * {@code com.github.epsilon.utils.ai.AiRotationModelManager}.
 *
 * <p>Models are pure Java (no native dependency) and live at
 * {@code /assets/epsilon/ai/<name>.bin}. They are loaded lazily on first AI use.</p>
 */
public final class AiRotationModelManager {

    public static final AiRotationModelManager INSTANCE = new AiRotationModelManager();

    private static final Logger LOGGER = LogManager.getLogger(AiRotationModelManager.class);
    private static final String[] BUILT_IN_MODELS = {"21kc11kp", "19kc8kp"};
    private static final String RESOURCE_PREFIX = "/assets/epsilon/ai/";

    /** Minimum retry interval after a failed load, so failed loads are not retried each tick. */
    private static final long RETRY_INTERVAL_MS = 5000L;

    private final Map<String, MlpModel> models = new LinkedHashMap<>();
    private volatile boolean loaded = false;
    private volatile String activeName = null;
    private volatile MlpModel activeModel = null;
    private String lastMissingWarned = null;
    private long lastLoadAttempt = 0L;

    private AiRotationModelManager() {
    }

    public boolean isLoaded() {
        return loaded;
    }

    public String getActiveName() {
        return activeName;
    }

    /**
     * Load bundled models; returns {@code true} if at least one is available.
     * Failures keep the manager unloaded for a later retry, with a backoff.
     */
    public synchronized boolean load() {
        if (loaded) return true;

        long now = System.currentTimeMillis();
        if (now - lastLoadAttempt < RETRY_INTERVAL_MS) return false;
        lastLoadAttempt = now;

        for (String name : BUILT_IN_MODELS) {
            MlpModel model = MlpModel.load(RESOURCE_PREFIX + name + ".bin");
            if (model != null) {
                models.put(name, model);
            }
        }
        if (models.isEmpty()) {
            return false;
        }
        loaded = true;
        return true;
    }

    /**
     * Select the active model by name (case-insensitive). Unknown names keep the
     * current selection.
     */
    public synchronized void setActiveModel(String name) {
        if (name == null) return;
        String key = name.toLowerCase(Locale.ROOT);
        MlpModel model = models.get(key);
        if (model == null) {
            if (!key.equals(lastMissingWarned)) {
                lastMissingWarned = key;
                LOGGER.warn("[AI] Requested model '{}' is unavailable; keeping '{}'", key, activeName);
            }
            return;
        }
        lastMissingWarned = null;
        activeName = key;
        activeModel = model;
    }

    /** Ensure models are loaded and return the active one, or {@code null} if none. */
    public synchronized MlpModel ensureReady() {
        if (!loaded) load();
        if (activeModel == null && !models.isEmpty()) {
            Map.Entry<String, MlpModel> first = models.entrySet().iterator().next();
            activeName = first.getKey();
            activeModel = first.getValue();
        }
        return activeModel;
    }

    /**
     * Run one inference on the active model. Returns {@code null} when no model
     * is available or inference fails; callers must fall back to normal aim.
     */
    public float[] predictSafe(float[] input) {
        MlpModel model = ensureReady();
        if (model == null) return null;
        try {
            float[] output = model.predict(input);
            return output != null && output.length >= 2 ? output : null;
        } catch (Throwable error) {
            return null;
        }
    }
}
