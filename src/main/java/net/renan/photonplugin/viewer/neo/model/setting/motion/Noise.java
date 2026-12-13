package net.renan.photonplugin.viewer.neo.model.setting.motion;

import net.renan.photonplugin.viewer.common.math.PerlinNoise;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;

public final class Noise {
    private final boolean enable;
    private final float frequency;
    private final Quality quality;
    private final boolean remapEnable;
    private final NumberFunction remapCurve;
    private final NumberFunction3 position;
    private final NumberFunction rotation;
    private final NumberFunction size;
    private final PerlinNoise generator = new PerlinNoise(0);
    // Unity-style noise: a curl field that moves, rolls and scales the particles. `legacy` (stamped on effects
    // saved before it) keeps the old per-particle noise offset, which the members above describe
    private final boolean legacy;
    private final NumberFunction3 strength;
    private final NumberFunction scrollSpeed;
    private final boolean damping;
    private final int octaves;
    private final float octaveMultiplier;
    private final float octaveScale;
    private final boolean separateAxes;
    private final NumberFunction remapCurveY;
    private final NumberFunction remapCurveZ;

    public Noise(boolean enable, float frequency, Quality quality, boolean remapEnable, NumberFunction remapCurve,
                 NumberFunction3 position, NumberFunction rotation, NumberFunction size) {
        this(enable, frequency, quality, remapEnable, remapCurve, position, rotation, size, true,
                NumberFunction3.constant(1, 1, 1), NumberFunction.constant(0), true, 1, 0.5f, 2f, false, remapCurve,
                remapCurve);
    }

    public Noise(boolean enable, float frequency, Quality quality, boolean remapEnable, NumberFunction remapCurve,
                 NumberFunction3 position, NumberFunction rotation, NumberFunction size, boolean legacy,
                 NumberFunction3 strength, NumberFunction scrollSpeed, boolean damping, int octaves,
                 float octaveMultiplier, float octaveScale, boolean separateAxes, NumberFunction remapCurveY,
                 NumberFunction remapCurveZ) {
        this.enable = enable;
        this.frequency = frequency;
        this.quality = quality;
        this.remapEnable = remapEnable;
        this.remapCurve = remapCurve;
        this.position = position;
        this.rotation = rotation;
        this.size = size;
        this.legacy = legacy;
        this.strength = strength;
        this.scrollSpeed = scrollSpeed;
        this.damping = damping;
        this.octaves = octaves;
        this.octaveMultiplier = octaveMultiplier;
        this.octaveScale = octaveScale;
        this.separateAxes = separateAxes;
        this.remapCurveY = remapCurveY;
        this.remapCurveZ = remapCurveZ;
    }

    private static float applyRemap(NumberFunction curve, float raw) {
        float u = Math.max(0f, Math.min(1f, (raw + 1f) * 0.5f));
        float mapped = (float) curve.get(u, () -> 0.0);
        return Float.isFinite(mapped) ? mapped : 0f;
    }

    public Noise with(Boolean enable, Float frequency, NumberFunction3 position, NumberFunction rotation, NumberFunction size) {
        return new Noise(enable != null ? enable : this.enable, frequency != null ? frequency : this.frequency, quality,
                remapEnable, remapCurve, position != null ? position : this.position,
                rotation != null ? rotation : this.rotation, size != null ? size : this.size, legacy, strength,
                scrollSpeed, damping, octaves, octaveMultiplier, octaveScale, separateAxes, remapCurveY, remapCurveZ);
    }

    // The module is on at all (either noise)
    public boolean enable() {
        return enable;
    }

    // On, with the legacy noise
    public boolean isLegacy() {
        return enable && legacy;
    }

    // On, moving particles through the noise field
    public boolean isField() {
        return enable && !legacy;
    }

    // What the trail retention bound reads (Photon's TrailsSetting.Runtime.sizeUpperBound)
    public NumberFunction sizeFunction() {
        return size;
    }

    public NumberFunction3 strengthFunction() {
        return strength;
    }

    public boolean damping() {
        return damping;
    }

    public float frequency() {
        return frequency;
    }

    // The remap curve when the remap is on, else null
    public NumberFunction activeRemapCurve() {
        return remapEnable && remapCurve != null ? remapCurve : null;
    }

    // What Photon's field outputs multiply by: 1 with damping, else the frequency
    public float gain() {
        return CurlNoise3D.frequencyGain(damping, frequency);
    }

    // How far the field scrolls over a step: Like Unity, a step longer than its maximum particle timestep (0.03 s) is
    // split, and the speed is sampled at the end of each piece along the emitter's duration
    public float scrollDelta(double emitterT, float dt, float durationTicks, boolean looping, java.util.function.DoubleSupplier random) {
        if (!enable || !(dt > 0f)) {
            return 0f;
        }
        int steps = Math.max(1, (int) Math.ceil(dt * 0.05f / 0.03f));
        float substep = dt / steps;
        double delta = 0;
        for (int i = 1; i <= steps; i++) {
            double t = durationTicks > 0f ? emitterT + i * substep / durationTicks : emitterT;
            t = looping ? t - Math.floor(t) : Math.min(t, 1.0);
            float value = (float) scrollSpeed.get(t, random);
            if (Float.isFinite(value)) {
                delta += value * (substep * 0.05);
            }
        }
        return (float) delta;
    }

    // The remapped field where the particle is (about [-1, 1] per axis), before the gain and the strength
    public Vec3 sampleField(Vec3 simPos, float scroll, Vec3 out) {
        CurlNoise3D.sample(quality, simPos.x + scroll, simPos.y + scroll, simPos.z + scroll, frequency, octaves,
                octaveMultiplier, octaveScale, out);
        if (remapEnable && remapCurve != null) {
            out.x = applyRemap(remapCurve, out.x);
            out.y = applyRemap(separateAxes ? remapCurveY : remapCurve, out.y);
            out.z = applyRemap(separateAxes ? remapCurveZ : remapCurve, out.z);
        }
        return out;
    }

    // The velocity the field adds at lifetime t, in blocks per tick and simulation space; it moves, never persists.
    // Unity moves a particle at twice field * strength * position amount blocks per second
    public Vec3 fieldVelocity(double t, MemRandom mem, Vec3 field) {
        Vec3 amount = position.get(t, mem.of("noise-position"));
        amount.mul(strength.get(t, mem.of("noise-strength")));
        return amount.mul(field.x, field.y, field.z).mul(2f * gain() * 0.05f);
    }

    // Roll speed in radians per second at lifetime t: field * strength * rotation amount degrees per second
    public float fieldAngularVelocity(double t, MemRandom mem, float fieldZ) {
        float degree = (float) rotation.get(t, mem.of("noise-rotation"));
        if (degree == 0f || fieldZ == 0f) {
            return 0f;
        }
        float scale = strength.get(t, mem.of("noise-strength")).z;
        return degree * scale * fieldZ * gain() * (float) (Math.PI / 180.0);
    }

    // Added to the size multiplier: field * strength * size amount
    public float fieldSizeAmount(double t, MemRandom mem, float fieldX) {
        float amount = (float) size.get(t, mem.of("noise-size"));
        if (amount == 0f || fieldX == 0f) {
            return 0f;
        }
        float scale = strength.get(t, mem.of("noise-strength")).x;
        return amount * scale * fieldX * gain();
    }

    private void setupSeed(MemRandom mem) {
        double seed = mem.getGaussian("noise-seed") * 255;
        if (generator.getSeed() != seed) {
            generator.setSeed(seed);
        }
    }

    private float sample(double t) {
        double input = t * frequency;
        double value = switch (quality) {
            case NOISE_1D -> generator.noise(input);
            case NOISE_2D -> generator.noise(input, input);
            case NOISE_3D -> generator.noise(input, input, input);
        };
        if (remapEnable) {
            value = remapCurve.get((value + 1) / 2, () -> 0.0);
        }
        return (float) value;
    }

    public Vec3 getRotationDegrees(double t, MemRandom mem) {
        setupSeed(mem);
        float degree = (float) rotation.get(t, mem.of("noise-rotation"));
        if (degree == 0) {
            return new Vec3(0, 0, 0);
        }
        float n = sample((t + 10 * mem.get("noise-rotation-degree")) * 100);
        return new Vec3(degree, 0, 0).mul(n * (float) (Math.PI * 2 / 360));
    }

    public Vec3 getSizeDelta(double t, MemRandom mem) {
        setupSeed(mem);
        float scale = (float) size.get(t, mem.of("noise-size"));
        if (scale == 0) {
            return new Vec3(0, 0, 0);
        }
        float n = sample((t + 10 * mem.get("noise-size-scale")) * 100);
        return new Vec3(scale, scale, scale).mul(n);
    }

    public Vec3 getPositionDelta(double t, MemRandom mem) {
        setupSeed(mem);
        Vec3 offset = position.get(t, mem.of("noise-position"));
        if (offset.isZero()) {
            return new Vec3(0, 0, 0);
        }
        float nx = sample((t + 10 * mem.get("noise-position-x")) * 100);
        float ny = sample((t + 10 * mem.get("noise-position-y")) * 100);
        float nz = sample((t + 10 * mem.get("noise-position-z")) * 100);
        return offset.mul(nx, ny, nz);
    }

    public enum Quality {NOISE_1D, NOISE_2D, NOISE_3D}
}
