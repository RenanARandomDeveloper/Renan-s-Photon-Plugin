package net.renan.photonplugin.backup;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.backup.BackupService.BackupType;
import net.renan.photonplugin.io.PhotonLog;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

final class BackupOperations {
    private BackupOperations() {
    }

    // AUTOMATIC mirrors the folders incrementally into one folder per day; MANUAL creates a new timestamped .zip.
    // For automatic, files that couldn't be read throw IncompleteBackupException so the watcher retries.
    static File createBackup(BackupType type, File typeFolder, List<Path> sourceRoots) throws IOException {
        List<Path> sources = sourceRoots == null ? List.of() : sourceRoots.stream().filter(Files::isDirectory).toList();
        if (sources.isEmpty())
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.nothing_to_back_up"));

        Path folder = Files.createDirectories(typeFolder.toPath());
        File result = switch (type) {
            case AUTOMATIC -> {
                Path day = folder.resolve(BackupNaming.todayAutomaticFolderName());
                int skipped = 0;
                for (Path root : sources) skipped += FileTreeUtils.mirror(root, day.resolve(root.getFileName()));
                if (skipped > 0) throw new IncompleteBackupException(skipped);
                yield day.toFile();
            }
            case MANUAL -> {
                File zip = uniqueZip(folder, BackupNaming.timeFolderName(LocalDateTime.now()));
                ZipUtils.write(zip, zos -> {
                    for (Path root : sources) ZipUtils.appendDirectoryToZip(zos, root, root.getFileName().toString());
                });
                yield zip;
            }
        };

        PhotonLog.info("%s backup created at %s", type == BackupType.AUTOMATIC ? "Automatic" : "Manual", result.getAbsolutePath());
        return result;
    }

    // Two backups in the same millisecond get a -2, -3... suffix instead of overwriting each other.
    private static File uniqueZip(Path folder, String baseName) {
        String name = baseName;
        for (int suffix = 2; Files.exists(folder.resolve(name)) || Files.exists(folder.resolve(name + ".zip")); suffix++) {
            name = baseName + "-" + suffix;
        }
        return folder.resolve(name + ".zip").toFile();
    }

    // Restore happens in two phases: first extract each folder into a temp directory next to the real one,
    // then swap everything at once (swapAll). If anything fails before the swap, the live folders are untouched.
    static void restoreBackup(File backup, List<Path> roots) throws IOException {
        if (roots.isEmpty())
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.no_watched_folders"));

        Map<Path, Path> staged = new LinkedHashMap<>();
        Map<Path, Path> replaced = new LinkedHashMap<>();
        try {
            for (Path root : roots) {
                String name = root.getFileName().toString();
                Path live = Files.isDirectory(root) ? root.toRealPath() : root;
                Path copy = live.resolveSibling("." + name + ".restore-" + System.nanoTime());
                staged.put(live, copy);
                if (!stage(backup, name, copy)) {
                    staged.remove(live);
                    PhotonLog.warn("Backup has no entry for '%s', skipping.", name);
                }
            }
            if (staged.isEmpty())
                throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.backup_has_no_watched_folders", backup));
            swapAll(staged, replaced);
        } finally {
            staged.values().forEach(FileTreeUtils::deleteQuietly);
        }
        replaced.values().forEach(FileTreeUtils::deleteQuietly);
        PhotonLog.info("Restored backup from %s", backup.getAbsolutePath());
    }

    // The backup can be a folder (the day's automatic backup) or a .zip (a manual or compressed daily backup). Returns false if it does not contain `name`.
    private static boolean stage(File backup, String name, Path copy) throws IOException {
        if (!backup.isDirectory()) return ZipUtils.extractFolder(backup, name, copy);
        Path saved = backup.toPath().resolve(name);
        if (!Files.isDirectory(saved)) return false;
        FileTreeUtils.copyTree(saved, copy);
        return true;
    }

    // Moves every current folder aside (.old) and only then moves the restored ones into place; any failure undoes everything via rollback.
    private static void swapAll(Map<Path, Path> staged, Map<Path, Path> replaced) throws IOException {
        try {
            for (Path live : staged.keySet()) {
                if (!Files.exists(live, NOFOLLOW_LINKS)) continue;
                Path old = live.resolveSibling("." + live.getFileName() + ".old-" + System.nanoTime());
                try {
                    Files.move(live, old, ATOMIC_MOVE);
                } catch (FileSystemException e) {
                    throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.file_in_use", live), e);
                }
                replaced.put(live, old);
            }
            for (Map.Entry<Path, Path> entry : staged.entrySet()) {
                Files.move(entry.getValue(), entry.getKey(), ATOMIC_MOVE);
            }
        } catch (IOException | RuntimeException e) {
            replaced.forEach((live, old) -> rollback(live, old, e));
            throw e;
        }
    }

    private static void rollback(Path live, Path old, Exception cause) {
        try {
            // Remove whatever was already moved into place; does nothing if it doesn't exist.
            FileTreeUtils.deleteRecursively(live);
            Files.move(old, live, ATOMIC_MOVE);
        } catch (IOException e) {
            cause.addSuppressed(e);
        }
    }

    // Deletes leftovers from interrupted restores (.<name>.restore-* and .old-*) and .tmp files from unfinished zips.
    // Looks in the root's parent and in the real path's parent, in case the root is a symlink.
    static void sweepLeftovers(List<Path> roots, List<File> backupFolders) {
        for (Path root : roots) {
            String glob = "." + root.getFileName() + ".{restore,old}-*";
            Set<Path> parents = new LinkedHashSet<>();
            parents.add(root.getParent());
            try {
                parents.add(root.toRealPath().getParent());
            } catch (IOException ignored) {
            }
            parents.forEach(parent -> sweep(parent, glob));
        }
        backupFolders.forEach(folder -> sweep(folder.toPath(), "backup_*.tmp"));
    }

    private static void sweep(Path folder, String glob) {
        if (folder == null || !Files.isDirectory(folder)) return;
        try (DirectoryStream<Path> stale = Files.newDirectoryStream(folder, glob)) {
            stale.forEach(FileTreeUtils::deleteQuietly);
        } catch (IOException | DirectoryIteratorException e) {
            PhotonLog.warn("Could not sweep leftovers in '%s': %s", folder, e.getMessage());
        }
    }

    static void exportBackups(List<File> selectedBackups, File destination) throws IOException {
        if (selectedBackups == null || selectedBackups.isEmpty())
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.no_backups_export"));
        if (destination == null)
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.no_export_destination"));

        List<File> valid = selectedBackups.stream().filter(file -> file != null && file.exists()).toList();
        if (valid.isEmpty()) throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.none_exist"));

        ZipUtils.write(destination, zos -> {
            for (File backup : valid) {
                String baseName = BackupNaming.baseName(backup.getName());
                if (backup.isDirectory()) ZipUtils.appendDirectoryToZip(zos, backup.toPath(), baseName);
                else ZipUtils.appendZipEntries(zos, backup, baseName);
            }
        });
    }

    static int deleteBackups(List<File> selectedBackups) throws IOException {
        if (selectedBackups == null || selectedBackups.isEmpty())
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.no_backups_delete"));

        int deleted = 0;
        IOException firstFailure = null;
        for (File selected : selectedBackups) {
            if (selected == null) continue;
            try {
                if (deleteBackup(selected)) {
                    PhotonLog.info("Deleted backup: %s", selected.getAbsolutePath());
                    deleted++;
                }
            } catch (IOException e) {
                PhotonLog.error("Failed to delete backup " + selected.getAbsolutePath(), e);
                if (firstFailure == null) firstFailure = e;
            }
        }

        if (deleted == 0 && firstFailure != null) throw firstFailure;
        return deleted;
    }

    static boolean deleteBackup(File backup) throws IOException {
        if (!BackupNaming.matches(backup.getName()))
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.not_a_backup", backup));

        Path file = backup.toPath();
        Path folderForm = file.resolveSibling(BackupNaming.baseName(backup.getName()));
        Path zipForm = file.resolveSibling(folderForm.getFileName() + ".zip");

        boolean deleted = false;
        // A backup can exist as a folder and a .zip at the same time; delete both forms.
        // `file` is one of them, so the duplicate is already gone by the time we get to it.
        for (Path path : List.of(file, folderForm, zipForm)) {
            if (Files.exists(path, NOFOLLOW_LINKS)) {
                FileTreeUtils.deleteRecursively(path);
                deleted = true;
            }
        }
        return deleted;
    }

    static final class IncompleteBackupException extends IOException {
        private static final long serialVersionUID = 1L;

        IncompleteBackupException(int skipped) {
            super(skipped + " file(s) could not be read and were skipped");
        }
    }
}
