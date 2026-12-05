package net.renan.photonplugin.viewer.neo.model.module;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;

import java.util.function.DoubleSupplier;

public record SizeOverLifetime(boolean enable, NumberFunction3 size) {
    public Vec3 getSize(double t, DoubleSupplier lerp) {
        return size.get(t, lerp);
    }
}
