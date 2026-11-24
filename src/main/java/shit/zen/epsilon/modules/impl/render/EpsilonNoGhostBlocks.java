package shit.zen.epsilon.modules.impl.render;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.level.block.state.BlockState;

import shit.zen.event.EventTarget;
import shit.zen.event.impl.GameTickEvent;
import shit.zen.event.impl.PacketEvent;
import shit.zen.event.impl.ReceivePacketEvent;
import shit.zen.modules.Category;
import shit.zen.modules.Module;
import shit.zen.settings.impl.BooleanSetting;

/**
 * Port of Epsilon's No Ghost Blocks module.
 *
 * <p>Epsilon cancelled {@code DestroyBlockEvent}, which its mixin posted at the HEAD of
 * {@code MultiPlayerGameMode.destroyBlock}: the local prediction was suppressed while
 * {@code playerWillDestroy} still produced the break effects, and the authoritative
 * {@link ClientboundBlockUpdatePacket} from the server performed the real removal.
 * OpenZen has no {@code MultiPlayerGameMode} patch and no destroy-block event, so the
 * equivalent here snapshots the block state when the client announces a break with
 * {@link ServerboundPlayerActionPacket.Action#START_DESTROY_BLOCK} and rolls the local
 * prediction back on the next tick until the server sends its block update. Vanilla
 * already emits the break effects while removing the block, so they are not replayed.</p>
 *
 * <p>The source's placing side lived entirely in a {@code BlockItem.placeBlock} mixin
 * that queried the public {@link #placing} setting. That injection point does not exist
 * in OpenZen and this port may not add patches, so the setting is kept verbatim for
 * integrations but no placement prediction is suppressed here.</p>
 */
public class EpsilonNoGhostBlocks extends Module {

    public static EpsilonNoGhostBlocks INSTANCE;

    private final BooleanSetting breaking = new BooleanSetting("Breaking", true);
    public final BooleanSetting placing = new BooleanSetting("Placing", true);

    /**
     * Safety net: a server that never acknowledges a break must not leave this
     * position guarded forever.
     */
    private static final int PENDING_TIMEOUT_TICKS = 40;

    private final Map<BlockPos, PendingBreak> pendingBreaks = new ConcurrentHashMap<>();

    private static final class PendingBreak {
        private final BlockState state;
        private final long expiresAtTick;

        private PendingBreak(BlockState state, long expiresAtTick) {
            this.state = state;
            this.expiresAtTick = expiresAtTick;
        }
    }

    public EpsilonNoGhostBlocks() {
        super("No Ghost Blocks", Category.RENDER);
        INSTANCE = this;
    }

    @Override
    public void onDisable() {
        this.pendingBreaks.clear();
        super.onDisable();
    }

    @EventTarget
    public void onPacketSend(PacketEvent event) {
        if (event.isIncoming() || !active() || mc.level == null || mc.player == null) {
            return;
        }
        if (!(event.getPacket() instanceof ServerboundPlayerActionPacket action)
                || action.getAction() != Action.START_DESTROY_BLOCK) {
            return;
        }
        BlockPos pos = action.getPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        this.pendingBreaks.put(pos, new PendingBreak(state, mc.player.tickCount + PENDING_TIMEOUT_TICKS));
    }

    @EventTarget
    public void onPacketReceive(ReceivePacketEvent event) {
        // Server block updates are authoritative: after one arrives the client state is
        // correct and the predicted break must no longer be rolled back.
        if (event.getPacket() instanceof ClientboundBlockUpdatePacket update) {
            this.pendingBreaks.remove(update.getPos());
        }
    }

    @EventTarget
    public void onGameTick(GameTickEvent event) {
        if (!active() || mc.level == null || mc.player == null || this.pendingBreaks.isEmpty()) {
            return;
        }
        long tick = mc.player.tickCount;
        Iterator<Map.Entry<BlockPos, PendingBreak>> iterator = this.pendingBreaks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, PendingBreak> entry = iterator.next();
            PendingBreak pending = entry.getValue();
            if (tick >= pending.expiresAtTick) {
                iterator.remove();
                continue;
            }
            if (!mc.level.getBlockState(entry.getKey()).isAir()) {
                continue;
            }
            // The client removed the block before the server confirmed the break.
            // Restore the pre-break state; no ghost block is created and the server's
            // ClientboundBlockUpdatePacket will perform the real removal later.
            mc.level.setBlock(entry.getKey(), pending.state, 3);
        }
    }

    private boolean active() {
        return isEnabled() && mc != null && mc.player != null && mc.level != null
                && !mc.isLocalServer() && this.breaking.getValue();
    }
}
