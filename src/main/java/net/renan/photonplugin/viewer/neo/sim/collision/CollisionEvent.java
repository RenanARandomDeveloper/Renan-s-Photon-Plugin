package net.renan.photonplugin.viewer.neo.sim.collision;

import net.renan.photonplugin.viewer.common.math.Vec3;

public record CollisionEvent(Type type, Vec3 position, Vec3 normal, byte kind, Object target, long key, float speed) {
    public static CollisionEvent of(Type type, Contact contact, double speed) {
        return new CollisionEvent(type, new Vec3((float) contact.px, (float) contact.py, (float) contact.pz),
                new Vec3((float) contact.nx, (float) contact.ny, (float) contact.nz), contact.kind,
                contact.payload, contact.key, (float) speed);
    }

    public long identity() {
        return key * 4 + kind;
    }

    @Override
    public Vec3 position() {
        return new Vec3(position);
    }

    @Override
    public Vec3 normal() {
        return new Vec3(normal);
    }

    public enum Type {
        IMPACT,

        DEATH,
        TRIGGER_ENTER,
        TRIGGER_EXIT
    }
}
