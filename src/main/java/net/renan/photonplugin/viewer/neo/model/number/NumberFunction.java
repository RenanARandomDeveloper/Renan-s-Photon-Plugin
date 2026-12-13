package net.renan.photonplugin.viewer.neo.model.number;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.CurveSegment;

import java.util.List;
import java.util.function.DoubleSupplier;

public sealed interface NumberFunction {
    static NumberFunction constant(double value) {
        return new Constant(value);
    }

    double get(double t, DoubleSupplier lerp);

    default double get(double t) {
        return get(t, () -> 0.5);
    }

    default void sampleRgba(double t, DoubleSupplier lerp, float[] out) {
        int argb = (int) Math.round(get(t, lerp));
        out[0] = ColorMath.red(argb) / 255f;
        out[1] = ColorMath.green(argb) / 255f;
        out[2] = ColorMath.blue(argb) / 255f;
        out[3] = ColorMath.alpha(argb) / 255f;
    }

    record Constant(double value) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            return value;
        }
    }

    record RandomConstant(double a, double b) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            double min = Math.min(a, b);
            double max = Math.max(a, b);
            return min + lerp.getAsDouble() * (max - min);
        }
    }

    record Color(int argb) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            return argb;
        }
    }

    record RandomColor(int argbA, int argbB) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            return ColorMath.blendArgb(argbA, argbB, (float) lerp.getAsDouble());
        }
    }

    record GradientColor(Gradient gradient) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            return gradient.getColor((float) t);
        }

        @Override
        public void sampleRgba(double t, DoubleSupplier lerp, float[] out) {
            float[] c = gradient.getRgba((float) t);
            System.arraycopy(c, 0, out, 0, 4);
        }
    }

    // A colour picked at a random position along one gradient (Photon's gradient_random_color)
    record GradientRandomColor(Gradient gradient) implements NumberFunction {
        private static float position(DoubleSupplier lerp) {
            return (float) Math.max(0.0, Math.min(1.0, lerp.getAsDouble()));
        }

        @Override
        public double get(double t, DoubleSupplier lerp) {
            return gradient.getColor(position(lerp));
        }

        @Override
        public void sampleRgba(double t, DoubleSupplier lerp, float[] out) {
            System.arraycopy(gradient.getRgba(position(lerp)), 0, out, 0, 4);
        }
    }

    record RandomGradientColor(Gradient gradientA, Gradient gradientB) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            int a = gradientA.getColor((float) t);
            int b = gradientB.getColor((float) t);
            return ColorMath.blendArgb(a, b, (float) lerp.getAsDouble());
        }

        @Override
        public void sampleRgba(double t, DoubleSupplier lerp, float[] out) {
            float[] a = gradientA.getRgba((float) t);
            float[] b = gradientB.getRgba((float) t);
            float f = (float) lerp.getAsDouble();
            for (int i = 0; i < 4; i++) {
                out[i] = a[i] + (b[i] - a[i]) * f;
            }
        }
    }

    record HdrColor(float[] a, float[] b) implements NumberFunction {
        @Override
        public double get(double t, DoubleSupplier lerp) {
            float blend = a == b ? 0f : (float) lerp.getAsDouble();
            int argb = 0;
            for (int i = 0; i < 4; i++) {
                float v = a[i] + (b[i] - a[i]) * blend;
                int ch = (int) (Math.max(0f, Math.min(1f, v)) * 255f);
                int shift = i == 3 ? 24 : 16 - 8 * i;
                argb |= ch << shift;
            }
            return argb;
        }

        @Override
        public void sampleRgba(double t, DoubleSupplier lerp, float[] out) {
            float blend = a == b ? 0f : (float) lerp.getAsDouble();
            for (int i = 0; i < 4; i++) {
                out[i] = a[i] + (b[i] - a[i]) * blend;
            }
        }
    }

    record Curve(float lower, float upper, List<CurveSegment> segments, CurveSegment.Wrap preWrap,
                 CurveSegment.Wrap postWrap) implements NumberFunction {
        public Curve(float lower, float upper, List<CurveSegment> segments) {
            this(lower, upper, segments, CurveSegment.Wrap.CLAMP, CurveSegment.Wrap.CLAMP);
        }

        @Override
        public double get(double t, DoubleSupplier lerp) {
            float curveY = CurveSegment.evaluateCurveY(segments, (float) t, preWrap, postWrap);
            return lower + (upper - lower) * curveY;
        }
    }

    // envelope: the band between the two curves (what effects saved before 2.2.12 do); otherwise the value blends
    // from curve A to curve B as Unity's "random between two curves" does
    record RandomCurve(float lower, float upper, List<CurveSegment> segmentsA, List<CurveSegment> segmentsB,
                       CurveSegment.Wrap preWrap, CurveSegment.Wrap postWrap, boolean envelope)
            implements NumberFunction {
        public RandomCurve(float lower, float upper, List<CurveSegment> segmentsA, List<CurveSegment> segmentsB) {
            this(lower, upper, segmentsA, segmentsB, CurveSegment.Wrap.CLAMP, CurveSegment.Wrap.CLAMP, false);
        }

        @Override
        public double get(double t, DoubleSupplier lerp) {
            float a = CurveSegment.evaluateCurveY(segmentsA, (float) t, preWrap, postWrap);
            float b = CurveSegment.evaluateCurveY(segmentsB, (float) t, preWrap, postWrap);
            // equal curves never drew a random value; seeded streams stay in step
            float randomY = a == b ? a : envelope
                    ? (float) (Math.min(a, b) + lerp.getAsDouble() * Math.abs(a - b))
                    : (float) (a + lerp.getAsDouble() * (b - a));
            return lower + (upper - lower) * randomY;
        }
    }
}
