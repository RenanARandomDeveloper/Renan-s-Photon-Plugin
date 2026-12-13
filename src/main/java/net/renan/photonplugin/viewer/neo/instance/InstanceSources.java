package net.renan.photonplugin.viewer.neo.instance;

import net.renan.photonplugin.viewer.common.nbt.NbtReader;
import net.renan.photonplugin.viewer.common.nbt.NbtTag;
import net.renan.photonplugin.viewer.common.render.PreviewDiagnostics;
import net.renan.photonplugin.viewer.common.render.asset.AssetResolver;
import net.renan.photonplugin.viewer.common.render.asset.AssetSource;
import net.renan.photonplugin.viewer.neo.model.scene.FxScene;
import net.renan.photonplugin.viewer.neo.parse.FxDataFixer;
import net.renan.photonplugin.viewer.neo.parse.FxNbtParser;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.Function;

// Where the effects placed by instances, or used by sub-emitters, are read from: the fxpack being previewed first, then
// the asset folders. Each file is read once, and each warning is reported once.
public final class InstanceSources {
    private final AssetResolver resolver;
    private final AssetSource pack;
    private final PreviewDiagnostics diagnostics;
    private final InstanceTemplates templates;
    private final Map<ResourceId, Optional<NbtTag.CompoundTag>> roots = new HashMap<>();
    private final Map<String, Optional<FxScene>> scenes = new HashMap<>();
    private final Set<String> warned = new HashSet<>();

    public InstanceSources(List<File> assetRoots, AssetSource pack, PreviewDiagnostics diagnostics) {
        this.pack = pack;
        this.diagnostics = diagnostics == null ? PreviewDiagnostics.SILENT : diagnostics;
        this.resolver = new AssetResolver(assetRoots == null ? List.of() : assetRoots, pack, this.diagnostics);

        this.templates = new InstanceTemplates(this::readFxData, object -> object, this::warnOnce, true);
    }

    public static InstanceSources none() {
        return new InstanceSources(List.of(), null, PreviewDiagnostics.SILENT);
    }

    public static List<File> withRootOf(File file, List<File> roots) {
        List<File> all = new ArrayList<>(roots == null ? List.of() : roots);
        File derived = assetsRootOf(file);
        if (derived != null && !all.contains(derived)) {
            all.add(derived);
        }
        return all;
    }

    // Walks up from the file looking for <assets>/<namespace>/fx/ and returns the assets folder.
    public static File assetsRootOf(File file) {
        if (file == null) {
            return null;
        }
        for (File dir = file.getAbsoluteFile().getParentFile(); dir != null; dir = dir.getParentFile()) {
            File namespaceDir = dir.getParentFile();
            if ("fx".equals(dir.getName()) && namespaceDir != null && namespaceDir.getParentFile() != null
                    && ResourceId.validNamespace(namespaceDir.getName())) {
                return namespaceDir.getParentFile();
            }
        }
        return null;
    }

    // The id of a .fx file by its place under <namespace>/fx/ (namespace:sub/path, without the extension).
    public static ResourceId idOf(File file) {
        if (file == null || !file.getName().toLowerCase(Locale.ROOT).endsWith(".fx")) {
            return null;
        }
        File absolute = file.getAbsoluteFile();
        StringBuilder path = new StringBuilder(absolute.getName().substring(0, absolute.getName().length() - 3));
        for (File dir = absolute.getParentFile(); dir != null; dir = dir.getParentFile()) {
            File namespaceDir = dir.getParentFile();
            if ("fx".equals(dir.getName()) && namespaceDir != null && namespaceDir.getParentFile() != null
                    && ResourceId.validNamespace(namespaceDir.getName())) {
                return ResourceId.tryParse(namespaceDir.getName() + ":" + path);
            }
            path.insert(0, dir.getName() + "/");
        }
        return null;
    }

    public InstanceTemplates templates() {
        return templates;
    }

    public InstanceBaker.Result bake(Collection<ResourceId> as, NbtTag.CompoundTag fxData) {
        InstanceBaker.Result result = templates.bake(as, fxData);
        String named = as.isEmpty() ? "" : as.iterator().next() + ": ";
        result.problems().forEach(problem -> warnOnce(named + problem));
        return result;
    }

    public synchronized NbtTag.CompoundTag readRoot(ResourceId id) {
        return roots.computeIfAbsent(id, key -> Optional.ofNullable(load(key))).orElse(null);
    }

    public NbtTag.CompoundTag readFxData(ResourceId id) {
        NbtTag.CompoundTag root = readRoot(id);
        return root != null && root.get("fxData") instanceof NbtTag.CompoundTag fxData ? fxData : null;
    }

    public Function<String, FxScene> subEffectResolver() {
        return fxId -> {
            if (fxId == null) {
                return null;
            }
            synchronized (scenes) {
                return scenes.computeIfAbsent(fxId, this::loadScene).orElse(null);
            }
        };
    }

    private Optional<FxScene> loadScene(String reference) {
        ResourceId id = ResourceId.tryParse(reference);
        if (id == null) {
            warnOnce("FX viewer: sub emitter reference \"" + reference + "\" is not a valid effect id");
            return Optional.empty();
        }
        NbtTag.CompoundTag root = readRoot(id);
        if (root == null) {
            warnOnce("FX viewer: sub emitter reference not found: \"" + id + "\" (looked in "
                    + resolver.describeAssetLookup() + ")");
            return Optional.empty();
        }
        try {
            return Optional.of(FxNbtParser.parseScene(root, this, id));
        } catch (RuntimeException e) {
            warnOnce("FX viewer: sub emitter reference \"" + id + "\" failed to parse: " + e);
            return Optional.empty();
        }
    }

    private NbtTag.CompoundTag load(ResourceId id) {
        byte[] bytes = null;
        if (pack != null) {
            bytes = pack.entry(id.fxEntryPath());
        }
        if (bytes == null) {
            AssetResolver.Resolved resolved = resolver.resolve(id.namespace() + ":fx/" + id.path() + ".fx");
            bytes = resolved == null ? null : resolved.bytes();
        }
        if (bytes == null) {
            return null;
        }
        try {
            NbtTag.CompoundTag root = NbtReader.readCompressed(bytes);
            return root.get("version") instanceof NbtTag.IntTag(int version) ? FxDataFixer.fix(root, version) : root;
        } catch (IOException | RuntimeException e) {
            warnOnce("FX viewer: effect " + id + " could not be read (" + e.getMessage() + ")");
            return null;
        }
    }

    // Reports a parse-time problem through the diagnostics, once per message.
    public void warn(String message) {
        warnOnce(message);
    }

    private void warnOnce(String message) {
        boolean first;
        synchronized (warned) {
            first = warned.add(message);
        }
        if (first) {
            diagnostics.warn(message.startsWith("FX viewer") ? message : "FX viewer: [fx instance] " + message);
        }
    }
}
