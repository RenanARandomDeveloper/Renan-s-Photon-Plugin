package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.math.Vec3;

public final class PreviewCamera {
    public static final float NEAR_PLANE = 0.05f;
    private static final float MAX_DISTANCE = 2000f;
    private static final float EASE = 0.18f;
    private final Vec3 target = new Vec3(0, 0.5f, 0);
    private final float focalLength = 900f;
    private final Vec3 goalTarget = new Vec3();
    private float yaw = (float) Math.toRadians(35);
    private float pitch = (float) Math.toRadians(20);
    private float distance = 4f;
    private float[] frameBounds;
    private boolean framePending;
    private float goalDistance = 4f;
    private int viewWidth = 960;
    private int viewHeight = 640;
    private volatile Basis basis;
    private volatile int revision;
    // The camera's own movement in blocks per second, measured by the preview from one frame to the next (Camera
    // Velocity Scale of stretched billboards reads it)
    private volatile Vec3 velocity = new Vec3(0, 0, 0);

    public PreviewCamera() {
    }

    private PreviewCamera(PreviewCamera other) {
        target.set(other.target);
        goalTarget.set(other.goalTarget);
        yaw = other.yaw;
        pitch = other.pitch;
        distance = other.distance;
        frameBounds = other.frameBounds;
        framePending = other.framePending;
        goalDistance = other.goalDistance;
        viewWidth = other.viewWidth;
        viewHeight = other.viewHeight;
        basis = other.basis;
        revision = other.revision;
        velocity = other.velocity;
    }

    public Vec3 velocity() {
        return velocity;
    }

    public void setVelocity(Vec3 velocity) {
        this.velocity = velocity == null ? new Vec3(0, 0, 0) : velocity.copy();
    }

    public synchronized PreviewCamera snapshot() {
        return new PreviewCamera(this);
    }

    public int revision() {
        return revision;
    }

    private void invalidate() {
        basis = null;
        revision++;
    }

    public float focalLength() {
        return focalLength;
    }

    public synchronized float yawRadians() {
        return yaw;
    }

    private Basis basis() {
        Basis b = basis;
        if (b == null) {
            synchronized (this) {
                b = basis;
                if (b == null) {
                    Vec3 position = new Vec3(
                            target.x + distance * (float) (Math.cos(pitch) * Math.sin(yaw)),
                            target.y + distance * (float) Math.sin(pitch),
                            target.z + distance * (float) (Math.cos(pitch) * Math.cos(yaw)));
                    Vec3 forward = new Vec3(target).sub(position).normalize();
                    Vec3 right = Vec3.cross(forward, new Vec3(0, 1, 0)).normalize();
                    Vec3 up = Vec3.cross(right, forward).normalize();
                    basis = b = new Basis(position, forward, right, up);
                }
            }
        }
        return b;
    }

    public Vec3 position() {
        return basis().position.copy();
    }

    public Vec3 forward() {
        return basis().forward.copy();
    }

    public Vec3 right() {
        return basis().right.copy();
    }

    public Vec3 up() {
        return basis().up.copy();
    }

    // User gestures (orbit, zoom, pan) cancel the pending automatic framing. Pitch is limited to +-89 degrees and zoom
    // to between 0.3 and MAX_DISTANCE.
    public synchronized void orbit(float dYawPixels, float dPitchPixels) {
        framePending = false;
        yaw += dYawPixels * 0.008f;
        pitch += dPitchPixels * 0.008f;
        float limit = (float) Math.toRadians(89);
        pitch = Math.max(-limit, Math.min(limit, pitch));
        invalidate();
    }

    public synchronized void zoom(float notches) {
        framePending = false;
        distance = (float) (distance * Math.pow(1.12f, notches));
        distance = Math.max(0.3f, Math.min(MAX_DISTANCE, distance));
        invalidate();
    }

    public synchronized void pan(float dxPixels, float dyPixels) {
        framePending = false;
        float scale = distance * 0.0015f;
        Vec3 r = right();
        Vec3 u = up();
        target.add(r.mul(-dxPixels * scale));
        target.add(u.mul(dyPixels * scale));
        invalidate();
    }

    // Asks to frame the given box; the camera only moves in applyPendingFrame. With null it goes back to the default
    // view.
    public synchronized void frame(float[] bounds) {
        frameBounds = bounds == null ? null : bounds.clone();
        framePending = frameBounds != null;
        if (frameBounds == null) {
            resetView();
        }
    }

    // Stores the view size and, if a framing is pending, moves the camera toward the computed target and distance by an
    // EASE factor on each call, finishing when it is close enough.
    public synchronized void applyPendingFrame(int width, int height) {
        if (width > 0 && height > 0) {
            viewWidth = width;
            viewHeight = height;
        }
        if (framePending && width > 0 && height > 0) {
            computeGoal();
            target.add(new Vec3(goalTarget).sub(target).mul(EASE));
            distance *= (float) Math.pow(goalDistance / distance, EASE);
            if (new Vec3(goalTarget).sub(target).length() < 0.002f * goalDistance
                    && Math.abs(goalDistance / distance - 1f) < 0.005f) {
                framePending = false;
                target.set(goalTarget);
                distance = goalDistance;
            }
            invalidate();
        }
    }

    public synchronized boolean isAnimating() {
        return framePending;
    }

    private void computeGoal() {
        float[] b = frameBounds;
        float dx = b[3] - b[0];
        float dy = b[4] - b[1];
        float dz = b[5] - b[2];
        float radius = Math.max(0.5f, 0.5f * (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
        float t = Math.min(viewWidth, viewHeight) * 0.5f / focalLength;
        float fit = radius * (float) Math.sqrt(1 + t * t) / t * 1.1f;
        goalTarget.set((b[0] + b[3]) * 0.5f, (b[1] + b[4]) * 0.5f, (b[2] + b[5]) * 0.5f);
        goalDistance = Math.max(2f, Math.min(MAX_DISTANCE, fit));
    }

    public synchronized void resetView() {
        yaw = (float) Math.toRadians(35);
        pitch = (float) Math.toRadians(20);
        if (frameBounds != null) {
            framePending = false;
            computeGoal();
            target.set(goalTarget);
            distance = goalDistance;
        } else {
            distance = 4f;
            target.set(0, 0.5f, 0);
        }
        invalidate();
    }

    public Projected project(Vec3 worldPos, int viewWidth, int viewHeight) {
        Basis b = basis();
        float rx = worldPos.x - b.position.x;
        float ry = worldPos.y - b.position.y;
        float rz = worldPos.z - b.position.z;
        float depth = rx * b.forward.x + ry * b.forward.y + rz * b.forward.z;
        if (depth < NEAR_PLANE) {
            return null;
        }
        float camX = rx * b.right.x + ry * b.right.y + rz * b.right.z;
        float camY = rx * b.up.x + ry * b.up.y + rz * b.up.z;
        float screenScale = focalLength / depth;
        return new Projected(viewWidth / 2f + camX * screenScale, viewHeight / 2f - camY * screenScale, depth, screenScale);
    }

    public float depthOf(Vec3 worldPos) {
        Basis b = basis();
        return (worldPos.x - b.position.x) * b.forward.x + (worldPos.y - b.position.y) * b.forward.y
                + (worldPos.z - b.position.z) * b.forward.z;
    }

    public record Projected(float x, float y, float depth, float scale) {
    }

    private record Basis(Vec3 position, Vec3 forward, Vec3 right, Vec3 up) {
    }
}
