package net.renan.photonplugin.viewer.neo.sim.trail;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.neo.model.object.TrailConfig;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;
import net.renan.photonplugin.viewer.neo.sim.ConfigOverrides;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.*;

public final class TrailEmitterSim {
    private static final int MAX_COLOR_STEPS = 4;

    private static final int MAX_RIBBON_VERTICES = 256;
    // Photon's cap on the points one smoothed gap may gain: a head that jumps far in a tick must not stall the frame
    private static final int MAX_SMOOTH_STEPS = 256;
    // two path points closer than this (squared) are the same point
    private static final float COINCIDENT_DISTANCE_SQ = 1e-8f;

    private final TrailConfig authored;
    private final java.util.Map<String, Object> overrides = new java.util.HashMap<>();
    private final MemRandom mem;
    private final boolean standalone;
    private final PartialValue<Vec3> headPosition;
    private final List<Tail> rawTails = new ArrayList<>();
    // Window lifetime mode: the path is recorded with a clock and what shows is the last `window` ticks
    private final TrailHistory history = new TrailHistory();
    private TrailConfig config;
    private Supplier<Float> lifetimeSupplier;
    private Supplier<Float> widthMultiplier;
    private PartialValue<float[]> colorMultiplier;
    private IntSupplier emitterColor = () -> -1;
    private DoubleUnaryOperator emitterT = partial -> 0;
    private Runnable onUpdate;
    private boolean dieWhenAllTailsRemoved = true;
    private boolean removed;
    private float delay;
    private float age;
    private SceneNode node;
    private List<Tail> tails = rawTails;
    private BooleanSupplier windowModeSupplier = () -> config.lifetimeWindow;
    private Supplier<Float> maxRetentionSupplier;
    private boolean windowActive;
    private float tickWindow = -1;
    private float frameStartWindow = -1;
    private float frameStartClock;
    private boolean recordPending = true;
    private boolean windowVisible;
    // a trail that follows a Local / Custom simulation space is recorded in that space and drawn through localToWorld
    private UnaryOperator<Vec3> worldToLocal;
    private UnaryOperator<Vec3> localToWorld;
    private PartialValue<Vec3> simHead;
    // Ribbon strips take their points from the live particles each frame instead of recording a path
    private Consumer<Float> ribbonPreparer;

    public TrailEmitterSim(TrailConfig config, Transform sceneTransform, Random random) {
        this.config = config;
        this.authored = config;
        this.mem = new MemRandom(random);
        this.standalone = true;
        this.headPosition = partial -> sceneTransform.position().copy();
        this.lifetimeSupplier = () -> (float) config.time;
        this.delay = config.startDelay;
        this.emitterT = partial -> standaloneT((float) partial);
    }

    public TrailEmitterSim(TrailConfig config, Random random, PartialValue<Vec3> headPosition) {
        this.config = config;
        this.authored = config;
        this.mem = new MemRandom(random);
        this.standalone = false;
        this.headPosition = headPosition;
        this.lifetimeSupplier = () -> (float) config.time;
        this.delay = config.startDelay;
    }

    // Smooths the trail: between two consecutive vertices farther apart than the minimum distance (at least 0.05),
    // inserts Catmull-Rom points with interpolated life, color and width. Nearly straight runs (cosine with the
    // previous segment > 0.99) get no points. With up to 2 vertices it returns the list itself. A Window trail counts
    // the points by the gap over the minimum distance, a per-vertex one by its square; both are capped.
    private static List<Tail> generateSmoothPath(List<Tail> vertices, float distance, boolean window) {
        if (vertices.size() <= 2) {
            return vertices;
        }
        List<Tail> smooth = new ArrayList<>();
        float minDistanceSq = Math.max(distance, 0.05f) * Math.max(distance, 0.05f);
        Vec3 prevDir = null;
        int last = vertices.size() - 1;
        for (int i = 0; i < last; i++) {
            Tail currTail = vertices.get(i);
            Tail nextTail = vertices.get(i + 1);
            Vec3 curr = currTail.position;
            Vec3 next = nextTail.position;
            Vec3 dir = new Vec3(next).sub(curr);
            smooth.add(currTail.copy());
            if (dir.lengthSquared() <= 1e-12f || !Float.isFinite(dir.lengthSquared())) {
                continue;
            }
            dir.normalize();

            if (prevDir != null && dir.dot(prevDir) > 0.99f) {
                prevDir = dir;
                continue;
            }
            float distSq = new Vec3(curr).sub(next).lengthSquared();
            if (distSq > minDistanceSq) {
                int steps = Math.min(MAX_SMOOTH_STEPS, window
                        ? (int) Math.ceil(Math.sqrt(distSq / minDistanceSq))
                        : (int) (distSq / minDistanceSq));
                for (int j = 1; j < steps; j++) {
                    float t = j / (float) steps;
                    Vec3 interp = catmullRom(vertices.get(Math.max(i - 1, 0)).position, curr, next,
                            vertices.get(Math.min(i + 2, last)).position, t);
                    smooth.add(new Tail(interp,
                            lerp(t, currTail.life, nextTail.life),
                            lerp(t, currTail.r, nextTail.r), lerp(t, currTail.g, nextTail.g),
                            lerp(t, currTail.b, nextTail.b), lerp(t, currTail.a, nextTail.a),
                            lerp(t, currTail.width, nextTail.width)));
                }
            }
            prevDir = dir;
        }
        smooth.add(vertices.get(last).copy());
        return smooth;
    }

    private static Vec3 lerpVec(Vec3 a, Vec3 b, float t) {
        return new Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
    }

    private static float lerp(float t, float a, float b) {
        return a + (b - a) * t;
    }

    private static Vec3 catmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return new Vec3(
                0.5f * (2 * p1.x + (-p0.x + p2.x) * t + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * t2 + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * t3),
                0.5f * (2 * p1.y + (-p0.y + p2.y) * t + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * t2 + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * t3),
                0.5f * (2 * p1.z + (-p0.z + p2.z) * t + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * t2 + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * t3));
    }

    private static int packColor(float[] real, float r, float g, float b, float a) {
        return ColorMath.pack(channel(real[3] * a), channel(real[0] * r), channel(real[1] * g), channel(real[2] * b));
    }

    private static int channel(float v) {
        return Math.max(0, Math.min(255, Math.round(v * 255f)));
    }

    // How far each side of every section may reach so the ribbon does not fold over in a turn tighter than its width
    private static float[] ribbonSides(List<Section> sections, Vec3 cameraPos, float facing) {
        int n = sections.size();
        float[] positions = new float[3 * n];
        float[] offsets = new float[3 * n];
        float[] views = new float[3 * n];
        for (int k = 0; k < n; k++) {
            Section s = sections.get(k);
            int p = 3 * k;
            float x = s.position().x - cameraPos.x, y = s.position().y - cameraPos.y, z = s.position().z - cameraPos.z;
            positions[p] = x;
            positions[p + 1] = y;
            positions[p + 2] = z;
            offsets[p] = s.side().x * s.width();
            offsets[p + 1] = s.side().y * s.width();
            offsets[p + 2] = s.side().z * s.width();
            float distance = (float) Math.sqrt(x * x + y * y + z * z);
            float inverse = distance > 0f ? 1f / distance : 0f;
            views[p] = x * inverse;
            views[p + 1] = y * inverse;
            views[p + 2] = z * inverse;
        }
        float[] sides = new float[2 * n];
        RibbonSides.scales(positions, offsets, views, n, facing, sides);
        return sides;
    }

    public void setLifetimeSupplier(Supplier<Float> supplier) {
        this.lifetimeSupplier = supplier;
    }

    public void setWindowModeSupplier(BooleanSupplier supplier) {
        this.windowModeSupplier = supplier;
    }

    /**
     * An upper bound of the lifetime over the trail's life: the window's samples are kept this long.
     */
    public void setMaxRetentionSupplier(Supplier<Float> supplier) {
        this.maxRetentionSupplier = supplier;
    }

    // simHead: the head already in the simulation space (a particle knows it; converting its world position with the
    // current matrix would smear the interpolation when the space moves between two ticks)
    public void setLocalSpace(UnaryOperator<Vec3> worldToLocal, UnaryOperator<Vec3> localToWorld, PartialValue<Vec3> simHead) {
        this.worldToLocal = worldToLocal;
        this.localToWorld = localToWorld;
        this.simHead = simHead;
    }

    /**
     * Makes this a ribbon strip: before each frame preparer fills in the points through {@link #setRibbonPoints}.
     */
    public void setRibbonPreparer(Consumer<Float> preparer) {
        this.ribbonPreparer = preparer;
        this.delay = 0;
    }

    // The strip's points, oldest first: width and colour over the trail are applied here
    public void setRibbonPoints(List<RibbonPoint> points) {
        rawTails.clear();
        int total = points.size();
        for (int i = 0; i < total; i++) {
            RibbonPoint point = points.get(i);
            float t = total > 1 ? i / (total - 1f) : 0f;
            float width = (float) config.widthOverTrail.get(t, mem.of("trails-widthOverTrail")) * point.sizeFactor();
            int trailColor = (int) Math.round(config.colorOverTrail.get(t, mem.of("trails-colorOverTrail")));
            rawTails.add(new Tail(point.position(), 20f,
                    point.rgba()[0] * ColorMath.red(trailColor) / 255f, point.rgba()[1] * ColorMath.green(trailColor) / 255f,
                    point.rgba()[2] * ColorMath.blue(trailColor) / 255f, point.rgba()[3] * ColorMath.alpha(trailColor) / 255f,
                    width));
        }
        tails = rawTails;
    }

    public boolean isRibbon() {
        return ribbonPreparer != null;
    }

    public void setWidthMultiplier(Supplier<Float> supplier) {
        this.widthMultiplier = supplier;
    }

    public void setColorMultiplier(PartialValue<float[]> supplier) {
        this.colorMultiplier = supplier;
    }

    public void setEmitterColor(IntSupplier supplier) {
        this.emitterColor = supplier;
    }

    public void setEmitterT(DoubleUnaryOperator supplier) {
        this.emitterT = supplier;
    }

    public void setDieWhenAllTailsRemoved(boolean value) {
        this.dieWhenAllTailsRemoved = value;
    }

    public void setOnUpdate(Runnable onUpdate) {
        this.onUpdate = onUpdate;
    }

    public void setDelay(float delay) {
        this.delay = delay;
    }

    public float delay() {
        return delay;
    }

    public boolean isRemoved() {
        return removed;
    }

    public void setRemoved(boolean removed) {
        this.removed = removed;
    }

    // Winds the trail down (Photon's non-forced remove): it stops growing and its vertices fade out.
    public void windDown() {
        removed = true;
    }

    public SceneNode node() {
        return node;
    }

    public void setNode(SceneNode node) {
        this.node = node;
    }

    public boolean isVisible() {
        return node == null || node.isVisible();
    }

    public void setOverride(String path, Object value) {
        if (!java.util.Objects.equals(overrides.put(path, value), value)) {
            config = ConfigOverrides.apply(authored, overrides);
        }
    }

    public TrailConfig config() {
        return config;
    }

    public boolean isAlive() {
        if (removed) {
            return dieWhenAllTailsRemoved && (windowActive ? windowVisible : !tails.isEmpty());
        }
        return true;
    }

    public boolean isFinishedForGood() {
        return standalone && !config.looping && config.duration > 0 && age > config.duration && !isAlive();
    }

    // Photon's Emitter.getT(partialTicks) for a standalone trail: the t of the last tick advanced by partial / duration,
    // clamped unless looping.
    // Light levels {block, sky} at the fraction of the tick being drawn (Photon's getRealLight(partial)); full bright
    // without "Fixed Light".
    public int[] light(float partial) {
        if (!config.lights.enable()) {
            return new int[]{15, 15};
        }
        double at = emitterT.applyAsDouble(partial);
        return new int[]{Math.clamp(config.lights.getBlockLight(at, mem), 0, 15),
                Math.clamp(config.lights.getSkyLight(at, mem), 0, 15)};
    }

    private double standaloneT(float partial) {
        if (config.duration <= 0) {
            return 0;
        }
        double t = config.looping ? (age % config.duration) / config.duration : Math.min(age / config.duration, 1.0);
        double at = t + partial / (double) config.duration;
        return config.looping ? at : Math.max(0.0, Math.min(at, 1.0));
    }

    public void tick(float dt) {
        // each tick samples the head once, at its start (a tick in several steps would stamp the same head later)
        frameStartClock = history.clock();
        frameStartWindow = tickWindow;
        recordPending = true;
        updateTick(dt);
        if (standalone) {
            age += dt;
            if (!removed && !config.looping && config.duration > 0 && age >= config.duration) {
                removed = true;
            }
        }
    }

    private void updateTick(float dt) {
        if (delay > 0) {
            delay -= dt;
            return;
        }
        update(dt);
    }

    private void update(float dt) {
        boolean window = windowModeSupplier.getAsBoolean();
        if (window != windowActive) {
            windowActive = window;
            history.clear();
            rawTails.clear();
            tails = rawTails;
            tickWindow = frameStartWindow = -1;
            frameStartClock = 0f;
            recordPending = true;
            windowVisible = false;
        }
        if (windowActive) {
            updateWindow(dt);
        } else {
            updateTails(dt);
            updateRawTailsProperties();
            tails = config.smoothInterpolation ? generateSmoothPath(rawTails, config.minVertexDistance, false) : rawTails;
        }
        if (onUpdate != null) {
            onUpdate.run();
        }
    }

    private Vec3 historyHead(float partial) {
        if (worldToLocal != null && simHead != null) {
            return simHead.at(partial);
        }
        Vec3 world = headPosition.at(partial);
        return worldToLocal != null ? worldToLocal.apply(world) : world;
    }

    private void updateWindow(float dt) {
        float rawWindow = lifetimeSupplier.get();
        float currentWindow = Float.isFinite(rawWindow) && rawWindow > 0f ? rawWindow : 0f;
        tickWindow = currentWindow;
        if (recordPending && !removed) {
            history.record(historyHead(0f), config.minVertexDistance, currentWindow);
        }
        recordPending = false;
        history.advance(dt);
        float rawRetention = maxRetentionSupplier != null ? maxRetentionSupplier.get() : currentWindow;
        float retention = Float.isFinite(rawRetention) && rawRetention > currentWindow ? rawRetention : currentWindow;
        // retention runs from the frame start, where the drawn window ends at partial 0
        history.evictOlderThan(retention + (history.clock() - frameStartClock));
        windowVisible = currentWindow > 0f && history.hasSampleAtOrAfter(frameStartClock - currentWindow);
    }

    // The window as drawn at this fraction of the tick: the clock and the window length lerp between the start and the
    // end of the tick, the live head ends the path, and the width / colour over the trail are applied to the result.
    private List<Tail> projectWindowFrame(float partial) {
        List<Tail> points = new ArrayList<>();
        if (tickWindow < 0) {
            return points;
        }
        float pt = Math.max(0f, Math.min(1f, partial));
        float renderClock = frameStartClock + pt * Math.max(0f, history.clock() - frameStartClock);
        float startWindow = frameStartWindow >= 0 ? frameStartWindow : tickWindow;
        float window = startWindow + (tickWindow - startWindow) * pt;
        history.projectFrame(renderClock, window, removed ? null : historyHead(partial), new TrailHistory.PointSink() {
            public void add(float x, float y, float z, float life) {
                points.add(new Tail(new Vec3(x, y, z), life, 1, 1, 1, 1, 0.2f));
            }

            public void replaceLast(float x, float y, float z, float life) {
                Tail last = points.get(points.size() - 1);
                last.position.set(x, y, z);
                last.life = life;
            }

            public float lastDistanceSquared(float x, float y, float z) {
                Vec3 p = points.get(points.size() - 1).position;
                float dx = p.x - x, dy = p.y - y, dz = p.z - z;
                return dx * dx + dy * dy + dz * dz;
            }

            public boolean isEmpty() {
                return points.isEmpty();
            }
        });
        TrailLength.trim(points, config.maxLength, null);
        updateProperties(points);
        List<Tail> result = config.smoothInterpolation ? generateSmoothPath(points, config.minVertexDistance, true) : points;
        // on the points drawn, so smoothing can't round off where the fade starts
        TrailLength.fade(result, config.maxLength, config.lengthFade, null);
        if (localToWorld != null) {
            for (Tail tail : result) {
                tail.position.set(localToWorld.apply(tail.position));
            }
        }
        return result;
    }

    // Ages the trail vertices and discards those with negative life. While the emitter has not been removed, the head
    // position is appended as a new vertex if it has moved at least minVertexDistance since the last one. If it hasn't
    // and there is a single vertex, that vertex is moved to the head and its life is renewed.
    private void updateTails(float dt) {
        for (Tail tail : rawTails) {
            tail.life -= dt;
        }
        rawTails.removeIf(tail -> tail.life < 0);

        if (!removed) {
            Vec3 headPos = headPosition.at(0f);
            boolean shouldAdd = true;
            if (!rawTails.isEmpty()) {
                Vec3 last = rawTails.get(rawTails.size() - 1).position;
                float minVertexDistance = config.minVertexDistance;
                if (new Vec3(headPos).sub(last).lengthSquared() < minVertexDistance * minVertexDistance) {
                    shouldAdd = false;
                }
            }
            if (shouldAdd) {
                rawTails.add(new Tail(headPos, lifetimeSupplier.get(), 1, 1, 1, 1, 0.2f));
            } else if (rawTails.size() == 1) {
                Tail only = rawTails.get(0);
                only.position.set(headPos);
                only.life = lifetimeSupplier.get();
            }
        }
    }

    private void updateRawTailsProperties() {
        updateProperties(rawTails);
    }

    private void updateProperties(List<Tail> list) {
        int size = list.size();
        if (size > 1) {
            for (int i = 0; i < size; i++) {
                updateRawTrailProperties(list, i, size);
            }
        } else if (size == 1) {
            updateRawTrailProperties(list, 0, 2);
        }
    }

    private void updateRawTrailProperties(List<Tail> list, int index, int size) {
        Tail tail = list.get(index);
        float t = ((float) index) / (size - 1);

        int color = (int) Math.round(config.colorOverTrail.get(t, mem.of("trails-colorOverTrail")));
        tail.r = ColorMath.red(color) / 255f;
        tail.g = ColorMath.green(color) / 255f;
        tail.b = ColorMath.blue(color) / 255f;
        tail.a = ColorMath.alpha(color) / 255f;

        float width = (float) config.widthOverTrail.get(t, mem.of("trails-widthOverTrail"));
        if (widthMultiplier != null) {
            width *= widthMultiplier.get();
        }
        tail.width = width;
    }

    private UvRect uvs(int tailIndex, int size, float partial) {
        boolean animated = config.uvAnimation != null && config.uvAnimation.enable();
        if (config.uvMode == TrailConfig.UvMode.STRETCH) {
            float u0 = tailIndex / (size - 1f);
            float u1 = (tailIndex + 1f) / (size - 1f);
            float v0 = 0;
            float v1 = 1;
            if (animated) {
                UvRect cell = config.uvAnimation.getUvs(emitterT.applyAsDouble(partial), mem);
                float x = cell.u0();
                float y = cell.v0();
                float w = cell.u1() - cell.u0();
                float h = cell.v1() - cell.v0();
                u0 = x + w * u0;
                v0 = y + h * v0;
                u1 = x + w * u1;
                v1 = y + h * v1;
            }
            return new UvRect(u0, v0, u1, v1);
        }
        return animated ? config.uvAnimation.getUvs(emitterT.applyAsDouble(partial), mem) : UvRect.FULL;
    }

    private float[] realColor(float partial) {
        int emitter = emitterColor.getAsInt();
        float[] c = {ColorMath.red(emitter) / 255f, ColorMath.green(emitter) / 255f,
                ColorMath.blue(emitter) / 255f, ColorMath.alpha(emitter) / 255f};
        if (colorMultiplier != null) {
            float[] m = colorMultiplier.at(partial);
            c[0] *= m[0];
            c[1] *= m[1];
            c[2] *= m[2];
            c[3] *= m[3];
        }
        return c;
    }

    // Builds the trail's drawable segments for the frame at the given tick fraction. The head, interpolated by partial,
    // enters as the last vertex, and the first run is cut by interpolation according to the same fraction, so the trail
    // does not "jump" from tick to tick. Empty while there is a delay or no vertex.
    public List<Segment> buildSegments(Vec3 cameraPos, float partial) {
        List<Segment> out = new ArrayList<>();
        if (ribbonPreparer != null) {
            ribbonPreparer.accept(partial);
        }
        if (delay > 0) {
            return out;
        }
        // a ribbon strip and a Window trail come already cut to this frame, head included
        boolean fixedFrame = ribbonPreparer != null || windowActive;
        List<Tail> list;
        if (fixedFrame) {
            list = ribbonPreparer != null ? new ArrayList<>(tails) : projectWindowFrame(partial);
        } else {
            if (tails.isEmpty()) {
                return out;
            }
            list = projectPerVertexFrame(partial);
        }
        int size = list.size();
        if (size < 2) {
            return out;
        }

        // the oldest raw points set the pace the first run is cut at (the length cut composes with it)
        float lerpDur = 0;
        float t = 0;
        if (!fixedFrame && rawTails.size() > 1) {
            lerpDur = rawTails.get(1).life - rawTails.get(0).life;
            if (lerpDur > 1e-6f) {
                t = 1 - (rawTails.get(0).life + 1 - partial) / lerpDur;
            }
        }

        float[] real = realColor(partial);
        List<Section> sections = new ArrayList<>(size);
        boolean hasSide = false;
        float widthSum = 0;
        float lastX = 0, lastY = 0, lastZ = 0;
        for (int i = 0; i < size - 1; i++) {
            Tail tail = list.get(i);
            Tail nextTail = list.get(i + 1);
            Vec3 pos = new Vec3(tail.position);
            Vec3 next = nextTail.position;
            if (!fixedFrame) {
                if (tail.life - partial < 0f && nextTail.life - partial < 0) {
                    continue;
                }
                if (lerpDur > 1e-6f) {
                    float currT = tail.life / lerpDur;
                    float nextT = nextTail.life / lerpDur;
                    if (nextT < t) {
                        continue;
                    }
                    if (currT <= t && t <= nextT && nextT - currT > 1e-6f) {
                        pos.lerp(next, (t - currT) / (nextT - currT));
                    }
                }
            }
            float vx = next.x - pos.x, vy = next.y - pos.y, vz = next.z - pos.z;
            if (!(vx * vx + vy * vy + vz * vz > COINCIDENT_DISTANCE_SQ)) {
                continue;
            }
            float x = pos.x - cameraPos.x, y = pos.y - cameraPos.y, z = pos.z - cameraPos.z;
            float sx = vy * z - vz * y, sy = vz * x - vx * z, sz = vx * y - vy * x;
            float length = sx * sx + sy * sy + sz * sz;
            if (length > 0f && Float.isFinite(length)) {
                float inverse = (float) (1 / Math.sqrt(length));
                sx *= inverse;
                sy *= inverse;
                sz *= inverse;
            } else {
                // the segment points straight at the camera: it keeps the side of the one before
                if (!hasSide) {
                    continue;
                }
                sx = lastX;
                sy = lastY;
                sz = lastZ;
            }
            if (!hasSide) {
                lastX = sx;
                lastY = sy;
                lastZ = sz;
                hasSide = true;
            }
            UvRect uv = uvs(i, size, partial);
            widthSum += tail.width;
            sections.add(new Section(pos, new Vec3((lastX + sx) * 0.5f, (lastY + sy) * 0.5f, (lastZ + sz) * 0.5f),
                    tail.width, packColor(real, tail.r, tail.g, tail.b, tail.a), uv.u0(), uv.v0(), uv.v1()));
            lastX = sx;
            lastY = sy;
            lastZ = sz;
        }

        int headIndex = size - 1;
        if (headIndex > 0 && hasSide) {
            Tail head = list.get(headIndex);
            UvRect uv = uvs(headIndex - 1, size, partial);
            // the head takes the last segment's side as it is, and continues with its u1
            sections.add(new Section(new Vec3(head.position), new Vec3(lastX, lastY, lastZ), head.width,
                    packColor(real, head.r, head.g, head.b, head.a), uv.u1(), uv.v0(), uv.v1()));
        }

        if (sections.size() > MAX_RIBBON_VERTICES) {
            List<Section> kept = new ArrayList<>(MAX_RIBBON_VERTICES);
            for (int k = 0; k < MAX_RIBBON_VERTICES; k++) {
                kept.add(sections.get(Math.round(k * (sections.size() - 1f) / (MAX_RIBBON_VERTICES - 1))));
            }
            sections = kept;
        }

        float[] sides = ribbonSides(sections, cameraPos, widthSum < 0 ? -1 : 1);
        boolean crop = !config.squashTextureInTurns;
        for (int k = 0; k + 1 < sections.size(); k++) {
            addSegments(out, sections.get(k), sections.get(k + 1), sides[2 * k], sides[2 * k + 1], sides[2 * k + 2],
                    sides[2 * k + 3], crop);
        }
        return out;
    }

    // The run between two sections, split in a few colour steps; each step is a flat quad of its own.
    private void addSegments(List<Segment> out, Section a, Section b, float plusA, float minusA, float plusB,
                             float minusB, boolean crop) {
        if (a.side().length() < 1e-5f || b.side().length() < 1e-5f) {
            return;
        }
        int delta = Math.max(Math.max(Math.abs(ColorMath.alpha(a.color()) - ColorMath.alpha(b.color())),
                        Math.abs(ColorMath.red(a.color()) - ColorMath.red(b.color()))),
                Math.max(Math.abs(ColorMath.green(a.color()) - ColorMath.green(b.color())),
                        Math.abs(ColorMath.blue(a.color()) - ColorMath.blue(b.color()))));
        int steps = Math.max(1, Math.min(MAX_COLOR_STEPS, (delta + 31) / 32));
        boolean whole = plusA == 1f && minusA == 1f && plusB == 1f && minusB == 1f;
        for (int s = 0; s < steps; s++) {
            float t0 = s / (float) steps;
            float t1 = (s + 1) / (float) steps;
            Vec3 side0 = lerpVec(a.side(), b.side(), t0);
            Vec3 side1 = lerpVec(a.side(), b.side(), t1);
            float len0 = side0.length();
            float len1 = side1.length();
            if (len0 < 1e-5f || len1 < 1e-5f) {
                continue;
            }

            float w0 = 2f * (a.width() + (b.width() - a.width()) * t0) * len0;
            float w1 = 2f * (a.width() + (b.width() - a.width()) * t1) * len1;
            int color = ColorMath.blendArgb(a.color(), b.color(), (t0 + t1) * 0.5f);
            RenderItem.RibbonCut cut = whole ? null : new RenderItem.RibbonCut(
                    lerp(t0, plusA, plusB), lerp(t0, minusA, minusB), lerp(t1, plusA, plusB), lerp(t1, minusA, minusB), crop);
            out.add(new Segment(lerpVec(a.position(), b.position(), t0), lerpVec(a.position(), b.position(), t1),
                    side0.normalize(), side1.normalize(), w0, w1, color, color,
                    new UvRect(a.u() + (b.u() - a.u()) * t0, a.v0(), a.u() + (b.u() - a.u()) * t1, a.v1()), cut));
        }
    }

    // A per-vertex trail's points for the frame: the stored path, cut to Max Length with the live head ending it (the
    // renderer then pushes that head itself). The head keeps the colour of the oldest point as it was before the fade.
    private List<Tail> projectPerVertexFrame(float partial) {
        Vec3 headPos = headPosition.at(partial);
        List<Tail> list;
        float[] headRgba = null;
        if (config.maxLength > 0f) {
            list = new ArrayList<>(tails.size());
            for (int i = TrailLength.oldestWithin(rawTails, config.maxLength, headPos); i < rawTails.size(); i++) {
                list.add(rawTails.get(i).copy());
            }
            TrailLength.trim(list, config.maxLength, headPos);
            updateProperties(list);
            if (config.smoothInterpolation) {
                list = generateSmoothPath(list, config.minVertexDistance, false);
            }
            if (config.lengthFade > 0f && !list.isEmpty()) {
                Tail oldest = list.get(0);
                headRgba = new float[]{oldest.r, oldest.g, oldest.b, oldest.a};
                TrailLength.fade(list, config.maxLength, config.lengthFade, headPos);
            }
        } else {
            list = new ArrayList<>(tails);
        }
        if (list.isEmpty()) {
            return list;
        }
        Vec3 lastPos = list.get(list.size() - 1).position;
        if (lastPos.x != headPos.x || lastPos.y != headPos.y || lastPos.z != headPos.z) {
            Tail oldest = list.get(0);
            float[] c = headRgba != null ? headRgba : new float[]{oldest.r, oldest.g, oldest.b, oldest.a};
            list.add(new Tail(new Vec3(headPos), 100, c[0], c[1], c[2], c[3], oldest.width));
        }
        return list;
    }

    public record RibbonPoint(Vec3 position, float[] rgba, float sizeFactor) {
    }

    // cut: how far each side of the two ends reaches (null: all the way); see RenderItem.RibbonCut
    public record Segment(Vec3 a, Vec3 b, Vec3 sideA, Vec3 sideB, float widthA, float widthB, int colorA,
                          int colorB, UvRect uv, RenderItem.RibbonCut cut) {
    }

    // One cross-section of the ribbon: its centre, the (not normalized) side it extends along, and what it is drawn with
    private record Section(Vec3 position, Vec3 side, float width, int color, float u, float v0, float v1) {
    }

    static final class Tail {
        final Vec3 position;
        float life;
        float r;
        float g;
        float b;
        float a;
        float width;

        Tail(Vec3 position, float life, float r, float g, float b, float a, float width) {
            this.position = new Vec3(position);
            this.life = life;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
            this.width = width;
        }

        Tail copy() {
            return new Tail(position, life, r, g, b, a, width);
        }
    }
}