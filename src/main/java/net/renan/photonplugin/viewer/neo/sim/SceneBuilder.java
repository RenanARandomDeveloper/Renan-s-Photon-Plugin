package net.renan.photonplugin.viewer.neo.sim;

import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.object.*;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.trail.AraTrailSim;
import net.renan.photonplugin.viewer.neo.sim.trail.BeamSim;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.world.ColliderSim;
import net.renan.photonplugin.viewer.neo.sim.world.FogVolumeSim;
import net.renan.photonplugin.viewer.neo.sim.world.ForceFieldSim;
import net.renan.photonplugin.viewer.neo.sim.world.LightSim;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Function;

final class SceneBuilder {
    private SceneBuilder() {
    }

    // Makes the simulation of every object of the scene, in the order of the scene nodes. Most kinds also register a
    // rebuilder, which swaps in a fresh simulation (with a new seed) at the same index of its list, and an override
    // target, which takes the config values that timeline tracks animate by path.
    static void populate(FxSceneSimulation owner, FxScene scene, SceneObjects objects, Random random,
                         Function<ModelSource, ObjMesh> meshResolver) {
        List<SceneNode> objectNodes = objects.objectNodes;
        Map<SceneNode, ParticleEmitterSim> emitterByNode = objects.emitterByNode;
        Map<SceneNode, java.util.function.BiConsumer<String, Object>> overrideTargets = objects.overrideTargets;
        Map<SceneNode, Consumer<Long>> rebuilders = objects.rebuilders;
        List<ParticleEmitterSim> particleEmitters = objects.particleEmitters;
        List<BeamSim> beams = objects.beams;
        List<TrailEmitterSim> trails = objects.trails;
        List<ForceFieldSim> forceFields = objects.forceFields;
        List<AraTrailSim> araTrails = objects.araTrails;
        List<LightSim> lights = objects.lights;
        List<FogVolumeSim> fogs = objects.fogs;
        List<InstanceSim> instances = objects.instances;
        List<ColliderSim> colliders = objects.colliders;
        Map<SceneNode, InstanceSim> instanceByNode = objects.instanceByNode;

        for (int i = 0; i < scene.objects().size(); i++) {
            FxObject obj = scene.objects().get(i);
            SceneNode node = objectNodes.get(i);
            switch (obj.data()) {
                case ParticleEmitterConfig pec -> {
                    ParticleEmitterSim pe = new ParticleEmitterSim(pec, node, owner::node, meshResolver, random);
                    pe.setCollisionHost(owner);
                    particleEmitters.add(pe);
                    emitterByNode.put(node, pe);
                    int at = particleEmitters.size() - 1;
                    rebuilders.put(node, seed -> {
                        ParticleEmitterSim fresh = new ParticleEmitterSim(pec, node, owner::node, meshResolver, new Random(seed));
                        fresh.setSceneForceFields(forceFields, "");
                        fresh.setCollisionHost(owner);
                        particleEmitters.set(at, fresh);
                        emitterByNode.put(node, fresh);
                    });
                }
                case BeamConfig bc -> {
                    BeamSim beam = new BeamSim(bc, node.world(), random);
                    beam.setNode(node);
                    beams.add(beam);
                    overrideTargets.put(node, beam::setOverride);
                    int at = beams.size() - 1;
                    rebuilders.put(node, seed -> {
                        BeamSim fresh = new BeamSim(bc, node.world(), new Random(seed));
                        fresh.setNode(node);
                        beams.set(at, fresh);
                        overrideTargets.put(node, fresh::setOverride);
                    });
                }
                case TrailConfig tc -> {
                    TrailEmitterSim trail = new TrailEmitterSim(tc, node.world(), random);
                    trail.setNode(node);
                    trails.add(trail);
                    overrideTargets.put(node, trail::setOverride);
                    int at = trails.size() - 1;
                    rebuilders.put(node, seed -> {
                        TrailEmitterSim fresh = new TrailEmitterSim(tc, node.world(), new Random(seed));
                        fresh.setNode(node);
                        trails.set(at, fresh);
                        overrideTargets.put(node, fresh::setOverride);
                    });
                }
                case ForceFieldConfig ffc -> {
                    ForceFieldSim field = new ForceFieldSim(obj.id(), ffc, node.world(), node);
                    forceFields.add(field);
                    overrideTargets.put(node, field::setOverride);
                }
                case AraTrailConfig atc -> {
                    AraTrailSim araTrail = new AraTrailSim(atc, node, owner::node, random);
                    araTrails.add(araTrail);
                    overrideTargets.put(node, araTrail::setOverride);
                    int at = araTrails.size() - 1;
                    rebuilders.put(node, seed -> {
                        AraTrailSim fresh = new AraTrailSim(atc, node, owner::node, new Random(seed));
                        araTrails.set(at, fresh);
                        overrideTargets.put(node, fresh::setOverride);
                    });
                }
                case LightConfig lc -> {
                    LightSim light = new LightSim(lc, node, random);
                    lights.add(light);
                    overrideTargets.put(node, light::setOverride);
                    int at = lights.size() - 1;
                    rebuilders.put(node, seed -> {
                        LightSim fresh = new LightSim(lc, node, new Random(seed));
                        lights.set(at, fresh);
                        overrideTargets.put(node, fresh::setOverride);
                    });
                }
                case FogVolumeConfig fc -> {
                    FogVolumeSim fog = new FogVolumeSim(fc, node, random);
                    fogs.add(fog);
                    overrideTargets.put(node, fog::setOverride);
                    int at = fogs.size() - 1;
                    rebuilders.put(node, seed -> {
                        FogVolumeSim fresh = new FogVolumeSim(fc, node, new Random(seed));
                        fogs.set(at, fresh);
                        overrideTargets.put(node, fresh::setOverride);
                    });
                }
                case ColliderConfig cc -> {
                    ColliderSim collider = new ColliderSim(node.id, cc, node);
                    colliders.add(collider);
                    overrideTargets.put(node, collider::setOverride);
                    int at = colliders.size() - 1;
                    rebuilders.put(node, seed -> {
                        ColliderSim fresh = new ColliderSim(node.id, cc, node);
                        colliders.set(at, fresh);
                        overrideTargets.put(node, fresh::setOverride);
                    });
                }
                case FxObjectData.SortingGroup group -> objects.sortingGroups.put(node, group);
                case FxObjectData.CameraAnchor anchor -> objects.cameraAnchors.put(node, anchor);
                case FxObjectData.Instance fid -> {
                    InstanceSim instance = new InstanceSim(owner, node, fid.timeline());
                    instances.add(instance);
                    instanceByNode.put(node, instance);
                }
                default -> {
                }
            }
        }
        // Emitters read the force fields of the whole scene, so they are given once every object exists.
        for (ParticleEmitterSim pe : particleEmitters) {
            pe.setSceneForceFields(forceFields, "");
        }
    }
}
