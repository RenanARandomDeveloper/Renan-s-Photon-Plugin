package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;
import net.renan.photonplugin.viewer.neo.model.setting.motion.CollisionSetting;
import net.renan.photonplugin.viewer.neo.model.setting.motion.Physics;
import net.renan.photonplugin.viewer.neo.sim.MemRandom;
import net.renan.photonplugin.viewer.neo.sim.collision.*;

import java.util.function.LongConsumer;

final class ParticleCollision implements ContactSolver.Events, LongConsumer {
    private final ParticleEmitterSim emitter;
    private final ParticleMotion motion;
    private final CollisionQuery query = new CollisionQuery();
    private final ContactSolver.Body body = new ContactSolver.Body();
    private final ContactSolver.Params params = new ContactSolver.Params();
    private final Contact contact = new Contact();
    private final double[] vector = new double[3];
    private final long[] inside = new long[8];
    private int insideCount;
    private ParticleState particle;
    private CollisionScene scene;

    ParticleCollision(ParticleEmitterSim emitter, ParticleMotion motion) {
        this.emitter = emitter;
        this.motion = motion;
    }

    void step(ParticleState particle, CollisionScene scene, float dt) {
        this.particle = particle;
        this.scene = scene;
        try {
            solve(dt);
        } finally {
            this.particle = null;
            this.scene = null;
            contact.payload = null;
        }
    }

    // Builds the body and the particle's collision parameters (center, half extent from the current size, velocity,
    // bounce/damage curves evaluated at t), hands them to ContactSolver and returns the result to the particle:
    // displacement, stored velocity, bounce and impact counts, life loss, triggers, death or sticking. With no death or
    // sticking, it applies the normal forces with the contact.
    private void solve(float dt) {
        ParticleEmitterConfig config = emitter.config();
        Physics physics = config.physics;
        CollisionSetting setting = physics.collision();
        float t = particle.t();
        MemRandom mem = particle.mem;

        Vec3 center = motion.collisionCenter(particle);
        double extent = setting.shape() == CollisionSetting.Shape.POINT ? 0 : Math.max(0, setting.radiusScale()) * 0.5;
        Vec3 scale = emitter.simSpaceScale();
        body.cx = center.x;
        body.cy = center.y;
        body.cz = center.z;
        body.hx = Math.abs(particle.currentSize.x * scale.x) * extent;
        body.hy = Math.abs(particle.currentSize.y * scale.y) * extent;
        body.hz = Math.abs(particle.currentSize.z * scale.z) * extent;
        Vec3 velocity = motion.realVelocity(particle);
        body.vx = velocity.x;
        body.vy = velocity.y;
        body.vz = velocity.z;
        Vec3 stored = emitter.simDirToWorld(particle.storedVelocity);
        body.svx = stored.x;
        body.svy = stored.y;
        body.svz = stored.z;
        if (particle.stuckKind >= 0 && holdStuck()) {
            return;
        }
        body.previousAxes = particle.contactAxes;
        body.previousTarget = particle.contactTarget;
        body.bounces = particle.bounces;
        body.impacts = particle.impacts;
        body.insideTriggerCount = Math.min(particle.triggerCount, body.insideTriggers.length);
        if (body.insideTriggerCount > 0) {
            System.arraycopy(particle.triggers, 0, body.insideTriggers, 0, body.insideTriggerCount);
        }

        CollisionSetting.Response response = setting.response();
        CollisionSetting.Advanced advanced = setting.advanced();
        params.bounceChance = physics.getBounceChance(t, mem);
        params.bounceRate = physics.getBounceRate(t, mem);
        params.bounceSpread = physics.getBounceSpreadRate(t, mem);
        params.dampen = physics.getDampen(t, mem);
        params.lifetimeLoss = physics.getLifetimeLoss(t, mem);
        params.minKillSpeed = response.minKillSpeed();
        params.maxKillSpeed = response.maxKillSpeed();
        params.minImpactSpeed = setting.events().minImpactSpeed();
        params.gravityStep = 0.04 * physics.getGravity(t, mem) * dt;
        params.maxContacts = Math.max(1, advanced.maxContacts());
        params.maxBounces = response.maxBounces();
        params.killAfterImpacts = response.killAfterImpacts();
        params.stick = response.stick();
        params.removeOnContact = physics.removedWhenCollided();
        params.killOnTriggerEnter = setting.killOnTriggerEnter();
        params.depenetrate = advanced.depenetrate();
        params.maxDepenetration = advanced.maxDepenetration();

        ContactSolver.step(query, scene, body, params, dt, emitter.random(), this, contact, vector);

        if (body.moveX != 0 || body.moveY != 0 || body.moveZ != 0) {
            particle.basePos.add(emitter.worldDirToSim(new Vec3((float) body.moveX, (float) body.moveY,
                    (float) body.moveZ)));
        }
        particle.storedVelocity.set(emitter.worldDirToSim(new Vec3((float) body.svx, (float) body.svy,
                (float) body.svz)));
        particle.contactAxes = body.axes;
        particle.contactTarget = body.target;
        particle.bounces = body.bounces;
        particle.impacts = body.impacts;
        if (body.touched) {
            particle.collided = true;
        }
        if (body.lifetimeLost > 0 && particle.lifetime > 0) {
            particle.age += (float) (particle.lifetime * body.lifetimeLost);
        }
        if (scene.hasTriggers || particle.triggerCount > 0) {
            updateTriggers();
        }
        if (body.killed) {
            particle.removed = true;
            return;
        }
        if (body.stuck) {
            stick();
            return;
        }
        motion.applyForces(particle, dt, body.touched, body.contactNx, body.contactNy, body.contactNz,
                body.contactVx, body.contactVy, body.contactVz);
    }

    // Sticks the particle to a collider: stores its position in the collider's local space, the contact normal and the
    // size, to follow it later. Only valid for colliders.
    private void stick() {
        double x = body.cx + body.moveX, y = body.cy + body.moveY, z = body.cz + body.moveZ;
        if (body.stuckKind != Contact.COLLIDER) {
            return;
        }
        ColliderTarget collider = scene.collider(body.stuckKey);
        if (collider == null || !collider.toLocal(x, y, z, vector)) {
            return;
        }
        particle.stuckKind = body.stuckKind;
        particle.stuckKey = body.stuckKey;
        particle.stuckX = (float) vector[0];
        particle.stuckY = (float) vector[1];
        particle.stuckZ = (float) vector[2];
        particle.stuckNx = (float) body.contactNx;
        particle.stuckNy = (float) body.contactNy;
        particle.stuckNz = (float) body.contactNz;
        particle.stuckHx = (float) body.hx;
        particle.stuckHy = (float) body.hy;
        particle.stuckHz = (float) body.hz;
    }

    // Keeps the particle stuck: puts it back at the collider's position (which may have moved) and inherits its
    // velocity. If the collider is gone, it releases the particle and returns false.
    private boolean holdStuck() {
        ColliderTarget collider = particle.stuckKind == Contact.COLLIDER ? scene.collider(particle.stuckKey) : null;
        if (collider == null) {
            particle.stuckKind = -1;
            return false;
        }
        collider.toWorld(particle.stuckX, particle.stuckY, particle.stuckZ, vector);
        double x = vector[0], y = vector[1], z = vector[2];

        Vec3 local = emitter.worldToSimPosition(new Vec3((float) x, (float) y, (float) z)).sub(motion.collisionNoise(particle));
        particle.basePos.set(local);
        particle.storedVelocity.set(emitter.worldDirToSim(new Vec3((float) collider.mx, (float) collider.my,
                (float) collider.mz)));
        return true;
    }

    private boolean wanted() {
        return emitter.config().subEmitters.enable();
    }

    private void dispatch(CollisionEvent event, SubEmitterDef.Event subEvent) {
        emitter.subEmitters().trigger(particle, subEvent, event);
    }

    @Override
    public void impact(Contact contact, double speed) {
        boolean first = !particle.isFirstCollision;
        particle.isFirstCollision = true;
        if (!wanted()) {
            return;
        }
        CollisionEvent event = CollisionEvent.of(CollisionEvent.Type.IMPACT, contact, speed);
        dispatch(event, SubEmitterDef.Event.COLLISION);
        if (first) {
            dispatch(event, SubEmitterDef.Event.FIRST_COLLISION);
        }
    }

    @Override
    public void killed(Contact contact) {
        if (!wanted()) {
            return;
        }
        dispatch(CollisionEvent.of(CollisionEvent.Type.DEATH, contact, 0), SubEmitterDef.Event.DEATH);
    }

    @Override
    public void triggerEnter(Contact contact) {
        if (!wanted()) {
            return;
        }
        dispatch(CollisionEvent.of(CollisionEvent.Type.TRIGGER_ENTER, contact, 0), SubEmitterDef.Event.TRIGGER_ENTER);
    }

    @Override
    public void accept(long identity) {
        if (insideCount < inside.length) {
            inside[insideCount++] = identity;
        }
    }

    private void updateTriggers() {
        insideCount = 0;
        double x = body.cx + body.moveX, y = body.cy + body.moveY, z = body.cz + body.moveZ;
        if (scene.hasTriggers) {
            query.overlapTriggers(scene, x, y, z, body.hx, body.hy, body.hz, this);
        }
        if (!body.killed) {
            for (int i = 0; i < particle.triggerCount; i++) {
                if (!contains(particle.triggers[i])) {
                    report(CollisionEvent.Type.TRIGGER_EXIT, particle.triggers[i], x, y, z);
                }
            }
            for (int i = 0; i < body.crossedCount(); i++) {
                long identity = body.crossed(i);
                if (!contains(identity) && !wasInside(identity)) {
                    report(CollisionEvent.Type.TRIGGER_EXIT, identity, x, y, z);
                }
            }

            for (int i = 0; i < insideCount && !body.killed; i++) {
                long identity = inside[i];
                if (wasInside(identity) || body.excluded(identity)) {
                    continue;
                }
                report(CollisionEvent.Type.TRIGGER_ENTER, identity, x, y, z);
                if (params.killOnTriggerEnter) {
                    body.killed = true;
                    report(CollisionEvent.Type.DEATH, identity, x, y, z);
                }
            }
        }
        if (insideCount == 0) {
            particle.triggerCount = 0;
            return;
        }
        if (particle.triggers == null || particle.triggers.length < insideCount) {
            particle.triggers = new long[inside.length];
        }
        System.arraycopy(inside, 0, particle.triggers, 0, insideCount);
        particle.triggerCount = insideCount;
    }

    private boolean contains(long identity) {
        for (int i = 0; i < insideCount; i++) {
            if (inside[i] == identity) {
                return true;
            }
        }
        return false;
    }

    private boolean wasInside(long identity) {
        for (int i = 0; i < particle.triggerCount; i++) {
            if (particle.triggers[i] == identity) {
                return true;
            }
        }
        return false;
    }

    private void report(CollisionEvent.Type type, long identity, double x, double y, double z) {
        if (!wanted()) {
            return;
        }
        CollisionEvent event = new CollisionEvent(type, new Vec3((float) x, (float) y, (float) z), new Vec3(),
                (byte) (identity & 3), scene.targetOf(identity), identity >> 2, 0);
        dispatch(event, switch (type) {
            case TRIGGER_ENTER -> SubEmitterDef.Event.TRIGGER_ENTER;
            case TRIGGER_EXIT -> SubEmitterDef.Event.TRIGGER_EXIT;
            default -> SubEmitterDef.Event.DEATH;
        });
    }
}
