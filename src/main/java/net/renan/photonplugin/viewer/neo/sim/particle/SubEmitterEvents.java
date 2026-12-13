package net.renan.photonplugin.viewer.neo.sim.particle;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.object.ParticleEmitterConfig;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;
import net.renan.photonplugin.viewer.neo.model.setting.motion.CollisionSetting;
import net.renan.photonplugin.viewer.neo.sim.FxSceneSimulation;
import net.renan.photonplugin.viewer.neo.sim.collision.CollisionEvent;
import net.renan.photonplugin.viewer.neo.sim.collision.Contact;
import net.renan.photonplugin.viewer.neo.sim.collision.ContactMemory;

import java.util.*;

// Decides when the sub-emitters of a particle spawn: on events (birth, death, contacts, triggers) and every few ticks.
// Spawns are queued and settled once per tick, in the order the particles asked, with duplicate contact reports
// removed; the host takes them with drain().
final class SubEmitterEvents {
    private final ParticleEmitterSim emitter;
    private final List<Deferred> deferredSubEmitterSpawns = new ArrayList<>();
    private final List<SubEmitterSpawnRequest> pendingSubEmitterSpawns = new ArrayList<>();
    private final ContactMemory reportedTargets = new ContactMemory();
    private final Map<CollisionEvent, Boolean> dedupeVerdicts = new IdentityHashMap<>();

    SubEmitterEvents(ParticleEmitterSim emitter) {
        this.emitter = emitter;
    }

    private static boolean accepts(SubEmitterDef def, CollisionEvent contact) {
        SubEmitterDef.Surface surface = def.surface() == null ? SubEmitterDef.Surface.ANY : def.surface();
        if (surface == SubEmitterDef.Surface.ANY || def.event() == null || !def.event().fromContact()) {
            return true;
        }
        if (contact == null) {
            // a trigger reports volumes, not contacts, so there is no surface to filter
            return def.event().isTrigger();
        }
        byte kind = switch (surface) {
            case BLOCKS -> Contact.BLOCK;
            case FLUIDS -> Contact.FLUID;
            case ENTITIES -> Contact.ENTITY;
            default -> Contact.COLLIDER;
        };
        return contact.kind() == kind;
    }

    List<SubEmitterSpawnRequest> drain() {
        if (pendingSubEmitterSpawns.isEmpty()) {
            return List.of();
        }
        List<SubEmitterSpawnRequest> drained = new ArrayList<>(pendingSubEmitterSpawns);
        pendingSubEmitterSpawns.clear();
        return drained;
    }

    void trigger(ParticleState p, SubEmitterDef.Event event) {
        trigger(p, event, null);
    }

    void trigger(ParticleState p, SubEmitterDef.Event event, CollisionEvent contact) {
        ParticleEmitterConfig config = emitter.config();
        if (!config.subEmitters.enable()) {
            return;
        }
        for (SubEmitterDef def : config.subEmitters.emitters()) {
            if (def.event() == event && accepts(def, contact)) {
                trySpawnSubEmitter(p, def, contact);
            }
        }
    }

    // TICK sub-emitters fire when the particle's age crosses a whole tick, every tickInterval ticks.
    void tick(ParticleState p, float dt) {
        ParticleEmitterConfig config = emitter.config();
        if (!config.subEmitters.enable()) {
            return;
        }
        int newTick = (int) Math.floor(p.age);
        if (newTick <= (int) Math.floor(p.age - dt)) {
            return;
        }
        for (SubEmitterDef def : config.subEmitters.emitters()) {
            if (def.event() == SubEmitterDef.Event.TICK && newTick % def.tickInterval() == 0) {
                trySpawnSubEmitter(p, def, null);
            }
        }
    }

    private void trySpawnSubEmitter(ParticleState p, SubEmitterDef def, CollisionEvent contact) {
        Random random = emitter.random();
        if (!def.hasTarget()) {
            return;
        }
        float probability = (float) def.emitProbability().get(p.t(), p.mem.of("sub_emitter_probability"));
        boolean spawns = random.nextFloat() < probability;
        boolean dedupes = contact != null && dedupes(contact);
        if (!spawns && !dedupes) {
            return;
        }
        SubEmitterSpawnRequest request = null;
        if (spawns) {
            Vec3 at = contact != null && def.spawnAtContact() ? contact.position() : p.position.copy();
            Quat rotation = null;
            if (contact != null && def.alignToNormal()) {
                Vec3 normal = contact.normal();
                if (normal.lengthSquared() > 0.5f) {
                    rotation = Quat.rotationTo(new Vec3(0, 1, 0), normal);
                }
            }
            Vec3 velocity = p.velocity.copy();
            if (rotation == null && def.alignToVelocity() && Float.isFinite(velocity.lengthSquared()) && velocity.lengthSquared() > 1e-10f) {
                rotation = Quat.rotationTo(new Vec3(0, 1, 0), new Vec3(velocity).normalize());
            }
            // a Birth sub-emitter with Follow Parent stays attached to the live particle
            ParticleState follow = def.event() == SubEmitterDef.Event.BIRTH && def.followParent() && !p.removed ? p : null;
            request = new SubEmitterSpawnRequest(def.resolverKey(), at, def, p.age, p.lifetime, p.currentColor,
                    p.currentSize.copy(), p.currentRotationRad.copy(), rotation, velocity,
                    p.lifetime > 0 ? Math.max(0f, p.lifetime - p.age) : -1f, follow);
        }
        deferredSubEmitterSpawns.add(new Deferred(p.nextSpawnOrder(), p, contact, dedupes, request));
    }

    // A particle that was removed in the meantime spawns at its own last position, unless the sub-emitter spawns at the
    // contact point.
    void settle() {
        if (deferredSubEmitterSpawns.isEmpty()) {
            dedupeVerdicts.clear();
            return;
        }
        List<Deferred> batch = new ArrayList<>(deferredSubEmitterSpawns);
        deferredSubEmitterSpawns.clear();
        batch.sort(Comparator.comparingLong(Deferred::order));
        for (Deferred deferred : batch) {
            if (deferred.dedupes() && !passesDedupe(deferred.father(), deferred.contact())) {
                continue;
            }
            SubEmitterSpawnRequest request = deferred.request();
            if (request == null) {
                continue;
            }
            if (deferred.father().removed && !(deferred.contact() != null && request.def().spawnAtContact())) {
                request = request.withPosition(deferred.father().position.copy());
            }
            pendingSubEmitterSpawns.add(request);
        }
        dedupeVerdicts.clear();
    }

    private boolean dedupes(CollisionEvent event) {
        ParticleEmitterConfig config = emitter.config();
        return config.physics.collision().events().dedupe() != CollisionSetting.Dedupe.OFF
                && (event.type() == CollisionEvent.Type.IMPACT || event.type() == CollisionEvent.Type.DEATH);
    }

    private boolean passesDedupe(ParticleState father, CollisionEvent event) {
        ParticleEmitterConfig config = emitter.config();
        FxSceneSimulation collisionHost = emitter.collisionHost();
        if (!dedupes(event)) {
            return true;
        }
        CollisionSetting.Events events = config.physics.collision().events();
        Boolean verdict = dedupeVerdicts.get(event);
        if (verdict != null) {
            return verdict;
        }
        ContactMemory memory = switch (events.dedupe()) {
            case PER_PARTICLE -> father.reportedTargets();
            case PER_GROUP -> groupMemory(events.group());
            default -> reportedTargets;
        };
        long key = event.identity() << 1 | (event.type() == CollisionEvent.Type.DEATH ? 1 : 0);
        boolean passes = memory.tryReport(key, collisionHost == null ? 0 : collisionHost.effectTick(),
                events.cooldown());
        dedupeVerdicts.put(event, passes);
        return passes;
    }

    private ContactMemory groupMemory(String group) {
        FxSceneSimulation collisionHost = emitter.collisionHost();
        if (group == null || group.isBlank() || collisionHost == null) {
            return reportedTargets;
        }
        return collisionHost.groupMemory(group);
    }

    private record Deferred(long order, ParticleState father, CollisionEvent contact, boolean dedupes,
                            SubEmitterSpawnRequest request) {
    }
}
