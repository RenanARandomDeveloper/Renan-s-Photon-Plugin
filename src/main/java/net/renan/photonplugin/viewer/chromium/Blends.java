package net.renan.photonplugin.viewer.chromium;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.model.BlendMode.Factor;

// Converts a BlendMode into what the GPU blend unit applies over an opaque framebuffer. Factors that depend only on
// constants (TriRaster.Plan uses blend color 0 and destination alpha 1) are resolved here, so the page only receives
// factors that WebGL2 evaluates like the CPU.
final class Blends {
    private Blends() {
    }

    // Format read by setBlend in viewer-renderer.js: [enabled, equation, source factor, destination factor].
    static String describe(BlendMode mode) {
        return "[" + mode.enableBlend() + ",\"" + mode.blendFunc() + "\",\"" + resolve(mode.srcColorFactor()) + "\",\""
                + resolve(mode.dstColorFactor()) + "\"]";
    }

    private static Factor resolve(Factor factor) {
        return switch (factor) {
            case ZERO, CONSTANT_COLOR, CONSTANT_ALPHA, ONE_MINUS_DST_ALPHA, SRC_ALPHA_SATURATE -> Factor.ZERO;
            case ONE, ONE_MINUS_CONSTANT_COLOR, ONE_MINUS_CONSTANT_ALPHA, DST_ALPHA -> Factor.ONE;
            case SRC_COLOR, ONE_MINUS_SRC_COLOR, DST_COLOR, ONE_MINUS_DST_COLOR, SRC_ALPHA, ONE_MINUS_SRC_ALPHA ->
                    factor;
        };
    }
}
