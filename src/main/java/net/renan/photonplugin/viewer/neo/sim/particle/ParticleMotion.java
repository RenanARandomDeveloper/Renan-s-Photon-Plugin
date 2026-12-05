package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.module.InheritVelocity;
import net.renan.photonplugin.viewer.neo.model.module.VelocityOverLifetime;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionScene;
import net.renan.photonplugin.viewer.neo.sim.world.ForceFieldSim;

import java.util.List;

final class ParticleMotion {
    private final ParticleEmitterSim emitter;
    private final ParticleCollision collision;

    ParticleMotion(ParticleEmitterSim emitter) {
        this.emitter = emitter;
        this.collision = new ParticleCollision(emitter, this);
    }

    static Vec3 emitterDirToSim(ParticleState p, Vec3 d) {
        return p.frame == null ? new Vec3(d) : p.frame.emitterDirToSim(d);
    }

    static Vec3 simDirToEmitter(ParticleState p, Vec3 d) {
        return p.frame == null ? new Vec3(d) : p.frame.simDirToEmitter(d);
    }

    Vec3 realVelocity(ParticleState p) {
        ParticleEmitterConfig config = emitter.config();
        double t = p.t();
        Vec3 internal = new Vec3(p.storedVelocity);
        boolean vol = config.velocityOverLifetime.enable();
        if (vol) {
            internal.add(velocityOverLifetimeAddition(p, t));
        }
        Vec3 velocity = emitter.simDirToWorld(internal);
        if (config.forceOverLifetime.enable()) {
            Vec3 force = config.forceOverLifetime.getForce(t, p.mem);
            switch (config.forceOverLifetime.space()) {
                case LOCAL -> force = emitter.simDirToWorld(emitterDirToSim(p, force));
                case CUSTOM -> {
                    SceneNode custom = emitter.customNode(config.forceOverLifetime.customSpaceId());
                    if (custom != null) {
                        force = custom.localToWorld().transformDirection(force);
                    }
                }
                default -> {
                }
            }
            velocity.add(force);
        }
        if (config.inheritVelocity.enable() && config.inheritVelocity.mode() == InheritVelocity.Mode.CURRENT) {
            velocity.add(config.inheritVelocity.getVelocity(emitter.emitterVelocity(), t, emitter.emitterMem()));
        }
        if (vol) {
            velocity.mul(config.velocityOverLifetime.getVelocityMultiplier(t, p.mem));
        }
        return velocity;
    }

    Vec3 simPositionWithNoise(ParticleState p, double t) {
        ParticleEmitterConfig config = emitter.config();
        Vec3 pos = new Vec3(p.basePos);
        if (config.noise.enable()) {
            Vec3 noise = config.noise.getPositionDelta(t, p.mem);
            if (!noise.isZero()) {
                pos.add(noise);
            }
        }
        return pos;
    }

    private Vec3 velocityOverLifetimeAddition(ParticleState p, double t) {
        ParticleEmitterConfig config = emitter.config();
        Mat4 simToWorld = emitter.simToWorld();
        VelocityOverLifetime vol = config.velocityOverLifetime;
        ValueSpace frame = vol.space();
        SceneNode custom = null;
        if (frame == ValueSpace.CUSTOM) {
            custom = emitter.customNode(vol.customSpaceId());
            if (custom == null) {
                frame = ValueSpace.WORLD;
            }
        }
        Vec3 simPos = simPositionWithNoise(p, t);
        Vec3 framePos;
        if (frame == ValueSpace.CUSTOM) {
            framePos = custom.worldToLocal().transformPosition(simToWorld.transformPosition(simPos));
        } else {
            Vec3 relative = new Vec3(simPos);
            if (p.frame != null) {
                relative.sub(p.frame.origin());
            }
            framePos = frame == ValueSpace.LOCAL ? simDirToEmitter(p, relative) : emitter.simDirToWorld(relative);
        }
        Vec3 addition = vol.getVelocityAddition(t, p.mem, framePos);
        return switch (frame) {
            case LOCAL -> emitterDirToSim(p, addition);
            case CUSTOM -> emitter.worldDirToSim(custom.localToWorld().transformDirection(addition));
            default -> emitter.worldDirToSim(addition);
        };
    }

    void updatePositionAndInternalVelocity(ParticleState p, float dt) {
        ParticleEmitterConfig config = emitter.config();
        CollisionScene collisionScene = emitter.collisionScene();
        if (collisionScene != null && config.physics.enable() && config.physics.hasCollision()) {
            CollisionScene scene = collisionScene;
            if (scene.colliders.length > 0 || p.stuckKind >= 0 || p.triggerCount > 0) {
                collision.step(p, scene, dt);
                return;
            }
            p.contactAxes = 0;
            p.contactTarget = -1;
        }
        Vec3 velocity = realVelocity(p);
        p.basePos.add(emitter.worldToSim().transformDirection(new Vec3(velocity).mul(dt)));
        applyForces(p, dt, false, 0, 0, 0, 0, 0, 0);
    }

    void applyForces(ParticleState p, float dt, boolean touched, double nx, double ny, double nz, double sx,
                     double sy, double sz) {
        ParticleEmitterConfig config = emitter.config();
        Mat4 simToWorld = emitter.simToWorld();
        Mat4 worldToSim = emitter.worldToSim();
        List<ForceFieldSim> sceneForceFields = emitter.sceneForceFields();
        double t = p.t();
        if (config.externalForces.enable() && !sceneForceFields.isEmpty()) {
            float multiplier = config.externalForces.getMultiplier(t, p.mem);
            if (multiplier != 0) {
                Vec3 worldPos = simToWorld.transformPosition(simPositionWithNoise(p, t));
                Vec3 worldVelocity = simToWorld.transformDirection(p.storedVelocity);
                float size = p.maxSizeComponent();
                for (ForceFieldSim field : sceneForceFields) {
                    if (field.isActive() && config.externalForces.isInfluencedBy(field.objectId())) {
                        field.config().apply(field.transform(), worldPos, worldVelocity, size, dt, t, p.mem, multiplier);
                    }
                }
                p.storedVelocity.set(worldToSim.transformDirection(worldVelocity));
            }
        }
        if (!config.physics.enable()) {
            return;
        }
        float gravity = config.physics.getGravity(t, p.mem);
        if (gravity != 0) {
            p.storedVelocity.add(worldToSim.transformDirection(new Vec3(0, -gravity * 0.04f * dt, 0)));
        }
        float friction = (float) Math.pow(config.physics.getFriction(t, p.mem), dt);
        p.storedVelocity.mul(friction);
        if (touched) {
            float keep = (float) Math.pow(config.physics.getCollidedFriction(t, p.mem), dt);
            if (keep != 1) {
                Vec3 world = simToWorld.transformDirection(p.storedVelocity);
                double rx = world.x - sx, ry = world.y - sy, rz = world.z - sz;
                double along = rx * nx + ry * ny + rz * nz;
                world.set((float) (sx + along * nx + (rx - along * nx) * keep),
                        (float) (sy + along * ny + (ry - along * ny) * keep),
                        (float) (sz + along * nz + (rz - along * nz) * keep));
                p.storedVelocity.set(worldToSim.transformDirection(world));
            }
        }
    }

    Vec3 collisionCenter(ParticleState p) {
        return emitter.simToWorld().transformPosition(simPositionWithNoise(p, p.t()));
    }

    Vec3 collisionNoise(ParticleState p) {
        ParticleEmitterConfig config = emitter.config();
        return config.noise.enable() ? new Vec3(config.noise.getPositionDelta(p.t(), p.mem)) : new Vec3();
    }
}
