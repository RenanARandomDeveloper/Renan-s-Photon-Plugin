package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.motion.CollisionSetting;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Physics;
import net.renan.photonplugin.viewer.neo.sim.collision.ColliderTarget;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionScene;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.world.ColliderSim;

import java.util.ArrayList;
import java.util.List;

// Builds, at the start of each emitter tick, the collision scene seen by its particles: the colliders that pass the
// emitter's filters and the simulation space motion, subtracted from the targets.
public final class CollisionSceneBuilder {
    private final ParticleEmitterSim emitter;
    private final Vec3 simOrigin = new Vec3();
    private final double[] simMotion = new double[3];
    private boolean simOriginValid;
    private double targetMotionScale = 1;

    public CollisionSceneBuilder(ParticleEmitterSim emitter) {
        this.emitter = emitter;
    }

    private static boolean acceptsCollider(CollisionSetting.Filters filters, ColliderSim collider) {
        if (filters.colliderFilter() != CollisionSetting.ColliderFilter.LIST) {
            return true;
        }
        for (String listed : filters.colliderList()) {
            if (collider.matchesId(listed)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIndex(List<ColliderTarget> list, long index) {
        if (list == null) {
            return false;
        }
        for (ColliderTarget t : list) {
            if (t.index == index) {
                return true;
            }
        }
        return false;
    }

    public CollisionScene build(float dtReal) {
        ParticleEmitterConfig config = emitter.config();
        FxSceneSimulation collisionHost = emitter.collisionHost();
        Physics physics = config.physics;
        if (!physics.enable() || !physics.hasCollision() || collisionHost == null) {
            simOriginValid = false;
            return null;
        }
        // How fast the simulation space moves, from its origin in the last tick. A speed above the limit is ignored,
        // and so is the first tick, which has no previous origin.
        Vec3 origin = emitter.simToWorld().transformPosition(new Vec3());
        simMotion[0] = simMotion[1] = simMotion[2] = 0;
        if (simOriginValid && dtReal > 1e-6f) {
            double mx = (origin.x - simOrigin.x) / dtReal;
            double my = (origin.y - simOrigin.y) / dtReal;
            double mz = (origin.z - simOrigin.z) / dtReal;
            if (mx * mx + my * my + mz * mz <= CollisionScene.MAX_TARGET_MOTION * CollisionScene.MAX_TARGET_MOTION) {
                simMotion[0] = mx;
                simMotion[1] = my;
                simMotion[2] = mz;
            }
        }
        simOrigin.set(origin);
        simOriginValid = true;
        float timeScale = emitter.node().timeScale();
        // Converts the motion to the emitter's own time, which runs faster or slower than the scene's when its time
        // scale is not 1.
        targetMotionScale = timeScale > 1e-6f ? 1f / timeScale : 0;
        CollisionSetting setting = physics.collision();
        ColliderTarget[] colliders = setting.colliders() ? gatherColliders(setting.filters(), dtReal)
                : CollisionScene.NO_COLLIDERS;
        return new CollisionScene(colliders);
    }

    // The active colliders whose object id is in `ids`, once each, in world space (the Triggers module's list)
    public ColliderTarget[] gatherListed(List<String> ids, float dtReal) {
        FxSceneSimulation collisionHost = emitter.collisionHost();
        if (collisionHost == null || ids.isEmpty()) {
            return CollisionScene.NO_COLLIDERS;
        }
        List<ColliderTarget> list = null;
        for (String id : ids) {
            for (ColliderSim collider : collisionHost.colliders()) {
                if (!collider.isActive() || !collider.matchesId(id)) {
                    continue;
                }
                ColliderTarget target = collider.target(collisionHost.stepClock(), dtReal);
                if (target == null || containsIndex(list, target.index)) {
                    continue;
                }
                if (list == null) {
                    list = new ArrayList<>(ids.size());
                }
                list.add(target);
            }
        }
        return list == null ? CollisionScene.NO_COLLIDERS : list.toArray(new ColliderTarget[0]);
    }

    private ColliderTarget[] gatherColliders(CollisionSetting.Filters filters, float dtReal) {
        FxSceneSimulation collisionHost = emitter.collisionHost();
        List<ColliderSim> all = collisionHost.colliders();
        if (all.isEmpty()) {
            return CollisionScene.NO_COLLIDERS;
        }
        List<ColliderTarget> list = null;
        for (ColliderSim collider : all) {
            if (!collider.isActive() || !acceptsCollider(filters, collider)) {
                continue;
            }
            ColliderTarget target = collider.target(collisionHost.stepClock(), dtReal);
            if (target == null) {
                continue;
            }
            if (list == null) {
                list = new ArrayList<>();
            }
            // The target is made relative to the motion of the simulation space, so particles in a moving space still
            // hit it where it is.
            list.add(target.relativeTo(simMotion[0], simMotion[1], simMotion[2], targetMotionScale));
        }
        return list == null ? CollisionScene.NO_COLLIDERS : list.toArray(new ColliderTarget[0]);
    }
}
