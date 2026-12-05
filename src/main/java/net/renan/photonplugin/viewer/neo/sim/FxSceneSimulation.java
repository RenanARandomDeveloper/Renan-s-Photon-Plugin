package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.render.SceneLighting;
import net.renan.photonplugin.viewer.common.sim.PreviewSimulation;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.sim.collision.ContactMemory;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.trail.AraTrailSim;
import net.renan.photonplugin.viewer.neo.sim.trail.BeamSim;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.world.ColliderSim;
import net.renan.photonplugin.viewer.neo.sim.world.FogVolumeSim;
import net.renan.photonplugin.viewer.neo.sim.world.ForceFieldSim;
import net.renan.photonplugin.viewer.neo.sim.world.LightSim;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Function;

public final class FxSceneSimulation {
    private static final int MAX_STEPS_PER_CALL = 200_000;
    private static final float MAX_PARTIAL = 0.9999f;
    private final FxScene scene;
    private final Function<ModelSource, ObjMesh> meshResolver;
    private final Function<String, FxScene> subEffectResolver;
    private final boolean autoRestart;
    private final Vec3 rootWorldPosition;
    private final Quat rootRotation;
    private final SubInstances subInstances;
    private long baseSeed;
    private Random random;
    private SceneObjects objects;
    private long stepClock;
    private boolean beginningInstances;
    private TimelineSim timelineSim;
    // A stop was asked for; while the timeline plays its release section the effect is releasing.
    private boolean stopRequested;
    private boolean releasing;
    private float sceneAge;
    // Fraction of a tick already elapsed but not yet simulated; the drawing interpolates the last tick by it.
    private float partial;

    public FxSceneSimulation(FxScene scene, long baseSeed) {
        this(scene, baseSeed, source -> ObjMesh.EMPTY, id -> null);
    }

    public FxSceneSimulation(FxScene scene, long baseSeed, Function<ModelSource, ObjMesh> meshResolver) {
        this(scene, baseSeed, meshResolver, id -> null);
    }

    public FxSceneSimulation(FxScene scene, long baseSeed, Function<ModelSource, ObjMesh> meshResolver,
                             Function<String, FxScene> subEffectResolver) {
        this(scene, baseSeed, meshResolver, subEffectResolver, true, Vec3.zero(), Quat.identity(), 0, new int[1]);
    }

    FxSceneSimulation(FxScene scene, long baseSeed, Function<ModelSource, ObjMesh> meshResolver,
                      Function<String, FxScene> subEffectResolver, boolean autoRestart,
                      Vec3 rootWorldPosition, Quat rootRotation, int depth, int[] globalSubInstanceCount) {
        this.scene = scene;
        this.baseSeed = baseSeed;
        this.meshResolver = meshResolver;
        this.subEffectResolver = subEffectResolver;
        this.autoRestart = autoRestart;
        this.rootWorldPosition = rootWorldPosition;
        this.rootRotation = rootRotation == null ? Quat.identity() : rootRotation;
        this.subInstances = new SubInstances(depth, globalSubInstanceCount, meshResolver, subEffectResolver);
        restart();
    }

    // Advances a scene object: skips inactive nodes; calls begin once and then tick in steps of at most 1 tick until
    // dt, scaled by the node's timeScale (scale 1 with no node), is consumed.
    private static void stepObject(SceneNode node, float dt, Consumer<Float> begin, Consumer<Float> tick) {
        if (node != null && !node.isActive()) {
            return;
        }
        begin.accept(dt);
        float owed = dt * (node == null ? 1f : node.timeScale());
        while (owed > 1e-6f) {
            float step = Math.min(owed, 1f);
            tick.accept(step);
            owed -= step;
        }
    }

    public long seed() {
        return baseSeed;
    }

    // Independent copy with the same scene, seed and root, without automatic restart; used to test the end of the
    // effect without touching the simulation on display.
    public FxSceneSimulation probeCopy() {
        return new FxSceneSimulation(scene, baseSeed, meshResolver, subEffectResolver, false, rootWorldPosition.copy(),
                rootRotation.copy(), 0, new int[1]);
    }

    public boolean isFinished() {
        return isEverythingFinished();
    }

    public void setSeed(long seed) {
        this.baseSeed = seed;
    }

    // Whole ticks simulated plus the fraction waiting for the next one.
    public float playbackTime() {
        return sceneAge + partial;
    }

    // Fraction of the next tick, from 0 to just under 1, used to interpolate particles between the last two ticks.
    public float partial() {
        return partial;
    }

    // Winds down every particle emitter of the scene and of its sub-instances: cyclic particles end at the end of the
    // cycle they are in and infinite ones right away.
    // With a release section in the timeline, that plays out first and everything winds down when it is over.
    public void windDown() {
        if (stopRequested) {
            return;
        }
        stopRequested = true;
        if (timelineSim.beginWindDown()) {
            releasing = true;
            return;
        }
        windDownAll();
    }

    private void windDownAll() {
        releasing = false;
        timelineSim.stop();
        objects.windDown(objects.root);
        // what the sub-instances spawned by particles hold is not under the scene's nodes
        for (ParticleEmitterSim pe : allParticleEmittersIncludingSubInstances()) {
            if (!objects.particleEmitters.contains(pe)) {
                pe.windDown();
            }
        }
    }

    // Recreates the simulation from scratch from the current seed: new Random, scene objects and timeline at time 0.
    public void restart() {
        random = new Random(baseSeed);
        objects = new SceneObjects(scene, rootWorldPosition, rootRotation);
        stepClock = 0;
        beginningInstances = false;
        subInstances.clear();

        SceneBuilder.populate(this, scene, objects, random, meshResolver);

        sceneAge = 0;
        partial = 0;
        stopRequested = false;
        releasing = false;
        timelineSim = new TimelineSim(this, scene.timeline());
        timelineSim.begin();
        objects.root.refresh();
    }

    SceneNode node(String id) {
        return id == null ? null : objects.nodes.get(id);
    }

    TimelineSim timelineSim() {
        return timelineSim;
    }

    InstanceSim instanceOf(SceneNode node) {
        return objects.instanceByNode.get(node);
    }

    boolean hasInstances() {
        return !objects.instances.isEmpty();
    }

    // Starts the instances that just became active. Starting one can activate others, so it repeats until none starts
    // (at most 1000 rounds); the beginningInstances flag prevents reentry.
    void beginActiveInstances() {
        List<InstanceSim> instances = objects.instances;
        if (instances.isEmpty() || beginningInstances) {
            return;
        }
        beginningInstances = true;
        try {
            boolean started;
            int rounds = 0;
            do {
                started = false;
                for (int i = 0; i < instances.size(); i++) {
                    if (instances.get(i).beginIfActive()) {
                        started = true;
                    }
                }
            } while (started && ++rounds < 1000);
        } finally {
            beginningInstances = false;
        }
    }

    Random random() {
        return random;
    }

    List<ColliderSim> colliders() {
        return objects.colliders;
    }

    long stepClock() {
        return stepClock;
    }

    public long effectTick() {
        return (long) Math.floor(sceneAge);
    }

    public ContactMemory groupMemory(String group) {
        return objects.groupMemory(group);
    }

    void setOverride(SceneNode node, String path, Object value) {
        objects.setOverride(node, path, value);
    }

    void resetSubtree(SceneNode node, long seed) {
        objects.resetSubtree(node, seed);
    }

    void windDownSubtree(SceneNode node) {
        objects.windDown(node);
    }

    void finishRelease(InstanceSim instance) {
        objects.finishRelease(instance);
    }

    boolean hasWindingDownAncestor(SceneNode node) {
        return objects.hasWindingDownAncestor(node);
    }

    boolean isPlaying(SceneNode node) {
        return objects.isPlaying(node);
    }

    // The per-frame pass of the timelines, before drawing: transform and config animations are sampled again at the
    // fraction of the tick being drawn, so they move smoothly between ticks instead of in 20 Hz steps. The next tick
    // evaluates them at its own time again, before anything simulates.
    public void frame() {
        timelineSim.frame(partial);
        for (InstanceSim instance : objects.instances) {
            instance.frame(partial);
        }
        objects.root.refresh();
    }

    void refreshRoot() {
        objects.root.refresh();
    }

    // Advances in whole 20 TPS ticks, as the game does, keeping the leftover fraction for the next frame (which
    // interpolates the drawing). Simulating with the frame's own variable dt would drift from the real effect: spawn
    // counts, forces and curves are only reproducible with the fixed step.
    public void tick(float ticks) {
        float acc = partial + Math.max(0f, ticks);
        int steps = 0;
        while (acc >= 1f && steps < MAX_STEPS_PER_CALL) {
            tickStep(1f);
            acc -= 1f;
            steps++;
        }
        partial = Math.min(acc, MAX_PARTIAL);
    }

    // One simulation tick (dt = 1): timeline, instances, then each object type via stepObject, and finally the
    // sub-instances; restarts on its own when everything has finished and autoRestart is on.
    void tickStep(float dt) {
        sceneAge += dt;
        stepClock++;
        timelineSim.tick(dt);
        if (releasing && timelineSim.isFinished()) {
            windDownAll();
        }
        for (InstanceSim instance : objects.instances) {
            instance.tick(dt);
        }
        objects.root.refresh();
        for (ParticleEmitterSim pe : new ArrayList<>(objects.particleEmitters)) {
            stepObject(pe.node(), dt, pe::beginTick, pe::tick);
        }
        for (BeamSim b : objects.beams) {
            stepObject(b.node(), dt, x -> {
            }, b::tick);
        }
        for (TrailEmitterSim t : objects.trails) {
            stepObject(t.node(), dt, x -> {
            }, t::tick);
        }
        for (AraTrailSim a : objects.araTrails) {
            stepObject(a.node(), dt, x -> {
            }, a::tick);
        }
        for (LightSim l : objects.lights) {
            stepObject(l.node(), dt, x -> {
            }, l::tick);
        }
        for (FogVolumeSim f : objects.fogs) {
            stepObject(f.node(), dt, x -> {
            }, f::tick);
        }

        subInstances.tick(dt);
        subInstances.spawnFrom(objects.particleEmitters, random);

        if (autoRestart && isEverythingFinished()) {
            restart();
        }
    }

    // Goes to the requested instant by restarting and simulating tick by tick (the simulation only moves forward); the
    // target is limited by clampSeek and the loop by 200 thousand steps.
    public void simulateTo(float targetTicks) {
        restart();
        tick(PreviewSimulation.clampSeek(targetTicks));
    }

    // The effect only counts as finished after 1 tick of life, with no live sub-instances, the timeline completed and
    // all objects settled.
    boolean isEverythingFinished() {
        if (sceneAge < 1f) {
            return false;
        }
        if (!subInstances.isEmpty()) {
            return false;
        }
        boolean timelineDone = timelineSim.isFinished();
        return objects.allSettled(timelineDone);
    }

    public List<ParticleEmitterSim> particleEmitters() {
        return objects.particleEmitters;
    }

    public List<BeamSim> beams() {
        return objects.beams;
    }

    public List<TrailEmitterSim> trails() {
        return objects.trails;
    }

    public List<ForceFieldSim> forceFields() {
        return objects.forceFields;
    }

    public List<AraTrailSim> araTrails() {
        return objects.araTrails;
    }

    public List<LightSim> lights() {
        return objects.lights;
    }

    public List<LightSim> allLightsIncludingSubInstances() {
        return subInstances.withDescendants(new ArrayList<>(objects.lights),
                FxSceneSimulation::allLightsIncludingSubInstances);
    }

    public List<FogVolumeSim> allFogVolumesIncludingSubInstances() {
        return subInstances.withDescendants(new ArrayList<>(objects.fogs),
                FxSceneSimulation::allFogVolumesIncludingSubInstances);
    }

    // Gathers lights and fog volumes from the whole scene, including sub-instances and lights emitted by particles;
    // returns null when there are none.
    public SceneLighting collectLighting() {
        List<SceneLighting.Light> lightList = new ArrayList<>();
        for (LightSim l : allLightsIncludingSubInstances()) {
            SceneLighting.Light light = l.sample();
            if (light != null) {
                lightList.add(light);
            }
        }
        for (ParticleEmitterSim pe : allParticleEmittersIncludingSubInstances()) {
            pe.submitLights(lightList);
        }
        List<SceneLighting.Fog> fogList = new ArrayList<>();
        for (FogVolumeSim f : allFogVolumesIncludingSubInstances()) {
            SceneLighting.Fog fog = f.sample();
            if (fog != null) {
                fogList.add(fog);
            }
        }
        if (lightList.isEmpty() && fogList.isEmpty()) {
            return null;
        }
        return new SceneLighting(lightList, fogList);
    }

    public List<ParticleEmitterSim> allParticleEmittersIncludingSubInstances() {
        return subInstances.withDescendants(new ArrayList<>(objects.particleEmitters),
                FxSceneSimulation::allParticleEmittersIncludingSubInstances);
    }

    public List<BeamSim> allBeamsIncludingSubInstances() {
        return subInstances.withDescendants(new ArrayList<>(objects.beams),
                FxSceneSimulation::allBeamsIncludingSubInstances);
    }

    public List<TrailEmitterSim> allTrailsIncludingSubInstances() {
        List<TrailEmitterSim> all = new ArrayList<>(objects.trails);
        for (ParticleEmitterSim pe : objects.particleEmitters) {
            all.addAll(pe.carriedTrails());
        }
        return subInstances.withDescendants(all, FxSceneSimulation::allTrailsIncludingSubInstances);
    }

    public List<ForceFieldSim> allForceFieldsIncludingSubInstances() {
        return subInstances.withDescendants(new ArrayList<>(objects.forceFields),
                FxSceneSimulation::allForceFieldsIncludingSubInstances);
    }

    public List<ColliderSim> allCollidersIncludingSubInstances() {
        return subInstances.withDescendants(new ArrayList<>(objects.colliders),
                FxSceneSimulation::allCollidersIncludingSubInstances);
    }

    public List<AraTrailSim> allAraTrailsIncludingSubInstances() {
        List<AraTrailSim> all = new ArrayList<>(objects.araTrails);
        for (ParticleEmitterSim pe : objects.particleEmitters) {
            all.addAll(pe.carriedAraTrails());
        }
        return subInstances.withDescendants(all, FxSceneSimulation::allAraTrailsIncludingSubInstances);
    }
}
