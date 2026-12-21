package net.renan.photonplugin.viewer.chromium;

import net.renan.photonplugin.viewer.common.render.Pen;

import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.Arrays;

// Pen that turns lines and shapes into segment instances, which the page anti-aliases on the GPU. A stroke is one
// mitered quad per segment, so segments never overlap (a translucent line must not darken at the joints). A fill is
// a fan plus a one-pixel coverage rim.
//
// An instance is 48 bytes, read by drawVectors in viewer-renderer.js and by the vector shaders (viewer-shaders.js):
//   f32 x0, y0, x1, y1   the segment (a triangle's three points are x0,y0, x1,y1, m0x,m0y)
//   f32 m0x, m0y, m1x, m1y   the offset from each end to its side + corner, miter-extended and including the fringe
//   f32 half             half the line width
//   u32 flags            CAP_START | CAP_END (square caps), TRIANGLE (solid), RIM (fill edge)
//   u32 color            0xAARRGGBB, the opacity in the top byte
//   u32 reserved
final class VectorPen implements Pen {
    static final int INSTANCE_BYTES = 48;
    static final int CAP_START = 1;
    static final int CAP_END = 2;
    static final int TRIANGLE = 4;
    static final int RIM = 8;
    // how far past its edge a line's coverage can still reach: the anti-aliasing ramp is as wide as the pixel is
    // across the line, between 1 and sqrt(2); the geometry is cut at this distance and the page tapers the coverage
    static final float FRINGE = 0.75f;
    // largest distance between a curve and the polyline that replaces it
    private static final float FLATNESS = 0.1f;
    // a turn this sharp (cos of the turn angle below this) is not mitered: both segments get a cap instead
    private static final float SHARPEST_JOIN = -0.8f;

    private final Wire wire = new Wire(1 << 12);
    private int count;
    private float[] points = new float[64];

    // Java2D moves every point of a path it strokes with anti-aliasing to the center of its pixel (floor + 0.5; the
    // control points of a curve by the average of the moves of its two ends), so a line on whole coordinates is
    // crisp. The strokes here do the same, to land on the same pixels; fills are not moved.
    private static Path2D.Float snapped(Shape shape) {
        Path2D.Float out = new Path2D.Float();
        float[] c = new float[6];
        float lastX = 0;
        float lastY = 0;
        float startX = 0;
        float startY = 0;
        for (PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
            int type = it.currentSegment(c);
            switch (type) {
                case PathIterator.SEG_CLOSE -> {
                    out.closePath();
                    lastX = startX;
                    lastY = startY;
                }
                case PathIterator.SEG_QUADTO -> {
                    float x = center(c[2]) - c[2];
                    float y = center(c[3]) - c[3];
                    out.quadTo(c[0] + (lastX + x) / 2, c[1] + (lastY + y) / 2, c[2] + x, c[3] + y);
                    lastX = x;
                    lastY = y;
                }
                case PathIterator.SEG_CUBICTO -> {
                    float x = center(c[4]) - c[4];
                    float y = center(c[5]) - c[5];
                    out.curveTo(c[0] + lastX, c[1] + lastY, c[2] + x, c[3] + y, c[4] + x, c[5] + y);
                    lastX = x;
                    lastY = y;
                }
                default -> {
                    float x = center(c[0]) - c[0];
                    float y = center(c[1]) - c[1];
                    if (type == PathIterator.SEG_MOVETO) {
                        out.moveTo(c[0] + x, c[1] + y);
                        startX = x;
                        startY = y;
                    } else {
                        out.lineTo(c[0] + x, c[1] + y);
                    }
                    lastX = x;
                    lastY = y;
                }
            }
        }
        return out;
    }

    private static float center(float coordinate) {
        return (float) Math.floor(coordinate) + 0.5f;
    }

    private static int color(int rgb, float alpha) {
        return Math.round(Math.min(1f, alpha) * 255) << 24 | rgb & 0xFFFFFF;
    }

    void clear() {
        wire.clear();
        count = 0;
    }

    int count() {
        return count;
    }

    // The instances, INSTANCE_BYTES each, in drawing order.
    Wire wire() {
        return wire;
    }

    @Override
    public void stroke(Shape shape, int rgb, float alpha, float width) {
        float half = width / 2;
        if (!(half > 0) || !(alpha > 0)) {
            return;
        }
        int color = color(rgb, alpha);
        forEachPath(snapped(shape), (n, closed) -> strokePath(n, closed, half, color));
    }

    @Override
    public void fill(Shape shape, int rgb, float alpha) {
        if (!(alpha > 0)) {
            return;
        }
        int color = color(rgb, alpha);
        forEachPath(shape, (n, closed) -> fillPath(n, color));
    }

    // Calls path for every subpath of shape (flattened into points[0..2n)), after dropping repeated points and non-finite
    // ones.
    private void forEachPath(Shape shape, Path path) {
        float[] coords = new float[6];
        int n = 0;
        boolean closed = false;
        for (PathIterator it = shape.getPathIterator(null, FLATNESS); ; it.next()) {
            int type = it.isDone() ? -1 : it.currentSegment(coords);
            if (type == PathIterator.SEG_MOVETO || type == -1) {
                n = finish(n, closed, path);
                closed = false;
                if (type == -1) {
                    return;
                }
                n = add(0, coords[0], coords[1]);
            } else if (type == PathIterator.SEG_LINETO) {
                n = add(n, coords[0], coords[1]);
            } else if (type == PathIterator.SEG_CLOSE) {
                closed = true;
            }
        }
    }

    private int add(int n, float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            return n;
        }
        if (n > 0 && points[2 * n - 2] == x && points[2 * n - 1] == y) {
            return n;
        }
        if (2 * n + 2 > points.length) {
            points = Arrays.copyOf(points, points.length * 2);
        }
        points[2 * n] = x;
        points[2 * n + 1] = y;
        return n + 1;
    }

    private int finish(int n, boolean closed, Path path) {
        if (n > 1 && closed && points[0] == points[2 * n - 2] && points[1] == points[2 * n - 1]) {
            n--; // the closing point repeats the first
        }
        if (n > 1) {
            path.accept(n, closed && n > 2);
        }
        return 0;
    }

    private void strokePath(int n, boolean closed, float half, int color) {
        float reach = half + FRINGE;
        int segments = closed ? n : n - 1;
        // miter offset at each vertex: where the sides of the two segments that meet there cross; a free end
        // takes the plain normal of its segment
        float[] miter = new float[2 * n];
        boolean[] joined = new boolean[n];
        for (int k = 0; k < n; k++) {
            int next = (k + 1) % n;
            int previous = (k + n - 1) % n;
            boolean hasBefore = closed || k > 0;
            boolean hasAfter = closed || k < n - 1;
            float[] after = hasAfter ? normal(k, next) : null;
            float[] before = hasBefore ? normal(previous, k) : null;
            if (after != null && before != null) {
                float cos = before[0] * after[0] + before[1] * after[1];
                if (cos > SHARPEST_JOIN) {
                    float scale = reach / (1 + cos);
                    miter[2 * k] = (before[0] + after[0]) * scale;
                    miter[2 * k + 1] = (before[1] + after[1]) * scale;
                    joined[k] = true;
                    continue;
                }
            }
            float[] only = after != null ? after : before;
            miter[2 * k] = only[0] * reach;
            miter[2 * k + 1] = only[1] * reach;
        }
        for (int i = 0; i < segments; i++) {
            int j = (i + 1) % n;
            int flags = (joined[i] ? 0 : CAP_START) | (joined[j] ? 0 : CAP_END);
            // a segment's two ends take the offsets of their own vertices; an unjoined end of a closed path or of a
            // sharp turn uses the segment's own normal
            float[] own = normal(i, j);
            float m0x = joined[i] ? miter[2 * i] : own[0] * reach;
            float m0y = joined[i] ? miter[2 * i + 1] : own[1] * reach;
            float m1x = joined[j] ? miter[2 * j] : own[0] * reach;
            float m1y = joined[j] ? miter[2 * j + 1] : own[1] * reach;
            put(points[2 * i], points[2 * i + 1], points[2 * j], points[2 * j + 1], m0x, m0y, m1x, m1y, half, flags,
                    color);
        }
    }

    // Unit normal (left of the direction) of the segment from vertex a to vertex b.
    private float[] normal(int a, int b) {
        float dx = points[2 * b] - points[2 * a];
        float dy = points[2 * b + 1] - points[2 * a + 1];
        float length = (float) Math.sqrt((double) dx * dx + (double) dy * dy);
        return new float[]{-dy / length, dx / length};
    }

    // A convex polygon: its inside is a fan from the center over the polygon shrunk by the fringe; the rim is the strip
    // between the shrunk and the grown polygon.
    private void fillPath(int n, int color) {
        if (n < 3) {
            return;
        }
        double area = 0;
        float cx = 0;
        float cy = 0;
        for (int k = 0; k < n; k++) {
            int next = (k + 1) % n;
            area += (double) points[2 * k] * points[2 * next + 1] - (double) points[2 * next] * points[2 * k + 1];
            cx += points[2 * k];
            cy += points[2 * k + 1];
        }
        if (area == 0) {
            return;
        }
        cx /= n;
        cy /= n;
        // y points down in frame space: a positive area is clockwise on screen, whose left normal points inwards
        float outward = area > 0 ? -1f : 1f;
        float[] offset = new float[2 * n];
        for (int k = 0; k < n; k++) {
            float[] before = normal((k + n - 1) % n, k);
            float[] after = normal(k, (k + 1) % n);
            float cos = before[0] * after[0] + before[1] * after[1];
            float scale = outward * FRINGE / Math.max(1 + cos, 0.1f);
            offset[2 * k] = (before[0] + after[0]) * scale;
            offset[2 * k + 1] = (before[1] + after[1]) * scale;
        }
        for (int k = 0; k < n; k++) {
            int j = (k + 1) % n;
            // the fan, over the inner ring
            put(cx, cy, points[2 * k] - offset[2 * k], points[2 * k + 1] - offset[2 * k + 1],
                    points[2 * j] - offset[2 * j], points[2 * j + 1] - offset[2 * j + 1], 0, 0, 0, TRIANGLE, color);
            // the rim: the inner ring is side - of each end (coverage 1), the outer ring side + (coverage 0)
            put(points[2 * k], points[2 * k + 1], points[2 * j], points[2 * j + 1], offset[2 * k], offset[2 * k + 1],
                    offset[2 * j], offset[2 * j + 1], 0, RIM, color);
        }
    }

    private void put(float x0, float y0, float x1, float y1, float m0x, float m0y, float m1x, float m1y, float half,
                     int flags, int color) {
        wire.putFloat(x0);
        wire.putFloat(y0);
        wire.putFloat(x1);
        wire.putFloat(y1);
        wire.putFloat(m0x);
        wire.putFloat(m0y);
        wire.putFloat(m1x);
        wire.putFloat(m1y);
        wire.putFloat(half);
        wire.putInt(flags);
        wire.putInt(color);
        wire.putInt(0);
        count++;
    }

    private interface Path {
        void accept(int n, boolean closed);
    }
}
