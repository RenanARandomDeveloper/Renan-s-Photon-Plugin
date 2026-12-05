package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.Range;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

public record LifetimeByEmitterSpeed(boolean enable, NumberFunction multiplier, Range speedRange) {
    public int getLifetime(float emitterSpeedBlocksPerSecond, int initialLifetimeTicks, MemRandom mem) {
        float t = speedRange.fractionOfSorted(emitterSpeedBlocksPerSecond);
        return (int) (multiplier.get(t, mem.of("lifetime-by-speed")) * initialLifetimeTicks);
    }
}
