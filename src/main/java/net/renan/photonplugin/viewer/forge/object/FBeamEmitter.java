package net.renan.photonplugin.viewer.forge.object;

import net.renan.photonplugin.viewer.forge.config.ForgeConfig.BeamCfg;
import net.renan.photonplugin.viewer.forge.particle.FBeam;
import net.renan.photonplugin.viewer.forge.sim.FCtx;
import net.renan.photonplugin.viewer.forge.sim.FRuntime;
import net.renan.photonplugin.viewer.forge.sim.ForgeSimulation;

public final class FBeamEmitter extends FEmitter {
    public final BeamCfg config;
    private FBeam beam;

    public FBeamEmitter(ForgeSimulation sim, FRuntime runtime, BeamCfg config) {
        super(sim, runtime);
        this.config = config;
        init();
    }

    private void init() {
        beam = new FBeam(this, config, particleRandom);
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
        return beam.isAlive() ? 1 : 0;
    }

    @Override
    public void update() {
        if (beam.isAlive()) {
            beam.tick();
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
        super.remove(force);
        beam.removed = true;
    }

    @Override
    public void gather(FCtx ctx) {
        if (delay > 0 || !isVisible()) {
            return;
        }
        beam.gather(ctx);
    }
}
