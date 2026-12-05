package net.renan.photonplugin.viewer.neo.render;

import net.renan.photonplugin.viewer.common.nbt.NbtReader;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;
import net.renan.photonplugin.viewer.common.render.asset.AssetResolver;
import net.renan.photonplugin.viewer.neo.model.mesh.ObjMesh;
import net.renan.photonplugin.viewer.neo.model.scene.ModelSource;
import net.renan.photonplugin.viewer.neo.model.skin.SkinnedModel;
import net.renan.photonplugin.viewer.neo.parse.FxNbtParser;
import net.renan.photonplugin.viewer.neo.parse.gltf.GltfMeshParser;
import net.renan.photonplugin.viewer.neo.parse.mesh.JsonModelMeshParser;
import net.renan.photonplugin.viewer.neo.parse.mesh.ObjMeshParser;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class MeshCache {
    private static final Map<String, String> BUILTIN_MESH_MODELS = Map.of(
            "cube", "photon:models/cube.obj",
            "sphere", "photon:models/sphere.obj",
            "plane", "photon:models/plane.obj",
            "quad", "photon:models/quad.obj",
            "cylinder", "photon:models/cylinder.obj",
            "capsule", "photon:models/capsule.obj");

    private static final int MAX_REFERENCE_DEPTH = 8;
    private final AssetResolver resolver;
    private final Map<String, ObjMesh> cache = new HashMap<>();
    private final PreviewDiagnostics diagnostics;
    private final SkinnedModelCache skinnedModelCache;

    public MeshCache(List<File> assetRoots, PreviewDiagnostics diagnostics) {
        this(new AssetResolver(assetRoots, diagnostics), diagnostics);
    }

    public MeshCache(AssetResolver resolver, PreviewDiagnostics diagnostics) {
        this.resolver = resolver;
        this.diagnostics = diagnostics;
        this.skinnedModelCache = new SkinnedModelCache(resolver, diagnostics);
    }

    private static ObjMesh bindPoseOf(SkinnedModel model) {
        List<ObjMesh.Triangle> triangles = new ArrayList<>();
        for (var t : model.triangles()) {
            triangles.add(new ObjMesh.Triangle(toPlain(t.a()), toPlain(t.b()), toPlain(t.c())));
        }
        return new ObjMesh(triangles);
    }

    private static ObjMesh.Vertex toPlain(SkinnedModel.Vertex v) {
        return new ObjMesh.Vertex(v.position(), v.u(), v.v(), v.normal());
    }

    public SkinnedModelCache skinnedModels() {
        return skinnedModelCache;
    }

    public ObjMesh get(ModelSource source) {
        return get(source, 0);
    }

    private ObjMesh get(ModelSource source, int depth) {
        return switch (source) {
            case ModelSource.Obj ref -> getObj(ref.modelLocation(), ref.flipV());
            case ModelSource.Json ref -> cached("json|" + ref.modelLocation(), ref.modelLocation(),
                    () -> loadJson(ref.modelLocation()));
            case ModelSource.Gltf ref -> cached("gltf|" + ref.flipV() + "|" + ref.modelLocation(), ref.modelLocation(),
                    () -> loadGltf(ref.modelLocation(), ref.flipV()));
            case ModelSource.Library ref -> cached("lib|" + ref.resourcePath(), ref.resourcePath(),
                    () -> loadLibrary(ref.resourcePath(), depth));
            case ModelSource.AnimatedGltf ref -> bindPoseOf(skinnedModelCache.get(ref));
            default -> ObjMesh.EMPTY;
        };
    }

    private ObjMesh getObj(String reference, boolean flipV) {
        return cached("obj|" + flipV + "|" + reference, reference, () -> loadObj(reference, flipV));
    }

    // no computeIfAbsent: a library resource loads other meshes during its own loading, which would throw
    // ConcurrentModificationException
    private ObjMesh cached(String key, String reference, Supplier<ObjMesh> loader) {
        if (reference == null || reference.isBlank()) {
            return ObjMesh.EMPTY;
        }
        ObjMesh mesh = cache.get(key);
        if (mesh == null) {
            mesh = loader.get();
            cache.put(key, mesh);
        }
        return mesh;
    }

    private ObjMesh loadObj(String reference, boolean flipV) {
        return load(reference, resolver.resolve(reference), "OBJ", "parsed to zero triangles",
                bytes -> ObjMeshParser.parse(bytes, flipV));
    }

    private ObjMesh loadGltf(String reference, boolean flipV) {
        return load(reference, resolver.resolve(reference), "glTF",
                "parsed to zero triangles (no TRIANGLES-mode primitive with a POSITION attribute found)",
                bytes -> GltfMeshParser.parse(bytes, flipV));
    }

    private ObjMesh loadJson(String reference) {
        return load(reference, resolveJsonModel(reference), "JSON",
                "has no self-contained \"elements\" this viewer can use (likely a \"parent\"-only model inheriting a "
                        + "vanilla block shape, which needs Minecraft's own model bakery — see JsonModelMeshParser)",
                bytes -> JsonModelMeshParser.parse(bytes, parent -> {
                    AssetResolver.Resolved resolvedParent = resolveJsonModel(parent);
                    return resolvedParent == null ? null : resolvedParent.bytes();
                }));
    }

    private AssetResolver.Resolved resolveJsonModel(String reference) {
        int colon = reference.indexOf(':');
        String namespace = colon >= 0 ? reference.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? reference.substring(colon + 1) : reference;
        if (!path.startsWith("models/") && !path.endsWith(".json")) {
            AssetResolver.Resolved byModelId = resolver.resolve(namespace + ":models/" + path + ".json");
            if (byModelId != null) {
                return byModelId;
            }
        }
        return resolver.resolve(reference);
    }

    private ObjMesh load(String reference, AssetResolver.Resolved resolved, String kind, String whenEmpty,
                         Parser parser) {
        if (resolved == null) {
            diagnostics.warn("FX viewer: model not found: \"" + reference + "\" "
                    + "(checked " + resolver.describeAssetLookup() + ")");
            return ObjMesh.EMPTY;
        }
        try {
            ObjMesh mesh = parser.parse(resolved.bytes());
            if (mesh.isEmpty()) {
                diagnostics.warn("FX viewer: \"" + reference + "\" " + whenEmpty);
            }
            return mesh;
        } catch (Exception e) {
            diagnostics.warn("FX viewer: failed to parse " + kind + " model \"" + reference + "\": " + e.getMessage());
            return ObjMesh.EMPTY;
        }
    }

    private ObjMesh loadLibrary(String resourcePath, int depth) {
        if (depth > MAX_REFERENCE_DEPTH) {
            diagnostics.warn("FX viewer: mesh reference chain is too deep (possible cycle) — giving up "
                    + "(\"" + resourcePath + "\")");
            return ObjMesh.EMPTY;
        }
        AssetResolver.LibraryPath path = resolver.parseLibraryPath(resourcePath);
        if (path == null) {
            diagnostics.warn("FX viewer: mesh reference \"" + resourcePath + "\" isn't a recognizable "
                    + "resource path (expected \"built-in(name)\" or \"file(path)\")");
            return ObjMesh.EMPTY;
        }
        if (path.typeName().equals("built-in")) {
            String modelLocation = BUILTIN_MESH_MODELS.get(path.value());
            return modelLocation == null ? ObjMesh.EMPTY : getObj(modelLocation, true);
        }
        byte[] bytes = resolver.libraryFile(path, resourcePath, "mesh", "referenced mesh resource");
        return bytes == null ? ObjMesh.EMPTY : parseLibraryMesh(bytes, resourcePath, depth);
    }

    private ObjMesh parseLibraryMesh(byte[] bytes, String sourceDescription, int depth) {
        try {
            NbtTag.CompoundTag root = NbtReader.readCompressed(bytes);
            if (!"mesh".equals(root.getString("type", ""))) {
                diagnostics.warn("FX viewer: \"" + sourceDescription + "\" doesn't look like a mesh resource file");
                return ObjMesh.EMPTY;
            }
            ModelSource inner = FxNbtParser.parseModelSource(root.getCompound("data"));
            // inside a library the animated mesh was never supported: it stays empty, it does not become a bind pose
            return inner instanceof ModelSource.AnimatedGltf ? ObjMesh.EMPTY : get(inner, depth + 1);
        } catch (Exception e) {
            diagnostics.warn("FX viewer: failed to read mesh resource \"" + sourceDescription + "\": "
                    + e.getMessage());
            return ObjMesh.EMPTY;
        }
    }

    private interface Parser {
        ObjMesh parse(byte[] bytes) throws Exception;
    }
}
