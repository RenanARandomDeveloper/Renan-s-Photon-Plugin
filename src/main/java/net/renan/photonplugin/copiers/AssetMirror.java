package net.renan.photonplugin.copiers;

import net.renan.photonplugin.io.PhotonLog;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static net.renan.photonplugin.copiers.AssetFiles.*;

// Mirrors the source into the target. Files at mapped paths are overwritten because the source is authoritative, but only what
// the AssetManifest says is ours is ever removed, and nothing else in the target is touched.
// No threads or scheduling here: AssetSyncer makes sure only one thread ever uses it.
final class AssetMirror {

    // Safety net against cycles (junctions/mounts) that NOFOLLOW_LINKS can't catch.
    private static final int MAX_DEPTH = 64;

    private final Path sourceRoot, targetRoot;
    private final Predicate<Path> excluded;
    private final AssetManifest manifest;
    private final BooleanSupplier closed;
    // Conflicts don't go away on their own, so each one is reported once instead of on every scan.
    private final Set<Path> conflicts = new HashSet<>();
    private boolean failed;
    private int changes;

    AssetMirror(Path sourceRoot, Path targetRoot, Predicate<Path> excluded, AssetManifest manifest, BooleanSupplier closed) {
        this.sourceRoot = sourceRoot;
        this.targetRoot = targetRoot;
        this.excluded = excluded;
        this.manifest = manifest;
        this.closed = closed;
    }

    // How many files the last reconcile() copied or removed (0 means the target was already in sync).
    int changes() {
        return changes;
    }

    // If the source disappeared or was recreated, reconciling against what's left would delete everything we already copied.
    // So we leave the target alone and let the next reconcile rebuild ownership.
    void releaseIfSourceLost(boolean recreated) {
        if ((recreated || !Files.isDirectory(sourceRoot)) && manifest.size() > 0) {
            PhotonLog.warn("Source root '%s' is missing or was recreated; releasing %d managed path(s) in '%s' (nothing is deleted).",
                    sourceRoot, manifest.size(), targetRoot);
            manifest.releaseAll();
        }
    }

    // Returns false if an entry failed in a way that might go away on its own, so the caller should schedule another pass.
    boolean reconcile(Collection<Path> changed) {
        failed = false;
        changes = 0;
        for (var path : changed) {
            if (closed.getAsBoolean()) break;
            var target = targetRoot.resolve(sourceRoot.relativize(path));
            if (confined(target)) sync(path, target);
            else { // only a reconcile from the root can replace a symlink that we own with a real directory
                failed = true;
                PhotonLog.warn("Symlink in the target path of '%s'; retrying as a full reconcile.", path);
            }
        }
        // If we're closed, AssetSyncer.close() saves once the worker is done. If saving fails, we try again
        // (on Windows, antivirus often holds a file for a moment).
        if (!closed.getAsBoolean() && !manifest.save()) failed = true;
        return !failed;
    }

    // Keeps one bad entry from blocking its siblings; "failed" makes the caller retry later.
    private void fail(Path path, Exception e) {
        if (e instanceof NoSuchFileException) return; // vanished mid-scan, and its own event will trigger a reconcile
        failed = true;
        PhotonLog.warn("Failed to sync '%s': %s", path, e.toString());
    }

    private void conflict(Path target, String reason) {
        if (conflicts.add(target)) PhotonLog.warn("Skipping '%s': %s.", target, reason);
    }

    private void sync(Path source, Path target) {
        if (closed.getAsBoolean() || excluded.test(source)) return;
        try {
            switch (attributes(source, source.equals(sourceRoot))) { // the root is the user's choice, so if it's a link we follow it
                case null -> remove(target);
                case BasicFileAttributes a when a.isSymbolicLink() ->
                        PhotonLog.warn("Skipping symlink (never mirrored: cycles/escapes): %s", source);
                case BasicFileAttributes a when a.isDirectory() -> syncDirectory(source, target);
                case BasicFileAttributes a -> syncFile(source, target, a);
            }
        } catch (IOException | RuntimeException e) {
            fail(source, e);
        }
    }

    private void syncDirectory(Path source, Path target) throws IOException {
        if (source.getNameCount() - sourceRoot.getNameCount() > MAX_DEPTH) {
            PhotonLog.warn("Not descending into '%s': more than %d levels deep (cyclic junction or mount?).", source, MAX_DEPTH);
            return;
        }
        boolean root = target.equals(targetRoot);
        var dst = attributes(target, root); // if the target root is a link we follow it, since that's the user's choice
        if (dst == null || !dst.isDirectory()) {
            if (root && Files.exists(target, NOFOLLOW_LINKS)) { // a file (or broken link) sits where the root should be, and it's not ours to replace
                PhotonLog.warn("Target root '%s' exists but is not a directory; leaving it alone.", target);
                return;
            }
            if (dst != null && !manifest.owns(target)) { // a file or link that isn't ours sits where this folder should go
                conflict(target, "something that is not managed by this sync is in the way of a folder");
                return;
            }
            delete(target);
            Files.createDirectories(target);
        }
        manifest.mark(target);
        var names = names(source);
        for (var name : names) {
            if (closed.getAsBoolean()) return;
            sync(source.resolve(name), target.resolve(name));
        }
        // Things we own that are no longer in the source (orphans). This also catches case-only aliases; the file system decides.
        for (var name : names(target)) {
            if (closed.getAsBoolean()) return;
            if (!names.contains(name) && manifest.owns(target.resolve(name)))
                sync(source.resolve(name), target.resolve(name));
        }
    }

    private void syncFile(Path source, Path target, BasicFileAttributes src) throws IOException {
        var dst = attributes(target, false);
        if (dst != null && dst.isDirectory()) { // a directory is sitting where the file should be
            remove(target);
            if (Files.exists(target, NOFOLLOW_LINKS)) {
                conflict(target, "a folder that is not fully managed by this sync is in the way of a file");
                return;
            }
            dst = null;
        }
        if (!upToDate(source, target, src, dst)) {
            copy(source, target, manifest.tempDir(), src);
            changes++;
            PhotonLog.info("Copied: %s -> %s", source, target);
        }
        // Marked only once the file is really there. The copy is atomic, so a failed one leaves the target as it was.
        manifest.mark(target);
    }

    // Removes recursively, but only what we own. The target root is never deleted, just emptied.
    private void remove(Path target) throws IOException {
        boolean root = target.equals(targetRoot);
        if (!root && !manifest.owns(target)) return;
        if (Files.isDirectory(target, links(root))) {
            for (var name : names(target)) {
                if (closed.getAsBoolean()) return;
                var child = target.resolve(name);
                try {
                    remove(child);
                } catch (IOException | RuntimeException e) {
                    fail(child, e);
                }
            }
        }
        if (root) return;
        try {
            if (delete(target)) {
                changes++;
                PhotonLog.info("Removed: %s", target);
            }
            manifest.release(target);
        } catch (
                DirectoryNotEmptyException ignored) { // someone else's files are still in there, so the directory (and its mark) stay
        }
    }

    // True if no parent of the target (below the target root) is a symlink, so writing to it can't escape the target.
    private boolean confined(Path target) {
        return Stream.iterate(target.getParent(), dir -> dir != null && dir.startsWith(targetRoot) && !dir.equals(targetRoot), Path::getParent)
                .noneMatch(Files::isSymbolicLink);
    }
}
