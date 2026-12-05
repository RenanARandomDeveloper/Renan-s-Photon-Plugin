package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.Range;

import java.util.function.DoubleSupplier;

public record ColorBySpeed(boolean enable, NumberFunction color, Range speedRange) {
    public int getColor(float speedBlocksPerSecond, DoubleSupplier lerp) {
        float t = speedRange.fractionOf(speedBlocksPerSecond);
        return (int) Math.round(color.get(t, lerp));
    }
}
