package net.renan.photonplugin.viewer.common.render.texture;

import java.awt.image.BufferedImage;
import java.util.Locale;

// Photon's "circle" custom shader baked to a texture: alpha = smoothstep(1 - dist / radius) around the quad center.
// The shader multiplies this by the vertex color, so a white texture with that alpha is exact.
public final class CircleTexture {
    public static final String PREFIX = "photon-fx:generated/circle?radius=";
    private static final int SIZE = 128;

    private CircleTexture() {
    }

    public static String ref(float radius) {
        return PREFIX + String.format(Locale.ROOT, "%.4f", radius);
    }

    public static boolean matches(String reference) {
        return reference != null && reference.startsWith(PREFIX);
    }

    public static float radiusOf(String reference) {
        try {
            return Float.parseFloat(reference.substring(PREFIX.length()));
        } catch (NumberFormatException e) {
            return 0.3f;
        }
    }

    public static BufferedImage image(float radius) {
        BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                float dist = (float) Math.hypot((x + 0.5f) / SIZE - 0.5f, (y + 0.5f) / SIZE - 0.5f);
                float t = Math.max(0f, Math.min(1f, 1f - dist / radius));
                int alpha = Math.round(t * t * (3f - 2f * t) * 255f);
                img.setRGB(x, y, alpha << 24 | 0x00ffffff);
            }
        }
        return img;
    }
}
