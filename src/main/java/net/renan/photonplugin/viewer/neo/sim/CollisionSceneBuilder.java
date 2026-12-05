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

    public CollisionScene build(float dtReal) {
        ParticleEmitterConfig config = emitter.config();
        FxSceneSimulation collisionHost = emitter.collisionHost();
        Physics physics = config.physics;
        if (!physics.enable() || !physics.hasCollision() || collisionHost == null) {
            simOriginValid = false;
            return null;
        }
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
        targetMotionScale = timeScale > 1e-6f ? 1f / timeScale : 0;
        CollisionSetting setting = physics.collision();
        ColliderTarget[] colliders = setting.colliders() ? gatherColliders(setting.filters(), dtReal)
                : CollisionScene.NO_COLLIDERS;
        return new CollisionScene(colliders);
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
            list.add(target.relativeTo(simMotion[0], simMotion[1], simMotion[2], targetMotionScale));
        }
        return list == null ? CollisionScene.NO_COLLIDERS : list.toArray(new ColliderTarget[0]);
    }
}
