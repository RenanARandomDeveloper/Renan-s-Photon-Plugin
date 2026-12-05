package net.renan.photonplugin.viewer.neo.sim.collision;

public final class CollisionScene {
    public static final ColliderTarget[] NO_COLLIDERS = new ColliderTarget[0];

    public static final double MAX_TARGET_MOTION = 4;

    public final ColliderTarget[] colliders;
    public final boolean hasTriggers;

    public final boolean hasMovingTargets;

    public CollisionScene(ColliderTarget[] colliders) {
        this.colliders = colliders;
        boolean triggers = false, moving = false;
        for (var collider : colliders) {
            triggers |= collider.trigger;
            moving |= collider.mx != 0 || collider.my != 0 || collider.mz != 0;
        }
        this.hasTriggers = triggers;
        this.hasMovingTargets = moving;
    }

    public ColliderTarget collider(long index) {
        for (var collider : colliders) if (collider.index == index) return collider;
        return null;
    }

    public Object targetOf(long identity) {
        long key = identity >> 2;
        int kind = (int) (identity & 3);
        if (kind == Contact.COLLIDER) {
            for (var collider : colliders) if (collider.index == key) return collider.source;
        }
        return null;
    }
}
