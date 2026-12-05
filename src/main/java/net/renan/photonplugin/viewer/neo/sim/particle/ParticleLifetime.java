package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig.LifetimeMode;

// How a particle's lifetime (one cycle) becomes its normalized age t, and when a cyclic particle ends. Port of Photon's
// ParticleLifetime: LOOP restarts every lifetime, PING_PONG goes 0 to 1 and back, and the cyclic ones keep going until
// the emitter winds down, when they finish the cycle they are in.
final class ParticleLifetime {
    private ParticleLifetime() {
    }

    // t at the given age; 0 for a particle with no lifetime.
    static float t(LifetimeMode mode, float age, float lifetime) {
        if (lifetime <= 0f) {
            return 0f;
        }
        float phase = age / lifetime;
        if (mode == LifetimeMode.ONCE) {
            return Math.min(Math.max(phase, 0f), 1f);
        }
        float cycle = (float) Math.floor(phase);
        float into = phase - cycle;
        return switch (mode) {
            case LOOP -> into;
            default -> ((long) cycle & 1L) == 0L ? into : 1f - into;
        };
    }

    // t of a cyclic particle that ends at endAge (negative: not ending); from there on it holds its last value.
    static float t(LifetimeMode mode, float age, float lifetime, float endAge) {
        return endAge >= 0f && age >= endAge ? finalT(mode, endAge, lifetime) : t(mode, age, lifetime);
    }

    // The age at which a cyclic particle stopped at the given age dies: the end of the cycle it is in.
    static float endOfCycle(float age, float lifetime) {
        return (float) ((Math.floor(age / lifetime) + 1) * lifetime);
    }

    // The t a cyclic particle's last cycle ends on, when that cycle ends at endAge.
    static float finalT(LifetimeMode mode, float endAge, float lifetime) {
        if (mode != LifetimeMode.PING_PONG) {
            return 1f;
        }
        long cycle = Math.round(endAge / lifetime) - 1;
        return (cycle & 1L) == 0L ? 1f : 0f;
    }
}
