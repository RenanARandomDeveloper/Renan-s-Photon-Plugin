package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.math.ColorMath;
import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.model.*;
import net.renan.photonplugin.viewer.common.render.PreviewCamera;
import net.renan.photonplugin.viewer.common.render.RenderItem;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.object.AraTrailConfig;
import net.renan.photonplugin.viewer.neo.model.object.ColliderConfig;
import net.renan.photonplugin.viewer.neo.model.object.FogVolumeConfig;
import net.renan.photonplugin.viewer.neo.model.object.LightConfig;
import net.renan.photonplugin.viewer.neo.model.scene.MaterialLayer;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.FacingMode;
import net.renan.photonplugin.viewer.neo.model.setting.ParticleRendererSetting.RenderMode;
import net.renan.photonplugin.viewer.neo.model.skin.AnimationClip;
import net.renan.photonplugin.viewer.neo.model.skin.SkinDeformer;
import net.renan.photonplugin.viewer.neo.model.skin.SkinnedModel;
import net.renan.photonplugin.viewer.neo.sim.FxSceneSimulation;
import net.renan.photonplugin.viewer.neo.sim.SceneNode;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.particle.ParticleState;
import net.renan.photonplugin.viewer.neo.sim.trail.AraTrailSim;
import net.renan.photonplugin.viewer.neo.sim.trail.BeamSim;
import net.renan.photonplugin.viewer.neo.sim.trail.TrailEmitterSim;
import net.renan.photonplugin.viewer.neo.sim.world.ColliderSim;
import net.renan.photonplugin.viewer.neo.sim.world.FogVolumeSim;
import net.renan.photonplugin.viewer.neo.sim.world.LightSim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class NeoItemGatherer {
    private final MeshCache meshes;

    public NeoItemGatherer(MeshCache meshes) {
        this.meshes = meshes;
    }

    private static Vec3 toWorld(Vec3 meshLocalPos, Pose pose, Vec3 pivot, Quat rotation, Vec3 scale) {
        Vec3 local = new Vec3(meshLocalPos).add(pivot).mul(scale);
        return rotation.rotate(local).add(pose.position());
    }

    // Per-particle animation phase (0 to 1). By life: t * speed (a backwards animation that doesn't repeat starts from
    // 1). By the scene clock: position in the clip plus a per-particle random offset ("anim-phase"). Without repeat the
    // phase is clamped to 0..1; with repeat, only the fractional part.
    private static float vatPhase(ModelSource.AnimatedGltf ref, AnimationClip clip, ParticleState p, float t,
                                  float sharedClockSeconds) {
        boolean clamp = !ref.loop();
        float raw;
        if (ref.phaseSource() == ModelSource.AnimatedGltf.PhaseSource.LIFETIME) {
            float rate = Float.isFinite(ref.speed()) ? ref.speed() : 0f;
            float base = clamp && rate < 0f ? 1f : 0f;
            raw = base + t * rate;
        } else {
            float duration = clip.duration();
            float seconds = sharedClockSeconds * ref.speed();
            float base = 0f;
            if (duration > 0f && Float.isFinite(seconds)) {
                float clipTime;
                if (ref.loop()) {
                    float wrapped = seconds % duration;
                    clipTime = wrapped < 0f ? wrapped + duration : wrapped;
                } else {
                    clipTime = Math.max(0f, Math.min(seconds, duration));
                }
                base = clipTime / duration;
            }
            raw = base + (float) p.mem.get("anim-phase");
        }
        if (!Float.isFinite(raw)) {
            return 0f;
        }
        return clamp ? Math.max(0f, Math.min(1f, raw)) : raw - (float) Math.floor(raw);
    }

    // Time in the clip, in seconds: from the particle's phase when there is a per-particle phase; otherwise from the
    // scene clock, wrapping around the clip if it repeats or clamping between 0 and the duration.
    private static float animationTime(ModelSource.AnimatedGltf ref, AnimationClip clip, ParticleState p, float t,
                                       float sharedClockSeconds) {
        float duration = clip.duration();
        if (duration <= 0f) {
            return 0f;
        }
        if (ref.perParticlePhase()) {
            return vatPhase(ref, clip, p, t, sharedClockSeconds) * duration;
        }
        float raw = sharedClockSeconds * ref.speed();
        if (ref.loop()) {
            float wrapped = raw % duration;
            return wrapped < 0 ? wrapped + duration : wrapped;
        }
        return Math.max(0f, Math.min(duration, raw));
    }

    private static int gizmoChannel(float v) {
        return Math.max(60, Math.min(255, Math.round(v * 255f)));
    }

    // Photon's model shader: UV0 = mix(frame.xy, frame.zw, uv) when the sheet drives it
    private static float remapU(UvRect frame, float u) {
        return frame == null ? u : frame.u0() + u * (frame.u1() - frame.u0());
    }

    private static float remapV(UvRect frame, float v) {
        return frame == null ? v : frame.v0() + v * (frame.v1() - frame.v0());
    }

    // The camera's orientation as Minecraft's Camera.rotation(): +X right, +Y up, -Z forward
    static Quat cameraRotation(PreviewCamera camera) {
        return Quat.fromBasis(camera.right(), camera.up(), camera.forward().mul(-1f));
    }

    // The settings an object's items carry: its sorting groups, and, for sort-by-distance, its own identity and place
    private static RenderSettings sortContext(FxSceneSimulation sim, RenderSettings settings, SceneNode node, Object owner,
                                              Map<SceneNode, SortGroup> cache) {
        if (node == null) {
            return settings;
        }
        List<SortGroup> groups = sim.sortGroupsOf(node, cache);
        if (groups.isEmpty() && !settings.sortByDistance()) {
            return settings;
        }
        return settings.withContext(groups, node.world().position().copy(), owner);
    }

    // What the particles of one block are drawn in order of, farthest key first: the distance to the camera for the
    // distance modes, the depth along the view for the depth modes (Photon's ParticleSorter, the reverse modes negated),
    // and the age for the age modes
    private static float sortKey(RenderSettings.VertexSorting mode, Vec3 at, Vec3 camPos, PreviewCamera camera,
                                 ParticleState p) {
        float key = switch (mode) {
            case DISTANCE_REVERSE -> -new Vec3(at).sub(camPos).length();
            case DEPTH -> camera.depthOf(at);
            case DEPTH_REVERSE -> -camera.depthOf(at);
            case OLDEST_IN_FRONT -> -p.age;
            case YOUNGEST_IN_FRONT -> p.age;
            default -> new Vec3(at).sub(camPos).length();
        };
        return Float.isFinite(key) ? key : 0f;
    }

    // Gathers everything the scene draws this frame into render items: particles (as a mesh when the mode is MODEL and
    // it exists, otherwise one item per material layer), beams and other objects. The depth stored in each item
    // (distance to the camera) is used by the renderer for ordering.
    public List<RenderItem> gather(FxSceneSimulation sim, PreviewCamera camera) {
        return gather(sim, camera, sim.partial());
    }

    // Same, drawing the particles at the given fraction between their last two ticks (1 = the latest tick, used by the
    // ground probe, which has no frame to interpolate).
    public List<RenderItem> gather(FxSceneSimulation sim, PreviewCamera camera, float partial) {
        List<RenderItem> items = new ArrayList<>();
        Vec3 camPos = camera.position();
        // Camera Anchor objects ride the camera: move them before anything is placed in the frame
        sim.syncCameraAnchors(camPos, cameraRotation(camera));
        Map<SceneNode, SortGroup> sortGroups = new HashMap<>();

        for (ParticleEmitterSim pe : sim.allParticleEmittersIncludingSubInstances()) {
            if (!pe.isVisible()) {
                continue;
            }
            var renderer = pe.config().renderer;
            if (renderer.materials().isEmpty() || renderer.renderMode() == RenderMode.NONE) {
                continue;
            }
            RenderSettings settings = sortContext(sim, renderer.renderSettings(), pe.node(), pe, sortGroups);
            RenderSettings.VertexSorting mode = settings.vertexSorting();
            List<ParticleState> particles = pe.particles();
            // oldest-in-front breaks ties by newest serial first, which is the reverse of arrival order
            boolean reversed = mode == RenderSettings.VertexSorting.OLDEST_IN_FRONT;
            for (int index = 0; index < particles.size(); index++) {
                ParticleState p = particles.get(reversed ? particles.size() - 1 - index : index);
                if (p.delay > 0) {
                    continue;
                }
                Pose pose = Pose.of(pe, p, partial);
                boolean drewAsMesh = renderer.renderMode() == RenderMode.MODEL
                        && addMeshTriangles(items, p, pose, renderer, settings, renderer.materials().get(0), camera, pe,
                        partial, sim.playbackTime() / 20f);
                if (!drewAsMesh) {
                    UvRect uv = pe.uvAt(p, partial);
                    int[] light = pe.lightAt(p, partial);
                    float depth = sortKey(mode, pose.position(), camPos, camera, p);
                    for (MaterialLayer layer : renderer.materials()) {
                        items.add(new NeoParticleItem(pose.position().copy(), p.velocity.copy(), pose.size().copy(),
                                pose.rotationRad().copy(), pose.color(), light[0], light[1], uv,
                                layer.material(), layer.blendMode(), renderer.renderMode(), renderer.facingMode(),
                                renderer.velocityScale(), renderer.lengthScale(), renderer.facingDirection(),
                                pe.simSpaceScale(), pe.simSpaceRotation(), layer.cull(), settings, depth,
                                pe.outerRotationOverLifetime(p, partial), renderer.pivot(), renderer.maxParticleSize(),
                                renderer.freeformStretching(), renderer.rotateWithStretchDirection(),
                                renderer.legacyStretch(), pe.node().world().rotation(),
                                renderer.cameraVelocityScale()));
                    }
                }
            }
        }

        for (BeamSim beam : sim.allBeamsIncludingSubInstances()) {
            if (beam.config().materials.isEmpty() || !beam.isVisible()) {
                continue;
            }
            RenderSettings beamSettings = sortContext(sim, beam.config().renderSettings, beam.node(), beam, sortGroups);
            Vec3 from = beam.from();
            Vec3 to = beam.to();
            float depth = (new Vec3(from).add(to).mul(0.5f)).sub(camPos).length();
            int color = beam.color(partial);
            float width = beam.width(partial) * 2f;
            UvRect uv = beam.uv(partial);
            int[] light = beam.light(partial);
            for (MaterialLayer layer : beam.config().materials) {
                items.add(new RenderItem.RibbonSegmentItem(from, to, width, width, color, color, light[0], light[1],
                        layer.material(), layer.blendMode(), uv, beamSettings, null, null, depth));
            }
        }

        for (TrailEmitterSim trail : sim.allTrailsIncludingSubInstances()) {
            if (trail.config().materials.isEmpty() || !trail.isVisible()) {
                continue;
            }
            RenderSettings trailSettings = sortContext(sim, trail.config().renderSettings, trail.node(), trail, sortGroups);
            int[] light = trail.light(partial);
            for (TrailEmitterSim.Segment seg : trail.buildSegments(camPos, partial)) {
                float depth = new Vec3(seg.a()).add(seg.b()).mul(0.5f).sub(camPos).length();
                for (MaterialLayer layer : trail.config().materials) {
                    items.add(new RenderItem.RibbonSegmentItem(seg.a(), seg.b(), seg.widthA(), seg.widthB(),
                            seg.colorA(), seg.colorB(), light[0], light[1], layer.material(), layer.blendMode(), seg.uv(),
                            trailSettings, seg.sideA(), seg.sideB(), depth, seg.cut()));
                }
            }
        }

        for (AraTrailSim araTrail : sim.allAraTrailsIncludingSubInstances()) {
            if (araTrail.config().materials.isEmpty() || !araTrail.isVisible()) {
                continue;
            }
            RenderSettings araSettings = sortContext(sim, araTrail.config().renderSettings, araTrail.node(), araTrail,
                    sortGroups);
            for (List<AraTrailSim.RenderVertex> span : araTrail.buildRenderSpans(camPos, partial)) {
                for (int i = 0; i < span.size() - 1; i++) {
                    AraTrailSim.RenderVertex v0 = span.get(i);
                    AraTrailSim.RenderVertex v1 = span.get(i + 1);
                    float depth = new Vec3(v0.position()).add(v1.position()).mul(0.5f).sub(camPos).length();

                    boolean newerOnTop = araTrail.config().sorting == AraTrailConfig.Sorting.NEWER_ON_TOP;
                    float vA = newerOnTop ? araTrail.config().uvWidthFactor : 0f;
                    float vB = newerOnTop ? 0f : araTrail.config().uvWidthFactor;
                    UvRect uv = new UvRect(v0.u(), vA, v1.u(), vB);
                    boolean whole = v0.plus() == 1f && v0.minus() == 1f && v1.plus() == 1f && v1.minus() == 1f;
                    RenderItem.RibbonCut cut = whole ? null : new RenderItem.RibbonCut(v0.plus(), v0.minus(), v1.plus(),
                            v1.minus(), !araTrail.config().squashTextureInTurns);
                    for (MaterialLayer layer : araTrail.config().materials) {
                        items.add(new RenderItem.RibbonSegmentItem(v0.position(), v1.position(),
                                v0.thickness() * 2f, v1.thickness() * 2f, v0.color(), v1.color(), 15, 15, layer.material(),
                                layer.blendMode(), uv, araSettings, v0.bitangent(),
                                v1.bitangent(), depth, cut));
                    }
                }
            }
        }

        for (var field : sim.allForceFieldsIncludingSubInstances()) {
            if (!field.isVisible()) {
                continue;
            }
            float depth = new Vec3(field.transform().position()).sub(camPos).length();
            items.add(new NeoForceFieldItem(field.transform().position().copy(), field.config().endRange(), depth));
        }
        for (LightSim light : sim.allLightsIncludingSubInstances()) {
            if (!light.isShowing()) {
                continue;
            }
            var cfg = light.config();
            float[] rgba = new float[4];
            cfg.color.sampleRgba(0, () -> 0.5, rgba);
            int rgb = ColorMath.pack(255, gizmoChannel(rgba[0]), gizmoChannel(rgba[1]), gizmoChannel(rgba[2]));
            Vec3 position = light.node().localToWorld().transformPosition(new Vec3());
            Vec3 axis = light.node().localToWorld().transformDirection(new Vec3(0, -1, 0));
            float range = (float) cfg.range.get(0, () -> 0.5);
            items.add(new NeoLightGizmoItem(position, axis, Math.max(0.05f, range),
                    cfg.type == LightConfig.Type.SPOT, cfg.outerAngle, rgb & 0xFFFFFF,
                    new Vec3(position).sub(camPos).length()));
        }
        for (FogVolumeSim fog : sim.allFogVolumesIncludingSubInstances()) {
            if (!fog.isShowing()) {
                continue;
            }
            Vec3 center = fog.node().localToWorld().transformPosition(new Vec3());
            items.add(new NeoFogGizmoItem(fog.node().localToWorld(), fog.config().shape == FogVolumeConfig.Shape.SPHERE,
                    0x9fd8ff, new Vec3(center).sub(camPos).length()));
        }
        for (ColliderSim collider : sim.allCollidersIncludingSubInstances()) {
            if (!collider.isShowing()) {
                continue;
            }
            ColliderConfig cfg = collider.config();
            Vec3 center = collider.node().localToWorld().transformPosition(new Vec3());
            items.add(new NeoColliderGizmoItem(collider.node().localToWorld(), cfg.shape(), cfg.size(), cfg.radius(),
                    cfg.height(), cfg.direction(), cfg.trigger(), new Vec3(center).sub(camPos).length()));
        }
        return items;
    }

    private boolean addMeshTriangles(List<RenderItem> items, ParticleState p, Pose pose,
                                     ParticleRendererSetting renderer, RenderSettings settings, MaterialLayer layer,
                                     PreviewCamera camera,
                                     ParticleEmitterSim pe, float partial, float sharedClockSeconds) {
        Vec3 camPos = camera.position();
        ModelSource source = renderer.modelSource();
        if (source instanceof ModelSource.Unsupported) {
            return false;
        }
        List<ObjMesh.Triangle> triangles;
        if (source instanceof ModelSource.AnimatedGltf animRef) {
            SkinnedModel model = meshes.skinnedModels().get(animRef);
            if (!model.isAnimated()) {
                ObjMesh bindPose = meshes.get(source);
                if (bindPose.isEmpty()) {
                    return false;
                }
                triangles = bindPose.triangles();
            } else {
                AnimationClip clip = animRef.animation() == null || animRef.animation().isBlank()
                        ? model.clipAt(0) : model.clip(animRef.animation());
                if (clip == null) {
                    clip = model.clipAt(0);
                }
                if (animRef.perParticlePhase()) {
                    triangles = meshes.skinnedModels().baked(model, clip, animRef.frames())
                            .pose(vatPhase(animRef, clip, p, pose.t(), sharedClockSeconds), animRef.interpolate());
                } else {
                    float time = animationTime(animRef, clip, p, pose.t(), sharedClockSeconds);
                    SkinDeformer deformer = new SkinDeformer(model.skeleton());
                    deformer.pose(clip, time);
                    triangles = deformer.deform(model.triangles());
                }
            }
        } else {
            ObjMesh mesh = meshes.get(source);
            if (mesh.isEmpty()) {
                return false;
            }
            triangles = mesh.triangles();
        }
        Vec3 pivot = renderer.modelPivot();

        Quat outer = renderer.facingMode() == FacingMode.DEFAULT
                ? pe.simSpaceRotation().copy()
                : NeoFacing.facingQuat(camera, pose.position(), p.velocity, renderer.facingMode(), renderer.facingDirection(), pe.simSpaceRotation());
        Quat modelRotation = outer.multiply(Quat.euler(pose.rotationRad()));
        Quat spin = pe.outerRotationOverLifetime(p, partial);
        if (spin != null) {
            modelRotation = spin.multiply(modelRotation);
        }
        Vec3 scale = new Vec3(pose.size()).mul(pe.simSpaceScale());
        int[] light = pe.lightAt(p, partial);
        UvRect frame = pe.modelUvFrame(p, partial);
        for (ObjMesh.Triangle tri : triangles) {
            Vec3 worldA = toWorld(tri.a().position(), pose, pivot, modelRotation, scale);
            Vec3 worldB = toWorld(tri.b().position(), pose, pivot, modelRotation, scale);
            Vec3 worldC = toWorld(tri.c().position(), pose, pivot, modelRotation, scale);

            Vec3 faceNormal = Vec3.cross(new Vec3(worldB).sub(worldA), new Vec3(worldC).sub(worldA));
            Vec3 centroid = new Vec3(worldA).add(worldB).add(worldC).mul(1f / 3f);
            Vec3 toCamera = new Vec3(camPos).sub(centroid);
            if (layer.cull() && faceNormal.dot(toCamera) <= 0) {
                continue;
            }

            float depth = sortKey(settings.vertexSorting(), centroid, camPos, camera, p);
            IMaterial material = tri.textureOverride() != null
                    ? new TextureMaterial(tri.textureOverride(), new float[]{0, 0, 0}, true, 0.1f, false)
                    : layer.material();
            BlendMode blendMode = tri.textureOverride() != null ? BlendMode.standardAlpha() : layer.blendMode();
            int shadedColor = !renderer.shade() || tri.shade() >= 0.999f ? pose.color()
                    : ColorMath.multiplyArgb(pose.color(), ColorMath.pack(255,
                    Math.round(tri.shade() * 255), Math.round(tri.shade() * 255), Math.round(tri.shade() * 255)));
            items.add(new RenderItem.MeshTriangleItem(worldA, worldB, worldC,
                    remapU(frame, tri.a().u()), remapV(frame, tri.a().v()), remapU(frame, tri.b().u()),
                    remapV(frame, tri.b().v()), remapU(frame, tri.c().u()), remapV(frame, tri.c().v()),
                    shadedColor, light[0], light[1], material, blendMode, settings, depth));
        }
        return true;
    }

    // A particle as drawn in this frame: its last two ticks interpolated by the frame's partial tick.
    private record Pose(Vec3 position, Vec3 size, Vec3 rotationRad, int color, float t) {
        static Pose of(ParticleEmitterSim pe, ParticleState p, float partial) {
            return new Pose(p.positionAt(partial), p.sizeAt(partial), p.rotationRadAt(partial), p.colorAt(partial),
                    pe.renderT(p, partial));
        }
    }
}