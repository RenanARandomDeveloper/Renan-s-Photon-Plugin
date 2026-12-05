package net.renan.photonplugin.viewer.forge.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.forge.sim.FRuntime;
import net.renan.photonplugin.viewer.forge.sim.ForgeSimulation;

import java.util.Random;

public abstract class FEmitter extends FObject {
    public final Random particleRandom;

    public FEmitter(ForgeSimulation sim, FRuntime runtime) {
        super(sim, runtime);
        this.particleRandom = new Random(sim.nextSeed());
    }

    public abstract int getLifetime();

    public abstract boolean isLooping();

    public abstract void update();

    @Override
    public boolean isAlive() {
        if (!removed || getParticleAmount() != 0) {
            return true;
        }
        return super.isAlive();
    }

    @Override
    public final void tick() {
        if (!isAlive()) {
            return;
        }
        if (delay > 0) {
            delay--;
            return;
        }
        if (previousPosition != null) {
            velocity = transform.position().sub(previousPosition);
        }
        previousPosition = transform.position();
        updateOrigin();
        update();
    }

    protected void updateOrigin() {
        lifetime = getLifetime();
    }

    protected final void baseUpdate() {
        if (age >= getLifetime() && !isLooping()) {
            remove(false);
        }
        age++;
        if (getLifetime() > 0) {
            t = (age % getLifetime()) * 1f / getLifetime();
        }
    }

    @Override
    public void reset() {
        age = 0;
        memRandom.clear();
        removed = false;
        previousPosition = null;
        velocity = new Vec3(0, 0, 0);
        t = 0;
    }

    public float[] rgba() {
        return new float[]{rCol, gCol, bCol, alpha};
    }
}
