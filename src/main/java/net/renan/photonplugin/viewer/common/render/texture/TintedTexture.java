package net.renan.photonplugin.viewer.common.render.texture;

import net.renan.photonplugin.viewer.common.model.TextureMaterial;

import java.awt.image.BufferedImage;

// A texture with its color applied. The tinted pixels come from the TintCache and are only worked out the first time
// tint() is called. A swatch is a small flat texture of one color, used when there is no image.
public final class TintedTexture {
    static final int SWATCH_SIZE = 8;

    private final TintCache cache;
    private final TintCache.Key key;
    private final BufferedImage base;
    private final TextureMaterial material;
    private final int color;
    private final float brightness;
    private final float[] lit;
    private final boolean blurred;
    private final int width;
    private final int height;
    private TintCache.Tint tint;

    private TintedTexture(TintCache cache, TintCache.Key key, BufferedImage base, TextureMaterial material, int color,
                          float brightness, float[] lit, boolean blurred, int width, int height, TintCache.Tint tint) {
        this.cache = cache;
        this.key = key;
        this.base = base;
        this.material = material;
        this.color = color;
        this.brightness = brightness;
        this.lit = lit;
        this.blurred = blurred;
        this.width = width;
        this.height = height;
        this.tint = tint;
    }

    public static TintedTexture textured(TintCache cache, BufferedImage base, TextureMaterial material, int color,
                                         float brightness, float[] lit, boolean blurred) {
        return new TintedTexture(cache, TintCache.Key.of(material, color, brightness, lit), base, material, color,
                brightness, lit, blurred, base.getWidth(), base.getHeight(), null);
    }

    public static TintedTexture swatch(TintCache cache, int color) {
        return new TintedTexture(cache, TintCache.Key.swatch(color), null, null, color, 0f, null, false, SWATCH_SIZE,
                SWATCH_SIZE, null);
    }

    public static TintedTexture of(int[] argb, int width, int height, boolean blurred) {
        return new TintedTexture(null, null, null, null, 0, 0f, null, blurred, width, height,
                TintCache.Tint.plain(argb));
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public boolean blurred() {
        return blurred;
    }

    public TintCache.Tint tint() {
        if (tint == null) {
            tint = cache.obtain(this);
        }
        return tint;
    }

    TintCache.Key key() {
        return key;
    }

    boolean isSwatch() {
        return material == null;
    }

    BufferedImage base() {
        return base;
    }

    TextureMaterial material() {
        return material;
    }

    int color() {
        return color;
    }

    float brightness() {
        return brightness;
    }

    float[] lit() {
        return lit;
    }
}
