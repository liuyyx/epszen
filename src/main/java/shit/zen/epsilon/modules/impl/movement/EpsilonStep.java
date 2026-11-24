package shit.zen.epsilon.modules.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.phys.AABB;
import shit.zen.ZenClient;
import shit.zen.event.EventTarget;
import shit.zen.event.impl.DisconnectEvent;
import shit.zen.event.impl.MotionEvent;
import shit.zen.event.impl.TickEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;
import shit.zen.settings.impl.ModeSetting;
import shit.zen.settings.impl.NumberSetting;

public class EpsilonStep extends Module {

    public static EpsilonStep INSTANCE;

    private final ModeSetting mode = new ModeSetting("Mode", "Vanilla", "OldNCP", "NCP").withDefault("Vanilla");
    private final NumberSetting height = new NumberSetting("Height", 1.0, 0.0, 5.0, 0.5);
    private final BooleanSetting useTimer = new BooleanSetting("Timer", true,
            () -> mode.is("OldNCP") || mode.is("NCP"));
    private final BooleanSetting fast = new BooleanSetting("Fast", true,
            () -> mode.is("NCP") && useTimer.getValue());
    private final BooleanSetting feetTrapPause = new BooleanSetting("FeetTrap Pause", true);
    private final BooleanSetting inWebPause = new BooleanSetting("In Web Pause", true);
    private final BooleanSetting insideBlockPause = new BooleanSetting("Inside Block Pause", true);
    private final BooleanSetting sneakingPause = new BooleanSetting("Sneaking Pause", true);

    private boolean timer;
    private int packets;
    private float timerFactor;

    public EpsilonStep() {
        super("Step", Category.MOVEMENT);
        INSTANCE = this;
    }

    public String getInfo() {
        return mode.getValue();
    }

    private void resetTimerState() {
        ZenClient.serverTickRate = 1.0f;
        timerFactor = 1.0f;
        timer = false;
        packets = 0;
    }

    @Override
    public void onDisable() {
        resetTimerState();
        if (mc != null && mc.player != null && mc.level != null) {
            setStepHeight(0.6f);
        }
        super.onDisable();
    }

    @EventTarget
    public void onDisconnect(DisconnectEvent event) {
        resetTimerState();
    }

    @EventTarget
    public void onTick(TickEvent event) {
        if (mc.player == null || mc.level == null) {
            resetTimerState();
            return;
        }

        if (timer && packets > 0) {
            ZenClient.serverTickRate = timerFactor;
        }

        if ((sneakingPause.getValue() && mc.player.isCrouching())
                || (insideBlockPause.getValue() && isInBlock())
                || mc.player.isInLava()
                || mc.player.isInWater()
                || (inWebPause.getValue() && isInWeb())
                || !mc.player.onGround()
                || (feetTrapPause.getValue() && isFeetTrapEnabled())) {
            setStepHeight(0.6f);
            return;
        }

        setStepHeight(height.getValue().floatValue());
    }

    @EventTarget
    public void onMotion(MotionEvent event) {
        if (mc.player == null || mc.level == null) {
            resetTimerState();
            return;
        }

        if (event.isPost()) {
            packets--;
            return;
        }

        if (timer && packets <= 0) {
            ZenClient.serverTickRate = 1.0f;
            timerFactor = 1.0f;
            timer = false;
        }

        boolean strict = mode.is("NCP");
        if (!mode.is("OldNCP") && !strict) return;

        double stepHeight = mc.player.getY() - mc.player.yo;
        if (stepHeight <= 0.75 || stepHeight > height.getValue().doubleValue()) return;

        double[] offsets = getOffset(stepHeight);
        if (offsets == null || offsets.length <= 1) return;

        if (useTimer.getValue()) {
            timerFactor = (float) getTimer(stepHeight);
            ZenClient.serverTickRate = timerFactor;
            timer = true;
            packets = 2;
        }

        if (mc.getConnection() == null) return;
        for (double offset : offsets) {
            mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(
                    mc.player.xo, mc.player.yo + offset, mc.player.zo, mc.player.onGround()));
        }
    }

    private double getTimer(double height) {
        if (height > 0.6 && height <= 1) {
            if (!fast.getValue() && mode.is("NCP")) {
                return 1d / 3d;
            }
            return 0.5;
        }
        double[] offsets = getOffset(height);
        if (offsets == null) {
            return 1;
        }
        return 1d / offsets.length;
    }

    private double[] getOffset(double height) {
        boolean strict = mode.is("NCP");
        if (height == 0.75) {
            return strict ? new double[]{0.42, 0.753, 0.75} : new double[]{0.42, 0.753};
        } else if (height == 0.8125) {
            return strict ? new double[]{0.39, 0.7, 0.8125} : new double[]{0.39, 0.7};
        } else if (height == 0.875) {
            return strict ? new double[]{0.39, 0.7, 0.875} : new double[]{0.39, 0.7};
        } else if (height == 1) {
            return strict ? new double[]{0.42, 0.753, 1} : new double[]{0.42, 0.753};
        } else if (height == 1.5) {
            return new double[]{0.42, 0.75, 1.0, 1.16, 1.23, 1.2};
        } else if (height == 2) {
            return new double[]{0.42, 0.78, 0.63, 0.51, 0.9, 1.21, 1.45, 1.43};
        } else if (height == 2.5) {
            return new double[]{0.425, 0.821, 0.699, 0.599, 1.022, 1.372, 1.652, 1.869, 2.019, 1.907};
        }
        return null;
    }

    private void setStepHeight(float v) {
        mc.player.setMaxUpStep(v);
    }

    private boolean isFeetTrapEnabled() {
        if (ZenClient.instance == null || ZenClient.instance.getModuleManager() == null) return false;
        for (Module module : ZenClient.instance.getModuleManager().getModules()) {
            if ("FeetTrap".equalsIgnoreCase(module.getName()) && module.isEnabled()) {
                return true;
            }
        }
        return false;
    }

    private boolean isInWeb() {
        AABB box = mc.player.getBoundingBox().deflate(1.0E-6);
        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY);
        int minZ = Mth.floor(box.minZ);
        int maxX = Mth.floor(box.maxX);
        int maxY = Mth.floor(box.maxY);
        int maxZ = Mth.floor(box.maxZ);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    pos.set(x, y, z);
                    if (mc.level.getBlockState(pos).getBlock() instanceof WebBlock) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isInBlock() {
        AABB box = mc.player.getBoundingBox().deflate(1.0E-6);
        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY);
        int minZ = Mth.floor(box.minZ);
        int maxX = Mth.floor(box.maxX);
        int maxY = Mth.floor(box.maxY);
        int maxZ = Mth.floor(box.maxZ);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    pos.set(x, y, z);
                    if (mc.level.getBlockState(pos).isSolidRender(mc.level, pos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
