package net.renan.photonplugin.viewer.neo.sim.trail;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.AraTrailConfig;
import net.renan.photonplugin.viewer.neo.sim.ConfigOverrides;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;

import java.util.*;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

// Simulates a trail: stores the points emitted as the node moves, applies optional physics (gravity, damping), spends
// each point's life and builds the vertex ribbon the renderer draws. Unlike the mod, the points don't collide with
// blocks. The points live in the trail's space (world, node-local or custom node); the conversion is done when emitting
// and when building the ribbon.
public final class AraTrailSim {
    private static final float EPSILON = 1e-5f;

    private final AraTrailConfig authored;
    private final Map<String, Object> overrides = new HashMap<>();
    private final SceneNode node;
    private final Function<String, SceneNode> customSpaceResolver;
    private final Random random;
    private final Map<String, Float> memRandom = new HashMap<>();
    private final List<Point> points = new ArrayList<>();
    private AraTrailConfig config;
    private Vec3 velocity = new Vec3(0, 0, 0);
    private Vec3 prevPosition;
    private float accumTime;
    private float age;
    private boolean removed;

    private PartialValue<Vec3> worldPositionSupplier;
    private Supplier<Vec3> worldUpSupplier;
    private Supplier<Vec3> worldForwardSupplier;
    private Supplier<Vec3> worldRightSupplier;

    private Supplier<Float> lifetimeSupplier;

    private PartialValue<float[]> colorMultiplierSupplier;
    private PartialValue<Float> thicknessMultiplierSupplier;
    private DoubleSupplier emitterTSupplier;
    private boolean dieWhenAllTailsRemoved = true;
    private Runnable onUpdate;

    private float lifeTime;
    private float thicknessMultiplier = 1f;
    private float[] colorMultiplier = {1f, 1f, 1f, 1f};

    public AraTrailSim(AraTrailConfig config, SceneNode node, Function<String, SceneNode> customSpaceResolver,
                       Random random) {
        this.config = config;
        this.authored = config;
        this.node = node;
        this.customSpaceResolver = customSpaceResolver;
        this.random = random;
        this.lifeTime = config.time;
        warmUp();
    }

    public AraTrailSim(AraTrailConfig config, SceneNode node, Function<String, SceneNode> customSpaceResolver,
                       Random random, PartialValue<Vec3> position, Supplier<Vec3> up, Supplier<Vec3> forward,
                       Supplier<Vec3> right) {
        this.config = config;
        this.authored = config;
        this.node = node;
        this.customSpaceResolver = customSpaceResolver;
        this.random = random;
        this.worldPositionSupplier = position;
        this.worldUpSupplier = up;
        this.worldForwardSupplier = forward;
        this.worldRightSupplier = right;
        this.lifeTime = config.time;
        prevPosition = worldPosition();
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    // Catmull-Rom interpolation between p1 and p2 (p0 and p3 are the neighbors that define the curve); used to smooth
    // the trail when smoothness > 1.
    private static float catmullRom(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t;
        return 0.5f * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2
                + (-p0 + 3 * p1 - 3 * p2 + p3) * t2 * t);
    }

    private static Vec3 catmullRom3(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float t) {
        return new Vec3(catmullRom(p0.x, p1.x, p2.x, p3.x, t), catmullRom(p0.y, p1.y, p2.y, p3.y, t),
                catmullRom(p0.z, p1.z, p2.z, p3.z, t));
    }

    private static int catmullRomColor(int c0, int c1, int c2, int c3, float t) {
        int a = Math.round(catmullRom(ColorMath.alpha(c0), ColorMath.alpha(c1), ColorMath.alpha(c2), ColorMath.alpha(c3), t));
        int r = Math.round(catmullRom(ColorMath.red(c0), ColorMath.red(c1), ColorMath.red(c2), ColorMath.red(c3), t));
        int g = Math.round(catmullRom(ColorMath.green(c0), ColorMath.green(c1), ColorMath.green(c2), ColorMath.green(c3), t));
        int b = Math.round(catmullRom(ColorMath.blue(c0), ColorMath.blue(c1), ColorMath.blue(c2), ColorMath.blue(c3), t));
        return ColorMath.pack(clampByte(a), clampByte(r), clampByte(g), clampByte(b));
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }

    // Distance between two points of the trail.
    private static float distance(Vec3 a, Vec3 b) {
        float dx = a.x - b.x, dy = a.y - b.y, dz = a.z - b.z;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static float distanceSquared(Vec3 a, Vec3 b) {
        float dx = a.x - b.x, dy = a.y - b.y, dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
    }

    private static int withAlphaScaled(int argb, float factor) {
        if (factor >= 1f) {
            return argb;
        }
        return ColorMath.pack(clampByte(Math.round(ColorMath.alpha(argb) * Math.max(0f, factor))),
                ColorMath.red(argb), ColorMath.green(argb), ColorMath.blue(argb));
    }

    // How opaque a point `fromHead` along the trail stays as it nears the Max Length cut.
    static float lengthFadeAlpha(float fromHead, float maxLength, float fade) {
        if (!(maxLength > 0f) || !Float.isFinite(maxLength) || !(fade > 0f)) {
            return 1;
        }
        return clamp01((maxLength - fromHead) / (Math.min(fade, 1f) * maxLength));
    }

    // The oldest of points start..end a run cut to maxLength needs: the one before the segment the cut falls in, which
    // the smoothing spline still takes its tangent from. The spline is never shorter than the polyline.
    static int oldestWithin(List<Point> points, int start, int end, float maxLength) {
        if (!(maxLength > 0f) || !Float.isFinite(maxLength)) {
            return start;
        }
        float length = 0;
        for (int j = end - 1; j > start; j--) {
            length += distance(points.get(j).position, points.get(j + 1).position);
            if (length > maxLength) {
                return j - 1;
            }
        }
        return start;
    }

    // Drops the oldest end of a drawable run (oldest first) so it is at most maxLength long, cutting a new oldest point in
    // where the limit falls. The run may hold the simulated points themselves: they are never mutated.
    static void trimToLength(List<Point> trail, float maxLength) {
        if (!(maxLength > 0f) || !Float.isFinite(maxLength)) {
            return;
        }
        int size = trail.size();
        float remaining = maxLength;
        for (int j = size - 2; j >= 0; j--) {
            float segment = distance(trail.get(j).position, trail.get(j + 1).position);
            if (segment > remaining) {
                float f = remaining / segment;
                int keepFrom = j + 1;
                if (f > 1e-6f) {
                    trail.set(j, Point.lerp(trail.get(j + 1), trail.get(j), f));
                    keepFrom = j;
                }
                trail.subList(0, keepFrom).clear();
                return;
            }
            remaining -= segment;
        }
    }

    // Merges neighbors too close to take a direction from, keeping the newer one: a zero-length end segment (the
    // head drawn back onto the last emitted point, a fully retracted tail) has no tangent and would produce NaN.
    static void dropCoincident(List<Point> trail) {
        int size = trail.size();
        int kept = 0;
        for (int i = 0; i < size; i++) {
            if (i < size - 1 && distanceSquared(trail.get(i).position, trail.get(i + 1).position) < EPSILON) {
                continue;
            }
            trail.set(kept++, trail.get(i));
        }
        trail.subList(kept, size).clear();
    }

    // A camera-facing flat ribbon's tangent: the bisector of the two directions as they look on screen. The plain average
    // leans towards a segment heading at or away from the camera, far enough that the section crosses the other segment.
    static void facingTangent(Vec3 camera, Vec3 position, Vec3 next, Vec3 prev, Vec3 dest) {
        float vx = camera.x - position.x, vy = camera.y - position.y, vz = camera.z - position.z;
        float view = vx * vx + vy * vy + vz * vz;
        if (!(view > 1e-12f)) {
            dest.set(next).add(prev).mul(0.5f);
            return;
        }
        float inverseView = 1f / view;
        float along = (next.x * vx + next.y * vy + next.z * vz) * inverseView;
        float nx = next.x - vx * along, ny = next.y - vy * along, nz = next.z - vz * along;
        along = (prev.x * vx + prev.y * vy + prev.z * vz) * inverseView;
        float px = prev.x - vx * along, py = prev.y - vy * along, pz = prev.z - vz * along;
        float nextLength = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        float prevLength = (float) Math.sqrt(px * px + py * py + pz * pz);
        // a segment heading straight at the camera has no direction on screen: the other one decides
        if (nextLength < 1e-6f && prevLength < 1e-6f) {
            dest.set(next).add(prev).mul(0.5f);
            return;
        }
        if (nextLength < 1e-6f) {
            nx = px;
            ny = py;
            nz = pz;
            nextLength = prevLength;
        } else if (prevLength < 1e-6f) {
            px = nx;
            py = ny;
            pz = nz;
            prevLength = nextLength;
        }
        float halfNext = 0.5f / nextLength, halfPrev = 0.5f / prevLength;
        dest.set(nx * halfNext + px * halfPrev, ny * halfNext + py * halfPrev, nz * halfNext + pz * halfPrev);
        if (dest.lengthSquared() < 1e-8f) {
            dest.set(vy * pz - vz * py, vz * px - vx * pz, vx * py - vy * px).normalize();
        }
    }

    // The direction from the newest point to the point `reach` further along the trail (the far end if it's shorter), as
    // seen from the camera and pointing the way the walk goes. False when there is none on screen.
    static boolean headChord(List<Point> trail, boolean newestFirst, float reach, Vec3 camera, Vec3 dest) {
        int count = trail.size();
        int head = newestFirst ? count - 1 : 0;
        int step = newestFirst ? -1 : 1;
        Vec3 from = trail.get(head).position;
        dest.set(trail.get(newestFirst ? 0 : count - 1).position);
        float travelled = 0;
        for (int j = head; j + step >= 0 && j + step < count; j += step) {
            Vec3 a = trail.get(j).position;
            Vec3 b = trail.get(j + step).position;
            float segment = distance(a, b);
            if (travelled + segment >= reach) {
                float f = segment > 0 ? (reach - travelled) / segment : 0;
                dest.set(a).lerp(b, f);
                break;
            }
            travelled += segment;
        }
        dest.sub(from);
        if (!newestFirst) {
            dest.negate();
        }
        float vx = camera.x - from.x, vy = camera.y - from.y, vz = camera.z - from.z;
        float view = vx * vx + vy * vy + vz * vz;
        if (view > 1e-12f) {
            float along = (dest.x * vx + dest.y * vy + dest.z * vz) / view;
            dest.add(-vx * along, -vy * along, -vz * along);
        }
        if (!(dest.lengthSquared() > 1e-12f)) {
            return false;
        }
        dest.normalize();
        return true;
    }

    // Adds a live sample, first cutting the tail exactly where life crossed 0 since the last culled one; returns the
    // sample if it is culled (dead), else null.
    private static Point appendAlive(List<Point> result, Point sample, Point culled) {
        if (sample.life <= 0) {
            return sample;
        }
        if (culled != null) {
            result.add(Point.lerp(culled, sample, culled.life / (culled.life - sample.life)));
        }
        result.add(sample);
        return null;
    }

    // Born with the physics already settled (Photon's setup()): samples the drivers at the birth pose, runs the warm-up
    // and only then takes the previous position for the velocity estimate. A trail carried by a particle calls this
    // once its suppliers are set, as Photon's gets them in the constructor.
    public void warmUp() {
        refreshDriverData(0f);
        warmup();
        prevPosition = worldPosition();
    }

    public void setLifetimeSupplier(Supplier<Float> supplier) {
        this.lifetimeSupplier = supplier;
    }

    public void setThicknessMultiplierSupplier(PartialValue<Float> supplier) {
        this.thicknessMultiplierSupplier = supplier;
    }

    public void setColorMultiplierSupplier(PartialValue<float[]> supplier) {
        this.colorMultiplierSupplier = supplier;
    }

    public void setEmitterTSupplier(DoubleSupplier supplier) {
        this.emitterTSupplier = supplier;
    }

    public void setDieWhenAllTailsRemoved(boolean value) {
        this.dieWhenAllTailsRemoved = value;
    }

    public void setOnUpdate(Runnable onUpdate) {
        this.onUpdate = onUpdate;
    }

    public boolean isRemoved() {
        return removed;
    }

    // Refreshes the multipliers the driver (the particle carrying the trail) gives at the given tick fraction: 1 when
    // simulating a tick (the state at its end), the drawn partial when building the ribbon.
    private void refreshDriverData(float partial) {
        if (colorMultiplierSupplier != null) {
            colorMultiplier = colorMultiplierSupplier.at(partial);
        }
        if (thicknessMultiplierSupplier != null) {
            thicknessMultiplier = thicknessMultiplierSupplier.at(partial);
        }
        lifeTime = lifetimeSupplier == null ? config.time : lifetimeSupplier.get();
    }

    private int applyColorMultiplier(int argb) {
        if (colorMultiplierSupplier == null) {
            return argb;
        }
        return ColorMath.pack(
                clampByte(Math.round(ColorMath.alpha(argb) * colorMultiplier[3])),
                clampByte(Math.round(ColorMath.red(argb) * colorMultiplier[0])),
                clampByte(Math.round(ColorMath.green(argb) * colorMultiplier[1])),
                clampByte(Math.round(ColorMath.blue(argb) * colorMultiplier[2])));
    }

    public SceneNode node() {
        return node;
    }

    public void setOverride(String path, Object value) {
        if (!Objects.equals(overrides.put(path, value), value)) {
            config = ConfigOverrides.apply(authored, overrides);
        }
    }

    public AraTrailConfig config() {
        return config;
    }

    public boolean isVisible() {
        return node.isVisible();
    }

    public boolean isAlive() {
        if (removed) {
            return dieWhenAllTailsRemoved && points.size() > 1;
        }
        return true;
    }

    public boolean isFinishedForGood() {
        return isStandalone() && !config.looping && removed && !isAlive();
    }

    private float memRandom(String key) {
        return memRandom.computeIfAbsent(key, k -> random.nextFloat());
    }

    private float emitterT() {
        if (emitterTSupplier != null) {
            return (float) emitterTSupplier.getAsDouble();
        }
        if (config.duration <= 0) {
            return 0;
        }
        return config.looping ? (age % config.duration) / config.duration : Math.min(age / config.duration, 1f);
    }

    // The head position at the given tick fraction; 1 is the state at the end of the tick.
    private Vec3 worldPosition(float partial) {
        return worldPositionSupplier != null ? worldPositionSupplier.at(partial).copy() : node.world().position().copy();
    }

    private Vec3 worldPosition() {
        return worldPosition(1f);
    }

    private Vec3 worldForward() {
        return worldForwardSupplier != null ? worldForwardSupplier.get().copy()
                : node.world().rotation().rotate(new Vec3(0, 0, -1));
    }

    private Vec3 worldUp() {
        return worldUpSupplier != null ? worldUpSupplier.get().copy()
                : node.world().rotation().rotate(new Vec3(0, 1, 0));
    }

    private Vec3 worldRight() {
        return worldRightSupplier != null ? worldRightSupplier.get().copy()
                : node.world().rotation().rotate(new Vec3(1, 0, 0));
    }

    // Matrix from world to trail space: identity in WORLD, the node's in LOCAL and the custom node's in CUSTOM
    // (identity if it does not exist).
    private Mat4 worldToTrail() {
        return switch (config.space) {
            case WORLD -> Mat4.identity();
            case LOCAL -> node.worldToLocal();
            case CUSTOM -> {
                SceneNode custom = customSpaceResolver.apply(config.customSpaceId);
                yield custom == null ? Mat4.identity() : custom.worldToLocal();
            }
        };
    }

    private Mat4 trailToWorld() {
        return switch (config.space) {
            case WORLD -> Mat4.identity();
            case LOCAL -> node.localToWorld();
            case CUSTOM -> {
                SceneNode custom = customSpaceResolver.apply(config.customSpaceId);
                yield custom == null ? Mat4.identity() : custom.localToWorld();
            }
        };
    }

    // Pre-simulates the trail in fixed 0.05 s steps during physics.warmup(), so it is born with the physics already
    // settled. Only runs with physics on.
    private void warmup() {
        if (!config.physics.enable()) {
            return;
        }
        float simulatedTime = config.physics.warmup();
        float fixedDt = 0.05f;
        while (simulatedTime > fixedDt) {
            physicsStep(fixedDt);
            emissionStep(fixedDt);
            snapLastPointToTransform();
            updatePointsLifecycle(fixedDt);
            simulatedTime -= fixedDt;
        }
    }

    // dtTicks is in game ticks (1/20 s). The owner's onUpdate runs first (Photon's order), so a trail whose particle has
    // just died already stops emitting on that tick. After markRemoved() the trail stops emitting points but continues
    // until the existing points expire (and, with physics, keep falling). A standalone, non-looping trail is removed
    // when its age passes the duration.
    public void tick(float dtTicks) {
        if (dtTicks <= 0) {
            return;
        }
        if (onUpdate != null) {
            onUpdate.run();
        }
        float timeStep = dtTicks / 20f;
        refreshDriverData(1f);
        if (!removed) {
            age += dtTicks;
            updateVelocity(timeStep);
            if (config.physics.enable()) {
                physicsStep(timeStep);
            }
            emissionStep(timeStep);
            snapLastPointToTransform();
        } else if (config.physics.enable()) {
            physicsStep(timeStep);
        }
        updatePointsLifecycle(timeStep);

        if (!removed && isStandalone() && !config.looping && age >= config.duration) {
            removed = true;
        }
    }

    private boolean isStandalone() {
        return worldPositionSupplier == null;
    }

    public void markRemoved() {
        removed = true;
    }

    // Smoothed node velocity: lerp between the previous and the instantaneous one (displacement / dt) by
    // velocitySmoothing. Each new point is born with this velocity times the inertia, plus the initial velocity.
    private void updateVelocity(float dt) {
        Vec3 current = worldPosition();
        if (dt > 0) {
            Vec3 instant = new Vec3(current).sub(prevPosition).mul(1f / dt);
            velocity = velocity.lerp(instant, config.physics.velocitySmoothing());
        }
        prevPosition = current;
    }

    // Configured gravity, converted from the chosen space (world, local or custom) to the trail's space.
    private Vec3 trailGravity() {
        Vec3 gravity = new Vec3(config.physics.gravity());
        switch (config.physics.gravitySpace()) {
            case LOCAL -> gravity = node.localToWorld().transformDirection(gravity);
            case CUSTOM -> {
                String id = config.physics.gravityCustomSpaceId();
                SceneNode custom = id == null || id.isEmpty() ? null : customSpaceResolver.apply(id);
                if (custom != null) {
                    gravity = custom.localToWorld().transformDirection(gravity);
                }
            }
            default -> {
            }
        }
        return worldToTrail().transformDirection(gravity);
    }

    // Integrates the points: adds gravity to velocity, applies exponential damping (velocity *= (1 - damping)^dt) and
    // moves the position.
    private void physicsStep(float dt) {
        float velocityScale = (float) Math.pow(1 - clamp01(config.physics.damping()), dt);
        Vec3 gravity = trailGravity();
        for (Point point : points) {
            point.velocity.add(new Vec3(gravity).mul(dt));
            point.velocity.mul(velocityScale);
            point.position.add(new Vec3(point.velocity).mul(dt));
        }
    }

    // Emits a new point when timeInterval has passed and the node has moved at least minDistance since the last point
    // (the first point is always emitted).
    private void emissionStep(float dt) {
        accumTime += dt;
        if (accumTime < config.timeInterval || !config.emit) {
            return;
        }
        Vec3 position = worldToTrail().transformPosition(worldPosition());
        if (points.isEmpty() || new Vec3(position).sub(points.get(points.size() - 1).position).length() >= config.minDistance) {
            emitPoint(position);
            accumTime = 0;
        }
    }

    // texcoord accumulates the distance the trail has traveled up to the point (accumulated length).
    private void emitPoint(Vec3 position) {
        float texcoord = points.isEmpty() ? 0
                : points.get(points.size() - 1).texcoord + position.copy().sub(points.get(points.size() - 1).position).length();
        Mat4 worldToTrail = worldToTrail();
        Vec3 normal = worldToTrail.transformDirection(worldForward());
        Vec3 tangent = worldToTrail.transformDirection(worldRight());
        Vec3 pointVelocity = new Vec3(velocity).mul(config.physics.inertia()).add(config.initialVelocity);
        points.add(new Point(position, pointVelocity, tangent, normal, config.initialColor, config.initialThickness,
                texcoord, lifeTime));
    }

    // The newest point follows the node every tick (position, normal, tangent and texcoord). Without emission it
    // becomes discontinuous and stops following.
    private void snapLastPointToTransform() {
        if (points.isEmpty()) {
            return;
        }
        Point last = points.get(points.size() - 1);
        if (!config.emit) {
            last.discontinuous = true;
        }
        if (last.discontinuous) {
            return;
        }
        snapHead(last, worldToTrail(), 1f);
    }

    // Spends the points' life. A point with no life is only removed when the next one (or the next two, with smoothness
    // > 1, because of the curve) is also out of life.
    private void updatePointsLifecycle(float dt) {
        for (int i = points.size() - 1; i >= 0; i--) {
            Point point = points.get(i);
            point.life -= dt;
            if (point.life > 0) {
                continue;
            }
            int next = Math.min(i + 1, points.size() - 1);
            if (config.smoothness <= 1) {
                if (points.get(next).life <= 0) {
                    points.remove(i);
                }
            } else {
                int next2 = Math.min(i + 2, points.size() - 1);
                if (points.get(next).life <= 0 && points.get(next2).life <= 0) {
                    points.remove(i);
                }
            }
        }
    }

    // Initial ribbon frame at the newest point (used in velocity alignment). If the tangent is nearly parallel to
    // forward, it gets a small offset along right so it does not become degenerate.
    private CurveFrame initializeCurveFrame(List<Point> trail) {
        Vec3 point = trail.get(trail.size() - 1).position;
        Vec3 nextPoint = trail.get(trail.size() - 2).position;
        Vec3 tangent = new Vec3(nextPoint).sub(point);
        Vec3 forward = trailToWorld().transformDirection(worldForward());
        float proximity = Math.abs(tangent.copy().normalize().dot(forward));
        if (Math.abs(proximity - 1f) < 1e-4f) {
            tangent.add(trailToWorld().transformDirection(worldRight()).mul(0.01f));
        }
        return new CurveFrame(point, forward, trailToWorld().transformDirection(worldUp()), tangent);
    }

    // One discontinuity-delimited run [start..end] as ribbon vertices (newest first, or oldest first for NewerOnTop).
    // headDistance is how far along the drawn trail the run's newest point lies from the head, which Max Length and
    // Length Fade measure from (Photon's walkSpan).
    private List<RenderVertex> buildSpan(int start, int end, Vec3 cameraPositionWorld, float headDistance) {
        float maxLength = config.maxLength;
        float spanLength = maxLength - headDistance;
        // the points that are drawn: the run cut to Max Length (the spline still takes its tangent from one more point)
        List<Point> trail = renderablePoints(oldestWithin(points, start, end, spanLength), end);
        trimToLength(trail, spanLength);
        dropCoincident(trail);
        if (config.sorting == AraTrailConfig.Sorting.NEWER_ON_TOP) {
            Collections.reverse(trail);
        }
        int count = trail.size();
        if (count < 2) {
            return List.of();
        }
        Vec3 localCamPosition = worldToTrail().transformPosition(cameraPositionWorld);
        CurveFrame frame = config.alignment == AraTrailConfig.Alignment.VELOCITY ? initializeCurveFrame(trail) : null;

        float totalLength = 0;
        for (int i = 0; i < count - 1; i++) {
            totalLength += distance(trail.get(i).position, trail.get(i + 1).position);
        }
        totalLength = Math.max(totalLength, EPSILON);

        float normalizedLife = clamp01(emitterT());
        int timeColor = (int) config.colorOverTime.get(normalizedLife, () -> (double) memRandom("trails-colorOverTime"));
        float timeThickness = (float) config.thicknessOverTime.get(normalizedLife, () -> (double) memRandom("trails-thicknessOverTime"));

        List<RenderVertex> out = new ArrayList<>(count);
        float partialLength = 0;

        float vCoord = config.textureMode == AraTrailConfig.TextureMode.STRETCH
                ? config.uvFactor
                : config.uvFactor * totalLength * (1 - config.tileAnchor);
        if (config.sorting == AraTrailConfig.Sorting.NEWER_ON_TOP) {
            vCoord = 1 - vCoord;
        }

        // the newest end eases from the direction over a half width of trail into the local one, so a segment there too
        // short to point anywhere (a point drifting onto the head) can't swing the tip round from frame to frame
        boolean newestFirst = config.sorting == AraTrailConfig.Sorting.OLDER_ON_TOP;
        boolean viewAligned = config.alignment == AraTrailConfig.Alignment.VIEW;
        float viewThickness = config.thickness * thicknessMultiplier * timeThickness;
        float headReach = 0;
        Vec3 headChord = new Vec3();
        if (viewAligned) {
            headReach = Math.abs(viewThickness * trail.get(newestFirst ? count - 1 : 0).thickness);
            if (!(headReach > 0f) || !headChord(trail, newestFirst, headReach, localCamPosition, headChord)) {
                headReach = 0;
            }
        }

        // per walked point, for RibbonSides: where it is, how far its + side reaches, and the way it is seen along
        float[] positions = new float[3 * count];
        float[] offsets = new float[3 * count];
        float[] normals = new float[3 * count];
        Vec3 facing = new Vec3();
        for (int i = count - 1; i >= 0; i--) {
            Point point = trail.get(i);
            int nextIndex = Math.max(i - 1, 0);
            int prevIndex = Math.min(i + 1, count - 1);
            Vec3 nextV = trail.get(nextIndex).position.copy().sub(point.position);
            Vec3 prevV = point.position.copy().sub(trail.get(prevIndex).position);
            float sectionLength = nextIndex == i ? prevV.length() : nextV.length();
            float fromSpanHead = newestFirst ? partialLength : totalLength - partialLength;
            boolean nextZero = nextV.lengthSquared() < EPSILON;
            boolean prevZero = prevV.lengthSquared() < EPSILON;
            if (!nextZero) {
                nextV.normalize();
            }
            if (!prevZero) {
                prevV.normalize();
            }
            if (nextZero) {
                nextV.set(prevV);
            }
            if (prevZero) {
                prevV.set(nextV);
            }

            Vec3 tangent;
            if (config.alignment == AraTrailConfig.Alignment.LOCAL) {
                tangent = point.tangent.copy().normalize();
            } else if (viewAligned) {
                facingTangent(localCamPosition, point.position, nextV, prevV, facing);
                if (fromSpanHead < headReach) {
                    float local = fromSpanHead / headReach;
                    facing.mul(local).add(new Vec3(headChord).mul(1 - local));
                }
                tangent = facing.copy();
            } else {
                tangent = new Vec3(nextV).add(prevV).mul(0.5f);
                // the trail turns straight back on itself: the two directions cancel (NaN frame)
                if (tangent.lengthSquared() < 1e-8f) {
                    tangent.set(prevV);
                }
            }

            Vec3 normal;
            Vec3 bitangent;
            if (config.alignment == AraTrailConfig.Alignment.LOCAL) {
                normal = point.normal.copy().normalize();
            } else if (viewAligned) {
                normal = new Vec3(localCamPosition).sub(point.position).normalize();
            } else {
                normal = frame.transport(tangent, point.position).copy().normalize();
            }
            if (config.alignment == AraTrailConfig.Alignment.VELOCITY) {
                bitangent = frame.bitangent.copy();
            } else {
                bitangent = Vec3.cross(tangent, normal);
                if (bitangent.lengthSquared() < 1e-12f) {
                    // heading straight at the camera: any section across the view will do
                    boolean flat = Math.abs(normal.y) < 0.9f;
                    bitangent = Vec3.cross(new Vec3(flat ? 0 : 1, flat ? 1 : 0, 0), normal);
                }
            }
            bitangent.normalize();

            float normalizedLength = config.sorting == AraTrailConfig.Sorting.OLDER_ON_TOP
                    ? partialLength / totalLength : (totalLength - partialLength) / totalLength;
            partialLength += sectionLength;
            float normalizedSegmentLife = Float.isInfinite(lifeTime) ? 1f : clamp01(1 - point.life / Math.max(lifeTime, 1e-5f));

            int lengthColor = (int) config.colorOverLength.get(normalizedLength, () -> (double) memRandom("trails-colorOverLength"));
            int segmentColor = (int) config.colorOverSegmentTime.get(normalizedSegmentLife,
                    () -> (double) memRandom("trails-colorOverSegmentTime"));
            int combinedColor = ColorMath.multiplyArgb(point.color,
                    ColorMath.multiplyArgb(timeColor, ColorMath.multiplyArgb(lengthColor, segmentColor)));
            combinedColor = applyColorMultiplier(combinedColor);
            combinedColor = withAlphaScaled(combinedColor,
                    lengthFadeAlpha(headDistance + fromSpanHead, maxLength, config.lengthFade));

            float lengthThickness = (float) config.thicknessOverLength.get(normalizedLength,
                    () -> (double) memRandom("trails-thicknessOverLength"));
            float segmentThickness = (float) config.thicknessOverSegmentTime.get(normalizedSegmentLife,
                    () -> (double) memRandom("trails-thicknessOverSegmentTime"));
            float finalThickness = config.thickness * thicknessMultiplier * point.thickness * timeThickness
                    * segmentThickness * lengthThickness;

            if (config.textureMode == AraTrailConfig.TextureMode.WORLD_TILE) {
                vCoord = config.tileAnchor + point.texcoord * config.uvFactor;
            }
            float u = vCoord;
            float uvDelta = config.textureMode == AraTrailConfig.TextureMode.STRETCH ? sectionLength / totalLength : sectionLength;
            vCoord += config.uvFactor * (config.sorting == AraTrailConfig.Sorting.NEWER_ON_TOP ? uvDelta : -uvDelta);

            int walked = count - 1 - i;
            int p = 3 * walked;
            positions[p] = point.position.x;
            positions[p + 1] = point.position.y;
            positions[p + 2] = point.position.z;
            offsets[p] = bitangent.x * finalThickness;
            offsets[p + 1] = bitangent.y * finalThickness;
            offsets[p + 2] = bitangent.z * finalThickness;
            normals[p] = normal.x;
            normals[p + 1] = normal.y;
            normals[p + 2] = normal.z;
            out.add(new RenderVertex(trailToWorld().transformPosition(point.position), tangent, normal,
                    bitangent, combinedColor, finalThickness, u, u, 1f, 1f));
        }

        // the inside of a turn tighter than the ribbon is wide would fold over: its sides are pulled in
        float[] sides = new float[2 * count];
        float side = viewAligned ? Math.signum(viewThickness) : 0f;
        RibbonSides.scales(positions, offsets, normals, count, side, sides);
        for (int k = 0; k < count; k++) {
            float plus = sides[2 * k];
            float minus = sides[2 * k + 1];
            if (plus != 1f || minus != 1f) {
                RenderVertex v = out.get(k);
                out.set(k, new RenderVertex(v.position(), v.tangent(), v.normal(), v.bitangent(), v.color(),
                        v.thickness(), v.u(), v.vCoord(), plus, minus));
            }
        }
        return out;
    }

    // Ribbons ready to draw at the given tick fraction. Like Photon's renderer it ages every point by the fraction of the
    // tick elapsed, carries the points the same distance further when there is physics, retracts the oldest point of an
    // unsmoothed trail toward the next as it dies, and moves the newest point to the head interpolated by partial; all of
    // that is undone afterwards, so the tick simulation never sees it. Discontinuous points split the trail into runs,
    // and only runs with more than one vertex are returned.
    public List<List<RenderVertex>> buildRenderSpans(Vec3 cameraPositionWorld, float partial) {
        List<List<RenderVertex>> spans = new ArrayList<>();
        if (points.size() < 2) {
            return spans;
        }
        refreshDriverData(partial);

        float ageSeconds = partial / 20f;
        float[] savedLives = new float[points.size()];
        Vec3[] savedPositions = new Vec3[points.size()];
        for (int i = 0; i < points.size(); i++) {
            Point point = points.get(i);
            savedLives[i] = point.life;
            savedPositions[i] = point.position;
            point.life -= ageSeconds;
        }
        if (partial > 0f && config.physics.enable()) {
            extrapolatePhysics(partial, savedPositions);
        }
        Point tail = points.get(0);
        if (config.smoothness <= 1 && !tail.discontinuous && tail.life < 0) {
            float lifeSpan = points.get(1).life - tail.life;
            if (lifeSpan > EPSILON) {
                float f = clamp01(-tail.life / lifeSpan);
                tail.position = tail.position.copy().lerp(points.get(1).position, f);
            }
        }
        // Keeps the head smooth between ticks: the newest point is posed like the emitter at this fraction of the tick
        // (position, orientation, and its texcoord running on from the previous point), for the build only
        Point head = !removed && config.emit && !points.get(points.size() - 1).discontinuous
                ? points.get(points.size() - 1) : null;
        Vec3 savedNormal = null;
        Vec3 savedTangent = null;
        float savedTexcoord = 0;
        if (head != null) {
            savedNormal = head.normal;
            savedTangent = head.tangent;
            savedTexcoord = head.texcoord;
            snapHead(head, worldToTrail(), partial);
        }
        try {
            // the discontinuity-delimited runs [start..end]
            List<int[]> runs = new ArrayList<>();
            int start = 0;
            for (int i = 0; i < points.size(); i++) {
                if (points.get(i).discontinuous || i == points.size() - 1) {
                    runs.add(new int[]{start, i});
                    start = i + 1;
                }
            }
            // how far each run's newest point lies from the head along the drawn trail (the gaps between runs don't count)
            float[] headDistance = new float[runs.size()];
            boolean limited = config.maxLength > 0f && Float.isFinite(config.maxLength);
            if (limited) {
                float distance = 0;
                for (int r = runs.size() - 1; r >= 0; r--) {
                    headDistance[r] = distance;
                    for (int j = runs.get(r)[0]; j < runs.get(r)[1]; j++) {
                        distance += distance(points.get(j).position, points.get(j + 1).position);
                    }
                }
            }
            for (int r = 0; r < runs.size(); r++) {
                if (limited && !(headDistance[r] < config.maxLength)) {
                    continue;
                }
                List<RenderVertex> span = buildSpan(runs.get(r)[0], runs.get(r)[1], cameraPositionWorld, headDistance[r]);
                if (span.size() > 1) {
                    spans.add(span);
                }
            }
        } finally {
            for (int i = 0; i < points.size(); i++) {
                Point point = points.get(i);
                point.life = savedLives[i];
                point.position = savedPositions[i];
            }
            if (head != null) { // restored before any tick observes it
                head.normal = savedNormal;
                head.tangent = savedTangent;
                head.texcoord = savedTexcoord;
            }
        }
        return spans;
    }

    // Poses the newest point like the emitter at the given fraction of the tick: position, orientation, and its texcoord
    // runs on from the previous point.
    private void snapHead(Point head, Mat4 worldToTrail, float partial) {
        head.position = worldToTrail.transformPosition(worldPosition(partial));
        head.normal = worldToTrail.transformDirection(worldForward());
        head.tangent = worldToTrail.transformDirection(worldRight());
        if (points.size() > 1) {
            Point previous = points.get(points.size() - 2);
            head.texcoord = previous.texcoord + distance(head.position, previous.position);
        }
    }

    // Render-only: advances the positions "ticks" into the coming tick, sub-stepped by whole ticks like the simulation
    // does, on copies, so the velocities and the original positions stay untouched. savedPositions holds the originals,
    // which the caller restores; the points are moved to fresh copies first.
    private void extrapolatePhysics(float ticks, Vec3[] savedPositions) {
        float damping = clamp01(config.physics.damping());
        Vec3 gravity = trailGravity();
        for (int i = 0; i < points.size(); i++) {
            Point point = points.get(i);
            Vec3 position = savedPositions[i].copy();
            Vec3 velocity = point.velocity.copy();
            for (float owed = ticks; owed > 1e-6f; owed -= 1f) {
                float step = Math.min(owed, 1f) / 20f;
                velocity.add(new Vec3(gravity).mul(step));
                velocity.mul((float) Math.pow(1 - damping, step));
                position.add(new Vec3(velocity).mul(step));
            }
            point.position = position;
        }
    }

    private List<Point> renderablePoints(int start, int end) {
        List<Point> result = new ArrayList<>();
        if (config.smoothness <= 1) {
            for (int i = start; i <= end; i++) {
                result.add(points.get(i));
            }
            return result;
        }
        float sampleSize = 1f / config.smoothness;
        Point culled = null;
        for (int i = start; i < end; i++) {
            int i0 = i == start ? start : i - 1;
            int i2 = i + 1;
            int i3 = i == end - 1 ? end : i + 2;
            Point a = points.get(i0);
            Point b = points.get(i);
            Point c = points.get(i2);
            Point d = points.get(i3);
            for (int j = 0; j < config.smoothness; j++) {
                float t = j * sampleSize;
                float life = Float.isInfinite(a.life) || Float.isInfinite(b.life) || Float.isInfinite(c.life)
                        || Float.isInfinite(d.life)
                        ? Float.POSITIVE_INFINITY : catmullRom(a.life, b.life, c.life, d.life, t);
                if (distanceSquared(b.position, c.position) < config.smoothingDistance * config.smoothingDistance) {
                    culled = appendAlive(result, b, culled);
                    break;
                }
                Point interpolated = new Point(
                        catmullRom3(a.position, b.position, c.position, d.position, t),
                        catmullRom3(a.velocity, b.velocity, c.velocity, d.velocity, t),
                        catmullRom3(a.tangent, b.tangent, c.tangent, d.tangent, t),
                        catmullRom3(a.normal, b.normal, c.normal, d.normal, t),
                        catmullRomColor(a.color, b.color, c.color, d.color, t),
                        catmullRom(a.thickness, b.thickness, c.thickness, d.thickness, t),
                        catmullRom(a.texcoord, b.texcoord, c.texcoord, d.texcoord, t), life);
                culled = appendAlive(result, interpolated, culled);
            }
        }
        appendAlive(result, points.get(end), culled);
        return result;
    }

    public static final class Point {
        Vec3 position;
        Vec3 velocity;
        Vec3 tangent;
        Vec3 normal;
        int color;
        float thickness;
        float life;
        float texcoord;
        boolean discontinuous;

        Point(Vec3 position, Vec3 velocity, Vec3 tangent, Vec3 normal, int color, float thickness, float texcoord,
              float life) {
            this.position = position;
            this.velocity = velocity;
            this.tangent = tangent;
            this.normal = normal;
            this.color = color;
            this.thickness = thickness;
            this.texcoord = texcoord;
            this.life = life;
        }

        // The point a fraction t of the way from a to b, every attribute interpolated.
        static Point lerp(Point a, Point b, float t) {
            return new Point(a.position.copy().lerp(b.position, t), a.velocity.copy().lerp(b.velocity, t),
                    a.tangent.copy().lerp(b.tangent, t), a.normal.copy().lerp(b.normal, t),
                    lerpColor(a.color, b.color, t), a.thickness + (b.thickness - a.thickness) * t,
                    a.texcoord + (b.texcoord - a.texcoord) * t, a.life + (b.life - a.life) * t);
        }

        private static int lerpColor(int a, int b, float t) {
            return ColorMath.pack(
                    clampByte(Math.round(ColorMath.alpha(a) + (ColorMath.alpha(b) - ColorMath.alpha(a)) * t)),
                    clampByte(Math.round(ColorMath.red(a) + (ColorMath.red(b) - ColorMath.red(a)) * t)),
                    clampByte(Math.round(ColorMath.green(a) + (ColorMath.green(b) - ColorMath.green(a)) * t)),
                    clampByte(Math.round(ColorMath.blue(a) + (ColorMath.blue(b) - ColorMath.blue(a)) * t)));
        }
    }

    // plus / minus: how far each side of the vertex reaches (0..1 of the thickness), less than 1 on the inside of a turn
    // the ribbon would fold over in
    public record RenderVertex(Vec3 position, Vec3 tangent, Vec3 normal, Vec3 bitangent, int color, float thickness,
                               float u, float vCoord, float plus, float minus) {
    }

    private static final class CurveFrame {
        Vec3 position;
        Vec3 normal;
        Vec3 bitangent;
        Vec3 tangent;

        CurveFrame(Vec3 position, Vec3 normal, Vec3 bitangent, Vec3 tangent) {
            this.position = position;
            this.normal = normal;
            this.bitangent = bitangent;
            this.tangent = tangent;
        }

        Vec3 transport(Vec3 newTangent, Vec3 newPosition) {
            Vec3 v1 = new Vec3(newPosition).sub(position);
            float c1 = v1.dot(v1);
            Vec3 rL = new Vec3(normal).sub(new Vec3(v1).mul(2 / (c1 + 1e-5f) * v1.dot(normal)));
            Vec3 tL = new Vec3(tangent).sub(new Vec3(v1).mul(2 / (c1 + 1e-5f) * v1.dot(tangent)));
            Vec3 v2 = new Vec3(newTangent).sub(tL);
            float c2 = v2.dot(v2);
            Vec3 r1 = new Vec3(rL).sub(new Vec3(v2).mul(2 / (c2 + 1e-5f) * v2.dot(rL)));
            Vec3 s1 = Vec3.cross(newTangent, r1);
            normal = r1;
            bitangent = s1;
            tangent = newTangent;
            position = newPosition;
            return normal;
        }
    }
}