package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;
import net.renan.photonplugin.viewer.neo.sim.particle.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Function;

// Effects that a scene's sub-emitters create as child instances: another effect, or a copy of a template subtree of
// this effect (hierarchy sub-emitters). Creation is limited by nesting depth and by a total shared across the whole
// tree; children advance with their parent and are forgotten when they finish.
final class SubInstances {
    private static final int MAX_SUB_EMITTER_DEPTH = 16;
    private static final int MAX_TOTAL_SUB_INSTANCES = 400;

    private final List<FxSceneSimulation> children = new ArrayList<>();
    // Birth sub-emitters with Follow Parent: the child and the particle it stays attached to
    private final List<Follow> follows = new ArrayList<>();
    // The children a particle emitter started, while it is still going: they end with it instead of outliving it
    private final List<Spawned> spawned = new ArrayList<>();
    private final int depth;
    private final SubInstanceBudget budget;
    private final Function<ModelSource, ObjMesh> meshResolver;
    private final Function<String, FxScene> subEffectResolver;
    private final FxScene hostScene;

    SubInstances(int depth, SubInstanceBudget budget, Function<ModelSource, ObjMesh> meshResolver,
                 Function<String, FxScene> subEffectResolver, FxScene hostScene) {
        this.depth = depth;
        this.budget = budget;
        this.meshResolver = meshResolver;
        this.subEffectResolver = subEffectResolver;
        this.hostScene = hostScene;
    }

    boolean isEmpty() {
        return children.isEmpty();
    }

    void clear() {
        children.clear();
        follows.clear();
        spawned.clear();
        if (depth == 0) {
            budget.reset();
        }
    }

    void tick(float dt) {
        updateFollows();
        releaseFromEndedHosts();
        for (FxSceneSimulation child : children) {
            child.tickStep(dt);
        }
        int liveBefore = children.size();
        // A child that finished gives its place back to the shared budget.
        children.removeIf(FxSceneSimulation::isEverythingFinished);
        budget.count -= liveBefore - children.size();
        follows.removeIf(follow -> !children.contains(follow.child));
        spawned.removeIf(entry -> !children.contains(entry.child));
    }

    // Photon 2.2.13: when the emitter that started a sub-effect ends, a sub-effect that loops (so would never finish) winds
    // down with it; one that is not looping plays out.
    private void releaseFromEndedHosts() {
        spawned.removeIf(entry -> {
            if (!entry.host.hasEnded()) {
                return false;
            }
            if (entry.child.loopsForever()) {
                entry.child.windDown();
            }
            return true;
        });
    }

    // A followed child tracks its particle; when the particle is gone the child winds down where it is
    private void updateFollows() {
        for (int i = follows.size() - 1; i >= 0; i--) {
            Follow follow = follows.get(i);
            ParticleState parent = follow.parent;
            if (parent.removed) {
                follow.child.windDown();
                follows.remove(i);
                continue;
            }
            Quat rotation = null;
            if (follow.def.alignToVelocity() && Float.isFinite(parent.velocity.lengthSquared())
                    && parent.velocity.lengthSquared() > 1e-10f) {
                rotation = Quat.rotationTo(new Vec3(0, 1, 0), new Vec3(parent.velocity).normalize());
            }
            follow.child.moveRoot(parent.position, rotation);
            if (follow.def.particleInherit()) {
                SubEmitterInheritance inherit = SubEmitterInheritance.from(follow.def, parent.currentColor,
                        parent.currentSize, parent.currentRotationRad,
                        parent.lifetime > 0 ? Math.max(0f, parent.lifetime - parent.age) : -1f);
                for (ParticleEmitterSim childEmitter : follow.child.particleEmitters()) {
                    childEmitter.setSubEmitterInheritance(inherit);
                }
            }
        }
    }

    void spawnFrom(List<ParticleEmitterSim> emitters, Random random) {
        for (ParticleEmitterSim pe : emitters) {
            for (SubEmitterSpawnRequest request : pe.drainSubEmitterSpawns()) {
                trySpawnSubInstance(request, pe, random);
            }
        }
    }

    private void trySpawnSubInstance(SubEmitterSpawnRequest request, ParticleEmitterSim host, Random random) {
        if (depth >= MAX_SUB_EMITTER_DEPTH || budget.count >= MAX_TOTAL_SUB_INSTANCES) {
            return;
        }
        SubEmitterDef def = request.def();
        FxScene childScene;
        FxScene playScene;
        // childHost is the effect whose templates the new instance can copy from.
        FxScene childHost;
        if (def.isHierarchy()) {
            // a copy of a template of the effect this sub-emitter belongs to; it plays as it is
            childScene = HierarchyTemplates.subtree(hostScene, def.hierarchyTargetId());
            playScene = childScene;
            childHost = hostScene;
        } else {
            childScene = subEffectResolver.apply(request.fxId());
            playScene = childScene == null ? null : HierarchyTemplates.hide(childScene);
            childHost = childScene;
        }
        if (childScene == null) {
            return;
        }
        budget.count++;
        FxSceneSimulation child = new FxSceneSimulation(playScene, random.nextLong(), meshResolver, subEffectResolver,
                false, request.worldPosition(), request.rootRotation(), depth + 1, budget, childHost);
        SubEmitterInheritance inherit = def.particleInherit()
                ? SubEmitterInheritance.from(def, request.fatherColor(), request.fatherSize(),
                request.fatherRotationRad(), request.fatherRemaining()) : null;
        for (ParticleEmitterSim childEmitter : child.particleEmitters()) {
            if (def.inheritDuration() && request.fatherLifetime() > 0f) {
                childEmitter.setOverride("duration", Math.max(1, Math.round(request.fatherLifetime())));
            }
            if (def.isHierarchy() && def.shareMaxParticles()) {
                // the copies of one template emitter share its Max Particles
                SharedParticlePool pool = budget.pools.computeIfAbsent(
                        System.identityHashCode(hostScene) + ":" + childEmitter.node().id,
                        key -> new SharedParticlePool(childEmitter.config().maxParticles));
                pool.join(childEmitter);
                childEmitter.setSharedPool(pool);
            }
            if (def.particleInherit()) {
                childEmitter.setSubEmitterInheritance(inherit);
                continue;
            }
            // Emitter mode: the sub-emitter itself takes what it inherits
            if (def.inheritLifetime()) {
                childEmitter.setEmitterAge(request.fatherAge());
            }
            if (def.inheritColor()) {
                childEmitter.setColorTint(request.fatherColor());
            }
            SceneNode childNode = childEmitter.node();
            if (def.inheritSize()) {
                Vec3 s = childNode.local().scale();
                childNode.setLocalScale(s.x * request.fatherSize().x, s.y * request.fatherSize().y,
                        s.z * request.fatherSize().z);
            }
            if (def.inheritRotation()) {
                Vec3 fatherRotation = request.fatherRotationRad();

                childNode.setLocalRotation(Quat.rotationXYZ(fatherRotation.x, fatherRotation.y, fatherRotation.z));
            }
        }
        child.refreshRoot();
        children.add(child);
        if (!host.hasEnded()) {
            spawned.add(new Spawned(child, host));
        } else if (child.loopsForever()) {
            // started by an emitter that is over already (a particle of it dying): it would never end on its own
            child.windDown();
        }
        if (request.follow() != null && !request.follow().removed) {
            follows.add(new Follow(child, request.follow(), def));
        }
    }

    <T> List<T> withDescendants(List<T> own, Function<FxSceneSimulation, List<T>> of) {
        for (FxSceneSimulation child : children) {
            own.addAll(of.apply(child));
        }
        return own;
    }

    private record Follow(FxSceneSimulation child, ParticleState parent, SubEmitterDef def) {
    }

    private record Spawned(FxSceneSimulation child, ParticleEmitterSim host) {
    }
}
