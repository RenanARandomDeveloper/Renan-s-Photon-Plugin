package net.renan.photonplugin.viewer.neo.sim.collision;

public final class ColliderTarget {
    public final Shape shape;
    public final boolean trigger;
    public final long index;
    public final Object source;
    public final double cx, cy, cz;
    public final double mx, my, mz;
    final double[] axes;
    final double ex, ey, ez;
    final double radius;
    private final double[] frame;

    private ColliderTarget(Shape shape, boolean trigger, long index, Object source,
                           double cx, double cy, double cz, double[] axes,
                           double ex, double ey, double ez, double radius, double mx, double my, double mz,
                           double[] frame) {
        this.shape = shape;
        this.trigger = trigger;
        this.index = index;
        this.source = source;
        this.cx = cx;
        this.cy = cy;
        this.cz = cz;
        this.axes = axes;
        this.ex = ex;
        this.ey = ey;
        this.ez = ez;
        this.radius = radius;
        this.mx = mx;
        this.my = my;
        this.mz = mz;
        this.frame = frame;
    }

    public static ColliderTarget plane(long index, Object source, boolean trigger,
                                       double px, double py, double pz, double nx, double ny, double nz) {
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1e-12) {
            nx = 0;
            ny = 1;
            nz = 0;
            length = 1;
        }
        return new ColliderTarget(Shape.PLANE, trigger, index, source, px, py, pz,
                new double[]{0, 0, 0, nx / length, ny / length, nz / length, 0, 0, 0}, 0, 0, 0, 0, 0, 0, 0, null);
    }

    public static ColliderTarget sphere(long index, Object source, boolean trigger,
                                        double cx, double cy, double cz, double radius) {
        return new ColliderTarget(Shape.SPHERE, trigger, index, source, cx, cy, cz, new double[9], 0, 0, 0,
                radius > 0 ? radius : 0, 0, 0, 0, null);
    }

    public static ColliderTarget box(long index, Object source, boolean trigger,
                                     double cx, double cy, double cz, double[] axes,
                                     double ex, double ey, double ez) {
        var unit = orthonormal(axes);
        if (unit == null) return null;
        return new ColliderTarget(Shape.BOX, trigger, index, source, cx, cy, cz, unit,
                extent(ex), extent(ey), extent(ez), 0, 0, 0, 0, null);
    }

    // A segment of half-length `halfLength` along the (normalized) axis through the center, thickened by radius
    public static ColliderTarget capsule(long index, Object source, boolean trigger,
                                         double cx, double cy, double cz, double ax, double ay, double az,
                                         double halfLength, double radius) {
        double length = Math.sqrt(ax * ax + ay * ay + az * az);
        if (length < 1e-12 || !(radius > 0)) {
            return null;
        }
        return new ColliderTarget(Shape.CAPSULE, trigger, index, source, cx, cy, cz,
                new double[]{ax / length, ay / length, az / length, 0, 0, 0, 0, 0, 0}, extent(halfLength), 0, 0, radius,
                0, 0, 0, null);
    }

    private static double extent(double e) {
        return e != e ? 0 : Math.abs(e);
    }

    // Orthonormalizes the 3 axes (9 numbers, one axis every 3) with Gram-Schmidt: starts from the longest axis, then
    // the second longest, and the third comes from the cross product. Returns null if the second axis is degenerate
    // (length or remainder <= 1e-9).
    private static double[] orthonormal(double[] axes) {
        double[] length = new double[3];
        for (int a = 0; a < 3; a++) {
            length[a] = Math.sqrt(axes[a * 3] * axes[a * 3] + axes[a * 3 + 1] * axes[a * 3 + 1] + axes[a * 3 + 2] * axes[a * 3 + 2]);
        }
        int first = length[0] >= length[1] ? (length[0] >= length[2] ? 0 : 2) : (length[1] >= length[2] ? 1 : 2);
        int second = (first + 1) % 3, third = (first + 2) % 3;
        if (length[third] > length[second]) {
            int swap = second;
            second = third;
            third = swap;
        }
        if (!(length[second] > 1e-9)) return null;
        var unit = new double[9];
        for (int i = 0; i < 3; i++) unit[first * 3 + i] = axes[first * 3 + i] / length[first];
        double along = 0;
        for (int i = 0; i < 3; i++) along += axes[second * 3 + i] * unit[first * 3 + i];
        double norm = 0;
        for (int i = 0; i < 3; i++) {
            unit[second * 3 + i] = axes[second * 3 + i] - along * unit[first * 3 + i];
            norm += unit[second * 3 + i] * unit[second * 3 + i];
        }
        norm = Math.sqrt(norm);
        if (!(norm > 1e-9)) return null;
        for (int i = 0; i < 3; i++) unit[second * 3 + i] /= norm;
        int f = first * 3, s = second * 3, t = third * 3;
        unit[t] = unit[f + 1] * unit[s + 2] - unit[f + 2] * unit[s + 1];
        unit[t + 1] = unit[f + 2] * unit[s] - unit[f] * unit[s + 2];
        unit[t + 2] = unit[f] * unit[s + 1] - unit[f + 1] * unit[s];
        return unit;
    }

    private static double pointSegmentDistSq(double px, double py, double pz,
                                             double ax, double ay, double az,
                                             double bx, double by, double bz) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double x = ax - px, y = ay - py, z = az - pz;
        double lenSq = dx * dx + dy * dy + dz * dz;
        double t = lenSq == 0 ? 0 : Math.clamp(-(x * dx + y * dy + z * dz) / lenSq, 0, 1);
        double fx = Math.fma(t, dx, x), fy = Math.fma(t, dy, y), fz = Math.fma(t, dz, z);
        return fx * fx + fy * fy + fz * fz;
    }

    private static boolean segmentCapsuleIntersects(double ax, double ay, double az,
                                                    double bx, double by, double bz,
                                                    double hx, double hy, double hz, double reach) {
        double limit = reach * reach;
        if (pointSegmentDistSq(ax, ay, az, -hx, -hy, -hz, hx, hy, hz) <= limit
                || pointSegmentDistSq(bx, by, bz, -hx, -hy, -hz, hx, hy, hz) <= limit
                || pointSegmentDistSq(-hx, -hy, -hz, ax, ay, az, bx, by, bz) <= limit
                || pointSegmentDistSq(hx, hy, hz, ax, ay, az, bx, by, bz) <= limit) {
            return true;
        }
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double ex = 2 * hx, ey = 2 * hy, ez = 2 * hz;
        double px = ax + hx, py = ay + hy, pz = az + hz;
        double cx = dy * ez - dz * ey, cy = dz * ex - dx * ez, cz = dx * ey - dy * ex;
        double det = cx * cx + cy * cy + cz * cz;
        if (det == 0) return false;
        double dLen = dx * dx + dy * dy + dz * dz;
        double eLen = ex * ex + ey * ey + ez * ez;
        double de = dx * ex + dy * ey + dz * ez;
        double dp = dx * px + dy * py + dz * pz;
        double ep = ex * px + ey * py + ez * pz;
        double s = (de * ep - dp * eLen) / det;
        double t = (dLen * ep - de * dp) / det;
        if (s <= 0 || s >= 1 || t <= 0 || t >= 1) return false;
        double fx = Math.fma(s, dx, px) - t * ex;
        double fy = Math.fma(s, dy, py) - t * ey;
        double fz = Math.fma(s, dz, pz) - t * ez;
        return fx * fx + fy * fy + fz * fz <= limit;
    }

    private static boolean segmentRoundedBoxIntersects(double ax, double ay, double az,
                                                       double bx, double by, double bz,
                                                       double hx, double hy, double hz, double r) {
        if ((ax > hx + r && bx > hx + r) || (ax < -(hx + r) && bx < -(hx + r))
                || (ay > hy + r && by > hy + r) || (ay < -(hy + r) && by < -(hy + r))
                || (az > hz + r && bz > hz + r) || (az < -(hz + r) && bz < -(hz + r))) {
            return false;
        }
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        if (r == 0) {
            double entry = Math.max(0, Math.max(slabEntry(ax, dx, hx),
                    Math.max(slabEntry(ay, dy, hy), slabEntry(az, dz, hz))));
            double exit = Math.min(1, Math.min(slabExit(ax, dx, hx),
                    Math.min(slabExit(ay, dy, hy), slabExit(az, dz, hz))));
            return entry <= exit;
        }
        double rSq = r * r;
        double slope = dx * boxExcess(ax, hx) + dy * boxExcess(ay, hy) + dz * boxExcess(az, hz);
        if (slope >= 0) return pointBoxDistSq(ax, ay, az, hx, hy, hz) <= rSq;

        double entryX = slabEntry(ax, dx, hx), exitX = slabExit(ax, dx, hx);
        double entryY = slabEntry(ay, dy, hy), exitY = slabExit(ay, dy, hy);
        double entryZ = slabEntry(az, dz, hz), exitZ = slabExit(az, dz, hz);
        double t = 0;
        while (t < 1) {
            double next = Math.min(nextCrossing(t, entryX, exitX),
                    Math.min(nextCrossing(t, entryY, exitY), nextCrossing(t, entryZ, exitZ)));
            double x = Math.fma(next, dx, ax), y = Math.fma(next, dy, ay), z = Math.fma(next, dz, az);
            double nextSlope = dx * boxExcess(x, hx) + dy * boxExcess(y, hy) + dz * boxExcess(z, hz);
            if (nextSlope >= 0) {
                double minT = Math.fma(-slope / (nextSlope - slope), next - t, t);
                return pointBoxDistSq(Math.fma(minT, dx, ax), Math.fma(minT, dy, ay), Math.fma(minT, dz, az), hx, hy, hz) <= rSq;
            }
            slope = nextSlope;
            t = next;
        }
        return pointBoxDistSq(bx, by, bz, hx, hy, hz) <= rSq;
    }

    private static double slabEntry(double start, double delta, double half) {
        return delta == 0 ? Double.NEGATIVE_INFINITY : ((delta > 0 ? -half : half) - start) / delta;
    }

    private static double slabExit(double start, double delta, double half) {
        return delta == 0 ? Double.POSITIVE_INFINITY : ((delta > 0 ? half : -half) - start) / delta;
    }

    private static double nextCrossing(double t, double entry, double exit) {
        if (entry > t) return Math.min(1, entry);
        return exit > t ? Math.min(1, exit) : 1;
    }

    private static double pointBoxDistSq(double x, double y, double z, double hx, double hy, double hz) {
        double ex = boxExcess(x, hx), ey = boxExcess(y, hy), ez = boxExcess(z, hz);
        return ex * ex + ey * ey + ez * ez;
    }

    private static double boxExcess(double v, double half) {
        return v - Math.clamp(v, -half, half);
    }

    public ColliderTarget moving(double mx, double my, double mz) {
        return new ColliderTarget(shape, trigger, index, source, cx, cy, cz, axes, ex, ey, ez, radius, mx, my, mz, frame);
    }

    public ColliderTarget framed(double[] frame) {
        return new ColliderTarget(shape, trigger, index, source, cx, cy, cz, axes, ex, ey, ez, radius, mx, my, mz, frame);
    }

    // Takes a world point to the collider's local space (origin at the center), inverting the frame matrix by its
    // adjugate; returns false if it is singular (|det| <= 1e-12). Without a frame, it just subtracts the center.
    public boolean toLocal(double px, double py, double pz, double[] out) {
        double ox = px - cx, oy = py - cy, oz = pz - cz;
        if (frame == null) {
            out[0] = ox;
            out[1] = oy;
            out[2] = oz;
            return true;
        }
        var f = frame;

        double yzx = f[4] * f[8] - f[5] * f[7], yzy = f[5] * f[6] - f[3] * f[8], yzz = f[3] * f[7] - f[4] * f[6];
        double zxx = f[7] * f[2] - f[8] * f[1], zxy = f[8] * f[0] - f[6] * f[2], zxz = f[6] * f[1] - f[7] * f[0];
        double xyx = f[1] * f[5] - f[2] * f[4], xyy = f[2] * f[3] - f[0] * f[5], xyz = f[0] * f[4] - f[1] * f[3];
        double det = f[0] * yzx + f[1] * yzy + f[2] * yzz;
        if (!(Math.abs(det) > 1e-12)) return false;
        out[0] = (ox * yzx + oy * yzy + oz * yzz) / det;
        out[1] = (ox * zxx + oy * zxy + oz * zxz) / det;
        out[2] = (ox * xyx + oy * xyy + oz * xyz) / det;
        return true;
    }

    public void toWorld(double lx, double ly, double lz, double[] out) {
        if (frame == null) {
            out[0] = cx + lx;
            out[1] = cy + ly;
            out[2] = cz + lz;
            return;
        }
        var f = frame;
        out[0] = cx + lx * f[0] + ly * f[3] + lz * f[6];
        out[1] = cy + lx * f[1] + ly * f[4] + lz * f[7];
        out[2] = cz + lx * f[2] + ly * f[5] + lz * f[8];
    }

    public ColliderTarget relativeTo(double fx, double fy, double fz, double scale) {
        return fx == 0 && fy == 0 && fz == 0 && scale == 1 ? this : moving((mx - fx) * scale, (my - fy) * scale, (mz - fz) * scale);
    }

    // Sweeps a sphere of radius r, from the point in direction (dx,dy,dz), against this collider. The box is tested in
    // the axes' local space and the hit normal goes back to the world.
    boolean cast(double px, double py, double pz, double r, double dx, double dy, double dz, double tol, BoxCast.Hit out) {
        return switch (shape) {
            case PLANE ->
                    BoxCast.sphereVsPlane(px, py, pz, r, dx, dy, dz, cx, cy, cz, axes[3], axes[4], axes[5], tol, out);
            case SPHERE -> BoxCast.sphereVsSphere(px, py, pz, r, dx, dy, dz, cx, cy, cz, radius, tol, out);
            case CAPSULE ->
                    BoxCast.sphereVsCapsule(px, py, pz, r, dx, dy, dz, cx, cy, cz, axes[0], axes[1], axes[2], ex,
                            radius, tol, out);
            case BOX -> {
                double ox = px - cx, oy = py - cy, oz = pz - cz;
                double lx = dot(0, ox, oy, oz), ly = dot(1, ox, oy, oz), lz = dot(2, ox, oy, oz);
                double mx = dot(0, dx, dy, dz), my = dot(1, dx, dy, dz), mz = dot(2, dx, dy, dz);
                if (!BoxCast.boxVsBox(lx, ly, lz, r, r, r, mx, my, mz, -ex, -ey, -ez, ex, ey, ez, tol, tol, tol, out))
                    yield false;
                double nx = out.nx, ny = out.ny, nz = out.nz;
                out.set(out.t,
                        nx * axes[0] + ny * axes[3] + nz * axes[6],
                        nx * axes[1] + ny * axes[4] + nz * axes[7],
                        nx * axes[2] + ny * axes[5] + nz * axes[8]);
                yield true;
            }
        };
    }

    // Penetration depth of a sphere of radius r in this collider (0 if none) and, in out, the normal to push it out.
    // For the box it picks the axis of least penetration.
    double separation(double px, double py, double pz, double r, double tol, BoxCast.Hit out) {
        double ox = px - cx, oy = py - cy, oz = pz - cz;
        switch (shape) {
            case PLANE -> {
                double distance = ox * axes[3] + oy * axes[4] + oz * axes[5];
                if (distance < -tol || distance >= r - tol) return 0;
                out.set(0, axes[3], axes[4], axes[5]);
                return r - distance;
            }
            case SPHERE -> {
                double length = Math.sqrt(ox * ox + oy * oy + oz * oz);
                double depth = radius + r - length;
                if (depth <= tol) return 0;
                if (length < 1e-12) out.set(0, 0, 1, 0);
                else out.set(0, ox / length, oy / length, oz / length);
                return depth;
            }
            case CAPSULE -> {
                double along = CollisionQuery.clamp(dot(0, ox, oy, oz), -ex, ex);
                double qx = ox - axes[0] * along, qy = oy - axes[1] * along, qz = oz - axes[2] * along;
                double length = Math.sqrt(qx * qx + qy * qy + qz * qz);
                double depth = radius + r - length;
                if (depth <= tol) return 0;
                if (length < 1e-12) {
                    // the point is right on the spine: any direction perpendicular to the axis will do
                    double ux = axes[0], uy = axes[1], uz = axes[2];
                    if (Math.abs(uy) < 0.9) {
                        double pLen = Math.sqrt(uz * uz + ux * ux);
                        out.set(0, uz / pLen, 0, -ux / pLen);
                    } else {
                        double pLen = Math.sqrt(uz * uz + uy * uy);
                        out.set(0, 0, uz / pLen, -uy / pLen);
                    }
                } else {
                    out.set(0, qx / length, qy / length, qz / length);
                }
                return depth;
            }
            default -> {
                double best = Double.POSITIVE_INFINITY;
                int axis = 0;
                double sign = 1;
                for (int a = 0; a < 3; a++) {
                    double local = dot(a, ox, oy, oz);
                    double depth = (a == 0 ? ex : a == 1 ? ey : ez) + r - Math.abs(local);
                    if (depth <= tol) return 0;
                    if (depth < best) {
                        best = depth;
                        axis = a;
                        sign = local >= 0 ? 1 : -1;
                    }
                }
                out.set(0, axes[axis * 3] * sign, axes[axis * 3 + 1] * sign, axes[axis * 3 + 2] * sign);
                return best;
            }
        }
    }

    boolean contains(double px, double py, double pz, double r) {
        double ox = px - cx, oy = py - cy, oz = pz - cz;
        return switch (shape) {
            case PLANE -> ox * axes[3] + oy * axes[4] + oz * axes[5] < r;
            case SPHERE -> ox * ox + oy * oy + oz * oz < (radius + r) * (radius + r);
            case CAPSULE -> {
                double along = CollisionQuery.clamp(dot(0, ox, oy, oz), -ex, ex);
                double qx = ox - axes[0] * along, qy = oy - axes[1] * along, qz = oz - axes[2] * along;
                yield qx * qx + qy * qy + qz * qz < (radius + r) * (radius + r);
            }
            case BOX -> Math.abs(dot(0, ox, oy, oz)) < ex + r && Math.abs(dot(1, ox, oy, oz)) < ey + r
                    && Math.abs(dot(2, ox, oy, oz)) < ez + r;
        };
    }

    // Collider point closest to (px,py,pz): projection onto the plane, point on the sphere's surface, or the point
    // clamped to the box.
    void closestPoint(double px, double py, double pz, double[] out) {
        double ox = px - cx, oy = py - cy, oz = pz - cz;
        switch (shape) {
            case PLANE -> {
                double distance = ox * axes[3] + oy * axes[4] + oz * axes[5];
                out[0] = px - axes[3] * distance;
                out[1] = py - axes[4] * distance;
                out[2] = pz - axes[5] * distance;
            }
            case SPHERE -> {
                double length = Math.sqrt(ox * ox + oy * oy + oz * oz);
                double scale = length < 1e-12 ? 0 : radius / length;
                out[0] = cx + ox * scale;
                out[1] = cy + oy * scale;
                out[2] = cz + oz * scale;
            }
            case CAPSULE -> {
                double along = CollisionQuery.clamp(dot(0, ox, oy, oz), -ex, ex);
                double qx = ox - axes[0] * along, qy = oy - axes[1] * along, qz = oz - axes[2] * along;
                double length = Math.sqrt(qx * qx + qy * qy + qz * qz);
                double scale = length < 1e-12 ? 0 : radius / length;
                out[0] = cx + axes[0] * along + qx * scale;
                out[1] = cy + axes[1] * along + qy * scale;
                out[2] = cz + axes[2] * along + qz * scale;
            }
            case BOX -> {
                double lx = CollisionQuery.clamp(dot(0, ox, oy, oz), -ex, ex);
                double ly = CollisionQuery.clamp(dot(1, ox, oy, oz), -ey, ey);
                double lz = CollisionQuery.clamp(dot(2, ox, oy, oz), -ez, ez);
                out[0] = cx + lx * axes[0] + ly * axes[3] + lz * axes[6];
                out[1] = cy + lx * axes[1] + ly * axes[4] + lz * axes[7];
                out[2] = cz + lx * axes[2] + ly * axes[5] + lz * axes[8];
            }
        }
    }

    // Whether a sphere of radius r swept from a to b (world space) touches this volume: the Triggers module's test,
    // which catches a fast particle that crosses a volume between two ticks.
    public boolean intersectsSweep(double ax, double ay, double az, double bx, double by, double bz, double r) {
        if (!Double.isFinite(ax) || !Double.isFinite(ay) || !Double.isFinite(az)
                || !Double.isFinite(bx) || !Double.isFinite(by) || !Double.isFinite(bz)
                || !Double.isFinite(r) || r < 0) {
            return false;
        }
        double sax = ax - cx, say = ay - cy, saz = az - cz;
        double sbx = bx - cx, sby = by - cy, sbz = bz - cz;
        return switch (shape) {
            case PLANE -> Math.min(sax * axes[3] + say * axes[4] + saz * axes[5],
                    sbx * axes[3] + sby * axes[4] + sbz * axes[5]) < r;
            case SPHERE -> {
                double reach = radius + r;
                yield pointSegmentDistSq(0, 0, 0, sax, say, saz, sbx, sby, sbz) <= reach * reach;
            }
            case CAPSULE -> {
                double reach = radius + r;
                if (ex <= 1e-12) {
                    yield pointSegmentDistSq(0, 0, 0, sax, say, saz, sbx, sby, sbz) <= reach * reach;
                }
                yield segmentCapsuleIntersects(sax, say, saz, sbx, sby, sbz, axes[0] * ex, axes[1] * ex, axes[2] * ex, reach);
            }
            case BOX -> segmentRoundedBoxIntersects(
                    dot(0, sax, say, saz), dot(1, sax, say, saz), dot(2, sax, say, saz),
                    dot(0, sbx, sby, sbz), dot(1, sbx, sby, sbz), dot(2, sbx, sby, sbz),
                    ex, ey, ez, r);
        };
    }

    private double dot(int axis, double x, double y, double z) {
        return x * axes[axis * 3] + y * axes[axis * 3 + 1] + z * axes[axis * 3 + 2];
    }

    public enum Shape {
        PLANE,

        BOX,
        SPHERE,
        CAPSULE
    }
}
