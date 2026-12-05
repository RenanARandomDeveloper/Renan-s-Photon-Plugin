package net.renan.photonplugin.viewer.chromium;

// Which cells of a low-resolution layer each pixel of the frame blends, and with what weight, when Java2D stretches it
// bilinearly. Java2D walks the layer in 32.32 fixed point, from a position and with a step also truncated to 32.32
// (1/step is not exact, except for powers of 2), and its weights have eight bits; exact arithmetic would give weights
// off by 1 or 2, so the page receives Java2D's own.
final class Stretch {
    private static final double TWO32 = 4294967296.0;
    private static final long HALF = 1L << 31;

    private Stretch() {
    }

    // For each pixel along one axis: first cell, second cell and the second one's weight (0..255), in 16 bits, padded
    // to four values. At the edges the layer repeats the outer cells.
    static void put(Wire wire, int pixels, int cells, int step) {
        double scale = 1.0 / step;
        long first = (long) (scale * 0.5 * TWO32);
        long advance = (long) (scale * TWO32);
        for (int i = 0; i < pixels; i++) {
            long at = first + i * advance - HALF;
            int cell = (int) (at >> 32);
            int a = Math.max(cell, 0);
            wire.putShort(a);
            wire.putShort(cell < 0 || cell + 1 >= cells ? a : cell + 1);
            wire.putShort((int) at >>> 24);
            wire.putShort(0);
        }
    }
}
