package net.renan.photonplugin.viewer.common.render;

import java.awt.geom.AffineTransform;

// Decisions Java2D makes before drawing a single pixel of g2.clip(triangle); g2.drawImage(texture, transform, null),
// shared by all rasterizers so each one reproduces them instead of approximating them.
public final class Placement {
    private Placement() {
    }

    // Java2D path adjustment for a clip vertex (ShapeSpanIterator): the pixel-center rule now sees each vertex at
    // floor(v + 0.25) + 0.25.
    public static float snap(float v) {
        return (float) Math.floor(v + 0.25f) + 0.25f;
    }

    private static boolean close(int i, double d) {
        return Math.abs(d - i) < 1e-4;
    }

    // Integer position {ix, iy} when Java2D would draw this placement as a simple 1:1 blit; otherwise null. The blit
    // hands straight texels to the blend; sampled placement hands premultiplied ones.
    public static int[] blitOffset(AffineTransform at, int tw, int th, boolean bilinear) {
        int type = at.getType();
        if (type == AffineTransform.TYPE_IDENTITY || type == AffineTransform.TYPE_TRANSLATION) {
            double tx = at.getTranslateX(), ty = at.getTranslateY();
            int ix = (int) Math.floor(tx + 0.5), iy = (int) Math.floor(ty + 0.5);
            if (!bilinear || (close(ix, tx) && close(iy, ty))) {
                return new int[]{ix, iy};
            }
        } else if ((type & (AffineTransform.TYPE_FLIP | AffineTransform.TYPE_MASK_ROTATION
                | AffineTransform.TYPE_GENERAL_TRANSFORM)) == 0) {
            double[] co = {0, 0, tw, th};
            at.transform(co, 0, co, 0, 2);
            return scaleOrCopy(co, tw, th, bilinear);
        } else {
            double[] co = {0, 0, tw, th, 0, th};
            at.transform(co, 0, co, 0, 3);
            if (Math.abs(co[0] - co[4]) < 1e-4 && Math.abs(co[3] - co[5]) < 1e-4) {
                return scaleOrCopy(co, tw, th, bilinear);
            }
        }
        return null;
    }

    // tryCopyOrScale: a 1:1 image-to-device mapping is a simple blit at the rounded position.
    private static int[] scaleOrCopy(double[] co, int tw, int th, boolean bilinear) {
        double dx1 = co[0], dy1 = co[1], dx2 = co[2], dy2 = co[3];
        if (dx1 < Integer.MIN_VALUE || dx1 > Integer.MAX_VALUE || dy1 < Integer.MIN_VALUE || dy1 > Integer.MAX_VALUE
                || dx2 < Integer.MIN_VALUE || dx2 > Integer.MAX_VALUE || dy2 < Integer.MIN_VALUE
                || dy2 > Integer.MAX_VALUE) {
            return null;
        }
        if (close(tw, dx2 - dx1) && close(th, dy2 - dy1)) {
            int ix = (int) Math.floor(dx1 + 0.5), iy = (int) Math.floor(dy1 + 0.5);
            if (!bilinear || (close(ix, dx1) && close(iy, dy1))) {
                return new int[]{ix, iy};
            }
        }
        return null;
    }
}
