package net.renan.photonplugin.viewer.chromium;

// The GPU path does not draw this faithfully; the viewer falls back to the CPU rasterizer, which does.
@SuppressWarnings("serial")
public final class GpuUnsupportedException extends RuntimeException {
    public GpuUnsupportedException(String message) {
        super(message, null, false, false);
    }
}
