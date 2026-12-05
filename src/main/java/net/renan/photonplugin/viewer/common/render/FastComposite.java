package net.renan.photonplugin.viewer.common.render;

import java.awt.*;
import java.awt.image.*;

// Lighting blends (SceneLighting) as a Java2D Composite for packed int surfaces: each channel becomes min(255, sum * (s
// + d) + product * round(s * d / 255)), so the three modes share a single branch-free loop.
final class FastComposite implements Composite {
    private final Mode mode;

    FastComposite(Mode mode) {
        this.mode = mode;
    }

    @Override
    public CompositeContext createContext(ColorModel srcColorModel, ColorModel dstColorModel, RenderingHints hints) {
        return new Context(mode);
    }

    enum Mode {
        ADD(1, 0),
        MULTIPLY(0, 1),
        SOFT_ADD(1, -1);

        final int sum;
        final int product;

        Mode(int sum, int product) {
            this.sum = sum;
            this.product = product;
        }
    }

    private record Context(Mode mode) implements CompositeContext {
        private static SinglePixelPackedSampleModel packed(Raster r) {
            return r.getSampleModel() instanceof SinglePixelPackedSampleModel sm && r.getDataBuffer() instanceof DataBufferInt
                    && sm.getNumBands() >= 3 ? sm : null;
        }

        private static int base(Raster r, SinglePixelPackedSampleModel sm, int y) {
            return r.getDataBuffer().getOffset() + (r.getMinY() + y - r.getSampleModelTranslateY()) * sm.getScanlineStride()
                    + (r.getMinX() - r.getSampleModelTranslateX());
        }

        private static int channel(int d, int s, int sum, int product) {
            return Math.min(sum * (s + d) + product * ((d * s + 127) / 255), 255);
        }

        @Override
        public void dispose() {
        }

        // Only the renderer's own packed int frame is drawn on; any other surface is left untouched.
        @Override
        public void compose(Raster src, Raster dstIn, WritableRaster dstOut) {
            SinglePixelPackedSampleModel ssm = packed(src);
            SinglePixelPackedSampleModel dsm = packed(dstIn);
            SinglePixelPackedSampleModel osm = packed(dstOut);
            if (ssm == null || dsm == null || osm == null) {
                return;
            }
            int[] sm = ssm.getBitMasks();
            int[] dm = dsm.getBitMasks();
            int[] om = osm.getBitMasks();
            for (int c = 0; c < 3; c++) {
                if (sm[c] != dm[c] || om[c] != dm[c]) {
                    return;
                }
            }
            int m0 = dm[0], m1 = dm[1], m2 = dm[2];
            int[] sd = ((DataBufferInt) src.getDataBuffer()).getData();
            int[] dd = ((DataBufferInt) dstIn.getDataBuffer()).getData();
            int[] od = ((DataBufferInt) dstOut.getDataBuffer()).getData();
            int sh0 = Integer.numberOfTrailingZeros(m0), sh1 = Integer.numberOfTrailingZeros(m1),
                    sh2 = Integer.numberOfTrailingZeros(m2);
            int colors = m0 | m1 | m2;
            int keep = ~colors;
            // source color that leaves the destination untouched: black adds nothing, white multiplies by one
            int neutral = mode == Mode.MULTIPLY ? colors : 0;
            int sum = mode.sum, product = mode.product;
            int w = Math.min(src.getWidth(), dstIn.getWidth());
            int h = Math.min(src.getHeight(), dstIn.getHeight());
            for (int y = 0; y < h; y++) {
                int si = base(src, ssm, y), di = base(dstIn, dsm, y), oi = base(dstOut, osm, y);
                boolean inPlace = od == dd && oi == di;
                for (int x = 0; x < w; x++) {
                    int s = sd[si + x];
                    if ((s & colors) == neutral) {
                        if (!inPlace) {
                            od[oi + x] = dd[di + x];
                        }
                        continue;
                    }
                    int d = dd[di + x];
                    int r = channel((d & m0) >>> sh0, (s & m0) >>> sh0, sum, product);
                    int g = channel((d & m1) >>> sh1, (s & m1) >>> sh1, sum, product);
                    int b = channel((d & m2) >>> sh2, (s & m2) >>> sh2, sum, product);
                    od[oi + x] = (d & keep) | (r << sh0) | (g << sh1) | (b << sh2);
                }
            }
        }
    }
}
