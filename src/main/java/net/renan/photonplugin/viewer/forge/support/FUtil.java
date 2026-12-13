package net.renan.photonplugin.viewer.forge.support;

import net.renan.photonplugin.viewer.common.math.Vec3;

public final class FUtil {
    public static final float TWO_PI = (float) (Math.PI * 2);
    // Packed light with sky and block light both at 15 (sky << 20 | block << 4).
    public static final int FULL_BRIGHT = 15728880;

    private FUtil() {
    }

    public static float lerp(float delta, float a, float b) {
        return a + delta * (b - a);
    }

    public static Vec3 rotateX(Vec3 v, float angle) {
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        float y = v.y * cos - v.z * sin;
        float z = v.y * sin + v.z * cos;
        return v.set(v.x, y, z);
    }

    public static Vec3 rotateY(Vec3 v, float angle) {
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        float x = v.x * cos + v.z * sin;
        float z = -v.x * sin + v.z * cos;
        return v.set(x, v.y, z);
    }

    public static Vec3 rotateZ(Vec3 v, float angle) {
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        float x = v.x * cos - v.y * sin;
        float y = v.x * sin + v.y * cos;
        return v.set(x, y, v.z);
    }

    public static Vec3 rotateYXY(Vec3 v, Vec3 r) {
        rotateY(v, r.y);
        rotateX(v, r.x);
        rotateY(v, r.z);
        return v;
    }

    public static Vec3 project(Vec3 a, Vec3 b) {
        float d = b.dot(b);
        if (d == 0) {
            return new Vec3(0, 0, 0);
        }
        return new Vec3(b).mul(a.dot(b) / d);
    }

    public static float max(Vec3 v) {
        return Math.max(v.x, Math.max(v.y, v.z));
    }

    public static float red(int argb) {
        return ((argb >> 16) & 0xff) / 255f;
    }

    public static float green(int argb) {
        return ((argb >> 8) & 0xff) / 255f;
    }

    public static float blue(int argb) {
        return (argb & 0xff) / 255f;
    }

    public static float alpha(int argb) {
        return ((argb >>> 24) & 0xff) / 255f;
    }

    public static int argb(float r, float g, float b, float a) {
        return (to255(a) << 24) | (to255(r) << 16) | (to255(g) << 8) | to255(b);
    }

    private static int to255(float v) {
        if (Float.isNaN(v)) {
            return 0;
        }
        return Math.max(0, Math.min(255, Math.round(v * 255f)));
    }

    public static int skyOf(int packed) {
        return Math.max(0, Math.min(15, (packed >> 20) & 0xf));
    }

    public static int blockOf(int packed) {
        return Math.max(0, Math.min(15, (packed >> 4) & 0xf));
    }

    // A random number taken the first time it is asked for, then kept.
    public static java.util.function.Supplier<Float> once(java.util.Random random) {
        return new java.util.function.Supplier<>() {
            private Float value;

            @Override
            public Float get() {
                if (value == null) {
                    value = random.nextFloat();
                }
                return value;
            }
        };
    }
}
