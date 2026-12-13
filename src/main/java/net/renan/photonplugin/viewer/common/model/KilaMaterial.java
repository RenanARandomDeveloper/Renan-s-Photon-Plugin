package net.renan.photonplugin.viewer.common.model;

import java.util.List;

public record KilaMaterial(String texture, int colorMode, float[] tint, float[] emission, float intensity,
                           float alpha, float alphaSharpen, float alphaClip, String blend, float additive,
                           boolean slotRenderState, boolean doubleSided, boolean depthTest, boolean projection,
                           float litIntensity, int flipColumns, int flipRows, int flipStart,
                           List<String> unsupportedModules, int vertexColorMode) implements IMaterial {
    public KilaMaterial(String texture, int colorMode, float[] tint, float[] emission, float intensity,
                        float alpha, float alphaSharpen, float alphaClip, String blend, float additive,
                        boolean slotRenderState, boolean doubleSided, boolean depthTest, boolean projection,
                        float litIntensity, int flipColumns, int flipRows, int flipStart,
                        List<String> unsupportedModules) {
        this(texture, colorMode, tint, emission, intensity, alpha, alphaSharpen, alphaClip, blend, additive,
                slotRenderState, doubleSided, depthTest, projection, litIntensity, flipColumns, flipRows, flipStart,
                unsupportedModules, TextureMaterial.VERTEX_MULTIPLY);
    }

    public RenderStateHint renderState() {
        if (slotRenderState) {
            return null;
        }
        return new RenderStateHint(RenderStateHint.blendOf(blend, additive), !doubleSided, depthTest && !projection);
    }
}
