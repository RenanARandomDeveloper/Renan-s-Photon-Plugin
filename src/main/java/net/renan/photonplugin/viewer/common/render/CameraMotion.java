package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.function.LongSupplier;

// The camera's own translation in blocks/second, measured from one rendered frame to the next like Photon's
// CameraMotion: a camera that stands still (or whose frame is drawn twice) reads zero, an orbiting one reads how fast
// it goes. A gap longer than MAX_GAP (a pause, the window out of focus) reads zero instead of a huge jump.
public final class CameraMotion {
    private static final long MAX_GAP_NANOS = 250_000_000L;
    private static final long MIN_GAP_NANOS = 1_000_000L;
    private final LongSupplier nanos;
    private Vec3 lastPosition;
    private long lastTime;
    private Vec3 velocity = new Vec3(0, 0, 0);

    public CameraMotion() {
        this(System::nanoTime);
    }

    public CameraMotion(LongSupplier nanos) {
        this.nanos = nanos;
    }

    // Call once per rendered frame; returns the velocity to give the camera for it
    public Vec3 measure(PreviewCamera camera) {
        Vec3 position = camera.position().copy();
        long now = nanos.getAsLong();
        if (lastPosition != null) {
            long gap = now - lastTime;
            if (gap >= MIN_GAP_NANOS) {
                if (gap > MAX_GAP_NANOS) {
                    velocity = new Vec3(0, 0, 0);
                } else {
                    double perSecond = 1e9 / gap;
                    velocity = new Vec3((float) ((position.x - lastPosition.x) * perSecond),
                            (float) ((position.y - lastPosition.y) * perSecond),
                            (float) ((position.z - lastPosition.z) * perSecond));
                    if (!Float.isFinite(velocity.x) || !Float.isFinite(velocity.y) || !Float.isFinite(velocity.z)) {
                        velocity = new Vec3(0, 0, 0);
                    }
                }
                lastPosition = position;
                lastTime = now;
            }
            return velocity.copy();
        }
        lastPosition = position;
        lastTime = now;
        return velocity.copy();
    }
}
