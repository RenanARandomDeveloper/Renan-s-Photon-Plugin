package net.renan.photonplugin.viewer.neo.parse;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.math.Vec3;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.instance.InstanceBaker;
import net.renan.photonplugin.viewer.neo.instance.InstanceSources;
import net.renan.photonplugin.viewer.neo.instance.InstanceTags;
import net.renan.photonplugin.viewer.neo.instance.ResourceId;
import net.renan.photonplugin.viewer.neo.model.object.FxObject;
import net.renan.photonplugin.viewer.neo.model.object.FxObjectData;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.scene.Transform;
import net.renan.photonplugin.viewer.neo.model.timeline.Timeline;
import net.renan.photonplugin.viewer.neo.parse.mesh.ModelSourceParser;
import net.renan.photonplugin.viewer.neo.parse.object.BeamTrailParser;
import net.renan.photonplugin.viewer.neo.parse.object.ParticleEmitterParser;
import net.renan.photonplugin.viewer.neo.parse.object.WorldObjectParser;

import java.util.ArrayList;
import java.util.List;

public final class FxNbtParser {
    private FxNbtParser() {
    }

    // True when the root has the NeoForge layout: fxData (a .fx file), or meta and data.fx (a project file).
    public static boolean looksLikeNeo(NbtTag.CompoundTag root) {
        if (root == null) {
            return false;
        }
        return root.has("fxData") || root.has("meta") || root.getCompound("data").getCompound("fx").has("fxData");
    }

    public static FxScene parseScene(NbtTag.CompoundTag root) {
        return parseScene(root, InstanceSources.none(), null);
    }

    // A file with no version tag is parsed as it is, without the data fixes.
    public static FxScene parseScene(NbtTag.CompoundTag root, InstanceSources sources, ResourceId as) {
        return ParseWarnings.collecting(sources::warn, () -> {
            int version = root.getInt("version", 0);
            NbtTag.CompoundTag fxRoot = root.get("version") instanceof NbtTag.IntTag(int value)
                    ? FxDataFixer.fix(root, value)
                    : root;
            return parseFx(fxRoot, version, sources, as);
        });
    }

    public static FxScene parseProject(NbtTag.CompoundTag projectRoot) {
        return parseProject(projectRoot, InstanceSources.none());
    }

    // A project file keeps the effect under data.fx and its format version in meta.version_num (never below 1).
    public static FxScene parseProject(NbtTag.CompoundTag projectRoot, InstanceSources sources) {
        return ParseWarnings.collecting(sources::warn, () -> {
            int version = Math.max(1, projectRoot.getCompound("meta").getInt("version_num", 0));
            NbtTag.CompoundTag fx = projectRoot.getCompound("data").getCompound("fx");
            return parseFx(FxDataFixer.fix(fx, version), version, sources, null);
        });
    }

    private static FxScene parseFx(NbtTag.CompoundTag fxRoot, int version, InstanceSources sources, ResourceId as) {
        NbtTag.CompoundTag fxData = fxRoot.getCompound("fxData");
        // Instances (effects placed inside this one) are expanded first, so the rest of the parsing sees plain objects.
        // "as" is the id of this effect, which lets a self-placing effect be caught as a cycle.
        if (InstanceBaker.hasInstances(fxData)) {
            fxData = sources.bake(as == null ? List.of() : List.of(as), fxData).fxData();
        }
        NbtTag.ListTag fxObjects = ParseUtil.resolveList(fxData, "fxObjects");
        List<FxObject> objects = new ArrayList<>();
        for (int i = 0; i < fxObjects.size(); i++) {
            if (fxObjects.get(i) instanceof NbtTag.CompoundTag entry) {
                objects.add(parseObject(entry));
            }
        }
        Timeline timeline = fxData.get("timeline") instanceof NbtTag.CompoundTag timelineTag
                ? TimelineParser.parse(timelineTag)
                : new Timeline();
        return new FxScene(version, objects, timeline);
    }

    private static FxObject parseObject(NbtTag.CompoundTag entry) {
        String type = entry.getString("type", "");
        NbtTag.CompoundTag data = entry.getCompound("data");
        String name = data.getString("name", type);
        NbtTag.CompoundTag transformTag = data.getCompound("transform");
        Transform transform = parseTransform(transformTag);
        String id = transformTag.getString("id", "");
        String parentId = transformTag.getString("_parentId", "");

        NbtTag.CompoundTag config = data.getCompound("config");
        FxObjectData objectData = switch (type) {
            // Each object type has its own parser for the "config" compound; an unknown type is kept as an Unknown
            // node.
            case "particle_emitter" -> ParticleEmitterParser.parse(config);
            case "beam_emitter" -> BeamTrailParser.parseBeam(config);
            case "force_field" -> WorldObjectParser.parseForceField(config);
            case "trail_emitter" -> BeamTrailParser.parseTrail(config);
            case "ara_trail_emitter" -> BeamTrailParser.parseAraTrailEmitter(config);
            case "light" -> WorldObjectParser.parseLight(config);
            case "fog_volume" -> WorldObjectParser.parseFogVolume(config);
            case "collider" -> WorldObjectParser.parseCollider(config);
            case InstanceTags.INSTANCE_TYPE -> parseInstance(data);
            case "sorting_group" -> parseSortingGroup(data, config);
            case "camera_anchor" -> parseCameraAnchor(data, config);
            default -> new FxObjectData.Unknown(type);
        };
        boolean enabled = data.getBoolean("enabled", true);
        return new FxObject(id, name, parentId, transform, objectData, enabled);
    }

    // These two keep their fields on the object itself rather than in a "config" compound; read both places
    private static NbtTag.CompoundTag holder(NbtTag.CompoundTag data, NbtTag.CompoundTag config, String key) {
        return data.has(key) || !config.has(key) ? data : config;
    }

    private static FxObjectData.SortingGroup parseSortingGroup(NbtTag.CompoundTag data, NbtTag.CompoundTag config) {
        return new FxObjectData.SortingGroup(holder(data, config, "sortingLayer").getInt("sortingLayer", 0),
                holder(data, config, "orderInLayer").getInt("orderInLayer", 0));
    }

    private static FxObjectData.CameraAnchor parseCameraAnchor(NbtTag.CompoundTag data, NbtTag.CompoundTag config) {
        return new FxObjectData.CameraAnchor(
                holder(data, config, "followPosition").getBoolean("followPosition", true),
                holder(data, config, "followRotation").getBoolean("followRotation", true),
                NbtValues.parseVec3(holder(data, config, "positionOffset").getList("positionOffset"), 0, 0, -2),
                NbtValues.parseVec3(holder(data, config, "rotationOffset").getList("rotationOffset"), 0, 0, 0));
    }

    private static FxObjectData.Instance parseInstance(NbtTag.CompoundTag data) {
        Timeline timeline = data.get("timeline") instanceof NbtTag.CompoundTag timelineTag
                ? TimelineParser.parse(timelineTag)
                : new Timeline();
        return new FxObjectData.Instance(data.getString("fx", ""), timeline);
    }

    private static Transform parseTransform(NbtTag.CompoundTag t) {
        Vec3 pos = NbtValues.parseVec3(t.getList("localPosition"), 0, 0, 0);
        Vec3 scale = NbtValues.parseVec3(t.getList("localScale"), 1, 1, 1);
        // localRotation is a quaternion (x, y, z, w); with fewer than four numbers there is no rotation.
        NbtTag.ListTag rotList = t.getList("localRotation");
        Quat rot = rotList.size() >= 4
                ? new Quat(NbtValues.numAt(rotList, 0, 0), NbtValues.numAt(rotList, 1, 0),
                NbtValues.numAt(rotList, 2, 0), NbtValues.numAt(rotList, 3, 1))
                : Quat.identity();
        return new Transform(pos, rot, scale);
    }

    public static ModelSource parseModelSource(NbtTag.CompoundTag modelTag) {
        return ModelSourceParser.parse(modelTag);
    }
}
