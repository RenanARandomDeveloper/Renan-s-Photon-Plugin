package net.renan.photonplugin.copiers;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

// Stateless file helpers with no idea of source or target. All the OS-specific quirks live here.
final class AssetFiles {

    // How recent an mtime has to be before we stop trusting it (file systems have coarse timestamps).
    private static final long RACY_MS = 3_000;

    private AssetFiles() {
    }

    static Set<String> names(Path dir) throws IOException {
        try (var children = Files.list(dir)) {
            return children.map(child -> child.getFileName().toString()).collect(Collectors.toSet());
        }
    }

    static LinkOption[] links(boolean follow) {
        return follow ? new LinkOption[0] : new LinkOption[]{NOFOLLOW_LINKS};
    }

    // Returns null if the path doesn't exist.
    static BasicFileAttributes attributes(Path path, boolean follow) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, links(follow));
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    // Same size and mtime is good enough. If only the mtime differs, compare the contents and,
    // if they match, fix the mtime so we don't have to compare again next time.
    // "dst" contains the target's attributes without following links (null if it does not exist).
    static boolean upToDate(Path source, Path target, BasicFileAttributes src, BasicFileAttributes dst) throws IOException {
        if (dst == null || dst.isSymbolicLink() || dst.size() != src.size()) return false;
        if (dst.lastModifiedTime().equals(src.lastModifiedTime())) return true;
        if (Files.mismatch(source, target) != -1L) return false;
        settle(target, src);
        return true;
    }

    // Writes to a temp file first and then moves it into place, so nobody reading the target (Gradle, the IDE,
    // the game) ever sees a half-written file, and a failed copy leaves the target exactly as it was.
    // The temp lives in "tempDir", outside the target tree, so an interrupted copy can't leave junk that ends up in the mod.
    static void copy(Path source, Path target, Path tempDir, BasicFileAttributes src) throws IOException {
        Files.createDirectories(target.getParent());
        Files.createDirectories(tempDir);
        var temp = tempDir.resolve(UUID.randomUUID() + ".tmp");
        try {
            Files.copy(source, temp);
            retryIfReadOnly(target, () -> replace(temp, target));
        } finally {
            try {
                delete(temp);
            } catch (IOException ignored) { // best effort: leftovers are cleaned on the next start
            }
        }
        settle(target, src);
    }

    static boolean delete(Path target) throws IOException {
        return retryIfReadOnly(target, () -> Files.deleteIfExists(target));
    }

    // ATOMIC_MOVE replaces an existing target on every OS we support. If the file system can't do it
    // (e.g. the target folder is a link into another volume), a plain replacing move is the best we have.
    private static Path replace(Path temp, Path target) throws IOException {
        try {
            return Files.move(temp, target, ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            return Files.move(temp, target, REPLACE_EXISTING);
        }
    }

    // Copies the source's mtime to the target. If it's too recent (racy), we set the target's mtime
    // a bit in the past, so the next check compares the contents instead of trusting a timestamp that may still change.
    private static void settle(Path target, BasicFileAttributes src) {
        var mtime = src.lastModifiedTime();
        boolean racy = System.currentTimeMillis() - mtime.toMillis() <= RACY_MS;
        try {
            Files.setLastModifiedTime(target, racy ? FileTime.fromMillis(mtime.toMillis() - RACY_MS) : mtime);
        } catch (IOException ignored) { // just an optimization: without the mtime, the next check compares the contents
        }
    }

    // On Windows, read-only files can't be written to or deleted. We clear the flag and try once more
    // (on other systems the attribute doesn't exist, so this is just a plain retry).
    private static <T> T retryIfReadOnly(Path target, IoAction<T> action) throws IOException {
        try {
            return action.run();
        } catch (AccessDeniedException e) {
            try {
                if ((boolean) Files.getAttribute(target, "dos:readonly", NOFOLLOW_LINKS))
                    Files.setAttribute(target, "dos:readonly", false, NOFOLLOW_LINKS);
            } catch (IOException | RuntimeException ignored) { // the retry below will surface the real error
            }
            return action.run();
        }
    }

    private interface IoAction<T> {
        T run() throws IOException;
    }
}
