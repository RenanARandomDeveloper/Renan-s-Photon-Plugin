package net.renan.photonplugin.viewer.common.render.ground;

public record GroundForecast(float reach, int peakTick, float[] bounds) {
    public static final GroundForecast NONE = new GroundForecast(0f, -1, null);
}
