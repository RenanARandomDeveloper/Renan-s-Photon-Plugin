package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.sim.PreviewMotionAdvice;
import net.renan.photonplugin.viewer.neo.model.object.AraTrailConfig;
import net.renan.photonplugin.viewer.neo.model.object.BeamConfig;
import net.renan.photonplugin.viewer.neo.model.object.FxObject;
import net.renan.photonplugin.viewer.neo.model.object.TrailConfig;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.timeline.AnimatedProperty;
import net.renan.photonplugin.viewer.neo.model.timeline.Track;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

// Finds the effects that draw nothing while still: a trail or ribbon records a segment only when its head moves, and a
// beam of zero length has no span. A timeline that already moves an object (or one of its parents) counts as movement,
// so those are left alone. Beams with a visible span and trails still get the options, just no automatic motion.
public final class MotionAdvisor {
    private MotionAdvisor() {
    }

    public static PreviewMotionAdvice advise(FxScene scene) {
        if (scene == null) {
            return PreviewMotionAdvice.NONE;
        }
        Map<String, FxObject> byId = new HashMap<>();
        for (FxObject object : scene.objects()) {
            byId.put(object.id(), object);
        }
        Set<String> moved = idsMovedByTimeline(scene);
        boolean needs = false;
        boolean trails = false;
        boolean beams = false;
        for (FxObject object : scene.objects()) {
            if (!object.enabled() || !enabledChain(object, byId)) {
                continue;
            }
            boolean still = !movedByTimeline(object, byId, moved);
            if (object.data() instanceof TrailConfig || object.data() instanceof AraTrailConfig) {
                trails = true;
                needs |= still;
            } else if (object.data() instanceof BeamConfig beam) {
                beams = true;
                needs |= still && isEmpty(beam.end);
            }
        }
        return new PreviewMotionAdvice(needs, trails, beams);
    }

    private static boolean isEmpty(Vec3 end) {
        return end == null || end.x * end.x + end.y * end.y + end.z * end.z < 1e-8f;
    }

    private static Set<String> idsMovedByTimeline(FxScene scene) {
        Set<String> ids = new HashSet<>();
        if (scene.timeline() == null) {
            return ids;
        }
        for (Track track : scene.timeline().leafTracks()) {
            if (track.kind != Track.Kind.ANIMATION || track.targetId == null) {
                continue;
            }
            for (AnimatedProperty property : track.properties) {
                if (property.kind == AnimatedProperty.Kind.POSITION) {
                    ids.add(track.targetId);
                }
            }
        }
        return ids;
    }

    private static boolean movedByTimeline(FxObject object, Map<String, FxObject> byId, Set<String> moved) {
        FxObject current = object;
        for (int guard = 0; current != null && guard < 256; guard++) {
            if (moved.contains(current.id())) {
                return true;
            }
            current = current.parentId() == null ? null : byId.get(current.parentId());
        }
        return false;
    }

    // A disabled parent hides everything under it
    private static boolean enabledChain(FxObject object, Map<String, FxObject> byId) {
        FxObject current = object;
        for (int guard = 0; current != null && guard < 256; guard++) {
            if (!current.enabled()) {
                return false;
            }
            current = current.parentId() == null ? null : byId.get(current.parentId());
        }
        return true;
    }
}
