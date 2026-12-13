package net.renan.photonplugin.viewer.neo.sim.world;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.ColliderConfig;
import net.renan.photonplugin.viewer.neo.sim.ConfigOverrides;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;
import net.renan.photonplugin.viewer.neo.sim.collision.ColliderTarget;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionScene;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

// The simulation state of one collider object: its config (the authored one plus the overrides), its scene node, and the
// target it shows to the collision scene each tick.
public final class ColliderSim {
    private final String objectId;
    private final ColliderConfig authored;
    private final SceneNode node;
    private final long index;
    private final Map<String, Object> overrides = new HashMap<>();
    private final Vec3 sampledCenter = new Vec3();
    private final Vec3 motion = new Vec3();
    private ColliderConfig config;
    private boolean overridesDirty;
    private long sampledAt = Long.MIN_VALUE;

    public ColliderSim(String objectId, ColliderConfig config, SceneNode node) {
        this.objectId = objectId;
        this.authored = config;
        this.config = config;
        this.node = node;
        this.index = indexOf(objectId);
    }

    // A numeric id that tells the colliders apart, from the object's UUID or, if it isn't one, from a hash of the id.
    // Only the lower 48 bits are kept
    static long indexOf(String id) {
        long high, low;
        try {
            UUID uuid = UUID.fromString(id);
            high = uuid.getMostSignificantBits();
            low = uuid.getLeastSignificantBits();
        } catch (IllegalArgumentException e) {
            long hash = id.hashCode() * 0x9E3779B97F4A7C15L;
            high = hash;
            low = hash >>> 17;
        }
        return (high ^ low) & 0xFFFFFFFFFFFFL;
    }

    private static boolean finite(Vec3 v) {
        return Float.isFinite(v.x) && Float.isFinite(v.y) && Float.isFinite(v.z);
    }

    public String objectId() {
        return objectId;
    }

    public SceneNode node() {
        return node;
    }

    public long index() {
        return index;
    }

    public ColliderConfig config() {
        refreshConfig();
        return config;
    }

    public void setOverride(String path, Object value) {
        Object previous = overrides.put(path, value);
        if (!Objects.equals(previous, value)) {
            overridesDirty = true;
        }
    }

    // The config is rebuilt from the authored one only when an override really changed
    private void refreshConfig() {
        if (overridesDirty) {
            config = ConfigOverrides.apply(authored, overrides);
            overridesDirty = false;
        }
    }

    public boolean isActive() {
        return node.isActive();
    }

    public boolean isShowing() {
        return node.isActive() && node.isVisible();
    }

    // An id from a list matches by text or, when both are UUIDs, by value (so the case doesn't matter)
    public boolean matchesId(String listed) {
        if (listed == null || listed.isEmpty()) {
            return false;
        }
        if (listed.equals(objectId)) {
            return true;
        }
        try {
            return UUID.fromString(listed).equals(UUID.fromString(objectId));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // Builds the target for this tick from the node's world transform. Returns null when the collider can't exist right
    // now: a transform that isn't finite or a shape without size
    public ColliderTarget target(long clock, float dtReal) {
        refreshConfig();
        Mat4 matrix = node.localToWorld();
        Vec3 center = matrix.transformPosition(new Vec3());
        Vec3 x = matrix.transformDirection(new Vec3(1, 0, 0));
        Vec3 y = matrix.transformDirection(new Vec3(0, 1, 0));
        Vec3 z = matrix.transformDirection(new Vec3(0, 0, 1));
        if (!finite(center) || !finite(x) || !finite(y) || !finite(z)) {
            sampledAt = Long.MIN_VALUE;
            return null;
        }
        // The motion is how far the center moved since the previous tick, divided by dtReal. It's only known when the
        // previous sample is from the tick right before, and a jump bigger than MAX_TARGET_MOTION (a teleport) counts as
        // no motion
        if (sampledAt != clock) {
            motion.set(0, 0, 0);
            if (sampledAt == clock - 1) {
                motion.set(center).sub(sampledCenter);
                if (dtReal > 0f && dtReal != 1f) {
                    motion.mul(1f / dtReal);
                }
                if (motion.lengthSquared() > CollisionScene.MAX_TARGET_MOTION * CollisionScene.MAX_TARGET_MOTION) {
                    motion.set(0, 0, 0);
                }
            }
            sampledCenter.set(center);
            sampledAt = clock;
        }
        boolean trigger = config.trigger();
        ColliderTarget target;
        switch (config.shape()) {
            case PLANE -> {
                // The normal is the cross product of the z and x axes, flipped to the side y points to. If that's
                // degenerate, y is used
                Vec3 normal = new Vec3(z).cross(x);
                if (normal.dot(y) < 0) {
                    normal.negate();
                }
                if (normal.lengthSquared() < 1e-12f) {
                    normal.set(y);
                }
                if (normal.lengthSquared() < 1e-12f) {
                    return null;
                }
                target = ColliderTarget.plane(index, this, trigger, center.x, center.y, center.z, normal.x, normal.y,
                        normal.z);
            }
            case SPHERE -> {
                // The sphere grows with the largest axis scale of the node
                double radius = config.radius() * Math.max(x.length(), Math.max(y.length(), z.length()));
                if (!(radius > 0)) {
                    return null;
                }
                target = ColliderTarget.sphere(index, this, trigger, center.x, center.y, center.z, radius);
            }
            case CAPSULE -> {
                // Round around its axis under a non-uniform scale: the radius follows the larger of the two other axes,
                // the length follows the axis' own scale (height counts both caps)
                Vec3 axis = switch (config.direction()) {
                    case X -> x;
                    case Y -> y;
                    case Z -> z;
                };
                double perpScale = switch (config.direction()) {
                    case X -> Math.max(y.length(), z.length());
                    case Y -> Math.max(x.length(), z.length());
                    case Z -> Math.max(x.length(), y.length());
                };
                double radius = config.radius() * perpScale;
                if (!(radius > 0) || !Double.isFinite(radius)) {
                    return null;
                }
                double halfLength = Math.max(0.0, config.height() * 0.5 * axis.length() - radius);
                target = ColliderTarget.capsule(index, this, trigger, center.x, center.y, center.z, axis.x, axis.y, axis.z,
                        halfLength, radius);
            }
            default -> {
                Vec3 size = config.size();
                target = ColliderTarget.box(index, this, trigger, center.x, center.y, center.z,
                        new double[]{x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z},
                        size.x / 2 * x.length(), size.y / 2 * y.length(), size.z / 2 * z.length());
                if (target == null) {
                    return null;
                }
            }
        }
        target = target.framed(new double[]{x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z});
        return motion.lengthSquared() == 0 ? target : target.moving(motion.x, motion.y, motion.z);
    }
}