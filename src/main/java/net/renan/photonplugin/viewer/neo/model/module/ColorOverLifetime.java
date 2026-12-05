package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;

import java.util.function.DoubleSupplier;

public record ColorOverLifetime(boolean enable, NumberFunction color) {
    public int getColor(double t, DoubleSupplier lerp) {
        return (int) Math.round(color.get(t, lerp));
    }
}
