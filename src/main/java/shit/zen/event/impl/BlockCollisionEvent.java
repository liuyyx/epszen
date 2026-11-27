package shit.zen.event.impl;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import shit.zen.event.Event;

/** Per-block collision state override, mirroring Epsilon's BlockCollisionEvent. */
public class BlockCollisionEvent extends Event {
    private BlockState state;
    private final BlockPos pos;

    public BlockCollisionEvent(BlockState state, BlockPos pos) {
        this.state = state;
        this.pos = pos;
    }

    public BlockState getState() {
        return this.state;
    }

    public void setState(BlockState state) {
        this.state = state;
    }

    public BlockPos getPos() {
        return this.pos;
    }
}
