package net.renan.photonplugin.viewer.neo.sim.collision;

import java.util.function.LongConsumer;

public final class CollisionQuery {
    public static final int NONE = 0;
    public static final int HIT = 1;

    public static final int MISS = 2;

    private static final double MAX_CAST = 512;

    private final BoxCast.Hit hit = new BoxCast.Hit();
    private final double[] closest = new double[3];

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void fill(Contact out, BoxCast.Hit hit, byte kind, long key, Object payload, boolean trigger) {
        out.t = hit.t;
        out.nx = hit.nx;
        out.ny = hit.ny;
        out.nz = hit.nz;
        out.vx = out.vy = out.vz = 0;
        out.kind = kind;
        out.key = key;
        out.payload = payload;
        out.trigger = trigger;
    }

    public int cast(CollisionScene scene, double cx, double cy, double cz, double hx, double hy, double hz,
                    double dx, double dy, double dz, double dt, Exclusion exclusion, Contact out) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!(length <= MAX_CAST)) return NONE;
        double bestT = Double.POSITIVE_INFINITY;
        if (scene.colliders.length == 0) {
            return NONE;
        }
        double tx = BoxCast.tolerance(cx), ty = BoxCast.tolerance(cy), tz = BoxCast.tolerance(cz);
        double radius = Math.max(hx, Math.max(hy, hz));
        double tol = Math.max(tx, Math.max(ty, tz));
        for (var collider : scene.colliders) {
            long identity = collider.index * 4 + Contact.COLLIDER;
            if (exclusion != null && exclusion.excluded(identity)) continue;
            double mx = collider.mx * dt, my = collider.my * dt, mz = collider.mz * dt;

            double rx = cx + mx, ry = cy + my, rz = cz + mz;
            if (!collider.cast(rx, ry, rz, radius, dx - mx, dy - my, dz - mz, tol, hit) || !(hit.t < bestT)) continue;
            bestT = hit.t;
            fill(out, hit, Contact.COLLIDER, collider.index, collider.source, collider.trigger);
            out.vx = collider.mx;
            out.vy = collider.my;
            out.vz = collider.mz;
            double back = 1 - hit.t;
            collider.closestPoint(rx + (dx - mx) * hit.t, ry + (dy - my) * hit.t, rz + (dz - mz) * hit.t, closest);
            out.px = closest[0] - mx * back;
            out.py = closest[1] - my * back;
            out.pz = closest[2] - mz * back;
        }
        return bestT != Double.POSITIVE_INFINITY ? HIT : NONE;
    }

    public boolean depenetrate(CollisionScene scene, double cx, double cy, double cz, double hx, double hy, double hz,
                               double dt, double maxDepth, double[] push) {
        push[0] = push[1] = push[2] = 0;
        if (scene.colliders.length == 0) return true;
        double radius = Math.max(hx, Math.max(hy, hz));
        double total = 0;
        for (int iteration = 0; iteration < 4; iteration++) {
            double x = cx + push[0], y = cy + push[1], z = cz + push[2];
            double tx = BoxCast.tolerance(x), ty = BoxCast.tolerance(y), tz = BoxCast.tolerance(z);
            double depth = 0, nx = 0, ny = 0, nz = 0;
            double tol = Math.max(tx, Math.max(ty, tz));
            for (var collider : scene.colliders) {
                if (collider.trigger) continue;

                double d = collider.separation(x + collider.mx * dt, y + collider.my * dt, z + collider.mz * dt,
                        radius, tol, hit);
                if (d > depth && total + d <= maxDepth) {
                    depth = d;
                    nx = hit.nx;
                    ny = hit.ny;
                    nz = hit.nz;
                }
            }
            if (depth == 0) {
                return true;
            }
            total += depth;
            push[0] += nx * depth;
            push[1] += ny * depth;
            push[2] += nz * depth;
        }
        push[0] = push[1] = push[2] = 0;
        return false;
    }

    public void overlapTriggers(CollisionScene scene, double cx, double cy, double cz, double hx, double hy, double hz,
                                LongConsumer identities) {
        double radius = Math.max(hx, Math.max(hy, hz));
        for (var collider : scene.colliders) {
            if (collider.trigger && collider.contains(cx, cy, cz, radius)) {
                identities.accept(collider.index * 4 + Contact.COLLIDER);
            }
        }
    }

    @FunctionalInterface
    public interface Exclusion {
        boolean excluded(long identity);
    }
}
