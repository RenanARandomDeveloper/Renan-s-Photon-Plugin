package net.renan.photonplugin.viewer.forge.parse;

import net.renan.photonplugin.viewer.common.math.Quat;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.common.nbt.NbtTag.CompoundTag;
import net.renan.photonplugin.viewer.common.nbt.NbtTag.ListTag;
import net.renan.photonplugin.viewer.forge.config.ForgeConfig.*;

import java.util.List;
import java.util.Locale;

public final class ForgeParser {
    private ForgeParser() {
    }

    // The Forge format keeps its objects under fx.mainFX / fx.subFXs; the oldest files have a bare "emitters" list and
    // none of the NeoForge keys.
    public static boolean looksLikeForge(CompoundTag root) {
        if (root == null) {
            return false;
        }
        CompoundTag fx = root.getCompound("fx");
        if (fx.has("mainFX") || fx.has("subFXs")) {
            return true;
        }
        return root.get("emitters") instanceof ListTag && !root.has("fxData") && !root.has("meta");
    }

    public static ForgeScene parseFx(CompoundTag root) {
        return parseRoot(root);
    }

    public static ForgeScene parseProject(CompoundTag root) {
        return parseRoot(root);
    }

    private static ForgeScene parseRoot(CompoundTag root) {
        ForgeScene scene = new ForgeScene();
        scene.version = ForgeNbt.integer(root, "_version", 0);
        CompoundTag fx = root.getCompound("fx");
        readData(fx.getCompound("mainFX"), scene.main, scene);
        CompoundTag subs = fx.getCompound("subFXs");
        for (var entry : subs.entries().entrySet()) {
            if (entry.getValue() instanceof CompoundTag subTag) {
                FxData data = new FxData();
                readData(subTag, data, scene);
                scene.subs.put(entry.getKey(), data);
            }
        }
        // Version 0 files keep a plain list of emitters at the root, in place of fx.mainFX.
        if (scene.version < 1 && root.get("emitters") instanceof ListTag emitters) {
            scene.main.objects.clear();
            readObjects(emitters, scene.main, scene);
        }
        return scene;
    }

    private static void readData(CompoundTag data, FxData out, ForgeScene scene) {
        readObjects(data.getList("fxObjects"), out, scene);
    }

    private static void readObjects(ListTag list, FxData out, ForgeScene scene) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) instanceof CompoundTag tag) {
                FxObject object = readObject(tag, scene);
                if (object != null) {
                    out.objects.add(object);
                }
            }
        }
    }

    private static FxObject readObject(CompoundTag tag, ForgeScene scene) {
        String type = ForgeNbt.string(tag, "_type", "").toLowerCase(Locale.ROOT);
        Kind kind = switch (type) {
            case "particle", "particleemitter" -> Kind.PARTICLE;
            case "beam", "beamemitter" -> Kind.BEAM;
            case "trail", "trailemitter" -> Kind.TRAIL;
            case "empty", "emptyfxobject" -> Kind.EMPTY;
            default -> null;
        };
        // A type this viewer does not know is skipped, and a note about it is added to the scene's notes.
        if (kind == null) {
            scene.notes.add("skipped an fx object of unknown type '" + type + "'");
            return null;
        }
        FxObject object = new FxObject();
        object.kind = kind;
        CompoundTag configTag;
        CompoundTag transformTag;
        int version = ForgeNbt.integer(tag, "_version", 0);
        // Version 0 objects (other than empties) have no transform, and their config is the object tag itself.
        if (kind != Kind.EMPTY && version < 1) {
            configTag = tag;
            transformTag = CompoundTag.EMPTY;
            object.name = ForgeNbt.string(tag, "name", "");
        } else {
            configTag = tag.getCompound("config");
            transformTag = tag.getCompound("transform");
            object.name = ForgeNbt.string(tag, "name", "");
        }
        readTransform(transformTag, object.transform);
        switch (kind) {
            case PARTICLE -> object.particle = ForgeParticleParser.readParticle(configTag, scene);
            case BEAM -> object.beam = ForgeBeamTrailParser.readBeam(configTag, scene);
            case TRAIL -> {
                TrailCfg trail = new TrailCfg();

                trail.smoothInterpolation = true;
                trail.minVertexDistance = 0.1f;
                trail.material.material = ForgeRenderParser.circleMaterial(0.3f, 0.01f, scene);
                ForgeBeamTrailParser.readTrailConfig(configTag, trail, scene);
                object.trail = trail;
            }
            default -> {
            }
        }
        return object;
    }

    private static void readTransform(CompoundTag tag, Transform out) {
        out.id = orEmpty(ForgeNbt.uuidKey(tag.get("id")));
        // Older files call the key "parentId" instead.
        out.parentId = ForgeNbt.uuidKey(tag.get("_parentId"));
        if (out.parentId == null) {
            out.parentId = ForgeNbt.uuidKey(tag.get("parentId"));
        }
        float[] p = ForgeNbt.vec3(tag.get("localPosition"), 0, 0, 0);
        out.localPosition.set(p[0], p[1], p[2]);
        float[] s = ForgeNbt.vec3(tag.get("localScale"), 1, 1, 1);
        out.localScale.set(s[0], s[1], s[2]);
        out.localRotation = quat(tag.get("localRotation"));
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    // The components are saved as a compound or as a list of four numbers; a zero quaternion means no rotation.
    private static Quat quat(NbtTag tag) {
        float x = 0, y = 0, z = 0, w = 1;
        if (tag instanceof CompoundTag c) {
            x = ForgeNbt.real(c, "x", 0);
            y = ForgeNbt.real(c, "y", 0);
            z = ForgeNbt.real(c, "z", 0);
            w = ForgeNbt.real(c, "w", 1);
        } else {
            List<Float> v = ForgeNbt.floats(tag);
            if (v.size() >= 4) {
                x = v.get(0);
                y = v.get(1);
                z = v.get(2);
                w = v.get(3);
            }
        }
        if (x * x + y * y + z * z + w * w < 1e-12f) {
            return Quat.identity();
        }
        return new Quat(x, y, z, w).normalize();
    }
}
