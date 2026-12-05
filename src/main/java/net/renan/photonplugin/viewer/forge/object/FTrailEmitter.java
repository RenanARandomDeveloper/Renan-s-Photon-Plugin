package net.renan.photonplugin.viewer.forge.object;

import net.renan.photonplugin.viewer.forge.config.ForgeConfig.TrailCfg;
import net.renan.photonplugin.viewer.forge.particle.FTrail;
import net.renan.photonplugin.viewer.forge.sim.FCtx;
import net.renan.photonplugin.viewer.forge.sim.FRuntime;
import net.renan.photonplugin.viewer.forge.sim.ForgeSimulation;

public final class FTrailEmitter extends FEmitter {
    public final TrailCfg config;
    private FTrail trail;

    public FTrailEmitter(ForgeSimulation sim, FRuntime runtime, TrailCfg config) {
        super(sim, runtime);
        this.config = config;
        init();
    }

    private void init() {
        trail = new FTrail(this, config, particleRandom);
    }

    @Override
    public int getLifetime() {
        return config.duration;
    }

    @Override
    public boolean isLooping() {
        return config.looping;
    }

    @Override
    public int getParticleAmount() {
        return trail.isAlive() ? 1 : 0;
    }

    @Override
    public void update() {
        if (trail.isAlive()) {
            trail.tick();
        } else {
            remove();
        }
        baseUpdate();
    }

    @Override
    public void reset() {
        super.reset();
        init();
    }

    @Override
    public void remove(boolean force) {
        trail.removed = true;
        super.remove(force);
        if (force) {
            trail.tails.clear();
        }
    }

    @Override
    public void gather(FCtx ctx) {
        if (delay > 0 || !isVisible()) {
            return;
        }
        trail.gather(ctx);
    }
}
