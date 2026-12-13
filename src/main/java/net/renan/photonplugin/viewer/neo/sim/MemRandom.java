package net.renan.photonplugin.viewer.neo.sim;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.DoubleSupplier;

public final class MemRandom {
    private final Random random;
    private final Map<Object, Double> cache = new HashMap<>();
    private final Map<Object, Double> gaussianCache = new HashMap<>();

    public MemRandom(Random random) {
        this.random = random;
    }

    // The first number asked for a key is remembered, so the same key always gets the same value during a run.
    public double get(Object key) {
        Double known = cache.get(key);
        if (known == null) {
            cache.put(key, known = random.nextDouble());
        }
        return known;
    }

    public double getGaussian(Object key) {
        Double known = gaussianCache.get(key);
        if (known == null) {
            gaussianCache.put(key, known = random.nextGaussian());
        }
        return known;
    }

    public DoubleSupplier of(Object key) {
        return () -> get(key);
    }

    public Random random() {
        return random;
    }
}
