package net.renan.photonplugin.viewer.neo.model.shape;

// Photon's shape texture mask (ShapeTextureSetting): the spawn point's texture coordinate on the shape reads an
// image; a pixel under the clip threshold (in the clip channel) cancels the particle, and the pixel colour tints the
// start colour (colorAffectsParticles / alphaAffectsParticles pick which parts).
public record ShapeTexture(boolean enable, String texture, ClipChannel clipChannel, float clipThreshold,
                           boolean colorAffectsParticles, boolean alphaAffectsParticles, boolean bilinear,
                           int uvChannel) {
    public static final ShapeTexture NONE = new ShapeTexture(false, "", ClipChannel.ALPHA, 0f, true, true, true, 0);

    public boolean active() {
        return enable && texture != null && !texture.isEmpty();
    }

    public int channel() {
        return Math.max(0, Math.min(3, uvChannel));
    }

    // The ARGB multiplied into the particle's start colour, or null when the pixel clips the particle away.
    public Integer evaluate(ShapeImage image, float u, float v, boolean wrap) {
        if (!Float.isFinite(u) || !Float.isFinite(v)) {
            return null;
        }
        int argb = image.sample(u, v, bilinear, wrap);
        ClipChannel clip = clipChannel == null ? ClipChannel.ALPHA : clipChannel;
        if (Float.isFinite(clipThreshold) && clipThreshold > 0f && clip.channelByte(argb) / 255f < clipThreshold) {
            return null;
        }
        int keep = (colorAffectsParticles ? 0 : 0x00FFFFFF) | (alphaAffectsParticles ? 0 : 0xFF000000);
        return argb | keep;
    }

    public enum ClipChannel {
        RED, GREEN, BLUE, ALPHA;

        int channelByte(int argb) {
            return switch (this) {
                case RED -> (argb >>> 16) & 0xFF;
                case GREEN -> (argb >>> 8) & 0xFF;
                case BLUE -> argb & 0xFF;
                case ALPHA -> (argb >>> 24) & 0xFF;
            };
        }
    }
}
