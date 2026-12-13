package net.renan.photonplugin.viewer.common.math;

import java.util.List;

public record CurveSegment(float p0x, float p0y, float c1x, float c1y, float c2x, float c2y, float p1x,
                           float p1y) {
    public static float evaluateCurveY(List<CurveSegment> segments, float x, Wrap pre, Wrap post) {
        if (segments.isEmpty()) {
            return 0f;
        }
        float first = segments.get(0).p0x;
        float last = segments.get(segments.size() - 1).p1x;
        if (x < first) {
            x = pre.wrap(x, first, last);
        } else if (x > last) {
            x = post.wrap(x, first, last);
        }
        return evaluateCurveYXAware(segments, x);
    }

    // The evaluator of the Forge-era viewer (Photon 1.x): the curve parameter is the x fraction, the handles' x is ignored
    public static float evaluateCurveY(List<CurveSegment> segments, float x) {
        if (segments.isEmpty()) {
            return 0f;
        }
        CurveSegment first = segments.get(0);
        if (x < first.p0x) {
            return first.p0y;
        }
        for (CurveSegment seg : segments) {
            if (x >= seg.p0x && x <= seg.p1x) {
                float dx = seg.p1x - seg.p0x;
                return dx <= 0 ? seg.p1y : seg.evaluateY((x - seg.p0x) / dx);
            }
        }
        CurveSegment last = segments.get(segments.size() - 1);
        return last.p1y;
    }

    // The NeoForge evaluator: handles' x bend the curve
    public static float evaluateCurveYXAware(List<CurveSegment> segments, float x) {
        if (segments.isEmpty()) {
            return 0f;
        }
        CurveSegment first = segments.get(0);
        if (x < first.p0x) {
            return first.p0y;
        }
        for (CurveSegment seg : segments) {
            if (x >= seg.p0x && x <= seg.p1x) {
                float dx = seg.p1x - seg.p0x;
                return dx <= 0 ? seg.p1y : seg.evaluateYXAware((x - seg.p0x) / dx);
            }
        }
        CurveSegment last = segments.get(segments.size() - 1);
        return last.p1y;
    }

    private static double solveParameterForX(double left, double right, double target) {
        double lo = 0.0;
        double hi = 1.0;
        double u = target;
        double eps = Math.max(1e-7, 4.0 * Math.ulp(target));
        for (int i = 0; i < 40; i++) {
            double inv = 1.0 - u;
            double uu = u * u;
            double error = 3 * inv * inv * u * left + 3 * inv * u * u * right + uu * u - target;
            if (Math.abs(error) <= eps) {
                return u;
            }
            if (error < 0.0) {
                lo = u;
            } else {
                hi = u;
            }
            double slope = 3.0 * (inv * inv * left + 2.0 * inv * u * (right - left) + uu * (1.0 - right));
            double next = slope > 1e-12 ? u - error / slope : Double.NaN;
            u = (next > lo && next < hi) ? next : 0.5 * (lo + hi);
        }
        return u;
    }

    // The Forge-era (Photon 1.x) segment evaluation, kept as it was for the Forge mode
    public float evaluateY(float t) {
        if (c1x == p0x) {
            return c1y > p0y ? p0y : p1y;
        }
        if (c2x == p1x) {
            return c2y > p1y ? p1y : p0y;
        }
        float mt = 1 - t;
        float mt2 = mt * mt;
        float t2 = t * t;
        return mt2 * mt * p0y + 3 * mt2 * t * c1y + 3 * mt * t2 * c2y + t2 * t * p1y;
    }

    // LDLib2 2.2.48.1's ExplicitCubicBezierCurve2.getY: a handle on its end point's x with a different y is a step; any
    // other handle position bends the curve (the old evaluator ignored the handles' x, which handles at exactly 1/3 and
    // 2/3 reproduce, so effects saved before are normalized to that by the data fixer)
    public float evaluateYXAware(float t) {
        if (c1x == p0x && c1y != p0y) {
            return c1y > p0y ? p0y : p1y;
        }
        if (c2x == p1x && c2y != p1y) {
            return c2y > p1y ? p1y : p0y;
        }
        if (Float.isNaN(t) || t <= 0f) {
            return p0y;
        }
        if (t >= 1f) {
            return p1y;
        }
        float dx = p1x - p0x;
        if (dx <= 0f) {
            return p1y;
        }
        double left = Math.clamp((double) (c1x - p0x) / dx, 0.0, 1.0);
        double right = Math.clamp((double) (c2x - p0x) / dx, 0.0, 1.0);
        double u = Math.abs(left - 1.0 / 3.0) <= 1e-6 && Math.abs(right - 2.0 / 3.0) <= 1e-6
                ? t
                : solveParameterForX(left, right, t);
        double inv = 1.0 - u;
        return (float) (inv * inv * inv * p0y + 3 * inv * inv * u * c1y + 3 * inv * u * u * c2y + u * u * u * p1y);
    }

    // What a curve does before its first key and after its last one (Photon's CurveWrap)
    public enum Wrap {
        CLAMP, LOOP, PING_PONG;

        public static Wrap parse(String name) {
            return switch (name) {
                case "Loop" -> LOOP;
                case "PingPong" -> PING_PONG;
                default -> CLAMP;
            };
        }

        // The x inside [first, last] that x samples; wrapping is relative to the first and last key
        public float wrap(float x, float first, float last) {
            double length = (double) last - first;
            if (this == CLAMP || !(length > 0) || !Float.isFinite(x)) {
                return x;
            }
            double t = (double) x - first;
            if (this == LOOP) {
                return (float) (first + Math.clamp(t - Math.floor(t / length) * length, 0, length));
            }
            double period = length * 2;
            double r = t - Math.floor(t / period) * period;
            return (float) (first + Math.clamp(length - Math.abs(r - length), 0, length));
        }
    }
}
