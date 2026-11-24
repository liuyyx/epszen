package shit.zen.epsilon.util;

import net.minecraft.world.phys.HitResult;
import shit.zen.utils.rotation.Rotation;

/**
 * Immutable pairing of a view rotation and the block/entity hit produced by that view.
 */
public record RaytracedRotation(Rot2f rotation, HitResult hitResult) {

    public RaytracedRotation(Rotation rotation, HitResult hitResult) {
        this(rotation == null ? null : new Rot2f(rotation.getYaw(), rotation.getPitch()), hitResult);
    }

    /** Returns the same hit with a different rotation attached. */
    public RaytracedRotation withRotation(Rot2f rotation) {
        return new RaytracedRotation(rotation, this.hitResult);
    }

    /** Convenience overload for the OpenZen rotation type used by existing modules. */
    public RaytracedRotation withRotation(Rotation rotation) {
        return withRotation(rotation == null ? null : new Rot2f(rotation.getYaw(), rotation.getPitch()));
    }
}
