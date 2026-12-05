package net.renan.photonplugin.viewer.forge.particle;

import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig;
import net.renan.photonplugin.viewer.forge.sim.FCtx;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

public abstract class FParticle {
    public final Random random;
    public final Map<Object, Float> memRandom = new HashMap<>();

    public boolean removed;
    public int age;
    public int lifetime;
    public int delay;
    public float t;

    public FParticle(Random random) {
        this.random = random;
    }

    public boolean isAlive() {
        return !removed;
    }

    public abstract void tick();

    public abstract Object renderKey();

    public abstract void gather(FCtx ctx);

    public float getMemRandom(Object key) {
        return getMemRandom(key, Random::nextFloat);
    }

    public float getMemRandom(Object key, Function<Random, Float> supplier) {
        Float value = memRandom.get(key);
        if (value == null) {
            value = supplier.apply(random);
            memRandom.put(key, value);
        }
        return value;
    }

    protected final UvRect uvCell(ForgeConfig.UvAnimationCfg c, float t) {
        int tilesA = (int) c.tiles.a;
        int tilesB = (int) c.tiles.b;
        float cellU = 1f / tilesA;
        float cellV = 1f / tilesB;
        float frame = (float) c.startFrame.get(t, () -> getMemRandom("startFrame"));
        frame += c.cycle * (float) c.frameOverTime.get(t, () -> getMemRandom("frameOverTime"));
        float u0 = (int) (frame % tilesA) * cellU;
        float v0 = (c.animation == ForgeConfig.UvAnimationMode.WholeSheet ? (int) (frame / tilesA)
                : (int) (getMemRandom("randomRow") * tilesB)) * cellV;
        return Float.isFinite(u0) && Float.isFinite(v0) && Float.isFinite(cellU) && Float.isFinite(cellV)
                ? new UvRect(u0, v0, u0 + cellU, v0 + cellV) : UvRect.FULL;
    }
}
