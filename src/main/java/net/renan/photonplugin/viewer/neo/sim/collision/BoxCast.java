package net.renan.photonplugin.viewer.neo.sim.collision;

// Swept tests of a moving shape (a box or a sphere) against a still one, over one step. The mover travels by (dx, dy,
// dz), and a hit says at which fraction t of that step it first touches and gives the surface normal that faces the
// mover.
public final class BoxCast {
    // A movement smaller than this counts as no movement
    private static final double STATIC = 1.0E-12;
    // Upper limit of tolerance()
    private static final double MAX_TOLERANCE = 1.0 / 64;

    private BoxCast() {
    }

    // How much overlap is forgiven at a coordinate. It's a tiny fraction of the coordinate itself (so rounding errors
    // far from the origin don't lose hits), kept between 1e-7 and 1/64
    public static double tolerance(double coordinate) {
        double tolerance = Math.abs(coordinate) * 0x1p-21;
        return tolerance > MAX_TOLERANCE ? MAX_TOLERANCE : tolerance > 1.0E-7 ? tolerance : 1.0E-7;
    }

    // The still box is grown by the half size of the mover, which then behaves as a point. tx, ty and tz are the
    // tolerances
    public static boolean boxVsBox(double cx, double cy, double cz, double hx, double hy, double hz,
                                   double dx, double dy, double dz,
                                   double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                                   double tx, double ty, double tz, Hit out) {
        double enter = Double.NEGATIVE_INFINITY;
        double exit = Double.POSITIVE_INFINITY;
        int axis = -1;

        // Slab test, one axis at a time: the times at which the mover enters and leaves the grown box. An axis it
        // doesn't move along only has to be inside the box, beyond the tolerance
        double lo = minX - hx, hi = maxX + hx;
        if (Math.abs(dx) < STATIC) {
            if (cx <= lo + tx || cx >= hi - tx) return false;
        } else {
            double t1 = (lo - cx) / dx, t2 = (hi - cx) / dx;
            double near = Math.min(t1, t2);
            if (near > enter) {
                enter = near;
                axis = 0;
            }
            exit = Math.min(exit, Math.max(t1, t2));
        }

        lo = minY - hy;
        hi = maxY + hy;
        if (Math.abs(dy) < STATIC) {
            if (cy <= lo + ty || cy >= hi - ty) return false;
        } else {
            double t1 = (lo - cy) / dy, t2 = (hi - cy) / dy;
            double near = Math.min(t1, t2);
            if (near > enter) {
                enter = near;
                axis = 1;
            }
            exit = Math.min(exit, Math.max(t1, t2));
        }

        lo = minZ - hz;
        hi = maxZ + hz;
        if (Math.abs(dz) < STATIC) {
            if (cz <= lo + tz || cz >= hi - tz) return false;
        } else {
            double t1 = (lo - cz) / dz, t2 = (hi - cz) / dz;
            double near = Math.min(t1, t2);
            if (near > enter) {
                enter = near;
                axis = 2;
            }
            exit = Math.min(exit, Math.max(t1, t2));
        }

        // No hit if the mover doesn't move, never overlaps on all axes at once, or the contact is outside this step
        if (axis < 0 || enter > exit || enter > 1 || exit <= 0) return false;
        double speed = Math.sqrt(dx * dx + dy * dy + dz * dz);

        // Just grazing: the path through the grown box is no longer than the tolerance
        if ((exit - Math.max(enter, 0)) * speed <= Math.max(tx, Math.max(ty, tz))) return false;
        // Already overlapping at the start: it only counts if it's within the tolerance, and the hit is then at t = 0
        if (enter < 0) {
            double axisSpeed = axis == 0 ? Math.abs(dx) : axis == 1 ? Math.abs(dy) : Math.abs(dz);

            if (-enter * axisSpeed > (axis == 0 ? tx : axis == 1 ? ty : tz)) return false;
            enter = 0;
        }
        double d = axis == 0 ? dx : axis == 1 ? dy : dz;
        double sign = d > 0 ? -1 : 1;
        out.set(enter, axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0);
        return true;
    }

    // The plane goes through (px, py, pz) with the normal (nx, ny, nz). gap is the distance from the sphere's surface to
    // it, and tol lets a sphere already sunk into the plane by that much still hit (at t = 0)
    public static boolean sphereVsPlane(double cx, double cy, double cz, double r, double dx, double dy, double dz,
                                        double px, double py, double pz, double nx, double ny, double nz,
                                        double tol, Hit out) {
        double gap = (cx - px) * nx + (cy - py) * ny + (cz - pz) * nz - r;
        if (gap < -tol) return false;
        double closing = -(dx * nx + dy * ny + dz * nz);
        if (closing <= STATIC) return false;
        double t = Math.max(0, gap / closing);
        if (t > 1) return false;
        out.set(t, nx, ny, nz);
        return true;
    }

    // Finds the first t at which the distance between the centers equals the sum of the radii. A sphere that is already
    // overlapping hits at t = 0, but only within the tolerance; spheres that aren't approaching each other never hit
    public static boolean sphereVsSphere(double cx, double cy, double cz, double r, double dx, double dy, double dz,
                                         double sx, double sy, double sz, double radius, double tol, Hit out) {
        double ox = cx - sx, oy = cy - sy, oz = cz - sz;
        double reach = r + radius;
        double a = dx * dx + dy * dy + dz * dz;
        double distance = Math.sqrt(ox * ox + oy * oy + oz * oz);
        double approach = ox * dx + oy * dy + oz * dz;

        if (a < STATIC || approach >= -1e-9 * Math.sqrt(a) * distance) return false;
        if (distance < reach) {
            if (reach - distance > tol || distance < STATIC) return false;
            out.set(0, ox / distance, oy / distance, oz / distance);
            return true;
        }
        double b = 2 * approach;
        double c = (distance - reach) * (distance + reach);
        double disc = b * b - 4 * a * c;
        if (disc < 0) return false;
        double t = (-b - Math.sqrt(disc)) / (2 * a);
        if (t < 0 || t > 1) return false;
        double hx = ox + dx * t, hy = oy + dy * t, hz = oz + dz * t;
        double length = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (length < STATIC) return false;
        out.set(t, hx / length, hy / length, hz / length);
        return true;
    }

    // Sweeps a sphere of radius r from (px,py,pz) along (dx,dy,dz) against a capsule: the side is a cylinder of radius
    // `radius + r` around the segment, the ends are two spheres (only their outer halves count: the inner halves are
    // inside the cylinder)
    public static boolean sphereVsCapsule(double px, double py, double pz, double r, double dx, double dy, double dz,
                                          double cx, double cy, double cz, double ax, double ay, double az, double half,
                                          double radius, double tol, Hit out) {
        double bestT = Double.POSITIVE_INFINITY;
        double bnx = 0, bny = 0, bnz = 0;
        Hit tmp = new Hit();
        for (int sign = -1; sign <= 1; sign += 2) {
            double ex = cx + ax * half * sign, ey = cy + ay * half * sign, ez = cz + az * half * sign;
            if (sphereVsSphere(px, py, pz, r, dx, dy, dz, ex, ey, ez, radius, tol, tmp) && tmp.t < bestT
                    && (tmp.nx * ax + tmp.ny * ay + tmp.nz * az) * sign >= -1e-9) {
                bestT = tmp.t;
                bnx = tmp.nx;
                bny = tmp.ny;
                bnz = tmp.nz;
            }
        }
        double ox = px - cx, oy = py - cy, oz = pz - cz;
        double along = ox * ax + oy * ay + oz * az;
        double opx = ox - ax * along, opy = oy - ay * along, opz = oz - az * along;
        double dAlong = dx * ax + dy * ay + dz * az;
        double dpx = dx - ax * dAlong, dpy = dy - ay * dAlong, dpz = dz - az * dAlong;
        double reach = r + radius;
        double a = dpx * dpx + dpy * dpy + dpz * dpz;
        double perp = Math.sqrt(opx * opx + opy * opy + opz * opz);
        double approach = opx * dpx + opy * dpy + opz * dpz;
        if (a >= STATIC && approach < -1e-9 * Math.sqrt(a) * perp) {
            if (perp < reach) {
                // already inside the infinite cylinder: only a graze along the side counts
                if (Math.abs(along) <= half && reach - perp <= tol && perp >= STATIC && 0 < bestT) {
                    bestT = 0;
                    bnx = opx / perp;
                    bny = opy / perp;
                    bnz = opz / perp;
                }
            } else {
                double b = 2 * approach;
                double c = (perp - reach) * (perp + reach);
                double disc = b * b - 4 * a * c;
                if (disc >= 0) {
                    double t = (-b - Math.sqrt(disc)) / (2 * a);
                    if (t >= 0 && t <= 1 && t < bestT && Math.abs(along + dAlong * t) <= half) {
                        double hx = opx + dpx * t, hy = opy + dpy * t, hz = opz + dpz * t;
                        double length = Math.sqrt(hx * hx + hy * hy + hz * hz);
                        if (length >= STATIC) {
                            bestT = t;
                            bnx = hx / length;
                            bny = hy / length;
                            bnz = hz / length;
                        }
                    }
                }
            }
        }
        if (bestT == Double.POSITIVE_INFINITY) {
            return false;
        }
        out.set(bestT, bnx, bny, bnz);
        return true;
    }

    public static final class Hit {
        public double t;
        public double nx, ny, nz;

        public void set(double t, double nx, double ny, double nz) {
            this.t = t;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
        }
    }
}