package net.renan.photonplugin.viewer.neo.model.number;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class Gradient {
    private final List<AlphaKey> alphaKeys;
    private final List<ColorKey> colorKeys;
    private Mode mode = Mode.BLEND;

    public Gradient(List<AlphaKey> alphaKeys, List<ColorKey> colorKeys) {
        this.alphaKeys = new ArrayList<>(alphaKeys);
        this.colorKeys = new ArrayList<>(colorKeys);
        this.alphaKeys.sort(Comparator.comparingDouble(AlphaKey::t));
        this.colorKeys.sort(Comparator.comparingDouble(ColorKey::t));
        if (this.alphaKeys.isEmpty()) {
            this.alphaKeys.add(new AlphaKey(0, 1));
        }
        if (this.colorKeys.isEmpty()) {
            this.colorKeys.add(new ColorKey(0, 1, 1, 1));
        }
    }

    public static Gradient whiteOpaque() {
        return new Gradient(List.of(new AlphaKey(0, 1), new AlphaKey(1, 1)),
                List.of(new ColorKey(0, 1, 1, 1), new ColorKey(1, 1, 1, 1)));
    }

    // LDLib2's ColorUtils.color(float...) truncates (int)(v * 255); rounding would be one step brighter.
    private static int clampByte(float v) {
        return Math.max(0, Math.min(255, (int) (v * 255f)));
    }

    private static float[] oklabMix(ColorKey from, ColorKey to, float f) {
        double[] a = toOklab(toLinear(from.r()), toLinear(from.g()), toLinear(from.b()));
        double[] b = toOklab(toLinear(to.r()), toLinear(to.g()), toLinear(to.b()));
        double lightness = a[0] + (b[0] - a[0]) * f;
        double chromaA = a[1] + (b[1] - a[1]) * f;
        double chromaB = a[2] + (b[2] - a[2]) * f;
        double l = cube(lightness + 0.3963377774 * chromaA + 0.2158037573 * chromaB);
        double m = cube(lightness - 0.1055613458 * chromaA - 0.0638541728 * chromaB);
        double s = cube(lightness - 0.0894841775 * chromaA - 1.2914855480 * chromaB);
        return new float[]{
                (float) toGamma(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
                (float) toGamma(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
                (float) toGamma(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)};
    }

    private static double[] toOklab(double r, double g, double b) {
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        return new double[]{
                0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
                0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s};
    }

    // Unity's gamma-to-linear: the sRGB curve up to 1, v^2.2 above it (HDR), negatives as 0
    private static double toLinear(double v) {
        if (!(v > 0.04045)) {
            return Math.max(0, v) / 12.92;
        }
        return v < 1 ? Math.pow((v + 0.055) / 1.055, 2.4) : Math.pow(v, 2.2);
    }

    private static double toGamma(double v) {
        if (!(v > 0)) {
            return 0;
        }
        if (v <= 0.0031308) {
            return v * 12.92;
        }
        return v <= 1 ? 1.055 * Math.pow(v, 1 / 2.4) - 0.055 : Math.pow(v, 1 / 2.2);
    }

    private static double cube(double v) {
        return v * v * v;
    }

    public Gradient withMode(Mode mode) {
        Gradient copy = new Gradient(alphaKeys, colorKeys);
        copy.mode = mode == null ? Mode.BLEND : mode;
        return copy;
    }

    public int getColor(float t) {
        float a = sampleAlpha(t);
        float[] rgb = sampleColor(t);
        int ia = clampByte(a);
        int ir = clampByte(rgb[0]);
        int ig = clampByte(rgb[1]);
        int ib = clampByte(rgb[2]);
        return (ia << 24) | (ir << 16) | (ig << 8) | ib;
    }

    public float[] getRgba(float t) {
        float[] rgb = sampleColor(t);
        return new float[]{rgb[0], rgb[1], rgb[2], sampleAlpha(t)};
    }

    private float sampleAlpha(float t) {
        if (mode == Mode.FIXED) {
            // the first key at or after t, the last one past the end
            int i = 0;
            while (i < alphaKeys.size() - 1 && t > alphaKeys.get(i).t()) {
                i++;
            }
            return alphaKeys.get(i).alpha();
        }
        if (alphaKeys.size() == 1) {
            return alphaKeys.get(0).alpha();
        }
        if (t <= alphaKeys.get(0).t()) {
            return alphaKeys.get(0).alpha();
        }
        for (int i = 0; i < alphaKeys.size() - 1; i++) {
            AlphaKey k0 = alphaKeys.get(i);
            AlphaKey k1 = alphaKeys.get(i + 1);
            if (t <= k1.t()) {
                float span = k1.t() - k0.t();
                float f = span <= 1e-8f ? 1f : (t - k0.t()) / span;
                return k0.alpha() + (k1.alpha() - k0.alpha()) * f;
            }
        }
        return alphaKeys.get(alphaKeys.size() - 1).alpha();
    }

    private float[] sampleColor(float t) {
        if (mode == Mode.FIXED) {
            int i = 0;
            while (i < colorKeys.size() - 1 && t > colorKeys.get(i).t()) {
                i++;
            }
            ColorKey k = colorKeys.get(i);
            return new float[]{k.r(), k.g(), k.b()};
        }
        if (mode == Mode.PERCEPTUAL && colorKeys.size() > 1) {
            return samplePerceptual(t);
        }
        if (colorKeys.size() == 1) {
            ColorKey k = colorKeys.get(0);
            return new float[]{k.r(), k.g(), k.b()};
        }
        if (t <= colorKeys.get(0).t()) {
            ColorKey k = colorKeys.get(0);
            return new float[]{k.r(), k.g(), k.b()};
        }
        for (int i = 0; i < colorKeys.size() - 1; i++) {
            ColorKey k0 = colorKeys.get(i);
            ColorKey k1 = colorKeys.get(i + 1);
            if (t <= k1.t()) {
                float span = k1.t() - k0.t();
                float f = span <= 1e-8f ? 1f : (t - k0.t()) / span;
                return new float[]{
                        k0.r() + (k1.r() - k0.r()) * f,
                        k0.g() + (k1.g() - k0.g()) * f,
                        k0.b() + (k1.b() - k0.b()) * f};
            }
        }
        ColorKey k = colorKeys.get(colorKeys.size() - 1);
        return new float[]{k.r(), k.g(), k.b()};
    }

    private float[] samplePerceptual(float t) {
        ColorKey first = colorKeys.get(0);
        if (!(t > first.t())) {
            return new float[]{first.r(), first.g(), first.b()};
        }
        for (int i = 0; i < colorKeys.size() - 1; i++) {
            ColorKey s = colorKeys.get(i);
            ColorKey e = colorKeys.get(i + 1);
            if (t >= s.t() && t <= e.t()) {
                float f = e.t() > s.t() ? (t - s.t()) / (e.t() - s.t()) : 1f;
                // on a key: its stored value, not an Oklab round trip of it
                if (f >= 1f) {
                    return new float[]{e.r(), e.g(), e.b()};
                }
                if (f <= 0f) {
                    return new float[]{s.r(), s.g(), s.b()};
                }
                return oklabMix(s, e, f);
            }
        }
        ColorKey last = colorKeys.get(colorKeys.size() - 1);
        return new float[]{last.r(), last.g(), last.b()};
    }

    // How the gradient is evaluated between its keys (Photon GradientMode, after Unity's): linear, stepped, or
    // colour mixed in Oklab (alpha stays linear)
    public enum Mode {
        BLEND, FIXED, PERCEPTUAL;

        public static Mode parse(String name) {
            return switch (name == null ? "" : name) {
                case "Fixed" -> FIXED;
                case "PerceptualBlend" -> PERCEPTUAL;
                default -> BLEND;
            };
        }
    }

    public record AlphaKey(float t, float alpha) {
    }

    public record ColorKey(float t, float r, float g, float b) {
    }
}
