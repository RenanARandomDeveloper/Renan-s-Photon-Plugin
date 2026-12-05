package net.renan.photonplugin.viewer.ui;

import net.renan.photonplugin.viewer.common.render.Rasterizer;

import javax.swing.*;
import java.awt.image.BufferedImage;

// Where a viewer is shown: the Swing RenderCanvas (CPU, on every MCreator version) or the Chromium page of
// ChromiumSurface (GPU, MCreator 2026.1 on). The methods run on the event thread, except newRasterizer, called by the
// render thread.
interface PreviewSurface {
    // Values of gpuTimeMicros() that are not a time: the surface does not use the GPU, there has been no measurement
    // yet, or it uses the GPU but the browser offers no GPU timer.
    long GPU_NONE = -1;
    long GPU_PENDING = -2;
    long GPU_UNAVAILABLE = -3;

    JComponent component();

    Rasterizer newRasterizer();

    void showMessage(String text);

    void showScene();

    // Ready frame from a CPU rasterizer; null (and ignored) when the rasterizer shows its frames on its own.
    void showFrame(BufferedImage frame);

    void setPaused(boolean paused);

    // Time the GPU took in the latest frames, in microseconds, or one of the GPU_* values above.
    default long gpuTimeMicros() {
        return GPU_NONE;
    }

    // true when gpuTimeMicros() is an estimate, not a measurement from a GPU timer query.
    default boolean gpuTimeApproximate() {
        return false;
    }

    default void dispose() {
    }
}
