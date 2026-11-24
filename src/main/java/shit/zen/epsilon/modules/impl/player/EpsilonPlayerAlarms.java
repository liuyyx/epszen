package shit.zen.epsilon.modules.impl.player;

import com.mojang.authlib.GameProfile;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.manager.EpsilonNotificationManager.Mode;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.settings.impl.StringListSetting;
import shit.zen.utils.misc.ChatUtil;

/**
 * 1.20.1 port of Epsilon's Player Alarms module.
 *
 * <p>Epsilon's translation components are replaced by the English default
 * strings from its en_us locale; its notification manager is replaced by the
 * project's {@link EpsilonNotificationManager}. The name filter and sound lists
 * use {@link StringListSetting}, storing sounds as registry-key strings so the
 * click GUI can render and edit them.
 */
public class EpsilonPlayerAlarms extends Module {

    public static EpsilonPlayerAlarms INSTANCE;
    private static final Logger LOGGER = LogManager.getLogger(EpsilonPlayerAlarms.class);

    private static final String JOIN_ALERT_TEXT = "{name}{gamemode} joined the server!";
    private static final String LEAVE_ALERT_TEXT = "{name} left the server!";
    private static final String ENTER_RD_ALERT_TEXT = "{name}{gamemode} entered render distance!";
    private static final String LEAVE_RD_ALERT_TEXT = "{name}{gamemode} left render distance!";
    private static final String GAMEMODE_ALERT_TEXT = "{name} changed gamemode: {old_gamemode} -> {new_gamemode}";
    private static final String GAMEMODE_SURVIVAL = "[Survival]";
    private static final String GAMEMODE_CREATIVE = "[Creative]";
    private static final String GAMEMODE_ADVENTURE = "[Adventure]";
    private static final String GAMEMODE_SPECTATOR = "[Spectator]";
    private static final String UNKNOWN_GAMEMODE = "[Unknown]";

    // General
    private final ModeSetting alertMode = new ModeSetting("Alert Mode", "Chat", "Notification", "Both").withDefault("Chat");
    private final BooleanSetting showGamemodeInChat = new BooleanSetting("Show Gamemode In Chat", false);
    private final StringListSetting names = new StringListSetting("Names",
            List.of("ssy_", "e_2", "山水圆"));

    // Join Settings
    private final NumberSetting joinRings = new NumberSetting("Join Rings", 5, 1, 10, 1);
    private final NumberSetting joinRingDelay = new NumberSetting("Join Ring Delay", 20, 1, 100, 1);
    private final NumberSetting joinVolume = new NumberSetting("Join Volume", 1.0, 0.0, 1.0, 0.05);
    private final NumberSetting joinPitch = new NumberSetting("Join Pitch", 1.0, 0.5, 2.0, 0.05);
    private final StringListSetting joinSound = new StringListSetting("Join Sound", List.of(soundKey(SoundEvents.BELL_BLOCK)));
    private final BooleanSetting joinChatMessage = new BooleanSetting("Join Chat Message", true);

    // Leave Settings
    private final NumberSetting leaveRings = new NumberSetting("Leave Rings", 3, 1, 10, 1);
    private final NumberSetting leaveRingDelay = new NumberSetting("Leave Ring Delay", 20, 1, 100, 1);
    private final NumberSetting leaveVolume = new NumberSetting("Leave Volume", 1.0, 0.0, 1.0, 0.05);
    private final NumberSetting leavePitch = new NumberSetting("Leave Pitch", 1.0, 0.5, 2.0, 0.05);
    private final StringListSetting leaveSound = new StringListSetting("Leave Sound", List.of(soundKey(SoundEvents.ANVIL_LAND)));
    private final BooleanSetting leaveChatMessage = new BooleanSetting("Leave Chat Message", true);

    // Enter RD Settings
    private final NumberSetting enterRDRings = new NumberSetting("Enter Render Distance Rings", 2, 1, 10, 1);
    private final NumberSetting enterRDRingDelay = new NumberSetting("Enter Render Distance Ring Delay", 20, 1, 100, 1);
    private final NumberSetting enterRDVolume = new NumberSetting("Enter Render Distance Volume", 1.0, 0.0, 1.0, 0.05);
    private final NumberSetting enterRDPitch = new NumberSetting("Enter Render Distance Pitch", 1.0, 0.5, 2.0, 0.05);
    private final StringListSetting enterRDSound = new StringListSetting("Enter Render Distance Sound",
            List.of(soundKey(SoundEvents.ANVIL_DESTROY)));
    private final BooleanSetting enterRDChatMessage = new BooleanSetting("Enter Render Distance Chat Message", true);

    // Leave RD Settings
    private final NumberSetting leaveRDRings = new NumberSetting("Leave Render Distance Rings", 2, 1, 10, 1);
    private final NumberSetting leaveRDRingDelay = new NumberSetting("Leave Render Distance Ring Delay", 20, 1, 100, 1);
    private final NumberSetting leaveRDVolume = new NumberSetting("Leave Render Distance Volume", 1.0, 0.0, 1.0, 0.05);
    private final NumberSetting leaveRDPitch = new NumberSetting("Leave Render Distance Pitch", 1.0, 0.5, 2.0, 0.05);
    private final StringListSetting leaveRDSound = new StringListSetting("Leave Render Distance Sound",
            List.of(soundKey(SoundEvents.BELL_BLOCK)));
    private final BooleanSetting leaveRDChatMessage = new BooleanSetting("Leave Render Distance Chat Message", true);

    // Gamemode Change Settings
    private final NumberSetting gamemodeRings = new NumberSetting("Gamemode Rings", 3, 1, 10, 1);
    private final NumberSetting gamemodeRingDelay = new NumberSetting("Gamemode Ring Delay", 20, 1, 100, 1);
    private final NumberSetting gamemodeVolume = new NumberSetting("Gamemode Volume", 1.0, 0.0, 1.0, 0.05);
    private final NumberSetting gamemodePitch = new NumberSetting("Gamemode Pitch", 1.0, 0.5, 2.0, 0.05);
    private final StringListSetting gamemodeSound = new StringListSetting("Gamemode Sound",
            List.of(soundKey(SoundEvents.ARROW_HIT_PLAYER)));
    private final BooleanSetting gamemodeChatMessage = new BooleanSetting("Gamemode Chat Message", true);

    private final Set<UUID> playersInRender = new HashSet<>();
    private final Map<UUID, GameType> gamemodeCache = new HashMap<>();
    private final Set<UUID> alarmedJoinPlayers = new HashSet<>();
    private Object lastConnection = null;
    private Object lastLevel = null;

    private static class RingState {
        int ticks;
        int ringsLeft;
        boolean active;
    }

    private final RingState joinRing = new RingState();
    private final RingState leaveRing = new RingState();
    private final RingState enterRDRing = new RingState();
    private final RingState leaveRDRing = new RingState();
    private final RingState gamemodeRing = new RingState();

    public EpsilonPlayerAlarms() {
        super("Player Alarms", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        playersInRender.clear();
        gamemodeCache.clear();
        alarmedJoinPlayers.clear();
        lastConnection = null;
        lastLevel = null;
        resetRingState(joinRing);
        resetRingState(leaveRing);
        resetRingState(enterRDRing);
        resetRingState(leaveRDRing);
        resetRingState(gamemodeRing);
    }

    private void resetRingState(RingState rs) {
        rs.ticks = 0;
        rs.ringsLeft = 0;
        rs.active = false;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        // Handle all rings
        handleRing(joinRing, () -> playSound(joinVolume.getValue().doubleValue(),
                joinPitch.getValue().doubleValue(), joinSound.getValue()));
        handleRing(leaveRing, () -> playSound(leaveVolume.getValue().doubleValue(),
                leavePitch.getValue().doubleValue(), leaveSound.getValue()));
        handleRing(enterRDRing, () -> playSound(enterRDVolume.getValue().doubleValue(),
                enterRDPitch.getValue().doubleValue(), enterRDSound.getValue()));
        handleRing(leaveRDRing, () -> playSound(leaveRDVolume.getValue().doubleValue(),
                leaveRDPitch.getValue().doubleValue(), leaveRDSound.getValue()));
        handleRing(gamemodeRing, () -> playSound(gamemodeVolume.getValue().doubleValue(),
                gamemodePitch.getValue().doubleValue(), gamemodeSound.getValue()));

        // Detect world/server changes and re-scan online target players
        Object currentConnection = mc.getConnection();
        Object currentLevel = mc.level;
        boolean reconnected = currentConnection != null && currentConnection != lastConnection;
        boolean worldChanged = currentLevel != null && currentLevel != lastLevel;
        if (currentConnection == null) {
            lastConnection = null;
            lastLevel = null;
        } else if (reconnected || worldChanged) {
            if (reconnected) lastConnection = currentConnection;
            if (worldChanged) lastLevel = currentLevel;
            alarmedJoinPlayers.clear();
            for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
                GameProfile profile = info.getProfile();
                if (profile == null) {
                    continue;
                }
                UUID id = profile.getId();
                String playerName = profile.getName();
                if (shouldAlarm(playerName)) {
                    startRing(joinRing, joinRings.getValue().intValue(), joinRingDelay.getValue().intValue());
                    sendAlert(joinChatMessage.getValue(), JOIN_ALERT_TEXT, playerName, id, ChatFormatting.RED);
                    alarmedJoinPlayers.add(id);
                }
            }
        }

        // Render distance detection
        Set<UUID> currentInRender = new HashSet<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof Player && entity != mc.player) {
                currentInRender.add(entity.getUUID());
            }
        }

        // Enter RD
        for (UUID id : currentInRender) {
            if (!playersInRender.contains(id)) {
                String playerName = getPlayerName(id);
                if (playerName != null && shouldAlarm(playerName)) {
                    startRing(enterRDRing, enterRDRings.getValue().intValue(),
                            enterRDRingDelay.getValue().intValue());
                    sendAlert(enterRDChatMessage.getValue(), ENTER_RD_ALERT_TEXT, playerName, id,
                            ChatFormatting.DARK_RED);
                }
            }
        }

        // Leave RD
        for (UUID id : playersInRender) {
            if (!currentInRender.contains(id)) {
                String playerName = getPlayerName(id);
                if (playerName != null && shouldAlarm(playerName)) {
                    startRing(leaveRDRing, leaveRDRings.getValue().intValue(),
                            leaveRDRingDelay.getValue().intValue());
                    sendAlert(leaveRDChatMessage.getValue(), LEAVE_RD_ALERT_TEXT, playerName, id,
                            ChatFormatting.DARK_GREEN);
                }
            }
        }

        playersInRender.clear();
        playersInRender.addAll(currentInRender);
    }

    @EventTarget
    public void onReceivePacket(ReceivePacketEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        // OpenZen dispatches this event on the client thread, but keep the source
        // module's thread guard for any other dispatcher.
        if (!mc.isSameThread()) {
            mc.execute(() -> this.handlePacket(event.getPacket()));
            return;
        }
        this.handlePacket(event.getPacket());
    }

    private void handlePacket(Packet<?> packet) {
        if (mc.player == null || mc.level == null) {
            return;
        }

        // Player Join / Gamemode Change
        if (packet instanceof ClientboundPlayerInfoUpdatePacket update) {
            if (update.actions().contains(Action.ADD_PLAYER)) {
                for (Entry entry : update.entries()) {
                    String playerName = entry.profile().getName();
                    gamemodeCache.put(entry.profileId(), entry.gameMode());
                    if (!alarmedJoinPlayers.contains(entry.profileId()) && shouldAlarm(playerName)) {
                        startRing(joinRing, joinRings.getValue().intValue(), joinRingDelay.getValue().intValue());
                        sendAlert(joinChatMessage.getValue(), JOIN_ALERT_TEXT, playerName, entry.profileId(),
                                ChatFormatting.RED);
                        alarmedJoinPlayers.add(entry.profileId());
                    }
                }
            }

            if (update.actions().contains(Action.UPDATE_GAME_MODE)) {
                for (Entry entry : update.entries()) {
                    UUID id = entry.profileId();
                    GameType newMode = entry.gameMode();

                    ClientPacketListener connection = mc.getConnection();
                    if (connection == null) {
                        continue;
                    }
                    PlayerInfo playerInfo = connection.getPlayerInfo(id);
                    if (playerInfo == null) {
                        continue;
                    }

                    GameType oldMode = playerInfo.getGameMode();
                    if (oldMode != newMode) {
                        String playerName = getPlayerName(id);
                        if (playerName != null && shouldAlarm(playerName)) {
                            startRing(gamemodeRing, gamemodeRings.getValue().intValue(),
                                    gamemodeRingDelay.getValue().intValue());
                            if (gamemodeChatMessage.getValue()) {
                                String msg = GAMEMODE_ALERT_TEXT
                                        .replace("{name}", playerName)
                                        .replace("{old_gamemode}", translateGamemode(oldMode))
                                        .replace("{new_gamemode}", translateGamemode(newMode));
                                if (alertMode.is("Chat") || alertMode.is("Both")) {
                                    ChatUtil.addMessage(Component.literal(msg).withStyle(ChatFormatting.YELLOW));
                                }
                                if (alertMode.is("Notification") || alertMode.is("Both")) {
                                    int hash = Objects.hash(playerName, "gamemode");
                                    EpsilonNotificationManager.INSTANCE.notifyHud(msg, "", Mode.INFO, hash);
                                }
                            }
                        }
                    }
                }
            }
        }

        // Player Leave
        if (packet instanceof ClientboundPlayerInfoRemovePacket removePacket) {
            for (UUID id : removePacket.profileIds()) {
                String playerName = getPlayerName(id);
                if (playerName == null) playerName = id.toString();
                if (shouldAlarm(playerName)) {
                    startRing(leaveRing, leaveRings.getValue().intValue(), leaveRingDelay.getValue().intValue());
                    sendAlert(leaveChatMessage.getValue(), LEAVE_ALERT_TEXT, playerName, id, ChatFormatting.GREEN);
                }
                gamemodeCache.remove(id);
                playersInRender.remove(id);
                alarmedJoinPlayers.remove(id);
            }
        }
    }

    private boolean shouldAlarm(String playerName) {
        if (playerName == null) {
            return false;
        }
        List<String> nameList = names.getValue();
        if (nameList.isEmpty()) {
            return false;
        }
        for (String name : nameList) {
            if (name.equalsIgnoreCase(playerName)) {
                return true;
            }
        }
        return false;
    }

    private void startRing(RingState rs, int rings, int delay) {
        rs.ringsLeft = rings;
        rs.ticks = 0;
        rs.active = true;
    }

    private void handleRing(RingState rs, Runnable play) {
        if (!rs.active || rs.ringsLeft <= 0) {
            rs.active = false;
            return;
        }
        if (rs.ticks <= 0) {
            play.run();
            rs.ticks = (rs.ringsLeft == 1) ? 0 : getRingDelay(rs);
            rs.ringsLeft--;
            if (rs.ringsLeft <= 0) rs.active = false;
        } else {
            rs.ticks--;
        }
    }

    private int getRingDelay(RingState rs) {
        if (rs == joinRing) return joinRingDelay.getValue().intValue();
        if (rs == leaveRing) return leaveRingDelay.getValue().intValue();
        if (rs == enterRDRing) return enterRDRingDelay.getValue().intValue();
        if (rs == leaveRDRing) return leaveRDRingDelay.getValue().intValue();
        if (rs == gamemodeRing) return gamemodeRingDelay.getValue().intValue();
        return 20;
    }

    private void sendAlert(boolean enabled, String template, String playerName, UUID playerId,
                           ChatFormatting color) {
        if (!enabled) {
            return;
        }
        String msg = template.replace("{name}", playerName);
        if (showGamemodeInChat.getValue() && playerId != null) {
            msg = msg.replace("{gamemode}", getGamemodeName(playerId));
        } else {
            msg = msg.replace("{gamemode}", "");
        }
        msg = msg.replace("{old_gamemode}", "").replace("{new_gamemode}", "").trim();

        if (alertMode.is("Chat") || alertMode.is("Both")) {
            ChatUtil.addMessage(Component.literal(msg).withStyle(color));
        }
        if ((alertMode.is("Notification") || alertMode.is("Both")) && playerId != null) {
            int hash = Objects.hash(playerName, template);
            Mode mode = color == ChatFormatting.RED || color == ChatFormatting.DARK_RED
                    ? Mode.ERROR : Mode.SUCCESS;
            EpsilonNotificationManager.INSTANCE.notifyHud(msg, "", mode, hash);
        }
    }

    private static String soundKey(SoundEvent sound) {
        ResourceLocation key = BuiltInRegistries.SOUND_EVENT.getKey(sound);
        return key == null ? "" : key.toString();
    }

    private void playSound(double vol, double pitch, List<String> sounds) {
        if (mc == null || mc.player == null || mc.level == null || sounds.isEmpty()) {
            return;
        }
        ResourceLocation key = ResourceLocation.tryParse(sounds.get(0));
        SoundEvent sound = key == null ? null : BuiltInRegistries.SOUND_EVENT.get(key);
        if (sound == null) {
            LOGGER.warn("Unknown sound '{}' in Player Alarms", sounds.get(0));
            return;
        }
        mc.level.playLocalSound(mc.player.blockPosition(), sound, SoundSource.PLAYERS,
                (float) vol, (float) pitch, false);
    }

    private String getPlayerName(UUID id) {
        if (mc == null || mc.level == null) {
            return null;
        }
        Player player = mc.level.getPlayerByUUID(id);
        if (player != null) {
            GameProfile profile = player.getGameProfile();
            if (profile != null) {
                return profile.getName();
            }
        }
        ClientPacketListener connection = mc.getConnection();
        if (connection != null) {
            PlayerInfo entry = connection.getPlayerInfo(id);
            if (entry != null && entry.getProfile() != null) {
                return entry.getProfile().getName();
            }
        }
        return null;
    }

    private String getGamemodeName(UUID id) {
        GameType mode = gamemodeCache.get(id);
        if (mode != null) {
            return translateGamemode(mode);
        }
        ClientPacketListener connection = mc == null ? null : mc.getConnection();
        if (connection != null) {
            PlayerInfo info = connection.getPlayerInfo(id);
            if (info != null) {
                mode = info.getGameMode();
                if (mode != null) {
                    return translateGamemode(mode);
                }
            }
        }
        return UNKNOWN_GAMEMODE;
    }

    private static String translateGamemode(GameType gameType) {
        if (gameType == GameType.SURVIVAL) return GAMEMODE_SURVIVAL;
        if (gameType == GameType.CREATIVE) return GAMEMODE_CREATIVE;
        if (gameType == GameType.ADVENTURE) return GAMEMODE_ADVENTURE;
        if (gameType == GameType.SPECTATOR) return GAMEMODE_SPECTATOR;
        return gameType.getName();
    }

}
