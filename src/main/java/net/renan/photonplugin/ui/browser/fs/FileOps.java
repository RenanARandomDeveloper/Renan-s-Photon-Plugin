package net.renan.photonplugin.ui.browser.fs;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

public final class FileOps {

    private static final Set<String> SYSTEM_JUNK = Set.of(".ds_store", "thumbs.db", "ehthumbs.db", "desktop.ini", ".directory", ".localized");

    private FileOps() {
    }

    public static boolean isSamePathExact(File a, File b) {
        return a == null || b == null ? a == b : a.getAbsolutePath().equals(b.getAbsolutePath());
    }

    public static boolean isSamePathIgnoreCase(File a, File b) {
        if (a == null || b == null) return a == b;
        if (!parentPath(a).equalsIgnoreCase(parentPath(b)) || !a.getName().equalsIgnoreCase(b.getName())) return false;
        return !(a.exists() && b.exists()) || isSameFile(a, b);
    }

    private static String parentPath(File file) {
        File parent = file.getParentFile();
        return parent != null ? parent.getAbsolutePath() : "";
    }

    public static boolean isSameFile(File a, File b) {
        if (a == null || b == null) return a == b;
        try {
            return a.exists() && b.exists() && sameLocation(a.toPath(), b.toPath());
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public static boolean isInside(File candidate, File ancestor) {
        if (candidate == null || ancestor == null) return false;
        try {
            Path target = ancestor.toPath().toAbsolutePath().normalize();
            Path step = candidate.toPath().toAbsolutePath().normalize();
            if (step.startsWith(target)) return true;
            for (; step != null; step = step.getParent()) {
                if (sameLocation(step, target)) return true;
            }
            return false;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean sameLocation(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException | RuntimeException ex) {
            return false;
        }
    }

    private static boolean isLink(File file) {
        try {
            Path path = file.toPath().toAbsolutePath().normalize();
            if (Files.isSymbolicLink(path)) return true;
            Path name = path.getFileName();
            Path parent = path.getParent();
            if (name == null || parent == null) return true;
            Path real = path.toRealPath();
            Path realName = real.getFileName();
            Path realParent = real.getParent();
            if (realName == null || realParent == null) return true;
            boolean sameName = Normalizer.normalize(realName.toString(), Normalizer.Form.NFC)
                    .equalsIgnoreCase(Normalizer.normalize(name.toString(), Normalizer.Form.NFC));
            return !(sameName && Files.isSameFile(realParent, parent));
        } catch (IOException | RuntimeException ex) {
            return true;
        }
    }

    public static boolean isSystemJunk(File file) {
        return SYSTEM_JUNK.contains(file.getName().toLowerCase(Locale.ROOT));
    }

    public static File[] listWithoutSystemJunk(File dir) {
        File[] children = dir.listFiles();
        return children == null ? null
                : Arrays.stream(children).filter(child -> !(isSystemJunk(child) && child.isFile())).toArray(File[]::new);
    }

    public static void deleteSystemJunk(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (isSystemJunk(child) && child.isFile() && !child.delete()) {
                PhotonLog.warn("Could not remove system file '" + child.getAbsolutePath() + "'");
            }
        }
    }

    public static boolean isOwnTemporary(File file) {
        return TemporaryArtifacts.isOwnName(file.getName());
    }

    public static int recoverTemporaries(File dir, Consumer<File> fileVisitor) {
        return TemporaryArtifacts.recover(dir, fileVisitor);
    }

    // Waits for another process to release the file (e.g. antivirus or the indexer on Windows); opening it for writing is how we test for a lock.
    public static boolean waitUntilUnlocked(File file, int attempts, long delayMillis) {
        if (file == null) return false;
        for (int i = 0; i < attempts; i++) {
            if (!file.exists()) return false;
            if (!file.canWrite()) return true;
            try (FileChannel channel = FileChannel.open(file.toPath(), StandardOpenOption.WRITE)) {
                return channel.isOpen();
            } catch (IOException | RuntimeException ex) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return file.exists();
    }

    public static boolean renameFile(File src, File dest) {
        if (isSamePathExact(src, dest)) return true;
        if (isSamePathIgnoreCase(src, dest)) {
            // On case-insensitive file systems, renaming straight to a name that only differs in case fails, so go through a temp name
            File tmp = TemporaryArtifacts.renameTempFor(src);
            if (!src.renameTo(tmp)) return false;
            if (tmp.renameTo(dest)) return true;
            if (!tmp.renameTo(src)) {
                PhotonLog.error("Case-only rename of '%s' failed and the file could not be restored from its temporary name '%s' - the file remains under the temporary name on disk", src.getAbsolutePath(), tmp.getAbsolutePath());
            }
            return false;
        }
        return moveFileOrDirectory(src, dest);
    }

    public static boolean replaceMove(File src, File dest) {
        if (!dest.exists() || isSamePathExact(src, dest) || isSamePathIgnoreCase(src, dest)) {
            return renameFile(src, dest);
        }
        if (src.isDirectory() != dest.isDirectory()) {
            PhotonLog.warn("Refusing to replace '" + dest.getAbsolutePath() + "' with '" + src.getAbsolutePath()
                    + "': one is a file and the other a directory");
            return false;
        }
        if (src.isDirectory()) {
            File backup = TemporaryArtifacts.beginReplace(dest);
            if (backup == null) return false;
            try {
                if (renameFile(src, dest)) {
                    TemporaryArtifacts.commitBackup(backup);
                    return true;
                }
                TemporaryArtifacts.restoreBackup(dest, backup);
                return false;
            } finally {
                TemporaryArtifacts.endReplace(backup);
            }
        }
        try {
            Files.move(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException ex) {
            PhotonLog.warn("Replace move failed for '" + src.getAbsolutePath()
                    + "' -> '" + dest.getAbsolutePath() + "': " + ex.getMessage());
            return false;
        }
    }

    public static boolean moveFileOrDirectory(File source, File dest) {
        if (source.isDirectory() && isInside(dest, source)) {
            PhotonLog.warn("Refusing to move '" + source.getAbsolutePath() + "' into itself ('" + dest.getAbsolutePath() + "')");
            return false;
        }
        if (source.renameTo(dest)) return true;
        try {
            if (source.isDirectory()) {
                if (!dest.exists() && !dest.mkdirs()) return false;
                copyFolder(source, dest, true);
                return deleteRecursively(source);
            }
            copyReplacing(source, dest);
            return source.delete();
        } catch (IOException | RuntimeException ex) {
            PhotonLog.warn("Move fallback (copy+delete) failed for '" + source.getAbsolutePath()
                    + "' -> '" + dest.getAbsolutePath() + "': " + ex.getMessage());
            return false;
        }
    }

    public static boolean deleteRecursively(File file) {
        boolean deleted = true;
        if (file.isDirectory() && !isLink(file)) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleted &= deleteRecursively(child);
                }
            }
        }
        return deleted && file.delete();
    }

    public static void copyReplacing(File src, File dest) throws IOException {
        if (isSameFile(src, dest)) return;
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException(L10N.t("plugin.photon.resourcemenu.error.create.dest.dir", parent.getAbsolutePath()));
        }
        try {
            Path source = src.toPath();
            Path target = dest.toPath();
            if (Files.isDirectory(source)) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
            // Copy to a temp file and move it after, so an existing destination is never left half-written if the copy fails
            Path temp = TemporaryArtifacts.copyTempFor(dest).toPath();
            try {
                Files.copy(source, temp);
                moveReplacing(temp, target);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (InvalidPathException ex) {
            throw new IOException(ex.getMessage(), ex);
        }
    }

    // Tries an atomic move and falls back to a regular move when the file system doesn't support it.
    public static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void replaceDirectory(File dest, IoAction fill) throws IOException {
        File backup = null;
        if (dest.exists()) {
            backup = TemporaryArtifacts.beginReplace(dest);
            if (backup == null) {
                throw new IOException(L10N.t("plugin.photon.resourcemenu.error.replace.dest", dest.getAbsolutePath()));
            }
        }
        try {
            try {
                if (!dest.mkdirs() && !dest.isDirectory()) {
                    throw new IOException(L10N.t("plugin.photon.resourcemenu.error.create.dest.dir", dest.getAbsolutePath()));
                }
                fill.run();
            } catch (Throwable failure) {
                if (backup != null) {
                    TemporaryArtifacts.restoreBackup(dest, backup);
                } else {
                    deleteRecursively(dest);
                }
                throw failure;
            }
            if (backup != null) TemporaryArtifacts.commitBackup(backup);
        } finally {
            if (backup != null) TemporaryArtifacts.endReplace(backup);
        }
    }

    // Copies the contents of src into dest: the whole tree, or just the top-level files.
    public static void copyFolder(File src, File dest, boolean recursive) throws IOException {
        if (!recursive) {
            File[] files = src.listFiles(File::isFile);
            if (files != null) for (File f : files) copyReplacing(f, new File(dest, f.getName()));
            return;
        }
        if (isInside(dest, src)) {
            throw new IOException(L10N.t("plugin.photon.resourcemenu.error.dest.inside.source", src.getAbsolutePath()));
        }
        if (src.isDirectory()) copyTree(src.toPath(), dest.toPath());
    }

    private static void copyTree(Path source, Path target) throws IOException {
        Files.walkFileTree(source, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, target.resolve(source.relativize(file)), StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                if (exc instanceof FileSystemLoopException) return FileVisitResult.SKIP_SUBTREE;
                if (exc instanceof NoSuchFileException) return FileVisitResult.CONTINUE;
                throw exc;
            }
        });
    }

    @FunctionalInterface
    public interface IoAction {
        void run() throws IOException;
    }
}
