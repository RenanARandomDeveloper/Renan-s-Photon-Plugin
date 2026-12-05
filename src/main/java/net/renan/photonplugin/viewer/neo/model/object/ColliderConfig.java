package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.math.Vec3;

public record ColliderConfig(Shape shape, Vec3 size, float radius, boolean trigger) implements FxObjectData {
    public ColliderConfig() {
        this(Shape.PLANE, new Vec3(1, 1, 1), 0.5f, false);
    }

    public enum Shape {PLANE, BOX, SPHERE}
}
