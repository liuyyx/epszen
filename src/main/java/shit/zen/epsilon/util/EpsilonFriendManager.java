package shit.zen.epsilon.util;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import net.minecraft.world.entity.player.Player;

/**
 * Epsilon's friend list has no counterpart in OpenZen. This adapter stores the
 * same in-memory names; {@code EpsilonNameTags} owns the chat command that
 * populates it.
 */
public final class EpsilonFriendManager {

    private static final Set<String> FRIENDS = new CopyOnWriteArraySet<>();

    private EpsilonFriendManager() {
    }

    public static boolean isFriend(Player player) {
        return player != null && isFriend(player.getGameProfile().getName());
    }

    public static boolean isFriend(String name) {
        return name != null && FRIENDS.contains(name);
    }

    public static void add(String name) {
        if (name != null && !name.isEmpty()) {
            FRIENDS.add(name);
        }
    }

    public static void remove(String name) {
        if (name != null) {
            FRIENDS.remove(name);
        }
    }

    public static void clear() {
        FRIENDS.clear();
    }

    public static List<String> names() {
        return List.copyOf(FRIENDS);
    }
}
