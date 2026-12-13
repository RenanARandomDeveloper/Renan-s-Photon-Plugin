package net.renan.photonplugin.viewer.neo.model.shape;

// The pixels of a shape texture mask (Photon's ShapeTextureCache.ImageData): ARGB, row 0 on top, sampled by (u, v)
// with v running down the image.
public final class ShapeImage {
    public final int width;
    public final int height;
    private final int[] argb;

    public ShapeImage(int width, int height, int[] argb) {
        if (width <= 0 || height <= 0 || (long) width * height > argb.length) {
            throw new IllegalArgumentException("Invalid image dimensions: " + width + "x" + height);
        }
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    private static int floor(float v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private static float wrap01(float x) {
        float f = x - floor(x);
        return f < 0f ? f + 1f : f;
    }

    private static int floorMod(int a, int n) {
        int m = a % n;
        return m < 0 ? m + n : m;
    }

    private static int channel(int c00, int c10, int c01, int c11, int shift, float w00, float w10, float w01,
                               float w11) {
        float value = ((c00 >>> shift) & 0xFF) * w00 + ((c10 >>> shift) & 0xFF) * w10
                + ((c01 >>> shift) & 0xFF) * w01 + ((c11 >>> shift) & 0xFF) * w11;
        return clamp(Math.round(value), 0, 255);
    }

    private static int bilerp(int c00, int c10, int c01, int c11, float tx, float ty) {
        float w00 = (1f - tx) * (1f - ty);
        float w10 = tx * (1f - ty);
        float w01 = (1f - tx) * ty;
        float w11 = tx * ty;
        return (channel(c00, c10, c01, c11, 24, w00, w10, w01, w11) << 24)
                | (channel(c00, c10, c01, c11, 16, w00, w10, w01, w11) << 16)
                | (channel(c00, c10, c01, c11, 8, w00, w10, w01, w11) << 8)
                | channel(c00, c10, c01, c11, 0, w00, w10, w01, w11);
    }

    public int sample(float u, float v, boolean bilinear, boolean wrap) {
        if (!Float.isFinite(u) || !Float.isFinite(v)) {
            return 0;
        }
        float su = wrap ? wrap01(u) : clamp(u, 0f, 1f);
        float sv = wrap ? wrap01(v) : clamp(v, 0f, 1f);
        float fx = su * width;
        float fy = sv * height;
        if (!bilinear) {
            int ix = wrap ? floorMod(floor(fx), width) : clamp(floor(fx), 0, width - 1);
            int iy = wrap ? floorMod(floor(fy), height) : clamp(floor(fy), 0, height - 1);
            return argb[iy * width + ix];
        }
        float px = fx - 0.5f;
        float py = fy - 0.5f;
        int x0 = floor(px);
        int y0 = floor(py);
        float tx = px - x0;
        float ty = py - y0;
        int ix0 = wrap ? floorMod(x0, width) : clamp(x0, 0, width - 1);
        int ix1 = wrap ? floorMod(x0 + 1, width) : clamp(x0 + 1, 0, width - 1);
        int iy0 = wrap ? floorMod(y0, height) : clamp(y0, 0, height - 1);
        int iy1 = wrap ? floorMod(y0 + 1, height) : clamp(y0 + 1, 0, height - 1);
        return bilerp(argb[iy0 * width + ix0], argb[iy0 * width + ix1], argb[iy1 * width + ix0],
                argb[iy1 * width + ix1], tx, ty);
    }
}
