package net.renan.photonplugin.backup;

import net.renan.photonplugin.io.PhotonLog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static java.nio.file.FileVisitResult.CONTINUE;
import static java.nio.file.FileVisitResult.SKIP_SUBTREE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

final class FileTreeUtils {
    private static final int MAX_LOGGED_SKIPS = 5;

    private FileTreeUtils() {
    }

    // Mirrors source into destination incrementally: copies only what changed and deletes what's gone from the source.
    // Returns how many unreadable entries were skipped (the backup is incomplete if it's greater than zero).
    static int mirror(Path source, Path destination) throws IOException {
        Path src = source.toRealPath();
        Path dst = Files.isDirectory(destination) ? destination.toRealPath() : destination;
        int[] skipped = {0};

        Files.walkFileTree(src, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path target = dst.resolve(src.relativize(dir));
                if (!Files.isDirectory(target, NOFOLLOW_LINKS)) {
                    // There's a file or link where a folder should be; does nothing if the path doesn't exist.
                    deleteRecursively(target);
                    Files.createDirectories(target);
                }
                return CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile() || Files.isRegularFile(file)) {
                    Path target = dst.resolve(src.relativize(file));
                    try {
                        if (!isUpToDate(attrs, target)) copyFile(file, target, attrs.lastModifiedTime());
                    } catch (IOException e) {
                        if (Files.notExists(file)) return CONTINUE;
                        // Unreadable (e.g. locked by another program): skip it and mark the backup as incomplete.
                        // Readable now: the file was being written during the copy, so try again;
                        // a second failure is on the destination's side, so let it propagate.
                        if (unreadable(file)) skip(file, e);
                        else
                            copyFile(file, target, attrs.lastModifiedTime());
                    }
                }
                return CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                // A file vanishing mid-walk is normal; any other failure (e.g. a folder that won't open) leaves the backup incomplete.
                if (!(exc instanceof NoSuchFileException))
                    skip(file, exc);
                return CONTINUE;
            }

            private void skip(Path path, IOException cause) {
                if (skipped[0]++ < MAX_LOGGED_SKIPS)
                    PhotonLog.warn("Skipping unreadable '%s': %s", path, cause.getMessage());
            }
        });
        if (skipped[0] > MAX_LOGGED_SKIPS) {
            PhotonLog.warn("%d entries could not be read and were skipped (only the first %d were logged).", skipped[0], MAX_LOGGED_SKIPS);
        }

        if (!Files.isDirectory(src)) throw new NoSuchFileException(src.toString());
        removeVanished(src, dst);
        return skipped[0];
    }

    // Copies the whole tree into a fresh destination (Files.copy fails if the file already exists); used to stage a restore.
    static void copyTree(Path source, Path destination) throws IOException {
        Path src = source.toRealPath();
        FileTime now = FileTime.from(Instant.now());
        Files.walkFileTree(src, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(destination.resolve(src.relativize(dir)));
                return CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile() || Files.isRegularFile(file)) {
                    Path target = destination.resolve(src.relativize(file));
                    Files.copy(file, target);
                    Files.setLastModifiedTime(target, now);
                }
                return CONTINUE;
            }
        });
    }

    // Deletes from the destination whatever no longer exists in the source. Whole removed folders are just noted (SKIP_SUBTREE)
    // and deleted at the end, without visiting their contents one by one.
    private static void removeVanished(Path src, Path dst) throws IOException {
        List<Path> vanishedDirs = new ArrayList<>();
        Files.walkFileTree(dst, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (dir.equals(dst) || !vanished(dir)) return CONTINUE;
                vanishedDirs.add(dir);
                return SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (vanished(file)) deleteQuietly(file);
                return CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return CONTINUE;
            }

            private boolean vanished(Path path) {
                return Files.notExists(src.resolve(dst.relativize(path)), NOFOLLOW_LINKS);
            }
        });
        vanishedDirs.forEach(FileTreeUtils::deleteQuietly);
    }

    // Doesn't follow links or junctions. Keeps deleting the rest after a failure and only throws the first one at the end.
    static void deleteRecursively(Path path) throws IOException {
        Remover remover = new Remover();
        Files.walkFileTree(path, remover);
        if (remover.failure != null) throw remover.failure;
    }

    static void deleteQuietly(Path path) {
        try {
            deleteRecursively(path);
        } catch (IOException e) {
            PhotonLog.warn("Failed to delete '%s': %s", path, e.getMessage());
        }
    }

    // Reads 1 byte to tell a locked/unreadable file apart from a write failure on the destination.
    private static boolean unreadable(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            in.read();
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    // Treated as equal when size and modified time match; contents aren't compared.
    private static boolean isUpToDate(BasicFileAttributes source, Path target) {
        try {
            BasicFileAttributes copy = Files.readAttributes(target, BasicFileAttributes.class, NOFOLLOW_LINKS);
            return copy.isRegularFile() && copy.size() == source.size()
                    && copy.lastModifiedTime().equals(source.lastModifiedTime());
        } catch (IOException e) {
            return false;
        }
    }

    // Copies to a .tmp in the same directory and moves it atomically, so the destination never ends up with a half-written file.
    private static void copyFile(Path source, Path target, FileTime modified) throws IOException {
        if (Files.isDirectory(target, NOFOLLOW_LINKS)) deleteRecursively(target);
        Path temp = target.resolveSibling(".photon-" + System.nanoTime() + ".tmp");
        try {
            Files.copy(source, temp);
            Files.setLastModifiedTime(temp, modified);
            moveUnlocking(temp, target);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    private static void deleteUnlocking(Path path) throws IOException {
        try {
            Files.deleteIfExists(path);
        } catch (AccessDeniedException e) {
            if (!clearReadOnly(path)) throw e;
            Files.deleteIfExists(path);
        }
    }

    static void moveUnlocking(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, ATOMIC_MOVE);
        } catch (AccessDeniedException e) {
            if (!clearReadOnly(target)) throw e;
            Files.move(source, target, ATOMIC_MOVE);
        }
    }

    // Only matters on Windows, where the read-only attribute blocks delete/move. Returns true if it cleared the attribute.
    private static boolean clearReadOnly(Path path) {
        try {
            DosFileAttributeView dos = Files.getFileAttributeView(path, DosFileAttributeView.class, NOFOLLOW_LINKS);
            if (dos != null && dos.readAttributes().isReadOnly()) {
                dos.setReadOnly(false);
                return true;
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    private static final class Remover extends SimpleFileVisitor<Path> {
        private IOException failure;

        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
            if (!attrs.isOther()) return CONTINUE;
            // Reparse point (e.g. a Windows junction): remove just the link without descending into it.
            remove(dir);
            return SKIP_SUBTREE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            return remove(file);
        }

        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
            return remove(dir);
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exc) {
            if (!(exc instanceof NoSuchFileException)) fail(exc);
            return CONTINUE;
        }

        private FileVisitResult remove(Path path) {
            try {
                deleteUnlocking(path);
            } catch (IOException e) {
                fail(e);
            }
            return CONTINUE;
        }

        private void fail(IOException e) {
            if (failure == null) failure = e;
        }
    }
}
