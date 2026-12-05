package net.renan.photonplugin.viewer.neo.model.number;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.function.DoubleSupplier;

public record NumberFunction3(NumberFunction x, NumberFunction y, NumberFunction z) {
    public static NumberFunction3 constant(double x, double y, double z) {
        return new NumberFunction3(NumberFunction.constant(x), NumberFunction.constant(y), NumberFunction.constant(z));
    }

    public Vec3 get(double t, DoubleSupplier lerp) {
        return new Vec3((float) x.get(t, lerp), (float) y.get(t, lerp), (float) z.get(t, lerp));
    }
}
