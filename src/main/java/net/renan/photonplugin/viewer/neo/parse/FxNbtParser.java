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

    public static boolean looksLikeNeo(NbtTag.CompoundTag root) {
        if (root == null) {
            return false;
        }
        return root.has("fxData") || root.has("meta") || root.getCompound("data").getCompound("fx").has("fxData");
    }

    public static FxScene parseScene(NbtTag.CompoundTag root) {
        return parseScene(root, InstanceSources.none(), null);
    }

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

    public static FxScene parseProject(NbtTag.CompoundTag projectRoot, InstanceSources sources) {
        return ParseWarnings.collecting(sources::warn, () -> {
            int version = Math.max(1, projectRoot.getCompound("meta").getInt("version_num", 0));
            NbtTag.CompoundTag fx = projectRoot.getCompound("data").getCompound("fx");
            return parseFx(FxDataFixer.fix(fx, version), version, sources, null);
        });
    }

    private static FxScene parseFx(NbtTag.CompoundTag fxRoot, int version, InstanceSources sources, ResourceId as) {
        NbtTag.CompoundTag fxData = fxRoot.getCompound("fxData");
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
            case "particle_emitter" -> ParticleEmitterParser.parse(config);
            case "beam_emitter" -> BeamTrailParser.parseBeam(config);
            case "force_field" -> WorldObjectParser.parseForceField(config);
            case "trail_emitter" -> BeamTrailParser.parseTrail(config);
            case "ara_trail_emitter" -> BeamTrailParser.parseAraTrailEmitter(config);
            case "light" -> WorldObjectParser.parseLight(config);
            case "fog_volume" -> WorldObjectParser.parseFogVolume(config);
            case "collider" -> WorldObjectParser.parseCollider(config);
            case InstanceTags.INSTANCE_TYPE -> parseInstance(data);
            default -> new FxObjectData.Unknown(type);
        };
        boolean enabled = data.getBoolean("enabled", true);
        return new FxObject(id, name, parentId, transform, objectData, enabled);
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
