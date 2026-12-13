package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.neo.sim.particle.SharedParticlePool;

import java.util.HashMap;
import java.util.Map;

// What every sub-instance of one playing effect tree shares: how many exist, and the particle pools that the copies
// of a hierarchy template share when Share Max Particles is on.
final class SubInstanceBudget {
    final Map<String, SharedParticlePool> pools = new HashMap<>();
    int count;

    void reset() {
        count = 0;
        pools.clear();
    }
}
