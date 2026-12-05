package net.renan.photonplugin.viewer.neo.sim.trail;

// A value that depends on the fraction of the tick being drawn (Photon's Float2ObjectFunction / getX(partialTicks)):
// 0 is the state at the start of the last tick, 1 the state at its end.
@FunctionalInterface
public interface PartialValue<T> {
    T at(float partial);
}
