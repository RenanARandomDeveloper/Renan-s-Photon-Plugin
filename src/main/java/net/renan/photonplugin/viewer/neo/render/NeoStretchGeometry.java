package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.Vec3;

// Port of Photon's StretchedBillboardGeometry: Unity's velocity-stretched billboard, classic and freeform.
// Sizes are Unity's (a Photon size doubled), the velocity is in blocks/second, and `p` is the particle relative to the
// eye. The quad is a parallelogram in general, so it comes out as a centre plus two half axes (corner = c + cx*X + cy*Y).
final class NeoStretchGeometry {
    private NeoStretchGeometry() {
    }

    // m00: the projection's horizontal scale (for Max Particle Size); maxParticleSize: viewport-width fraction, <= 0 = no limit.
    static Quad unity(Vec3 p, Vec3 forward, Vec3 up, float m00, Vec3 velocity, float ux, float uy, Vec3 scale,
                      float roll, float lengthScale, float velocityScale, float maxParticleSize, boolean freeform,
                      boolean rotateWithStretch, Vec3 pivot) {
        Vec3 offset = new Vec3();
        Vec3 axisX = new Vec3();
        Vec3 axisY = new Vec3();
        float speed = velocity.length();
        // a particle at rest has no direction to stretch along: Unity draws nothing
        if (speed > 0 && Float.isFinite(speed)) {
            Vec3 d = new Vec3(velocity).mul(1f / speed);
            float depth = forward.dot(p);
            float viewportWidth = Math.abs(m00) > 0 ? 2 * Math.abs(depth) / Math.abs(m00) : Float.MAX_VALUE;
            float cap = maxParticleSize > 0 ? viewportWidth * maxParticleSize : Float.POSITIVE_INFINITY;
            float scaledY = uy * Math.abs(scale.x);
            float length = Math.fma(scaledY, lengthScale, speed * velocityScale);
            if (Float.isFinite(length)) {
                if (freeform) {
                    freeform(offset, axisX, axisY, p, forward, up, d, ux, uy, scale, cap, length, roll,
                            rotateWithStretch, pivot);
                } else if (length != 0) {
                    classic(offset, axisX, axisY, p, forward, up, d, scale, ux, cap, scaledY, depth, length, pivot);
                } else {
                    offset.set(d).mul(2 * scaledY * pivot.y);
                }
            }
        }
        return new Quad(offset, axisX, axisY);
    }

    // The quad is built around the velocity: its length runs along it, its width faces the eye.
    private static void classic(Vec3 offset, Vec3 axisX, Vec3 axisY, Vec3 p, Vec3 forward, Vec3 up, Vec3 d,
                                Vec3 scale, float ux, float cap, float scaledY, float depth, float length,
                                Vec3 pivot) {
        Vec3 side = new Vec3(d).mul(depth);
        fma(side, -d.dot(forward), p);
        side = Vec3.cross(forward, side);
        if (side.lengthSquared() > 0) {
            side.normalize();
        }
        Vec3 right = Vec3.cross(up, forward);
        float horizontal = side.dot(right) * scale.x;
        float vertical = side.dot(up) * scale.y;
        float sideScale = (float) Math.sqrt(horizontal * horizontal + vertical * vertical);
        float width = sideScale > 0 ? Math.min(Math.abs(ux), cap / sideScale) : Math.abs(ux);
        side.set(right).mul(horizontal);
        fma(side, vertical, up);
        side.mul(Math.copySign(width, length));
        // the particle sits at the head; pivot.y moves it along the velocity by the unstretched size
        offset.set(d).mul(-0.5f * length + 2 * scaledY * pivot.y);
        fma(offset, -pivot.x, side);
        axisX.set(d).mul(0.5f * length);
        axisY.set(side).mul(-0.5f);
    }

    // The camera-facing quad, deformed along the velocity, so it keeps its width when coming at the eye.
    private static void freeform(Vec3 offset, Vec3 axisX, Vec3 axisY, Vec3 p, Vec3 forward, Vec3 up, Vec3 d,
                                 float ux, float uy, Vec3 scale, float cap, float length, float roll,
                                 boolean rotateWithStretch, Vec3 pivot) {
        Vec3 n = new Vec3(p);
        if (n.lengthSquared() > 0) {
            n.normalize();
        } else {
            n.set(forward);
        }
        Vec3 facingU = Vec3.cross(up, n);
        if (facingU.lengthSquared() > 0) {
            facingU.normalize();
        }
        Vec3 facingV = Vec3.cross(facingU, n);
        Vec3 u = new Vec3();
        if (rotateWithStretch) {
            float x = d.dot(facingU);
            float y = -d.dot(facingV);
            if (x == 0) {
                u.set(facingV);
            } else {
                // Unity scales the sine by scale.y and recovers the cosine's sign from the quadrant
                float planar = (float) Math.sqrt(x * x + y * y);
                float sine = Math.max(-1f, Math.min(1f, scale.y * y / planar));
                float cosine = Math.copySign((float) Math.sqrt(1 - sine * sine), x);
                u.set(facingU).mul(-cosine);
                fma(u, sine, facingV);
            }
        } else {
            u.set(facingU);
        }
        Vec3 v = Vec3.cross(u, n);
        float cosine = (float) Math.cos(roll);
        float sine = (float) Math.sin(roll);
        float deform = (uy == 0 ? 0 : Math.abs(length / uy)) - 1;

        axisX.set(u).mul(cosine);
        fma(axisX, sine, v);
        axisX.mul(ux);
        axisY.set(v).mul(cosine);
        fma(axisY, -sine, u);
        axisY.mul(uy);
        if (scale.x != 1 || scale.y != 1) {
            scalePlane(axisX, facingU, facingV, scale);
            scalePlane(axisY, facingU, facingV, scale);
        }
        float width = axisX.length();
        float ratio = width > cap ? cap / width : 1;
        fma(axisX, deform * axisX.dot(d), d);
        fma(axisY, deform * axisY.dot(d), d);
        offset.set(n);
        fma(offset, deform * n.dot(d), d);
        offset.mul(pivot.z * ux * scale.x);
        fma(offset, pivot.x, axisX);
        fma(offset, -pivot.y, axisY);
        axisX.mul(-0.5f * ratio);
        axisY.mul(-0.5f * ratio);
    }

    private static void scalePlane(Vec3 axis, Vec3 u, Vec3 v, Vec3 scale) {
        float x = axis.dot(u) * scale.x;
        float y = axis.dot(v) * scale.y;
        axis.set(u).mul(x);
        fma(axis, y, v);
    }

    // dst += a * b
    private static void fma(Vec3 dst, float a, Vec3 b) {
        dst.x = Math.fma(a, b.x, dst.x);
        dst.y = Math.fma(a, b.y, dst.y);
        dst.z = Math.fma(a, b.z, dst.z);
    }

    // `center` is the offset to add to the particle position; axisX/axisY are the world half axes (zero = draw nothing).
    record Quad(Vec3 center, Vec3 axisX, Vec3 axisY) {
        boolean degenerate() {
            return axisX.lengthSquared() == 0f || axisY.lengthSquared() == 0f;
        }
    }
}
