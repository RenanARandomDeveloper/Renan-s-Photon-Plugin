package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.UvRect;
import net.renan.photonplugin.viewer.common.render.SceneLighting;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.module.InheritVelocity;
import net.renan.photonplugin.viewer.neo.model.module.RotationOverLifetime;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig.LifetimeMode;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;
import net.renan.photonplugin.viewer.neo.model.setting.EmissionSetting;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;
import net.renan.photonplugin.viewer.neo.model.shape.EmitterShape.EmissionContext;
import net.renan.photonplugin.viewer.neo.model.shape.ShapeImage;
import net.renan.photonplugin.viewer.neo.model.shape.ShapeImageSource;
import net.renan.photonplugin.viewer.neo.model.shape.ShapeSetting;
import net.renan.photonplugin.viewer.neo.model.shape.ShapeTexture;
import net.renan.photonplugin.viewer.neo.sim.*;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionScene;
import net.renan.photonplugin.viewer.neo.sim.trail.AraTrailSim;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.world.ForceFieldSim;

import java.util.*;
import java.util.function.Function;

public final class ParticleEmitterSim {
    private final ParticleEmitterConfig authored;
    private final Map<String, Object> overrides = new HashMap<>();
    private final SceneNode node;
    private final Transform sceneTransform;
    private final Function<String, SceneNode> customSpaceResolver;
    private final Random random;
    private final MemRandom emitterMem;
    private final ObjMesh shapeMesh;
    private final ShapeImage shapeImage;
    private final EmissionSetting.State emissionState = new EmissionSetting.State();
    private final List<ParticleState> particles = new ArrayList<>();
    private final Vec3 previousPosition = new Vec3();
    private final Vec3 emitterVelocity = new Vec3();
    private final Vec3 simScale = new Vec3(1, 1, 1);
    private final List<TrailEmitterSim> carriedTrails = new ArrayList<>();
    private final RibbonStrips ribbonStrips = new RibbonStrips(this);
    private final TriggerEvaluator triggerEvaluator = new TriggerEvaluator(this);
    private final List<AraTrailSim> carriedAraTrails = new ArrayList<>();
    private final SubEmitterEvents subEmitters = new SubEmitterEvents(this);
    private final CollisionSceneBuilder collisionScenes = new CollisionSceneBuilder(this);
    private final ParticleMotion motion = new ParticleMotion(this);
    private final ParticleLights lights = new ParticleLights(this);
    private final TrailAttacher trailAttacher = new TrailAttacher(this);
    private FxSceneSimulation collisionHost;
    private CollisionScene collisionScene;
    private int particleSerial;
    private ParticleEmitterConfig config;
    private boolean overridesDirty;
    private int colorTintArgb = -1;
    private SubEmitterInheritance subEmitterInheritance;
    private SharedParticlePool sharedPool;
    private float emitterAge;
    private boolean hasFirstUpdate;
    private boolean emitterDelayInitialized;
    private float noiseScroll;
    private float emitterDelayRemaining;
    private boolean windingDown;
    private List<ForceFieldSim> sceneForceFields = List.of();
    private String objectId = "";
    private boolean hasPreviousPosition;
    private Mat4 simToWorld = Mat4.identity();
    private Mat4 worldToSim = Mat4.identity();
    private Quat simRotation = Quat.identity();
    private boolean worldAxes;
    private SpawnFrame stepFrame;

    public ParticleEmitterSim(ParticleEmitterConfig config, SceneNode node, Function<String, SceneNode> customSpaceResolver,
                              Function<ModelSource, ObjMesh> meshResolver, Random random) {
        this.authored = config;
        this.config = config;
        this.node = node;
        this.sceneTransform = node.world();
        this.customSpaceResolver = customSpaceResolver;
        // a fixed seed makes the emitter repeatable; it is the emitter's own stream, so the scene's is left alone
        this.random = config.autoRandomSeed ? random : new Random(config.randomSeed);
        this.emitterMem = new MemRandom(this.random);
        ModelSource shapeMeshSource = config.shape.meshSourceIfAny();
        this.shapeMesh = shapeMeshSource == null ? ObjMesh.EMPTY : meshResolver.apply(shapeMeshSource);
        // the shape texture mask's pixels come from the mesh resolver when it can serve images (the viewer's does)
        ShapeTexture shapeTexture = config.shape.texture();
        this.shapeImage = shapeTexture.active() && meshResolver instanceof ShapeImageSource images
                ? images.shapeImage(shapeTexture.texture()) : null;
        refreshSpace();
    }

    private static Vec3 divSafe(Vec3 a, Vec3 b) {
        return new Vec3(b.x == 0 ? 0 : a.x / b.x, b.y == 0 ? 0 : a.y / b.y, b.z == 0 ? 0 : a.z / b.z);
    }

    public void setSceneForceFields(List<ForceFieldSim> forceFields, String objectId) {
        this.sceneForceFields = forceFields;
        this.objectId = objectId;
    }

    public void setCollisionHost(FxSceneSimulation host) {
        this.collisionHost = host;
    }

    Random random() {
        return random;
    }

    public void setEmitterAge(float age) {
        this.emitterAge = age;
    }

    public void setColorTint(int argb) {
        this.colorTintArgb = argb;
    }

    public void setSubEmitterInheritance(SubEmitterInheritance inheritance) {
        this.subEmitterInheritance = inheritance;
    }

    public void setSharedPool(SharedParticlePool pool) {
        this.sharedPool = pool;
    }

    public void setOverride(String path, Object value) {
        Object previous = overrides.put(path, value);
        if (!Objects.equals(previous, value)) {
            overridesDirty = true;
        }
    }

    public List<ParticleState> particles() {
        return particles;
    }

    public ParticleEmitterConfig config() {
        return config;
    }

    public SceneNode node() {
        return node;
    }

    public boolean isVisible() {
        return node.isVisible();
    }

    public Vec3 simSpaceScale() {
        return simScale;
    }

    public Quat simSpaceRotation() {
        return simRotation;
    }

    public Vec3 emitterVelocity() {
        return emitterVelocity;
    }

    // Photon's FXObject.hasEnded: the emitter was wound down, or its (non-looping) duration has run out. It may still
    // have particles on screen; they play out.
    public boolean hasEnded() {
        return windingDown || (!config.looping && config.duration > 0 && emitterAge >= config.duration);
    }

    public boolean isFinishedForGood() {
        boolean emissionOver = windingDown || (!config.looping && emitterAge > config.duration);
        return emissionOver && particles.isEmpty() && carriedTrails.isEmpty() && carriedAraTrails.isEmpty();
    }

    public List<TrailEmitterSim> carriedTrails() {
        return carriedTrails;
    }

    /**
     * The strips of Ribbon-mode trails (drawn like trails, but never ticked: they are rebuilt each frame).
     */
    public List<TrailEmitterSim> ribbonStrips() {
        return ribbonStrips.strips();
    }

    public List<AraTrailSim> carriedAraTrails() {
        return carriedAraTrails;
    }

    public Mat4 simToWorld() {
        return simToWorld;
    }

    Mat4 worldToSim() {
        return worldToSim;
    }

    MemRandom emitterMem() {
        return emitterMem;
    }

    public FxSceneSimulation collisionHost() {
        return collisionHost;
    }

    CollisionScene collisionScene() {
        return collisionScene;
    }

    List<ForceFieldSim> sceneForceFields() {
        return sceneForceFields;
    }

    int colorTintArgb() {
        return colorTintArgb;
    }

    Function<String, SceneNode> customSpaceResolver() {
        return customSpaceResolver;
    }

    CollisionSceneBuilder collisionScenes() {
        return collisionScenes;
    }

    SubEmitterEvents subEmitters() {
        return subEmitters;
    }

    // Start of each tick, before any step: estimates the emitter's velocity (displacement since the previous tick /
    // dtReal), rereads the config and simulation space and builds the tick's collision scene.
    public void beginTick(float dtReal) {
        Vec3 position = sceneTransform.position();
        if (hasPreviousPosition && dtReal > 0f) {
            emitterVelocity.set(position).sub(previousPosition).mul(1f / dtReal);
        }
        previousPosition.set(position);
        hasPreviousPosition = true;
        refreshConfig();
        refreshSpace();
        collisionScene = collisionScenes.build(dtReal);
        triggerEvaluator.gather(dtReal);
        syncOrigins();
    }

    // Marks the current state of every particle as the previous tick's, which the drawing interpolates from.
    private void syncOrigins() {
        for (ParticleState p : particles) {
            p.syncOrigin();
        }
    }

    // Winds the emitter down like Photon's FXObject.windDown: nothing new is emitted and what shows ends on its own;
    // cyclic particles (LOOP / PING_PONG) end at the end of the cycle they are in and infinite ones right away. Photon
    // calls this when the effect is stopped or a timeline clip drains.
    public void windDown() {
        windingDown = true;
    }

    private void refreshConfig() {
        if (overridesDirty) {
            config = ConfigOverrides.apply(authored, overrides);
            overridesDirty = false;
        }
    }

    // On the first tick it does the prewarm (1-tick steps; with no loop, at most duration - 1) before advancing dt, so
    // the effect is born already in progress.
    public void tick(float dt) {
        refreshConfig();
        refreshSpace();
        dt *= Math.max(0f, config.simulationSpeed);
        if (!emitterDelayInitialized) {
            emitterDelayInitialized = true;
            emitterDelayRemaining = config.delayEmitter
                    ? Math.max(0f, (float) config.startDelay.get(0.0, emitterMem.of("emitter-delay"))) : 0f;
        }
        if (emitterDelayRemaining > 0f) {
            // Emitter-mode Start Delay: the emitter is not started yet, so nothing is emitted and its age stands still
            if (dt <= emitterDelayRemaining) {
                emitterDelayRemaining -= dt;
                restStep(dt);
                return;
            }
            float slice = emitterDelayRemaining;
            emitterDelayRemaining = 0f;
            restStep(slice);
            dt -= slice;
        }
        if (!hasFirstUpdate) {
            hasFirstUpdate = true;
            // a negative Prewarm is the same as none
            int prewarm = config.looping && config.autoPrewarm ? autoPrewarmTicks() : Math.max(0, config.prewarm);
            if (!config.looping) {
                prewarm = Math.min(prewarm, Math.max(config.duration - 1, 0));
            }
            for (int i = 0; i < prewarm; i++) {
                step(1f);
                syncOrigins();
            }
        }
        step(dt);
    }

    float noiseScroll() {
        return noiseScroll;
    }

    // Photon's autoPrewarm: one full cycle (a looping emitter), at most 60 s
    private int autoPrewarmTicks() {
        return Math.min(Math.max(1, config.duration), 1200);
    }

    // A step of an emitter that has not started: its particles move on, nothing is emitted and its age stays put
    private void restStep(float dt) {
        updateParticles(dt);
        subEmitters.settle();
    }

    // One step: emits while the emitter is active (loop, zero duration or age < duration), advances the age and then
    // updates the particles and sub-emitters.
    private void step(float dt) {
        boolean stillEmitting = !windingDown && config.playOnAwake
                && (config.looping || config.duration <= 0 || emitterAge < config.duration);
        double t = getEmitterT();
        if (config.noise.isField()) {
            // the Unity-style noise field scrolls with the emitter's own step
            noiseScroll += config.noise.scrollDelta(t, dt, config.duration, config.looping, emitterMem.of("noise-scroll"));
        }
        if (stillEmitting) {
            spawn(dt, t);
        }
        emitterAge += dt;
        updateParticles(dt);
        subEmitters.settle();
    }

    // Normalized emitter position in its cycle, from 0 to 1: with loop it is age modulo duration; without loop it
    // clamps at 1; zero duration gives 0.
    double getEmitterT() {
        if (config.duration <= 0) {
            return 0;
        }
        if (config.looping) {
            return (emitterAge % config.duration) / config.duration;
        }
        return Math.min(emitterAge / config.duration, 1.0);
    }

    // Photon's Emitter.getT(partialTicks): the t of the last tick advanced by partial / duration, clamped unless looping.
    // Trails attached to particles sample their texture animation with it.
    double getEmitterT(float partial) {
        if (config.duration <= 0) {
            return 0;
        }
        double at = getEmitterT() + partial / (double) config.duration;
        return config.looping ? at : Math.max(0.0, Math.min(at, 1.0));
    }

    // Updates the simulation space matrices: WORLD and CUSTOM without a node use identity; LOCAL (or the default) uses
    // the emitter node's transform. Also stores the scale and rotation of that space.
    private void refreshSpace() {
        stepFrame = null;
        worldAxes = config.simulationSpace == ParticleEmitterConfig.SimulationSpace.WORLD;
        SceneNode space = switch (config.simulationSpace) {
            case WORLD -> null;
            case CUSTOM -> customSpaceResolver.apply(config.customSpaceId);
            default -> node;
        };
        if (space == null) {
            simToWorld = Mat4.identity();
            worldToSim = Mat4.identity();
            simScale.set(1, 1, 1);
            simRotation = Quat.identity();
            return;
        }
        simToWorld = space.localToWorld();
        worldToSim = space.worldToLocal();
        simScale.set(space.world().scale());
        simRotation = space.world().rotation().copy();
    }

    // Transform frame for spawning particles, created once per step. For LOCAL it returns null, because the particle is
    // already born in the node's space.
    private SpawnFrame currentSpawnFrame() {
        if (config.simulationSpace == ParticleEmitterConfig.SimulationSpace.LOCAL) {
            return null;
        }
        if (stepFrame == null) {
            stepFrame = new SpawnFrame(node.localToWorld(), node.worldToLocal(), worldToSim, simToWorld);
        }
        return stepFrame;
    }

    // In WORLD the simulation space already has the world axes, so the direction passes through without conversion.
    Vec3 simDirToWorld(Vec3 d) {
        return worldAxes ? new Vec3(d) : simToWorld.transformDirection(d);
    }

    Vec3 worldDirToSim(Vec3 d) {
        return worldAxes ? new Vec3(d) : worldToSim.transformDirection(d);
    }

    // How many particles spawn this step comes from the emission config (which also uses the distance the emitter
    // traveled), capped by the room left up to maxParticles.
    private void spawn(float dt, double t) {
        emissionState.accumulatedDistance += emitterVelocity.length() * dt;
        int count = config.emission.getEmissionCount(emissionState, random, () -> random.nextDouble(), t, emitterAge, dt,
                config.duration, config.looping);
        int room = config.maxParticles - particles.size();
        if (sharedPool != null) {
            room = Math.min(room, sharedPool.room());
        }
        int toSpawn = Math.max(0, Math.min(count, room));
        for (int i = 0; i < toSpawn; i++) {
            ParticleState born = spawnOne(t, i, toSpawn);
            if (!born.removed) {
                particles.add(born);
            }
        }
    }

    private ParticleState spawnOne(double emitterT, int batchIndex, int batchCount) {
        ParticleState p = new ParticleState(random);
        p.serial = particleSerial++;
        // Particle mode delays each particle; Emitter mode delayed the whole emitter instead (see tick)
        p.delay = config.delayEmitter ? 0 : (int) config.startDelay.get(emitterT, p.mem.of("start-delay"));
        int baseLifetime = (int) config.startLifetime.get(emitterT, p.mem.of("start-lifetime"));
        p.lifetime = config.lifetimeByEmitterSpeed.enable()
                ? config.lifetimeByEmitterSpeed.getLifetime(emitterVelocity.length() * 20f, baseLifetime, p.mem)
                : baseLifetime;
        SubEmitterInheritance inherit = subEmitterInheritance;
        if (inherit != null && inherit.lifetimeSecondsFactor() >= 0f && p.lifetime > 0) {
            // the parent's remaining life (in seconds) scales the lifetime
            p.lifetime = Math.max(1e-4f, p.lifetime * inherit.lifetimeSecondsFactor());
        }
        Vec3 localPos = new Vec3();
        Vec3 localVel = new Vec3();
        EmissionContext context = new EmissionContext(emitterT, (int) emitterAge, batchIndex, batchCount, emitterAge);
        ShapeSetting.Result shapeResult = new ShapeSetting.Result();
        config.shape.sample(random, context, emitterMem, shapeMesh, shapeImage, localPos, localVel, shapeResult);
        if (shapeResult.removed) {
            // the shape's texture mask cancelled it: nothing more is drawn for it, as in Photon
            p.removed = true;
            return p;
        }
        if (config.simulationSpace == ParticleEmitterConfig.SimulationSpace.LOCAL) {
            p.basePos.set(localPos);
            p.storedVelocity.set(localVel);
        } else {
            Mat4 emitterToWorld = node.localToWorld();
            p.basePos.set(worldToSim.transformPosition(emitterToWorld.transformPosition(localPos)));
            p.storedVelocity.set(worldToSim.transformDirection(emitterToWorld.transformDirection(localVel)));
            p.frame = currentSpawnFrame();
        }
        if (config.inheritVelocity.enable() && config.inheritVelocity.mode() == InheritVelocity.Mode.INITIAL) {
            Vec3 inherited = config.inheritVelocity.getVelocity(emitterVelocity, emitterT, emitterMem);
            p.storedVelocity.add(worldToSim.transformDirection(inherited));
        }
        float startSpeed = (float) config.startSpeed.get(emitterT, p.mem.of("start-speed"));
        // align to direction: the sprite turns to the launch direction, flipped by a negative start speed
        Vec3 alignDir = shapeResult.alignDirection;
        if (alignDir != null && startSpeed < 0f) {
            alignDir.mul(-1f);
        }
        p.storedVelocity.mul(startSpeed);
        p.initialSize.set(config.startSize.get(emitterT, p.mem.of("start-size")));
        if (config.simulationSpace != ParticleEmitterConfig.SimulationSpace.LOCAL) {
            p.initialSize.mul(divSafe(sceneTransform.scale(), simScale));
        }
        float toRad = (float) (Math.PI / 180.0);
        p.initialRotationRad.set(config.startRotation.get(emitterT, p.mem.of("start-rotation")).mul(toRad));
        if (alignDir != null) {
            float alignPitch = (float) -Math.atan2(alignDir.y, Math.hypot(alignDir.x, alignDir.z));
            float alignYaw = (float) Math.atan2(alignDir.x, alignDir.z);
            p.initialRotationRad.add(alignPitch, alignYaw, 0f);
        }
        p.initialColor = (int) Math.round(config.startColor.get(emitterT, p.mem.of("start-color")));
        if (shapeResult.tintArgb != 0xFFFFFFFF) {
            p.initialColor = ColorMath.multiplyArgb(p.initialColor, shapeResult.tintArgb);
        }
        if (colorTintArgb != -1) {
            p.initialColor = ColorMath.multiplyArgb(p.initialColor, colorTintArgb);
        }
        if (inherit != null) {
            if (inherit.color() != null) {
                p.initialColor = ColorMath.multiplyArgb(p.initialColor, inherit.color());
            }
            if (inherit.size() != null) {
                p.initialSize.mul(inherit.size());
            }
            if (inherit.rotationRad() != null) {
                p.initialRotationRad.add(inherit.rotationRad());
            }
        }
        p.currentColor = p.initialColor;
        p.currentSize.set(p.initialSize);
        p.currentRotationRad.set(p.initialRotationRad);
        p.simPosition.set(p.basePos);
        p.position.set(simToWorld.transformPosition(p.basePos));
        update(p, 1f);
        p.syncOrigin();
        trailAttacher.attach(p);
        return p;
    }

    // Removes the already dead particles, advances the live ones and the trails they carry, and discards finished
    // trails.
    private void updateParticles(float dt) {
        Iterator<ParticleState> purge = particles.iterator();
        while (purge.hasNext()) {
            if (purge.next().removed) {
                purge.remove();
            }
        }
        for (ParticleState p : particles) {
            updateTick(p, dt);
        }
        triggerEvaluator.evaluate(particles);
        for (TrailEmitterSim trail : carriedTrails) {
            trail.tick(dt);
        }
        carriedTrails.removeIf(trail -> !trail.isAlive());
        ribbonStrips.update();
        for (AraTrailSim trail : carriedAraTrails) {
            trail.tick(dt);
        }
        carriedAraTrails.removeIf(trail -> !trail.isAlive());
    }

    // A particle's life cycle: waits for the delay; fires the BIRTH event on the first tick; at the end of life it sets
    // t to its final value, updates the visuals one last time and fires DEATH; otherwise it advances age and t. A
    // particle that plays once dies at its lifetime; a cyclic one (LOOP / PING_PONG) or an infinite one only dies after
    // the emitter winds down: the cyclic at the end of the cycle it is in, the infinite right away.
    private void updateTick(ParticleState p, float dt) {
        if (p.delay > 0) {
            p.delay -= dt;
            return;
        }
        if (p.age == 0) {
            subEmitters.trigger(p, SubEmitterDef.Event.BIRTH);
        }
        LifetimeMode mode = config.lifetimeMode;
        boolean cyclic = mode.cyclic() && p.lifetime > 0;
        if (p.endAge < 0 && (cyclic || p.lifetime <= 0) && windingDown) {
            p.endAge = cyclic ? ParticleLifetime.endOfCycle(p.age, p.lifetime) : p.age;
        }
        float deathAge = cyclic || p.lifetime <= 0 ? p.endAge : p.lifetime;
        if (deathAge >= 0 && p.age >= deathAge) {
            p.age += dt;
            if (p.lifetime > 0) {
                p.t = cyclic ? ParticleLifetime.finalT(mode, deathAge, p.lifetime) : 1f;
            }
            updateVisuals(p);
            p.removed = true;
            subEmitters.trigger(p, SubEmitterDef.Event.DEATH);
            return;
        }
        p.age += dt;
        if (p.lifetime > 0) {
            p.t = cyclic ? ParticleLifetime.t(mode, p.age, p.lifetime, p.endAge) : Math.min(p.age / p.lifetime, 1f);
        }
        update(p, dt);
        subEmitters.tick(p, dt);
    }

    // Normalized life of the particle at the drawn instant (its tick plus partial): cyclic particles follow their
    // mode, the others advance t by partial / lifetime.
    public float renderT(ParticleState p, float partial) {
        LifetimeMode mode = config.lifetimeMode;
        if (p.lifetime > 0f && mode.cyclic()) {
            return ParticleLifetime.t(mode, p.age + partial, p.lifetime, p.endAge);
        }
        return p.tAt(partial);
    }

    // The UV cell drawn at the fraction of the tick being drawn (Photon's getRealUVs(partialTicks)): the flipbook
    // advances between ticks too, not only on them. The per-particle random values it reads were already drawn by the
    // tick's updateVisuals, so drawing does not touch the simulation's random stream.
    public UvRect uvAt(ParticleState p, float partial) {
        return config.uvAnimation.enable()
                ? config.uvAnimation.getUvs(renderT(p, partial), p.mem, p.velocity.length() * 20f,
                (p.age + partial) / 20f) : UvRect.FULL;
    }

    // The sheet frame a model's UV0 is remapped into, or null when the sheet leaves models alone (legacy / switched off)
    public UvRect modelUvFrame(ParticleState p, float partial) {
        return config.uvAnimation.remapsModelUv() ? uvAt(p, partial) : null;
    }

    // Light levels {block, sky} at the fraction of the tick being drawn (Photon's getRealLight(partialTicks)). The
    // random values are the ones the tick's updateLight already drew.
    public int[] lightAt(ParticleState p, float partial) {
        if (!config.lights.enable()) {
            return new int[]{15, 15};
        }
        double t = renderT(p, partial);
        return new int[]{config.lights.getBlockLight(t, p.mem), config.lights.getSkyLight(t, p.mem)};
    }

    private void update(ParticleState p, float dt) {
        motion.updatePositionAndInternalVelocity(p, dt);
        ParticleVisuals.integrateRotation(config, p, p.t(), dt);
        updateVisuals(p);
    }

    public List<SubEmitterSpawnRequest> drainSubEmitterSpawns() {
        return subEmitters.drain();
    }

    public void submitLights(List<SceneLighting.Light> out) {
        lights.submit(out);
    }

    private void updateVisuals(ParticleState p) {
        p.velocity.set(motion.realVelocity(p));
        double t = p.t();
        ParticleVisuals.updateColor(config, p, t);
        ParticleVisuals.updateSize(config, p, t);
        ParticleVisuals.updateRotation(config, p, t);
        ParticleVisuals.updateLight(config, p, t);
        if (config.uvAnimation.enable()) {
            p.currentUv = config.uvAnimation.getUvs(t, p.mem, p.velocity.length() * 20f, p.age / 20f);
        }
        refreshRenderPosition(p, t);
    }

    private void refreshRenderPosition(ParticleState p, double t) {
        Vec3 sim = motion.simPositionWithNoise(p, t);
        p.simPosition.set(sim);
        p.position.set(simToWorld.transformPosition(sim));
    }

    SceneNode customNode(String id) {
        return id == null || id.isEmpty() ? null : customSpaceResolver.apply(id);
    }

    public Quat outerRotationOverLifetime(ParticleState p, float partial) {
        RotationOverLifetime rol = config.rotationOverLifetime;
        if (!rol.enable() || rol.isLocal()) {
            return null;
        }
        Vec3 degrees = rol.mode() == RotationOverLifetime.Mode.ANGULAR_VELOCITY
                ? p.accumOuterRotPrevRad.copy().lerp(p.accumOuterRotRad, partial)
                : rol.getRotationDegrees(renderT(p, partial), p.mem).mul((float) (Math.PI / 180.0));
        Quat spin = Quat.euler(degrees);
        if (rol.space() == ValueSpace.CUSTOM) {
            SceneNode custom = customNode(rol.customSpaceId());
            if (custom != null) {
                Quat frame = custom.world().rotation();
                spin = frame.multiply(spin).multiply(frame.conjugate());
            }
        }
        return spin;
    }

    Vec3 worldToSimPosition(Vec3 world) {
        return worldToSim.transformPosition(world);
    }
}
