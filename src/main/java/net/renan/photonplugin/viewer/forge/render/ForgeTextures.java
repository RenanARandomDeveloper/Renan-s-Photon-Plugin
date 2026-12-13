package net.renan.photonplugin.viewer.forge.render;

import java.awt.image.BufferedImage;
import java.util.Locale;

public final class ForgeTextures {
    private static final String PREFIX = "photon-forge:generated/";
    public static final String GLOW = PREFIX + "glow";
    private static final String CIRCLE = PREFIX + "circle?radius=";
    private static final int SIZE = 128;

    private ForgeTextures() {
    }

    public static String circleRef(float radius) {
        return CIRCLE + String.format(Locale.ROOT, "%.4f", radius);
    }

    // Photon 1 draws its glow and circle with shaders, so they are generated here: a white disc whose alpha fades
    // smoothly out to the radius (the glow is the circle with radius 0.5).
    public static BufferedImage image(String ref) {
        float radius;
        if (GLOW.equals(ref)) {
            radius = 0.5f;
        } else if (ref != null && ref.startsWith(CIRCLE)) {
            try {
                radius = Float.parseFloat(ref.substring(CIRCLE.length()));
            } catch (NumberFormatException e) {
                radius = 0.3f;
            }
        } else {
            radius = 0.3f;
        }
        BufferedImage img = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                float u = (x + 0.5f) / SIZE;
                float v = (y + 0.5f) / SIZE;
                float dist = (float) Math.hypot(u - 0.5f, v - 0.5f);
                float a = smoothstep(1f - dist / radius);
                int alpha = Math.max(0, Math.min(255, Math.round(a * 255f)));
                img.setRGB(x, y, (alpha << 24) | 0x00ffffff);
            }
        }
        return img;
    }

    private static float smoothstep(float x) {
        float t = Math.max(0f, Math.min(1f, x));
        return t * t * (3f - 2f * t);
    }
}
