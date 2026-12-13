package net.renan.photonplugin.viewer.neo.parse;

import net.renan.photonplugin.viewer.common.math.CurveSegment;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.number.Gradient;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction;
import net.renan.photonplugin.viewer.neo.model.number.NumberFunction3;

import java.util.ArrayList;
import java.util.List;

public final class NumberFunctionParser {
    private NumberFunctionParser() {
    }

    public static NumberFunction parse(NbtTag tag, double fallback) {
        if (!(tag instanceof NbtTag.CompoundTag wrapper)) {
            return NumberFunction.constant(fallback);
        }
        String type = wrapper.getString("type", "constant");
        NbtTag.CompoundTag data = wrapper.getCompound("data");
        return switch (type) {
            case "constant" -> new NumberFunction.Constant(data.getFloat("number", (float) fallback));
            case "random_constant" -> new NumberFunction.RandomConstant(data.getFloat("a", 0), data.getFloat("b", 1));
            case "curve" -> parseCurve(data, "curves");
            case "random_curve" -> parseRandomCurve(data);
            case "color" -> new NumberFunction.Color(data.getInt("number", (int) fallback));
            case "random_color" ->
                    new NumberFunction.RandomColor(data.getInt("a", 0xFFFFFFFF), data.getInt("b", 0xFFFFFFFF));
            case "gradient", "hdr_gradient" -> new NumberFunction.GradientColor(
                    gradientIn(data, "gradientColor").withMode(Gradient.Mode.parse(data.getString("mode", "Blend"))));
            case "random_gradient", "hdr_random_gradient" -> new NumberFunction.RandomGradientColor(
                    gradientIn(data, "gradientColor0").withMode(Gradient.Mode.parse(data.getString("mode0", "Blend"))),
                    gradientIn(data, "gradientColor1").withMode(Gradient.Mode.parse(data.getString("mode1", "Blend"))));
            case "gradient_random_color", "hdr_gradient_random_color" -> new NumberFunction.GradientRandomColor(
                    gradientIn(data, "gradientColor").withMode(Gradient.Mode.parse(data.getString("mode", "Blend"))));
            case "hdr_color" -> {
                float[] c = parseHdrColor(data.get("color"));
                yield new NumberFunction.HdrColor(c, c);
            }
            case "hdr_random_color" ->
                    new NumberFunction.HdrColor(parseHdrColor(data.get("colorA")), parseHdrColor(data.get("colorB")));
            default -> NumberFunction.constant(fallback);
        };
    }

    public static float[] parseHdrColor(NbtTag tag) {
        float r = 1, g = 1, b = 1, a = 1, intensity = 1;
        if (tag instanceof NbtTag.CompoundTag c) {
            NbtTag.ListTag list = c.getList("color");
            r = floatAt(list, 0, 1f);
            g = floatAt(list, 1, 1f);
            b = floatAt(list, 2, 1f);
            a = floatAt(list, 3, 1f);
            intensity = c.getFloat("intensity", 1f);
        } else if (tag instanceof NbtTag.ListTag list && list.size() >= 3) {
            r = floatAt(list, 0, 1f);
            g = floatAt(list, 1, 1f);
            b = floatAt(list, 2, 1f);
            intensity = floatAt(list, 3, 1f);
        }
        intensity = Math.max(0f, intensity);
        return new float[]{r * intensity, g * intensity, b * intensity, a};
    }

    private static float floatAt(NbtTag.ListTag list, int i, float fallback) {
        if (i >= list.size()) {
            return fallback;
        }
        Float f = asFloat(list.get(i));
        return f == null ? fallback : f;
    }

    public static NumberFunction3 parse3(NbtTag tag, double fallbackX, double fallbackY, double fallbackZ) {
        if (!(tag instanceof NbtTag.ListTag list) || list.size() < 3) {
            return NumberFunction3.constant(fallbackX, fallbackY, fallbackZ);
        }
        return new NumberFunction3(
                parse(list.get(0), fallbackX),
                parse(list.get(1), fallbackY),
                parse(list.get(2), fallbackZ));
    }

    private static NumberFunction parseCurve(NbtTag.CompoundTag data, String key) {
        float lower = data.getFloat("lower", 0);
        float upper = data.getFloat("upper", 1);
        return new NumberFunction.Curve(lower, upper, parseSegments(data.getList(key)),
                CurveSegment.Wrap.parse(data.getString("preWrap", "Clamp")),
                CurveSegment.Wrap.parse(data.getString("postWrap", "Clamp")));
    }

    private static NumberFunction parseRandomCurve(NbtTag.CompoundTag data) {
        float lower = data.getFloat("lower", 0);
        float upper = data.getFloat("upper", 1);
        return new NumberFunction.RandomCurve(lower, upper, parseSegments(data.getList("curves0")),
                parseSegments(data.getList("curves1")), CurveSegment.Wrap.parse(data.getString("preWrap", "Clamp")),
                CurveSegment.Wrap.parse(data.getString("postWrap", "Clamp")), data.getBoolean("envelope", false));
    }

    private static List<CurveSegment> parseSegments(NbtTag.ListTag segmentsTag) {
        List<CurveSegment> segments = new ArrayList<>();
        for (int i = 0; i < segmentsTag.size(); i++) {
            if (segmentsTag.get(i) instanceof NbtTag.ListTag seg && seg.size() >= 8) {
                float[] v = new float[8];
                boolean ok = true;
                for (int j = 0; j < 8; j++) {
                    Float f = asFloat(seg.get(j));
                    if (f == null) {
                        ok = false;
                        break;
                    }
                    v[j] = f;
                }
                if (ok) {
                    segments.add(new CurveSegment(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7]));
                }
            }
        }
        if (segments.isEmpty()) {
            segments.add(new CurveSegment(0, 1, 0.1f, 1, 0.9f, 1, 1, 1));
        }
        return segments;
    }

    private static Float asFloat(NbtTag tag) {
        return switch (tag) {
            case NbtTag.FloatTag f -> f.value();
            case NbtTag.DoubleTag d -> (float) d.value();
            case NbtTag.IntTag i -> (float) i.value();
            case null, default -> null;
        };
    }

    // The gradient stored under key of a gradient-typed value. If the value carries data but not under that key, the
    // file uses a layout this viewer does not know, and the gradient would silently become white.
    private static Gradient gradientIn(NbtTag.CompoundTag data, String key) {
        if (!data.has(key) && !data.entries().isEmpty()) {
            ParseWarnings.warn("FX viewer: a gradient value has no \"" + key + "\" entry (found: "
                    + new java.util.TreeSet<>(data.entries().keySet())
                    + "); it is drawn as plain white and the effect colors will differ from the game");
        }
        return parseGradient(data.getCompound(key));
    }

    public static Gradient parseGradient(NbtTag.CompoundTag gradientColor) {
        List<Gradient.AlphaKey> alphaKeys = new ArrayList<>();
        for (float[] p : readPoints(gradientColor, "a", 2)) {
            alphaKeys.add(new Gradient.AlphaKey(p[0], p[1]));
        }
        List<Gradient.ColorKey> colorKeys = new ArrayList<>();
        for (float[] p : readPoints(gradientColor, "rgb", 4)) {
            colorKeys.add(new Gradient.ColorKey(p[0], p[1], p[2], p[3]));
        }
        if (alphaKeys.isEmpty() && colorKeys.isEmpty()) {
            // an empty gradient is the default; one that has data this viewer cannot read (not the flat "a"/"rgb"
            // lists) would silently turn white, so say so
            if (!gradientColor.entries().isEmpty()) {
                ParseWarnings.warn("FX viewer: a gradient has data in a format this viewer cannot read (keys: "
                        + new java.util.TreeSet<>(gradientColor.entries().keySet())
                        + "); it is drawn as plain white and the effect colors will differ from the game");
            }
            return Gradient.whiteOpaque();
        }
        return new Gradient(alphaKeys, colorKeys);
    }

    // The points of a gradient list, each width floats long (t then the values). 26.x writes one list per point
    // ([[t, a], ...]); 1.21 wrote a single flat list ([t, a, t, a, ...]) and 26.x still reads it, so both are accepted.
    private static List<float[]> readPoints(NbtTag.CompoundTag compound, String key, int width) {
        NbtTag.ListTag list = compound.getList(key);
        List<float[]> points = new ArrayList<>();
        if (list.size() > 0 && list.get(0) instanceof NbtTag.ListTag) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) instanceof NbtTag.ListTag point && point.size() >= width) {
                    float[] values = floatsOf(point, 0, width);
                    if (values != null) {
                        points.add(values);
                    }
                }
            }
            return points;
        }
        for (int i = 0; i + width <= list.size(); i += width) {
            float[] values = floatsOf(list, i, width);
            if (values != null) {
                points.add(values);
            }
        }
        return points;
    }

    private static float[] floatsOf(NbtTag.ListTag list, int from, int count) {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) {
            Float f = asFloat(list.get(from + i));
            if (f == null) {
                return null;
            }
            out[i] = f;
        }
        return out;
    }
}
