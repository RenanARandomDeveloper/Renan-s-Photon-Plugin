package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Mat4;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.module.ForceOverLifetime;
import net.renan.photonplugin.viewer.neo.model.module.InheritVelocity;
import net.renan.photonplugin.viewer.neo.model.module.LimitVelocity;
import net.renan.photonplugin.viewer.neo.model.module.VelocityOverLifetime;
import net.renan.photonplugin.viewer.neo.model.number.ValueSpace;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig.SimulationSpace;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionScene;
import net.renan.photonplugin.viewer.neo.sim.world.ForceFieldSim;

import java.util.List;
import java.util.function.UnaryOperator;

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

    // The step a particle is at, which seeds the per-step draws of a randomized force
    private static long stepOf(ParticleState p, float dt) {
        return (long) Math.floor(p.age / Math.max(dt, 1e-6f));
    }

    Vec3 realVelocity(ParticleState p) {
        return realVelocity(p, 1f);
    }

    Vec3 realVelocity(ParticleState p, float dt) {
        ParticleEmitterConfig config = emitter.config();
        double t = p.t();
        Vec3 internal = new Vec3(p.storedVelocity);
        boolean vol = config.velocityOverLifetime.enable();
        if (vol) {
            internal.add(velocityOverLifetimeAddition(p, t, dt));
        }
        Vec3 velocity = emitter.simDirToWorld(internal);
        if (config.forceOverLifetime.enable() && config.forceOverLifetime.mode() == ForceOverLifetime.Mode.VELOCITY) {
            Vec3 force = config.forceOverLifetime.getForce(t, p.mem, stepOf(p, dt));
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
        if (config.noise.isField()) {
            // as in Unity, the speed modifier leaves the field alone
            velocity.add(emitter.simDirToWorld(p.noiseVelocity));
        }
        return velocity;
    }

    Vec3 simPositionWithNoise(ParticleState p, double t) {
        ParticleEmitterConfig config = emitter.config();
        Vec3 pos = new Vec3(p.basePos);
        if (config.noise.isLegacy()) {
            Vec3 noise = config.noise.getPositionDelta(t, p.mem);
            if (!noise.isZero()) {
                pos.add(noise);
            }
        }
        return pos;
    }

    private Vec3 velocityOverLifetimeAddition(ParticleState p, double t, float dt) {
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
        // Uses the noise-free position: the noise field does not feed back into the radial/orbital motion
        Vec3 simPos = new Vec3(p.basePos);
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
        Vec3 addition = vol.getVelocityAddition(t, p.mem, framePos, dt);
        return switch (frame) {
            case LOCAL -> emitterDirToSim(p, addition);
            case CUSTOM -> emitter.worldDirToSim(custom.localToWorld().transformDirection(addition));
            default -> emitter.worldDirToSim(addition);
        };
    }

    void updatePositionAndInternalVelocity(ParticleState p, float dt) {
        ParticleEmitterConfig config = emitter.config();
        sampleNoiseField(p, dt);
        // the limit comes before the move, so even the first step travels at the limited speed
        if (config.limitVelocity.enable()) {
            applyLimitVelocity(p, dt);
        }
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
        Vec3 velocity = realVelocity(p, dt);
        p.basePos.add(emitter.worldToSim().transformDirection(new Vec3(velocity).mul(dt)));
        applyForces(p, dt, false, 0, 0, 0, 0, 0, 0);
    }

    // Photon's LimitVelocity runtime: clamps / drags the stored velocity (blocks per second inside)
    private void applyLimitVelocity(ParticleState p, float dt) {
        ParticleEmitterConfig config = emitter.config();
        LimitVelocity lv = config.limitVelocity;
        float deltaSeconds = dt / 20f;
        if (!(deltaSeconds > 0f)) {
            return;
        }
        double t = p.t();
        float damp = lv.dampen();
        float dragValue = (float) lv.drag().get(t, p.mem.of("lvl_drag"));
        if (damp <= 0f && dragValue <= 0f) {
            return;
        }
        boolean separate = lv.separateAxes();
        float scalar = 0f;
        float lx = 0f;
        float ly = 0f;
        float lz = 0f;
        if (separate) {
            Vec3 axes = lv.limitAxes().get(t, p.mem.of("lvl_axes"));
            lx = axes.x;
            ly = axes.y;
            lz = axes.z;
        } else {
            scalar = (float) lv.limit().get(t, p.mem.of("lvl_limit"));
        }
        Vec3 stored = new Vec3(p.storedVelocity).mul(20f);
        Vec3 animated = config.velocityOverLifetime.enable()
                ? velocityOverLifetimeAddition(p, t, dt).mul(20f) : new Vec3();
        UnaryOperator<Vec3> toLimit = null;
        UnaryOperator<Vec3> fromLimit = null;
        if (separate) {
            SimulationSpace sim = config.simulationSpace;
            switch (lv.space()) {
                case LOCAL -> {
                    if (sim != SimulationSpace.LOCAL) {
                        toLimit = d -> simDirToEmitter(p, d);
                        fromLimit = d -> emitterDirToSim(p, d);
                    }
                }
                case WORLD -> {
                    if (sim != SimulationSpace.WORLD) {
                        toLimit = emitter::simDirToWorld;
                        fromLimit = emitter::worldDirToSim;
                    }
                }
                default -> {
                    SceneNode custom = emitter.customNode(lv.customSpaceId());
                    if (custom == null) {
                        if (sim != SimulationSpace.WORLD) {
                            toLimit = emitter::simDirToWorld;
                            fromLimit = emitter::worldDirToSim;
                        }
                    } else {
                        toLimit = d -> custom.worldToLocal().transformDirection(emitter.simDirToWorld(d));
                        fromLimit = d -> emitter.worldDirToSim(custom.localToWorld().transformDirection(d));
                    }
                }
            }
        }
        Vec3 size = p.currentSize;
        LimitVelocity.applyLimit(stored, animated, separate, scalar, lx, ly, lz, damp, dragValue,
                lv.multiplyDragByVelocity(), lv.multiplyDragBySize(), size.x, size.y, size.z, deltaSeconds, toLimit,
                fromLimit);
        p.storedVelocity.set(stored.mul(1f / 20f));
    }

    // Unity-style noise: sample the field where the particle is now; it moves the particle like a velocity (see
    // realVelocity) and its z / x drive the roll and the size
    void sampleNoiseField(ParticleState p, float dt) {
        ParticleEmitterConfig config = emitter.config();
        if (!config.noise.isField()) {
            return;
        }
        config.noise.sampleField(p.basePos, emitter.noiseScroll(), p.noiseField);
        // the curves are read mid-step; age has already advanced by dt
        p.noiseVelocity.set(config.noise.fieldVelocity(p.tAt(-dt * 0.5f), p.mem, p.noiseField));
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
        if (config.forceOverLifetime.enable() && config.forceOverLifetime.mode() == ForceOverLifetime.Mode.ACCELERATION) {
            Vec3 force = config.forceOverLifetime.getForce(t, p.mem, stepOf(p, dt));
            switch (config.forceOverLifetime.space()) {
                case LOCAL -> force = emitterDirToSim(p, force);
                case WORLD -> force = worldToSim.transformDirection(force);
                case CUSTOM -> {
                    SceneNode custom = emitter.customNode(config.forceOverLifetime.customSpaceId());
                    force = worldToSim.transformDirection(custom != null
                            ? custom.localToWorld().transformDirection(force) : force);
                }
            }
            // getForce() is units/s² * 0.05, so * 0.05 * dt integrates dv = a * dt_sec in blocks per tick
            p.storedVelocity.add(force.mul(0.05f * dt));
        }
        // Unity gravity: the emitter's gravity modifier at the emitter's time, whatever the physics module does.
        // Legacy gravity (older effects) is the physics module's, per particle lifetime, and only while it is on
        float gravity;
        if (config.gravityMode == ParticleEmitterConfig.GravityMode.LEGACY) {
            gravity = config.physics.enable() ? config.physics.getGravity(t, p.mem) * 0.04f : 0f;
        } else {
            gravity = (float) config.gravityModifier.get(emitter.getEmitterT(), p.mem.of("gravity")) * (9.81f / 400f);
        }
        if (gravity != 0) {
            p.storedVelocity.add(worldToSim.transformDirection(new Vec3(0, -gravity * dt, 0)));
        }
        if (!config.physics.enable()) {
            return;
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
        return config.noise.isLegacy() ? new Vec3(config.noise.getPositionDelta(p.t(), p.mem)) : new Vec3();
    }
}
