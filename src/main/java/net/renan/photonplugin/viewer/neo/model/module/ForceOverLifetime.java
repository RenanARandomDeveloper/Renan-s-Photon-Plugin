package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

// ACCELERATION integrates the force into the particle's velocity every step (units/s²); VELOCITY, the mode stamped on
// effects saved before Photon 2.2.12, adds it straight to the velocity. RANDOMIZED redraws every component each
// step instead of keeping the particle's one random value.
public record ForceOverLifetime(boolean enable, NumberFunction3 force, ValueSpace space, String customSpaceId,
                                Mode mode, boolean randomized) {
    private static final long X_SALT = 0x243f6a8885a308d3L;
    private static final long Y_SALT = 0x13198a2e03707344L;
    private static final long Z_SALT = 0xa4093822299f31d0L;

    private static double hashUnit(long epoch, long salt) {
        long z = epoch ^ salt;
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return ((z ^ (z >>> 31)) >>> 40) * 0x1.0p-24;
    }

    public Vec3 getForce(double t, MemRandom mem) {
        return getForce(t, mem, 0L);
    }

    // step: the particle's simulation step, which seeds the per-step draws of a randomized force
    public Vec3 getForce(double t, MemRandom mem, long step) {
        if (!randomized) {
            return force.get(t, mem.of("force-over-lifetime")).mul(0.05f);
        }
        long seed = Integer.toUnsignedLong(Float.floatToRawIntBits((float) mem.get("force-over-lifetime")));
        long epoch = seed ^ (step * 0x9e3779b97f4a7c15L);
        return new Vec3((float) force.x().get(t, () -> hashUnit(epoch, X_SALT)),
                (float) force.y().get(t, () -> hashUnit(epoch, Y_SALT)),
                (float) force.z().get(t, () -> hashUnit(epoch, Z_SALT))).mul(0.05f);
    }

    public enum Mode {ACCELERATION, VELOCITY}
}
