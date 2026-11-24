package shit.zen.epsilon.modules.impl.player;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class EpsilonFakePlayer extends Module {
    public static EpsilonFakePlayer INSTANCE;

    private final ModeSetting name = new ModeSetting("Name", "BC_zxy").withDefault("BC_zxy");
    private final BooleanSetting copyInventory = new BooleanSetting("Copy Inventory", true);
    private final BooleanSetting record = new BooleanSetting("Record", false);
    private final BooleanSetting playback = new BooleanSetting("Playback", false);

    public static RemotePlayer fakePlayer;

    private int movementTick;
    private int deathTime;
    private final List<PlayerState> positions = new ArrayList<>();

    public EpsilonFakePlayer() {
        super("Fake Player", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        super.onEnable();
        if (mc == null || mc.player == null || mc.level == null) {
            toggle();
            return;
        }

        movementTick = 0;
        deathTime = 0;
        if (!record.getValue()) {
            positions.clear();
        }

        ClientLevel level = mc.level;
        String profileName = name.getValue();
        UUID uuid = UUID.nameUUIDFromBytes(("fake-player:" + profileName).getBytes(StandardCharsets.UTF_8));
        fakePlayer = new RemotePlayer(level, new GameProfile(uuid, profileName));
        fakePlayer.setId(-66123666);
        fakePlayer.copyPosition(mc.player);
        fakePlayer.setYRot(mc.player.getYRot());
        fakePlayer.setXRot(mc.player.getXRot());
        fakePlayer.setYHeadRot(mc.player.getYHeadRot());
        fakePlayer.setHealth(mc.player.getHealth());
        fakePlayer.setAbsorptionAmount(mc.player.getAbsorptionAmount());

        if (copyInventory.getValue()) {
            fakePlayer.getInventory().replaceWith(mc.player.getInventory());
        }

        level.addPlayer(fakePlayer.getId(), fakePlayer);
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (mc != null && mc.level != null && fakePlayer != null) {
            mc.level.removeEntity(fakePlayer.getId(), Entity.RemovalReason.DISCARDED);
        }
        fakePlayer = null;
        positions.clear();
        movementTick = 0;
        deathTime = 0;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }

        if (record.getValue()) {
            positions.add(new PlayerState(mc.player.getX(), mc.player.getY(), mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot()));
            return;
        }

        if (fakePlayer != null) {
            if (playback.getValue() && !positions.isEmpty()) {
                if (movementTick >= positions.size()) {
                    movementTick = 0;
                }

                PlayerState state = positions.get(movementTick);
                movementTick++;

                fakePlayer.moveTo(state.x(), state.y(), state.z(), state.yaw(), state.pitch());
                fakePlayer.setYHeadRot(state.yaw());
            } else {
                movementTick = 0;
            }

            if (fakePlayer.isDeadOrDying()) {
                deathTime++;
                if (deathTime > 10) {
                    toggle();
                }
            } else {
                deathTime = 0;
            }
        }
    }

    private record PlayerState(double x, double y, double z, float yaw, float pitch) {
    }
}
