package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;
import net.renan.photonplugin.viewer.neo.model.setting.TriggersSetting;
import net.renan.photonplugin.viewer.neo.sim.collision.ColliderTarget;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionScene;

import java.util.Arrays;
import java.util.List;

// Photon's Triggers module. Each tick, after the particles have moved, every live particle is tested (a sphere
// swept from where it was to where it is, so a fast one cannot skip a thin volume) against the colliders the module
// lists. Inside / Outside act every tick, Enter / Exit when the set of volumes the particle is in changes; Kill removes
// it (firing its Death sub-emitters) and Enter / Exit also feed the sub-emitters' Trigger Enter / Trigger Exit events.
final class TriggerEvaluator {
    private final ParticleEmitterSim emitter;
    private ColliderTarget[] targets = CollisionScene.NO_COLLIDERS;
    private boolean held;
    private long[] matched = new long[8];

    TriggerEvaluator(ParticleEmitterSim emitter) {
        this.emitter = emitter;
    }

    private static boolean wasInside(ParticleState p, long id) {
        for (int i = 0; i < p.moduleTriggerCount; i++) {
            if (p.moduleTriggers[i] == id) {
                return true;
            }
        }
        return false;
    }

    // An action, or a sub-emitter listening for the module's events
    private boolean active() {
        TriggersSetting triggers = emitter.config().triggers;
        if (!triggers.enable()) {
            return false;
        }
        if (triggers.hasActiveActions()) {
            return true;
        }
        if (!emitter.config().subEmitters.enable()) {
            return false;
        }
        for (SubEmitterDef def : emitter.config().subEmitters.emitters()) {
            if (def.event() != null && def.event().isTrigger()) {
                return true;
            }
        }
        return false;
    }

    // Start of the tick: the listed colliders that exist and are active, each once
    void gather(float dtReal) {
        targets = active() ? emitter.collisionScenes().gatherListed(emitter.config().triggers.colliders(), dtReal)
                : CollisionScene.NO_COLLIDERS;
    }

    // After the particles of a step have moved
    void evaluate(List<ParticleState> particles) {
        if (!active()) {
            // switched off: who was inside is forgotten, so switching back on starts with fresh enters
            if (held) {
                for (ParticleState p : particles) {
                    p.moduleTriggerCount = 0;
                    p.hasTriggerPrev = false;
                }
            }
            held = false;
            return;
        }
        held = true;
        if (particles.isEmpty()) {
            return;
        }
        TriggersSetting triggers = emitter.config().triggers;
        TriggersSetting.Action inside = triggers.inside(), outside = triggers.outside();
        TriggersSetting.Action enter = triggers.enter(), exit = triggers.exit();
        float radiusScale = triggers.effectiveRadiusScale();
        Vec3 scale = emitter.simSpaceScale();
        if (matched.length < targets.length) {
            matched = new long[targets.length];
        }

        for (ParticleState p : particles) {
            if (p.removed || p.delay > 0f) {
                continue;
            }
            double cx = p.position.x, cy = p.position.y, cz = p.position.z;
            double fromX = p.hasTriggerPrev ? p.triggerPrevX : cx;
            double fromY = p.hasTriggerPrev ? p.triggerPrevY : cy;
            double fromZ = p.hasTriggerPrev ? p.triggerPrevZ : cz;
            double radius = Math.max(Math.abs(p.currentSize.x * scale.x),
                    Math.max(Math.abs(p.currentSize.y * scale.y), Math.abs(p.currentSize.z * scale.z))) * 0.5 * radiusScale;

            int count = 0;
            for (ColliderTarget target : targets) {
                if (target.intersectsSweep(fromX, fromY, fromZ, cx, cy, cz, radius)) {
                    matched[count++] = target.index;
                }
            }
            boolean isInside = count > 0;
            boolean entered = false;
            for (int m = 0; m < count && !entered; m++) {
                entered = !wasInside(p, matched[m]);
            }
            boolean exited = false;
            for (int pr = 0; pr < p.moduleTriggerCount && !exited; pr++) {
                boolean still = false;
                for (int m = 0; m < count && !still; m++) {
                    still = matched[m] == p.moduleTriggers[pr];
                }
                exited = !still;
            }

            boolean kill = (isInside && inside == TriggersSetting.Action.KILL)
                    || (!isInside && outside == TriggersSetting.Action.KILL)
                    || (entered && enter == TriggersSetting.Action.KILL)
                    || (exited && exit == TriggersSetting.Action.KILL);

            p.moduleTriggers = Arrays.copyOf(matched, count);
            p.moduleTriggerCount = count;
            p.hasTriggerPrev = true;
            p.triggerPrevX = cx;
            p.triggerPrevY = cy;
            p.triggerPrevZ = cz;

            if (entered) {
                emitter.subEmitters().trigger(p, SubEmitterDef.Event.TRIGGER_ENTER);
            }
            if (exited) {
                emitter.subEmitters().trigger(p, SubEmitterDef.Event.TRIGGER_EXIT);
            }
            if (kill) {
                p.removed = true;
                emitter.subEmitters().trigger(p, SubEmitterDef.Event.DEATH);
            }
        }
    }
}
