package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.FxObject;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;

import java.util.*;

// Photon's hierarchy sub-emitters: an object of the effect (with what hangs under it) is the template of a
// sub-emitter. Templates do not play with the effect; each spawn plays a copy of the subtree at the spawn point.
final class HierarchyTemplates {
    private HierarchyTemplates() {
    }

    // Ids of every object that is, or hangs under, the target of an enabled sub-emitter entry (never an ancestor of
    // the emitter itself, which would copy the emitter again).
    static Set<String> templateIds(FxScene scene) {
        Map<String, FxObject> byId = new HashMap<>();
        Map<String, List<FxObject>> childrenOf = new HashMap<>();
        for (FxObject obj : scene.objects()) {
            byId.putIfAbsent(obj.id(), obj);
            childrenOf.computeIfAbsent(obj.parentId() == null ? "" : obj.parentId(), k -> new ArrayList<>()).add(obj);
        }
        Set<String> templates = new HashSet<>();
        for (FxObject obj : scene.objects()) {
            if (!(obj.data() instanceof ParticleEmitterConfig pec) || !pec.subEmitters.enable()) {
                continue;
            }
            for (SubEmitterDef def : pec.subEmitters.emitters()) {
                if (!def.isHierarchy()) {
                    continue;
                }
                FxObject target = byId.get(def.hierarchyTargetId());
                if (target == null || isSelfOrAncestor(target, obj, byId)) {
                    continue;
                }
                mark(target, childrenOf, templates);
            }
        }
        return templates;
    }

    private static void mark(FxObject root, Map<String, List<FxObject>> childrenOf, Set<String> out) {
        if (!out.add(root.id())) {
            return;
        }
        for (FxObject child : childrenOf.getOrDefault(root.id(), List.of())) {
            mark(child, childrenOf, out);
        }
    }

    private static boolean isSelfOrAncestor(FxObject candidate, FxObject node, Map<String, FxObject> byId) {
        Set<String> seen = new HashSet<>();
        for (FxObject at = node; at != null && seen.add(at.id()); at = byId.get(at.parentId())) {
            if (at == candidate || at.id().equals(candidate.id())) {
                return true;
            }
        }
        return false;
    }

    // The scene as it plays: templates are switched off (they count as finished, and only spawns copy them).
    static FxScene hide(FxScene scene) {
        Set<String> templates = templateIds(scene);
        if (templates.isEmpty()) {
            return scene;
        }
        List<FxObject> objects = new ArrayList<>(scene.objects().size());
        for (FxObject obj : scene.objects()) {
            objects.add(templates.contains(obj.id())
                    ? new FxObject(obj.id(), obj.name(), obj.parentId(), obj.transform(), obj.data(), false) : obj);
        }
        return new FxScene(scene.version(), objects, scene.timeline());
    }

    // A copy of the subtree under `rootId` as a scene of its own: the root is detached and put at the origin, keeping
    // the world rotation and scale it has in the effect. Null when there is no such object.
    static FxScene subtree(FxScene scene, String rootId) {
        Map<String, FxObject> byId = new HashMap<>();
        Map<String, List<FxObject>> childrenOf = new HashMap<>();
        for (FxObject obj : scene.objects()) {
            byId.putIfAbsent(obj.id(), obj);
            childrenOf.computeIfAbsent(obj.parentId() == null ? "" : obj.parentId(), k -> new ArrayList<>()).add(obj);
        }
        FxObject root = byId.get(rootId);
        if (root == null) {
            return null;
        }
        Quat worldRotation = root.transform().rotation().copy();
        Vec3 worldScale = root.transform().scale().copy();
        Set<String> seen = new HashSet<>();
        seen.add(root.id());
        for (FxObject up = byId.get(root.parentId()); up != null && seen.add(up.id()); up = byId.get(up.parentId())) {
            worldRotation = up.transform().rotation().multiply(worldRotation).normalize();
            worldScale.mul(up.transform().scale());
        }
        List<FxObject> copies = new ArrayList<>();
        copies.add(new FxObject(root.id(), root.name(), "", new Transform(new Vec3(0, 0, 0), worldRotation, worldScale),
                root.data(), true));
        collectChildren(root, childrenOf, copies, new HashSet<>(Set.of(root.id())));
        return new FxScene(scene.version(), copies, new net.renan.photonplugin.viewer.neo.model.timeline.Timeline());
    }

    private static void collectChildren(FxObject parent, Map<String, List<FxObject>> childrenOf, List<FxObject> out,
                                        Set<String> seen) {
        for (FxObject child : childrenOf.getOrDefault(parent.id(), List.of())) {
            if (!seen.add(child.id())) {
                continue;
            }
            Transform t = child.transform();
            out.add(new FxObject(child.id(), child.name(), child.parentId(),
                    new Transform(t.position().copy(), t.rotation().copy(), t.scale().copy()), child.data(),
                    child.enabled()));
            collectChildren(child, childrenOf, out, seen);
        }
    }
}
