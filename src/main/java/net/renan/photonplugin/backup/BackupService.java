package net.renan.photonplugin.backup;

import net.mcreator.ui.init.L10N;
import net.renan.photonplugin.copiers.CopyFilesToAssetsFolder;
import net.renan.photonplugin.io.PhotonLog;
import net.renan.photonplugin.preferences.PhotonSettings;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class BackupService {
    private static final Map<String, BackupService> INSTANCES = new ConcurrentHashMap<>();

    private final Object lock = new Object();
    private final File workspaceFolder, backupsRootFolder;
    private final BackupWatcher watcher;
    private volatile List<Path> roots = List.of();

    private BackupService(File workspaceFolder) {
        this.workspaceFolder = workspaceFolder;
        this.backupsRootFolder = new File(new File(workspaceFolder, ".photon"), "backups");
        this.watcher = new BackupWatcher(backupsRootFolder, () -> {
        },
                this::runAutomaticBackup);
    }

    public static BackupService forWorkspace(File workspaceFolder) {
        Objects.requireNonNull(workspaceFolder, "workspaceFolder");
        return INSTANCES.computeIfAbsent(instanceKey(workspaceFolder), key -> new BackupService(workspaceFolder));
    }

    public static void shutdownWorkspace(File workspaceFolder) {
        if (workspaceFolder == null) return;
        BackupService instance = INSTANCES.remove(instanceKey(workspaceFolder));
        if (instance != null) instance.watcher.close();
    }

    // Canonical path, so different ways of pointing at the same workspace (symlinks, "..") share a single instance.
    private static String instanceKey(File workspaceFolder) {
        try {
            return workspaceFolder.getCanonicalPath();
        } catch (IOException e) {
            return workspaceFolder.getAbsolutePath();
        }
    }

    public static LocalDateTime getBackupCreationDate(File file) {
        return BackupNaming.getBackupCreationDate(file);
    }

    public void startAutoBackup(List<Path> rootsToWatch) {
        roots = rootsToWatch == null ? List.of() : List.copyOf(rootsToWatch);
        applySettings();
    }

    public void applySettings() {
        try {
            PhotonSettings settings = settings();
            if (!settings.backupEnabled()) {
                watcher.stop();
                return;
            }
            ensureFolders();
            if (settings.autoBackupEnabled()) watcher.start(roots);
            else watcher.stop();
            watcher.runAsync(this::maintain);
        } catch (RuntimeException e) {
            PhotonLog.error("Failed to apply Photon backup settings.", e);
        }
    }

    public void stopAutoBackup() {
        watcher.stop();
    }

    public boolean isAutoBackupRunning() {
        return watcher.isRunning();
    }

    private void maintain() {
        if (!settings().backupEnabled()) return;
        synchronized (lock) {
            BackupOperations.sweepLeftovers(roots, List.of(getManualFolder(), getAutomaticFolder()));
            compressStaleFolders();
            enforceBackupLimit(BackupType.MANUAL, null);
            enforceBackupLimit(BackupType.AUTOMATIC, BackupNaming.todayAutomaticFolderName());
        }
    }

    private void runAutomaticBackup() throws IOException {
        PhotonSettings settings = settings();
        List<Path> roots = this.roots;
        if (!settings.backupEnabled() || !settings.autoBackupEnabled() || roots.stream().noneMatch(Files::isDirectory))
            return;
        synchronized (lock) {
            ensureFolders();
            compressStaleFolders();
            BackupOperations.createBackup(BackupType.AUTOMATIC, folderFor(BackupType.AUTOMATIC), roots);
            enforceBackupLimit(BackupType.AUTOMATIC, BackupNaming.todayAutomaticFolderName());
        }
    }

    public File createManualBackup() throws IOException {
        return createManualBackup(roots);
    }

    public File createManualBackup(List<Path> sourceRoots) throws IOException {
        synchronized (lock) {
            if (!settings().backupEnabled())
                throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.disabled"));
            ensureFolders();
            File backup = BackupOperations.createBackup(BackupType.MANUAL, folderFor(BackupType.MANUAL), sourceRoots);
            enforceBackupLimit(BackupType.MANUAL, null);
            return backup;
        }
    }

    public void restoreBackup(File backup) throws IOException {
        Objects.requireNonNull(backup, "backup");
        synchronized (lock) {
            if (!backup.exists())
                throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.backup_not_found", backup));
            List<Path> roots = this.roots;
            watcher.stop();
            var copier = CopyFilesToAssetsFolder.pause(workspaceFolder);
            try {
                safetyBackup(backup, roots);
                BackupOperations.restoreBackup(backup, roots);
            } finally {
                // Restart the watcher first so it comes back even if the cleanup below fails.
                applySettings();
                copier.close();
                enforceLimitAfterRestore(backup);
            }
        }
    }

    public List<BackupExplorer.Entry> listEntries(File backup) throws IOException {
        return BackupExplorer.list(Objects.requireNonNull(backup, "backup"));
    }

    // Restores only the chosen files and folders (exact entry paths from listEntries), merging them into the live folders.
    // The handler is asked about every file that already exists, before anything is written; cancelling there changes nothing.
    // A safety backup is taken first only when some file is going to be replaced, and only of the watched folders that have one.
    public BackupExplorer.Result restoreEntries(File backup, Collection<String> entries,
                                                BackupExplorer.ConflictHandler handler) throws IOException {
        Objects.requireNonNull(backup, "backup");
        List<Path> roots = this.roots;
        if (roots.isEmpty())
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.no_watched_folders"));
        File source = BackupExplorer.resolve(backup); // the day folder may have become a .zip since it was listed

        // Reads only, and may wait for the user: done outside the lock so other backup work isn't blocked meanwhile.
        BackupExplorer.Plan plan = BackupExplorer.plan(source, entries, roots, handler);
        if (plan.cancelled()) return BackupExplorer.Result.CANCELLED;
        // Nothing to write (empty selection, everything skipped or invalid): the watcher and the backups stay untouched.
        if (plan.items().isEmpty()) return plan.tally().result();
        List<String> replaced = plan.replacedRoots();
        synchronized (lock) {
            watcher.stop();
            try {
                // Each root is snapshotted whole: a full restore swaps entire folders, so a partial one would delete what it lacks.
                if (!replaced.isEmpty()) {
                    safetyBackup(source, roots.stream().filter(root -> replaced.contains(root.getFileName().toString())).toList());
                }
                return BackupExplorer.execute(plan);
            } finally {
                applySettings();
                enforceLimitAfterRestore(backup);
            }
        }
    }

    // Runs in a finally block, so a failure here must not replace the outcome of the restore.
    // The backup we just restored is never deleted by the limit.
    private void enforceLimitAfterRestore(File restored) {
        try {
            enforceBackupLimit(BackupType.MANUAL, BackupNaming.baseName(restored.getName()));
        } catch (RuntimeException e) {
            PhotonLog.error("Failed to enforce the backup limit after a restore.", e);
        }
    }

    // Snapshot of the current folders taken before a restore overwrites anything, so it can always be undone.
    private void safetyBackup(File restoring, List<Path> roots) throws IOException {
        if (roots.stream().noneMatch(Files::isDirectory)) return;
        File snapshot = BackupOperations.createBackup(BackupType.MANUAL, folderFor(BackupType.MANUAL), roots);
        PhotonLog.info("Created a safety backup at %s before restoring %s", snapshot.getAbsolutePath(), restoring.getAbsolutePath());
    }

    // The same backup can exist as both a folder and a .zip (old days get compressed); when it does, the .zip wins.
    // Results are sorted newest first.
    public List<File> listAvailableBackups(BackupType type) {
        File[] entries = folderFor(type).listFiles((dir, name) -> BackupNaming.matches(name));
        return Stream.of(entries == null ? new File[0] : entries)
                .collect(Collectors.toMap(entry -> BackupNaming.baseName(entry.getName()), entry -> entry,
                        (existing, candidate) -> BackupNaming.isZip(candidate.getName()) ? candidate : existing))
                .values().stream()
                .sorted(Comparator.comparing(BackupNaming::getBackupCreationDate).reversed())
                .collect(Collectors.toCollection(ArrayList::new));
    }

    public void exportBackups(List<File> selectedBackups, File destination) throws IOException {
        synchronized (lock) {
            BackupOperations.exportBackups(selectedBackups, destination);
        }
    }

    public int deleteBackups(List<File> selectedBackups) throws IOException {
        for (File selected : Objects.requireNonNullElse(selectedBackups, List.<File>of())) {
            if (selected != null) requireManaged(selected);
        }
        synchronized (lock) {
            return BackupOperations.deleteBackups(selectedBackups);
        }
    }

    private void requireManaged(File backup) throws IOException {
        Path parent = backup.toPath().toAbsolutePath().normalize().getParent();
        boolean managed = Arrays.stream(BackupType.values())
                .anyMatch(type -> folderFor(type).toPath().toAbsolutePath().normalize().equals(parent));
        if (!managed)
            throw new IOException(L10N.t("plugin.photon.workspacemenu.backup.error.outside_backup_folders", backup));
    }

    // Automatic backups from previous days get zipped up. Only today's folder stays uncompressed, since the mirror updates it in place.
    private void compressStaleFolders() {
        String today = BackupNaming.todayAutomaticFolderName();
        File[] stale = folderFor(BackupType.AUTOMATIC).listFiles(file -> file.isDirectory()
                && BackupNaming.matches(file.getName()) && !file.getName().equalsIgnoreCase(today));
        if (stale == null) return;
        for (File dir : stale) {
            File zip = new File(dir.getParentFile(), dir.getName() + ".zip");
            try {
                if (!zip.exists()) ZipUtils.write(zip, zos -> ZipUtils.appendDirectoryToZip(zos, dir.toPath(), ""));
                FileTreeUtils.deleteRecursively(dir.toPath());
            } catch (IOException e) {
                PhotonLog.error("Failed to compress backup folder " + dir.getAbsolutePath(), e);
            }
        }
    }

    // Deletes the oldest backups beyond the limit. The one named by baseNameToKeep is never deleted, but it still counts toward the limit.
    private void enforceBackupLimit(BackupType type, String baseNameToKeep) {
        PhotonSettings settings = settings();
        int limit = switch (type) {
            case MANUAL -> settings.manualMaxBackups();
            case AUTOMATIC -> settings.autoMaxBackups();
        };
        List<File> backups = listAvailableBackups(type);
        Predicate<File> keep = backup -> BackupNaming.baseName(backup.getName()).equalsIgnoreCase(baseNameToKeep);
        int allowedOthers = Math.max(0, limit - (int) backups.stream().filter(keep).count());
        backups.stream()
                .filter(keep.negate())
                .skip(allowedOthers)
                .forEach(backup -> {
                    try {
                        BackupOperations.deleteBackup(backup);
                        PhotonLog.info("Deleted old backup: %s", backup.getAbsolutePath());
                    } catch (IOException e) {
                        PhotonLog.warn("Failed to delete old backup '%s': %s", backup.getAbsolutePath(), e.getMessage());
                    }
                });
    }

    private PhotonSettings settings() {
        return PhotonSettings.of(workspaceFolder);
    }

    private void ensureFolders() {
        for (BackupType type : BackupType.values()) {
            try {
                Files.createDirectories(folderFor(type).toPath());
            } catch (IOException e) {
                PhotonLog.error("Failed to create backups folder at " + folderFor(type).getAbsolutePath(), e);
            }
        }
    }

    private File folderFor(BackupType type) {
        return new File(backupsRootFolder, type.getFolderName());
    }

    public File getBackupsRootFolder() {
        return backupsRootFolder;
    }

    public File getManualFolder() {
        return folderFor(BackupType.MANUAL);
    }

    public File getAutomaticFolder() {
        return folderFor(BackupType.AUTOMATIC);
    }

    public File getWorkspaceFolder() {
        return workspaceFolder;
    }

    public enum BackupType {
        MANUAL("manual"),
        AUTOMATIC("automatically");

        private final String folderName;

        BackupType(String folderName) {
            this.folderName = folderName;
        }

        public String getFolderName() {
            return folderName;
        }
    }
}