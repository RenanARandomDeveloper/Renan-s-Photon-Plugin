package net.renan.photonplugin.copiers;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.renan.photonplugin.copiers.CopyFilesToAssetsFolder.Mapping;
import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

// Remembers which target paths (relative, using '/') this sync created. Only those can be removed; files at a
// Files at mapped paths are overwritten because the source is authoritative; anything else in the target is left untouched.
// Not thread-safe: only the AssetSyncer worker uses it (and close(), once the worker has finished).
final class AssetManifest {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file, targetRoot, tempDir;
    private final Set<String> managed = new TreeSet<>();
    private boolean dirty;

    AssetManifest(Path workspace, Mapping mapping, Path targetRoot) {
        var id = (mapping.source() + "=>" + mapping.target()).replaceAll("[^a-zA-Z0-9_.-]", "_");
        this.file = workspace.resolve(".photon").resolve("sync-manifest-" + id + ".json");
        this.tempDir = workspace.resolve(".photon").resolve("sync-tmp-" + id);
        this.targetRoot = targetRoot;
    }

    // Where copies are staged before being moved into the target (outside the target, so leftovers never reach the mod).
    Path tempDir() {
        return tempDir;
    }

    int size() {
        return managed.size();
    }

    boolean owns(Path target) {
        return managed.contains(key(target));
    }

    // Marks the path and any ancestors that aren't marked yet (the target root is never ours).
    void mark(Path target) {
        for (var path = target; path != null && !path.equals(targetRoot) && managed.add(key(path)); path = path.getParent())
            dirty = true;
    }

    void release(Path target) {
        if (managed.remove(key(target))) dirty = true;
    }

    void releaseAll() {
        managed.clear();
        dirty = true;
    }

    // Drops entries that no longer exist or point outside the target. If anything goes wrong, we own nothing,
    // so nothing gets deleted. Also clears the temp files of copies that a crash or kill interrupted.
    void load() {
        clearTemp();
        try {
            String[] entries;
            try (var in = Files.isRegularFile(file) ? Files.newBufferedReader(file) : Reader.nullReader()) {
                entries = Objects.requireNonNullElse(GSON.fromJson(in, String[].class), new String[0]);
            }
            int dropped = 0;
            for (var entry : entries) {
                if (entry == null) continue;
                if (resolve(entry) instanceof Path path) managed.add(key(path));
                else dropped++;
            }
            dirty = dropped > 0;
            PhotonLog.info("Loaded %d managed path(s) from '%s' (%d stale/invalid dropped).", managed.size(), file, dropped);
        } catch (IOException | RuntimeException e) {
            managed.clear();
            PhotonLog.warn("Failed to load sync manifest '%s': %s", file, e.toString());
        }
    }

    // Returns false if saving failed, so the caller should try again. Does nothing if there are no changes.
    boolean save() {
        if (!dirty) return true;
        try {
            Files.createDirectories(file.getParent());
            var temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (var out = Files.newBufferedWriter(temp)) {
                GSON.toJson(managed, out); // written straight to the file, so we don't build the whole manifest as a String + byte[]
            }
            Files.move(temp, file, ATOMIC_MOVE); // so we never end up with a half-written manifest
            dirty = false;
            return true;
        } catch (IOException | RuntimeException e) {
            PhotonLog.warn("Failed to save sync manifest '%s': %s", file, e.toString());
            return false;
        }
    }

    // Nothing else writes in the temp folder and no copy is running yet, so anything in there is a leftover.
    private void clearTemp() {
        try {
            List<Path> leftovers;
            try (var children = Files.list(tempDir)) {
                leftovers = children.toList();
            }
            for (var temp : leftovers) AssetFiles.delete(temp);
        } catch (NoSuchFileException ignored) { // nothing was ever staged
        } catch (IOException | RuntimeException e) {
            PhotonLog.warn("Failed to clean temp files in '%s': %s", tempDir, e.toString());
        }
    }

    private String key(Path path) {
        return targetRoot.relativize(path).toString().replace(File.separatorChar, '/');
    }

    private Path resolve(String entry) {
        try {
            var path = targetRoot.resolve(entry).normalize();
            return path.startsWith(targetRoot) && !path.equals(targetRoot) && Files.exists(path, NOFOLLOW_LINKS) ? path : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }
}
