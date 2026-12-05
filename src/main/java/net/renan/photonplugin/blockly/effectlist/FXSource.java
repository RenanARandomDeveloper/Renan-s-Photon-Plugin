package net.renan.photonplugin.blockly.effectlist;

import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

// Source of FX entries, where S is the state kept per workspace. Subclasses implement the mutations
// and update() applies them atomically.
abstract sealed class FXSource<S> permits FXFileSource, FXPackSource {

    private static final int MAX_NAME_LENGTH = 256;
    private static final Pattern SAFE_NAME = Pattern.compile("[\\w.-]+(?:/[\\w.-]+)*");

    private final Map<Path, S> states = new ConcurrentHashMap<>();
    private final S empty;
    private final String label;
    private final String extension;

    FXSource(S empty, String label, String extension) {
        this.empty = empty;
        this.label = label;
        this.extension = extension;
    }

    // Canonical key for a workspace or file. Null if the path is invalid.
    static Path normalize(File file) {
        if (file == null) return null;
        try {
            return file.toPath().toAbsolutePath().normalize();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    // Rejects names that are too long, contain ".." or don't match the pattern, so they can't turn into unexpected paths.
    static boolean isSafeName(String name) {
        return name.length() <= MAX_NAME_LENGTH && !name.contains("..") && SAFE_NAME.matcher(name).matches();
    }

    final Stream<String> entries(Path workspace) {
        return entriesOf(state(workspace));
    }

    final void dispose(Path workspace) {
        states.remove(workspace);
    }

    final boolean sync(Path workspace, File dir) {
        Path path = normalize(dir);
        if (path == null) {
            PhotonLog.warn("%s directory is null or invalid; sync skipped.", label);
            return false;
        }
        try {
            return reconcile(workspace, list(path));
        } catch (IOException e) {
            PhotonLog.warn("Failed to list %s directory %s: %s", label, path, e.toString());
            return false;
        }
    }

    abstract boolean add(Path workspace, Collection<File> files);

    abstract boolean remove(Path workspace, Collection<File> files);

    abstract boolean rename(Path workspace, File from, File to);

    abstract Stream<String> entriesOf(S state);

    // Replaces the state with whatever is currently in the folder. Returns true if anything changed.
    abstract boolean reconcile(Path workspace, List<Path> files);

    final S state(Path workspace) {
        return states.getOrDefault(workspace, empty);
    }

    // Returns true if the state changed (per equals). compute() makes the read-modify-write atomic per workspace.
    final boolean update(Path workspace, UnaryOperator<S> change) {
        var changed = new AtomicBoolean();
        states.compute(workspace, (key, current) -> {
            S before = current == null ? empty : current;
            S after = change.apply(before);
            changed.set(!after.equals(before));
            return after;
        });
        return changed.get();
    }

    private List<Path> list(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(file -> file.toString().endsWith(extension) && Files.isRegularFile(file)).toList();
        } catch (NoSuchFileException | NotDirectoryException e) {
            return List.of();
        } catch (
                UncheckedIOException e) { // Files.list wraps stream errors, so unwrap it and let the caller handle it as a regular IOException
            throw e.getCause();
        }
    }
}