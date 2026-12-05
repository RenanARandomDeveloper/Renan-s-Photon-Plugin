package net.renan.photonplugin.viewer.forge.object;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.forge.sim.FCtx;
import net.renan.photonplugin.viewer.forge.sim.FRuntime;
import net.renan.photonplugin.viewer.forge.sim.ForgeSimulation;
import net.renan.photonplugin.viewer.forge.support.FTransform;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public abstract class FObject {
    public final ForgeSimulation sim;
    public final FRuntime runtime;
    public final FTransform transform = new FTransform();
    public final Random random;
    public final Map<Object, Float> memRandom = new HashMap<>();
    public String name = "";
    public boolean removed;
    public int age;

    public int lifetime;
    public float t;
    public int delay;
    public boolean visible = true;
    public Vec3 previousPosition;
    public Vec3 velocity = new Vec3(0, 0, 0);
    public float rCol = 1, gCol = 1, bCol = 1, alpha = 1;

    public FObject(ForgeSimulation sim, FRuntime runtime) {
        this.sim = sim;
        this.runtime = runtime;
        this.random = new Random(sim.nextSeed());
        transform.owner = this;
    }

    public boolean isAlive() {
        for (FTransform child : transform.children()) {
            if (child.owner != null && child.owner.isAlive()) {
                return true;
            }
        }
        return false;
    }

    public int getParticleAmount() {
        return 0;
    }

    public void tick() {
    }

    public void remove() {
        removed = true;
    }

    public void remove(boolean force) {
        remove();
    }

    public void reset() {
    }

    public float getT(float partialTicks) {
        if (lifetime > 0) {
            return t + partialTicks / lifetime;
        }
        return 0;
    }

    public float getMemRandom(Object key) {
        Float value = memRandom.get(key);
        if (value == null) {
            value = random.nextFloat();
            memRandom.put(key, value);
        }
        return value;
    }

    public boolean isVisible() {
        if (!visible) {
            return false;
        }
        FTransform parent = transform.parent();
        return parent == null || parent.owner == null || parent.owner.isVisible();
    }

    public Vec3 worldPosition() {
        return transform.position();
    }

    public void gather(FCtx ctx) {
    }
}
