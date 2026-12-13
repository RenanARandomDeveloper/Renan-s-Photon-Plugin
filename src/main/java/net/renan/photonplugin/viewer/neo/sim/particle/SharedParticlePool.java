package net.renan.photonplugin.viewer.neo.sim.particle;

import java.util.ArrayList;
import java.util.List;

/**
 * The particle cap sub-emitter copies share when "Share Max Particles" is on: together the copies of one template
 * emitter never hold more live particles than the template's own Max Particles.
 */
public final class SharedParticlePool {
    private final int cap;
    private final List<ParticleEmitterSim> members = new ArrayList<>();

    public SharedParticlePool(int cap) {
        this.cap = cap;
    }

    public void join(ParticleEmitterSim emitter) {
        members.add(emitter);
    }

    public void leave(ParticleEmitterSim emitter) {
        members.remove(emitter);
    }

    /**
     * Free slots: the cap minus the live particles of every member.
     */
    public int room() {
        int used = 0;
        for (ParticleEmitterSim member : members) {
            used += member.particles().size();
        }
        return Math.max(0, cap - used);
    }
}
