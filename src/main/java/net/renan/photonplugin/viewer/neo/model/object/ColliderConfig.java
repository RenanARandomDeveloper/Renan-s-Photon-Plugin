package net.renan.photonplugin.viewer.neo.model.object;

import net.renan.photonplugin.viewer.common.math.Vec3;

public record ColliderConfig(Shape shape, Vec3 size, float radius, boolean trigger, float height, Axis direction)
        implements FxObjectData {
    public ColliderConfig() {
        this(Shape.PLANE, new Vec3(1, 1, 1), 0.5f, false, 2f, Axis.Y);
    }

    public ColliderConfig(Shape shape, Vec3 size, float radius, boolean trigger) {
        this(shape, size, radius, trigger, 2f, Axis.Y);
    }

    public enum Shape {PLANE, BOX, SPHERE, CAPSULE}

    // the capsule's long axis, one of the node's local axes
    public enum Axis {X, Y, Z}
}
