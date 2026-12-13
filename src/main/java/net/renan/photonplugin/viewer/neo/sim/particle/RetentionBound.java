package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.CurveSegment;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.motion.CurlNoise3D;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Noise;

import java.util.List;

// How long a Window-mode trail has to keep its path samples: an analytic upper bound of the trail lifetime
// (Photon's TrailsSetting.Runtime.upperBound / sizeUpperBound). A curve stays inside the hull of its control
// points, so the bound is the largest control-point value rather than a sampled guess that misses narrow peaks.
public final class RetentionBound {
    private RetentionBound() {
    }

    // A value fn never exceeds, for any t and random
    public static float upperBound(NumberFunction fn) {
        float bound;
        if (fn == null) {
            bound = 1f;
        } else if (fn instanceof NumberFunction.Constant(double value)) {
            bound = (float) value;
        } else if (fn instanceof NumberFunction.RandomConstant(double a, double b)) {
            bound = (float) Math.max(a, b);
        } else if (fn instanceof NumberFunction.Curve curve) {
            bound = curveBound(curve.lower(), curve.upper(), curve.segments(), Float.NEGATIVE_INFINITY);
        } else if (fn instanceof NumberFunction.RandomCurve rc) {
            bound = curveBound(rc.lower(), rc.upper(), rc.segmentsB(),
                    curveBound(rc.lower(), rc.upper(), rc.segmentsA(), Float.NEGATIVE_INFINITY));
        } else {
            bound = (float) fn.get(0.0, () -> 1.0);
        }
        return Float.isFinite(bound) ? Math.max(0f, bound) : 0f;
    }

    private static float curveBound(float lower, float upper, List<CurveSegment> segments, float max) {
        float range = upper - lower;
        for (CurveSegment s : segments) {
            max = Math.max(max, lower + range * s.p0y());
            max = Math.max(max, lower + range * s.c1y());
            max = Math.max(max, lower + range * s.c2y());
            max = Math.max(max, lower + range * s.p1y());
        }
        return max;
    }

    // |f| over t and random; a curve's minimum is its maximum with lower and upper negated
    static float absUpperBound(NumberFunction fn) {
        if (fn instanceof NumberFunction.Constant(double value)) {
            return (float) Math.abs(value);
        }
        if (fn instanceof NumberFunction.RandomConstant(double a, double b)) {
            return (float) Math.max(Math.abs(a), Math.abs(b));
        }
        if (fn instanceof NumberFunction.Curve curve) {
            return Math.max(curveBound(curve.lower(), curve.upper(), curve.segments(), 0f),
                    curveBound(-curve.lower(), -curve.upper(), curve.segments(), 0f));
        }
        if (fn instanceof NumberFunction.RandomCurve rc) {
            float max = curveBound(rc.lower(), rc.upper(), rc.segmentsA(), 0f);
            max = curveBound(rc.lower(), rc.upper(), rc.segmentsB(), max);
            max = curveBound(-rc.lower(), -rc.upper(), rc.segmentsA(), max);
            return curveBound(-rc.lower(), -rc.upper(), rc.segmentsB(), max);
        }
        return fn == null ? 1f : (float) Math.abs(fn.get(0.0, () -> 1.0));
    }

    private static float absUpperBound(NumberFunction3 fn) {
        return Math.max(absUpperBound(fn.x()), Math.max(absUpperBound(fn.y()), absUpperBound(fn.z())));
    }

    // The largest component a particle's size can reach over its life: the start size times the size modules' bounds.
    // The current size stays a floor (the noise-driven part is bounded analytically below)
    public static float sizeUpperBound(ParticleEmitterConfig config, Vec3 initialSize, float currentSizeMax) {
        float bound = initialSize == null ? 1f
                : Math.max(Math.abs(initialSize.x), Math.max(Math.abs(initialSize.y), Math.abs(initialSize.z)));
        Noise noise = config.noise;
        if (noise.isLegacy()) {
            // added before the size modules; the old noise sums octaves reaching about twice its amount
            NumberFunction remap = noise.activeRemapCurve();
            bound += (remap != null ? absUpperBound(remap) : 2f) * absUpperBound(noise.sizeFunction());
        }
        if (config.sizeOverLifetime.enable()) {
            bound *= absUpperBound(config.sizeOverLifetime.size());
        }
        if (config.sizeBySpeed.enable()) {
            bound *= absUpperBound(config.sizeBySpeed.size());
        }
        if (noise.isField()) {
            bound *= noiseSizeFactor(noise.sizeFunction(), noise.strengthFunction().x(), noise.damping(),
                    noise.frequency(), noise.activeRemapCurve());
        }
        return Math.max(bound, currentSizeMax);
    }

    // The most the noise module multiplies a size by: 1 + |field| * gain * |strength| * |size amount|
    public static float noiseSizeFactor(NumberFunction size, NumberFunction strength, boolean damping, float frequency,
                                        NumberFunction remap) {
        // the raw field peaks a little past 1 (see CurlNoise3D); a remap replaces it with its own value
        float field = remap != null ? absUpperBound(remap) : 2f;
        return 1f + field * CurlNoise3D.frequencyGain(damping, frequency) * absUpperBound(strength) * absUpperBound(size);
    }

    // What a trail's retention bound was computed from. A timeline replaces a function rather than editing it, so
    // comparing identities catches every change without evaluating anything
    public static final class Key {
        private Object lifetime, size, speed, noise, noiseStrength, remap;
        private float noiseGain = Float.NaN;

        public boolean changed(NumberFunction lifetime, ParticleEmitterConfig config) {
            Object size = null, speed = null, noise = null, noiseStrength = null, remap = null;
            float noiseGain = 0f;
            if (config != null) {
                if (config.sizeOverLifetime.enable()) {
                    size = config.sizeOverLifetime.size();
                }
                if (config.sizeBySpeed.enable()) {
                    speed = config.sizeBySpeed.size();
                }
                Noise n = config.noise;
                if (n.enable()) {
                    noise = n.sizeFunction();
                    remap = n.activeRemapCurve();
                    noiseGain = n.isLegacy() ? -1f : n.gain();
                    if (!n.isLegacy()) {
                        noiseStrength = n.strengthFunction();
                    }
                }
            }
            if (lifetime == this.lifetime && size == this.size && speed == this.speed && noise == this.noise
                    && noiseStrength == this.noiseStrength && remap == this.remap
                    && Float.compare(noiseGain, this.noiseGain) == 0) {
                return false;
            }
            this.lifetime = lifetime;
            this.size = size;
            this.speed = speed;
            this.noise = noise;
            this.noiseStrength = noiseStrength;
            this.remap = remap;
            this.noiseGain = noiseGain;
            return true;
        }
    }
}
