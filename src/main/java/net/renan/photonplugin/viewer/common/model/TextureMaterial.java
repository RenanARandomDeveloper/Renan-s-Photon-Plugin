package net.renan.photonplugin.viewer.common.model;

public record TextureMaterial(String texture, float[] hdrColor, boolean hdrAdditive, float discardThreshold,
                              int pixelArtBits, float litParticles, int vertexColorMode) implements IMaterial {
    // How the particle colour reaches the texture (Photon Kila "vertexColor"): the other materials always multiply.
    public static final int VERTEX_MULTIPLY = 0;
    public static final int VERTEX_ALPHA_ONLY = 1;
    public static final int VERTEX_IGNORE = 2;
    public static final int VERTEX_RGB_ONLY = 3;

    public TextureMaterial(String texture, float[] hdrColor, boolean hdrAdditive, float discardThreshold,
                           int pixelArtBits, float litParticles) {
        this(texture, hdrColor, hdrAdditive, discardThreshold, pixelArtBits, litParticles, VERTEX_MULTIPLY);
    }

    public TextureMaterial(String texture, float[] hdrColor, boolean hdrAdditive, float discardThreshold,
                           int pixelArtBits) {
        this(texture, hdrColor, hdrAdditive, discardThreshold, pixelArtBits, 0f, VERTEX_MULTIPLY);
    }

    public TextureMaterial(String texture, float[] hdrColor, boolean hdrAdditive, float discardThreshold,
                           boolean pixelArt) {
        this(texture, hdrColor, hdrAdditive, discardThreshold, pixelArt ? 8 : 0, 0f, VERTEX_MULTIPLY);
    }

    // The colour the texture is tinted with for a particle of colour argb under this material's vertex-colour mode.
    public int particleColor(int argb) {
        return switch (vertexColorMode) {
            case VERTEX_ALPHA_ONLY -> (argb & 0xFF000000) | 0x00FFFFFF;
            case VERTEX_IGNORE -> 0xFFFFFFFF;
            case VERTEX_RGB_ONLY -> argb | 0xFF000000;
            default -> argb;
        };
    }

    public boolean pixelArt() {
        return pixelArtBits > 0;
    }

    public boolean lit() {
        return litParticles > 0f;
    }
}
