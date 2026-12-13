package net.renan.photonplugin.viewer.neo.sim.trail;

import net.renan.photonplugin.viewer.common.math.Vec3;

import java.util.Arrays;

/**
 * The recorded path of a trail head in Photon's Window lifetime mode: positions stamped with a clock that
 * advances with the simulation. What is visible is whatever was recorded during the last {@code window} ticks, so a
 * lifetime that changes grows or shrinks the whole trail at once, and the old end is cut in by time rather than
 * dropping a vertex at a time.
 */
final class TrailHistory {
    static final int MAX_SAMPLES = 4096;
    // points closer than this are one point: a shorter segment has no usable direction
    static final float COINCIDENT_DISTANCE_SQ = 1e-8f;

    private float[] x = new float[16];
    private float[] y = new float[16];
    private float[] z = new float[16];
    private float[] times = new float[16];
    private int head;
    private int size;
    private float clock;

    float clock() {
        return clock;
    }

    int size() {
        return size;
    }

    void clear() {
        head = 0;
        size = 0;
        clock = 0f;
    }

    void advance(float dt) {
        if (dt > 0f && Float.isFinite(dt)) {
            clock += dt;
        }
    }

    /**
     * Records the head unless it has not moved minVertexDistance from the last sample that is still visible.
     */
    void record(Vec3 position, float minVertexDistance, float currentWindow) {
        if (!Float.isFinite(position.x + position.y + position.z)) {
            return;
        }
        float minDist = Float.isFinite(minVertexDistance) && minVertexDistance > 0f ? minVertexDistance : 0f;
        float window = Float.isFinite(currentWindow) && currentWindow > 0f ? currentWindow : 0f;
        if (size > 0) {
            int last = head + size - 1;
            // an expired last sample is recorded again so the window always holds a recent anchor
            if (times[last] >= clock - window) {
                float dx = position.x - x[last], dy = position.y - y[last], dz = position.z - z[last];
                if (dx * dx + dy * dy + dz * dz < minDist * minDist) {
                    return;
                }
            }
        }
        append(position.x, position.y, position.z, clock);
    }

    /**
     * Drops samples older than maxRetention, keeping one before the cutoff so the cut stays exact.
     */
    void evictOlderThan(float maxRetention) {
        if (size == 0) {
            return;
        }
        float retention = Float.isFinite(maxRetention) && maxRetention > 0f ? maxRetention : 0f;
        int keepFrom = Math.max(0, lowerBound(clock - retention) - 1);
        if (keepFrom > 0) {
            dropPrefix(keepFrom);
        }
        if (size > MAX_SAMPLES) {
            dropPrefix(size - MAX_SAMPLES);
        }
    }

    boolean hasSampleAtOrAfter(float time) {
        return size > 0 && times[head + size - 1] >= time;
    }

    /**
     * Feeds the points of the window ending at renderClock to out, oldest first: the old end cut in between the two
     * samples that straddle the cutoff, then the samples, then the live head (when given). Coincident neighbours
     * collapse into the newer one. Each point comes with its time left in the window.
     */
    void projectFrame(float renderClock, float window, Vec3 headPosition, PointSink out) {
        if (!(window > 0f) || !Float.isFinite(window) || !Float.isFinite(renderClock)) {
            return;
        }
        boolean hasHead = headPosition != null && Float.isFinite(headPosition.x + headPosition.y + headPosition.z);
        float cutoff = renderClock - window;
        int firstIn = lowerBound(cutoff);
        Distinct sink = new Distinct(out);

        if (firstIn > 0 && (firstIn < size || hasHead)) {
            int prev = head + firstIn - 1;
            float prevTime = times[prev];
            float nextTime, nx, ny, nz;
            if (firstIn < size) {
                int next = head + firstIn;
                nextTime = times[next];
                nx = x[next];
                ny = y[next];
                nz = z[next];
            } else {
                nextTime = renderClock;
                nx = headPosition.x;
                ny = headPosition.y;
                nz = headPosition.z;
            }
            float span = nextTime - prevTime;
            if (nextTime - cutoff > 1e-4f && span > 1e-6f) {
                float alpha = Math.max(0f, Math.min(1f, (cutoff - prevTime) / span));
                sink.add(x[prev] + (nx - x[prev]) * alpha, y[prev] + (ny - y[prev]) * alpha,
                        z[prev] + (nz - z[prev]) * alpha, 0f);
            }
        }
        for (int i = firstIn; i < size; i++) {
            int idx = head + i;
            sink.add(x[idx], y[idx], z[idx], Math.max(0f, times[idx] - cutoff));
        }
        if (hasHead) {
            sink.add(headPosition.x, headPosition.y, headPosition.z, window);
        }
    }

    private void append(float px, float py, float pz, float t) {
        if (size >= MAX_SAMPLES) {
            dropPrefix(size - MAX_SAMPLES + 1);
        }
        if (head + size >= x.length) {
            if (head > 0) {
                compact();
            }
            if (head + size >= x.length) {
                int cap = Math.min(MAX_SAMPLES + 1, x.length * 2);
                x = Arrays.copyOf(x, cap);
                y = Arrays.copyOf(y, cap);
                z = Arrays.copyOf(z, cap);
                times = Arrays.copyOf(times, cap);
            }
        }
        int idx = head + size;
        x[idx] = px;
        y[idx] = py;
        z[idx] = pz;
        times[idx] = t;
        size++;
    }

    private void dropPrefix(int count) {
        if (count <= 0) {
            return;
        }
        if (count >= size) {
            head = 0;
            size = 0;
            return;
        }
        head += count;
        size -= count;
        if (head >= 64 && head >= x.length / 2) {
            compact();
        }
    }

    private void compact() {
        if (head == 0) {
            return;
        }
        if (size > 0) {
            System.arraycopy(x, head, x, 0, size);
            System.arraycopy(y, head, y, 0, size);
            System.arraycopy(z, head, z, 0, size);
            System.arraycopy(times, head, times, 0, size);
        }
        head = 0;
    }

    private int lowerBound(float target) {
        int lo = 0, hi = size;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (times[head + mid] < target) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    interface PointSink {
        void add(float x, float y, float z, float life);

        void replaceLast(float x, float y, float z, float life);

        float lastDistanceSquared(float x, float y, float z);

        boolean isEmpty();
    }

    private record Distinct(PointSink out) {

        void add(float x, float y, float z, float life) {
            if (!out.isEmpty() && out.lastDistanceSquared(x, y, z) <= COINCIDENT_DISTANCE_SQ) {
                out.replaceLast(x, y, z, life);
            } else {
                out.add(x, y, z, life);
            }
        }
    }
}
