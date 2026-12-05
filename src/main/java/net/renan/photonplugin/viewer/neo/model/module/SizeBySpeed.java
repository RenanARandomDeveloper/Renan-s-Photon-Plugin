package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.number.Range;

import java.util.function.DoubleSupplier;

public record SizeBySpeed(boolean enable, NumberFunction3 size, Range speedRange) {
    public Vec3 getSize(float speedBlocksPerSecond, DoubleSupplier lerp) {
        float t = speedRange.fractionOf(speedBlocksPerSecond);
        return size.get(t, lerp);
    }
}
