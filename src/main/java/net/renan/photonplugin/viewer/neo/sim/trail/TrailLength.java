package net.renan.photonplugin.viewer.neo.sim.trail;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.List;

/**
 * Photon 2.2.13's Max Length / Length Fade for a trail's path (oldest point first). All lengths are measured along the
 * path continued to the {@code head} when one is given, else from the newest point.
 */
final class TrailLength {
    private TrailLength() {
    }

    private static boolean active(float maxLength) {
        return maxLength > 0f && Float.isFinite(maxLength);
    }

    private static boolean finite(Vec3 head) {
        return head != null && Float.isFinite(head.x) && Float.isFinite(head.y) && Float.isFinite(head.z);
    }

    /**
     * The oldest point {@link #trim} keeps or cuts into, so a copy can skip everything older.
     */
    static int oldestWithin(List<TrailEmitterSim.Tail> path, float maxLength, Vec3 head) {
        int size = path.size();
        if (!active(maxLength) || size == 0) {
            return 0;
        }
        boolean hasHead = finite(head);
        float remaining = maxLength;
        Vec3 newer = hasHead ? head : path.get(size - 1).position;
        for (int j = hasHead ? size - 1 : size - 2; j >= 0; j--) {
            Vec3 p = path.get(j).position;
            float segment = distance(p, newer);
            if (segment > remaining) {
                return j;
            }
            remaining -= segment;
            newer = p;
        }
        return 0;
    }

    /**
     * Drops the oldest end so the path, continued to {@code head} when given, is at most {@code maxLength} long. The new
     * oldest point is cut in where the limit falls; returns whether anything was cut.
     */
    static boolean trim(List<TrailEmitterSim.Tail> path, float maxLength, Vec3 head) {
        int size = path.size();
        if (!active(maxLength) || size == 0) {
            return false;
        }
        boolean hasHead = finite(head);
        if (!hasHead && size < 2) {
            return false;
        }
        float remaining = maxLength;
        Vec3 from = hasHead ? head : path.get(size - 1).position;
        for (int j = hasHead ? size - 1 : size - 2; j >= 0; j--) {
            TrailEmitterSim.Tail tail = path.get(j);
            Vec3 p = tail.position;
            float dx = p.x - from.x, dy = p.y - from.y, dz = p.z - from.z;
            float segment = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (segment > remaining) {
                int newer = j + 1;
                float f = remaining / segment;
                if (f <= 1e-6f && newer < size) {
                    path.subList(0, newer).clear();
                    return true;
                }
                p.set(from.x + dx * f, from.y + dy * f, from.z + dz * f);
                // past the stored points the head carries no attributes: the cut keeps the newest point's
                if (newer < size) {
                    TrailEmitterSim.Tail n = path.get(newer);
                    tail.r = lerp(f, n.r, tail.r);
                    tail.g = lerp(f, n.g, tail.g);
                    tail.b = lerp(f, n.b, tail.b);
                    tail.a = lerp(f, n.a, tail.a);
                    tail.width = lerp(f, n.width, tail.width);
                    tail.life = lerp(f, n.life, tail.life);
                }
                path.subList(0, j).clear();
                return true;
            }
            remaining -= segment;
            from = p;
        }
        return false;
    }

    /**
     * Fades the alpha out over the last {@code fade} (a fraction) of {@code maxLength}, measured back along the path from
     * {@code head} when given, else from the newest point, so a cut tail ends at 0.
     */
    static void fade(List<TrailEmitterSim.Tail> path, float maxLength, float fade, Vec3 head) {
        int size = path.size();
        if (!active(maxLength) || !(fade > 0f) || size == 0) {
            return;
        }
        float span = Math.min(fade, 1f) * maxLength;
        Vec3 newer = finite(head) ? head : path.get(size - 1).position;
        float fromHead = 0;
        for (int j = size - 1; j >= 0; j--) {
            TrailEmitterSim.Tail tail = path.get(j);
            fromHead += distance(tail.position, newer);
            tail.a *= Math.clamp((maxLength - fromHead) / span, 0f, 1f);
            newer = tail.position;
        }
    }

    private static float distance(Vec3 a, Vec3 b) {
        float dx = a.x - b.x, dy = a.y - b.y, dz = a.z - b.z;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }
}
