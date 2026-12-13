package net.renan.photonplugin.viewer.neo.parse.mesh;

import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource.AnimatedGltf.PhaseSource;

import java.util.ArrayList;
import java.util.List;

public final class ModelSourceParser {
    private ModelSourceParser() {
    }

    // A model reference is saved in one of three layouts: a "source" wrapper, a flat "modelLocation" (an old block JSON
    // model) or the wrapper itself.
    public static ModelSource parse(NbtTag.CompoundTag modelTag) {
        if (modelTag.has("source")) {
            return parseModelSourceWrapper(modelTag.getCompound("source"));
        }
        if (modelTag.has("modelLocation")) {
            return new ModelSource.Json(
                    modelTag.getString("modelLocation", ""));
        }
        if (modelTag.has("type")) {
            return parseModelSourceWrapper(modelTag);
        }
        return new ModelSource.Unsupported("none");
    }

    private static ModelSource parseModelSourceWrapper(NbtTag.CompoundTag source) {
        String type = source.getString("type", "");
        NbtTag.CompoundTag data = source.getCompound("data");
        // The wrapper's type picks the format. flipV is on by default for OBJ and off for glTF. A type that is not
        // known becomes Unsupported.
        if (type.equals("obj_model")) {
            return new ModelSource.Obj(
                    data.getString("modelLocation", ""), data.getBoolean("flipV", true));
        }
        if (type.equals("json_model")) {
            return new ModelSource.Json(
                    data.getString("modelLocation", ""));
        }
        if (type.equals("gltf_model")) {
            return new ModelSource.Gltf(
                    data.getString("modelLocation", ""), data.getBoolean("flipV", false));
        }
        if (type.equals("resource_mesh")) {
            return new ModelSource.Library(
                    data.getString("resourcePath", ""));
        }
        if (type.equals("animated_gltf_model")) {
            List<String> animationFiles = new ArrayList<>();
            NbtTag.ListTag files = data.getList("animationFiles");
            for (int i = 0; i < files.size(); i++) {
                if (files.get(i) instanceof NbtTag.StringTag(String value)) {
                    animationFiles.add(value);
                }
            }
            PhaseSource phaseSource = "Lifetime".equals(data.getString("phaseSource", "Random"))
                    ? PhaseSource.LIFETIME : PhaseSource.RANDOM;
            return new ModelSource.AnimatedGltf(data.getString("modelLocation", ""), data.getBoolean("flipV", false),
                    data.getString("animation", ""), data.getFloat("speed", 1f), data.getBoolean("loop", true),
                    data.getBoolean("perParticlePhase", false), phaseSource, animationFiles,
                    Math.max(1, data.getInt("frames", 30)), data.getBoolean("interpolate", true));
        }
        return new ModelSource.Unsupported(type.isEmpty() ? "none" : type);
    }
}
