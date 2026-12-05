package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.setting.SubEmitterDef;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.particle.SubEmitterSpawnRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Function;

// Effects that a scene's sub-emitters create as child instances. Creation is limited by nesting depth and by a total
// shared across the whole tree; children advance with their parent and are forgotten when they finish.
final class SubInstances {
    private static final int MAX_SUB_EMITTER_DEPTH = 4;
    private static final int MAX_TOTAL_SUB_INSTANCES = 400;

    private final List<FxSceneSimulation> children = new ArrayList<>();
    private final int depth;
    private final int[] globalSubInstanceCount;
    private final Function<ModelSource, ObjMesh> meshResolver;
    private final Function<String, FxScene> subEffectResolver;

    SubInstances(int depth, int[] globalSubInstanceCount, Function<ModelSource, ObjMesh> meshResolver,
                 Function<String, FxScene> subEffectResolver) {
        this.depth = depth;
        this.globalSubInstanceCount = globalSubInstanceCount;
        this.meshResolver = meshResolver;
        this.subEffectResolver = subEffectResolver;
    }

    boolean isEmpty() {
        return children.isEmpty();
    }

    void clear() {
        children.clear();
        if (depth == 0) {
            globalSubInstanceCount[0] = 0;
        }
    }

    void tick(float dt) {
        for (FxSceneSimulation child : children) {
            child.tickStep(dt);
        }
        int liveBefore = children.size();
        children.removeIf(FxSceneSimulation::isEverythingFinished);
        globalSubInstanceCount[0] -= liveBefore - children.size();
    }

    void spawnFrom(List<ParticleEmitterSim> emitters, Random random) {
        for (ParticleEmitterSim pe : emitters) {
            for (SubEmitterSpawnRequest request : pe.drainSubEmitterSpawns()) {
                trySpawnSubInstance(request, random);
            }
        }
    }

    private void trySpawnSubInstance(SubEmitterSpawnRequest request, Random random) {
        if (depth >= MAX_SUB_EMITTER_DEPTH || globalSubInstanceCount[0] >= MAX_TOTAL_SUB_INSTANCES) {
            return;
        }
        FxScene childScene = subEffectResolver.apply(request.fxId());
        if (childScene == null) {
            return;
        }
        globalSubInstanceCount[0]++;
        FxSceneSimulation child = new FxSceneSimulation(childScene, random.nextLong(), meshResolver, subEffectResolver,
                false, request.worldPosition(), request.rootRotation(), depth + 1, globalSubInstanceCount);
        SubEmitterDef def = request.def();
        for (ParticleEmitterSim childEmitter : child.particleEmitters()) {
            if (def.inheritLifetime()) {
                childEmitter.setEmitterAge(request.fatherAge());
            }
            if (def.inheritDuration()) {
                childEmitter.setOverride("duration", Math.round(request.fatherLifetime()));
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
    }

    <T> List<T> withDescendants(List<T> own, Function<FxSceneSimulation, List<T>> of) {
        for (FxSceneSimulation child : children) {
            own.addAll(of.apply(child));
        }
        return own;
    }
}
