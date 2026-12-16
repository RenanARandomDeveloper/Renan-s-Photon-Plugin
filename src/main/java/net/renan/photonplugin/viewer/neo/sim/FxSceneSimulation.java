package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.SortGroup;
import net.renan.photonplugin.viewer.common.render.SceneLighting;
import net.renan.photonplugin.viewer.common.sim.PreviewMotion;
import net.renan.photonplugin.viewer.common.sim.PreviewSimulation;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.object.FxObjectData;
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
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Function;

public final class FxSceneSimulation {
    private static final int MAX_STEPS_PER_CALL = 200_000;
    private static final float MAX_PARTIAL = 0.9999f;
    private final FxScene scene;
    // The effect as authored: where hierarchy sub-emitters find their templates (the played scene hides them)
    private final FxScene hostScene;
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
    // A path the preview gives the effect (see PreviewMotion); only the effect on display has one, never a sub-instance
    private PreviewMotion previewMotion = PreviewMotion.NONE;
    // The camera the Camera Anchor objects follow (set by the renderer each frame; the ticks reuse the last one)
    private Vec3 anchorCameraPosition;
    private Quat anchorCameraRotation;

    public FxSceneSimulation(FxScene scene, long baseSeed) {
        this(scene, baseSeed, source -> ObjMesh.EMPTY, id -> null);
    }

    public FxSceneSimulation(FxScene scene, long baseSeed, Function<ModelSource, ObjMesh> meshResolver) {
        this(scene, baseSeed, meshResolver, id -> null);
    }

    public FxSceneSimulation(FxScene scene, long baseSeed, Function<ModelSource, ObjMesh> meshResolver,
                             Function<String, FxScene> subEffectResolver) {
        this(HierarchyTemplates.hide(scene), baseSeed, meshResolver, subEffectResolver, true, Vec3.zero(),
                Quat.identity(), 0, new SubInstanceBudget(), scene);
    }

    FxSceneSimulation(FxScene scene, long baseSeed, Function<ModelSource, ObjMesh> meshResolver,
                      Function<String, FxScene> subEffectResolver, boolean autoRestart,
                      Vec3 rootWorldPosition, Quat rootRotation, int depth, SubInstanceBudget budget,
                      FxScene hostScene) {
        this.scene = scene;
        this.hostScene = hostScene == null ? scene : hostScene;
        this.baseSeed = baseSeed;
        this.meshResolver = meshResolver;
        this.subEffectResolver = subEffectResolver;
        this.autoRestart = autoRestart;
        this.rootWorldPosition = rootWorldPosition;
        this.rootRotation = rootRotation == null ? Quat.identity() : rootRotation;
        this.subInstances = new SubInstances(depth, budget, meshResolver, subEffectResolver,
                this.hostScene);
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
        FxSceneSimulation copy = new FxSceneSimulation(scene, baseSeed, meshResolver, subEffectResolver, false,
                rootWorldPosition.copy(), rootRotation.copy(), 0, new SubInstanceBudget(), hostScene);
        copy.setPreviewMotion(previewMotion);
        return copy;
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
        applyPreviewMotion();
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

    public PreviewMotion previewMotion() {
        return previewMotion;
    }

    // The effect as authored (hierarchy templates included)
    public FxScene authoredScene() {
        return hostScene;
    }

    public void setPreviewMotion(PreviewMotion motion) {
        previewMotion = motion == null ? PreviewMotion.NONE : motion;
        applyPreviewMotion();
        objects.root.refresh();
    }

    // The root goes where the path is at the current effect time; with BEAM_ENDS it stays and the beams' far ends go
    private void applyPreviewMotion() {
        boolean moving = previewMotion.active();
        Vec3 offset = moving ? previewMotion.offsetAt(sceneAge) : null;
        boolean effect = moving && previewMotion.target() == PreviewMotion.Target.EFFECT;
        Vec3 base = rootWorldPosition;
        objects.root.setLocalPosition(base.x + (effect ? offset.x : 0f), base.y + (effect ? offset.y : 0f),
                base.z + (effect ? offset.z : 0f));
        Vec3 beamOffset = moving && !effect ? offset : null;
        for (BeamSim beam : objects.beams) {
            beam.setPreviewEndOffset(beamOffset);
        }
    }

    // Camera Anchor objects ride the camera: their world transform becomes the camera's plus the offsets (Photon's
    // CameraAnchorObject.syncToCamera), and everything under them follows. Without an anchor this does nothing.
    public void syncCameraAnchors(Vec3 cameraPosition, Quat cameraRotation) {
        if (objects.cameraAnchors.isEmpty()) {
            return;
        }
        anchorCameraPosition = cameraPosition.copy();
        anchorCameraRotation = cameraRotation.copy();
        applyCameraAnchors();
        objects.root.refresh();
    }

    private void applyCameraAnchors() {
        if (anchorCameraPosition == null) {
            return;
        }
        for (Map.Entry<SceneNode, FxObjectData.CameraAnchor> entry : objects.cameraAnchors.entrySet()) {
            SceneNode node = entry.getKey();
            FxObjectData.CameraAnchor anchor = entry.getValue();
            if (!node.isActive()) {
                continue;
            }
            SceneNode parent = node.parent();
            if (anchor.followPosition()) {
                Vec3 offset = new Vec3(anchor.positionOffset());
                if (anchor.followRotation()) {
                    offset = anchorCameraRotation.rotate(offset);
                }
                Vec3 world = new Vec3(anchorCameraPosition).add(offset);
                Vec3 local = parent == null ? world : parent.worldToLocal().transformPosition(world);
                node.setLocalPosition(local.x, local.y, local.z);
            }
            if (anchor.followRotation()) {
                Quat world = anchorCameraRotation.copy();
                Vec3 ro = anchor.rotationOffset();
                if (ro.x != 0f || ro.y != 0f || ro.z != 0f) {
                    float deg = (float) (Math.PI / 180.0);
                    world = world.multiply(Quat.rotationY(ro.y * deg)).multiply(Quat.rotationX(ro.x * deg))
                            .multiply(Quat.rotationZ(ro.z * deg));
                }
                node.setLocalRotation(parent == null ? world
                        : parent.world().rotation().conjugate().multiply(world).normalize());
            }
        }
    }

    // The active Sorting Group objects above a node, outermost first (Photon's SortingGroupObject.ancestorsOf). The
    // cache keeps one SortGroup per object for the frame, so items under the same group compare by identity.
    public List<SortGroup> sortGroupsOf(SceneNode node, Map<SceneNode, SortGroup> cache) {
        if (objects.sortingGroups.isEmpty() || node == null) {
            return List.of();
        }
        List<SortGroup> found = null;
        for (SceneNode p = node.parent(); p != null; p = p.parent()) {
            FxObjectData.SortingGroup data = objects.sortingGroups.get(p);
            if (data != null && p.isActive()) {
                if (found == null) {
                    found = new ArrayList<>(2);
                }
                found.add(cache.computeIfAbsent(p, n -> new SortGroup(data.sortingLayer(), data.orderInLayer(),
                        n.world().position().copy())));
            }
        }
        if (found == null) {
            return List.of();
        }
        java.util.Collections.reverse(found);
        return found;
    }

    void refreshRoot() {
        objects.root.refresh();
    }

    // Moves the effect's root (a sub-emitter following its parent particle). rotation may be null to keep it.
    void moveRoot(Vec3 position, Quat rotation) {
        rootWorldPosition.set(position);
        objects.root.setLocalPosition(position.x, position.y, position.z);
        if (rotation != null) {
            rootRotation.x = rotation.x;
            rootRotation.y = rotation.y;
            rootRotation.z = rotation.z;
            rootRotation.w = rotation.w;
            objects.root.setLocalRotation(rotation);
        }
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
        applyPreviewMotion();
        applyCameraAnchors();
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

    // Whether one of this effect's emitters loops, so it would never end on its own (Photon's loopsForever): a
    // sub-effect like that is wound down with the emitter that started it.
    boolean loopsForever() {
        return objects.particleEmitters.stream().anyMatch(emitter -> emitter.config().looping)
                || objects.beams.stream().anyMatch(beam -> beam.config().looping)
                || objects.trails.stream().anyMatch(trail -> trail.config().looping)
                || objects.araTrails.stream().anyMatch(trail -> trail.config().looping);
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
            all.addAll(pe.ribbonStrips());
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
