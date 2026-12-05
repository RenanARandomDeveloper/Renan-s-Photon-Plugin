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

    // Born with the physics already settled (Photon's setup()): samples the drivers at the birth pose, runs the warm-up
    // and only then takes the previous position for the velocity estimate. A trail carried by a particle calls this
    // once its suppliers are set, as Photon's gets them in the constructor.
    public void warmUp() {
        refreshDriverData(0f);
        warmup();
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
        Mat4 worldToTrail = worldToTrail();
        last.position = worldToTrail.transformPosition(worldPosition());
        last.normal = worldToTrail.transformDirection(worldForward());
        last.tangent = worldToTrail.transformDirection(worldRight());
        if (points.size() > 1) {
            Point prev = points.get(points.size() - 2);
            last.texcoord = prev.texcoord + last.position.copy().sub(prev.position).length();
        }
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

    private List<RenderVertex> buildSpan(int start, int end, Vec3 cameraPositionWorld) {
        List<Point> trail = renderablePoints(start, end);
        if (config.sorting == AraTrailConfig.Sorting.NEWER_ON_TOP) {
            Collections.reverse(trail);
        }
        if (trail.size() < 2) {
            return List.of();
        }
        Vec3 localCamPosition = worldToTrail().transformPosition(cameraPositionWorld);
        CurveFrame frame = config.alignment == AraTrailConfig.Alignment.VELOCITY ? initializeCurveFrame(trail) : null;

        float totalLength = 0;
        for (int i = 0; i < trail.size() - 1; i++) {
            totalLength += trail.get(i).position.copy().sub(trail.get(i + 1).position).length();
        }
        totalLength = Math.max(totalLength, 1e-5f);

        float normalizedLife = clamp01(emitterT());
        int timeColor = (int) config.colorOverTime.get(normalizedLife, () -> (double) memRandom("trails-colorOverTime"));
        float timeThickness = (float) config.thicknessOverTime.get(normalizedLife, () -> (double) memRandom("trails-thicknessOverTime"));

        List<RenderVertex> out = new ArrayList<>(trail.size());
        float partialLength = 0;

        float vCoord = config.textureMode == AraTrailConfig.TextureMode.STRETCH
                ? config.uvFactor
                : config.uvFactor * totalLength * (1 - config.tileAnchor);
        if (config.sorting == AraTrailConfig.Sorting.NEWER_ON_TOP) {
            vCoord = 1 - vCoord;
        }
        for (int i = trail.size() - 1; i >= 0; i--) {
            int nextIndex = Math.max(i - 1, 0);
            int prevIndex = Math.min(i + 1, trail.size() - 1);
            Vec3 nextV = trail.get(nextIndex).position.copy().sub(trail.get(i).position);
            Vec3 prevV = trail.get(i).position.copy().sub(trail.get(prevIndex).position);
            float sectionLength = nextIndex == i ? prevV.length() : nextV.length();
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

            Vec3 tangent = config.alignment == AraTrailConfig.Alignment.LOCAL
                    ? trail.get(i).tangent.copy().normalize()
                    : new Vec3(nextV).add(prevV).mul(0.5f);

            Vec3 normal;
            Vec3 bitangent;
            if (config.alignment == AraTrailConfig.Alignment.LOCAL) {
                normal = trail.get(i).normal.copy().normalize();
                bitangent = Vec3.cross(tangent, normal).normalize();
            } else if (config.alignment == AraTrailConfig.Alignment.VIEW) {
                normal = new Vec3(localCamPosition).sub(trail.get(i).position).normalize();
                bitangent = Vec3.cross(tangent, normal).normalize();
            } else {
                normal = frame.transport(tangent, trail.get(i).position).copy().normalize();
                bitangent = frame.bitangent.copy().normalize();
            }

            float normalizedLength = config.sorting == AraTrailConfig.Sorting.OLDER_ON_TOP
                    ? partialLength / totalLength : (totalLength - partialLength) / totalLength;
            partialLength += sectionLength;
            float normalizedSegmentLife = Float.isInfinite(lifeTime) ? 1f : clamp01(1 - trail.get(i).life / Math.max(lifeTime, 1e-5f));

            int lengthColor = (int) config.colorOverLength.get(normalizedLength, () -> (double) memRandom("trails-colorOverLength"));
            int segmentColor = (int) config.colorOverSegmentTime.get(normalizedSegmentLife,
                    () -> (double) memRandom("trails-colorOverSegmentTime"));
            int combinedColor = ColorMath.multiplyArgb(trail.get(i).color,
                    ColorMath.multiplyArgb(timeColor, ColorMath.multiplyArgb(lengthColor, segmentColor)));
            combinedColor = applyColorMultiplier(combinedColor);

            float lengthThickness = (float) config.thicknessOverLength.get(normalizedLength,
                    () -> (double) memRandom("trails-thicknessOverLength"));
            float segmentThickness = (float) config.thicknessOverSegmentTime.get(normalizedSegmentLife,
                    () -> (double) memRandom("trails-thicknessOverSegmentTime"));
            float finalThickness = config.thickness * thicknessMultiplier * trail.get(i).thickness * timeThickness
                    * segmentThickness * lengthThickness;

            if (config.textureMode == AraTrailConfig.TextureMode.WORLD_TILE) {
                vCoord = config.tileAnchor + trail.get(i).texcoord * config.uvFactor;
            }
            float u = vCoord;
            float uvDelta = config.textureMode == AraTrailConfig.TextureMode.STRETCH ? sectionLength / totalLength : sectionLength;
            vCoord += config.uvFactor * (config.sorting == AraTrailConfig.Sorting.NEWER_ON_TOP ? uvDelta : -uvDelta);

            out.add(new RenderVertex(trailToWorld().transformPosition(trail.get(i).position), tangent, normal,
                    bitangent, combinedColor, finalThickness, u, u));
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
        Point head = !removed && config.emit && !points.get(points.size() - 1).discontinuous
                ? points.get(points.size() - 1) : null;
        if (head != null) {
            head.position = worldToTrail().transformPosition(worldPosition(partial));
        }
        try {
            int start = 0;
            for (int i = 0; i < points.size(); i++) {
                if (points.get(i).discontinuous || i == points.size() - 1) {
                    List<RenderVertex> span = buildSpan(start, i, cameraPositionWorld);
                    if (span.size() > 1) {
                        spans.add(span);
                    }
                    start = i + 1;
                }
            }
        } finally {
            for (int i = 0; i < points.size(); i++) {
                Point point = points.get(i);
                point.life = savedLives[i];
                point.position = savedPositions[i];
            }
        }
        return spans;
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
                if (c.position.copy().sub(b.position).lengthSquared() < config.smoothingDistance * config.smoothingDistance) {
                    result.add(b);
                    break;
                }
                float life = catmullRom(a.life, b.life, c.life, d.life, t);
                if (life > 0) {
                    Point interpolated = new Point(
                            catmullRom3(a.position, b.position, c.position, d.position, t),
                            catmullRom3(a.velocity, b.velocity, c.velocity, d.velocity, t),
                            catmullRom3(a.tangent, b.tangent, c.tangent, d.tangent, t),
                            catmullRom3(a.normal, b.normal, c.normal, d.normal, t),
                            catmullRomColor(a.color, b.color, c.color, d.color, t),
                            catmullRom(a.thickness, b.thickness, c.thickness, d.thickness, t),
                            catmullRom(a.texcoord, b.texcoord, c.texcoord, d.texcoord, t), life);
                    result.add(interpolated);
                }
            }
        }
        if (points.get(end).life > 0) {
            result.add(points.get(end));
        }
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
    }

    public record RenderVertex(Vec3 position, Vec3 tangent, Vec3 normal, Vec3 bitangent, int color, float thickness,
                               float u, float vCoord) {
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