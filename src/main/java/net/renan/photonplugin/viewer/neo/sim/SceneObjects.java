package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.FxObject;
import net.renan.photonplugin.viewer.neo.model.object.FxObjectData;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;
import net.renan.photonplugin.viewer.neo.sim.collision.ContactMemory;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.trail.AraTrailSim;
import net.renan.photonplugin.viewer.neo.sim.trail.BeamSim;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.world.ColliderSim;
import net.renan.photonplugin.viewer.neo.sim.world.FogVolumeSim;
import net.renan.photonplugin.viewer.neo.sim.world.ForceFieldSim;
import net.renan.photonplugin.viewer.neo.sim.world.LightSim;

import java.util.*;
import java.util.function.Consumer;

final class SceneObjects {
    final SceneNode root;
    final Map<String, SceneNode> nodes = new LinkedHashMap<>();
    final List<SceneNode> objectNodes = new ArrayList<>();
    final Map<SceneNode, ParticleEmitterSim> emitterByNode = new HashMap<>();
    final Map<SceneNode, java.util.function.BiConsumer<String, Object>> overrideTargets = new HashMap<>();
    final Map<SceneNode, Consumer<Long>> rebuilders = new HashMap<>();
    final List<ParticleEmitterSim> particleEmitters = new ArrayList<>();
    final List<BeamSim> beams = new ArrayList<>();
    final List<TrailEmitterSim> trails = new ArrayList<>();
    final List<ForceFieldSim> forceFields = new ArrayList<>();
    final List<AraTrailSim> araTrails = new ArrayList<>();
    final List<LightSim> lights = new ArrayList<>();
    final List<FogVolumeSim> fogs = new ArrayList<>();
    final List<InstanceSim> instances = new ArrayList<>();
    final List<ColliderSim> colliders = new ArrayList<>();
    final Map<String, ContactMemory> groupMemories = new HashMap<>();
    final Map<SceneNode, InstanceSim> instanceByNode = new HashMap<>();
    final Map<SceneNode, FxObjectData.SortingGroup> sortingGroups = new HashMap<>();
    final Map<SceneNode, FxObjectData.CameraAnchor> cameraAnchors = new LinkedHashMap<>();

    // Objects without an id get a name made from their position. A parent that does not exist, or that would close a
    // loop, is replaced by the root.
    SceneObjects(FxScene scene, Vec3 rootWorldPosition, Quat rootRotation) {
        root = new SceneNode(SceneNode.ROOT_ID, new Transform(rootWorldPosition.copy(), rootRotation.copy(), new Vec3(1, 1, 1)));
        nodes.put(SceneNode.ROOT_ID, root);

        int index = 0;
        for (FxObject obj : scene.objects()) {
            String id = obj.id().isEmpty() ? "object#" + index : obj.id();
            SceneNode node = new SceneNode(id, obj.transform());
            node.setEnabled(obj.enabled());
            objectNodes.add(node);
            nodes.putIfAbsent(id, node);
            index++;
        }
        for (int i = 0; i < objectNodes.size(); i++) {
            FxObject obj = scene.objects().get(i);
            SceneNode node = objectNodes.get(i);
            SceneNode parent = obj.parentId() == null || obj.parentId().isEmpty() ? root : nodes.getOrDefault(obj.parentId(), root);
            node.setParent(createsCycle(node, parent) ? root : parent);
        }
        root.refresh();
    }

    private static boolean createsCycle(SceneNode node, SceneNode candidateParent) {
        for (SceneNode cursor = candidateParent; cursor != null; cursor = cursor.parent()) {
            if (cursor == node) {
                return true;
            }
        }
        return false;
    }

    // Idle: disabled, or the timeline is done and nothing keeps the node active.
    private static boolean idle(SceneNode node, boolean timelineDone) {
        return !node.isEnabledInHierarchy() || timelineDone && !node.isActive();
    }

    private static boolean within(SceneNode node, SceneNode ancestor) {
        for (SceneNode cursor = node; cursor != null; cursor = cursor.parent()) {
            if (cursor == ancestor) {
                return true;
            }
        }
        return false;
    }

    ContactMemory groupMemory(String group) {
        return groupMemories.computeIfAbsent(group, key -> new ContactMemory());
    }

    void setOverride(SceneNode node, String path, Object value) {
        ParticleEmitterSim pe = emitterByNode.get(node);
        if (pe != null) {
            pe.setOverride(path, value);
            return;
        }
        java.util.function.BiConsumer<String, Object> target = overrideTargets.get(node);
        if (target != null) {
            target.accept(path, value);
        }
    }

    void resetSubtree(SceneNode node, long seed) {
        node.resetTimelineState();
        InstanceSim instance = instanceByNode.get(node);
        if (instance != null) {
            instance.reset();
        }
        Consumer<Long> rebuild = rebuilders.get(node);
        if (rebuild != null) {
            rebuild.accept(seed);
        }
        for (SceneNode child : new ArrayList<>(node.children())) {
            resetSubtree(child, seed);
        }
    }

    // Winds down every object under the node, itself included (Photon's FXObject.windDown): nothing new starts, what
    // shows ends on its own. An instance whose source timeline has a release section plays it first and leaves what it
    // placed running; that winds down when the release is over (finishRelease).
    void windDown(SceneNode ancestor) {
        InstanceSim instance = instanceByNode.get(ancestor);
        if (instance != null && instance.windDown()) {
            return;
        }
        windDownTree(ancestor);
    }

    // A release is over: the instance winds down as if it had not had one.
    void finishRelease(InstanceSim instance) {
        windDownTree(instance.node());
    }

    private void windDownTree(SceneNode ancestor) {
        Set<SceneNode> reached = new HashSet<>();
        collectWindDown(ancestor, reached, true);
        for (SceneNode node : reached) {
            node.markWindingDown();
            InstanceSim instance = instanceByNode.get(node);
            if (instance != null) {
                instance.stopTimeline();
            }
        }
        for (ParticleEmitterSim pe : particleEmitters) {
            if (reached.contains(pe.node())) {
                pe.windDown();
            }
        }
        for (BeamSim b : beams) {
            if (reached.contains(b.node())) {
                b.windDown();
            }
        }
        for (TrailEmitterSim t : trails) {
            if (reached.contains(t.node())) {
                t.windDown();
            }
        }
        for (AraTrailSim a : araTrails) {
            if (reached.contains(a.node())) {
                a.markRemoved();
            }
        }
        for (LightSim l : lights) {
            if (reached.contains(l.node())) {
                l.windDown();
            }
        }
        for (FogVolumeSim f : fogs) {
            if (reached.contains(f.node())) {
                f.windDown();
            }
        }
    }

    // The nodes a wind-down reaches: the node and its descendants, stopping at an instance that plays its own release
    // (which is told to start it) and skipping what is under it.
    private void collectWindDown(SceneNode node, Set<SceneNode> reached, boolean top) {
        InstanceSim instance = instanceByNode.get(node);
        if (!top && instance != null && instance.windDown()) {
            return;
        }
        reached.add(node);
        for (SceneNode child : node.children()) {
            collectWindDown(child, reached, false);
        }
    }

    // Whether nothing new should start at the node: an ancestor is winding down. An instance playing its own release
    // stops the search.
    boolean hasWindingDownAncestor(SceneNode node) {
        for (SceneNode parent = node.parent(); parent != null; parent = parent.parent()) {
            if (parent.isWindingDown()) {
                return true;
            }
            InstanceSim instance = instanceByNode.get(parent);
            if (instance != null && instance.isReleasing()) {
                return false;
            }
        }
        return false;
    }

    // Whether something under the node (itself included) is still playing: an active object that has not finished.
    boolean isPlaying(SceneNode ancestor) {
        for (ParticleEmitterSim pe : particleEmitters) {
            if (within(pe.node(), ancestor) && pe.node().isActive() && !pe.isFinishedForGood()) {
                return true;
            }
        }
        for (BeamSim b : beams) {
            if (within(b.node(), ancestor) && b.node().isActive() && !b.isFinishedForGood()) {
                return true;
            }
        }
        for (TrailEmitterSim t : trails) {
            if (within(t.node(), ancestor) && t.node().isActive() && !t.isFinishedForGood()) {
                return true;
            }
        }
        for (AraTrailSim a : araTrails) {
            if (within(a.node(), ancestor) && a.node().isActive() && !a.isFinishedForGood()) {
                return true;
            }
        }
        for (LightSim l : lights) {
            if (within(l.node(), ancestor) && l.node().isActive() && !l.isFinishedForGood()) {
                return true;
            }
        }
        for (FogVolumeSim f : fogs) {
            if (within(f.node(), ancestor) && f.node().isActive() && !f.isFinishedForGood()) {
                return true;
            }
        }
        return false;
    }

    // True when nothing is left to play: no instance timeline is running and every simulation is finished for good or
    // idle. A scene with no simulations at all is never settled.
    boolean allSettled(boolean timelineDone) {
        for (InstanceSim instance : instances) {
            if (instance.isTimelinePlaying()) {
                return false;
            }
        }
        for (ParticleEmitterSim pe : particleEmitters) {
            if (!pe.isFinishedForGood() && !idle(pe.node(), timelineDone)) {
                return false;
            }
        }
        for (BeamSim b : beams) {
            if (!b.isFinishedForGood() && !idle(b.node(), timelineDone)) {
                return false;
            }
        }
        for (TrailEmitterSim t : trails) {
            if (!t.isFinishedForGood() && !idle(t.node(), timelineDone)) {
                return false;
            }
        }
        for (AraTrailSim a : araTrails) {
            if (!a.isFinishedForGood() && !idle(a.node(), timelineDone)) {
                return false;
            }
        }
        for (LightSim l : lights) {
            if (!l.isFinishedForGood() && !idle(l.node(), timelineDone)) {
                return false;
            }
        }
        for (FogVolumeSim f : fogs) {
            if (!f.isFinishedForGood() && !idle(f.node(), timelineDone)) {
                return false;
            }
        }
        return !particleEmitters.isEmpty() || !beams.isEmpty() || !trails.isEmpty() || !araTrails.isEmpty()
                || !lights.isEmpty() || !fogs.isEmpty();
    }
}
