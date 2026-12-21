package net.renan.photonplugin.viewer.common.render.texture;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.model.TextureMaterial;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.*;

public final class TintCache {
    public static final float LIT_STEPS = 6f;
    // Every distinct (texture, color, brightness, light) on screen in one frame needs a tint, and a tint that is
    // evicted is made again with a new identity (which the Chromium page then receives again). So the capacity has to
    // cover a heavy frame: 3/4 of the page's 8192 tint slots (TintStore.SLOTS), leaving room for the tints a frame
    // still on its way to the page names. Memory is only spent by scenes that need it (a tint is about 4 KB).
    public static final int MAX_ENTRIES = 6144;

    private final Map<Key, Tint> tints = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Tint> eldest) {
            return size() > MAX_ENTRIES;
        }
    };
    private final Map<BufferedImage, Map<Integer, BufferedImage>> pixelated = new WeakHashMap<>();
    private final Map<BufferedImage, Source> sources = new WeakHashMap<>();

    static BufferedImage pixelate(BufferedImage base, int bits) {
        int w = base.getWidth();
        int h = base.getHeight();
        int[] src = Images.argbPixels(base);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int[] dst = ((DataBufferInt) out.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < h; y++) {
            int sy = Math.min(h - 1, (int) (((Math.floor((y + 0.5f) / h * bits) + 0.5f) / bits) * h));
            for (int x = 0; x < w; x++) {
                int sx = Math.min(w - 1, (int) (((Math.floor((x + 0.5f) / w * bits) + 0.5f) / bits) * w));
                dst[y * w + x] = src[sy * w + sx];
            }
        }
        return out;
    }

    Tint obtain(TintedTexture texture) {
        Tint known = tints.get(texture.key());
        if (known != null) {
            return known;
        }
        Tint made;
        if (texture.isSwatch()) {
            int[] solid = new int[TintedTexture.SWATCH_SIZE * TintedTexture.SWATCH_SIZE];
            Arrays.fill(solid, texture.color());
            made = Tint.plain(solid);
        } else {
            TextureMaterial tex = texture.material();
            BufferedImage base = texture.base();
            if (tex.pixelArtBits() > 0) {
                int bits = tex.pixelArtBits();
                BufferedImage source = base;
                base = pixelated.computeIfAbsent(source, k -> new HashMap<>()).computeIfAbsent(bits, b -> pixelate(source, b));
            }
            made = Tint.of(sources.computeIfAbsent(base, Source::of), tex, texture.color(), texture.brightness(),
                    texture.lit());
        }
        tints.put(texture.key(), made);
        return made;
    }

    record Key(String texture, int color, float brightness, float discard, float hdr0, float hdr1, float hdr2,
               boolean additive, int pixelBits, int litR, int litG, int litB) {
        static Key of(TextureMaterial tex, int color, float brightness, float[] lit) {
            float[] hdr = tex.hdrColor();
            return new Key(tex.texture(), color, brightness, tex.discardThreshold(), hdr[0], hdr[1], hdr[2],
                    tex.hdrAdditive(), tex.pixelArtBits(),
                    lit == null ? 0 : Math.round(lit[0] * LIT_STEPS), lit == null ? 0 : Math.round(lit[1] * LIT_STEPS),
                    lit == null ? 0 : Math.round(lit[2] * LIT_STEPS));
        }

        static Key swatch(int color) {
            return new Key(null, color, 0f, 0f, 0f, 0f, 0f, false, 0, 0, 0, 0);
        }
    }

    // A texture's tint as a per-texel function (straight ARGB in, straight ARGB out) applied by the rasterizer during
    // sampling; so a particle never needs a tinted copy of the texture (possibly 2048x2048).
    public static final class Tint {
        private static final int[] SAME_ALPHA = new int[256];
        private static final int[] SAME_RED = new int[256];
        private static final int[] SAME_GREEN = new int[256];
        private static final int[] SAME_BLUE = new int[256];

        static {
            for (int v = 0; v < 256; v++) {
                SAME_ALPHA[v] = v;
                SAME_RED[v] = v << 16;
                SAME_GREEN[v] = v << 8;
                SAME_BLUE[v] = v;
            }
        }

        public final int[] src;
        // Source alpha to tinted alpha; -1 drops the texel (transparent black).
        public final int[] alpha;
        // Per-channel tables already shifted to the final position; null when every kept texel gets the rgb color.
        public final int[] red;
        public final int[] green;
        public final int[] blue;
        public final int rgb;
        private Tint coverage;

        private Tint(int[] src, int[] alpha, int[] red, int[] green, int[] blue, int rgb) {
            this.src = src;
            this.alpha = alpha;
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.rgb = rgb;
        }

        static Tint plain(int[] argb) {
            return new Tint(argb, SAME_ALPHA, SAME_RED, SAME_GREEN, SAME_BLUE, 0);
        }

        static Tint of(Source source, TextureMaterial tex, int particleColor, float brightness, float[] lit) {
            float lr = lit == null ? 1f : 1f + lit[0];
            float lg = lit == null ? 1f : 1f + lit[1];
            float lb = lit == null ? 1f : 1f + lit[2];
            float pr = ColorMath.red(particleColor) / 255f * brightness * lr;
            float pg = ColorMath.green(particleColor) / 255f * brightness * lg;
            float pb = ColorMath.blue(particleColor) / 255f * brightness * lb;
            float pa = ColorMath.alpha(particleColor) / 255f;
            float threshold255 = tex.discardThreshold() * 255f;
            float[] hdr = tex.hdrColor();
            boolean additive = tex.hdrAdditive();

            int[] alpha = new int[256];
            for (int v = 0; v < 256; v++) {
                float outA = v * pa;
                alpha[v] = outA < threshold255 ? -1 : clamp255(outA);
            }
            if (source.palette.uniform(0f * pa < threshold255)) {
                int rgb = source.palette.rgb();
                return new Tint(source.argb, alpha, null, null, null,
                        (channelValue(rgb >> 16 & 0xFF, pr, additive, hdr[0]) << 16)
                                | (channelValue(rgb >> 8 & 0xFF, pg, additive, hdr[1]) << 8)
                                | channelValue(rgb & 0xFF, pb, additive, hdr[2]));
            }
            return new Tint(source.argb, alpha, channel(pr, additive, hdr[0], 16), channel(pg, additive, hdr[1], 8),
                    channel(pb, additive, hdr[2], 0), 0);
        }

        private static int channelValue(int v, float scale, boolean additive, float hdr) {
            float add = additive ? hdr * 255f : hdr;
            float out = v * scale;
            return clamp255(additive ? out + add : out * add);
        }

        private static int[] channel(float scale, boolean additive, float hdr, int shift) {
            int[] table = new int[256];
            for (int v = 0; v < 256; v++) {
                table[v] = channelValue(v, scale, additive, hdr) << shift;
            }
            return table;
        }

        private static int clamp255(float v) {
            return v < 0 ? 0 : (v > 255 ? 255 : (int) v);
        }

        // The same texture as only the alpha it draws, for a portal mask: every kept texel is white with that tinted
        // alpha, so what the rasterizer premultiplies is the alpha itself in all three color channels and max-blending
        // leaves in each pixel the most alpha any fragment drew there. Made once per tint.
        public Tint coverage() {
            Tint made = coverage;
            if (made == null) {
                coverage = made = new Tint(src, alpha, null, null, null, 0xFFFFFF);
            }
            return made;
        }

        public int texel(int i) {
            int s = src[i];
            int a = alpha[s >>> 24];
            if (a < 0) {
                return 0;
            }
            return red == null ? (a << 24) | rgb
                    : (a << 24) | red[(s >> 16) & 0xFF] | green[(s >> 8) & 0xFF] | blue[s & 0xFF];
        }
    }

    static final class Source {
        final int[] argb;
        final Palette palette;

        private Source(int[] argb, Palette palette) {
            this.argb = argb;
            this.palette = palette;
        }

        static Source of(BufferedImage image) {
            int[] argb = Images.argbPixels(image);
            return new Source(argb, Palette.of(argb));
        }
    }

    static final class Palette {
        private final boolean everyTexelSameColor;
        private final boolean visibleTexelsSameColor;
        private final int rgb;

        private Palette(boolean everyTexelSameColor, boolean visibleTexelsSameColor, int rgb) {
            this.everyTexelSameColor = everyTexelSameColor;
            this.visibleTexelsSameColor = visibleTexelsSameColor;
            this.rgb = rgb;
        }

        static Palette of(int[] pixels) {
            boolean visibleSeen = false;
            boolean visibleSame = true;
            int visibleRgb = 0;
            boolean allSame = pixels.length > 0;
            int firstRgb = pixels.length > 0 ? pixels[0] & 0xFFFFFF : 0;
            for (int argb : pixels) {
                int rgb = argb & 0xFFFFFF;
                if (rgb != firstRgb) {
                    allSame = false;
                }
                if ((argb >>> 24) != 0) {
                    if (!visibleSeen) {
                        visibleSeen = true;
                        visibleRgb = rgb;
                    } else if (rgb != visibleRgb) {
                        visibleSame = false;
                    }
                }
                if (!allSame && !visibleSame) {
                    break;
                }
            }
            if (allSame) {
                return new Palette(true, true, firstRgb);
            }
            return new Palette(false, visibleSame, visibleRgb);
        }

        boolean uniform(boolean transparentTexelsDiscarded) {
            return everyTexelSameColor || visibleTexelsSameColor && transparentTexelsDiscarded;
        }

        int rgb() {
            return rgb;
        }
    }
}
