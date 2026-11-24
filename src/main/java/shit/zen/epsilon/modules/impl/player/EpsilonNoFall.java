package shit.zen.epsilon.modules.impl.player;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import shit.zen.epsilon.manager.EpsilonNotificationManager;
import shit.zen.epsilon.manager.SkipTickUtility;
import shit.zen.epsilon.modules.impl.movement.EpsilonNoSlowdown;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;
import shit.zen.utils.misc.PacketUtil;

public class EpsilonNoFall extends Module {
    public static EpsilonNoFall INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode", "GroundSpoof", "GrimJump").withDefault("GroundSpoof");
    private final NumberSetting fallDistance = new NumberSetting("Fall Distance", 3.0, 3.0, 15.0, 0.1);

    private boolean jump;
    private double lastFallDistance;
    private boolean sneakOverridden;
    private boolean jumpOverridden;

    public EpsilonNoFall() {
        super("No Fall", Category.PLAYER);
        INSTANCE = this;
    }

    @Override
    public void onEnable() {
        this.lastFallDistance = 0.0;
        this.jump = false;
        this.sneakOverridden = false;
        this.jumpOverridden = false;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        this.lastFallDistance = 0.0;
        this.jump = false;
        this.restoreKeys();
        super.onDisable();
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc == null || mc.player == null || mc.level == null || !event.isPost()) {
            return;
        }
        double threshold = this.fallDistance.getValue().doubleValue();

        if (this.mode.is("GroundSpoof")) {
            if (mc.player.fallDistance > threshold) {
                event.setOnGround(true);
            }
            return;
        }

        double oldFallDistance = mc.player.fallDistance;
        if (this.lastFallDistance >= threshold) {
            EpsilonNoSlowdown noSlowdown = EpsilonNoSlowdown.INSTANCE;
            if (noSlowdown != null && noSlowdown.isWorking()) {
                EpsilonNotificationManager.INSTANCE.warning(noSlowdown.getName(),
                        "No Slowdown disabled while falling");
                noSlowdown.stop();
            }

            if (event.isOnGround()) {
                event.setOnGround(false);
                PacketUtil.sendQueued(new ServerboundMovePlayerPacket.StatusOnly(true));
                SkipTickUtility.addSkipTicks(1);
                this.jump = true;
            }
        }
        this.lastFallDistance = oldFallDistance;
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        if (!this.mode.is("GrimJump")) {
            // Switching away from GrimJump must not carry its pending jump/fall sample over.
            this.jump = false;
            this.lastFallDistance = 0.0;
            this.restoreKeys();
            return;
        }
        double threshold = this.fallDistance.getValue().doubleValue();
        if (this.lastFallDistance >= threshold && mc.player.onGround()) {
            mc.options.keyShift.setDown(false);
            this.sneakOverridden = true;
        } else {
            this.restoreSneak();
        }
        if (this.jump) {
            mc.options.keyJump.setDown(true);
            this.jump = false;
            this.jumpOverridden = true;
        } else {
            this.restoreJump();
        }
    }

    private void restoreKeys() {
        this.restoreSneak();
        this.restoreJump();
    }

    private void restoreSneak() {
        if (!this.sneakOverridden || mc == null || mc.getWindow() == null) {
            return;
        }
        mc.options.keyShift.setDown(InputConstants.isKeyDown(mc.getWindow().getWindow(), mc.options.keyShift.getKey().getValue()));
        this.sneakOverridden = false;
    }

    private void restoreJump() {
        if (!this.jumpOverridden || mc == null || mc.getWindow() == null) {
            return;
        }
        mc.options.keyJump.setDown(InputConstants.isKeyDown(mc.getWindow().getWindow(), mc.options.keyJump.getKey().getValue()));
        this.jumpOverridden = false;
    }
}
