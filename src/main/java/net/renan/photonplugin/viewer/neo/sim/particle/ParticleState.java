package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;
import net.renan.photonplugin.viewer.neo.sim.SpawnFrame;
import net.renan.photonplugin.viewer.neo.sim.collision.ContactMemory;

import java.util.Random;

public final class ParticleState {
    public final Vec3 basePos = new Vec3();
    public final Vec3 storedVelocity = new Vec3();
    public final Vec3 position = new Vec3();
    public final Vec3 velocity = new Vec3();
    public final Vec3 initialSize = new Vec3(1, 1, 1);
    public final Vec3 currentSize = new Vec3(1, 1, 1);
    public final Vec3 initialRotationRad = new Vec3();
    public final Vec3 currentRotationRad = new Vec3();
    // Angular-velocity rotation integrated over the particle's life (radians); the outer one is for a rotation over
    // lifetime in World/Custom space, which turns the particle around the space's axes instead of its own
    public final Vec3 accumRotRad = new Vec3();
    public final Vec3 accumOuterRotRad = new Vec3();
    public final Vec3 accumOuterRotPrevRad = new Vec3();
    public final MemRandom mem;
    // The same, in the simulation space (before the space's matrix): what a trail that follows the space records
    public final Vec3 simPosition = new Vec3();
    // The noise field where this particle stood when its last step began, and the velocity (blocks per tick, simulation
    // space) it moved it by
    public final Vec3 noiseField = new Vec3();
    public final Vec3 noiseVelocity = new Vec3();
    // Snapshot of the previous tick (Photon's "origin" fields: localXo, sizeXo, rotationXo, ro/go/bo/ao). Drawing
    // interpolates it with the current state by the frame's partial tick.
    private final Vec3 originPosition = new Vec3();
    private final Vec3 originSimPosition = new Vec3();
    private final Vec3 originSize = new Vec3(1, 1, 1);
    private final Vec3 originRotationRad = new Vec3();
    public SpawnFrame frame;
    public float age;
    public float lifetime;
    public float delay;
    public int initialColor = 0xFFFFFFFF;
    public int currentColor = 0xFFFFFFFF;
    public boolean removed;
    public UvRect currentUv = UvRect.FULL;
    public int blockLight = 15;
    public int skyLight = 15;
    public boolean collided;
    float t;
    // Age at which a cyclic (or infinite) particle dies once its emitter winds down; negative while it is not ending.
    float endAge = -1f;
    boolean isFirstCollision;
    int contactAxes;
    long contactTarget = -1;
    long[] triggers;
    int triggerCount;
    // the Triggers module's own bookkeeping: the colliders the particle was inside at the last tick, and where it was
    long[] moduleTriggers = new long[0];
    int moduleTriggerCount;
    boolean hasTriggerPrev;
    double triggerPrevX, triggerPrevY, triggerPrevZ;
    byte stuckKind = -1;
    long stuckKey;
    float stuckX, stuckY, stuckZ, stuckNx, stuckNy, stuckNz, stuckHx, stuckHy, stuckHz;
    int bounces, impacts;
    int serial;
    private ContactMemory reportedTargets;
    private int spawnSequence;
    private int originColor = 0xFFFFFFFF;

    public ParticleState(Random random) {
        this.mem = new MemRandom(random);
    }

    public float t() {
        return t;
    }

    // Stores the current position, size, rotation and color as the "previous tick" state. Called once at the start of
    // every tick and when the particle is born.
    public void syncOrigin() {
        originPosition.set(position);
        originSimPosition.set(simPosition);
        originSize.set(currentSize);
        originRotationRad.set(currentRotationRad);
        originColor = currentColor;
    }

    // Like Photon's getSimPosWithoutNoise, a removed particle no longer interpolates: it stays where it ended.
    public Vec3 positionAt(float partial) {
        return removed ? position.copy() : originPosition.copy().lerp(position, partial);
    }

    public Vec3 simPositionAt(float partial) {
        return removed ? simPosition.copy() : originSimPosition.copy().lerp(simPosition, partial);
    }

    public Vec3 sizeAt(float partial) {
        return originSize.copy().lerp(currentSize, partial);
    }

    public Vec3 rotationRadAt(float partial) {
        return originRotationRad.copy().lerp(currentRotationRad, partial);
    }

    public int colorAt(float partial) {
        return originColor == currentColor ? currentColor : ColorMath.blendArgb(originColor, currentColor, partial);
    }

    // Normalized life at the drawn instant: the tick's t advanced by partial / lifetime (Photon's getT(partialTicks)).
    public float tAt(float partial) {
        if (lifetime <= 0f) {
            return Math.max(0f, Math.min(t, 1f));
        }
        return Math.max(0f, Math.min(t + partial / lifetime, 1f));
    }

    public float speedBlocksPerSecond() {
        return velocity.length() * 20f;
    }

    public float maxSizeComponent() {
        return Math.max(currentSize.x, Math.max(currentSize.y, currentSize.z));
    }

    ContactMemory reportedTargets() {
        if (reportedTargets == null) {
            reportedTargets = new ContactMemory();
        }
        return reportedTargets;
    }

    long nextSpawnOrder() {
        return ((long) serial << 20) | (spawnSequence++ & 0xFFFFF);
    }
}
