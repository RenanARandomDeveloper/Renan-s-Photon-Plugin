package net.renan.photonplugin.viewer.common.render;

import net.renan.photonplugin.viewer.common.model.BlendMode;
import net.renan.photonplugin.viewer.common.render.texture.TintCache;

import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.util.Arrays;

// Software triangle rasterizer, bit for bit identical to Java2D (JDK 21) drawing g2.clip(triangle);
// g2.drawImage(texture, transform, null) on TYPE_INT_RGB, but without its per-call cost:
// - Clip: the triangle's pixel spans (ShapeSpanIterator, non-zero winding, adjusted path);
// - tile: the DrawImage dispatch (simple copy, scaled copy or general transform);
// - Job: the TransformHelper sampler (32.32 fixed point, nearest or bilinear) and the blend (SrcOver or a GL-style
// Plan).
// Texels are tinted (TintCache.Tint) and premultiplied while sampling, so no tinted copy of the texture is needed.
final class TriRaster {
    private static final long HALF = 1L << 31;
    private static final double TWO32 = 4294967296.0;

    private TriRaster() {
    }


    // Java2D's MUL8: round(a*b/255) by the 24-bit fixed-point formula.
    static int mul8(int a, int b) {
        return (a * b * 0x010101 + 0x800000) >>> 24;
    }

    // Branch-free: MUL8(0, c) = 0 and MUL8(255, c) = c, so alpha 0 gives 0 and alpha 255 gives the texel itself.
    static int premultiply(int argb) {
        int a = argb >>> 24;
        return (a << 24) | (mul8(a, (argb >> 16) & 255) << 16) | (mul8(a, (argb >> 8) & 255) << 8) | mul8(a, argb & 255);
    }

    static void over(int[] src, int si, int[] px, int di, int n) {
        for (int i = 0; i < n; i++) {
            int s = src[si + i];
            int a = s >>> 24;
            if (a == 0) {
                continue;
            }
            if (a == 255) {
                px[di + i] = s & 0xFFFFFF;
            } else {
                int d = px[di + i];
                int ia = 255 - a;
                int r = mul8(ia, (d >> 16) & 255) + ((s >> 16) & 255);
                int g = mul8(ia, (d >> 8) & 255) + ((s >> 8) & 255);
                int b = mul8(ia, d & 255) + (s & 255);
                px[di + i] = (r << 16) | (g << 8) | b;
            }
        }
    }


    static Job tile(Clip c, AffineTransform at, TintCache.Tint tint, int tw, int th, boolean bilinear, Plan plan) {
        int[] blit = Placement.blitOffset(at, tw, th, bilinear);
        return blit != null ? copy(c, blit[0], blit[1], tint, tw, th, plan)
                : transform(c, at, tint, tw, th, bilinear, plan);
    }


    private static Job copy(Clip c, int ix, int iy, TintCache.Tint tint, int tw, int th, Plan plan) {
        Job j = new Job(c, tint, tw, th, plan);
        j.pre = plan == null || plan.premultiplied;
        j.xb = -((long) ix << 32);
        j.yb = -((long) iy << 32);
        j.dxx = 1L << 32;
        j.dyy = 1L << 32;
        j.sp = Arrays.copyOf(c.sp, 3 * c.n);
        j.n = c.n;
        return j;
    }

    private static Job transform(Clip c, AffineTransform at, TintCache.Tint tint, int tw, int th, boolean bilinear,
                                 Plan plan) {
        AffineTransform itx;
        try {
            itx = at.createInverse();
        } catch (NoninvertibleTransformException e) {
            return null;
        }
        double[] co = {0, 0, tw, 0, 0, th, tw, th};
        at.transform(co, 0, co, 0, 4);
        double ddx1 = co[0], ddx2 = co[0], ddy1 = co[1], ddy2 = co[1];
        for (int i = 2; i < 8; i += 2) {
            double d = co[i];
            if (ddx1 > d) {
                ddx1 = d;
            } else if (ddx2 < d) {
                ddx2 = d;
            }
            d = co[i + 1];
            if (ddy1 > d) {
                ddy1 = d;
            } else if (ddy2 < d) {
                ddy2 = d;
            }
        }
        int dx1 = (int) Math.max(Math.floor(ddx1), c.loX);
        int dy1 = (int) Math.max(Math.floor(ddy1), c.loY);
        int dx2 = (int) Math.min(Math.ceil(ddx2), c.hiX);
        int dy2 = (int) Math.min(Math.ceil(ddy2), c.hiY);
        if (dx2 <= dx1 || dy2 <= dy1) {
            return null;
        }
        int[] sp = new int[3 * c.n];
        int m = 0;
        for (int i = 0; i < c.n; i++) {
            int y = c.sp[3 * i];
            int a = Math.max(c.sp[3 * i + 1], dx1), b = Math.min(c.sp[3 * i + 2], dx2);
            if (y >= dy1 && y < dy2 && a < b) {
                sp[m++] = y;
                sp[m++] = a;
                sp[m++] = b;
            }
        }
        if (m == 0) {
            return null;
        }
        Job j = new Job(c, tint, tw, th, plan);
        j.bilinear = bilinear;
        j.pre = true;
        j.sp = sp;
        j.n = m / 3;
        j.m00 = itx.getScaleX();
        j.m01 = itx.getShearX();
        j.m02 = itx.getTranslateX();
        j.m10 = itx.getShearY();
        j.m11 = itx.getScaleY();
        j.m12 = itx.getTranslateY();
        j.bx = dx1;
        j.by = dy1;
        double x1 = dx1 + 0.5, y1 = dy1 + 0.5, x2 = dx2 - 0.5, y2 = dy2 - 0.5;
        if (unsafe(j, x1, y1) || unsafe(j, x2, y1) || unsafe(j, x1, y2) || unsafe(j, x2, y2)) {
            j.safe = true;
            j.boxX0 = dx1;
            j.boxX1 = dx2;
            return j;
        }
        j.xb = (long) ((j.m00 * x1 + j.m01 * y1 + j.m02) * TWO32);
        j.yb = (long) ((j.m10 * x1 + j.m11 * y1 + j.m12) * TWO32);
        j.dxx = (long) (j.m00 * TWO32);
        j.dxy = (long) (j.m01 * TWO32);
        j.dyx = (long) (j.m10 * TWO32);
        j.dyy = (long) (j.m11 * TWO32);
        return j;
    }

    private static boolean unsafe(Job j, double x, double y) {
        double sx = j.m00 * x + j.m01 * y + j.m02, sy = j.m10 * x + j.m11 * y + j.m12;
        return Math.abs(sx) >= (1 << 30) || Math.abs(sy) >= (1 << 30);
    }

    // GL-style blend of a source over an opaque RGB destination, with float arithmetic and rounding.
    // Factors that depend only on the source alpha are tabulated by alpha value.
    static final class Plan {
        private static final float[] UNIT = new float[256];
        private static final boolean ROUND_TRIP_EXACT;
        private static final int FLOAT = 0, ADD_ALPHA = 1, ADD_ONE = 2, OVER_PREMULTIPLIED = 3;

        static {
            boolean exact = true;
            for (int i = 0; i < 256; i++) {
                UNIT[i] = i / 255f;
            }
            for (int i = 0; i < 256; i++) {
                exact &= to255(UNIT[i]) == i;
            }
            ROUND_TRIP_EXACT = exact;
        }

        // The source colors always arrive premultiplied, also when the placement is a plain copy (a plan of the
        // portal masks, whose coverage is the premultiplied alpha)
        final boolean premultiplied;
        private final boolean enabled;
        private final boolean tabled;
        private final boolean skipClear;
        private final BlendMode.Equation func;
        private final BlendMode.Factor srcColor;
        private final BlendMode.Factor dstColor;
        private final float[] fsc;
        private final float[] fdc;
        // The blends Photon's materials use almost exclusively (additive, premultiplied additive, premultiplied over)
        // have one product at most, so the float pipeline of row() equals plain integer arithmetic on the 8-bit
        // channels: d + MUL8(s, a), d + s, s + MUL8(255 - a, d), each capped at 255. PlanIntegerKernelsTest checks all
        // 256 x 256 x 256 (source, alpha, destination) triples of each against the float pipeline.
        private final int integerKernel;

        Plan(BlendMode m) {
            this(m, false);
        }

        Plan(BlendMode m, boolean premultiplied) {
            this.premultiplied = premultiplied;
            enabled = m.enableBlend();
            srcColor = m.srcColorFactor();
            dstColor = m.dstColorFactor();
            func = m.blendFunc();
            tabled = enabled && alphaOnly(srcColor) && alphaOnly(dstColor);
            fsc = tabled ? table(srcColor) : null;
            fdc = tabled ? table(dstColor) : null;
            skipClear = tabled && ROUND_TRIP_EXACT && func == BlendMode.Equation.ADD && fsc[0] == 0f && fdc[0] == 1f;
            integerKernel = !(tabled && ROUND_TRIP_EXACT && func == BlendMode.Equation.ADD) ? FLOAT
                    : dstColor == BlendMode.Factor.ONE && srcColor == BlendMode.Factor.SRC_ALPHA ? ADD_ALPHA
                    : dstColor == BlendMode.Factor.ONE && srcColor == BlendMode.Factor.ONE ? ADD_ONE
                    : dstColor == BlendMode.Factor.ONE_MINUS_SRC_ALPHA && srcColor == BlendMode.Factor.ONE
                    ? OVER_PREMULTIPLIED : FLOAT;
        }

        // The destination is opaque (alpha 1): destination alpha factors depend only on the source alpha.
        private static boolean alphaOnly(BlendMode.Factor f) {
            return f != BlendMode.Factor.SRC_COLOR && f != BlendMode.Factor.ONE_MINUS_SRC_COLOR
                    && f != BlendMode.Factor.DST_COLOR && f != BlendMode.Factor.ONE_MINUS_DST_COLOR;
        }

        // A factor for channel ch; the blend constant is 0 and the destination alpha is 1.
        private static float factor(BlendMode.Factor f, int ch, float sr, float sg, float sb, float sa, float dr,
                                    float dg, float db) {
            return switch (f) {
                case ZERO, CONSTANT_COLOR, CONSTANT_ALPHA, ONE_MINUS_DST_ALPHA, SRC_ALPHA_SATURATE -> 0f;
                case ONE, ONE_MINUS_CONSTANT_COLOR, ONE_MINUS_CONSTANT_ALPHA, DST_ALPHA -> 1f;
                case SRC_COLOR -> ch == 0 ? sr : ch == 1 ? sg : sb;
                case ONE_MINUS_SRC_COLOR -> 1 - (ch == 0 ? sr : ch == 1 ? sg : sb);
                case DST_COLOR -> ch == 0 ? dr : ch == 1 ? dg : db;
                case ONE_MINUS_DST_COLOR -> 1 - (ch == 0 ? dr : ch == 1 ? dg : db);
                case SRC_ALPHA -> sa;
                case ONE_MINUS_SRC_ALPHA -> 1 - sa;
            };
        }

        private static float[] table(BlendMode.Factor f) {
            float[] t = new float[256];
            for (int i = 0; i < 256; i++) {
                t[i] = factor(f, 0, 0f, 0f, 0f, UNIT[i], 0f, 0f, 0f);
            }
            return t;
        }

        private static int to255(float v) {
            float x = v * 255f;
            if (!(x >= 0.5f)) {
                return 0;
            }
            if (x >= 254.5f) {
                return 255;
            }
            int i = (int) x;
            return x - i >= 0.5f ? i + 1 : i;
        }

        private float combine(float s, float d, float rawS, float rawD) {
            return switch (func) {
                case ADD -> s + d;
                case SUBTRACT -> s - d;
                case REVERSE_SUBTRACT -> d - s;
                case MIN -> Math.min(rawS, rawD);
                case MAX -> Math.max(rawS, rawD);
            };
        }

        // The integer form of the three blends above, on pixels whose destination high byte is preserved.
        private void integerRow(int[] src, int si, int[] px, int di, int n) {
            switch (integerKernel) {
                case ADD_ALPHA -> {
                    for (int i = 0; i < n; i++) {
                        int s = src[si + i];
                        int a = s >>> 24;
                        if (a == 0) {
                            continue;
                        }
                        int d = px[di + i];
                        int r = Math.min(255, ((d >> 16) & 255) + mul8((s >> 16) & 255, a));
                        int g = Math.min(255, ((d >> 8) & 255) + mul8((s >> 8) & 255, a));
                        int b = Math.min(255, (d & 255) + mul8(s & 255, a));
                        px[di + i] = (d & 0xFF000000) | (r << 16) | (g << 8) | b;
                    }
                }
                case ADD_ONE -> {
                    for (int i = 0; i < n; i++) {
                        int s = src[si + i];
                        if ((s & 0xFFFFFF) == 0) {
                            continue;
                        }
                        int d = px[di + i];
                        int r = Math.min(255, ((d >> 16) & 255) + ((s >> 16) & 255));
                        int g = Math.min(255, ((d >> 8) & 255) + ((s >> 8) & 255));
                        int b = Math.min(255, (d & 255) + (s & 255));
                        px[di + i] = (d & 0xFF000000) | (r << 16) | (g << 8) | b;
                    }
                }
                default -> {
                    for (int i = 0; i < n; i++) {
                        int s = src[si + i];
                        if (s == 0) {
                            continue;
                        }
                        int d = px[di + i];
                        int ia = 255 - (s >>> 24);
                        int r = Math.min(255, ((s >> 16) & 255) + mul8(ia, (d >> 16) & 255));
                        int g = Math.min(255, ((s >> 8) & 255) + mul8(ia, (d >> 8) & 255));
                        int b = Math.min(255, (s & 255) + mul8(ia, d & 255));
                        px[di + i] = (d & 0xFF000000) | (r << 16) | (g << 8) | b;
                    }
                }
            }
        }

        // Blends n source pixels into px[di..]; the destination's high byte is preserved.
        void row(int[] src, int si, int[] px, int di, int n) {
            if (!enabled) {
                for (int i = 0; i < n; i++) {
                    int s = src[si + i];
                    int packed = (to255(UNIT[(s >> 16) & 255]) << 16) | (to255(UNIT[(s >> 8) & 255]) << 8)
                            | to255(UNIT[s & 255]);
                    px[di + i] = (px[di + i] & 0xFF000000) | packed;
                }
            } else if (integerKernel != FLOAT) {
                integerRow(src, si, px, di, n);
            } else if (tabled) {
                for (int i = 0; i < n; i++) {
                    int s = src[si + i];
                    int sai = s >>> 24;
                    if (skipClear && sai == 0) {
                        continue;
                    }
                    int d = px[di + i];
                    float sr = UNIT[(s >> 16) & 255], sg = UNIT[(s >> 8) & 255], sb = UNIT[s & 255];
                    float dr = UNIT[(d >> 16) & 255], dg = UNIT[(d >> 8) & 255], db = UNIT[d & 255];
                    float fs = fsc[sai], fd = fdc[sai];
                    int r = to255(combine(sr * fs, dr * fd, sr, dr));
                    int g = to255(combine(sg * fs, dg * fd, sg, dg));
                    int b = to255(combine(sb * fs, db * fd, sb, db));
                    px[di + i] = (d & 0xFF000000) | (r << 16) | (g << 8) | b;
                }
            } else {
                for (int i = 0; i < n; i++) {
                    int s = src[si + i];
                    int d = px[di + i];
                    float sr = UNIT[(s >> 16) & 255], sg = UNIT[(s >> 8) & 255], sb = UNIT[s & 255];
                    float sa = UNIT[s >>> 24];
                    float dr = UNIT[(d >> 16) & 255], dg = UNIT[(d >> 8) & 255], db = UNIT[d & 255];
                    int r = to255(combine(sr * factor(srcColor, 0, sr, sg, sb, sa, dr, dg, db),
                            dr * factor(dstColor, 0, sr, sg, sb, sa, dr, dg, db), sr, dr));
                    int g = to255(combine(sg * factor(srcColor, 1, sr, sg, sb, sa, dr, dg, db),
                            dg * factor(dstColor, 1, sr, sg, sb, sa, dr, dg, db), sg, dg));
                    int b = to255(combine(sb * factor(srcColor, 2, sr, sg, sb, sa, dr, dg, db),
                            db * factor(dstColor, 2, sr, sg, sb, sa, dr, dg, db), sb, db));
                    px[di + i] = (d & 0xFF000000) | (r << 16) | (g << 8) | b;
                }
            }
        }
    }

    // Pixels Java2D selects for a triangle's clip, as spans (y, x0, x1) in increasing order, plus bounding box and
    // count. It is ShapeSpanIterator: vertices adjusted to floor(v + 0.25) + 0.25, DDA edges with a 31-bit error term,
    // non-zero winding scan, output area [0,w) x [0,h).
    static final class Clip {
        private final int[] cx = new int[3], cy = new int[3], ly = new int[3], er = new int[3], bx = new int[3],
                be = new int[3], wd = new int[3], tab = new int[3];
        int[] sp = new int[96];
        int n;
        int loX, loY, hiX, hiY;
        long area;
        private int w, h, pbx0, pby0, pbx1, pby1, ns;

        void of(float[] o, int width, int height) {
            w = width;
            h = height;
            n = 0;
            ns = 0;
            area = 0;
            float x0 = Placement.snap(o[0]), y0 = Placement.snap(o[1]), x1 = Placement.snap(o[2]), y1 = Placement.snap(o[3]),
                    x2 = Placement.snap(o[4]), y2 = Placement.snap(o[5]);
            pbx0 = (int) Math.floor(Math.min(x0, Math.min(x1, x2)));
            pby0 = (int) Math.floor(Math.min(y0, Math.min(y1, y2)));
            pbx1 = (int) Math.ceil(Math.max(x0, Math.max(x1, x2)));
            pby1 = (int) Math.ceil(Math.max(y0, Math.max(y1, y2)));
            line(x0, y0, x1, y1);
            line(x1, y1, x2, y2);
            if (x2 != x0 || y2 != y0) {
                line(x2, y2, x0, y0);
            }
            sweep();
            if (n == 0) {
                loX = loY = hiX = hiY = 0;
                return;
            }
            loX = Integer.MAX_VALUE;
            hiX = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                loX = Math.min(loX, sp[3 * i + 1]);
                hiX = Math.max(hiX, sp[3 * i + 2]);
            }
            loY = sp[0];
            hiY = sp[3 * (n - 1)] + 1;
        }

        private void line(float x0, float y0, float x1, float y1) {
            float minx = Math.min(x0, x1), maxx = Math.max(x0, x1);
            float miny = Math.min(y0, y1), maxy = Math.max(y0, y1);
            if (maxy <= 0 || miny >= h || minx >= w) {
                return;
            }
            if (maxx <= 0) {
                segment(maxx, y0, maxx, y1);
            } else {
                segment(x0, y0, x1, y1);
            }
        }

        private void segment(float x0, float y0, float x1, float y1) {
            int dir = 1;
            if (y0 > y1) {
                float t = x0;
                x0 = x1;
                x1 = t;
                t = y0;
                y0 = y1;
                y1 = t;
                dir = -1;
            }
            int istarty = (int) Math.ceil(y0 - 0.5f);
            int ilasty = (int) Math.ceil(y1 - 0.5f);
            if (istarty >= ilasty || istarty >= h || ilasty <= 0) {
                return;
            }
            float dx = x1 - x0, dy = y1 - y0, slope = dx / dy;
            float ystartbump = istarty + 0.5f - y0;
            x0 += ystartbump * dx / dy;
            int istartx = (int) Math.ceil(x0 - 0.5f);
            int s = ns++;
            cx[s] = istartx;
            cy[s] = istarty;
            ly[s] = ilasty;
            bx[s] = (int) Math.floor(slope);
            be[s] = (int) ((slope - Math.floor(slope)) * 2147483647.0);
            er[s] = (int) ((x0 - (istartx - 0.5f)) * 2147483647.0);
            wd[s] = dir;
        }

        private boolean before(int a, int b) {
            if (cy[a] != cy[b]) {
                return cy[a] < cy[b];
            }
            if (cx[a] != cx[b]) {
                return cx[a] < cx[b];
            }
            return ly[a] < ly[b];
        }

        private void emit(int y, int a, int b) {
            a = Math.max(a, pbx0);
            b = Math.min(b, pbx1);
            if (y < pby0 || y >= pby1 || b <= a) {
                return;
            }
            if (3 * n + 3 > sp.length) {
                sp = Arrays.copyOf(sp, sp.length * 2);
            }
            sp[3 * n] = y;
            sp[3 * n + 1] = a;
            sp[3 * n + 2] = b;
            n++;
            area += b - a;
        }

        // ShapeSpanIterator.nextSpan for the non-zero winding rule.
        private void sweep() {
            int num = ns;
            for (int i = 0; i < num; i++) {
                int j = i;
                while (j > 0 && before(i, tab[j - 1])) {
                    tab[j] = tab[j - 1];
                    j--;
                }
                tab[j] = i;
            }
            int lo = 0, cur = 0, hi = 0, loy = -1;
            while (lo < num) {
                if (cur < hi) {
                    int s = tab[cur];
                    int x0 = cx[s];
                    if (x0 >= w) {
                        cur = hi;
                        continue;
                    }
                    if (x0 < 0) {
                        x0 = 0;
                    }
                    int wind = wd[s];
                    cur++;
                    int x1;
                    while (true) {
                        if (cur >= hi) {
                            x1 = w;
                            break;
                        }
                        s = tab[cur++];
                        wind += wd[s];
                        if (wind == 0) {
                            x1 = cx[s];
                            break;
                        }
                    }
                    if (x1 > w) {
                        x1 = w;
                    }
                    if (x1 > x0) {
                        emit(loy, x0, x1);
                    }
                    continue;
                }
                if (++loy >= h) {
                    break;
                }
                cur = hi;
                int nw = hi;
                while (--cur >= lo) {
                    int s = tab[cur];
                    if (ly[s] > loy) {
                        tab[--nw] = s;
                    }
                }
                lo = nw;
                if (lo == hi && lo < num && loy < cy[tab[lo]]) {
                    loy = cy[tab[lo]];
                }
                while (hi < num && cy[tab[hi]] <= loy) {
                    hi++;
                }
                for (cur = lo; cur < hi; cur++) {
                    int s = tab[cur];
                    int x0 = cx[s], y0 = cy[s], err = er[s];
                    if (++y0 == loy) {
                        x0 += bx[s];
                        err += be[s];
                        x0 -= err >> 31;
                        err &= 0x7fffffff;
                    } else {
                        long steps = loy;
                        steps -= y0 - 1;
                        y0 = loy;
                        x0 += (int) (steps * bx[s]);
                        steps = err + steps * be[s];
                        x0 += (int) (steps >> 31);
                        err = ((int) steps) & 0x7fffffff;
                    }
                    cx[s] = x0;
                    cy[s] = y0;
                    er[s] = err;
                    int at = cur;
                    while (at > lo && cx[tab[at - 1]] > x0) {
                        tab[at] = tab[at - 1];
                        at--;
                    }
                    tab[at] = s;
                }
                cur = lo;
            }
        }
    }

    static final class Job {
        final long area;
        private final TintCache.Tint tint;
        private final int tw;
        private final int th;
        private final Plan plan;
        private boolean bilinear;
        private boolean pre;
        private int[] sp;
        private int n;
        private long xb, yb, dxx, dxy, dyx, dyy;
        private int bx, by;
        // inverse coordinates too large for 32.32 fixed point: Java2D's safe helper, one pixel at a time in double
        private boolean safe;
        private double m00, m01, m02, m10, m11, m12;
        private int boxX0, boxX1;

        private Job(Clip c, TintCache.Tint tint, int tw, int th, Plan plan) {
            this.area = c.area;
            this.tint = tint;
            this.tw = tw;
            this.th = th;
            this.plan = plan;
        }

        private static boolean inside(long v, long limit) {
            return v >= 0 && v < limit;
        }

        // Smallest k with 0 <= p + k*d < limit (Long.MAX_VALUE if no k works).
        private static long lowest(long p, long d, long limit) {
            if (d == 0) {
                return inside(p, limit) ? Long.MIN_VALUE : Long.MAX_VALUE;
            }
            return d > 0 ? -Math.floorDiv(p, d) : -Math.floorDiv(limit - 1 - p, -d);
        }

        // Largest k with 0 <= p + k*d < limit (Long.MIN_VALUE if no k works).
        private static long highest(long p, long d, long limit) {
            if (d == 0) {
                return inside(p, limit) ? Long.MAX_VALUE : Long.MIN_VALUE;
            }
            return d > 0 ? Math.floorDiv(limit - 1 - p, d) : Math.floorDiv(p, -d);
        }

        int minY() {
            return sp[0];
        }

        int maxY() {
            return sp[3 * (n - 1)] + 1;
        }

        void render(int[] px, int w, int ya, int yz, int[] buf) {
            int lo = 0, hi = n;
            while (lo < hi && ya > sp[0]) {
                int mid = (lo + hi) >>> 1;
                if (sp[3 * mid] < ya) {
                    lo = mid + 1;
                } else {
                    hi = mid;
                }
            }
            int hullY = Integer.MIN_VALUE, hullL = 0, hullR = 0;
            for (int i = lo; i < n; i++) {
                int y = sp[3 * i];
                if (y >= yz) {
                    break;
                }
                int a = sp[3 * i + 1], b = sp[3 * i + 2];
                if (safe) {
                    if (plan != null && hullY != y) {
                        hullY = y;
                        hullL = Integer.MAX_VALUE;
                        hullR = Integer.MIN_VALUE;
                        for (int x = boxX0; x < boxX1; x++) {
                            if (valid(x, y)) {
                                hullL = Math.min(hullL, x);
                                hullR = Math.max(hullR, x + 1);
                            }
                        }
                    }
                    int l = plan != null ? Math.max(a, hullL) : a, r = plan != null ? Math.min(b, hullR) : b;
                    for (int x = l; x < r; x++) {
                        if (valid(x, y)) {
                            sampleSafe(x, y, buf);
                        } else if (plan != null) {
                            buf[0] = 0;
                        } else {
                            continue;
                        }
                        if (plan == null) {
                            over(buf, 0, px, y * w + x, 1);
                        } else {
                            plan.row(buf, 0, px, y * w + x, 1);
                        }
                    }
                    continue;
                }
                int len = b - a;
                long rx = xb + (long) (y - by) * dxy, ry = yb + (long) (y - by) * dyy;
                long xl = (long) tw << 32, yl = (long) th << 32;
                long x0 = rx + (long) (a - bx) * dxx, y0 = ry + (long) (a - bx) * dyx;
                long x1 = x0 + (long) (len - 1) * dxx, y1 = y0 + (long) (len - 1) * dyx;
                if (!(inside(x0, xl) && inside(x1, xl) && inside(y0, yl) && inside(y1, yl))) {
                    long nlo = Math.max(Math.max(0, lowest(x0, dxx, xl)), lowest(y0, dyx, yl));
                    long nhi = Math.min(Math.min(len - 1, highest(x0, dxx, xl)), highest(y0, dyx, yl));
                    if (nlo > nhi) {
                        continue;
                    }
                    x0 += nlo * dxx;
                    y0 += nlo * dyx;
                    a += (int) nlo;
                    len = (int) (nhi - nlo + 1);
                }
                if (pre && plan == null && !bilinear) {
                    blendNearest(px, y * w + a, len, x0, y0);
                    continue;
                }
                if (bilinear) {
                    for (int k = 0; k < len; k++, x0 += dxx, y0 += dyx) {
                        buf[k] = bilerp(x0, y0);
                    }
                } else if (pre) {
                    for (int k = 0; k < len; k++, x0 += dxx, y0 += dyx) {
                        buf[k] = premultiply(tint.texel((int) (y0 >> 32) * tw + (int) (x0 >> 32)));
                    }
                } else {
                    for (int k = 0; k < len; k++, x0 += dxx, y0 += dyx) {
                        buf[k] = tint.texel((int) (y0 >> 32) * tw + (int) (x0 >> 32));
                    }
                }
                if (plan == null) {
                    over(buf, 0, px, y * w + a, len);
                } else {
                    plan.row(buf, 0, px, y * w + a, len);
                }
            }
        }

        private void blendNearest(int[] px, int at, int len, long x, long y) {
            TintCache.Tint t = tint;
            int[] src = t.src, alpha = t.alpha, red = t.red, green = t.green, blue = t.blue;
            int rgb = t.rgb, width = tw;
            for (int k = 0; k < len; k++, x += dxx, y += dyx) {
                int s = src[(int) (y >> 32) * width + (int) (x >> 32)];
                int a = alpha[s >>> 24];
                if (a <= 0) {
                    continue;
                }
                int r, g, b;
                if (red == null) {
                    r = (rgb >> 16) & 255;
                    g = (rgb >> 8) & 255;
                    b = rgb & 255;
                } else {
                    r = red[(s >> 16) & 255] >> 16;
                    g = green[(s >> 8) & 255] >> 8;
                    b = blue[s & 255];
                }
                if (a == 255) {
                    px[at + k] = (r << 16) | (g << 8) | b;
                } else {
                    int d = px[at + k];
                    int ia = 255 - a;
                    px[at + k] = ((mul8(ia, (d >> 16) & 255) + mul8(a, r)) << 16)
                            | ((mul8(ia, (d >> 8) & 255) + mul8(a, g)) << 8) | (mul8(ia, d & 255) + mul8(a, b));
                }
            }
        }

        private int bilerp(long x, long y) {
            long xs = x - HALF, ys = y - HALF;
            int xw = (int) (xs >> 32), yw = (int) (ys >> 32);
            int x0 = xw < 0 ? 0 : xw, x1 = xw < 0 || xw + 1 >= tw ? x0 : xw + 1;
            int y0 = yw < 0 ? 0 : yw, y1 = yw < 0 || yw + 1 >= th ? y0 : yw + 1;
            int c00 = tint.texel(y0 * tw + x0), c01 = tint.texel(y0 * tw + x1);
            int c10 = tint.texel(y1 * tw + x0), c11 = tint.texel(y1 * tw + x1);
            if (c00 == c01 && c00 == c10 && c00 == c11) {
                return premultiply(c00);
            }
            c00 = premultiply(c00);
            c01 = premultiply(c01);
            c10 = premultiply(c10);
            c11 = premultiply(c11);
            int xf = (int) xs >>> 24, yf = (int) ys >>> 24;
            int out = 0;
            for (int sh = 0; sh < 32; sh += 8) {
                int p = (c00 >>> sh) & 255, q = (c01 >>> sh) & 255;
                int top = (p << 8) + (q - p) * xf;
                p = (c10 >>> sh) & 255;
                q = (c11 >>> sh) & 255;
                int bottom = (p << 8) + (q - p) * xf;
                int v = (top << 8) + (bottom - top) * yf;
                out |= (((v + (1 << 15)) >> 16) & 255) << sh;
            }
            return out;
        }

        private boolean valid(int x, int y) {
            double px = x + 0.5, py = y + 0.5;
            double sx = m00 * px + m01 * py + m02, sy = m10 * px + m11 * py + m12;
            long xl = (long) (sx * TWO32), yl = (long) (sy * TWO32);
            return sx >= 0 && sy >= 0 && sx < tw && sy < th && (int) (xl >> 32) < tw && (int) (yl >> 32) < th;
        }

        private void sampleSafe(int x, int y, int[] out) {
            double px = x + 0.5, py = y + 0.5;
            double sx = m00 * px + m01 * py + m02, sy = m10 * px + m11 * py + m12;
            long xl = (long) (sx * TWO32), yl = (long) (sy * TWO32);
            out[0] = bilinear ? bilerp(xl, yl) : premultiply(tint.texel((int) (yl >> 32) * tw + (int) (xl >> 32)));
        }
    }
}
